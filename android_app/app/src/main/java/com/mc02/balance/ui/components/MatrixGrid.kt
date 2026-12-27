package com.mc02.balance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme

/**
 * Draws an exposed 1 physical-pixel square/column matrix across a container in a single pass,
 * avoiding per-cell Composable overhead at 50 Hz.
 */
fun Modifier.exposedMatrix(
    cols: Int,
    rows: Int,
    lineColor: Color,
    drawOuterBorder: Boolean = false,
    strokePx: Float = 1f
): Modifier = this.drawBehind {
    val safeCols = cols.coerceAtLeast(1)
    val safeRows = rows.coerceAtLeast(1)
    val cellW = size.width / safeCols
    val cellH = size.height / safeRows

    for (c in 1 until safeCols) {
        val x = c * cellW
        drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = strokePx)
    }
    for (r in 1 until safeRows) {
        val y = r * cellH
        drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = strokePx)
    }
    if (drawOuterBorder) {
        drawLine(lineColor, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = strokePx)
        drawLine(lineColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = strokePx)
        drawLine(lineColor, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = strokePx)
        drawLine(lineColor, Offset(size.width, 0f), Offset(size.width, size.height), strokeWidth = strokePx)
    }
}

/**
 * Draws crisp 45-degree diagonal hazard/transition stripes in a single pass.
 */
fun Modifier.hazardStripes(
    stripeColor: Color,
    backgroundColor: Color? = null,
    stripeWidth: Dp = 4.dp
): Modifier = this.drawBehind {
    if (backgroundColor != null) {
        drawRect(backgroundColor)
    }
    val w = stripeWidth.toPx().coerceAtLeast(2f)
    val period = w * 2f
    clipRect {
        val diag = size.width + size.height
        var x = -size.height
        while (x < diag) {
            drawLine(
                color = stripeColor,
                start = Offset(x, size.height),
                end = Offset(x + size.height, 0f),
                strokeWidth = w
            )
            x += period
        }
    }
}

/**
 * Matrix telemetry cell with uppercase micro-label on top, optional unit, and fixed-width tabular readout.
 */
@Composable
fun MatrixCell(
    label: String,
    value: String,
    unit: String = "",
    valueColor: Color? = null,
    labelColor: Color? = null,
    valueStyle: TextStyle = Mc02TextStyles.metricValue,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = labelColor ?: p.ink3,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (unit.isNotBlank()) {
                Text(
                    text = unit,
                    color = p.ink2,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        Text(
            text = value,
            color = valueColor ?: p.ink,
            style = valueStyle,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Pin 3 bottom-edge alternating black/white telemetry heartbeat ruler (4.dp tall).
 * Advances 1 tick unit per received frame (`rxCount`) and freezes immediately when `isStale` or disconnected.
 */
@Composable
fun HeartbeatTickStrip(
    rxCount: Long,
    isLive: Boolean,
    isStale: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val tickOn = when {
        !isLive -> p.matrixLine
        isStale -> p.amber
        else -> p.ink2
    }
    val tickOff = p.surface

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
    ) {
        drawRect(tickOff)
        val toothW = 6.dp.toPx().coerceAtLeast(3f)
        val period = toothW * 2.5f
        val phase = if (isLive && !isStale) (((rxCount % 1024L).toFloat() * 1.5f) % period) else 0f
        var x = -phase - period
        while (x < size.width) {
            val left = x.coerceAtLeast(0f)
            val right = (x + toothW).coerceAtMost(size.width)
            if (right > left) {
                drawRect(
                    color = tickOn,
                    topLeft = Offset(left, 0f),
                    size = Size(right - left, size.height)
                )
            }
            x += period
        }
        drawLine(p.matrixLine, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
    }
}

/**
 * 4.dp calibration ruler strip for IndexedDock where the active tab span is solidly highlighted in cobalt.
 */
@Composable
fun CalibrationTicks(
    segments: Int,
    activeIndex: Int,
    activeColor: Color,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(Mc02Dimens.TickStrip)
    ) {
        drawRect(p.surface)
        val safeSegs = segments.coerceAtLeast(1)
        val segW = size.width / safeSegs
        val toothW = 4.dp.toPx().coerceAtLeast(2f)
        val period = toothW * 2f

        var x = 0f
        while (x < size.width) {
            val right = (x + toothW).coerceAtMost(size.width)
            drawRect(
                color = p.matrixStrong,
                topLeft = Offset(x, 0f),
                size = Size(right - x, size.height)
            )
            x += period
        }

        if (activeIndex in 0 until safeSegs) {
            drawRect(
                color = activeColor,
                topLeft = Offset(activeIndex * segW, 0f),
                size = Size(segW, size.height)
            )
        }
    }
}
