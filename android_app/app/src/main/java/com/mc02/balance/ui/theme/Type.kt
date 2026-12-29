package com.mc02.balance.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.mc02.balance.R

/**
 * Offline-bundled JetBrains Mono (SIL OFL 1.1) for crisp zero-ambiguity numerals,
 * protocol tags, and 50 Hz tabular telemetry readouts.
 */
val MonoDisplayFamily: FontFamily = FontFamily(
    Font(resId = R.font.jetbrains_mono_regular, weight = FontWeight.Normal),
    Font(resId = R.font.jetbrains_mono_bold, weight = FontWeight.Bold)
)

/**
 * System neutral sans-serif (Noto Sans CJK SC on Chinese Android devices) for CJK prose & labels.
 * Always split CJK labels and tabular numeric values into separate Text nodes to avoid
 * CJK/Latin baseline wobble during 50 Hz telemetry updates.
 */
val UiSansFamily: FontFamily = FontFamily.SansSerif

private val CrispPlatformStyle = PlatformTextStyle(includeFontPadding = false)
private val CrispLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

object Mc02TextStyles {
    // ---- MATRIX // VOID v3.0 Typography Tokens ----

    val telemetryHero = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val telemetryLarge = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val metricValue = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val metricCompact = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val codeTag = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val microLabel = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.8.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val titleModule = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val titlePanel = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val keyLabel = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val bodyUi = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    // ---- UI v4 ORBIT TERMINAL × LOSEVA.PRO Display Tokens ----
    val ghostWatermark = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Black,
        fontSize = 54.sp,
        lineHeight = 56.sp,
        letterSpacing = (-2.0).sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val pillCta = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 12.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.8.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val verticalStrip = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 9.sp,
        lineHeight = 10.sp,
        letterSpacing = 0.7.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    // ---- Legacy compatibility aliases for Stage 1 ----
    val heroTelemetry: TextStyle = telemetryHero
    val indexTag: TextStyle = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )
    val captionMono: TextStyle = codeTag
    val sectionTitle: TextStyle = titlePanel
    val labelUi: TextStyle = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )
    val buttonLabel: TextStyle = keyLabel
}

val Mc02Typography = Typography(
    displaySmall = Mc02TextStyles.telemetryHero,
    titleLarge = Mc02TextStyles.titleModule,
    titleMedium = Mc02TextStyles.titlePanel,
    titleSmall = Mc02TextStyles.labelUi,
    bodyMedium = Mc02TextStyles.bodyUi,
    bodySmall = Mc02TextStyles.codeTag,
    labelLarge = Mc02TextStyles.keyLabel,
    labelMedium = Mc02TextStyles.indexTag,
    labelSmall = Mc02TextStyles.microLabel
)
