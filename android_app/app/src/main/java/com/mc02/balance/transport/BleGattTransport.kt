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
import android.os.ParcelUuid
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
    @Volatile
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

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                parser.reset()
                runCatching { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                listener.onConnectionChanged(false, "BLE 已连接 ${g.device.address}，正在协商 MTU 247...")
                val mtuRequested = runCatching { g.requestMtu(247) }.getOrDefault(false)
                if (!mtuRequested) {
                    runCatching { g.discoverServices() }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                rxCharacteristic = null
                runCatching { g.close() }
                if (gatt === g) gatt = null
                listener.onConnectionChanged(false, "BLE 已断开 (status=$status)")
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !== gatt) return
            runCatching { g.discoverServices() }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onConnectionChanged(false, "BLE 服务发现失败 (status=$status)")
                return
            }
            val service = g.getService(NUS_SERVICE_UUID)
            if (service == null) {
                listener.onConnectionChanged(false, "未找到 Pico 2 W NUS 遥测服务")
                return
            }
            val rx = service.getCharacteristic(NUS_RX_CHAR_UUID)
            val tx = service.getCharacteristic(NUS_TX_CHAR_UUID)
            if (rx == null || tx == null) {
                listener.onConnectionChanged(false, "NUS RX/TX 特征缺失")
                return
            }
            rxCharacteristic = rx
            g.setCharacteristicNotification(tx, true)
            val cccd = tx.getDescriptor(CCCD_UUID)
            if (cccd != null) {
                writeDescriptorCompat(g, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            }
            val devLabel = g.device.name ?: g.device.address
            listener.onConnectionChanged(true, "BLE GATT 已就绪 ($devLabel)")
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

    fun connect(address: String) {
        stopScan()
        disconnect()
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            listener.onConnectionChanged(false, "手机蓝牙未开启")
            return
        }
        runCatching {
            val device = btAdapter.getRemoteDevice(address)
            listener.onConnectionChanged(false, "正在连接 BLE 设备 $address...")
            gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.onFailure { e ->
            listener.onConnectionChanged(false, "BLE 连接失败: ${e.message}")
        }
    }

    fun sendCommand(frameBytes: ByteArray) {
        val g = gatt ?: return
        val rx = rxCharacteristic ?: return
        val supportsNoRsp =
            (rx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val writeType = if (supportsNoRsp) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        runCatching {
            writeCharacteristicCompat(g, rx, frameBytes, writeType)
        }
    }

    fun disconnect() {
        stopScan()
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
