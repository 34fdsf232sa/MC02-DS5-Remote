package com.mc02.balance.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.Proxy
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

data class WpmPowerTelemetry(
    val online: Boolean = false,
    val host: String = "192.168.4.100",
    val voltageV: Float = 0f,
    val currentA: Float = 0f,
    val powerW: Float = 0f,
    val boardTempC: Float = 0f,
    val chipTempC: Float = 0f,
    val energyMwh: Float = 0f,
    val chargeMah: Float = 0f,
    val meterTimeMs: Long = 0L,
    val outputOn: Boolean = false,
    val protectBypassed: Boolean = false,
    val protectOtp: Boolean = false,
    val protectOvp: Boolean = false,
    val protectUvp: Boolean = false,
    val protectOcp: Boolean = false,
    val wifiMode: String = "",
    val uptimeMs: Long = 0L,
    val sampleCount: Long = 0L,
    val baselineVoltageV: Float = 0f,
    val minVoltageV: Float = 0f,
    val peakCurrentA: Float = 0f,
    val peakPowerW: Float = 0f,
    val lastUpdateMs: Long = 0L
) {
    val hasAnyProtectTrip: Boolean
        get() = protectOtp || protectOvp || protectUvp || protectOcp
    val busSagPct: Float
        get() = if (baselineVoltageV > 1f) {
            (((baselineVoltageV - voltageV) / baselineVoltageV) * 100f).coerceAtLeast(0f)
        } else 0f
}

internal fun WpmPowerTelemetry.withHistory(previous: WpmPowerTelemetry): WpmPowerTelemetry {
    val prev = if (host == previous.host) previous else WpmPowerTelemetry(host = host)
    return copy(
        sampleCount = prev.sampleCount + 1L,
        baselineVoltageV = when {
            prev.baselineVoltageV > 1f -> prev.baselineVoltageV
            voltageV > 1f -> voltageV
            else -> 0f
        },
        minVoltageV = when {
            prev.sampleCount == 0L || prev.minVoltageV <= 0f -> voltageV
            voltageV > 0f -> minOf(prev.minVoltageV, voltageV)
            else -> prev.minVoltageV
        },
        peakCurrentA = maxOf(prev.peakCurrentA, currentA),
        peakPowerW = maxOf(prev.peakPowerW, powerW)
    )
}

interface WpmListener {
    fun onWpmTelemetry(telemetry: WpmPowerTelemetry)
    fun onWpmStatusChanged(pollingActive: Boolean, message: String)
}

/**
 * Pure-Kotlin JSON parser for WPM-PRO-V2 `GET /api/state` (no `org.json` dependency, safe in JUnit4).
 */
object WpmPowerParser {
    private val SCHEME_PREFIX_REGEX = Regex("(?i)^https?://")

    fun normalizeHost(raw: String): String {
        val trimmed = raw.trim()
            .replace(SCHEME_PREFIX_REGEX, "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .trim()
        return trimmed
    }

    fun parseStateJson(
        host: String,
        rawJson: String,
        prev: WpmPowerTelemetry = WpmPowerTelemetry(),
        nowMs: Long = System.currentTimeMillis()
    ): WpmPowerTelemetry? {
        val root = runCatching { MiniJsonReader(rawJson).parseObjectOrNull() }.getOrNull() ?: return null
        val voltageV = root.finiteFloat("voltage_v") ?: return null
        val outputOn = root["output_on"] as? Boolean ?: return null

        val currentA = root.finiteFloat("current_a") ?: 0f
        val powerW = root.finiteFloat("power_w") ?: 0f
        val boardTempC = root.finiteFloat("board_temp_c") ?: 0f
        val chipTempC = root.finiteFloat("chip_temp_c") ?: 0f
        val energyMwh = root.finiteFloat("energy_mwh") ?: 0f
        val chargeMah = root.finiteFloat("charge_mah") ?: 0f
        val uptimeMs = root.longVal("uptime_ms") ?: root.longVal("meter_time_ms") ?: 0L
        val meterTimeMs = root.longVal("meter_time_ms") ?: uptimeMs
        val protectBypassed = root.flag("protect_bypassed") ?: false
        val wifiMode = root["wifi_mode"] as? String ?: ""

        @Suppress("UNCHECKED_CAST")
        val protectObj = root["protect"] as? Map<String, Any?>
        val protectOtp = (protectObj?.flag("otp") ?: false) || (root.flag("protect_otp") ?: false)
        val protectOvp = (protectObj?.flag("ovp") ?: false) || (root.flag("protect_ovp") ?: false)
        val protectUvp = (protectObj?.flag("uvp") ?: false) || (root.flag("protect_uvp") ?: false)
        val protectOcp = (protectObj?.flag("ocp") ?: false) || (root.flag("protect_ocp") ?: false)

        val cleanHost = normalizeHost(host).ifBlank { prev.host }
        return WpmPowerTelemetry(
            online = true,
            host = cleanHost,
            voltageV = voltageV,
            currentA = currentA,
            powerW = powerW,
            boardTempC = boardTempC,
            chipTempC = chipTempC,
            energyMwh = energyMwh,
            chargeMah = chargeMah,
            meterTimeMs = meterTimeMs,
            outputOn = outputOn,
            protectBypassed = protectBypassed,
            protectOtp = protectOtp,
            protectOvp = protectOvp,
            protectUvp = protectUvp,
            protectOcp = protectOcp,
            wifiMode = wifiMode,
            uptimeMs = uptimeMs,
            lastUpdateMs = nowMs
        ).withHistory(prev)
    }

    private fun Map<String, Any?>.finiteFloat(key: String): Float? {
        val num = this[key] as? Number ?: return null
        val f = num.toFloat()
        return if (f.isFinite()) f else null
    }

    private fun Map<String, Any?>.longVal(key: String): Long? {
        val num = this[key] as? Number ?: return null
        return num.toLong()
    }

    private fun Map<String, Any?>.flag(key: String): Boolean? = when (val v = this[key]) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        else -> null
    }
}

private class MiniJsonReader(private val input: String) {
    private var pos = 0

    fun parseObjectOrNull(): Map<String, Any?>? {
        skipWs()
        if (pos >= input.length || input[pos] != '{') return null
        val obj = readObject()
        skipWs()
        return if (pos == input.length) obj else null
    }

    private fun readValue(): Any? {
        skipWs()
        if (pos >= input.length) throw IllegalArgumentException("EOF")
        return when (input[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't', 'f' -> readBoolean()
            'n' -> readNull()
            '-', in '0'..'9' -> readNumber()
            else -> throw IllegalArgumentException("Unexpected char at $pos")
        }
    }

    private fun readObject(): Map<String, Any?> {
        expect('{')
        skipWs()
        val map = LinkedHashMap<String, Any?>()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWs()
            if (pos >= input.length || input[pos] != '"') throw IllegalArgumentException("Expected key")
            val key = readString()
            skipWs()
            expect(':')
            map[key] = readValue()
            skipWs()
            if (pos >= input.length) throw IllegalArgumentException("EOF")
            when (input[pos]) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("Expected , or }")
            }
        }
    }

    private fun readArray(): List<Any?> {
        expect('[')
        skipWs()
        val list = ArrayList<Any?>()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return list
        }
        while (true) {
            list += readValue()
            skipWs()
            if (pos >= input.length) throw IllegalArgumentException("EOF")
            when (input[pos]) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("Expected , or ]")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) throw IllegalArgumentException("EOF escape")
                    when (val esc = input[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) throw IllegalArgumentException("Short unicode")
                            val code = input.substring(pos, pos + 4).toIntOrNull(16)
                                ?: throw IllegalArgumentException("Bad unicode")
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Bad escape \\$esc")
                    }
                }
                else -> {
                    if (ch.code < 0x20) throw IllegalArgumentException("Control char")
                    sb.append(ch)
                }
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun readBoolean(): Boolean = when {
        input.startsWith("true", pos) -> {
            pos += 4
            true
        }
        input.startsWith("false", pos) -> {
            pos += 5
            false
        }
        else -> throw IllegalArgumentException("Bad boolean")
    }

    private fun readNull(): Any? {
        if (input.startsWith("null", pos)) {
            pos += 4
            return null
        }
        throw IllegalArgumentException("Bad null")
    }

    private fun readNumber(): Number {
        val start = pos
        if (input[pos] == '-') pos++
        if (pos >= input.length || input[pos] !in '0'..'9') throw IllegalArgumentException("Bad num")
        if (input[pos] == '0') {
            pos++
        } else {
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        var isFloat = false
        if (pos < input.length && input[pos] == '.') {
            isFloat = true
            pos++
            if (pos >= input.length || input[pos] !in '0'..'9') throw IllegalArgumentException("Bad frac")
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            if (pos >= input.length || input[pos] !in '0'..'9') throw IllegalArgumentException("Bad exp")
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        val token = input.substring(start, pos)
        return if (isFloat) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
    }

    private fun skipWs() {
        while (pos < input.length && (input[pos] == ' ' || input[pos] == '\t' || input[pos] == '\r' || input[pos] == '\n')) {
            pos++
        }
    }

    private fun expect(ch: Char) {
        if (pos >= input.length || input[pos] != ch) throw IllegalArgumentException("Expected $ch")
        pos++
    }
}

internal object WpmNetworkDiagnostics {
    fun onDiscoverySubnet(ip: String) = ip.startsWith("192.168.4.") &&
        ip.substringAfterLast('.').toIntOrNull() in 1..254

    fun validHost(host: String): Boolean {
        val name = host.substringBefore(':')
        if (name.isEmpty() || name.length > 253) return false
        if (':' in host && host.substringAfter(':').toIntOrNull() !in 1..65535) return false
        val labels = name.split('.')
        if (name.all { it.isDigit() || it == '.' }) {
            return labels.size == 4 && labels.all { it.toIntOrNull() in 0..255 }
        }
        return labels.all { label ->
            label.length in 1..63 && label.first() != '-' && label.last() != '-' &&
                label.all { it.isLetterOrDigit() || it == '-' }
        }
    }

    fun error(e: Exception): String = when {
        e is SecurityException -> "无网络访问权限"
        e is SocketTimeoutException || e.message?.contains("ETIMEDOUT") == true -> "连接或读取超时"
        e is UnknownHostException -> "无法解析主机名"
        e is NoRouteToHostException || e.message?.contains("EHOSTUNREACH") == true ||
            e.message?.contains("ENETUNREACH") == true -> "地址不可达"
        e is ConnectException && (e.message?.contains("ECONNREFUSED") == true ||
            e.message?.contains("refused", ignoreCase = true) == true) -> "连接被拒绝"
        else -> "网络错误 (${e.javaClass.simpleName})"
    }
}

/**
 * Strictly read-only HTTP `GET http://<host>/api/state` poller for WPM-PRO-V2 power meters.
 * Explicitly binds HTTP connections to the active `TRANSPORT_WIFI` [Network] via `Proxy.NO_PROXY`.
 * Never issues any POST/PUT/control writes.
 */
class WpmPowerTransport(
    context: Context,
    private val listener: WpmListener
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var latestTelemetry = WpmPowerTelemetry()
    private val stateLock = Any()

    fun startAutoDiscover(pollHz: Double = DEFAULT_POLL_HZ) = start(null, pollHz)

    fun startHost(host: String, pollHz: Double = DEFAULT_POLL_HZ) =
        start(WpmPowerParser.normalizeHost(host), pollHz)

    private fun start(manual: String?, pollHz: Double) = synchronized(stateLock) {
        stopInternal()
        if (manual != null && !WpmNetworkDiagnostics.validHost(manual)) {
            listener.onWpmStatusChanged(false, "WPM-PRO 地址无效，请输入 IP 或域名")
            return@synchronized
        }
        // Each session owns its own tracker. Late callbacks cannot replace a new route.
        val networks = ConcurrentHashMap<Network, List<String>>()
        val trackerError = registerWifiNetworkTracker(networks)
        listener.onWpmStatusChanged(true, "正在检查 Wi-Fi 网络…")
        pollJob = scope.launch {
            poll(manual, computePeriodMs(pollHz), networks, trackerError)
        }
    }

    fun stop() = synchronized(stateLock) {
        stopInternal()
        listener.onWpmStatusChanged(false, "WPM-PRO 已停止轮询")
    }

    fun resetExtrema() {
        val updated = synchronized(stateLock) {
            val cur = latestTelemetry
            val next = if (cur.online) {
                cur.copy(
                    baselineVoltageV = if (cur.voltageV > 1f) cur.voltageV else 0f,
                    minVoltageV = cur.voltageV,
                    peakCurrentA = cur.currentA.coerceAtLeast(0f),
                    peakPowerW = cur.powerW.coerceAtLeast(0f)
                )
            } else {
                cur.copy(
                    baselineVoltageV = 0f,
                    minVoltageV = 0f,
                    peakCurrentA = 0f,
                    peakPowerW = 0f
                )
            }
            latestTelemetry = next
            next
        }
        if (updated.online) {
            listener.onWpmTelemetry(updated)
        }
    }

    private fun stopInternal() {
        pollJob?.cancel()
        pollJob = null
        networkCallback?.let { cb -> runCatching { connectivityManager?.unregisterNetworkCallback(cb) } }
        networkCallback = null
        if (latestTelemetry.online) {
            latestTelemetry = latestTelemetry.copy(online = false)
            listener.onWpmTelemetry(latestTelemetry)
        }
    }

    private data class WifiRoute(val network: Network, val ip: String)
    private data class Probe(val sample: WpmPowerTelemetry? = null, val error: String = "")

    private suspend fun poll(
        manual: String?,
        periodMs: Long,
        networks: Map<Network, List<String>>,
        trackerError: String?
    ) {
        val session = currentCoroutineContext()
        var host = manual
        var previousRoute: WifiRoute? = null
        var errors = 0
        while (session.isActive) {
            val started = android.os.SystemClock.elapsedRealtime()
            val route = findActiveWifiNetwork(networks, manual)
            val changed = route != previousRoute
            if (changed) {
                host = manual
                errors = 0
                previousRoute = route
            }
            val issue = when {
                route == null -> trackerError ?: "未连接 Wi-Fi 或未取得 IPv4 地址，请连接 MC02-RL-XXXX"
                manual == null && !WpmNetworkDiagnostics.onDiscoverySubnet(route.ip) ->
                    "Wi-Fi ${route.ip} 不在 192.168.4.x，请连接 MC02-RL-XXXX 或手动输入同网段地址"
                else -> null
            }
            if (changed || issue != null) synchronized(stateLock) {
                if (!session.isActive) return
                if (latestTelemetry.online) {
                    latestTelemetry = latestTelemetry.copy(online = false)
                    listener.onWpmTelemetry(latestTelemetry)
                }
                listener.onWpmStatusChanged(true, issue ?: "Wi-Fi ${route?.ip} · 正在连接 WPM-PRO…")
            }
            if (route == null || issue != null) {
                delay(DISCOVERY_RETRY_MS)
                continue
            }

            val target = host
            val result = if (target == null) discover(route.network) else httpGetState(route.network, target)
            if (!session.isActive) return
            if (findActiveWifiNetwork(networks, manual) != route) continue
            val sample = result.sample
            synchronized(stateLock) {
                if (!session.isActive) return
                if (sample != null) {
                    host = sample.host
                    errors = 0
                    latestTelemetry = sample.withHistory(latestTelemetry)
                    listener.onWpmStatusChanged(true, "Wi-Fi ${route.ip} · WPM-PRO ${sample.host} 在线 · HTTP GET")
                    listener.onWpmTelemetry(latestTelemetry)
                } else {
                    errors++
                    if (errors >= OFFLINE_ERROR_THRESHOLD && latestTelemetry.online) {
                        latestTelemetry = latestTelemetry.copy(online = false)
                        listener.onWpmTelemetry(latestTelemetry)
                    }
                    val label = target ?: ".100–.107 / .1"
                    listener.onWpmStatusChanged(true, "Wi-Fi ${route.ip} · $label ${result.error}，自动重试中")
                    if (manual == null && errors >= AUTO_REDISCOVER_THRESHOLD) host = null
                }
            }
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            val backoff = sample == null && (target == null || errors >= OFFLINE_ERROR_THRESHOLD)
            delay(if (backoff) DISCOVERY_RETRY_MS else (periodMs - elapsed).coerceAtLeast(25L))
        }
    }

    private suspend fun discover(network: Network): Probe = coroutineScope {
        val results = PRIMARY_CANDIDATE_HOSTS.map { host ->
            async(Dispatchers.IO) { httpGetState(network, host) }
        }.awaitAll()
        results.firstOrNull { it.sample != null } ?: run {
            if (!isActive) return@coroutineScope Probe()
            val fallback = httpGetState(network, "192.168.4.1")
            if (fallback.sample != null) fallback
            else Probe(error = (results + fallback).map { it.error }.distinct().joinToString(" / "))
        }
    }

    private fun httpGetState(network: Network, host: String): Probe {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http://$host/api/state")
            conn = network.openConnection(url, Proxy.NO_PROXY) as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = HTTP_TIMEOUT_MS
            conn.readTimeout = HTTP_TIMEOUT_MS
            conn.useCaches = false
            conn.doInput = true
            conn.doOutput = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("Connection", "close")
            val code = conn.responseCode
            if (code !in 200..299) return Probe(error = "HTTP $code")
            val raw = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder(512)
                val buf = CharArray(1024)
                while (true) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    if (sb.length + n > MAX_RESPONSE_CHARS) return Probe(error = "响应过大")
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }
            val sample = WpmPowerParser.parseStateJson(host, raw) ?: return Probe(error = "非 WPM 状态数据")
            Probe(sample)
        } catch (e: Exception) {
            Probe(error = WpmNetworkDiagnostics.error(e))
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun ipv4(properties: LinkProperties?) = properties?.linkAddresses.orEmpty()
        .mapNotNull { (it.address as? Inet4Address)?.hostAddress }

    @Suppress("DEPRECATION")
    private fun findActiveWifiNetwork(networks: Map<Network, List<String>>, manual: String?): WifiRoute? {
        val cm = connectivityManager ?: return null
        return runCatching {
            // Fall back to a fresh snapshot during callback registration or on registration failure.
            val candidates = networks.ifEmpty {
                cm.allNetworks.filter {
                    cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                }.associateWith { ipv4(cm.getLinkProperties(it)) }
            }
            val routes = candidates.flatMap { (net, ips) -> ips.map { WifiRoute(net, it) } }
            val active = cm.activeNetwork
            val target = manual ?: "192.168.4.100"
            routes.maxByOrNull {
                when {
                    target.startsWith(it.ip.substringBeforeLast('.') + ".") -> 2
                    it.network == active -> 1
                    else -> 0
                }
            }
        }.getOrNull()
    }

    private fun registerWifiNetworkTracker(networks: MutableMap<Network, List<String>>): String? {
        val cm = connectivityManager ?: return "无法访问 Android 网络服务"
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                networks[network] = ipv4(linkProperties)
            }

            override fun onLost(network: Network) {
                networks.remove(network)
            }
        }
        return try {
            // Passive observation includes local-only Wi-Fi without requesting a network change.
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
            null
        } catch (_: SecurityException) {
            "无法读取 Wi-Fi 状态，请检查网络权限"
        } catch (_: RuntimeException) {
            "Wi-Fi 监听注册失败，正在重试读取网络状态"
        }
    }

    private fun computePeriodMs(pollHz: Double): Long =
        (1000.0 / pollHz.coerceIn(0.5, 20.0)).roundToLong().coerceAtLeast(50L)

    companion object {
        private const val DEFAULT_POLL_HZ = 5.0
        private const val HTTP_TIMEOUT_MS = 900
        private const val DISCOVERY_RETRY_MS = 1800L
        private const val OFFLINE_ERROR_THRESHOLD = 2
        private const val AUTO_REDISCOVER_THRESHOLD = 3
        private const val MAX_RESPONSE_CHARS = 16384
        private val PRIMARY_CANDIDATE_HOSTS = (100..107).map { "192.168.4.$it" }
    }
}
