package com.mc02.balance.transport

import android.content.Context
import android.net.ConnectivityManager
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
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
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
        val isFirstSample = prev.sampleCount == 0L
        val nextSampleCount = prev.sampleCount + 1L
        val nextBaselineV = when {
            prev.baselineVoltageV > 1f -> prev.baselineVoltageV
            voltageV > 1f -> voltageV
            else -> 0f
        }
        val nextMinV = when {
            isFirstSample -> voltageV
            prev.minVoltageV <= 0f -> voltageV
            voltageV > 0f -> minOf(prev.minVoltageV, voltageV)
            else -> prev.minVoltageV
        }
        val nextPeakA = if (isFirstSample) {
            currentA.coerceAtLeast(0f)
        } else {
            maxOf(prev.peakCurrentA, currentA)
        }
        val nextPeakW = if (isFirstSample) {
            powerW.coerceAtLeast(0f)
        } else {
            maxOf(prev.peakPowerW, powerW)
        }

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
            sampleCount = nextSampleCount,
            baselineVoltageV = nextBaselineV,
            minVoltageV = nextMinV,
            peakCurrentA = nextPeakA,
            peakPowerW = nextPeakW,
            lastUpdateMs = nowMs
        )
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
    @Volatile
    private var pollJob: Job? = null
    private val sessionGen = AtomicLong(0L)

    @Volatile
    private var trackedWifiNetwork: Network? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var latestTelemetry = WpmPowerTelemetry()
    private val stateLock = Any()

    fun startAutoDiscover(pollHz: Double = DEFAULT_POLL_HZ) {
        stopInternal(notify = false)
        val gen = sessionGen.incrementAndGet()
        registerWifiNetworkTracker()
        val periodMs = computePeriodMs(pollHz)
        listener.onWpmStatusChanged(true, "正在自动探测 WPM-PRO (192.168.4.100~107 / .1)...")

        pollJob = scope.launch {
            while (currentCoroutineContext().isActive && sessionGen.get() == gen) {
                val found = discoverFirstHost(gen)
                if (!currentCoroutineContext().isActive || sessionGen.get() != gen) break
                if (found != null) {
                    val (host, initialTelemetry) = found
                    val accepted = synchronized(stateLock) {
                        if (sessionGen.get() == gen) {
                            latestTelemetry = initialTelemetry
                            true
                        } else {
                            false
                        }
                    }
                    if (!accepted) break
                    listener.onWpmStatusChanged(true, "WPM-PRO 在线 ($host · HTTP GET)")
                    listener.onWpmTelemetry(initialTelemetry)
                    pollLockedHost(host, periodMs, expectedGen = gen)
                    if (!currentCoroutineContext().isActive || sessionGen.get() != gen) break
                    listener.onWpmStatusChanged(true, "WPM-PRO 连接丢失，重新探测 192.168.4.x...")
                } else {
                    listener.onWpmStatusChanged(true, "未发现 WPM-PRO，继续探测 192.168.4.x...")
                    delay(DISCOVERY_RETRY_MS)
                }
            }
        }
    }

    fun startHost(host: String, pollHz: Double = DEFAULT_POLL_HZ) {
        val cleanHost = WpmPowerParser.normalizeHost(host)
        if (cleanHost.isBlank()) {
            listener.onWpmStatusChanged(false, "WPM-PRO 主机地址无效")
            return
        }
        stopInternal(notify = false)
        val gen = sessionGen.incrementAndGet()
        registerWifiNetworkTracker()
        val periodMs = computePeriodMs(pollHz)
        synchronized(stateLock) {
            latestTelemetry = latestTelemetry.copy(online = false, host = cleanHost)
        }
        listener.onWpmStatusChanged(true, "正在连接 WPM-PRO ($cleanHost)...")

        pollJob = scope.launch {
            pollLockedHost(cleanHost, periodMs, expectedGen = gen, continueOnOffline = true)
        }
    }

    fun stop() {
        stopInternal(notify = true)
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

    private fun stopInternal(notify: Boolean) {
        sessionGen.incrementAndGet()
        pollJob?.cancel()
        pollJob = null
        unregisterWifiNetworkTracker()
        val offlineSnapshot = synchronized(stateLock) {
            val wasOnline = latestTelemetry.online
            val next = latestTelemetry.copy(online = false)
            latestTelemetry = next
            if (wasOnline) next else null
        }
        if (notify) {
            offlineSnapshot?.let { listener.onWpmTelemetry(it) }
            listener.onWpmStatusChanged(false, "WPM-PRO 已停止轮询")
        }
    }

    private suspend fun discoverFirstHost(expectedGen: Long): Pair<String, WpmPowerTelemetry>? {
        val primaryFound = probeHostGroup(PRIMARY_CANDIDATE_HOSTS, expectedGen)
        if (primaryFound != null) return primaryFound
        if (sessionGen.get() != expectedGen) return null
        return probeHostGroup(FALLBACK_CANDIDATE_HOSTS, expectedGen)
    }

    private suspend fun probeHostGroup(
        hosts: List<String>,
        expectedGen: Long
    ): Pair<String, WpmPowerTelemetry>? = coroutineScope {
        val results = hosts.map { candidate ->
            async(Dispatchers.IO) {
                if (!currentCoroutineContext().isActive || sessionGen.get() != expectedGen) return@async null
                val raw = httpGetState(candidate) ?: return@async null
                if (!currentCoroutineContext().isActive || sessionGen.get() != expectedGen) return@async null
                val prev = synchronized(stateLock) {
                    if (sessionGen.get() != expectedGen) {
                        null
                    } else if (latestTelemetry.host == candidate) {
                        latestTelemetry
                    } else {
                        WpmPowerTelemetry(host = candidate)
                    }
                } ?: return@async null
                val parsed = WpmPowerParser.parseStateJson(candidate, raw, prev) ?: return@async null
                candidate to parsed
            }
        }.awaitAll()
        results.firstOrNull { it != null }
    }

    private suspend fun pollLockedHost(
        host: String,
        periodMs: Long,
        expectedGen: Long,
        continueOnOffline: Boolean = false
    ) {
        var consecutiveErrors = 0
        var wasOnline = synchronized(stateLock) { latestTelemetry.online && latestTelemetry.host == host }

        while (currentCoroutineContext().isActive && sessionGen.get() == expectedGen) {
            val startedMs = android.os.SystemClock.elapsedRealtime()
            val raw = httpGetState(host)
            if (!currentCoroutineContext().isActive || sessionGen.get() != expectedGen) return

            val parsed = if (raw != null) {
                synchronized(stateLock) {
                    if (sessionGen.get() != expectedGen) {
                        null
                    } else {
                        val base = if (latestTelemetry.host == host) latestTelemetry else WpmPowerTelemetry(host = host)
                        WpmPowerParser.parseStateJson(host, raw, base)?.also { latestTelemetry = it }
                    }
                }
            } else {
                null
            }

            if (!currentCoroutineContext().isActive || sessionGen.get() != expectedGen) return

            if (parsed != null) {
                consecutiveErrors = 0
                if (!wasOnline) {
                    wasOnline = true
                    listener.onWpmStatusChanged(true, "WPM-PRO 在线 ($host · HTTP GET)")
                }
                listener.onWpmTelemetry(parsed)
            } else {
                consecutiveErrors++
                if (consecutiveErrors >= OFFLINE_ERROR_THRESHOLD) {
                    if (wasOnline) {
                        wasOnline = false
                        val offline = synchronized(stateLock) {
                            if (sessionGen.get() != expectedGen) {
                                null
                            } else {
                                latestTelemetry.copy(online = false).also { latestTelemetry = it }
                            }
                        } ?: return
                        listener.onWpmTelemetry(offline)
                        listener.onWpmStatusChanged(true, "WPM-PRO 离线重连中 ($host)...")
                    }
                    if (!continueOnOffline && consecutiveErrors >= AUTO_REDISCOVER_THRESHOLD) {
                        return
                    }
                }
            }

            val elapsedMs = android.os.SystemClock.elapsedRealtime() - startedMs
            val waitMs = (periodMs - elapsedMs).coerceAtLeast(25L)
            delay(waitMs)
        }
    }

    private fun httpGetState(host: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http://$host/api/state")
            val wifiNet = findActiveWifiNetwork()
            val opened = if (wifiNet != null) {
                runCatching { wifiNet.openConnection(url, Proxy.NO_PROXY) }.getOrNull()
                    ?: url.openConnection(Proxy.NO_PROXY)
            } else {
                url.openConnection(Proxy.NO_PROXY)
            }
            conn = (opened as? HttpURLConnection) ?: return null
            conn.requestMethod = "GET"
            conn.connectTimeout = HTTP_TIMEOUT_MS
            conn.readTimeout = HTTP_TIMEOUT_MS
            conn.useCaches = false
            conn.doInput = true
            conn.doOutput = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("Connection", "close")
            if (conn.responseCode !in 200..299) return null

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder(512)
                val buf = CharArray(1024)
                var total = 0
                while (total < MAX_RESPONSE_CHARS) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                    total += n
                }
                sb.toString()
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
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

    private fun computePeriodMs(pollHz: Double): Long =
        (1000.0 / pollHz.coerceIn(0.5, 20.0)).roundToLong().coerceAtLeast(50L)

    companion object {
        private const val DEFAULT_POLL_HZ = 5.0
        private const val HTTP_TIMEOUT_MS = 900
        private const val DISCOVERY_RETRY_MS = 1800L
        private const val OFFLINE_ERROR_THRESHOLD = 5
        private const val AUTO_REDISCOVER_THRESHOLD = 15
        private const val MAX_RESPONSE_CHARS = 16384
        private val PRIMARY_CANDIDATE_HOSTS = (100..107).map { "192.168.4.$it" }
        private val FALLBACK_CANDIDATE_HOSTS = listOf("192.168.4.1")
    }
}
