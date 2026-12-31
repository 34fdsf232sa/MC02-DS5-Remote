package com.mc02.balance.recording

import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.ParsedDownlinkFrame
import com.mc02.balance.protocol.TelemetryExtFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.WpmPowerTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class Recording(
    val id: String,
    val bytes: Long,
    val hasCsv: Boolean,
    val csvBytes: Long = 0L,
    val logBytes: Long = 0L,
    val sampleCount: Long = 0L,
    val lastModifiedMs: Long = 0L
)

data class RenameResult(
    val ok: Boolean,
    val newId: String?,
    val error: String?
)

data class RecorderState(
    val active: String? = null,
    val samples: Long = 0L,
    val extFrames: Long = 0L,
    val picoFrames: Long = 0L,
    val bytesWritten: Long = 0L,
    val elapsedMs: Long = 0L,
    val writeHz: Int = 0,
    val writeBytesPerSec: Long = 0L,
    val freeStorageBytes: Long = 0L,
    val lowStorageWarning: Boolean = false,
    val autoRecordEnabled: Boolean = true,
    val recordSimEnabled: Boolean = false,
    val slimLogOnly: Boolean = false,
    val lastMarker: String = "",
    val sessions: List<Recording> = emptyList(),
    val notice: String = "",
    val error: String = "",
    val exporting: Boolean = false,
    val exportProgress: Float? = null,
    val wpmSamples: Long = 0L
)

/**
 * Unlimited streaming sensor CSV + diagnostic event recorder.
 * All file mutations run sequentially on a single worker thread in O(1) RAM.
 */
class SessionRecorder(private val root: File) {
    private val dir = File(root, "recordings")
    private val io = Executors.newSingleThreadScheduledExecutor()
    private val exports = Executors.newSingleThreadExecutor()
    private val mutable = MutableStateFlow(RecorderState())
    val state = mutable.asStateFlow()

    @Volatile var onSessionStateChanged: ((String?) -> Unit)? = null
    @Volatile private var slimLogOnly = false
    private var closed = false
    private var writer: Session? = null
    private val cachedSampleCounts = HashMap<String, Pair<Long, Long>>()
    private val fileTime = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
    private val lineTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val zone = ZoneId.systemDefault()

    init {
        io.execute { refresh() }
        io.scheduleWithFixedDelay({
            writer?.let { session ->
                write(session) {
                    session.flush()
                    val nowNs = System.nanoTime()
                    val currentBytes = session.currentBytes()
                    val dtNs = nowNs - session.lastMetricNs
                    val dSamples = session.samples - session.lastMetricSamples
                    val dBytes = (currentBytes - session.lastMetricBytes).coerceAtLeast(0L)
                    val writeHz = if (dtNs > 0L) ((dSamples * 1_000_000_000.0) / dtNs).roundToInt() else 0
                    val writeBps = if (dtNs > 0L) ((dBytes * 1_000_000_000.0) / dtNs).roundToLong() else 0L
                    session.lastMetricNs = nowNs
                    session.lastMetricSamples = session.samples
                    session.lastMetricBytes = currentBytes
                    val elapsedMs = ((nowNs - session.startNs) / 1_000_000L).coerceAtLeast(0L)
                    val free = computeFreeStorageBytes()
                    mutable.update {
                        it.copy(
                            samples = session.samples,
                            extFrames = session.extFrames,
                            picoFrames = session.picoFrames,
                            wpmSamples = session.wpmSamples,
                            bytesWritten = currentBytes,
                            elapsedMs = elapsedMs,
                            writeHz = writeHz,
                            writeBytesPerSec = writeBps,
                            freeStorageBytes = free,
                            lowStorageWarning = isLowStorage(free)
                        )
                    }
                }
            }
        }, 500, 500, TimeUnit.MILLISECONDS)
    }

    private inner class Session(val id: String, val startNs: Long) {
        val logFile = File(dir, "$id.log")
        val csvFile = File(dir, "$id.csv")
        var log: BufferedWriter? = null
        var csv: BufferedWriter? = null
        var samples = 0L
        var extFrames = 0L
        var picoFrames = 0L
        var wpmSamples = 0L
        var bridgeRow = SensorColumns.emptyBridge
        var extRow = SensorColumns.emptyExt
        var wpmRow = SensorColumns.emptyWpm
        var lastLeftPose: ClosedChainLegPose? = null
        var lastRightPose: ClosedChainLegPose? = null
        var lastRequest: Pair<Int, Int>? = null
        var lastAck: AckFrame? = null
        var pendingMarker: String? = null
        var lastMetricNs = startNs
        var lastMetricSamples = 0L
        var lastMetricBytes = 0L

        fun open() {
            check(dir.isDirectory || dir.mkdirs()) { "无法创建记录目录" }
            val needsHeader = !csvFile.isFile || csvFile.length() == 0L
            log = BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, true), Charsets.UTF_8), 65536)
            csv = BufferedWriter(OutputStreamWriter(FileOutputStream(csvFile, true), Charsets.UTF_8), 65536)
            if (needsHeader) {
                csv!!.appendLine(SensorColumns.header)
            }
        }

        fun currentBytes(): Long = logFile.length() + csvFile.length()

        fun flush() {
            log?.flush()
            csv?.flush()
        }

        fun close() {
            try { log?.close() } finally { csv?.close() }
        }
    }

    private fun computeFreeStorageBytes(): Long = runCatching {
        generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace ?: 0L
    }.getOrDefault(0L)

    private fun isLowStorage(freeBytes: Long): Boolean = freeBytes in 1L until LOW_STORAGE_BYTES

    private fun countCsvRows(id: String, csv: File, csvLen: Long): Long {
        if (csvLen <= 0L) return 0L
        cachedSampleCounts[id]?.let { (cachedLen, cachedCount) ->
            if (cachedLen == csvLen) return cachedCount
        }
        val rows = runCatching {
            var newlines = 0L
            csv.inputStream().buffered(65536).use { input ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    for (i in 0 until n) {
                        if (buf[i] == '\n'.code.toByte()) newlines++
                    }
                }
            }
            (newlines - 1L).coerceAtLeast(0L)
        }.getOrDefault(0L)
        cachedSampleCounts[id] = csvLen to rows
        return rows
    }

    private fun refresh() {
        val activeSession = writer
        val files = dir.listFiles().orEmpty().filter { it.extension == "log" || it.extension == "csv" }
            .map { it.nameWithoutExtension }
            .distinct()
            .map { id ->
                val log = File(dir, "$id.log")
                val csv = File(dir, "$id.csv")
                val logLen = if (log.isFile) log.length() else 0L
                val csvLen = if (csv.isFile) csv.length() else 0L
                val sampleCount = when {
                    activeSession != null && id == activeSession.id -> activeSession.samples
                    !csv.isFile -> 0L
                    else -> countCsvRows(id, csv, csvLen)
                }
                val mtime = maxOf(
                    if (log.isFile) log.lastModified() else 0L,
                    if (csv.isFile) csv.lastModified() else 0L
                )
                Recording(
                    id = id,
                    bytes = logLen + csvLen,
                    hasCsv = csv.isFile,
                    csvBytes = csvLen,
                    logBytes = logLen,
                    sampleCount = sampleCount,
                    lastModifiedMs = mtime
                )
            }
            .sortedWith(
                compareByDescending<Recording> { it.id == activeSession?.id }
                    .thenByDescending { it.lastModifiedMs }
                    .thenByDescending { it.id }
            )
            .toMutableList()
        val legacy = File(root, "diagnostics.log")
        if (legacy.isFile) {
            files.add(
                Recording(
                    id = "diagnostics",
                    bytes = legacy.length(),
                    hasCsv = false,
                    csvBytes = 0L,
                    logBytes = legacy.length(),
                    sampleCount = 0L,
                    lastModifiedMs = legacy.lastModified()
                )
            )
        }
        val free = computeFreeStorageBytes()
        mutable.update {
            it.copy(
                sessions = files,
                freeStorageBytes = free,
                lowStorageWarning = isLowStorage(free)
            )
        }
    }

    private fun write(session: Session, task: () -> Unit) {
        try {
            task()
        } catch (e: Exception) {
            runCatching { session.close() }
            writer = null
            runCatching { onSessionStateChanged?.invoke(null) }
            mutable.update {
                it.copy(
                    active = null,
                    writeHz = 0,
                    writeBytesPerSec = 0L,
                    error = "录制中断，已保留写入的文件。 ${e.message}"
                )
            }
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
                val free = computeFreeStorageBytes()
                mutable.update {
                    it.copy(
                        active = id,
                        samples = 0L,
                        extFrames = 0L,
                        picoFrames = 0L,
                        wpmSamples = 0L,
                        bytesWritten = 0L,
                        elapsedMs = 0L,
                        writeHz = 0,
                        writeBytesPerSec = 0L,
                        freeStorageBytes = free,
                        lowStorageWarning = isLowStorage(free),
                        lastMarker = "",
                        notice = "",
                        error = ""
                    )
                }
                runCatching { onSessionStateChanged?.invoke(id) }
                refresh()
            }
        }
    }

    @Synchronized fun startManual(mode: String = "MANUAL") = start(mode)

    @Synchronized fun stopManual() = stop()

    @Synchronized fun stop() {
        if (closed) return
        io.execute {
            val session = writer ?: return@execute
            write(session) {
                session.close()
                writer = null
                val finalBytes = session.currentBytes()
                val finalElapsed = ((System.nanoTime() - session.startNs) / 1_000_000L).coerceAtLeast(0L)
                if (session.csvFile.isFile) {
                    cachedSampleCounts[session.id] = session.csvFile.length() to session.samples
                }
                val free = computeFreeStorageBytes()
                mutable.update {
                    it.copy(
                        active = null,
                        samples = session.samples,
                        extFrames = session.extFrames,
                        picoFrames = session.picoFrames,
                        wpmSamples = session.wpmSamples,
                        bytesWritten = finalBytes,
                        elapsedMs = finalElapsed,
                        writeHz = 0,
                        writeBytesPerSec = 0L,
                        freeStorageBytes = free,
                        lowStorageWarning = isLowStorage(free)
                    )
                }
                runCatching { onSessionStateChanged?.invoke(null) }
                refresh()
            }
        }
    }

    @Synchronized fun addMarker(label: String) {
        val clean = label.trim()
        if (closed || clean.isEmpty()) return
        val epoch = System.currentTimeMillis()
        mutable.update { it.copy(lastMarker = clean) }
        io.execute {
            val session = writer ?: return@execute
            write(session) {
                session.pendingMarker = if (session.pendingMarker == null) clean else "${session.pendingMarker}; $clean"
                val log = checkNotNull(session.log)
                log.append(lineTime.format(Instant.ofEpochMilli(epoch).atZone(zone)))
                    .append(" MARKER ")
                    .appendLine(clean)
            }
        }
    }

    @Synchronized fun setAutoRecord(enabled: Boolean) {
        mutable.update { it.copy(autoRecordEnabled = enabled) }
    }

    @Synchronized fun setRecordSim(enabled: Boolean) {
        mutable.update { it.copy(recordSimEnabled = enabled) }
    }

    @Synchronized fun setSlimLogOnly(enabled: Boolean) {
        slimLogOnly = enabled
        mutable.update { it.copy(slimLogOnly = enabled) }
    }

    @Synchronized fun updateKinematics(left: ClosedChainLegPose, right: ClosedChainLegPose) {
        if (closed) return
        io.execute {
            val session = writer ?: return@execute
            session.lastLeftPose = left
            session.lastRightPose = right
        }
    }

    @Synchronized fun updateWpmPower(power: WpmPowerTelemetry) {
        if (closed) return
        val epoch = System.currentTimeMillis()
        io.execute {
            val session = writer ?: return@execute
            if (power.online) {
                val values = SensorColumns.wpmValues(power, epoch)
                session.wpmRow = values.joinToString(",") { it?.toString().orEmpty() }
                session.wpmSamples++
            } else {
                session.wpmRow = SensorColumns.emptyWpm
            }
        }
    }

    private fun appendCsvValues(out: BufferedWriter, values: List<Number?>) {
        for (i in values.indices) {
            if (i > 0) out.append(',')
            values[i]?.let { out.append(it.toString()) }
        }
    }

    @Synchronized fun append(text: String, frame: ParsedDownlinkFrame? = null, request: Pair<Int, Int>? = null) {
        if (closed) return
        val epoch = System.currentTimeMillis()
        val ns = System.nanoTime()
        io.execute {
            val session = writer ?: return@execute
            write(session) {
                if (request != null) session.lastRequest = request
                when (frame) {
                    is TelemetryFrame -> {
                        val seconds = (ns - session.startNs) / 1e9
                        val values = SensorColumns.values(frame, epoch, seconds, session.lastRequest, session.lastAck)
                        val kinValues = SensorColumns.kinematicsValues(frame, session.lastLeftPose, session.lastRightPose)
                        val markerText = session.pendingMarker?.let { SensorColumns.escapeCsv(it) }.orEmpty()
                        session.pendingMarker = null
                        val csv = checkNotNull(session.csv)
                        appendCsvValues(csv, values)
                        csv.append(',').append(session.bridgeRow).append(',')
                        appendCsvValues(csv, kinValues)
                        csv.append(',').append(session.extRow).append(',').append(session.wpmRow).append(',').appendLine(markerText)
                        session.samples++
                        if (!slimLogOnly) {
                            val log = checkNotNull(session.log)
                            log.append(lineTime.format(Instant.ofEpochMilli(epoch).atZone(zone))).append(' ').append(text)
                            log.append(SensorColumns.namedValues(values))
                            log.newLine()
                        }
                    }
                    is TelemetryExtFrame -> {
                        val extValues = SensorColumns.extValues(frame)
                        session.extRow = extValues.joinToString(",") { it?.toString().orEmpty() }
                        session.extFrames++
                        if (!slimLogOnly) {
                            val log = checkNotNull(session.log)
                            log.append(lineTime.format(Instant.ofEpochMilli(epoch).atZone(zone))).append(' ').appendLine(text)
                        }
                    }
                    is BridgeStatusFrame -> {
                        val values = SensorColumns.picoValues(frame, epoch)
                        session.bridgeRow = values.joinToString(",")
                        session.picoFrames++
                        if (!slimLogOnly) {
                            val log = checkNotNull(session.log)
                            log.append(lineTime.format(Instant.ofEpochMilli(epoch).atZone(zone))).append(' ').append(text)
                            log.append(SensorColumns.namedValues(values, pico = true))
                            log.newLine()
                        }
                    }
                    is AckFrame -> {
                        session.lastAck = frame
                        val log = checkNotNull(session.log)
                        log.append(lineTime.format(Instant.ofEpochMilli(epoch).atZone(zone))).append(' ').appendLine(text)
                    }
                    else -> {
                        val log = checkNotNull(session.log)
                        log.append(lineTime.format(Instant.ofEpochMilli(epoch).atZone(zone))).append(' ').appendLine(text)
                    }
                }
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
        mutable.update { it.copy(exporting = true, exportProgress = 0f, notice = "") }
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
                                var copied = 0L
                                var lastPct = -1
                                while (remaining > 0) {
                                    val n = source.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                                    check(n > 0) { "读取记录中断" }
                                    output.write(buffer, 0, n)
                                    remaining -= n
                                    copied += n
                                    if (size > 0L) {
                                        val progress = (copied.toFloat() / size.toFloat()).coerceIn(0f, 1f)
                                        val pct = (progress * 100f).toInt()
                                        if (pct != lastPct) {
                                            lastPct = pct
                                            mutable.update { it.copy(exportProgress = progress) }
                                        }
                                    }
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
        mutable.update { it.copy(exporting = false, exportProgress = null, notice = failure ?: "已导出记录") }
        finished(failure)
    }

    private fun moveFileAtomic(src: File, dst: File): Boolean = runCatching {
        Files.move(src.toPath(), dst.toPath())
        true
    }.getOrElse {
        runCatching { src.renameTo(dst) }.getOrDefault(false)
    }

    /**
     * Atomically renames paired .log and .csv files for a saved session while preserving row count
     * cache and last-modified order (rolls back .log move if .csv move fails).
     */
    @Synchronized fun rename(
        oldId: String,
        rawNewName: String,
        finished: (String?, String?) -> Unit = { _, _ -> }
    ) {
        if (closed) {
            finished(null, "记录器已关闭")
            return
        }
        if (state.value.exporting) {
            finished(null, "正在导出，请稍后重命名")
            return
        }
        io.execute {
            try {
                if (oldId == writer?.id) {
                    finished(null, "请先停止录制再重命名")
                    return@execute
                }
                if (oldId == "diagnostics") {
                    finished(null, "旧版诊断日志不支持重命名")
                    return@execute
                }
                val existingStems = dir.listFiles().orEmpty()
                    .filter { it.extension == "log" || it.extension == "csv" }
                    .map { it.nameWithoutExtension }
                    .distinct()
                val oldLog = File(dir, "$oldId.log")
                val oldCsv = File(dir, "$oldId.csv")
                if (!oldLog.isFile && !oldCsv.isFile) {
                    finished(null, "找不到指定记录")
                    return@execute
                }
                val validation = validateSessionName(rawNewName, existingStems, currentId = oldId)
                if (!validation.ok) {
                    finished(null, validation.error)
                    return@execute
                }
                val newId = checkNotNull(validation.newId)
                if (newId == oldId) {
                    finished(newId, null)
                    return@execute
                }
                val rootResolved = dir.toPath().toAbsolutePath().normalize()
                val newLog = File(dir, "$newId.log")
                val newCsv = File(dir, "$newId.csv")
                if (!newLog.toPath().toAbsolutePath().normalize().startsWith(rootResolved) ||
                    !newCsv.toPath().toAbsolutePath().normalize().startsWith(rootResolved)
                ) {
                    finished(null, "非法文件名路径")
                    return@execute
                }
                if (newLog.exists() || newCsv.exists()) {
                    finished(null, "名称已存在，请换一个名称")
                    return@execute
                }

                val hadLog = oldLog.isFile
                val hadCsv = oldCsv.isFile
                var movedLog = false
                if (hadLog) {
                    if (!moveFileAtomic(oldLog, newLog)) {
                        finished(null, "重命名 .log 文件失败")
                        return@execute
                    }
                    movedLog = true
                }
                if (hadCsv) {
                    if (!moveFileAtomic(oldCsv, newCsv)) {
                        if (movedLog) moveFileAtomic(newLog, oldLog)
                        finished(null, "重命名 .csv 文件失败，已回滚")
                        return@execute
                    }
                }
                cachedSampleCounts.remove(oldId)?.let { cachedSampleCounts[newId] = it }
                mutable.update { it.copy(notice = "已重命名为 $newId") }
                refresh()
                finished(newId, null)
            } catch (e: Exception) {
                finished(null, "重命名失败：${e.message}")
            }
        }
    }

    @Synchronized fun delete(id: String) {
        if (closed) return
        io.execute {
            val entry = state.value.sessions.find { it.id == id } ?: return@execute
            if (id == writer?.id) return@execute
            val files = if (entry.id == "diagnostics") listOf(File(root, "diagnostics.log"))
                        else listOf(File(dir, "$id.csv"), File(dir, "$id.log"))
            val ok = files.all { !it.exists() || it.delete() }
            if (ok) cachedSampleCounts.remove(id)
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

    companion object {
        private const val LOW_STORAGE_BYTES = 200L * 1024L * 1024L
        const val MAX_SESSION_NAME_LEN = 80
        private val ILLEGAL_FS_CHARS = Regex("""[/\\:*?"<>|]""")
        private val TRAILING_EXT = Regex("""\.(csv|log)$""", RegexOption.IGNORE_CASE)
        private val MULTI_UNDERSCORE = Regex("""_+""")
        private val MULTI_SPACE = Regex("""\s+""")
        private val WINDOWS_RESERVED = Regex(
            """^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\..*)?$""",
            RegexOption.IGNORE_CASE
        )

        fun containsIllegalFsChars(raw: String): Boolean = ILLEGAL_FS_CHARS.containsMatchIn(raw)

        /**
         * Sanitizes a user-supplied session name for safe cross-platform (.csv / .log) storage.
         * Supports Chinese/Unicode, ASCII, spaces, '-', '_', '.', parentheses, brackets, and '+'.
         * Returns "" if no substantive characters remain after filtering control/illegal characters.
         */
        fun sanitizeSessionName(raw: String): String {
            val noCtrl = buildString(raw.length) {
                for (ch in raw) {
                    if (ch.code >= 0x20 && ch.code != 0x7F) append(ch)
                }
            }.trim()
            val strippedExt = noCtrl.replace(TRAILING_EXT, "")
            val replaced = strippedExt.replace(ILLEGAL_FS_CHARS, "_")
            val collapsed = replaced
                .replace(MULTI_UNDERSCORE, "_")
                .replace(MULTI_SPACE, " ")
                .trim { it.isWhitespace() || it == '.' }
            val hasSubstantive = collapsed.any { it != '_' && it != '.' && !it.isWhitespace() }
            return if (hasSubstantive) collapsed else ""
        }

        fun validateSessionName(
            raw: String,
            existingIds: Collection<String>,
            currentId: String? = null
        ): RenameResult {
            val cleaned = sanitizeSessionName(raw)
            if (cleaned.isEmpty()) {
                return RenameResult(
                    ok = false,
                    newId = null,
                    error = "名称不能为空（已过滤非法字符 / \\ : * ? \" < > |）"
                )
            }
            if (cleaned.length > MAX_SESSION_NAME_LEN) {
                return RenameResult(
                    ok = false,
                    newId = null,
                    error = "名称过长（最多 $MAX_SESSION_NAME_LEN 个字符）"
                )
            }
            if (cleaned == "." || cleaned == ".." ||
                cleaned.equals("diagnostics", ignoreCase = true) ||
                WINDOWS_RESERVED.matches(cleaned)
            ) {
                return RenameResult(ok = false, newId = null, error = "不能使用系统保留名称")
            }
            if (currentId != null && cleaned == currentId) {
                return RenameResult(ok = true, newId = cleaned, error = null)
            }
            val duplicate = existingIds.any { it != currentId && it.equals(cleaned, ignoreCase = true) }
            if (duplicate) {
                return RenameResult(ok = false, newId = null, error = "名称已存在，请换一个名称")
            }
            return RenameResult(ok = true, newId = cleaned, error = null)
        }
    }
}
