package com.mc02.balance.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.components.SegmentedMatrixBar
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02Theme

/**
 * UI v4 Cortex-M7 DWT inference budget meter (0..2000 us target) upgraded to Pin 2's
 * 3-row × 28-column segmented square-pixel LED matrix bar:
 * - <25% nominal (fillColor / Orbit Mint), 25-60% caution (amber), >=60% danger (danger),
 * - Preserves 25/50/75% (500/1000/1500 us) scale notches and vertical amber peak-hold line.
 */
@Composable
fun DwtBudgetGauge(
    lastRatio: Float,
    peakRatio: Float,
    fillColor: Color = Mc02Theme.palette.spot,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(Mc02ShapeTokens.KeyChipShape)
            .background(p.oledCard, Mc02ShapeTokens.KeyChipShape)
            .border(1.dp, p.oledBorder, Mc02ShapeTokens.KeyChipShape)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        SegmentedMatrixBar(
            fraction = lastRatio,
            columns = 28,
            rows = 3,
            activeColor = fillColor,
            warnFraction = 0.25f,
            warnColor = p.amber,
            dangerFraction = 0.60f,
            dangerColor = p.danger,
            peakFraction = peakRatio,
            showQuarterNotches = true,
            onOledSurface = true,
            barHeight = 20.dp
        )
    }
}
