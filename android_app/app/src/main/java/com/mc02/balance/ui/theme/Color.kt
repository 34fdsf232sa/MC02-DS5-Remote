package com.mc02.balance.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// =============================================================================
// MC02 UI v4 — "ORBIT TERMINAL × LOSEVA.PRO" Dual-Mode Design System
//   - VOID  (Pin 2 primary + Pin 1 skeleton): Matte dark #121316, OLED #050505
//     rounded hardware cards, 1-bit Bayer dither bands, Orbit Mint #2CFF9A.
//   - PAPER (Pin 1 primary + Pin 2 widgets): Architectural paper #FFFFFF/#F6F7F9,
//     45° chamfered stage #EFF1F5, Orbit Mint #2CFF9A with carbon ink #05080A.
// =============================================================================

@Immutable
data class Mc02Palette(
    val isDark: Boolean,
    val bg: Color,
    val stage: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val oledCard: Color,
    val oledBorder: Color,
    val matrixLine: Color,
    val matrixStrong: Color,
    val matrixFaint: Color,
    val matrixUnlit: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val knockout: Color,
    val onKnockout: Color,
    val spot: Color,
    val spotInk: Color,
    val spotText: Color,
    val ghostType: Color,
    val ditherLight: Color,
    val ditherDark: Color,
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
    bg = Color(0xFF121316),
    stage = Color(0xFF0C0E12),
    surface = Color(0xFF050505),
    surfaceRaised = Color(0xFF161920),
    oledCard = Color(0xFF050505),
    oledBorder = Color(0xFF242832),
    matrixLine = Color(0xFF242832),
    matrixStrong = Color(0xFF3A404D),
    matrixFaint = Color(0xFF171A21),
    matrixUnlit = Color(0xFF2D313B),
    ink = Color(0xFFF5F7FA),
    ink2 = Color(0xFF9CA6B8),
    ink3 = Color(0xFF626C7E),
    knockout = Color(0xFFFFFFFF),
    onKnockout = Color(0xFF050505),
    spot = Color(0xFF2CFF9A),
    spotInk = Color(0xFF05080A),
    spotText = Color(0xFF2CFF9A),
    ghostType = Color(0x0AFFFFFF), // ~4.0% pure white ghost watermark
    ditherLight = Color(0xFFD8D9DB),
    ditherDark = Color(0xFF1D1E20),
    cobalt = Color(0xFF3B6EFF),
    cobaltInk = Color(0xFF7DA2FF),
    lime = Color(0xFF2CFF9A),
    mint = Color(0xFF2CFF9A),
    mintInk = Color(0xFF2CFF9A),
    amber = Color(0xFFFFB800),
    amberInk = Color(0xFFFFC933),
    danger = Color(0xFFFF2A3C),
    estopPlate = Color(0xFFFFB800),
    magenta = Color(0xFFFD41B3),
    violet = Color(0xFF9104C5),
    trace1 = Color(0xFFFFB800),
    trace2 = Color(0xFF2CFF9A),
    trace3 = Color(0xFFFD41B3),
    trace4 = Color(0xFF7DA2FF),
    cad1 = Color(0xFFF5F7FA),
    cad2 = Color(0xFF2CFF9A),
    cad3 = Color(0xFFB57BFF),
    cad4 = Color(0xFFFFB800),
    cad5 = Color(0xFF7DA2FF),
    faultSurface = Color(0xFF240B10),
    cautionSurface = Color(0xFF241B08),
    passSurface = Color(0xFF072116),
    accentSurface = Color(0xFF0E1730),
    violetSurface = Color(0xFF1E1130)
)

val PaperPalette = Mc02Palette(
    isDark = false,
    bg = Color(0xFFF6F7F9),
    stage = Color(0xFFEFF1F5),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFF1F3F6),
    oledCard = Color(0xFF050505),
    oledBorder = Color(0xFF0A0D14),
    matrixLine = Color(0xFFD4DBE5),
    matrixStrong = Color(0xFF0A0D14),
    matrixFaint = Color(0xFFE7ECF2),
    matrixUnlit = Color(0xFFD2D8E2),
    ink = Color(0xFF050505),
    ink2 = Color(0xFF475569),
    ink3 = Color(0xFF7A8699),
    knockout = Color(0xFF050505),
    onKnockout = Color(0xFFFFFFFF),
    spot = Color(0xFF2CFF9A),
    spotInk = Color(0xFF05080A),
    spotText = Color(0xFF057A44),
    ghostType = Color(0x0C05080E), // ~4.8% carbon ghost watermark
    ditherLight = Color(0xFFDCE3EE),
    ditherDark = Color(0xFFFFFFFF),
    cobalt = Color(0xFF2548ED),
    cobaltInk = Color(0xFF2548ED),
    lime = Color(0xFF2CFF9A),
    mint = Color(0xFF2CFF9A),
    mintInk = Color(0xFF057A44),
    amber = Color(0xFFD97706),
    amberInk = Color(0xFFB45309),
    danger = Color(0xFFD91E36),
    estopPlate = Color(0xFFF5C518),
    magenta = Color(0xFFC4007A),
    violet = Color(0xFF7C3AED),
    trace1 = Color(0xFFB45309),
    trace2 = Color(0xFF057A44),
    trace3 = Color(0xFFC4007A),
    trace4 = Color(0xFF2548ED),
    cad1 = Color(0xFF050505),
    cad2 = Color(0xFF057A44),
    cad3 = Color(0xFF7C3AED),
    cad4 = Color(0xFFB45309),
    cad5 = Color(0xFF2548ED),
    faultSurface = Color(0xFFFDF0F2),
    cautionSurface = Color(0xFFFEF7EA),
    passSurface = Color(0xFFE9FCF3),
    accentSurface = Color(0xFFEEF2FE),
    violetSurface = Color(0xFFF5EFFD)
)

val LocalMc02Palette = staticCompositionLocalOf { VoidPalette }

// =============================================================================
// Legacy Void-mapped tokens kept for compatibility across canvas & helper files.
// =============================================================================
val CanvasDeep = VoidPalette.surface
val BgVoid = VoidPalette.bg
val BgPanel = VoidPalette.surface
val BgCell = VoidPalette.surfaceRaised
val BgCellActive = Color(0xFF1D212A)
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
