package com.mc02.balance.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.canvas.SCOPE_GROUP_LABELS
import com.mc02.balance.ui.canvas.SCOPE_TRACE_SETS
import com.mc02.balance.ui.canvas.ScopeGraticule
import com.mc02.balance.ui.canvas.ScopeTraceSpec
import com.mc02.balance.ui.canvas.scopeTraceColor
import com.mc02.balance.ui.canvas.scopeTraceDashIntervals
import com.mc02.balance.ui.canvas.scopeValue
import com.mc02.balance.ui.components.HardwareOledCard
import com.mc02.balance.ui.components.Mc02Haptics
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
import com.mc02.balance.ui.components.hazardStripes
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.ScopeSample
import kotlin.math.ceil

@Composable
fun OscilloscopeScreen(
    scopeSamples: List<ScopeSample>,
    scopePaused: Boolean,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val records by viewModel.diagnostics.recorder.state.collectAsState()
    val sessionId = records.active ?: records.sessions.firstOrNull { it.hasCsv }?.id
    val onExport = {
        if (sessionId != null) viewModel.shareRecordingCsv(sessionId) { uri, error ->
            if (uri == null) {
                Toast.makeText(context, error ?: "导出失败", Toast.LENGTH_LONG).show()
            } else {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_SUBJECT, "$sessionId.csv")
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("$sessionId.csv", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(sendIntent, "分享完整会话 CSV"))
            }
        }
    }
    val widthClass = LocalMc02WidthClass.current
    val hairlinePx = with(LocalDensity.current) { Mc02Dimens.hairlineDp().toPx() }

    var groupIdx by remember { mutableIntStateOf(0) }
    var mutedMask by remember { mutableIntStateOf(0) }
    var cursorFraction by remember { mutableStateOf<Float?>(null) }

    val traces = SCOPE_TRACE_SETS[groupIdx]
    val latest = scopeSamples.lastOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
    ) {
        ModuleIndexBand(
            index = "04",
            title = "多通道示波器",
            tag = "实时预览 · 25 Hz",
            microAccent = MicroAccentKind.WAVE_TICKS
        )

        Panel(
            index = 1,
            title = "实时多通道数字示波器",
            tag = "显示窗口 · 9.6 s",
            badgeColor = if (scopePaused) p.magenta else p.cobalt
        ) {
            // Sample counter + 24-segment pixel fill bar + RUN/HOLD StatusBlock
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "预览 %03d/%d".format(scopeSamples.size, BalanceViewModel.MAX_SCOPE_SAMPLES),
                    color = p.ink,
                    style = Mc02TextStyles.metricCompact,
                    maxLines = 1,
                    softWrap = false
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "点通道格可静音",
                        color = p.ink3,
                        style = Mc02TextStyles.bodyUi,
                        maxLines = 1,
                        softWrap = false
                    )
                    StatusBlock(
                        text = if (scopePaused) "HOLD" else "RUN",
                        fillColor = if (scopePaused) p.magenta else p.mint,
                        textColor = Color.Black,
                        showDot = !scopePaused
                    )
                }
            }

            // 24-segment pixel sample buffer bar
            SampleBufferBar(
                sampleCount = scopeSamples.size,
                maxSamples = BalanceViewModel.MAX_SCOPE_SAMPLES,
                fillColor = if (scopePaused) p.magenta else p.cobalt
            )

            // 6-group SegmentedKeyChip strip (2x3 grid on COMPACT/MEDIUM, single row on EXPANDED)
            if (widthClass != Mc02WidthClass.EXPANDED) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SCOPE_GROUP_LABELS.indices.chunked(3).forEach { rowIndices ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            rowIndices.forEach { idx ->
                                SegmentedKeyChip(
                                    label = SCOPE_GROUP_LABELS[idx],
                                    selected = idx == groupIdx,
                                    onClick = {
                                        groupIdx = idx
                                        mutedMask = 0
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(3 - rowIndices.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SCOPE_GROUP_LABELS.forEachIndexed { idx, name ->
                        SegmentedKeyChip(
                            label = name,
                            selected = idx == groupIdx,
                            onClick = {
                                groupIdx = idx
                                mutedMask = 0
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (widthClass == Mc02WidthClass.COMPACT) {
                ScopeChannelMatrix(
                    traces = traces,
                    latest = latest,
                    mutedMask = mutedMask,
                    hairlinePx = hairlinePx,
                    onToggleMute = { chIdx -> mutedMask = mutedMask xor (1 shl chIdx) }
                )

                ScopeGraticule(
                    samples = scopeSamples,
                    traces = traces,
                    mutedMask = mutedMask,
                    scopePaused = scopePaused,
                    cursorFraction = cursorFraction,
                    onCursorFractionChange = { cursorFraction = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.39f)
                        .heightIn(min = 240.dp)
                )
            } else {
                // Landscape / tablet: Graticule left (60%), Channel matrix + controls right (40%)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    ScopeGraticule(
                        samples = scopeSamples,
                        traces = traces,
                        mutedMask = mutedMask,
                        scopePaused = scopePaused,
                        cursorFraction = cursorFraction,
                        onCursorFractionChange = { cursorFraction = it },
                        modifier = Modifier
                            .weight(0.60f)
                            .aspectRatio(1.39f)
                            .heightIn(min = 240.dp)
                    )
                    Column(
                        modifier = Modifier.weight(0.40f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScopeChannelMatrix(
                            traces = traces,
                            latest = latest,
                            mutedMask = mutedMask,
                            hairlinePx = hairlinePx,
                            onToggleMute = { chIdx -> mutedMask = mutedMask xor (1 shl chIdx) }
                        )
                        ScopeTransportKeys(
                            scopePaused = scopePaused,
                            records = records,
                            onTogglePause = viewModel::toggleScopePaused,
                            onReset = {
                                cursorFraction = null
                                viewModel.resetScope()
                            },
                            onExportCsv = onExport
                        )
                    }
                }
            }

            if (widthClass == Mc02WidthClass.COMPACT) {
                ScopeTransportKeys(
                    scopePaused = scopePaused,
                    records = records,
                    onTogglePause = viewModel::toggleScopePaused,
                    onReset = {
                        cursorFraction = null
                        viewModel.resetScope()
                    },
                    onExportCsv = onExport
                )
            }

            if (records.active != null) {
                ScopeMarkerStrip(
                    records = records,
                    compact = widthClass == Mc02WidthClass.COMPACT,
                    onAddMarker = viewModel::addRecordingMarker
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SampleBufferBar(
    sampleCount: Int,
    maxSamples: Int,
    fillColor: Color
) {
    val p = Mc02Theme.palette
    val frac = (sampleCount.toFloat() / maxSamples.coerceAtLeast(1)).coerceIn(0f, 1f)
    HardwareOledCard(
        dotTitle = "SCOPE",
        leftMeta = "BUFFER %03d / %d".format(sampleCount, maxSamples),
        rightMeta = "%.0f%%".format(frac * 100f),
        accentColor = fillColor
    ) {
        SegmentedMatrixBar(
            fraction = frac,
            columns = 28,
            rows = 3,
            activeColor = if (fillColor == p.magenta) p.magenta else p.spot,
            warnFraction = 1.05f,
            dangerFraction = 1.1f,
            onOledSurface = true,
            barHeight = 16.dp
        )
    }
}

@Composable
private fun ScopeChannelMatrix(
    traces: List<ScopeTraceSpec>,
    latest: ScopeSample?,
    mutedMask: Int,
    hairlinePx: Float,
    onToggleMute: (Int) -> Unit
) {
    val p = Mc02Theme.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surface)
            .exposedMatrix(
                cols = 2,
                rows = 2,
                lineColor = p.matrixLine,
                drawOuterBorder = true,
                strokePx = hairlinePx
            )
    ) {
        for (row in 0..1) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0..1) {
                    val chIdx = row * 2 + col
                    if (chIdx < traces.size) {
                        val tr = traces[chIdx]
                        val muted = (mutedMask and (1 shl chIdx)) != 0
                        val v = if (latest != null) scopeValue(latest, tr.group, tr.ch) else 0f
                        ScopeChannelCell(
                            spec = tr,
                            chIdx = chIdx,
                            value = v,
                            muted = muted,
                            onToggleMute = { onToggleMute(chIdx) },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeChannelCell(
    spec: ScopeTraceSpec,
    chIdx: Int,
    value: Float,
    muted: Boolean,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    val traceCol = scopeTraceColor(p, chIdx)
    val barColor = if (muted) p.ink3 else traceCol
    val dashEffect = remember(chIdx, density) {
        scopeTraceDashIntervals(chIdx, density)?.let { PathEffect.dashPathEffect(it) }
    }

    val bgMod = if (muted) {
        Modifier.hazardStripes(
            stripeColor = p.matrixFaint,
            backgroundColor = p.surface,
            stripeWidth = 4.dp
        )
    } else {
        Modifier.background(p.surface)
    }

    Column(
        modifier = modifier
            .heightIn(min = Mc02Dimens.MinTouch)
            .alpha(if (muted) 0.48f else 1f)
            .then(bgMod)
            .drawBehind {
                drawRect(barColor, size = Size(6.dp.toPx(), size.height))
            }
            .clickable(role = Role.Switch, onClick = {
                Mc02Haptics.toggle(context, view, haptics)
                onToggleMute()
            })
            .padding(start = 6.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f, fill = false),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "${spec.chCode} ${spec.label}",
                    color = if (muted) p.ink3 else traceCol,
                    style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // Dash-pattern swatch for colorblind trace identification
                Canvas(
                    modifier = Modifier
                        .width(18.dp)
                        .height(4.dp)
                ) {
                    drawLine(
                        color = barColor,
                        start = Offset(0f, size.height * 0.5f),
                        end = Offset(size.width, size.height * 0.5f),
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = dashEffect
                    )
                }
            }
            if (muted) {
                StatusBlock(
                    text = "OFF",
                    fillColor = Color.Transparent,
                    textColor = p.ink3,
                    borderColor = p.matrixStrong
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = "%+07.2f".format(value),
                color = if (muted) p.ink3 else p.ink,
                style = Mc02TextStyles.metricValue,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = spec.unit,
                color = p.ink3,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ScopeTransportKeys(
    scopePaused: Boolean,
    records: com.mc02.balance.recording.RecorderState,
    onTogglePause: () -> Unit,
    onReset: () -> Unit,
    onExportCsv: () -> Unit
) {
    val p = Mc02Theme.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToggleKey(
                text = if (scopePaused) "恢复采样" else "暂停冻结",
                sublabel = if (scopePaused) "RUN" else "HOLD",
                checked = scopePaused,
                onCheckedChange = { onTogglePause() },
                checkedFill = p.magenta,
                checkedInk = Color.Black,
                modifier = Modifier.weight(1.1f)
            )
            SecondaryKey(
                text = "清屏",
                sublabel = "RESET",
                onClick = onReset,
                modifier = Modifier.weight(0.9f)
            )
        }

        if (records.error.isNotBlank()) Text(records.error, color = p.danger)
        val latestCsvSession = records.sessions.firstOrNull { it.hasCsv }
        val csvSessionCount = records.sessions.count { it.hasCsv }
        val exportSublabel = when {
            records.active != null -> "${records.active} · ${records.samples} 帧（全量 REC CSV）"
            latestCsvSession != null -> "${latestCsvSession.id} · ${latestCsvSession.sampleCount} 帧（共 $csvSessionCount 个会话）"
            else -> "尚无 REC 会话（示波器仅保留最近 9.6s 预览）"
        }
        PrimaryKey(
            text = if (records.exporting) "导出中…" else "导出完整 REC 会话 CSV",
            sublabel = exportSublabel,
            enabled = !records.exporting && (records.active != null || latestCsvSession != null),
            onClick = onExportCsv,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ScopeMarkerStrip(
    records: com.mc02.balance.recording.RecorderState,
    compact: Boolean,
    onAddMarker: (String) -> Unit
) {
    val p = Mc02Theme.palette
    val rateKbPerSec = records.writeBytesPerSec / 1024f
    val markers = listOf(
        "+M1 标称" to "M1 标称",
        "+M2 阶跃" to "M2 阶跃",
        "+M3 打滑" to "M3 打滑",
        "+M4 异常" to "M4 异常"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(1.dp, p.matrixLine)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusBlock(
                    text = "REC",
                    fillColor = p.danger,
                    textColor = Color.Black,
                    showDot = true
                )
                Text(
                    text = "MARKER // 事件标记",
                    color = p.ink,
                    style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                )
            }
            Text(
                text = "${records.samples} rows · %.1f KB/s".format(rateKbPerSec),
                color = p.mintInk,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                softWrap = false
            )
        }

        if (records.lastMarker.isNotBlank()) {
            Text(
                text = "LAST MARKER: ${records.lastMarker}",
                color = p.amberInk,
                style = Mc02TextStyles.codeTag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (rowIdx in 0..1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (colIdx in 0..1) {
                            val (btnLabel, markerValue) = markers[rowIdx * 2 + colIdx]
                            SecondaryKey(
                                text = btnLabel,
                                onClick = { onAddMarker(markerValue) },
                                minHeight = Mc02Dimens.MinTouch,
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
                markers.forEach { (btnLabel, markerValue) ->
                    SecondaryKey(
                        text = btnLabel,
                        onClick = { onAddMarker(markerValue) },
                        minHeight = Mc02Dimens.MinTouch,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
