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
    bg = Color(0xFF0A0C10),
    surface = Color(0xFF11141B),
    surfaceRaised = Color(0xFF181C26),
    matrixLine = Color(0xFF232834),
    matrixStrong = Color(0xFF3B4354),
    matrixFaint = Color(0xFF141820),
    ink = Color(0xFFEAEEF5),
    ink2 = Color(0xFF95A0B2),
    ink3 = Color(0xFF5E687A),
    knockout = Color(0xFFEAEEF5),
    onKnockout = Color(0xFF0A0C10),
    cobalt = Color(0xFF3B6EF5),
    cobaltInk = Color(0xFF6E95FF),
    lime = Color(0xFF45FE01),
    mint = Color(0xFF2ECB88),
    mintInk = Color(0xFF2ECB88),
    amber = Color(0xFFE5A238),
    amberInk = Color(0xFFE5A238),
    danger = Color(0xFFE0524C),
    estopPlate = Color(0xFFFFD400),
    magenta = Color(0xFFE052A8),
    violet = Color(0xFF8E5BF5),
    trace1 = Color(0xFFFFD400),
    trace2 = Color(0xFF2ECB88),
    trace3 = Color(0xFFE052A8),
    trace4 = Color(0xFF6E95FF),
    cad1 = Color(0xFFEAEEF5),
    cad2 = Color(0xFF2ECB88),
    cad3 = Color(0xFF8E5BF5),
    cad4 = Color(0xFFE5A238),
    cad5 = Color(0xFF6E95FF),
    faultSurface = Color(0xFF261012),
    cautionSurface = Color(0xFF241A09),
    passSurface = Color(0xFF0B241A),
    accentSurface = Color(0xFF0D1633),
    violetSurface = Color(0xFF1D1033)
)

val PaperPalette = Mc02Palette(
    isDark = false,
    bg = Color(0xFFEAECEF),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFF4F6F9),
    matrixLine = Color(0xFFC2C8D4),
    matrixStrong = Color(0xFF181C24),
    matrixFaint = Color(0xFFEEF1F5),
    ink = Color(0xFF0B0E14),
    ink2 = Color(0xFF3D4554),
    ink3 = Color(0xFF616B7D),
    knockout = Color(0xFF0B0E14),
    onKnockout = Color(0xFFFFFFFF),
    cobalt = Color(0xFF1E4CE0),
    cobaltInk = Color(0xFF3B6EF5),
    lime = Color(0xFF45FE01),
    mint = Color(0xFF00A86B),
    mintInk = Color(0xFF007E4A),
    amber = Color(0xFFE5A238),
    amberInk = Color(0xFF9B6200),
    danger = Color(0xFFD12020),
    estopPlate = Color(0xFFFFD400),
    magenta = Color(0xFFC4007A),
    violet = Color(0xFF7540E0),
    trace1 = Color(0xFF9B6200),
    trace2 = Color(0xFF007E4A),
    trace3 = Color(0xFFC4007A),
    trace4 = Color(0xFF1E4CE0),
    cad1 = Color(0xFF0B0E14),
    cad2 = Color(0xFF007E4A),
    cad3 = Color(0xFF7540E0),
    cad4 = Color(0xFF9B6200),
    cad5 = Color(0xFF1E4CE0),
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
