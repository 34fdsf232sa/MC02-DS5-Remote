package com.mc02.balance.recording

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.ParsedDownlinkFrame
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.TelemetryFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class Recording(val id: String, val bytes: Long, val hasCsv: Boolean)

data class RecorderState(
    val active: String? = null,
    val samples: Long = 0,
    val picoFrames: Long = 0,
    val sessions: List<Recording> = emptyList(),
    val notice: String = "",
    val error: String = "",
    val exporting: Boolean = false
)

/** All mutations of the file pair are ordered on a single worker, independent of UI sampling. */
class SessionRecorder(private val root: File) {
    private val dir = File(root, "recordings")
    private val io = Executors.newSingleThreadScheduledExecutor()
    private val exports = Executors.newSingleThreadExecutor()
    private val mutable = MutableStateFlow(RecorderState())
    val state = mutable.asStateFlow()
    private var closed = false
    private var writer: Session? = null
    private val fileTime = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
    private val lineTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val zone = ZoneId.systemDefault()

    init {
        io.execute { refresh() }
        io.scheduleWithFixedDelay({
            writer?.let { session ->
                write(session) {
                    session.flush()
                    mutable.update { it.copy(samples = session.samples, picoFrames = session.picoFrames) }
                }
            }
        }, 500, 500, TimeUnit.MILLISECONDS)
    }

    private inner class Session(val id: String, val startNs: Long) {
        var log: BufferedWriter? = null
        var csv: BufferedWriter? = null
        var samples = 0L
        var picoFrames = 0L
        var bridgeRow = SensorColumns.emptyBridge
        var lastRequest: Pair<Int, Int>? = null
        var lastAck: AckFrame? = null

        fun open() {
            check(dir.isDirectory || dir.mkdirs()) { "无法创建记录目录" }
            log = File(dir, "$id.log").bufferedWriter()
            csv = File(dir, "$id.csv").bufferedWriter()
            csv!!.appendLine(SensorColumns.header)
        }

        fun flush() {
            log?.flush()
            csv?.flush()
        }

        fun close() {
            try { log?.close() } finally { csv?.close() }
        }
    }

    private fun refresh() {
        val files = dir.listFiles().orEmpty().filter { it.extension == "log" }
            .sortedByDescending { it.name }.map { log ->
                val csv = File(dir, "${log.nameWithoutExtension}.csv")
                Recording(log.nameWithoutExtension, log.length() + csv.length(), csv.isFile)
            }.toMutableList()
        val legacy = File(root, "diagnostics.log")
        if (legacy.isFile) files.add(Recording("diagnostics", legacy.length(), false))
        mutable.update { it.copy(sessions = files) }
    }

    private fun write(session: Session, task: () -> Unit) {
        try {
            task()
        } catch (e: Exception) {
            runCatching { session.close() }
            writer = null
            mutable.update { it.copy(active = null, error = "录制中断，已保留写入的文件。 ${e.message}") }
            refresh()
        }
    }

    @Synchronized fun start(mode: String) {
        if (closed) return
        val now = Instant.now().atZone(zone)
        val id = "MC02-${fileTime.format(now)}-${mode}-${UUID.randomUUID().toString().take(8)}"
        val startNs = System.nanoTime()
        io.execute {
            if (writer != null) return@execute
            val session = Session(id, startNs)
            write(session) {
                session.open()
                writer = session
                mutable.update { it.copy(active = id, samples = 0, picoFrames = 0, notice = "", error = "") }
                refresh()
            }
        }
    }

    @Synchronized fun stop() {
        if (closed) return
        io.execute {
            val session = writer ?: return@execute
            write(session) {
                session.close()
                writer = null
                mutable.update { it.copy(active = null, samples = session.samples, picoFrames = session.picoFrames) }
                refresh()
            }
        }
    }

    @Synchronized fun append(text: String, frame: ParsedDownlinkFrame? = null, request: Pair<Int, Int>? = null) {
        if (closed) return
        val epoch = System.currentTimeMillis()
        val ns = System.nanoTime()
        io.execute {
            val session = writer ?: return@execute
            write(session) {
                val log = checkNotNull(session.log)
                log.append(lineTime.format(Instant.ofEpochMilli(epoch).atZone(zone))).append(' ').append(text)
                if (request != null) session.lastRequest = request
                when (frame) {
                    is TelemetryFrame -> {
                        val seconds = (ns - session.startNs) / 1e9
                        val values = SensorColumns.values(frame, epoch, seconds, session.lastRequest, session.lastAck)
                        log.append(SensorColumns.namedValues(values))
                        checkNotNull(session.csv).append(values.joinToString(",") { it?.toString().orEmpty() })
                            .append(',').appendLine(session.bridgeRow)
                        session.samples++
                    }
                    is BridgeStatusFrame -> {
                        val values = SensorColumns.picoValues(frame, epoch)
                        session.bridgeRow = values.joinToString(",")
                        log.append(SensorColumns.namedValues(values, pico = true))
                        session.picoFrames++
                    }
                    is AckFrame -> session.lastAck = frame
                    else -> Unit
                }
                log.newLine()
            }
        }
    }

    // Snapshot the length after queued writes, then copy only that prefix on a separate worker.
    @Synchronized fun export(id: String?, csv: Boolean, open: () -> OutputStream?,
                             finished: (String?) -> Unit = {}) {
        if (closed || state.value.exporting) {
            finished("已有导出任务")
            return
        }
        mutable.update { it.copy(exporting = true, notice = "") }
        io.execute {
            try {
                writer?.let { session -> write(session) { session.flush() } }
                val snapshot = state.value
                val key = id ?: snapshot.active ?: snapshot.sessions.firstOrNull()?.id
                val entry = requireNotNull(snapshot.sessions.find { it.id == key }) { "尚无录制文件" }
                require(!csv || entry.hasCsv) { "旧版日志没有逐帧 CSV" }
                val file = when {
                    key == "diagnostics" -> File(root, "diagnostics.log")
                    csv -> File(dir, "$key.csv")
                    else -> File(dir, "$key.log")
                }
                val size = file.length()
                val input = file.inputStream()
                exports.execute {
                    val error = runCatching {
                        input.use { source ->
                            requireNotNull(open()) { "无法打开导出位置" }.use { output ->
                                val buffer = ByteArray(65536)
                                var remaining = size
                                while (remaining > 0) {
                                    val n = source.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                                    check(n > 0) { "读取记录中断" }
                                    output.write(buffer, 0, n)
                                    remaining -= n
                                }
                            }
                        }
                    }.exceptionOrNull()
                    exportResult(error, finished)
                }
            } catch (e: Exception) {
                exportResult(e, finished)
            }
        }
    }

    private fun exportResult(error: Throwable?, finished: (String?) -> Unit) {
        val failure = error?.let { "导出失败：${it.message}" }
        mutable.update { it.copy(exporting = false, notice = failure ?: "已导出记录") }
        finished(failure)
    }

    @Synchronized fun delete(id: String) {
        if (closed) return
        io.execute {
            val entry = state.value.sessions.find { it.id == id } ?: return@execute
            if (id == writer?.id) return@execute
            val files = if (entry.id == "diagnostics") listOf(File(root, "diagnostics.log"))
                        else listOf(File(dir, "$id.csv"), File(dir, "$id.log"))
            val ok = files.all { !it.exists() || it.delete() }
            mutable.update { it.copy(notice = if (ok) "记录已删除" else "删除失败") }
            refresh()
        }
    }

    @Synchronized fun close() {
        if (closed) return
        stop()
        closed = true
        io.execute { exports.shutdown() }
        io.shutdown()
    }
}
