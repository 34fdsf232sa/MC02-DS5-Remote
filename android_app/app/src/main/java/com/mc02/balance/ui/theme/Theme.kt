package com.mc02.balance.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.mc02.balance.ui.components.PressInvertIndication

object Mc02Theme {
    val palette: Mc02Palette
        @Composable
        @ReadOnlyComposable
        get() = LocalMc02Palette.current
}

private fun voidColorScheme(p: Mc02Palette) = darkColorScheme(
    primary = p.cobalt,
    onPrimary = Color.White,
    primaryContainer = p.cobalt,
    onPrimaryContainer = p.lime,
    secondary = p.mint,
    onSecondary = Color.Black,
    secondaryContainer = p.surfaceRaised,
    onSecondaryContainer = p.mintInk,
    tertiary = p.violet,
    onTertiary = Color.White,
    background = p.bg,
    onBackground = p.ink,
    surface = p.surface,
    onSurface = p.ink,
    surfaceVariant = p.surfaceRaised,
    onSurfaceVariant = p.ink2,
    error = p.danger,
    onError = Color.Black,
    errorContainer = p.danger,
    onErrorContainer = Color.Black,
    outline = p.matrixLine,
    outlineVariant = p.matrixStrong
)

private fun paperColorScheme(p: Mc02Palette) = lightColorScheme(
    primary = p.cobalt,
    onPrimary = Color.White,
    primaryContainer = p.cobalt,
    onPrimaryContainer = p.lime,
    secondary = p.mint,
    onSecondary = Color.Black,
    secondaryContainer = p.surfaceRaised,
    onSecondaryContainer = p.mintInk,
    tertiary = p.violet,
    onTertiary = Color.White,
    background = p.bg,
    onBackground = p.ink,
    surface = p.surface,
    onSurface = p.ink,
    surfaceVariant = p.surfaceRaised,
    onSurfaceVariant = p.ink2,
    error = p.danger,
    onError = Color.Black,
    errorContainer = p.danger,
    onErrorContainer = Color.Black,
    outline = p.matrixLine,
    outlineVariant = p.matrixStrong
)

@Composable
fun Mc02BalanceTheme(
    mode: Mc02ThemeMode = Mc02ThemeMode.VOID,
    content: @Composable () -> Unit
) {
    val palette = if (mode == Mc02ThemeMode.VOID) VoidPalette else PaperPalette
    val colorScheme = if (mode == Mc02ThemeMode.VOID) voidColorScheme(palette) else paperColorScheme(palette)

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Mc02Typography,
        shapes = Mc02Shapes
    ) {
        CompositionLocalProvider(
            LocalMc02Palette provides palette,
            LocalContentColor provides palette.ink,
            LocalIndication provides PressInvertIndication(palette.ink),
            content = content
        )
    }
}
