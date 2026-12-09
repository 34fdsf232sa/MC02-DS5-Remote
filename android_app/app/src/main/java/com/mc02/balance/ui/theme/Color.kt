package com.mc02.balance.ui.theme

import androidx.compose.ui.graphics.Color

// =============================================================================
// MC02 "Inky Mono Instrument" Palette
// Neutral carbon-ink stepped surfaces (0.dp elevation, 1.dp hairline grids)
// + WCAG AAA off-white paper ink + ISO-13850 / Tektronix high-vis signals.
// =============================================================================

// Recessed viewports (3D PFD, 2D CAD legs, oscilloscope well, DS5 radar)
val CanvasDeep = Color(0xFF05070A)

// Primary scaffold canvas (deep carbon ink)
val BgVoid = Color(0xFF090C10)

// Primary module frame, top safety header, bottom dock
val BgPanel = Color(0xFF11151C)

// Elevated control cell, input well, metric matrix cell, inactive keycap
val BgCell = Color(0xFF181E28)

// Selected / active cell surface
val BgCellActive = Color(0xFF202836)

// Structural Swiss grid rules & borders
val BorderHairline = Color(0xFF263040)
val BorderStrong = Color(0xFF3C4A60)
val GridSubtle = Color(0xFF161D28)

// Editorial inks
val InkPrimary = Color(0xFFF2F5F8)
val InkSecondary = Color(0xFF96A3B5)
val InkMuted = Color(0xFF5F6C7F)

// Semantic instrument signals
val SignalCyan = Color(0xFF00E5FF)      // Active telemetry, selected index, Wi-Fi UDP, Scope CH2
val SignalMint = Color(0xFF00E676)      // ARMED / Active, PASS, Impedance MIT, Scope CH4
val SignalAmber = Color(0xFFFFB300)     // DEMO_SIM, Interlock, Pure Torque, Freeze, ACK warn
val SignalDanger = Color(0xFFFF2442)    // ISO-13850 E-STOP, Fault, Disarm, Thermal >= 70°C
val SignalViolet = Color(0xFFB388FF)    // BLE GATT, full_actor, Cortex-M7 DWT AI
val SignalOrange = Color(0xFFFF6D00)    // Vehicle-2 orange LED, CAD upper tie rod
val SignalYellow = Color(0xFFFFD60A)    // Scope CH1 (deuteranopia-safe Tektronix yellow)
val SignalMagenta = Color(0xFFFF4D8D)   // Scope CH3 (Tektronix magenta)

// Tinted dimmed surfaces for badges, hazard banners & recessed bezels
val DangerSurface = Color(0xFF2E0A11)
val DangerDeep = Color(0xFFD91632)
val AmberSurface = Color(0xFF2B2006)
val MintSurface = Color(0xFF072816)
val CyanSurface = Color(0xFF06252E)
val VioletSurface = Color(0xFF1E1433)

// Compatibility aliases for existing imports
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
