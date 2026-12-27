package com.mc02.balance.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// =============================================================================
// MC02 "MATRIX // VOID" Dual-Mode Palette (VOID for lab/night, PAPER for sunlight)
// Three separated layers:
//   - Void / Paper surface for telemetry data (Pin 1)
//   - Exposed 1px matrix grid lines for structure (Pin 3)
//   - Solid cobalt/lime/mint/amber/danger blocks for navigation & safety state (Pin 2)
// =============================================================================

@Immutable
data class Mc02Palette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val matrixLine: Color,
    val matrixStrong: Color,
    val matrixFaint: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val knockout: Color,
    val onKnockout: Color,
    val cobalt: Color,
    val cobaltInk: Color,
    val lime: Color,
    val mint: Color,
    val mintInk: Color,
    val amber: Color,
    val amberInk: Color,
    val danger: Color,
    val estopPlate: Color,
    val magenta: Color,
    val violet: Color,
    val trace1: Color,
    val trace2: Color,
    val trace3: Color,
    val trace4: Color,
    val cad1: Color,
    val cad2: Color,
    val cad3: Color,
    val cad4: Color,
    val cad5: Color,
    val faultSurface: Color,
    val cautionSurface: Color,
    val passSurface: Color,
    val accentSurface: Color,
    val violetSurface: Color
)

val VoidPalette = Mc02Palette(
    isDark = true,
    bg = Color(0xFF090A0C),
    surface = Color(0xFF111216),
    surfaceRaised = Color(0xFF181A20),
    matrixLine = Color(0xFF262930),
    matrixStrong = Color(0xFF3A3E48),
    matrixFaint = Color(0xFF16181D),
    ink = Color(0xFFF2F2EE),
    ink2 = Color(0xFF9EA2AB),
    ink3 = Color(0xFF666B75),
    knockout = Color(0xFFF2F2EE),
    onKnockout = Color(0xFF090A0C),
    cobalt = Color(0xFF3B6EFF),
    cobaltInk = Color(0xFF7AA2FF),
    lime = Color(0xFF93C5FD),
    mint = Color(0xFF22C57E),
    mintInk = Color(0xFF34D38B),
    amber = Color(0xFFF59E0B),
    amberInk = Color(0xFFFBBF24),
    danger = Color(0xFFEF4444),
    estopPlate = Color(0xFFEAB308),
    magenta = Color(0xFFFD41B3),
    violet = Color(0xFF9104C5),
    trace1 = Color(0xFFF59E0B),
    trace2 = Color(0xFF22C57E),
    trace3 = Color(0xFFFD41B3),
    trace4 = Color(0xFF7AA2FF),
    cad1 = Color(0xFFF2F2EE),
    cad2 = Color(0xFF34D38B),
    cad3 = Color(0xFFB57BFF),
    cad4 = Color(0xFFFBBF24),
    cad5 = Color(0xFF7AA2FF),
    faultSurface = Color(0xFF260E0F),
    cautionSurface = Color(0xFF261C0A),
    passSurface = Color(0xFF0B2419),
    accentSurface = Color(0xFF101933),
    violetSurface = Color(0xFF1E1130)
)

val PaperPalette = Mc02Palette(
    isDark = false,
    bg = Color(0xFFF3F3F0),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFF7F7F5),
    matrixLine = Color(0xFFE2E2DD),
    matrixStrong = Color(0xFFC5C5BF),
    matrixFaint = Color(0xFFF0F0EC),
    ink = Color(0xFF141414),
    ink2 = Color(0xFF5C5C58),
    ink3 = Color(0xFF8E8E88),
    knockout = Color(0xFF141414),
    onKnockout = Color(0xFFFFFFFF),
    cobalt = Color(0xFF1F4ED8),
    cobaltInk = Color(0xFF1D46C2),
    lime = Color(0xFF1F4ED8),
    mint = Color(0xFF16A36A),
    mintInk = Color(0xFF0E7A4D),
    amber = Color(0xFFD97706),
    amberInk = Color(0xFFB45309),
    danger = Color(0xFFD12924),
    estopPlate = Color(0xFFF5C518),
    magenta = Color(0xFFC4007A),
    violet = Color(0xFF7C3AED),
    trace1 = Color(0xFFB45309),
    trace2 = Color(0xFF0E7A4D),
    trace3 = Color(0xFFC4007A),
    trace4 = Color(0xFF1D46C2),
    cad1 = Color(0xFF141414),
    cad2 = Color(0xFF0E7A4D),
    cad3 = Color(0xFF7C3AED),
    cad4 = Color(0xFFB45309),
    cad5 = Color(0xFF1D46C2),
    faultSurface = Color(0xFFFDF2F2),
    cautionSurface = Color(0xFFFEF8EC),
    passSurface = Color(0xFFEDF9F3),
    accentSurface = Color(0xFFEEF3FD),
    violetSurface = Color(0xFFF5EFFD)
)

val LocalMc02Palette = staticCompositionLocalOf { VoidPalette }

// =============================================================================
// Legacy Void-mapped tokens kept for Stage 1 compatibility with unmigrated screens.
// Stage 2 screens should read Mc02Theme.palette.* directly.
// =============================================================================
val CanvasDeep = VoidPalette.surface
val BgVoid = VoidPalette.bg
val BgPanel = VoidPalette.surface
val BgCell = VoidPalette.surfaceRaised
val BgCellActive = Color(0xFF1A1A1A)
val BorderHairline = VoidPalette.matrixLine
val BorderStrong = VoidPalette.matrixStrong
val GridSubtle = VoidPalette.matrixFaint
val InkPrimary = VoidPalette.ink
val InkSecondary = VoidPalette.ink2
val InkMuted = VoidPalette.ink3
val SignalCyan = VoidPalette.cobaltInk
val SignalMint = VoidPalette.mint
val SignalAmber = VoidPalette.amber
val SignalDanger = VoidPalette.danger
val SignalViolet = VoidPalette.violet
val SignalOrange = VoidPalette.amber
val SignalYellow = VoidPalette.trace1
val SignalMagenta = VoidPalette.magenta

val DangerSurface = VoidPalette.faultSurface
val DangerDeep = VoidPalette.danger
val AmberSurface = VoidPalette.cautionSurface
val MintSurface = VoidPalette.passSurface
val CyanSurface = VoidPalette.accentSurface
val VioletSurface = VoidPalette.violetSurface

val BgDeep = BgVoid
val BgCard = BgPanel
val BgCardElevated = BgCell
val BorderSubtle = BorderHairline
val CyanAccent = SignalCyan
val EmeraldOk = SignalMint
val AmberWarn = SignalAmber
val CrimsonDanger = SignalDanger
val VioletAccent = SignalViolet
val OrangeAccent = SignalOrange
val TextPrimary = InkPrimary
val TextSecondary = InkSecondary
