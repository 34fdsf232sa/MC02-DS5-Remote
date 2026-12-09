package com.mc02.balance.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.theme.AmberSurface
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BgCellActive
import com.mc02.balance.ui.theme.BgPanel
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.BorderStrong
import com.mc02.balance.ui.theme.CanvasDeep
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.SignalAmber
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.ui.theme.SignalDanger
import com.mc02.balance.ui.theme.SignalMint
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Swiss-tech architectural module frame with zero-padded index tag ([ 01 ]),
 * Chinese title, optional uppercase Latin micro-tag, hairline divider, and optional
 * 3.dp left registration accent stripe.
 */
@Composable
fun InstrumentModuleCard(
    indexTag: String,
    title: String,
    microTag: String? = null,
    subtitle: String? = null,
    accent: Color = SignalCyan,
    showLeftStripe: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusFrame)
    // Left registration stripe is painted behind the content (no IntrinsicSize.Min double-measure at 50 Hz).
    val stripeW = if (showLeftStripe) 3.dp else 0.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(BgPanel, shape)
            .drawBehind {
                if (showLeftStripe) {
                    drawRect(accent, size = Size(stripeW.toPx(), size.height))
                }
            }
            .border(Mc02Dimens.BorderWidth, BorderHairline, shape)
            .padding(start = stripeW)
    ) {
        // Swiss index header: [index] + eyebrow micro-tag above a wrap-safe CJK title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (indexTag.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .background(accent.copy(alpha = 0.14f), RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = indexTag,
                        color = accent,
                        style = Mc02TextStyles.indexTag,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                if (!microTag.isNullOrBlank()) {
                    Text(
                        text = microTag,
                        color = InkMuted,
                        style = Mc02TextStyles.microLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = title,
                    color = InkPrimary,
                    style = Mc02TextStyles.sectionTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        HorizontalDivider(thickness = 1.dp, color = BorderHairline)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = InkSecondary,
                    style = Mc02TextStyles.bodyUi
                )
            }
            content()
        }
    }
}

/**
 * Backward-compatible alias delegating to [InstrumentModuleCard].
 */
@Composable
fun SectionCard(
    title: String,
    subtitle: String? = null,
    accent: Color = SignalCyan,
    content: @Composable () -> Unit
) {
    InstrumentModuleCard(
        indexTag = "",
        title = title,
        subtitle = subtitle,
        accent = accent,
        content = { content() }
    )
}

/**
 * Sharp 2.dp Swiss-tech status badge with monospace tabular figures and optional indicator dot.
 */
@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
    filled: Boolean = false
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusTag)
    val bg = if (filled) color else color.copy(alpha = 0.12f)
    val fg = if (filled) Color(0xFF06090D) else color
    val border = if (filled) color else color.copy(alpha = 0.45f)

    Row(
        modifier = modifier
            .background(bg, shape)
            .border(1.dp, border, shape)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .background(fg, CircleShape)
            )
        }
        Text(
            text = text,
            color = fg,
            style = Mc02TextStyles.indexTag.copy(fontSize = 10.5.sp, letterSpacing = 0.4.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Hairline telemetry matrix cell with uppercase micro-label on top and fixed-width tabular value below.
 */
@Composable
fun TelemetryMetricCell(
    label: String,
    value: String,
    unit: String = "",
    valueColor: Color = InkPrimary,
    accentStripe: Color? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    val stripeW = if (accentStripe != null) 3.dp else 0.dp
    Row(
        modifier = modifier
            .clip(shape)
            .background(BgCell, shape)
            .drawBehind {
                if (accentStripe != null) {
                    drawRect(accentStripe, size = Size(stripeW.toPx(), size.height))
                }
            }
            .border(1.dp, BorderHairline, shape)
            .padding(start = stripeW)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    color = InkMuted,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (unit.isNotBlank()) {
                    Text(
                        text = unit,
                        color = InkSecondary,
                        style = Mc02TextStyles.microLabel,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = value,
                color = valueColor,
                style = Mc02TextStyles.metricValue,
                maxLines = 1
            )
        }
    }
}

/**
 * Tactile Braun / Teenage Engineering hardware keycap button (>= 48.dp touch height, 4.dp radius).
 */
@Composable
fun TactileKeyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    accent: Color = SignalCyan,
    filled: Boolean = true,
    enabled: Boolean = true,
    ledColor: Color? = null,
    minHeight: Dp = Mc02Dimens.MinTouchHeight,
    contentColorOverride: Color? = null
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    if (filled) {
        val contentColor = contentColorOverride ?: Color(0xFF06090D)
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = minHeight),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = contentColor,
                disabledContainerColor = BgCell,
                disabledContentColor = InkMuted
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (ledColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(if (enabled) ledColor else InkMuted, CircleShape)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f, fill = false),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = text,
                        style = Mc02TextStyles.buttonLabel,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!sublabel.isNullOrBlank()) {
                        Text(
                            text = sublabel,
                            style = Mc02TextStyles.microLabel,
                            color = contentColor.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = minHeight),
            shape = shape,
            border = BorderStroke(
                width = 1.dp,
                color = if (enabled) accent.copy(alpha = 0.55f) else BorderHairline
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = BgCell,
                contentColor = accent,
                disabledContainerColor = BgPanel,
                disabledContentColor = InkMuted
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (ledColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(if (enabled) ledColor else InkMuted, CircleShape)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f, fill = false),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = text,
                        style = Mc02TextStyles.buttonLabel.copy(fontSize = 12.sp),
                        color = if (enabled) (contentColorOverride ?: accent) else InkMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!sublabel.isNullOrBlank()) {
                        Text(
                            text = sublabel,
                            style = Mc02TextStyles.microLabel,
                            color = InkSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Hardware pass/wait/fail checklist row with 3.dp vertical left status indicator,
 * CJK label, monospace tabular measurement detail, and sharp status badge.
 */
@Composable
fun ChecklistRow(
    name: String,
    detail: String,
    ok: Boolean,
    fail: Boolean = false,
    modifier: Modifier = Modifier
) {
    val accent = when {
        ok -> SignalMint
        fail -> SignalDanger
        else -> SignalAmber
    }
    val badgeText = when {
        ok -> "PASS"
        fail -> "FAIL"
        else -> "WAIT"
    }
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(BgCell, shape)
            .drawBehind { drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
            .border(1.dp, if (ok) SignalMint.copy(alpha = 0.30f) else BorderHairline, shape)
            .padding(start = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = name,
                    color = InkPrimary,
                    style = Mc02TextStyles.labelUi
                )
                Text(
                    text = detail,
                    color = InkSecondary,
                    style = Mc02TextStyles.captionMono
                )
            }
            StatusPill(text = badgeText, color = accent, filled = fail)
        }
    }
}

/**
 * High-contrast ISO-style ARMED interlock warning banner with inline 1-tap disarm CTA.
 */
@Composable
fun InterlockHazardBanner(
    title: String,
    detail: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AmberSurface, shape)
            .border(1.5.dp, SignalAmber, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(text = "INTERLOCK", color = SignalAmber, filled = true)
            Text(
                text = title,
                color = SignalAmber,
                style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
            )
        }
        Text(
            text = detail,
            color = InkPrimary,
            style = Mc02TextStyles.bodyUi
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            TactileKeyButton(
                text = actionLabel,
                onClick = onAction,
                accent = SignalAmber,
                filled = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Recessed instrument viewport (#05070A) with 1.dp frame border and 4 Swiss CAD L-bracket
 * corner fiducials drawn cleanly over the corners.
 */
@Composable
fun ViewportFrame(
    modifier: Modifier = Modifier,
    borderColor: Color = BorderHairline,
    fiducialColor: Color = BorderStrong,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    Box(
        modifier = modifier
            .clip(shape)
            .background(CanvasDeep, shape)
            .border(1.dp, borderColor, shape)
    ) {
        content()
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tick = 9.dp.toPx()
            val inset = 2.dp.toPx()
            val stroke = 1.4.dp.toPx()
            // Top-left
            drawLine(fiducialColor, Offset(inset, inset), Offset(inset + tick, inset), stroke)
            drawLine(fiducialColor, Offset(inset, inset), Offset(inset, inset + tick), stroke)
            // Top-right
            drawLine(fiducialColor, Offset(size.width - inset, inset), Offset(size.width - inset - tick, inset), stroke)
            drawLine(fiducialColor, Offset(size.width - inset, inset), Offset(size.width - inset, inset + tick), stroke)
            // Bottom-left
            drawLine(fiducialColor, Offset(inset, size.height - inset), Offset(inset + tick, size.height - inset), stroke)
            drawLine(fiducialColor, Offset(inset, size.height - inset), Offset(inset, size.height - inset - tick), stroke)
            // Bottom-right
            drawLine(
                fiducialColor,
                Offset(size.width - inset, size.height - inset),
                Offset(size.width - inset - tick, size.height - inset),
                stroke
            )
            drawLine(
                fiducialColor,
                Offset(size.width - inset, size.height - inset),
                Offset(size.width - inset, size.height - inset - tick),
                stroke
            )
        }
    }
}

/**
 * Centered bidirectional instrument gauge bar with zero datum tick and optional green tolerance band.
 * Ideal for Step 3 hip error (mrad) and Step 4 wheel forward/reverse velocity verification (rad/s).
 */
@Composable
fun BidirectionalGaugeBar(
    value: Float,
    maxAbs: Float,
    positiveColor: Color = SignalMint,
    negativeColor: Color = SignalDanger,
    toleranceBandAbs: Float? = null,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(CanvasDeep)
            .border(1.dp, BorderHairline, RoundedCornerShape(2.dp))
    ) {
        val midX = size.width * 0.5f
        val safeMax = maxAbs.coerceAtLeast(1e-3f)

        // Optional centered green tolerance band (e.g. ±35 mrad)
        if (toleranceBandAbs != null && toleranceBandAbs > 0f) {
            val bandHalfW = ((toleranceBandAbs / safeMax).coerceIn(0f, 1f)) * midX
            drawRect(
                color = SignalMint.copy(alpha = 0.18f),
                topLeft = Offset(midX - bandHalfW, 0f),
                size = Size(bandHalfW * 2f, size.height)
            )
        }

        // Fill bar from center
        val norm = (value / safeMax).coerceIn(-1f, 1f)
        val fillColor = if (toleranceBandAbs != null) {
            if (kotlin.math.abs(value) <= toleranceBandAbs) SignalMint else SignalAmber
        } else {
            if (value >= 0f) positiveColor else negativeColor
        }
        val barW = kotlin.math.abs(norm) * midX
        if (barW > 0.5f) {
            val left = if (norm >= 0f) midX else midX - barW
            drawRect(
                color = fillColor,
                topLeft = Offset(left, 1.5.dp.toPx()),
                size = Size(barW, size.height - 3.dp.toPx())
            )
        }

        // Quarter-scale graduations (±50 %) and tolerance-band edge ticks for instant reading
        val hairline = 1.dp.toPx()
        for (k in 0..1) {
            val sgn = k * 2 - 1
            val qx = midX + sgn * midX * 0.5f
            drawLine(
                color = BorderStrong,
                start = Offset(qx, size.height * 0.3f),
                end = Offset(qx, size.height * 0.7f),
                strokeWidth = hairline
            )
            if (toleranceBandAbs != null && toleranceBandAbs > 0f) {
                val ex = midX + sgn * ((toleranceBandAbs / safeMax).coerceIn(0f, 1f)) * midX
                drawLine(
                    color = SignalMint.copy(alpha = 0.7f),
                    start = Offset(ex, 0f),
                    end = Offset(ex, size.height),
                    strokeWidth = hairline
                )
            }
        }

        // Center zero datum line
        drawLine(
            color = InkPrimary.copy(alpha = 0.85f),
            start = Offset(midX, 0f),
            end = Offset(midX, size.height),
            strokeWidth = 1.5.dp.toPx()
        )
    }
}

/**
 * Compact segmented hardware keycap used in steppers, preset strips, and filter rails.
 */
@Composable
fun SegmentedKeyChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color = SignalCyan,
    modifier: Modifier = Modifier,
    topBarColor: Color? = null,
    minHeight: Dp = Mc02Dimens.MinTouchHeight
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    val bg = if (selected) accent.copy(alpha = 0.16f) else BgCell
    val border = if (selected) accent else BorderHairline
    val fg = if (selected) InkPrimary else InkSecondary

    Column(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(topBarColor ?: if (selected) accent else Color.Transparent)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight - 2.dp)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            // "01 姿态" → mono index + sans CJK so baselines never wobble; pure Latin/numeric stays mono.
            val spaceAt = label.indexOf(' ')
            val head = if (spaceAt > 0) label.substring(0, spaceAt) else ""
            if (head.isNotEmpty() && head.all { it.isDigit() } && spaceAt < label.length - 1) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = head,
                        color = if (selected) accent else InkMuted,
                        style = Mc02TextStyles.indexTag.copy(fontSize = 10.sp),
                        maxLines = 1
                    )
                    Text(
                        text = label.substring(spaceAt + 1),
                        color = fg,
                        style = Mc02TextStyles.labelUi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = label,
                    color = fg,
                    style = Mc02TextStyles.metricCompact,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Half-width of the [HairlineFader] cap; tick-label rows use it as their edge inset so labels sit exactly under ticks. */
val FaderCapHalfWidth: Dp = 6.dp

/**
 * Swiss-industrial hairline fader (mixing-desk channel strip seen from above) replacing the stock
 * Material3 Slider: recessed 6.dp well, accent fill, major/minor graduation ticks, a rectangular cap
 * with a centre index line, an optional amber "reference" marker (e.g. last value acknowledged by
 * the MCU) and a light haptic click whenever a major detent is crossed.
 *
 * Tap-to-set and horizontal drag are both supported; [onValueChangeFinished] fires once on release
 * (drag end / cancel / tap) so protocol writes are never spammed at touch rate. Accessibility exposes
 * the range and a set-progress action, matching Slider semantics.
 */
@Composable
fun HairlineFader(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    accent: Color = SignalCyan,
    majorDivisions: Int = 4,
    referenceValue: Float? = null,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestDivisions by rememberUpdatedState(majorDivisions.coerceAtLeast(1))
    var lastDetent by remember { mutableIntStateOf(Int.MIN_VALUE) }

    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val refFraction = referenceValue?.let { ((it - valueRange.start) / span).coerceIn(0f, 1f) }
    val fillColor = if (enabled) accent else InkMuted

    fun applyAt(x: Float, widthPx: Float, insetPx: Float) {
        val r = latestRange
        val f = ((x - insetPx) / (widthPx - 2f * insetPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        // Light click each time the cap crosses a major graduation (floor index changes)
        val cell = floor(f * latestDivisions).toInt()
        if (lastDetent != Int.MIN_VALUE && cell != lastDetent) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        lastDetent = cell
        latestOnChange(r.start + f * (r.endInclusive - r.start))
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .semantics(mergeDescendants = true) {
                if (contentDescription != null) this.contentDescription = contentDescription
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange, 0)
                if (enabled) {
                    setProgress { target ->
                        latestOnChange(target.coerceIn(latestRange))
                        latestOnFinished?.invoke()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(Unit) {
                            val inset = FaderCapHalfWidth.toPx()
                            detectTapGestures { pos ->
                                lastDetent = Int.MIN_VALUE
                                applyAt(pos.x, size.width.toFloat(), inset)
                                latestOnFinished?.invoke()
                            }
                        }
                        .pointerInput(Unit) {
                            val inset = FaderCapHalfWidth.toPx()
                            detectHorizontalDragGestures(
                                onDragStart = { pos ->
                                    lastDetent = Int.MIN_VALUE
                                    applyAt(pos.x, size.width.toFloat(), inset)
                                },
                                onDragEnd = { latestOnFinished?.invoke() },
                                onDragCancel = { latestOnFinished?.invoke() }
                            ) { change, _ ->
                                change.consume()
                                applyAt(change.position.x, size.width.toFloat(), inset)
                            }
                        }
                } else {
                    Modifier
                }
            )
    ) {
        val inset = FaderCapHalfWidth.toPx()
        val usable = size.width - 2f * inset
        val trackH = 6.dp.toPx()
        val trackTop = size.height * 0.42f - trackH * 0.5f
        val hair = 1.dp.toPx()
        val thumbX = inset + usable * fraction

        // Recessed well + accent fill
        drawRect(CanvasDeep, topLeft = Offset(inset, trackTop), size = Size(usable, trackH))
        if (thumbX - inset > 0.5f) {
            drawRect(
                fillColor.copy(alpha = 0.85f),
                topLeft = Offset(inset, trackTop + hair),
                size = Size(thumbX - inset, trackH - 2f * hair)
            )
        }
        drawRect(
            BorderHairline,
            topLeft = Offset(inset, trackTop),
            size = Size(usable, trackH),
            style = Stroke(hair)
        )

        // Graduations below the well: major detents + half-step minors
        val tickTop = trackTop + trackH + 3.dp.toPx()
        val divs = majorDivisions.coerceAtLeast(1)
        for (k in 0..divs * 2) {
            val x = inset + usable * (k / (divs * 2f))
            val major = k % 2 == 0
            drawLine(
                color = if (major) BorderStrong else BorderHairline,
                start = Offset(x, tickTop),
                end = Offset(x, tickTop + if (major) 6.dp.toPx() else 3.dp.toPx()),
                strokeWidth = hair
            )
        }

        // Reference marker (e.g. MCU-acknowledged value) as an amber notch above the well
        if (refFraction != null && abs(refFraction - fraction) > 0.004f) {
            val rx = inset + usable * refFraction
            drawLine(
                SignalAmber,
                Offset(rx, trackTop - 5.dp.toPx()),
                Offset(rx, trackTop + trackH),
                strokeWidth = 2.dp.toPx()
            )
        }

        // Rectangular fader cap with centre index line
        val capW = inset * 2f
        val capH = 22.dp.toPx()
        val capTop = trackTop + trackH * 0.5f - capH * 0.5f
        drawRoundRect(
            color = BgCellActive,
            topLeft = Offset(thumbX - inset, capTop),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(2.dp.toPx())
        )
        drawRoundRect(
            color = fillColor,
            topLeft = Offset(thumbX - inset, capTop),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(2.dp.toPx()),
            style = Stroke(1.5.dp.toPx())
        )
        drawLine(
            color = if (enabled) InkPrimary else InkMuted,
            start = Offset(thumbX, capTop + 4.dp.toPx()),
            end = Offset(thumbX, capTop + capH - 4.dp.toPx()),
            strokeWidth = hair
        )
    }
}

/**
 * Scale label row whose labels are centred exactly under equally spaced graduation ticks
 * (first/last labels are clamped flush to the edges). [edgeInset] must match the inset of the
 * instrument above it (e.g. [FaderCapHalfWidth] for faders, inner padding for gauges).
 */
@Composable
fun ScaleTickLabels(
    labels: List<String>,
    modifier: Modifier = Modifier,
    edgeInset: Dp = 0.dp,
    color: Color = InkMuted
) {
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            labels.forEach { label ->
                Text(
                    text = label,
                    color = color,
                    style = Mc02TextStyles.microLabel.copy(fontSize = 9.sp, letterSpacing = 0.2.sp),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val w = constraints.maxWidth
        val h = placeables.maxOfOrNull { it.height } ?: 0
        val inset = edgeInset.roundToPx()
        val spanPx = (w - 2 * inset).coerceAtLeast(1)
        layout(w, h) {
            val n = placeables.size
            placeables.forEachIndexed { i, p ->
                val frac = if (n <= 1) 0f else i / (n - 1).toFloat()
                val anchor = inset + (spanPx * frac).roundToInt()
                val x = (anchor - p.width / 2).coerceIn(0, (w - p.width).coerceAtLeast(0))
                p.place(x, 0)
            }
        }
    }
}
