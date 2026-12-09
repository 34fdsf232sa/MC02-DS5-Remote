package com.mc02.balance.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.theme.Mc02Theme
import kotlin.math.roundToInt

/**
 * 20-block square pixel Cortex-M7 DWT inference budget meter (0..2000 us target).
 * Segments: <25% nominal (fillColor), 25-60% caution (amber), >=60% danger (danger),
 * plus an amber vertical peak-hold line.
 */
@Composable
fun DwtBudgetGauge(
    lastRatio: Float,
    peakRatio: Float,
    fillColor: Color = Mc02Theme.palette.mint,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val segments = 20

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .background(p.surface)
            .border(1.dp, p.matrixLine)
            .padding(2.dp)
    ) {
        val gap = 2.dp.toPx()
        val segW = (size.width - gap * (segments - 1)) / segments
        val litCount = (lastRatio * segments).roundToInt().coerceIn(0, segments)

        for (i in 0 until segments) {
            val x = i * (segW + gap)
            val color = if (i < litCount) {
                when {
                    i >= 12 -> p.danger
                    i >= 5 -> p.amber
                    else -> fillColor
                }
            } else {
                p.surfaceRaised
            }
            drawRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height)
            )
        }

        // 25 / 50 / 75% scale notches (500 / 1000 / 1500 us)
        val notchW = 1.dp.toPx()
        for (k in 1..3) {
            val nx = size.width * (k / 4f)
            drawLine(p.matrixStrong, Offset(nx, 0f), Offset(nx, size.height * 0.28f), notchW)
            drawLine(p.matrixStrong, Offset(nx, size.height * 0.72f), Offset(nx, size.height), notchW)
        }

        // Peak-hold vertical amber marker
        if (peakRatio > 0.005f) {
            val px = (peakRatio.coerceIn(0f, 1f) * size.width).coerceIn(1f, size.width - 1f)
            drawLine(
                color = p.amber,
                start = Offset(px, 0f),
                end = Offset(px, size.height),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}
