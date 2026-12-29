package com.mc02.balance.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object Mc02Dimens {
    val Unit = 4.dp
    val Module = 8.dp
    val Row = 24.dp
    val ContentInset = 14.dp
    val PanelGap = 14.dp
    val MinTouch = 48.dp
    val PrimaryKey = 54.dp
    val DeadZone = 8.dp
    val StrokeStrong = 1.dp
    val ActiveBar = 3.dp
    val TickStrip = 4.dp
    val Fiducial = 4.dp

    // UI v4 3-layer geometry tokens (ORBIT TERMINAL × LOSEVA.PRO)
    val StageChamfer = 14.dp
    val OledCardRadius = 22.dp
    val OledSubCardRadius = 16.dp
    val ChipRadius = 12.dp
    val PillRadius = 999.dp

    // Compatibility dimens
    val RadiusTag = 4.dp
    val RadiusKey = 999.dp
    val RadiusFrame = 22.dp
    val BorderWidth = 1.dp
    val ScreenPadding = 14.dp
    val ModuleSpacing = 14.dp
    val MinTouchHeight = 48.dp

    /** True 1 physical pixel width on the active display density. */
    @Composable
    @ReadOnlyComposable
    fun hairlineDp(): Dp = with(LocalDensity.current) { (1f / density).dp }
}

/**
 * UI v4 Three-Layer Geometric Contrast:
 * 1. [ChamferStageShape] — Pin 1 45° diagonal cut-corner stage
 * 2. [OledCardShape] / [OledSubCardShape] — Pin 2 22.dp / 16.dp rounded OLED hardware card
 * 3. [PillActionShape] — Pin 2 999.dp high-contrast inverted pill CTA
 * 4. [MicroPixelShape] — Strict 0px pixel bars & micro-badges
 */
object Mc02ShapeTokens {
    val ChamferStageShape = CutCornerShape(topStart = Mc02Dimens.StageChamfer, bottomEnd = Mc02Dimens.StageChamfer)
    val ChamferBadgeShape = CutCornerShape(topStart = 6.dp, bottomEnd = 6.dp)
    val OledCardShape = RoundedCornerShape(Mc02Dimens.OledCardRadius)
    val OledSubCardShape = RoundedCornerShape(Mc02Dimens.OledSubCardRadius)
    val KeyChipShape = RoundedCornerShape(Mc02Dimens.ChipRadius)
    val PillActionShape = RoundedCornerShape(Mc02Dimens.PillRadius)
    val MicroBadgeShape = RoundedCornerShape(4.dp)
    val MicroPixelShape = RoundedCornerShape(0.dp)
}

val Mc02Shapes = Shapes(
    extraSmall = Mc02ShapeTokens.MicroBadgeShape,
    small = Mc02ShapeTokens.KeyChipShape,
    medium = Mc02ShapeTokens.OledSubCardShape,
    large = Mc02ShapeTokens.OledCardShape,
    extraLarge = Mc02ShapeTokens.PillActionShape
)
