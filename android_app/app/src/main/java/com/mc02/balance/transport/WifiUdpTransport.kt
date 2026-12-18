package com.mc02.balance.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.StreamFrameParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Wi-Fi SoftAP UDP 14550 transport (`192.168.4.1:14550`, 50 Hz telemetry + discovery + commands).
 * Explicitly binds the UDP socket to the active `TRANSPORT_WIFI` [Network] so packets never route
 * out over 4G/5G cellular data when connected to a robot SoftAP without Internet access.
 */
class WifiUdpTransport(
    context: Context,
    private val listener: TransportListener
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sessionJob: Job? = null
    @Volatile
    private var socket: DatagramSocket? = null
    @Volatile
    private var targetAddress: InetAddress? = null
    @Volatile
    private var targetPort: Int = BridgeProtocol.DEFAULT_UDP_PORT
    @Volatile
    private var trackedWifiNetwork: Network? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val helloSeq = AtomicInteger(0)
    private val padGeneration = AtomicInteger(0)
    private val padSendLock = Any()
    private val receivedAnyPacket = AtomicBoolean(false)

    fun start(host: String = BridgeProtocol.DEFAULT_WIFI_HOST, port: Int = BridgeProtocol.DEFAULT_UDP_PORT) {
        stop()
        targetPort = port
        receivedAnyPacket.set(false)
        registerWifiNetworkTracker()

        sessionJob = scope.launch {
            var udp: DatagramSocket? = null
            try {
                targetAddress = InetAddress.getByName(host)
                val broadcastAddr = runCatching {
                    InetAddress.getByName(BridgeProtocol.DEFAULT_BROADCAST_HOST)
                }.getOrNull()

                udp = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 400
                    bind(InetSocketAddress(0))
                }
                bindSocketToWifi(udp)
                socket = udp

                listener.onConnectionChanged(
                    connected = false,
                    message = "Wi-Fi UDP 正在连接 $host:$port (等待 Pico 2 W 心跳)..."
                )

                val heartbeatJob = launch {
                    while (isActive) {
                        val hello = BridgeProtocol.encodeAppHello(
                            seq = helloSeq.getAndIncrement(),
                            subscribeTelemetry = true
                        )
                        val dest = targetAddress
                        if (dest != null) {
                            runCatching {
                                udp.send(DatagramPacket(hello, hello.size, dest, targetPort))
                            }
                        }
                        if (!receivedAnyPacket.get() && broadcastAddr != null) {
                            runCatching {
                                udp.send(DatagramPacket(hello, hello.size, broadcastAddr, targetPort))
                            }
                        }
                        delay(500L)
                    }
                }

                val parser = StreamFrameParser()
                val rxBuf = ByteArray(1024)
                val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
                var lastRxTimeMs = android.os.SystemClock.elapsedRealtime()

                while (isActive) {
                    try {
                        rxPacket.length = rxBuf.size
                        udp.receive(rxPacket)
                        if (!isActive) break
                        val before = parser.crcErrors
                        val frames = parser.feed(rxPacket.data, rxPacket.offset, rxPacket.length)
                        if (parser.crcErrors > before) listener.onFrameErrors(parser.crcErrors - before)
                        if (frames.isNotEmpty()) {
                            if (!receivedAnyPacket.getAndSet(true)) {
                                val sender = rxPacket.address
                                if (sender != null) {
                                    targetAddress = sender
                                    listener.onConnectionChanged(
                                        connected = true,
                                        message = "Wi-Fi UDP 已连接 Pico 2 W (${sender.hostAddress}:$targetPort)"
                                    )
                                } else {
                                    listener.onConnectionChanged(
                                        connected = true,
                                        message = "Wi-Fi UDP 已连接 Pico 2 W ($host:$targetPort)"
                                    )
                                }
                            }
                            lastRxTimeMs = android.os.SystemClock.elapsedRealtime()
                            for (f in frames) {
                                listener.onDownlinkFrame(f)
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                        // Check the last valid frame below, even if corrupt packets keep arriving.
                    }
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (isActive && now - lastRxTimeMs > 2500L) {
                        parser.reset()
                        if (receivedAnyPacket.getAndSet(false)) {
                            listener.onConnectionChanged(false, "Wi-Fi UDP 心跳超时，等待 Pico 2 W 重连")
                        }
                        bindSocketToWifi(udp)
                        lastRxTimeMs = now
                    }
                }
                heartbeatJob.cancelAndJoin()
            } catch (e: Exception) {
                if (isActive) {
                    listener.onConnectionChanged(false, "Wi-Fi UDP 异常断开: ${e.message ?: "未知错误"}")
                }
            } finally {
                runCatching { udp?.close() }
                if (socket === udp) socket = null
            }
        }
    }

    fun sendCommand(frameBytes: ByteArray) {
        val udp = socket ?: return
        val addr = targetAddress ?: return
        val packet = DatagramPacket(frameBytes, frameBytes.size, addr, targetPort)
        val generation = if (frameBytes.getOrNull(2)?.toInt() == BridgeProtocol.MSG_CMD_UP) {
            padGeneration.incrementAndGet()
        } else null
        scope.launch {
            runCatching {
                if (generation == null) {
                    udp.send(packet)
                } else synchronized(padSendLock) {
                    // A delayed worker must never send older input after a newer neutral.
                    if (generation == padGeneration.get()) udp.send(packet)
                }
            }
        }
    }

    fun stop() {
        unregisterWifiNetworkTracker()
        sessionJob?.cancel()
        val oldSocket = socket
        socket = null
        runCatching { oldSocket?.close() }
        sessionJob = null
    }

    @Suppress("DEPRECATION")
    private fun findActiveWifiNetwork(): Network? {
        trackedWifiNetwork?.let { return it }
        val cm = connectivityManager ?: return null
        return runCatching {
            cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }
        }.getOrNull()
    }

    private fun bindSocketToWifi(udp: DatagramSocket) {
        val wifiNet = findActiveWifiNetwork() ?: return
        runCatching { wifiNet.bindSocket(udp) }
    }

    private fun registerWifiNetworkTracker() {
        val cm = connectivityManager ?: return
        unregisterWifiNetworkTracker()
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trackedWifiNetwork = network
                socket?.let { runCatching { network.bindSocket(it) } }
            }

            override fun onLost(network: Network) {
                if (trackedWifiNetwork == network) {
                    trackedWifiNetwork = null
                }
            }
        }
        networkCallback = cb
        runCatching { cm.requestNetwork(req, cb) }
            .onFailure {
                runCatching { cm.registerNetworkCallback(req, cb) }
            }
    }

    private fun unregisterWifiNetworkTracker() {
        val cm = connectivityManager
        val cb = networkCallback
        networkCallback = null
        trackedWifiNetwork = null
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }
}
