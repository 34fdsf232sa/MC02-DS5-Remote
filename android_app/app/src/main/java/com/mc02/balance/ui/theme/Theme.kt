package com.mc02.balance.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Mc02DarkColorScheme = darkColorScheme(
    primary = SignalCyan,
    onPrimary = Color(0xFF04181E),
    primaryContainer = CyanSurface,
    onPrimaryContainer = Color(0xFFB8F6FF),
    secondary = SignalMint,
    onSecondary = Color(0xFF041D0E),
    secondaryContainer = MintSurface,
    onSecondaryContainer = Color(0xFFB3FFD4),
    tertiary = SignalViolet,
    onTertiary = Color(0xFF140A29),
    tertiaryContainer = VioletSurface,
    onTertiaryContainer = Color(0xFFE3D4FF),
    background = BgVoid,
    onBackground = InkPrimary,
    surface = BgPanel,
    onSurface = InkPrimary,
    surfaceVariant = BgCell,
    onSurfaceVariant = InkSecondary,
    error = SignalDanger,
    onError = Color.White,
    errorContainer = DangerSurface,
    onErrorContainer = Color(0xFFFFC2CB),
    outline = BorderHairline,
    outlineVariant = BorderStrong
)

@Composable
fun Mc02BalanceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Mc02DarkColorScheme,
        typography = Mc02Typography,
        shapes = Mc02Shapes,
        content = content
    )
}
