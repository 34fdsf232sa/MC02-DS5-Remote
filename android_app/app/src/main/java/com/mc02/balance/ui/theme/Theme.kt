package com.mc02.balance.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDeep = Color(0xFF080C14)
val BgCard = Color(0xFF111927)
val BgCardElevated = Color(0xFF182336)
val BorderSubtle = Color(0xFF24324A)

val CyanAccent = Color(0xFF00E5FF)
val EmeraldOk = Color(0xFF00E676)
val AmberWarn = Color(0xFFFFB300)
val CrimsonDanger = Color(0xFFFF1744)
val VioletAccent = Color(0xFFB388FF)
val OrangeAccent = Color(0xFFFF6D00)

val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val Mc02DarkColorScheme = darkColorScheme(
    primary = CyanAccent,
    onPrimary = Color(0xFF001F26),
    primaryContainer = Color(0xFF003642),
    onPrimaryContainer = Color(0xFFB2F5FF),
    secondary = EmeraldOk,
    onSecondary = Color(0xFF00210E),
    tertiary = VioletAccent,
    background = BgDeep,
    onBackground = TextPrimary,
    surface = BgCard,
    onSurface = TextPrimary,
    surfaceVariant = BgCardElevated,
    onSurfaceVariant = TextSecondary,
    error = CrimsonDanger,
    onError = Color.White,
    outline = BorderSubtle
)

@Composable
fun Mc02BalanceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Mc02DarkColorScheme,
        content = content
    )
}
