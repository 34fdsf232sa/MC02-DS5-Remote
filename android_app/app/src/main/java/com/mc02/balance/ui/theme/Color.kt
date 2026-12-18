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
    bg = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceRaised = Color(0xFF0D0D0D),
    matrixLine = Color(0xFF262626),
    matrixStrong = Color(0xFF4D4D4D),
    matrixFaint = Color(0xFF141414),
    ink = Color(0xFFFFFFFF),
    ink2 = Color(0xFFB6B6B6),
    ink3 = Color(0xFF7A7A7A),
    knockout = Color(0xFFDEDDDF),
    onKnockout = Color(0xFF000000),
    cobalt = Color(0xFF0102FD),
    cobaltInk = Color(0xFF6B76FF),
    lime = Color(0xFF45FE01),
    mint = Color(0xFF01FC8C),
    mintInk = Color(0xFF01FC8C),
    amber = Color(0xFFFFB000),
    amberInk = Color(0xFFFFB000),
    danger = Color(0xFFFF2B2B),
    estopPlate = Color(0xFFFFD400),
    magenta = Color(0xFFFD41B3),
    violet = Color(0xFF9104C5),
    trace1 = Color(0xFFFFD400),
    trace2 = Color(0xFF01FC8C),
    trace3 = Color(0xFFFD41B3),
    trace4 = Color(0xFF6B76FF),
    cad1 = Color(0xFFFFFFFF),
    cad2 = Color(0xFF01FC8C),
    cad3 = Color(0xFFB57BFF),
    cad4 = Color(0xFFFFB000),
    cad5 = Color(0xFF6B76FF),
    faultSurface = Color(0xFF2B0505),
    cautionSurface = Color(0xFF291D00),
    passSurface = Color(0xFF032917),
    accentSurface = Color(0xFF070B3A),
    violetSurface = Color(0xFF1D0229)
)

val PaperPalette = Mc02Palette(
    isDark = false,
    bg = Color(0xFFDEDDDF),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFF2F2F2),
    matrixLine = Color(0xFFB6B6B6),
    matrixStrong = Color(0xFF000000),
    matrixFaint = Color(0xFFEBEBEB),
    ink = Color(0xFF000000),
    ink2 = Color(0xFF3A3A3A),
    ink3 = Color(0xFF5E5E5E),
    knockout = Color(0xFF000000),
    onKnockout = Color(0xFFFFFFFF),
    cobalt = Color(0xFF0102FD),
    cobaltInk = Color(0xFF0102FD),
    lime = Color(0xFF45FE01),
    mint = Color(0xFF01FC8C),
    mintInk = Color(0xFF00894A),
    amber = Color(0xFFFFB000),
    amberInk = Color(0xFF9A6400),
    danger = Color(0xFFE00000),
    estopPlate = Color(0xFFFFD400),
    magenta = Color(0xFFC4007A),
    violet = Color(0xFF9104C5),
    trace1 = Color(0xFFB08F00),
    trace2 = Color(0xFF00894A),
    trace3 = Color(0xFFC4007A),
    trace4 = Color(0xFF0102FD),
    cad1 = Color(0xFF000000),
    cad2 = Color(0xFF00894A),
    cad3 = Color(0xFF9104C5),
    cad4 = Color(0xFF9A6400),
    cad5 = Color(0xFF0102FD),
    faultSurface = Color(0xFFFFFFFF),
    cautionSurface = Color(0xFFFFFFFF),
    passSurface = Color(0xFFFFFFFF),
    accentSurface = Color(0xFFFFFFFF),
    violetSurface = Color(0xFFFFFFFF)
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
