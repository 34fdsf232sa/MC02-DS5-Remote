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
 * index tags (01/05), uppercase micro-labels, and 50 Hz tabular telemetry readouts.
 * Only Normal (400) and Bold (700) are loaded to match the bundled static TTF weights.
 */
val MonoDisplayFamily: FontFamily = FontFamily(
    Font(resId = R.font.jetbrains_mono_regular, weight = FontWeight.Normal),
    Font(resId = R.font.jetbrains_mono_bold, weight = FontWeight.Bold)
)

/**
 * System neutral sans-serif (Noto Sans CJK SC on Chinese Android devices) for CJK prose & labels.
 * Always split Chinese labels and tabular numeric values into separate Text nodes to avoid
 * CJK/Latin baseline wobble during 50 Hz telemetry updates.
 */
val UiSansFamily: FontFamily = FontFamily.SansSerif

private val CrispPlatformStyle = PlatformTextStyle(includeFontPadding = false)
private val CrispLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

object Mc02TextStyles {
    val heroTelemetry = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val metricValue = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 19.sp,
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

    val indexTag = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val microLabel = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 9.5.sp,
        lineHeight = 12.sp,
        letterSpacing = 1.1.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val captionMono = TextStyle(
        fontFamily = MonoDisplayFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val sectionTitle = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val bodyUi = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val labelUi = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )

    val buttonLabel = TextStyle(
        fontFamily = UiSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        platformStyle = CrispPlatformStyle,
        lineHeightStyle = CrispLineHeightStyle
    )
}

val Mc02Typography = Typography(
    displaySmall = Mc02TextStyles.heroTelemetry,
    titleMedium = Mc02TextStyles.sectionTitle,
    titleSmall = Mc02TextStyles.labelUi,
    bodyMedium = Mc02TextStyles.bodyUi,
    bodySmall = Mc02TextStyles.captionMono,
    labelLarge = Mc02TextStyles.buttonLabel,
    labelMedium = Mc02TextStyles.indexTag,
    labelSmall = Mc02TextStyles.microLabel
)
