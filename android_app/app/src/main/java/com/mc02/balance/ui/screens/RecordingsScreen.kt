package com.mc02.balance.ui.screens

import android.content.Context
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mc02.balance.recording.RecorderState
import com.mc02.balance.recording.Recording
import com.mc02.balance.recording.SessionRecorder
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.HardwareOledCard
import com.mc02.balance.ui.components.InterlockStrip
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.MicroAccentKind
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PrimaryKey
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.SegmentedMatrixBar
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.ToggleKey
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.DiagnosticLog
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private val RECORD_MARKERS = listOf(
    "+M1 起身" to "M1 起身",
    "+M2 阶跃" to "M2 阶跃",
    "+M3 打滑" to "M3 打滑",
    "+M4 异常" to "M4 异常"
)

private fun formatElapsedHms(elapsedMs: Long): String {
    val totalSec = (elapsedMs / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return "%02d:%02d:%02d".format(Locale.US, h, m, s)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordingsScreen(
    log: DiagnosticLog,
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val widthClass = LocalMc02WidthClass.current
    val recorder = log.recorder
    val rec by recorder.state.collectAsState()
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver
    val hairline = Mc02Dimens.hairlineDp()

    var subView by rememberSaveable { mutableIntStateOf(0) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRenameAfterStop by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(rec.active, rec.sessions, pendingRenameAfterStop) {
        val pending = pendingRenameAfterStop
        if (pending != null && rec.active == null && rec.sessions.any { it.id == pending }) {
            renamingId = pending
            pendingRenameAfterStop = null
        }
    }

    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val id = selected
        if (uri != null && id != null) {
            recorder.export(id, true, { resolver.openOutputStream(uri, "wt") }) {
                scope.launch { selected = null }
            }
        } else {
            selected = null
        }
    }
    val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val id = selected
        if (uri != null && id != null) {
            recorder.export(id, false, { resolver.openOutputStream(uri, "wt") }) {
                scope.launch { selected = null }
            }
        } else {
            selected = null
        }
    }

    renamingId?.let { oldId ->
        val existingIds = remember(rec.sessions) { rec.sessions.map { it.id } }
        RenameSessionDialog(
            oldId = oldId,
            existingIds = existingIds,
            onDismiss = { renamingId = null },
            onConfirm = { newName, onError ->
                viewModel.renameRecording(oldId, newName) { _, error ->
                    scope.launch {
                        if (error == null) {
                            renamingId = null
                        } else {
                            onError(error)
                        }
                    }
                }
            }
        )
    }

    deleting?.let { id ->
        Dialog(onDismissRequest = { deleting = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .border(hairline, p.matrixStrong)
                    .padding(Mc02Dimens.ContentInset),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("删除这次记录？", style = Mc02TextStyles.titlePanel, color = p.ink)
                Text(id, style = Mc02TextStyles.codeTag, color = p.ink2)
                Text(
                    text = "将同时移除本地 CSV 与 LOG 会话文件，操作不可撤销。",
                    style = Mc02TextStyles.bodyUi,
                    color = p.ink2
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryKey(
                        text = "取消",
                        onClick = { deleting = null },
                        modifier = Modifier.weight(1f)
                    )
                    DangerKey(
                        text = "删除",
                        onClick = {
                            recorder.delete(id)
                            deleting = null
                        },
                        enabled = rec.active != id && !rec.exporting,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
    ) {
        ModuleIndexBand(
            index = "06",
            title = "全量记录与诊断",
            tag = "UNLIMITED CSV // 153-COL // DIAGNOSTICS",
            microAccent = MicroAccentKind.WAVE_TICKS,
            watermarkOverride = if (rec.active != null) "REC 153" else null
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
        ) {
            SegmentedKeyChip(
                label = "01 无限 CSV 录制",
                selected = subView == 0,
                onClick = { subView = 0 },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "02 只读诊断日志",
                selected = subView == 1,
                onClick = { subView = 1 },
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        if (subView == 1) {
            DiagnosticLogPanel(
                log = log,
                state = state,
                modifier = Modifier.weight(1f),
                onSendCli = viewModel::sendWirelessCliCommand
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = Mc02Dimens.PanelGap)
            ) {
                item {
                    StreamRecorderPanel(
                        rec = rec,
                        state = state,
                        widthClass = widthClass,
                        context = context,
                        onStartStream = viewModel::startManualRecording,
                        onStopStream = {
                            val stoppingId = rec.active
                            viewModel.stopManualRecording()
                            if (stoppingId != null && stoppingId != "diagnostics") {
                                pendingRenameAfterStop = stoppingId
                            }
                        },
                        onRetry = log::retryRecording,
                        onSetAutoRecord = viewModel::setAutoRecordEnabled,
                        onSetRecordSim = viewModel::setRecordSimEnabled,
                        onSetSlimLog = viewModel::setSlimLogOnly,
                        onAddMarker = viewModel::addRecordingMarker
                    )
                    Spacer(Modifier.height(Mc02Dimens.PanelGap))
                }

                item {
                    Panel(
                        index = 2,
                        title = "本地全量 REC 会话列表",
                        tag = "FULL SESSIONS // ${rec.sessions.size}",
                        subtitle = "全量 153 栏 CSV 与同会话 .log 同步写入（无限行，非 60s 环形缓冲）；每次断线重连自动新建会话，全部历史均保留在下方列表"
                    ) {
                        if (rec.exporting) {
                            ExportProgressStrip(rec.exportProgress ?: 0f)
                        }
                        if (rec.sessions.isEmpty()) {
                            Text(
                                text = "暂无本地会话",
                                style = Mc02TextStyles.bodyUi,
                                color = p.ink2
                            )
                        }
                    }
                }

                items(rec.sessions, key = { it.id }) { entry ->
                    SessionRowCard(
                        entry = entry,
                        rec = rec,
                        context = context,
                        exportingSelected = rec.exporting && selected == entry.id,
                        onExportCsv = {
                            selected = entry.id
                            saveCsv.launch("${entry.id}.csv")
                        },
                        onExportLog = {
                            selected = entry.id
                            saveLog.launch("${entry.id}.log")
                        },
                        onRequestRename = { renamingId = entry.id },
                        onRequestDelete = { deleting = entry.id }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamRecorderPanel(
    rec: RecorderState,
    state: BalanceUiState,
    widthClass: Mc02WidthClass,
    context: Context,
    onStartStream: () -> Unit,
    onStopStream: () -> Unit,
    onRetry: () -> Unit,
    onSetAutoRecord: (Boolean) -> Unit,
    onSetRecordSim: (Boolean) -> Unit,
    onSetSlimLog: (Boolean) -> Unit,
    onAddMarker: (String) -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val isCompact = widthClass == Mc02WidthClass.COMPACT
    val isActive = rec.active != null

    val elapsedText = formatElapsedHms(rec.elapsedMs)
    val samplesText = rec.samples.toString()
    val writtenMb = rec.bytesWritten / (1024.0 * 1024.0)
    val formattedSize = Formatter.formatFileSize(context, rec.bytesWritten)
    val sizeValueText = "%.2f MB".format(Locale.US, writtenMb)
    val writeKbps = (rec.writeBytesPerSec / 1024L).toInt()
    val rateValueText = "%d KB/s · %d Hz".format(Locale.US, writeKbps, rec.writeHz)
    val freeGb = rec.freeStorageBytes / (1024.0 * 1024.0 * 1024.0)
    val freeValueText = "%.2f GB".format(Locale.US, freeGb)

    Panel(
        index = 1,
        title = "无限 CSV 流式记录",
        tag = "O(1) STREAM // FGS"
    ) {
        // Pin 2 OLED Recording Throughput Hardware Card
        val streamRateFrac = if (isActive) (rec.writeHz / 50f).coerceIn(0f, 1f) else 0f
        HardwareOledCard(
            dotTitle = "RECORD",
            leftMeta = if (isActive) "REC $elapsedText · $samplesText ROWS" else "STANDBY · 153-COL SCHEMA",
            rightMeta = "FREE $freeValueText",
            accentColor = when {
                rec.error.isNotEmpty() -> p.danger
                isActive -> p.spot
                else -> Color(0xFF626C7E)
            },
            badgeText = when {
                rec.error.isNotEmpty() -> "ERR"
                isActive -> "${rec.writeHz} HZ"
                else -> "READY"
            },
            badgeColor = when {
                rec.error.isNotEmpty() -> p.danger
                isActive -> p.spot
                else -> Color(0xFF3A404D)
            }
        ) {
            SegmentedMatrixBar(
                fraction = streamRateFrac,
                columns = 28,
                rows = 3,
                activeColor = p.spot,
                warnFraction = 1.05f,
                dangerFraction = 1.1f,
                onOledSurface = true,
                barHeight = 16.dp
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusBlock(
                text = "153-COL SCHEMA",
                fillColor = p.knockout,
                textColor = p.onKnockout
            )
            StatusBlock(
                text = "CSV // UNLIMITED",
                fillColor = if (isActive) p.mint else p.surfaceRaised,
                textColor = if (isActive) Color.Black else p.ink,
                borderColor = if (isActive) null else p.matrixStrong,
                showDot = isActive
            )
            StatusBlock(
                text = when {
                    rec.error.isNotEmpty() -> "WRITE ERR"
                    isActive -> "STREAMING"
                    state.linkConnected -> "READY"
                    else -> "IDLE"
                },
                fillColor = when {
                    rec.error.isNotEmpty() -> p.danger
                    isActive -> p.cobalt
                    else -> p.surfaceRaised
                },
                textColor = when {
                    rec.error.isNotEmpty() -> Color.Black
                    isActive -> Color.White
                    else -> p.ink2
                },
                borderColor = if (rec.error.isEmpty() && !isActive) p.matrixLine else null,
                showDot = isActive || rec.error.isNotEmpty()
            )
        }

        if (rec.lowStorageWarning) {
            val freeMb = rec.freeStorageBytes / (1024.0 * 1024.0)
            InterlockStrip(
                title = "可用存储空间不足 (< 200 MB)",
                detail = "当前剩余 ${"%.1f".format(Locale.US, freeMb)} MB。无限录制不自动清理旧会话，请及时导出并释放手机存储。",
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Live 5-metric exposed matrix (2 cols on COMPACT, 5 cols on MEDIUM/EXPANDED)
        if (isCompact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .exposedMatrix(
                        cols = 2,
                        rows = 3,
                        lineColor = p.matrixLine,
                        drawOuterBorder = true
                    )
            ) {
                Row(Modifier.fillMaxWidth()) {
                    MatrixCell(
                        label = "耗时",
                        value = elapsedText,
                        unit = "hh:mm:ss",
                        valueColor = if (isActive) p.mintInk else p.ink,
                        valueStyle = Mc02TextStyles.metricCompact,
                        modifier = Modifier.weight(1f)
                    )
                    MatrixCell(
                        label = "总样本",
                        value = samplesText,
                        unit = "行",
                        valueStyle = Mc02TextStyles.metricCompact,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    MatrixCell(
                        label = "已写大小",
                        value = sizeValueText,
                        unit = formattedSize,
                        valueStyle = Mc02TextStyles.metricCompact,
                        modifier = Modifier.weight(1f)
                    )
                    MatrixCell(
                        label = "写入速率",
                        value = rateValueText,
                        unit = "",
                        valueStyle = Mc02TextStyles.metricCompact,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    MatrixCell(
                        label = "剩余空间",
                        value = freeValueText,
                        unit = "GB",
                        valueColor = if (rec.lowStorageWarning) p.amberInk else p.ink,
                        valueStyle = Mc02TextStyles.metricCompact,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        } else {
            val fiveColStyle = if (widthClass == Mc02WidthClass.MEDIUM) {
                Mc02TextStyles.codeTag.copy(fontWeight = FontWeight.Bold)
            } else {
                Mc02TextStyles.metricCompact
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .exposedMatrix(
                        cols = 5,
                        rows = 1,
                        lineColor = p.matrixLine,
                        drawOuterBorder = true
                    )
            ) {
                MatrixCell(
                    label = "耗时",
                    value = elapsedText,
                    unit = "",
                    valueColor = if (isActive) p.mintInk else p.ink,
                    valueStyle = fiveColStyle,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "总样本",
                    value = samplesText,
                    unit = "行",
                    valueStyle = fiveColStyle,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "已写大小",
                    value = sizeValueText,
                    unit = "",
                    valueStyle = fiveColStyle,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "写入速率",
                    value = rateValueText,
                    unit = "",
                    valueStyle = fiveColStyle,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "剩余空间",
                    value = freeValueText,
                    unit = "",
                    valueColor = if (rec.lowStorageWarning) p.amberInk else p.ink,
                    valueStyle = fiveColStyle,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Frame & formatted size strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "0x86 EXT ${rec.extFrames} · PICO ${rec.picoFrames} · WPM ${rec.wpmSamples}",
                style = Mc02TextStyles.codeTag,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "已写 $formattedSize",
                style = Mc02TextStyles.codeTag,
                color = p.ink2,
                softWrap = false
            )
        }

        // Primary start / stop controls + retry on error
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isActive) {
                DangerKey(
                    text = "停止并落盘 (STOP & FLUSH)",
                    sublabel = rec.active ?: "ACTIVE SESSION",
                    onClick = onStopStream,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                PrimaryKey(
                    text = "开始无限录制 (START STREAM)",
                    sublabel = "153-COL (0x82+0x86+WPM) // FOREGROUND SERVICE",
                    onClick = onStartStream,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (rec.error.isNotEmpty()) {
                Text(
                    text = rec.error,
                    style = Mc02TextStyles.bodyUi,
                    color = p.danger
                )
                SecondaryKey(
                    text = "重试录制",
                    sublabel = "RETRY STREAM",
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (rec.exporting) {
                ExportProgressStrip(rec.exportProgress ?: 0f)
            }

            if (rec.notice.isNotEmpty()) {
                Text(
                    text = rec.notice,
                    style = Mc02TextStyles.bodyUi,
                    color = p.cobaltInk
                )
            }
        }

        // Automation ToggleKey strip
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "AUTOMATION // 采集策略",
                style = Mc02TextStyles.microLabel,
                color = p.ink3
            )
            if (isCompact) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleKey(
                        text = "连接后自动录制",
                        checked = rec.autoRecordEnabled,
                        onCheckedChange = onSetAutoRecord,
                        sublabel = "AUTO ON CONNECT",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ToggleKey(
                            text = "仿真模式录制",
                            checked = rec.recordSimEnabled,
                            onCheckedChange = onSetRecordSim,
                            sublabel = "DEMO SIM",
                            modifier = Modifier.weight(1f)
                        )
                        ToggleKey(
                            text = "精简日志模式",
                            checked = rec.slimLogOnly,
                            onCheckedChange = onSetSlimLog,
                            sublabel = "SLIM LOG",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ToggleKey(
                        text = "连接后自动录制",
                        checked = rec.autoRecordEnabled,
                        onCheckedChange = onSetAutoRecord,
                        sublabel = "AUTO ON CONNECT",
                        modifier = Modifier.weight(1f)
                    )
                    ToggleKey(
                        text = "仿真模式录制",
                        checked = rec.recordSimEnabled,
                        onCheckedChange = onSetRecordSim,
                        sublabel = "DEMO SIM",
                        modifier = Modifier.weight(1f)
                    )
                    ToggleKey(
                        text = "精简日志模式",
                        checked = rec.slimLogOnly,
                        onCheckedChange = onSetSlimLog,
                        sublabel = "SLIM LOG",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // One-tap marker strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "EVENT MARKERS // 单击打点",
                    style = Mc02TextStyles.microLabel,
                    color = p.ink3
                )
                Text(
                    text = if (rec.lastMarker.isNotBlank()) "LAST: ${rec.lastMarker}" else if (isActive) "READY" else "需先开始录制",
                    style = Mc02TextStyles.codeTag,
                    color = if (rec.lastMarker.isNotBlank()) p.amberInk else p.ink2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isCompact) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (rowIdx in 0..1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            for (colIdx in 0..1) {
                                val (btnLabel, markerValue) = RECORD_MARKERS[rowIdx * 2 + colIdx]
                                SecondaryKey(
                                    text = btnLabel,
                                    onClick = { onAddMarker(markerValue) },
                                    enabled = isActive,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RECORD_MARKERS.forEach { (btnLabel, markerValue) ->
                        SecondaryKey(
                            text = btnLabel,
                            onClick = { onAddMarker(markerValue) },
                            enabled = isActive,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportProgressStrip(progress: Float) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val clamped = progress.coerceIn(0f, 1f)
    val pct = (clamped * 100f).roundToInt()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(hairline, p.matrixLine)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "正在流式导出会话文件…",
                style = Mc02TextStyles.labelUi,
                color = p.cobaltInk
            )
            Text(
                text = "$pct%",
                style = Mc02TextStyles.metricCompact,
                color = p.ink
            )
        }
        SegmentedMatrixBar(
            fraction = clamped,
            columns = 28,
            rows = 3,
            activeColor = p.spot,
            warnFraction = 1.05f,
            dangerFraction = 1.1f,
            barHeight = 14.dp
        )
    }
}

@Composable
private fun SessionRowCard(
    entry: Recording,
    rec: RecorderState,
    context: Context,
    exportingSelected: Boolean,
    onExportCsv: () -> Unit,
    onExportLog: () -> Unit,
    onRequestRename: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val active = entry.id == rec.active
    val title = if (entry.id == "diagnostics") "旧版诊断日志" else entry.id
    val csvSize = Formatter.formatFileSize(context, entry.csvBytes)
    val logSize = Formatter.formatFileSize(context, entry.logBytes)
    val totalSize = Formatter.formatFileSize(context, entry.bytes)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surface)
    ) {
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Mc02Dimens.ContentInset),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = if (entry.id == "diagnostics") Mc02TextStyles.labelUi else Mc02TextStyles.codeTag,
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (active) {
                    StatusBlock(
                        text = "录制中",
                        fillColor = p.mint,
                        textColor = Color.Black,
                        showDot = true
                    )
                } else {
                    Text(
                        text = totalSize,
                        style = Mc02TextStyles.metricCompact,
                        color = p.ink2,
                        softWrap = false
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (active) {
                        "耗时 ${formatElapsedHms(rec.elapsedMs)} · ${entry.sampleCount} 行"
                    } else {
                        "${entry.sampleCount} 行"
                    },
                    style = Mc02TextStyles.codeTag,
                    color = if (active) p.mintInk else p.ink2
                )
                Text(
                    text = "CSV $csvSize · LOG $logSize",
                    style = Mc02TextStyles.codeTag,
                    color = p.ink3
                )
            }

            if (exportingSelected) {
                ExportProgressStrip(rec.exportProgress ?: 0f)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entry.hasCsv) {
                        SecondaryKey(
                            text = "存完整 CSV (${entry.sampleCount}行)",
                            onClick = onExportCsv,
                            enabled = !rec.exporting,
                            modifier = Modifier.weight(1.25f)
                        )
                    }
                    SecondaryKey(
                        text = "存完整日志",
                        onClick = onExportLog,
                        enabled = !rec.exporting,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SecondaryKey(
                        text = "重命名",
                        onClick = onRequestRename,
                        enabled = !active && !rec.exporting && entry.id != "diagnostics",
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryKey(
                        text = "删除",
                        onClick = onRequestDelete,
                        accent = p.danger,
                        enabled = !active && !rec.exporting,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}

@Composable
private fun RenameSessionDialog(
    oldId: String,
    existingIds: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String, (String) -> Unit) -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    var input by rememberSaveable(oldId) { mutableStateOf(oldId) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }

    val hasIllegal = SessionRecorder.containsIllegalFsChars(input)
    val sanitizedPreview = SessionRecorder.sanitizeSessionName(input)
    val validation = SessionRecorder.validateSessionName(input, existingIds, currentId = oldId)
    val displayedError = serverError ?: if (!validation.ok) validation.error else null

    Dialog(onDismissRequest = { if (!submitting) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .border(hairline, p.matrixStrong)
                .padding(Mc02Dimens.ContentInset),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("重命名会话记录", style = Mc02TextStyles.titlePanel, color = p.ink)
                SecondaryKey(
                    text = "清空",
                    enabled = !submitting && input.isNotEmpty(),
                    minHeight = 32.dp,
                    onClick = {
                        input = ""
                        serverError = null
                    }
                )
            }
            Text(
                text = "将同步原子重命名配对的 .csv 与 .log 文件，保留行数与时间戳排序；支持中文、空格、- 与 _。",
                style = Mc02TextStyles.bodyUi,
                color = p.ink2
            )
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    serverError = null
                },
                singleLine = true,
                enabled = !submitting,
                label = { Text("新会话名称", style = Mc02TextStyles.codeTag) },
                placeholder = { Text("例如：操场测试 P4 12-31", style = Mc02TextStyles.codeTag) },
                isError = displayedError != null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = p.spot,
                    unfocusedBorderColor = p.matrixLine,
                    errorBorderColor = p.danger,
                    focusedTextColor = p.ink,
                    unfocusedTextColor = p.ink,
                    focusedLabelColor = p.spotText,
                    unfocusedLabelColor = p.ink2,
                    cursorColor = p.spot
                ),
                modifier = Modifier.fillMaxWidth()
            )
            if (hasIllegal && sanitizedPreview.isNotEmpty()) {
                Text(
                    text = "已自动过滤非法字符，保存名：$sanitizedPreview",
                    style = Mc02TextStyles.codeTag,
                    color = p.amberInk
                )
            }
            if (displayedError != null) {
                Text(
                    text = displayedError,
                    style = Mc02TextStyles.codeTag,
                    color = p.danger
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryKey(
                    text = "保持默认 / 取消",
                    enabled = !submitting,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                PrimaryKey(
                    text = if (submitting) "保存中…" else "确认重命名",
                    enabled = !submitting && validation.ok,
                    onClick = {
                        submitting = true
                        serverError = null
                        onConfirm(input) { err ->
                            submitting = false
                            serverError = err
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
