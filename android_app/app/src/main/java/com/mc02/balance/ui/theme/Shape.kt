package com.mc02.balance.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object Mc02Dimens {
    val RadiusTag = 2.dp
    val RadiusKey = 4.dp
    val RadiusFrame = 6.dp
    val BorderWidth = 1.dp
    val ScreenPadding = 12.dp
    val ModuleSpacing = 10.dp
    val MinTouchHeight = 48.dp
}

val Mc02Shapes = Shapes(
    extraSmall = RoundedCornerShape(Mc02Dimens.RadiusTag),
    small = RoundedCornerShape(Mc02Dimens.RadiusKey),
    medium = RoundedCornerShape(Mc02Dimens.RadiusFrame),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp)
)
