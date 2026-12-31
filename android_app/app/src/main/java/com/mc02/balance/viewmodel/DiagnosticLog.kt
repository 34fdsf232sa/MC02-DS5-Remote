package com.mc02.balance.viewmodel

import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.protocol.*
import com.mc02.balance.recording.SessionRecorder
import com.mc02.balance.transport.WpmPowerTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Mc02CliStatus(
    val profile: String = "",
    val profileDefaultS: Int = 0,
    val standupMode: String = "",
    val rlMode: String = "",
    val rlFault: String = "",
    val lastFault: String = "",
    val stopIncomplete: Boolean = false,
    val disableTxFails: Long = 0L,
    val updatedTime: String = ""
)

class DiagnosticLog(dir: File) {
    data class Snapshot(
        val lines: List<String>,
        val buses: List<String>,
        val ack: String,
        val recording: Boolean,
        val notice: String,
        val invalid: Long,
        val cliStatus: Mc02CliStatus? = null
    )
    val recorder = SessionRecorder(dir)
    private val _cliStatus = MutableStateFlow<Mc02CliStatus?>(null)
    val cliStatus: StateFlow<Mc02CliStatus?> = _cliStatus.asStateFlow()
    private var connectedMode: String? = null
    private val lines = ArrayDeque<String>()
    private val buses = sortedMapOf<String, String>()
    private val partial = ByteArrayOutputStream()
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val busPattern = Regex("FDCAN([123]):.*?TEC=(\\d+) REC=(\\d+) LEC=(\\d+)(?: BO=(\\d+) EP=(\\d+) EW=(\\d+))?")
    private val secret = Regex("(?i)password|passwd|secret|token|密码|psk|authorization|credential|api[_ -]?key")
    private var skipLine = false
    private var cliSeq: Int? = null
    private var tlmSeq: Int? = null
    private var lastStatus = ""
    private var lastFeedback: List<String>? = null
    private var lastSample = 0L
    private var lastAck = ""
    private var lastWpmOnline = false
    private var lastWpmProtectFlags = 0
    private var lastWpmSagWarn = false
    private var lastWpmLogNs = 0L
    private var recording = false
    private var manualRecording = false
    private var closed = false
    private var invalid = 0L
    private val requests = mutableMapOf<Int, Long>()
    @Synchronized fun blocked(message: String) = event("BUS $message")

    @Synchronized fun feedback(waiting: List<String>) {
        if (waiting == lastFeedback) return
        lastFeedback = waiting
        event(if (waiting.isEmpty()) "BUS 7/7 有效反馈" else "BUS WAIT：${waiting.joinToString("、")}")
    }

    @Synchronized fun frameErrors(count: Long) {
        invalid += count
        event("APP 帧解析失败 +$count total=$invalid（含长度、类型、CRC）")
    }

    @Synchronized fun snapshot(): Snapshot {
        val status = recorder.state.value
        return Snapshot(lines.reversed(), buses.values.toList(), lastAck,
            status.active != null, status.error.ifEmpty { status.notice }, invalid, _cliStatus.value)
    }

    @Synchronized fun retryRecording() {
        if ((connectedMode != null || manualRecording) && recorder.state.value.error.isNotEmpty()) record(true)
    }

    @Synchronized fun startManualRecording(mode: String = "MANUAL") {
        if (closed) return
        manualRecording = true
        record(true, connectedMode ?: mode)
    }

    @Synchronized fun stopManualRecording() {
        manualRecording = false
        record(false)
    }

    @Synchronized fun addMarker(label: String) {
        val clean = label.trim()
        if (closed || clean.isEmpty()) return
        if (lines.size >= 300) lines.removeFirst()
        lines.addLast("${LocalDateTime.now().format(stamp)} MARKER $clean")
        recorder.addMarker(clean)
    }

    @Synchronized fun recordDs5BtDropped(
        source: String,
        armed: Boolean,
        rlMode: Int,
        lastBatteryRaw: Int,
        picoFlags: Int
    ) {
        if (closed) return
        val line = "DS5_BT_DROPPED source=$source armed=${if (armed) 1 else 0} rl_mode=$rlMode last_bat=$lastBatteryRaw pico_flags=0x${picoFlags.toString(16).uppercase(Locale.US)}"
        event(line)
        recorder.addMarker(BridgeProtocol.DS5_BT_DROPPED_MARKER)
    }

    fun setAutoRecord(enabled: Boolean) = recorder.setAutoRecord(enabled)

    fun setRecordSim(enabled: Boolean) = recorder.setRecordSim(enabled)

    fun setSlimLogOnly(enabled: Boolean) = recorder.setSlimLogOnly(enabled)

    fun updateKinematics(left: ClosedChainLegPose, right: ClosedChainLegPose) {
        if (closed) return
        recorder.updateKinematics(left, right)
    }

    private fun shouldAutoRecord(mode: String): Boolean {
        val state = recorder.state.value
        if (!state.autoRecordEnabled) return false
        return mode == "BLE_GATT" || mode == "WIFI_UDP" || (mode == "DEMO_SIM" && state.recordSimEnabled)
    }

    private fun record(enable: Boolean, modeOverride: String? = null) {
        if (closed) return
        val retry = enable && recorder.state.value.error.isNotEmpty()
        if (enable == recording && !retry) return
        if (enable) {
            recording = true
            recorder.start(modeOverride ?: connectedMode ?: "MANUAL")
            event("REC 开始")
        } else {
            event("REC 停止")
            recording = false
            recorder.stop()
        }
    }

    fun export(open: () -> OutputStream?) = recorder.export(null, false, open)

    private fun event(text: String, frame: ParsedDownlinkFrame? = null,
                      request: Pair<Int, Int>? = null, display: Boolean = true) {
        if (display) {
            if (lines.size >= 300) lines.removeFirst()
            lines.addLast("${LocalDateTime.now().format(stamp)} $text")
        }
        if (recording) recorder.append(text, frame, request)
    }

    @Synchronized fun close() {
        manualRecording = false
        record(false)
        closed = true
        recorder.close()
    }

    @Synchronized fun connection(mode: String, connected: Boolean) {
        if (closed) return
        if (!connected && connectedMode != null && connectedMode != mode) return
        if (connected && connectedMode != mode) {
            if (connectedMode != null && !manualRecording) record(false)
            connectedMode = mode
            if (shouldAutoRecord(mode)) record(true, mode)
        }
        event("LINK $mode ${if (connected) "已连接" else "断开 / 等待"}")
        if (!connected) {
            if (connectedMode != null && !manualRecording) record(false)
            connectedMode = null
            partial.reset(); skipLine = false; cliSeq = null; tlmSeq = null
            requests.clear(); invalid = 0L
            buses.clear(); lastStatus = ""; lastAck = ""; lastFeedback = null
            _cliStatus.value = null
        }
    }

    @Synchronized fun request(raw: ByteArray, mode: String) {
        if (raw.size < 5) return
        val key = ((raw[3].toInt() and 255) shl 8) or (raw[4].toInt() and 255)
        if (mode != "DISCONNECTED") requests[key] = System.nanoTime()
        val seq = key shr 8
        val cmd = key and 255
        event("请求 $mode seq=$seq cmd=$cmd", request = seq to cmd)
    }

    @Synchronized fun receive(frame: ParsedDownlinkFrame) {
        when (frame) {
            is TerminalChunk -> terminal(frame)
            is AckFrame -> {
                val start = requests.remove((frame.seq shl 8) or frame.cmdId)
                val elapsed = start?.let { (System.nanoTime() - it) / 1_000_000L }
                val delayText = if (elapsed != null && elapsed in 0L..30000L) "往返 ${elapsed}ms" else "无近期匹配请求"
                lastAck = "$delayText ${LocalDateTime.now().toLocalTime().withNano(0)} seq=${frame.seq} cmd=${frame.cmdId} ${BridgeProtocol.cmdName(frame.cmdId)} status=${frame.status} ${frame.statusMessage}"
                event("APP ACK $lastAck result=${frame.resultI16.joinToString()} detail=0x${frame.detailU32.toString(16)}", frame)
            }
            is TelemetryFrame -> {
                feedback(BusMonitor.waitingFor(true, frame))
                val status = "mask=0x${frame.motorOnlineMask.toString(16)} flags=${frame.statusFlags} fault=${frame.rlFault}"
                val gap = tlmSeq?.let { (it + 1) % 256 != frame.seq } == true
                val now = System.nanoTime()
                val display = gap || status != lastStatus || now - lastSample >= 1_000_000_000L
                if (display) lastSample = now
                event("TLM ${if (gap) "序号跳变 $tlmSeq→" else ""}${frame.seq} uptime=${frame.uptimeMs}ms $status",
                    frame, display = display)
                tlmSeq = frame.seq
                lastStatus = status
            }
            is TelemetryExtFrame -> event(
                "EXT seq=${frame.seq} phase=${StandupPhase.fromId(frame.standupPhase).label} " +
                    "mode=${StandupMode.fromId(frame.standupMode).code} " +
                    "chassis=${ChassisMode.fromId(frame.chassisMode).label} " +
                    "bat=${"%.2f".format(Locale.US, frame.batteryV)}V",
                frame,
                display = false
            )
            is BridgeStatusFrame -> event(
                "PICO uptime=${frame.picoUptimeMs}ms flags=${frame.bridgeFlags} RX=${frame.mc02RxFramesLo} TX=${frame.uartTxFramesLo}",
                frame, display = frame.seq % 5 == 0
            )
            is KeymapWirePayload -> event("KEYMAP seq=${frame.seq} bytes=${frame.payload64.size}", frame)
        }
    }
    private fun terminal(chunk: TerminalChunk) {
        if (cliSeq?.let { (it + 1) % 256 != chunk.seq } == true) {
            event("CLI 分片不连续 $cliSeq→${chunk.seq}，跳过残行")
            partial.reset(); skipLine = true
        }
        cliSeq = chunk.seq
        for (byte in chunk.bytes) {
            if (byte.toInt() == 10 || byte.toInt() == 13) {
                if (!skipLine && partial.size() > 0) parseLine(partial.toByteArray().decodeToString())
                partial.reset(); skipLine = false
            } else if (!skipLine) {
                if (partial.size() >= 2048) { skipLine = true; event("CLI 行过长，已忽略") }
                else partial.write(byte.toInt())
            }
        }
    }
    @Synchronized fun receiveWpmPower(power: WpmPowerTelemetry) {
        if (closed) return
        recorder.updateWpmPower(power)

        if (power.online && !lastWpmOnline) {
            event(
                "WPM ONLINE host=${power.host} V=${"%.2f".format(Locale.US, power.voltageV)}V " +
                    "out=${if (power.outputOn) 1 else 0} wifi=${power.wifiMode.ifBlank { "-" }}"
            )
        } else if (!power.online && lastWpmOnline) {
            event("WPM OFFLINE host=${power.host}")
        }
        lastWpmOnline = power.online

        val protectFlags = (if (power.protectOtp) 1 else 0) or
            (if (power.protectOvp) 2 else 0) or
            (if (power.protectUvp) 4 else 0) or
            (if (power.protectOcp) 8 else 0)
        if (power.online && power.hasAnyProtectTrip && protectFlags != lastWpmProtectFlags) {
            val trips = buildList {
                if (power.protectOtp) add("OTP")
                if (power.protectOvp) add("OVP")
                if (power.protectUvp) add("UVP")
                if (power.protectOcp) add("OCP")
            }.joinToString("+")
            event(
                "WPM PROTECT TRIP host=${power.host} flags=$trips " +
                    "V=${"%.2f".format(Locale.US, power.voltageV)}V I=${"%.2f".format(Locale.US, power.currentA)}A"
            )
        }
        lastWpmProtectFlags = if (power.online) protectFlags else 0

        val sagWarn = power.online && power.busSagPct >= 10f
        if (sagWarn && !lastWpmSagWarn) {
            event(
                "WPM BUS SAG >= 10% (${"%.1f".format(Locale.US, power.busSagPct)}%) " +
                    "V=${"%.2f".format(Locale.US, power.voltageV)}V base=${"%.2f".format(Locale.US, power.baselineVoltageV)}V"
            )
        }
        lastWpmSagWarn = sagWarn

        if (power.online && !recorder.state.value.slimLogOnly) {
            val now = System.nanoTime()
            if (now - lastWpmLogNs >= 1_000_000_000L) {
                lastWpmLogNs = now
                event(
                    "WPM ${"%.2f".format(Locale.US, power.voltageV)}V " +
                        "${"%.2f".format(Locale.US, power.currentA)}A " +
                        "${"%.1f".format(Locale.US, power.powerW)}W " +
                        "sag=${"%.1f".format(Locale.US, power.busSagPct)}% " +
                        "T=${"%.1f".format(Locale.US, power.boardTempC)}C"
                )
            }
        }
    }

    private fun parseLine(raw: String) {
        val line = raw.filterNot { it.isISOControl() }
        if (secret.containsMatchIn(line)) return
        event("CLI $line")
        tryParseCliStatusJson(line)?.let { parsed ->
            _cliStatus.value = parsed
        }
        val g = busPattern.find(line)?.groupValues ?: return
        val lec = listOf("无错误", "填充错误", "格式错误", "ACK 错误", "Bit1 错误", "Bit0 错误", "CRC 错误", "无新变化").getOrNull(g[4].toIntOrNull() ?: -1) ?: "未知"
        val flags = if (g[5].isEmpty()) "BO/EP/EW 未上报" else "BO=${g[5]} EP=${g[6]} EW=${g[7]}"
        buses[g[1]] = "${LocalDateTime.now().toLocalTime().withNano(0)} FDCAN${g[1]}  TEC=${g[2]} REC=${g[3]} LEC=${g[4]} ($lec) $flags"
    }

    private fun tryParseCliStatusJson(line: String): Mc02CliStatus? {
        val start = line.indexOf('{')
        val end = line.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val json = line.substring(start, end + 1)
        if (!json.contains("\"profile\"") && !json.contains("\"rl_mode\"")) return null

        val profile = jsonStringField(json, "profile") ?: ""
        val profileDefaultS = jsonIntField(json, "profile_default_s") ?: 0
        val standupMode = jsonStringField(json, "standup_mode")
            ?: jsonIntField(json, "standup_mode")?.let { StandupMode.fromId(it).code }
            ?: ""
        val rlMode = jsonStringField(json, "rl_mode")
            ?: jsonIntField(json, "rl_mode_id")?.let { BridgeProtocol.rlModeName(it) }
            ?: ""
        val rlFault = jsonStringField(json, "rl_fault") ?: ""
        val lastFault = jsonStringField(json, "last_fault") ?: ""
        val stopIncomplete = jsonBoolOrIntField(json, "stop_incomplete") ?: false
        val disableTxFails = jsonLongField(json, "disable_tx_fails") ?: 0L
        val updatedTime = LocalDateTime.now().toLocalTime().withNano(0).toString()

        return Mc02CliStatus(
            profile = profile,
            profileDefaultS = profileDefaultS,
            standupMode = standupMode,
            rlMode = rlMode,
            rlFault = rlFault,
            lastFault = lastFault,
            stopIncomplete = stopIncomplete,
            disableTxFails = disableTxFails,
            updatedTime = updatedTime
        )
    }

    private fun jsonStringField(json: String, key: String): String? {
        val q = '"'
        val regex = Regex("""$q${Regex.escape(key)}$q\s*:\s*$q((?:\\.|[^"\\])*)$q""")
        return regex.find(json)?.groupValues?.get(1)
    }

    private fun jsonIntField(json: String, key: String): Int? =
        jsonLongField(json, key)?.toInt()

    private fun jsonLongField(json: String, key: String): Long? {
        val q = '"'
        val regex = Regex("""$q${Regex.escape(key)}$q\s*:\s*(-?\d+)""")
        return regex.find(json)?.groupValues?.get(1)?.toLongOrNull()
    }

    private fun jsonBoolOrIntField(json: String, key: String): Boolean? {
        val q = '"'
        val regex = Regex("""$q${Regex.escape(key)}$q\s*:\s*(true|false|-?\d+)""")
        val raw = regex.find(json)?.groupValues?.get(1) ?: return null
        return when (raw) {
            "true" -> true
            "false" -> false
            else -> (raw.toLongOrNull() ?: 0L) != 0L
        }
    }
}
