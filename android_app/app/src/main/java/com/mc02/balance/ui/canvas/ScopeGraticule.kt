package com.mc02.balance.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.InstrumentViewport
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.theme.Mc02Palette
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.ScopeSample
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Immutable channel descriptor. Values are fetched through [scopeValue] with primitive
 * (group, channel) codes so the 25 Hz draw loop never boxes Floats through a lambda.
 */
data class ScopeTraceSpec(
    val chCode: String,
    val label: String,
    val unit: String,
    val group: Int,
    val ch: Int
)

fun scopeValue(s: ScopeSample, group: Int, ch: Int): Float = when (group) {
    0 -> when (ch) {
        0 -> s.rollDeg
        1 -> s.pitchDeg
        2 -> s.gyroYRadS * 10f
        else -> s.yawDeg * 0.1f
    }
    1 -> when (ch) {
        0 -> s.qHipLf
        1 -> s.qHipLr
        2 -> s.tauHipLf * 0.1f
        else -> s.tauHipLr * 0.1f
    }
    2 -> when (ch) {
        0 -> s.qHipRf
        1 -> s.qHipRr
        2 -> s.tauHipRf * 0.1f
        else -> s.tauHipRr * 0.1f
    }
    3 -> when (ch) {
        0 -> s.dqWheelL
        1 -> s.dqWheelR
        2 -> s.tauWheelL * 5f
        else -> s.tauWheelR * 5f
    }
    4 -> when (ch) {
        0 -> s.gimbalYawDeg
        1 -> s.gimbalPitchDeg
        2 -> s.vEstMps
        else -> s.inferLastUs * 0.01f
    }
    else -> when (ch) {
        0 -> s.wpmVoltageV
        1 -> s.wpmCurrentA
        2 -> s.wpmPowerW * 0.1f
        else -> s.wpmSagPct
    }
}

val SCOPE_GROUP_LABELS = listOf("01 姿态", "02 左腿", "03 右腿", "04 双轮", "05 云台策略", "06 功率母线")

val SCOPE_TRACE_SETS: List<List<ScopeTraceSpec>> = listOf(
    listOf(
        ScopeTraceSpec("CH1", "Roll", "deg", 0, 0),
        ScopeTraceSpec("CH2", "Pitch", "deg", 0, 1),
        ScopeTraceSpec("CH3", "GyroY×10", "0.1r/s", 0, 2),
        ScopeTraceSpec("CH4", "Yaw/10", "10deg", 0, 3)
    ),
    listOf(
        ScopeTraceSpec("CH1", "q_LF", "rad", 1, 0),
        ScopeTraceSpec("CH2", "q_LR", "rad", 1, 1),
        ScopeTraceSpec("CH3", "τ_LF/10", "10Nm", 1, 2),
        ScopeTraceSpec("CH4", "τ_LR/10", "10Nm", 1, 3)
    ),
    listOf(
        ScopeTraceSpec("CH1", "q_RF", "rad", 2, 0),
        ScopeTraceSpec("CH2", "q_RR", "rad", 2, 1),
        ScopeTraceSpec("CH3", "τ_RF/10", "10Nm", 2, 2),
        ScopeTraceSpec("CH4", "τ_RR/10", "10Nm", 2, 3)
    ),
    listOf(
        ScopeTraceSpec("CH1", "dq_L", "rad/s", 3, 0),
        ScopeTraceSpec("CH2", "dq_R", "rad/s", 3, 1),
        ScopeTraceSpec("CH3", "τ_WL×5", "0.2Nm", 3, 2),
        ScopeTraceSpec("CH4", "τ_WR×5", "0.2Nm", 3, 3)
    ),
    listOf(
        ScopeTraceSpec("CH1", "GimbalYaw", "deg", 4, 0),
        ScopeTraceSpec("CH2", "GimbalPitch", "deg", 4, 1),
        ScopeTraceSpec("CH3", "vEst", "m/s", 4, 2),
        ScopeTraceSpec("CH4", "DWT/100", "100us", 4, 3)
    ),
    listOf(
        ScopeTraceSpec("CH1", "Bus V", "V", 5, 0),
        ScopeTraceSpec("CH2", "Curr A", "A", 5, 1),
        ScopeTraceSpec("CH3", "Power/10", "10W", 5, 2),
        ScopeTraceSpec("CH4", "Sag %", "%", 5, 3)
    )
)

fun scopeTraceColor(palette: Mc02Palette, chIdx: Int): Color = when (chIdx) {
    0 -> palette.trace1
    1 -> palette.trace2
    2 -> palette.trace3
    else -> palette.trace4
}

/** Colorblind-safe dash pattern per channel: CH1/CH2 solid, CH3 2-2 dash, CH4 6-2 dash. */
fun scopeTraceDashIntervals(chIdx: Int, density: Float): FloatArray? = when (chIdx) {
    2 -> floatArrayOf(3f * density, 3f * density)
    3 -> floatArrayOf(8f * density, 3f * density)
    else -> null
}

private val X_TICK_LABELS = arrayOf("-10.0s", "-7.5s", "-5.0s", "-2.5s", "NOW")

private fun niceCeil(v: Float): Float {
    var mag = 1f
    var x = v.coerceAtLeast(1e-3f)
    while (x >= 10f) {
        x /= 10f
        mag *= 10f
    }
    while (x < 1f) {
        x *= 10f
        mag /= 10f
    }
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

/**
 * 25 Hz 4-channel oscilloscope graticule with Tek-style 1-2-5 autoscale, colorblind-safe
 * `trace1..4` dash patterns, `matrixStrong` zero datum line, 3.dp solid `NOW` square markers,
 * magenta `FROZEN` status block, and tap-to-place vertical measurement cursor with knockout card.
 */
@Composable
fun ScopeGraticule(
    samples: List<ScopeSample>,
    traces: List<ScopeTraceSpec>,
    mutedMask: Int,
    scopePaused: Boolean,
    cursorFraction: Float?,
    onCursorFractionChange: (Float?) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()

    val tracePaths = remember { List(4) { Path() } }

    // Tek-style 1-2-5 autoscale computed once per sample update / group / mute mask
    val maxAbs = remember(samples, traces, mutedMask) {
        var peak = 0.4f
        for (i in samples.indices) {
            val s = samples[i]
            for (c in traces.indices) {
                if ((mutedMask and (1 shl c)) == 0) {
                    val v = scopeValue(s, traces[c].group, traces[c].ch)
                    if (v.isFinite()) peak = max(peak, abs(v))
                }
            }
        }
        niceCeil(peak * 1.06f)
    }

    val axisStyle = Mc02TextStyles.microLabel.copy(fontSize = 9.5.sp, letterSpacing = 0.sp, color = p.ink3)
    val yLabels: Array<TextLayoutResult> = remember(maxAbs, measurer, p) {
        Array(5) { r ->
            val v = maxAbs * (2 - r) / 2f
            measurer.measure(
                text = formatTick(v, maxAbs),
                style = if (r == 2) axisStyle.copy(color = p.ink, fontWeight = FontWeight.Bold) else axisStyle
            )
        }
    }
    val xLabels: Array<TextLayoutResult> = remember(measurer, p) {
        Array(X_TICK_LABELS.size) { i ->
            measurer.measure(
                text = X_TICK_LABELS[i],
                style = if (i == X_TICK_LABELS.lastIndex) {
                    axisStyle.copy(color = p.cobaltInk, fontWeight = FontWeight.Bold)
                } else {
                    axisStyle
                }
            )
        }
    }

    val minorDashEffect = remember(density) {
        PathEffect.dashPathEffect(floatArrayOf(2f * density.density, 3f * density.density))
    }
    val traceStrokes = remember(density) {
        Array(4) { chIdx ->
            val intervals = scopeTraceDashIntervals(chIdx, density.density)
            Stroke(
                width = with(density) { 1.8.dp.toPx() },
                cap = StrokeCap.Butt,
                join = StrokeJoin.Miter,
                pathEffect = intervals?.let { PathEffect.dashPathEffect(it) }
            )
        }
    }

    val pxLDp = 42.dp
    val pxRDp = 10.dp
    val latestCursor by rememberUpdatedState(cursorFraction)
    val latestOnCursorChange by rememberUpdatedState(onCursorFractionChange)

    InstrumentViewport(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures { offset ->
                val pxL = pxLDp.toPx()
                val pxR = size.width - pxRDp.toPx()
                val plotW = (pxR - pxL).coerceAtLeast(1f)
                val frac = ((offset.x - pxL) / plotW).coerceIn(0f, 1f)
                val cur = latestCursor
                if (cur != null && abs(cur - frac) < 0.04f) {
                    latestOnCursorChange(null)
                } else {
                    latestOnCursorChange(frac)
                }
            }
        },
        borderColor = if (scopePaused) p.magenta else p.matrixLine,
        fiducialColor = if (scopePaused) p.magenta else p.matrixStrong,
        showGrid = false
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pxL = pxLDp.toPx()
            val pxR = size.width - pxRDp.toPx()
            val pxT = 12.dp.toPx()
            val pxB = size.height - 20.dp.toPx()
            val w = (pxR - pxL).coerceAtLeast(1f)
            val h = (pxB - pxT).coerceAtLeast(1f)
            val midY = pxT + h * 0.5f
            val midX = pxL + w * 0.5f
            val hair = 1f

            // 8x8 interior minor subdivisions (matrixFaint dashed)
            for (r in 1 until 8) {
                if (r % 2 == 0) continue
                val y = pxT + h * (r / 8f)
                drawLine(p.matrixFaint, Offset(pxL, y), Offset(pxR, y), hair, pathEffect = minorDashEffect)
            }
            for (c in 1 until 8) {
                if (c % 2 == 0) continue
                val x = pxL + w * (c / 8f)
                drawLine(p.matrixFaint, Offset(x, pxT), Offset(x, pxB), hair, pathEffect = minorDashEffect)
            }

            // 4x4 major graticule (matrixLine)
            for (r in 0..4) {
                if (r == 2) continue
                val y = pxT + h * (r / 4f)
                drawLine(p.matrixLine, Offset(pxL, y), Offset(pxR, y), hair)
            }
            for (c in 0..4) {
                val x = pxL + w * (c / 4f)
                drawLine(p.matrixLine, Offset(x, pxT), Offset(x, pxB), hair)
            }

            // Minor 1/5-division ticks along zero horizontal & center vertical
            val tickHalf = 2.5.dp.toPx()
            for (k in 0..19) {
                val tx = pxL + w * (k / 20f)
                drawLine(p.matrixStrong, Offset(tx, midY - tickHalf), Offset(tx, midY + tickHalf), hair)
                val ty = pxT + h * (k / 20f)
                drawLine(p.matrixStrong, Offset(midX - tickHalf, ty), Offset(midX + tickHalf, ty), hair)
            }

            // Zero datum line (matrixStrong, 1.5.dp)
            drawLine(
                color = p.matrixStrong,
                start = Offset(pxL - 5.dp.toPx(), midY),
                end = Offset(pxR, midY),
                strokeWidth = 1.5.dp.toPx()
            )

            // Y-axis tick stubs + labels
            for (r in 0..4) {
                val y = pxT + h * (r / 4f)
                drawLine(p.matrixStrong, Offset(pxL - 4.dp.toPx(), y), Offset(pxL, y), hair)
                val lbl = yLabels[r]
                drawText(
                    textLayoutResult = lbl,
                    topLeft = Offset(pxL - 6.dp.toPx() - lbl.size.width, y - lbl.size.height * 0.5f)
                )
            }

            // X-axis labels
            for (i in 0..4) {
                val x = pxL + w * (i / 4f)
                val lbl = xLabels[i]
                val lx = when (i) {
                    0 -> pxL
                    4 -> pxR - lbl.size.width
                    else -> x - lbl.size.width * 0.5f
                }
                drawText(textLayoutResult = lbl, topLeft = Offset(lx, pxB + 4.dp.toPx()))
            }

            // Waveforms (zero-alloc Path reuse)
            val n = samples.size
            val maxN = BalanceViewModel.MAX_SCOPE_SAMPLES
            val stepX = w / (maxN - 1).coerceAtLeast(1)
            val startIdxOffset = maxN - n
            val amp = h * 0.5f * 0.96f
            val invMax = 1f / maxAbs

            if (n >= 2) {
                for (chIdx in traces.indices) {
                    if ((mutedMask and (1 shl chIdx)) != 0) continue
                    val tr = traces[chIdx]
                    val path = tracePaths[chIdx]
                    path.reset()
                    for (idx in 0 until n) {
                        val x = pxL + (startIdxOffset + idx) * stepX
                        val raw = scopeValue(samples[idx], tr.group, tr.ch)
                        val norm = (if (raw.isFinite()) raw * invMax else 0f).coerceIn(-1f, 1f)
                        val y = midY - norm * amp
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    clipRect(pxL, pxT - 2f, pxR + 1f, pxB + 2f) {
                        drawPath(
                            path = path,
                            color = scopeTraceColor(p, chIdx),
                            style = traceStrokes[chIdx]
                        )
                    }
                }

                // NOW hairline + crisp 3.dp solid square endpoint markers (no glow)
                drawLine(p.cobaltInk.copy(alpha = 0.45f), Offset(pxR, pxT), Offset(pxR, pxB), hair)
                val lastS = samples[n - 1]
                val sq = 3.5.dp.toPx()
                for (chIdx in traces.indices) {
                    if ((mutedMask and (1 shl chIdx)) != 0) continue
                    val tr = traces[chIdx]
                    val raw = scopeValue(lastS, tr.group, tr.ch)
                    val norm = (if (raw.isFinite()) raw * invMax else 0f).coerceIn(-1f, 1f)
                    val cy = midY - norm * amp
                    drawRect(
                        color = scopeTraceColor(p, chIdx),
                        topLeft = Offset(pxR - sq, cy - sq * 0.5f),
                        size = Size(sq, sq)
                    )
                }
            }

            // Vertical measurement cursor + sample intersection squares
            val cFrac = cursorFraction
            if (cFrac != null && n > 0) {
                val slot = (cFrac * (maxN - 1)).roundToInt()
                val sampleIdx = (slot - startIdxOffset).coerceIn(0, n - 1)
                val cxp = pxL + (startIdxOffset + sampleIdx) * stepX
                drawLine(p.ink, Offset(cxp, pxT), Offset(cxp, pxB), 1.dp.toPx())

                val curS = samples[sampleIdx]
                val mSq = 4.dp.toPx()
                for (chIdx in traces.indices) {
                    if ((mutedMask and (1 shl chIdx)) != 0) continue
                    val tr = traces[chIdx]
                    val raw = scopeValue(curS, tr.group, tr.ch)
                    val norm = (if (raw.isFinite()) raw * invMax else 0f).coerceIn(-1f, 1f)
                    val cy = midY - norm * amp
                    drawRect(
                        color = scopeTraceColor(p, chIdx),
                        topLeft = Offset(cxp - mSq * 0.5f, cy - mSq * 0.5f),
                        size = Size(mSq, mSq)
                    )
                }
            }
        }

        // Magenta FROZEN block when paused
        if (scopePaused) {
            StatusBlock(
                text = "FROZEN",
                fillColor = p.magenta,
                textColor = Color.Black,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp)
            )
        }

        // Knockout cursor readout card (placed opposite side of cursor so it never occludes cursor line)
        val cFrac = cursorFraction
        if (cFrac != null && samples.isNotEmpty()) {
            val maxN = BalanceViewModel.MAX_SCOPE_SAMPLES
            val startIdxOffset = maxN - samples.size
            val slot = (cFrac * (maxN - 1)).roundToInt()
            val sampleIdx = (slot - startIdxOffset).coerceIn(0, samples.lastIndex)
            val curS = samples[sampleIdx]
            val dtSec = curS.timeSec - samples.last().timeSec
            val cardOnLeft = cFrac > 0.5f

            Column(
                modifier = Modifier
                    .align(if (cardOnLeft) Alignment.TopStart else Alignment.TopEnd)
                    .padding(
                        start = if (cardOnLeft) 48.dp else 12.dp,
                        end = if (cardOnLeft) 12.dp else 12.dp,
                        top = if (!cardOnLeft && scopePaused) 36.dp else 12.dp
                    )
                    .background(p.surface)
                    .border(1.dp, p.matrixStrong)
                    .padding(horizontal = 7.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "T %+.2fs".format(dtSec),
                    color = p.ink,
                    style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    softWrap = false
                )
                for (chIdx in traces.indices) {
                    val tr = traces[chIdx]
                    val isMuted = (mutedMask and (1 shl chIdx)) != 0
                    val v = scopeValue(curS, tr.group, tr.ch)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(if (isMuted) p.ink3 else scopeTraceColor(p, chIdx))
                        )
                        Text(
                            text = if (isMuted) "${tr.label} OFF" else "${tr.label} %+06.2f".format(v),
                            color = if (isMuted) p.ink3 else p.ink2,
                            style = Mc02TextStyles.microLabel,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
