package com.mc02.balance.viewmodel

import com.mc02.balance.protocol.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

class DiagnosticLog(dir: File) {
    data class Snapshot(val lines: List<String>, val buses: List<String>, val ack: String,
                        val recording: Boolean, val notice: String, val invalid: Long)
    private val file = File(dir, "diagnostics.log")
    private val io = Executors.newSingleThreadExecutor()
    private val slots = Semaphore(512)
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
    private var lastSample = 0L
    private var lastAck = ""
    private var recording = false
    private var notice = ""
    private var closed = false
    private var dropped = 0
    private var invalid = 0L
    private val requests = mutableMapOf<Int, Long>()
    @Synchronized fun frameErrors(count: Long) {
        invalid += count
        event("APP 帧解析失败 +$count total=$invalid（含长度、类型、CRC）")
    }

    @Synchronized fun snapshot() = Snapshot(lines.reversed(), buses.values.toList(), lastAck, recording, notice, invalid)
    @Synchronized fun record(enable: Boolean) {
        if (closed || enable == recording) return
        if (enable) {
            recording = true
            notice = ""
            dropped = 0
            event("REC 开始")
        } else {
            event("REC 停止")
            recording = false
        }
    }

    // Disk I/O never runs on a BLE callback. Export is serialized with pending writes.
    @Synchronized fun export(open: () -> OutputStream?) {
        if (closed || recording) return
        io.execute {
            val result = runCatching {
                check(file.isFile) { "尚无录制文件" }
                requireNotNull(open()).use { out -> file.inputStream().use { it.copyTo(out) } }
                "已导出本地日志"
            }.getOrElse { "导出失败：${it.message}" }
            synchronized(this) { notice = result }
        }
    }

    private fun event(text: String) {
        val line = "${LocalDateTime.now().format(stamp)} $text"
        if (lines.size >= 300) lines.removeFirst()
        lines.addLast(line)
        if (!recording || closed) return
        if (!slots.tryAcquire()) {
            notice = "写入拥堵，未保存 ${++dropped} 行"
            return
        }
        io.execute {
            try {
                if (file.length() >= 8L * 1024 * 1024) throw IllegalStateException("日志已达 8 MiB，请导出后清空")
                file.appendText("$line\n")
            } catch (e: Exception) {
                synchronized(this) { recording = false; notice = "录制停止：${e.message}" }
            } finally { slots.release() }
        }
    }

    @Synchronized fun clearFile() {
        if (closed || recording) return
        io.execute {
            val ok = !file.exists() || file.delete()
            synchronized(this) { notice = if (ok) "本地录制已清空" else "清空失败" }
        }
    }
    @Synchronized fun close() { record(false); closed = true; io.shutdown() }

    @Synchronized fun connection(mode: String, connected: Boolean) {
        event("LINK $mode ${if (connected) "已连接" else "断开 / 等待"}")
        if (!connected) {
            partial.reset(); skipLine = false; cliSeq = null; tlmSeq = null
            requests.clear(); invalid = 0L
            buses.clear(); lastStatus = ""; lastAck = ""
        }
    }
    @Synchronized fun request(raw: ByteArray, mode: String) {
        if (raw.size < 5) return
        val key = ((raw[3].toInt() and 255) shl 8) or (raw[4].toInt() and 255)
        if (mode != "DISCONNECTED") requests[key] = System.nanoTime()
        event("请求 $mode seq=${raw[3].toInt() and 255} cmd=${raw[4].toInt() and 255}")
    }
    @Synchronized fun receive(frame: ParsedDownlinkFrame) {
        when (frame) {
            is TerminalChunk -> terminal(frame)
            is AckFrame -> {
                val start = requests.remove((frame.seq shl 8) or frame.cmdId)
                val elapsed = start?.let { (System.nanoTime() - it) / 1_000_000L }
                val delayText = if (elapsed != null && elapsed in 0L..30000L) "往返 ${elapsed}ms" else "无近期匹配请求"
                lastAck = "$delayText ${LocalDateTime.now().toLocalTime().withNano(0)} seq=${frame.seq} cmd=${frame.cmdId} ${BridgeProtocol.cmdName(frame.cmdId)} status=${frame.status} ${BridgeProtocol.ackStatusMessage(frame.status)}"
                event("APP ACK $lastAck result=${frame.resultI16.joinToString()} detail=0x${frame.detailU32.toString(16)}")
            }
            is TelemetryFrame -> {
                val status = "mask=0x${frame.motorOnlineMask.toString(16)} flags=${frame.statusFlags} fault=${frame.rlFault}"
                val gap = tlmSeq?.let { (it + 1) % 256 != frame.seq } == true
                val now = System.nanoTime()
                if (gap || status != lastStatus || now - lastSample >= 1_000_000_000L) {
                    event("TLM ${if (gap) "序号跳变 $tlmSeq→" else ""}${frame.seq} uptime=${frame.uptimeMs}ms $status")
                    lastSample = now
                }
                tlmSeq = frame.seq; lastStatus = status
            }
            is BridgeStatusFrame -> if (recording && frame.seq % 5 == 0)
                event("PICO uptime=${frame.picoUptimeMs}ms flags=${frame.bridgeFlags} RX=${frame.mc02RxFramesLo} TX=${frame.uartTxFramesLo}")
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
