package com.mc02.balance.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.InstrumentModuleCard
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.components.TactileKeyButton
import com.mc02.balance.ui.components.ViewportFrame
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.BorderStrong
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.SignalAmber
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.ui.theme.SignalMagenta
import com.mc02.balance.ui.theme.SignalMint
import com.mc02.balance.ui.theme.SignalYellow
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.ScopeSample
import kotlin.math.abs
import kotlin.math.max

/**
 * Immutable channel descriptor. Values are fetched through [scopeValue] with primitive
 * (group, channel) codes so the 25 Hz draw loop never boxes Floats through a lambda.
 */
private class TraceSpec(
    val chCode: String,
    val label: String,
    val unit: String,
    val color: Color,
    val group: Int,
    val ch: Int
)

private fun scopeValue(s: ScopeSample, group: Int, ch: Int): Float = when (group) {
    0 -> when (ch) {
        0 -> s.rollDeg
        1 -> s.pitchDeg
        else -> s.gyroYRadS * 10f
    }
    1 -> when (ch) {
        0 -> s.qHipLf
        1 -> s.qHipLr
        2 -> s.tauHipLf * 0.1f
        else -> s.tauHipLr * 0.1f
    }
    2 -> if (ch == 0) s.qHipRf else s.qHipRr
    else -> when (ch) {
        0 -> s.dqWheelL
        1 -> s.dqWheelR
        2 -> s.tauWheelL * 5f
        else -> s.tauWheelR * 5f
    }
}

/** Slightly lifted from GridSubtle so dashed divisions stay visible on the #05070A scope well. */
private val GraticuleMinor = Color(0xFF1E2837)

private val GROUP_TABS = listOf("01 姿态", "02 左髋", "03 右髋", "04 双轮")
private val X_TICK_LABELS = arrayOf("-10.0s", "-7.5s", "-5.0s", "-2.5s", "NOW")

// Tektronix MSO-inspired deuteranopia-safe high-contrast trace sets on #05070A
private val TRACE_SETS: List<List<TraceSpec>> = listOf(
    listOf(
        TraceSpec("CH1", "Roll", "deg", SignalYellow, 0, 0),
        TraceSpec("CH2", "Pitch", "deg", SignalCyan, 0, 1),
        TraceSpec("CH3", "GyroY×10", "0.1r/s", SignalMagenta, 0, 2)
    ),
    listOf(
        TraceSpec("CH1", "q_LF", "rad", SignalYellow, 1, 0),
        TraceSpec("CH2", "q_LR", "rad", SignalCyan, 1, 1),
        TraceSpec("CH3", "τ_LF/10", "10Nm", SignalMagenta, 1, 2),
        TraceSpec("CH4", "τ_LR/10", "10Nm", SignalMint, 1, 3)
    ),
    listOf(
        TraceSpec("CH1", "q_RF", "rad", SignalYellow, 2, 0),
        TraceSpec("CH2", "q_RR", "rad", SignalCyan, 2, 1)
    ),
    listOf(
        TraceSpec("CH1", "dq_L", "rad/s", SignalYellow, 3, 0),
        TraceSpec("CH2", "dq_R", "rad/s", SignalCyan, 3, 1),
        TraceSpec("CH3", "τ_WL×5", "0.2Nm", SignalMagenta, 3, 2),
        TraceSpec("CH4", "τ_WR×5", "0.2Nm", SignalMint, 3, 3)
    )
)

/** 1-2-5 "nice number" ceiling so graticule ticks read as clean values and the scale doesn't jitter. */
private fun niceCeil(v: Float): Float {
    var mag = 1f
    var x = v
    while (x >= 10f) { x /= 10f; mag *= 10f }
    while (x < 1f) { x *= 10f; mag /= 10f }
    val n = when {
        x <= 1f -> 1f
        x <= 2f -> 2f
        x <= 5f -> 5f
        else -> 10f
    }
    return n * mag
}

private fun formatTick(v: Float, scaleMax: Float): String {
    val dec = when {
        scaleMax >= 10f -> 0
        scaleMax >= 1f -> 1
        scaleMax >= 0.1f -> 2
        else -> 3
    }
    val body = "%.${dec}f".format(abs(v))
    return when {
        v > 0f -> "+$body"
        v < 0f -> "-$body"
        else -> body
    }
}

@Composable
fun OscilloscopeScreen(
    scopeSamples: List<ScopeSample>,
    scopePaused: Boolean,
    viewModel: BalanceViewModel
) {
    val context = LocalContext.current
    var groupIdx by remember { mutableIntStateOf(0) }
    // Bitmask of hidden channels within the active group (tap readout cell to mute/unmute)
    var mutedMask by remember { mutableIntStateOf(0) }

    val traces: List<TraceSpec> = TRACE_SETS[groupIdx]

    // Pre-allocated Path pool so 25 Hz draws create zero Path garbage
    val tracePaths = remember { List(4) { Path() } }
    val samples = scopeSamples
    val latest = samples.lastOrNull()

    // Compute active Y-axis scale once for both canvas & tick labels (snapped to 1-2-5)
    val maxAbs = remember(samples, groupIdx, mutedMask) {
        var peak = 0.4f
        for (i in samples.indices) {
            val s = samples[i]
            for (c in traces.indices) {
                if ((mutedMask and (1 shl c)) == 0) {
                    peak = max(peak, abs(scopeValue(s, traces[c].group, traces[c].ch)))
                }
            }
        }
        niceCeil(peak * 1.04f)
    }

    // Pre-measured axis labels: Y labels re-measured only when the 1-2-5 scale step changes
    val measurer = rememberTextMeasurer()
    val axisStyle = Mc02TextStyles.microLabel.copy(fontSize = 9.5.sp, letterSpacing = 0.sp, color = InkMuted)
    val yLabels: Array<TextLayoutResult> = remember(maxAbs, measurer) {
        Array(5) { r ->
            val v = maxAbs * (2 - r) / 2f
            measurer.measure(
                formatTick(v, maxAbs),
                if (r == 2) axisStyle.copy(color = InkPrimary, fontWeight = FontWeight.Bold) else axisStyle
            )
        }
    }
    val xLabels: Array<TextLayoutResult> = remember(measurer) {
        Array(X_TICK_LABELS.size) { i ->
            measurer.measure(
                X_TICK_LABELS[i],
                if (i == X_TICK_LABELS.lastIndex) axisStyle.copy(color = SignalCyan, fontWeight = FontWeight.Bold) else axisStyle
            )
        }
    }
    val density = LocalDensity.current
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(3f, 5f)) }
    // Stroke styles hoisted out of the draw scope (rebuilt only on density change)
    val traceStroke = remember(density) {
        Stroke(width = with(density) { 2.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Mc02Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.ModuleSpacing)
    ) {
        InstrumentModuleCard(
            indexTag = "01",
            title = "实时多通道数字示波器",
            microTag = "25HZ // 10.0S",
            accent = if (scopePaused) SignalAmber else SignalCyan,
            showLeftStripe = scopePaused
        ) {
            // Swiss Register Status Bar (Latin/numeric only; CJK hint lives on its own line)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SAMPLES %3d/%d".format(samples.size, BalanceViewModel.MAX_SCOPE_SAMPLES),
                    color = InkSecondary,
                    style = Mc02TextStyles.captionMono,
                    maxLines = 1
                )
                StatusPill(
                    text = if (scopePaused) "HOLD" else "RUN",
                    color = if (scopePaused) SignalAmber else SignalMint,
                    showDot = true
                )
            }
            Text(
                text = if (scopePaused) "已冻结 · 点击通道卡可单独隐藏波形" else "实时采样中 · 点击通道卡可单独隐藏波形",
                color = InkMuted,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 11.sp)
            )

            // 4-Column Segmented Group Keycap Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                GROUP_TABS.forEachIndexed { idx, name ->
                    SegmentedKeyChip(
                        label = name,
                        selected = idx == groupIdx,
                        onClick = {
                            groupIdx = idx
                            mutedMask = 0
                        },
                        accent = SignalCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Fixed 2-Column Live Readout Matrix (zero reflow jitter as signs flip)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var rowStart = 0
                while (rowStart < traces.size) {
                    val rowIdxStart = rowStart
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (colIdx in 0..1) {
                            val chIdx = rowIdxStart + colIdx
                            if (chIdx < traces.size) {
                                val tr = traces[chIdx]
                                val muted = (mutedMask and (1 shl chIdx)) != 0
                                val v = if (latest != null) scopeValue(latest, tr.group, tr.ch) else 0f
                                ScopeChannelCell(
                                    spec = tr,
                                    value = v,
                                    muted = muted,
                                    onToggleMute = { mutedMask = mutedMask xor (1 shl chIdx) },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    rowStart += 2
                }
            }

            // Tektronix-inspired Graticule Waveform Viewport
            ViewportFrame(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(296.dp),
                borderColor = if (scopePaused) SignalAmber else BorderHairline,
                fiducialColor = if (scopePaused) SignalAmber else BorderStrong
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Plot rect inside gutters: left = Y labels, bottom = X labels
                    val pxL = 40.dp.toPx()
                    val pxR = size.width - 10.dp.toPx()
                    val pxT = 12.dp.toPx()
                    val pxB = size.height - 20.dp.toPx()
                    val w = pxR - pxL
                    val h = pxB - pxT
                    val midY = pxT + h * 0.5f
                    val hairline = 1.dp.toPx()

                    // 4x4 major graticule with dashed interior divisions
                    for (r in 0..4) {
                        val y = pxT + h * (r / 4f)
                        val edge = r == 0 || r == 4
                        if (r == 2) continue
                        drawLine(
                            color = if (edge) BorderHairline else GraticuleMinor,
                            start = Offset(pxL, y),
                            end = Offset(pxR, y),
                            strokeWidth = hairline,
                            pathEffect = if (edge) null else dashEffect
                        )
                    }
                    for (c in 0..4) {
                        val x = pxL + w * (c / 4f)
                        val edge = c == 0 || c == 4
                        drawLine(
                            color = if (edge) BorderHairline else GraticuleMinor,
                            start = Offset(x, pxT),
                            end = Offset(x, pxB),
                            strokeWidth = hairline,
                            pathEffect = if (edge) null else dashEffect
                        )
                    }

                    // Minor 1/5-division ticks along zero axis and centre vertical (Tek graticule)
                    val tickHalf = 2.5.dp.toPx()
                    val midX = pxL + w * 0.5f
                    for (k in 0..19) {
                        val tx = pxL + w * (k / 20f)
                        drawLine(BorderStrong, Offset(tx, midY - tickHalf), Offset(tx, midY + tickHalf), hairline)
                        val ty = pxT + h * (k / 20f)
                        drawLine(BorderStrong, Offset(midX - tickHalf, ty), Offset(midX + tickHalf, ty), hairline)
                    }

                    // Zero reference line (1.5.dp) + left-edge ground marker
                    drawLine(
                        color = BorderStrong,
                        start = Offset(pxL - 6.dp.toPx(), midY),
                        end = Offset(pxR, midY),
                        strokeWidth = 1.5.dp.toPx()
                    )

                    // Y-axis tick stubs + labels (right-aligned in gutter, centred on each graticule row)
                    for (r in 0..4) {
                        val y = pxT + h * (r / 4f)
                        drawLine(BorderStrong, Offset(pxL - 4.dp.toPx(), y), Offset(pxL, y), hairline)
                        val lbl = yLabels[r]
                        drawText(
                            textLayoutResult = lbl,
                            topLeft = Offset(pxL - 6.dp.toPx() - lbl.size.width, y - lbl.size.height * 0.5f)
                        )
                    }
                    // X-axis labels centred under major vertical rules (end labels pinned inside)
                    for (i in 0..4) {
                        val x = pxL + w * (i / 4f)
                        val lbl = xLabels[i]
                        val lx = when (i) {
                            0 -> pxL - 2.dp.toPx()
                            4 -> pxR - lbl.size.width + 4.dp.toPx()
                            else -> x - lbl.size.width * 0.5f
                        }
                        drawText(textLayoutResult = lbl, topLeft = Offset(lx, pxB + 4.dp.toPx()))
                    }

                    // Draw active waveforms using pre-allocated Paths (index loops: zero iterator garbage)
                    val n = samples.size
                    if (n >= 2) {
                        val maxN = BalanceViewModel.MAX_SCOPE_SAMPLES
                        val stepX = w / (maxN - 1).coerceAtLeast(1)
                        val startIdxOffset = maxN - n
                        val amp = h * 0.5f * 0.96f
                        val invMax = 1f / maxAbs

                        for (chIdx in traces.indices) {
                            if ((mutedMask and (1 shl chIdx)) != 0) continue
                            val tr = traces[chIdx]
                            val path = tracePaths[chIdx]
                            path.reset()
                            for (idx in 0 until n) {
                                val x = pxL + (startIdxOffset + idx) * stepX
                                val norm = (scopeValue(samples[idx], tr.group, tr.ch) * invMax).coerceIn(-1f, 1f)
                                val y = midY - norm * amp
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            clipRect(pxL, pxT - 2f, pxR + 1f, pxB + 2f) {
                                drawPath(path = path, color = tr.color, style = traceStroke)
                            }
                        }

                        // NOW cursor hairline + live right-edge dots with glow halo
                        drawLine(SignalCyan.copy(alpha = 0.35f), Offset(pxR, pxT), Offset(pxR, pxB), hairline)
                        val lastS = samples[n - 1]
                        for (chIdx in traces.indices) {
                            if ((mutedMask and (1 shl chIdx)) != 0) continue
                            val tr = traces[chIdx]
                            val norm = (scopeValue(lastS, tr.group, tr.ch) * invMax).coerceIn(-1f, 1f)
                            val c = Offset(pxR, midY - norm * amp)
                            drawCircle(color = tr.color.copy(alpha = 0.26f), radius = 6.dp.toPx(), center = c)
                            drawCircle(color = tr.color, radius = 3.dp.toPx(), center = c)
                        }
                    }
                }

                // Freeze state badge inside viewport
                if (scopePaused) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 16.dp, end = 14.dp)
                            .background(SignalAmber, RoundedCornerShape(Mc02Dimens.RadiusTag))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "FROZEN",
                            color = Color(0xFF06090D),
                            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }

            // Bottom 48.dp+ Transport & 14-Channel CSV Export Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TactileKeyButton(
                    text = if (scopePaused) "恢复采样" else "暂停冻结",
                    onClick = viewModel::toggleScopePaused,
                    accent = if (scopePaused) SignalMint else SignalAmber,
                    filled = true,
                    modifier = Modifier.weight(1.2f)
                )
                TactileKeyButton(
                    text = "清屏",
                    onClick = viewModel::resetScope,
                    accent = InkSecondary,
                    filled = false,
                    modifier = Modifier.weight(0.8f)
                )
                TactileKeyButton(
                    text = "导出 CSV",
                    sublabel = "14CH (${samples.size})",
                    onClick = {
                        val csv = viewModel.exportScopeCsv()
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "MC02_RL_Scope_${System.currentTimeMillis()}.csv")
                            putExtra(Intent.EXTRA_TEXT, csv)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "导出示波器 CSV 数据"))
                    },
                    accent = SignalCyan,
                    filled = false,
                    modifier = Modifier.weight(1.1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun ScopeChannelCell(
    spec: TraceSpec,
    value: Float,
    muted: Boolean,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    val stripeColor = if (muted) InkMuted else spec.color
    Column(
        modifier = modifier
            .heightIn(min = Mc02Dimens.MinTouchHeight)
            .alpha(if (muted) 0.40f else 1f)
            .clip(shape)
            .background(BgCell, shape)
            .drawBehind { drawRect(stripeColor, size = Size(3.dp.toPx(), size.height)) }
            .border(1.dp, if (muted) BorderHairline else spec.color.copy(alpha = 0.45f), shape)
            .clickable(role = Role.Switch, onClick = onToggleMute)
            .padding(start = 3.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${spec.chCode} ${spec.label}",
                color = if (muted) InkMuted else spec.color,
                style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (muted) {
                Text(
                    text = "OFF",
                    color = InkMuted,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    softWrap = false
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
                color = if (muted) InkMuted else InkPrimary,
                style = Mc02TextStyles.metricValue,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = spec.unit,
                color = InkMuted,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
