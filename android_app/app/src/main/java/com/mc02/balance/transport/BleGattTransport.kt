package com.mc02.balance.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.ParcelUuid
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.StreamFrameParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * BLE GATT Nordic UART Service (`6E400001-B5A3-F393-E0A9-E50E24DCCA9E`) client for Pico 2 W.
 * Negotiates MTU 247 + `CONNECTION_PRIORITY_HIGH` so 84-byte `0x82`, 96-byte `0x86` extended telemetry,
 * and 64-byte `0x87` keymap config frames arrive unfragmented at low latency, while still supporting
 * automatic reassembly across MTU 23..247 via [StreamFrameParser].
 */
@SuppressLint("MissingPermission")
class BleGattTransport(
    context: Context,
    private val listener: TransportListener
) {
    companion object {
        val NUS_SERVICE_UUID: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val NUS_RX_CHAR_UUID: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val NUS_TX_CHAR_UUID: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val NUS_PARCEL_UUID = ParcelUuid(NUS_SERVICE_UUID)
    }

    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private val adapter get() = bluetoothManager?.adapter

    private val discoveredMap = ConcurrentHashMap<String, BleDiscoveredDevice>()
    private val _discoveredDevices = MutableStateFlow<List<BleDiscoveredDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<BleDiscoveredDevice>> = _discoveredDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    @Volatile
    private var gatt: BluetoothGatt? = null
    // GATT session setup, queue mutation, callbacks and deadlines share one looper.
    private val handler = Handler(Looper.getMainLooper())
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == handler.looper) block() else handler.post { block() }
    }

    private data class Write(val bytes: ByteArray, val emergency: Boolean) {
        val pad = bytes.getOrNull(2)?.toInt() == BridgeProtocol.MSG_CMD_UP
        val neutral = pad && bytes.size == BridgeProtocol.CMD_FRAME_SIZE &&
            bytes[18].toInt() and BridgeProtocol.FLAG_BT_CONNECTED == 0
    }
    private val queue = ArrayDeque<Write>()
    private var descriptor: BluetoothGattDescriptor? = null
    private var inFlight = false
    private var retries = 0
    private var payloadSize = 20
    private var offset = 0
    private var lastChunkSize = 0
    private var nextNormalMs = 0L
    private val retry = Runnable { pump() }
    private var discovering = false
    private val setupTimeout = Runnable {
        if (gatt != null && rxCharacteristic == null) {
            failSession("BLE 连接或服务发现超时，请重新连接")
        }
    }
    private val timeout = Runnable {
        // Android callbacks lack operation IDs. Never let a late completion release a newer write.
        if (inFlight) failSession("BLE 写入超时，发送结果未知，请重新连接")
    }

    private var rxCharacteristic: BluetoothGattCharacteristic? = null
    private val parser = StreamFrameParser()

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val addr = dev.address ?: return
            val record = result.scanRecord
            val name = dev.name ?: record?.deviceName ?: ""
            val hasNus = record?.serviceUuids?.contains(NUS_PARCEL_UUID) == true
            val looksLikeRobot = hasNus ||
                name.startsWith("MC02", ignoreCase = true) ||
                name.startsWith("Pico", ignoreCase = true)
            if (!looksLikeRobot) return

            val item = BleDiscoveredDevice(
                name = name.ifBlank { "MC02-RL ($addr)" },
                address = addr,
                rssi = result.rssi,
                hasNusUuid = hasNus,
                lastSeenMs = System.currentTimeMillis()
            )
            discoveredMap[addr] = item
            _discoveredDevices.value = discoveredMap.values
                .sortedWith(compareByDescending<BleDiscoveredDevice> { it.hasNusUuid }.thenByDescending { it.rssi })
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            listener.onScanError("BLE 扫描失败 (code=$errorCode)，请确认已开启蓝牙与权限")
        }
    }

    private fun discoverServices(g: BluetoothGatt) {
        if (discovering || rxCharacteristic != null) return
        discovering = true
        if (!runCatching { g.discoverServices() }.getOrDefault(false)) {
            failSession("BLE 服务发现无法启动，请重新连接")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) = onMain {
            if (g !== gatt) return@onMain
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                synchronized(parser) { parser.reset() }
                runCatching { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                listener.onConnectionChanged(false, "BLE 已连接 ${g.device.address}，正在协商 MTU 247...")
                val mtuRequested = runCatching { g.requestMtu(247) }.getOrDefault(false)
                if (!mtuRequested) {
                    discoverServices(g)
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                failSession("BLE 已断开 (status=$status)")
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) = onMain {
            if (g !== gatt) return@onMain
            if (status == BluetoothGatt.GATT_SUCCESS) payloadSize = (mtu - 3).coerceIn(20, 244)
            discoverServices(g)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = onMain {
            if (g !== gatt || rxCharacteristic != null) return@onMain
            if (status != BluetoothGatt.GATT_SUCCESS) {
                return@onMain failSession("BLE 服务发现失败 (status=$status)")
            }
            val service = g.getService(NUS_SERVICE_UUID)
            val rx = service?.getCharacteristic(NUS_RX_CHAR_UUID)
            val tx = service?.getCharacteristic(NUS_TX_CHAR_UUID)
            val cccd = tx?.getDescriptor(CCCD_UUID)
            if (rx == null || tx == null || cccd == null) {
                return@onMain failSession("Pico NUS RX/TX 或通知描述符缺失")
            }
            if (!runCatching { g.setCharacteristicNotification(tx, true) }.getOrDefault(false)) {
                return@onMain failSession("BLE 无法启用本地通知")
            }
            handler.removeCallbacks(setupTimeout)
            descriptor = cccd
            rxCharacteristic = rx
            pump()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, desc: BluetoothGattDescriptor, status: Int) {
            handler.post {
                if (g !== gatt || !inFlight || desc !== descriptor) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    return@post failSession("BLE 订阅失败 (status=$status)")
                }
                completeWrite()
                descriptor = null
                listener.onConnectionChanged(true, "BLE GATT 已就绪 (${g.device.name ?: g.device.address})")
                pump()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            handler.post {
                if (g !== gatt || !inFlight || descriptor != null || ch !== rxCharacteristic) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    return@post failSession("BLE 命令写入失败 (status=$status)，请重新连接")
                }
                completeWrite()
                offset += lastChunkSize
                if (offset == queue.first().bytes.size) {
                    queue.removeFirst()
                    offset = 0
                }
                pump()
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (g !== gatt) return
            if (characteristic.uuid == NUS_TX_CHAR_UUID) {
                handleIncomingBytes(value)
            }
        }

        @Suppress("DEPRECATION")
        @Deprecated("Used on Android API 26..32")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (g !== gatt) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                characteristic.uuid == NUS_TX_CHAR_UUID
            ) {
                val bytes = characteristic.value ?: return
                handleIncomingBytes(bytes)
            }
        }
    }

    private fun handleIncomingBytes(bytes: ByteArray) {
        val frames = synchronized(parser) {
            val before = parser.crcErrors
            parser.feed(bytes).also {
                if (parser.crcErrors > before) listener.onFrameErrors(parser.crcErrors - before)
            }
        }
        for (f in frames) {
            listener.onDownlinkFrame(f)
        }
    }

    fun startScan() {
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            listener.onScanError("手机蓝牙未开启")
            return
        }
        stopScan()
        discoveredMap.clear()
        _discoveredDevices.value = emptyList()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching {
            btAdapter.bluetoothLeScanner?.startScan(null, settings, scanCallback)
            _isScanning.value = true
        }.onFailure { e ->
            _isScanning.value = false
            listener.onScanError("BLE 扫描无法启动: ${e.message}")
        }
    }

    fun stopScan() {
        if (_isScanning.value) {
            runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
            _isScanning.value = false
        }
    }

    fun connect(address: String) = onMain {
        stopScan()
        disconnect()
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            listener.onConnectionChanged(false, "手机蓝牙未开启")
            return@onMain
        }
        runCatching {
            val device = btAdapter.getRemoteDevice(address)
            listener.onConnectionChanged(false, "正在连接 BLE 设备 $address...")
            gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
                ?: error("系统未创建 GATT 连接")
            handler.postDelayed(setupTimeout, 12000L)
        }.onFailure { e ->
            listener.onConnectionChanged(false, "BLE 连接失败: ${e.message}")
        }
    }

    fun sendCommand(frameBytes: ByteArray, emergency: Boolean = false) {
        val session = gatt ?: return
        val write = Write(frameBytes.copyOf(), emergency)
        onMain {
            if (session !== gatt || write.bytes.isEmpty()) return@onMain
            var insertAt = -1
            if (emergency || write.pad) {
                // Finish any accepted MTU fragments. Never replay a backlog of old stick positions.
                val started = if (offset > 0 || (inFlight && descriptor == null)) queue.first() else null
                queue.removeAll { it !== started && !it.emergency && !it.neutral && (emergency || it.pad) }
                if (write.neutral) {
                    // A close must bypass command pacing and survive the next E-STOP burst packet.
                    insertAt = queue.indexOfFirst { it !== started && !it.emergency && !it.neutral }
                }
            }
            if (insertAt < 0) queue.addLast(write) else queue.add(insertAt, write)
            pump()
        }
    }

    private fun pump() {
        if (inFlight) return
        val g = gatt ?: return
        val rx = rxCharacteristic ?: return
        handler.removeCallbacks(retry)
        val cccd = descriptor
        val accepted = if (cccd != null) {
            runCatching {
                writeDescriptorCompat(g, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            }.getOrDefault(false)
        } else {
            val write = queue.firstOrNull() ?: return
            if (!write.emergency && !write.pad && offset == 0 && SystemClock.uptimeMillis() < nextNormalMs) {
                handler.postAtTime(retry, nextNormalMs)
                return
            }
            lastChunkSize = minOf(payloadSize, write.bytes.size - offset)
            val chunk = write.bytes.copyOfRange(offset, offset + lastChunkSize)
            val type = if (rx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            runCatching { writeCharacteristicCompat(g, rx, chunk, type) }.getOrDefault(false)
                .also { if (it && !write.pad && offset == 0) nextNormalMs = SystemClock.uptimeMillis() + 35L }
        }
        if (accepted) {
            inFlight = true
            handler.postDelayed(timeout, 1500L)
        } else if (++retries <= 4) {
            handler.postDelayed(retry, 30L)
        } else {
            failSession("BLE 写入持续被拒绝，请重新连接")
        }
    }

    private fun completeWrite() {
        handler.removeCallbacks(timeout)
        inFlight = false
        retries = 0
    }

    private fun failSession(reason: String) {
        disconnect()
        listener.onConnectionChanged(false, reason)
    }

    fun disconnect() = onMain {
        stopScan()
        completeWrite()
        handler.removeCallbacks(retry)
        handler.removeCallbacks(setupTimeout)
        discovering = false
        queue.clear()
        descriptor = null
        payloadSize = 20
        offset = 0
        nextNormalMs = 0L
        rxCharacteristic = null
        val old = gatt
        gatt = null
        runCatching {
            old?.disconnect()
            old?.close()
        }
    }

    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
        g: BluetoothGatt,
        ch: BluetoothGattCharacteristic,
        payload: ByteArray,
        writeType: Int
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, payload, writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            ch.writeType = writeType
            ch.value = payload
            g.writeCharacteristic(ch)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(
        g: BluetoothGatt,
        desc: BluetoothGattDescriptor,
        payload: ByteArray
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(desc, payload) == BluetoothStatusCodes.SUCCESS
        } else {
            desc.value = payload
            g.writeDescriptor(desc)
        }
    }
}
