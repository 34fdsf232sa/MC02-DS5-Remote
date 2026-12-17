package com.mc02.balance.viewmodel

import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.protocol.*
import com.mc02.balance.recording.SessionRecorder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class DiagnosticLog(dir: File) {
    data class Snapshot(val lines: List<String>, val buses: List<String>, val ack: String,
                        val recording: Boolean, val notice: String, val invalid: Long)
    val recorder = SessionRecorder(dir)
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
            status.active != null, status.error.ifEmpty { status.notice }, invalid)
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
                lastAck = "$delayText ${LocalDateTime.now().toLocalTime().withNano(0)} seq=${frame.seq} cmd=${frame.cmdId} ${BridgeProtocol.cmdName(frame.cmdId)} status=${frame.status} ${BridgeProtocol.ackStatusMessage(frame.status, frame.detailU32)}"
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
    private fun parseLine(raw: String) {
        val line = raw.filterNot { it.isISOControl() }
        if (secret.containsMatchIn(line)) return
        event("CLI $line")
        val g = busPattern.find(line)?.groupValues ?: return
        val lec = listOf("无错误", "填充错误", "格式错误", "ACK 错误", "Bit1 错误", "Bit0 错误", "CRC 错误", "无新变化").getOrNull(g[4].toIntOrNull() ?: -1) ?: "未知"
        val flags = if (g[5].isEmpty()) "BO/EP/EW 未上报" else "BO=${g[5]} EP=${g[6]} EW=${g[7]}"
        buses[g[1]] = "${LocalDateTime.now().toLocalTime().withNano(0)} FDCAN${g[1]}  TEC=${g[2]} REC=${g[3]} LEC=${g[4]} ($lec) $flags"
    }
}
