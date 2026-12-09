package com.mc02.balance.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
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
    val ContentInset = 12.dp
    val PanelGap = 16.dp
    val MinTouch = 48.dp
    val PrimaryKey = 56.dp
    val DeadZone = 8.dp
    val StrokeStrong = 1.dp
    val ActiveBar = 3.dp
    val TickStrip = 4.dp
    val Fiducial = 4.dp

    // Legacy compatibility dimens (all radii strictly 0.dp per MATRIX // VOID 0px rule)
    val RadiusTag = 0.dp
    val RadiusKey = 0.dp
    val RadiusFrame = 0.dp
    val BorderWidth = 1.dp
    val ScreenPadding = 12.dp
    val ModuleSpacing = 16.dp
    val MinTouchHeight = 48.dp

    /** True 1 physical pixel width on the active display density. */
    @Composable
    @ReadOnlyComposable
    fun hairlineDp(): Dp = with(LocalDensity.current) { (1f / density).dp }
}

private val ZeroCornerShape = CutCornerShape(0.dp)

val Mc02Shapes = Shapes(
    extraSmall = ZeroCornerShape,
    small = ZeroCornerShape,
    medium = ZeroCornerShape,
    large = ZeroCornerShape,
    extraLarge = ZeroCornerShape
)
