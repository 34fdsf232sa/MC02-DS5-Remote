package com.mc02.balance.ui.components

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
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
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Hardware pass/wait/fail checklist row with 8.dp left status square,
 * CJK label, monospace tabular measurement detail, and 0px StatusBlock badge.
 */
@Composable
fun ChecklistRow(
    name: String,
    detail: String,
    ok: Boolean,
    fail: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val accent = when {
        ok -> p.mint
        fail -> p.danger
        else -> p.amber
    }
    val badgeText = when {
        ok -> "PASS"
        fail -> "FAIL"
        else -> "WAIT"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Mc02Dimens.MinTouch)
            .background(p.surfaceRaised)
            .border(1.dp, if (fail) p.danger else p.matrixLine)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(accent)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = name,
                color = p.ink,
                style = Mc02TextStyles.labelUi
            )
            Text(
                text = detail,
                color = p.ink2,
                style = Mc02TextStyles.codeTag
            )
        }
        StatusBlock(
            text = badgeText,
            fillColor = accent,
            textColor = Color.Black
        )
    }
}

/**
 * High-contrast ISO-style ARMED interlock strip with 45-deg amber stripes,
 * knockout readable text well, and 1-tap disarm action.
 */
@Composable
fun InterlockStrip(
    title: String,
    detail: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier
            .fillMaxWidth()
            .hazardStripes(
                stripeColor = Color.Black.copy(alpha = 0.20f),
                backgroundColor = p.amber,
                stripeWidth = 4.dp
            )
            .border(1.5.dp, p.amber)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .border(1.dp, Color.Black)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusBlock(
                    text = "INTERLOCK",
                    fillColor = p.amber,
                    textColor = Color.Black
                )
                Text(
                    text = title,
                    color = p.amberInk,
                    style = Mc02TextStyles.titlePanel
                )
            }
            Text(
                text = detail,
                color = p.ink,
                style = Mc02TextStyles.bodyUi
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            DangerKey(
                text = actionLabel,
                onClick = onAction,
                minHeight = Mc02Dimens.MinTouch,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * 0px instrument viewport with surface fill, optional 8.dp faint matrix background grid,
 * 1.dp frame border, and 4x4.dp solid square corner fiducials.
 */
@Composable
fun InstrumentViewport(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    fiducialColor: Color? = null,
    showGrid: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val p = Mc02Theme.palette
    val bColor = borderColor ?: p.matrixLine
    val fColor = fiducialColor ?: p.matrixStrong
    val gridColor = p.matrixFaint

    Box(
        modifier = modifier
            .background(p.surface)
            .drawBehind {
                if (showGrid) {
                    val step = 8.dp.toPx().coerceAtLeast(4f)
                    var x = step
                    while (x < size.width) {
                        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        x += step
                    }
                    var y = step
                    while (y < size.height) {
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += step
                    }
                }
            }
            .border(1.dp, bColor)
    ) {
        content()
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sq = Mc02Dimens.Fiducial.toPx()
            val inset = 2.dp.toPx()
            val sz = Size(sq, sq)
            drawRect(fColor, Offset(inset, inset), sz)
            drawRect(fColor, Offset(size.width - inset - sq, inset), sz)
            drawRect(fColor, Offset(inset, size.height - inset - sq), sz)
            drawRect(fColor, Offset(size.width - inset - sq, size.height - inset - sq), sz)
        }
    }
}

/**
 * Centered bidirectional 0px instrument gauge with zero datum line, quarter ticks,
 * and flat mint tolerance band for outdoor/grayscale legibility.
 */
@Composable
fun BidirectionalGauge(
    value: Float,
    maxAbs: Float,
    positiveColor: Color? = null,
    negativeColor: Color? = null,
    toleranceBandAbs: Float? = null,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val posCol = positiveColor ?: p.mint
    val negCol = negativeColor ?: p.danger

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .background(p.surface)
            .border(1.dp, p.matrixLine)
    ) {
        val midX = size.width * 0.5f
        val safeMax = maxAbs.coerceAtLeast(1e-3f)
        val hair = 1.dp.toPx()

        // Optional flat mint tolerance band (e.g. +/-35 mrad)
        if (toleranceBandAbs != null && toleranceBandAbs > 0f) {
            val bandHalfW = ((toleranceBandAbs / safeMax).coerceIn(0f, 1f)) * midX
            val left = midX - bandHalfW
            val right = midX + bandHalfW
            drawRect(
                color = p.mint.copy(alpha = 0.25f),
                topLeft = Offset(left, 0f),
                size = Size(right - left, size.height)
            )
        }

        // Fill bar from center
        val norm = (value / safeMax).coerceIn(-1f, 1f)
        val fillColor = if (toleranceBandAbs != null) {
            if (abs(value) <= toleranceBandAbs) posCol else p.amber
        } else {
            if (value >= 0f) posCol else negCol
        }
        val barW = abs(norm) * midX
        if (barW > 0.5f) {
            val left = if (norm >= 0f) midX else midX - barW
            drawRect(
                color = fillColor,
                topLeft = Offset(left, 1.5.dp.toPx()),
                size = Size(barW, size.height - 3.dp.toPx())
            )
        }

        // Quarter-scale graduations (+/-50%) and tolerance edge ticks
        for (k in 0..1) {
            val sgn = k * 2 - 1
            val qx = midX + sgn * midX * 0.5f
            drawLine(p.matrixStrong, Offset(qx, size.height * 0.25f), Offset(qx, size.height * 0.75f), hair)
            if (toleranceBandAbs != null && toleranceBandAbs > 0f) {
                val ex = midX + sgn * ((toleranceBandAbs / safeMax).coerceIn(0f, 1f)) * midX
                drawLine(p.mintInk, Offset(ex, 0f), Offset(ex, size.height), hair)
            }
        }

        // Center zero datum line
        drawLine(p.ink, Offset(midX, 0f), Offset(midX, size.height), 2.dp.toPx())
    }
}

/**
 * Knee-hip inner differential guard bar on open interval (-1.16, +1.06) rad per MC02-Infantry-RL & UI v3 spec.
 * Zero datum sits at 1.16 / 2.22 of track width. Caution starts at <= -1.06 or >= +0.96 rad.
 * Indicator drawing is clamped to (-1.16, +1.06) while exact rad/deg readout remains unclamped.
 */
@Composable
fun HipDifferentialGuardBar(
    label: String,
    diffRad: Float,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val minRad = -1.16f
    val maxRad = 1.06f
    val span = 2.22f
    val isLimit = diffRad <= minRad || diffRad >= maxRad
    val isWarn = !isLimit && (diffRad <= -1.06f || diffRad >= 0.96f)
    val barColor = when {
        isLimit -> p.danger
        isWarn -> p.amber
        else -> p.mint
    }
    val badgeText = when {
        isLimit -> "LIMIT"
        isWarn -> "WARN"
        else -> "SAFE"
    }
    val readoutColor = when {
        isLimit -> p.danger
        isWarn -> p.amberInk
        else -> p.ink2
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = p.ink,
                style = Mc02TextStyles.labelUi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "%+.3f rad (%+.1f°)".format(diffRad, Math.toDegrees(diffRad.toDouble())),
                color = readoutColor,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                softWrap = false
            )
            StatusBlock(
                text = badgeText,
                fillColor = barColor,
                textColor = Color.Black
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
        ) {
            fun xAt(rad: Float): Float = ((rad - minRad) / span).coerceIn(0f, 1f) * size.width
            val zeroX = (1.16f / span) * size.width
            val leftWarnEnd = xAt(-1.06f)
            val rightWarnStart = xAt(0.96f)

            // Subtle caution end zones (-1.16..-1.06 and +0.96..+1.06)
            val warnTint = p.amber.copy(alpha = 0.22f)
            drawRect(warnTint, topLeft = Offset.Zero, size = Size(leftWarnEnd, size.height))
            drawRect(
                warnTint,
                topLeft = Offset(rightWarnStart, 0f),
                size = Size((size.width - rightWarnStart).coerceAtLeast(0f), size.height)
            )

            // Clamped indicator fill from zero datum
            val valX = xAt(diffRad.coerceIn(minRad, maxRad))
            val barLeft = minOf(zeroX, valX)
            val barW = abs(valX - zeroX)
            if (barW > 0.5f) {
                val insetY = 1.5.dp.toPx()
                drawRect(
                    color = barColor,
                    topLeft = Offset(barLeft, insetY),
                    size = Size(barW, (size.height - 2f * insetY).coerceAtLeast(1f))
                )
            }

            // Zero datum vertical line (2.dp)
            drawLine(p.ink, Offset(zeroX, 0f), Offset(zeroX, size.height), 2.dp.toPx())
        }
    }
}

/**
 * Compact 0px segmented hardware keycap: selected = solid cobalt + white text + 3.dp lime top bar.
 */
@Composable
fun SegmentedKeyChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color? = null,
    modifier: Modifier = Modifier,
    topBarColor: Color? = null,
    minHeight: Dp = Mc02Dimens.MinTouch
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val selBg = accent ?: p.knockout
    val bg = if (selected) selBg else p.surface
    val border = if (selected) selBg else p.matrixLine
    val fg = when {
        !selected -> p.ink2
        accent == null -> p.onKnockout
        selBg == p.danger -> Color.White
        selBg.luminance() > 0.18f -> Color.Black
        else -> Color.White
    }
    val headSelectedColor = fg.copy(alpha = 0.72f)
    val barColor = topBarColor ?: Color.Transparent

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .background(bg)
            .border(1.dp, border)
            .drawBehind {
                if (barColor != Color.Transparent) {
                    drawRect(
                        color = barColor,
                        topLeft = Offset.Zero,
                        size = Size(size.width, 2.dp.toPx())
                    )
                }
            }
            .clickable(onClick = {
                Mc02Haptics.toggle(context, view, haptics)
                onClick()
            })
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        val spaceAt = label.indexOf(' ')
        val head = if (spaceAt > 0) label.substring(0, spaceAt) else ""
        if (head.isNotEmpty() && head.all { it.isDigit() } && spaceAt < label.length - 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = head,
                    color = if (selected) headSelectedColor else p.ink3,
                    style = Mc02TextStyles.metricCompact.copy(fontSize = 10.sp),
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

/** Half-width of the [HairlineFader] rectangular cap; tick-label rows match this edge inset. */
val FaderCapHalfWidth: Dp = 6.dp

/**
 * MATRIX // VOID 0px hairline fader: recessed track, cobalt fill, 1px graduations,
 * amber MCU reference notch + top triangle, 12x28.dp solid ink rectangular cap with center slot,
 * haptic detent clicks, and full Compose Slider accessibility semantics.
 */
@Composable
fun HairlineFader(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    accent: Color? = null,
    majorDivisions: Int = 4,
    referenceValue: Float? = null,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestDivisions by rememberUpdatedState(majorDivisions.coerceAtLeast(1))
    var lastDetent by remember { mutableIntStateOf(Int.MIN_VALUE) }

    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val refFraction = referenceValue?.let { ((it - valueRange.start) / span).coerceIn(0f, 1f) }
    val fillColor = if (enabled) (accent ?: p.cobalt) else p.ink3

    fun applyAt(x: Float, widthPx: Float, insetPx: Float) {
        val r = latestRange
        val f = ((x - insetPx) / (widthPx - 2f * insetPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val cell = floor(f * latestDivisions).toInt()
        if (lastDetent != Int.MIN_VALUE && cell != lastDetent) {
            Mc02Haptics.tap(context, view, haptics)
        }
        lastDetent = cell
        latestOnChange(r.start + f * (r.endInclusive - r.start))
    }

    val triPath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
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
        val trackTop = size.height * 0.44f - trackH * 0.5f
        val hair = 1f
        val thumbX = inset + usable * fraction

        // Recessed well + filled segment
        drawRect(p.surface, topLeft = Offset(inset, trackTop), size = Size(usable, trackH))
        if (thumbX - inset > 0.5f) {
            drawRect(
                fillColor,
                topLeft = Offset(inset, trackTop + hair),
                size = Size(thumbX - inset, trackH - 2f * hair)
            )
        }
        drawRect(
            p.matrixLine,
            topLeft = Offset(inset, trackTop),
            size = Size(usable, trackH),
            style = Stroke(hair)
        )

        // Graduations below well
        val tickTop = trackTop + trackH + 3.dp.toPx()
        val divs = majorDivisions.coerceAtLeast(1)
        for (k in 0..divs * 2) {
            val x = inset + usable * (k / (divs * 2f))
            val major = k % 2 == 0
            drawLine(
                color = if (major) p.matrixStrong else p.matrixLine,
                start = Offset(x, tickTop),
                end = Offset(x, tickTop + if (major) 6.dp.toPx() else 3.dp.toPx()),
                strokeWidth = hair
            )
        }

        // Amber MCU reference vertical bar + top triangle
        if (refFraction != null && abs(refFraction - fraction) > 0.004f) {
            val rx = inset + usable * refFraction
            drawLine(
                p.amber,
                Offset(rx, trackTop - 5.dp.toPx()),
                Offset(rx, trackTop + trackH),
                strokeWidth = 2.dp.toPx()
            )
            val tw = 3.dp.toPx()
            val ty = trackTop - 5.dp.toPx()
            triPath.reset()
            triPath.moveTo(rx, ty)
            triPath.lineTo(rx - tw, ty - tw * 1.4f)
            triPath.lineTo(rx + tw, ty - tw * 1.4f)
            triPath.close()
            drawPath(triPath, p.amber)
        }

        // 0px solid rectangular cap (12x28.dp) with center datum slot
        val capW = inset * 2f
        val capH = 26.dp.toPx()
        val capTop = trackTop + trackH * 0.5f - capH * 0.5f
        drawRect(
            color = if (enabled) p.ink else p.ink3,
            topLeft = Offset(thumbX - inset, capTop),
            size = Size(capW, capH)
        )
        drawLine(
            color = p.surface,
            start = Offset(thumbX, capTop + 4.dp.toPx()),
            end = Offset(thumbX, capTop + capH - 4.dp.toPx()),
            strokeWidth = 1.5.dp.toPx()
        )
    }
}

/**
 * Scale label row whose labels are centered under graduation ticks.
 */
@Composable
fun ScaleTickLabels(
    labels: List<String>,
    modifier: Modifier = Modifier,
    edgeInset: Dp = 0.dp,
    color: Color? = null
) {
    val labelColor = color ?: Mc02Theme.palette.ink3
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            labels.forEach { label ->
                Text(
                    text = label,
                    color = labelColor,
                    style = Mc02TextStyles.microLabel.copy(fontSize = 10.sp, letterSpacing = 0.2.sp),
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

// =============================================================================
// Backward-compatible wrappers for Stage 1 (existing Screen.kt files compile cleanly
// until Stage 2 migrates them to Panel / StatusBlock / PrimaryKey / MatrixCell).
// =============================================================================

@Deprecated("Use Panel() in Stage 2")
@Composable
fun InstrumentModuleCard(
    indexTag: String,
    title: String,
    microTag: String? = null,
    subtitle: String? = null,
    accent: Color = Mc02Theme.palette.cobalt,
    showLeftStripe: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Panel(
        index = indexTag.substringBefore('/').toIntOrNull() ?: 0,
        title = title,
        tag = microTag ?: "",
        subtitle = subtitle,
        badgeColor = if (showLeftStripe) accent else Mc02Theme.palette.cobalt,
        modifier = modifier,
        content = content
    )
}

@Deprecated("Use Panel() in Stage 2")
@Composable
fun SectionCard(
    title: String,
    subtitle: String? = null,
    accent: Color = Mc02Theme.palette.cobalt,
    content: @Composable () -> Unit
) {
    Panel(
        index = 0,
        title = title,
        subtitle = subtitle,
        badgeColor = accent,
        content = { content() }
    )
}

@Deprecated("Use StatusBlock() in Stage 2")
@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
    filled: Boolean = false
) {
    StatusBlock(
        text = text,
        fillColor = if (filled) color else color.copy(alpha = 0.22f),
        textColor = if (filled) Color.Black else Mc02Theme.palette.ink,
        borderColor = if (filled) null else color,
        showDot = showDot,
        modifier = modifier
    )
}

@Deprecated("Use MatrixCell() in Stage 2")
@Composable
fun TelemetryMetricCell(
    label: String,
    value: String,
    unit: String = "",
    valueColor: Color = Mc02Theme.palette.ink,
    accentStripe: Color? = null,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    MatrixCell(
        label = label,
        value = value,
        unit = unit,
        valueColor = valueColor,
        modifier = modifier
            .background(p.surfaceRaised)
            .border(1.dp, accentStripe ?: p.matrixLine)
    )
}

@Deprecated("Use PrimaryKey / SecondaryKey / DangerKey in Stage 2")
@Composable
fun TactileKeyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    accent: Color = Mc02Theme.palette.cobalt,
    filled: Boolean = true,
    enabled: Boolean = true,
    ledColor: Color? = null,
    minHeight: Dp = Mc02Dimens.MinTouch,
    contentColorOverride: Color? = null
) {
    val p = Mc02Theme.palette
    if (filled) {
        if (accent == p.danger || accent == Color(0xFFFF2442) || accent == Color(0xFFFF2B2B)) {
            DangerKey(
                text = text,
                onClick = onClick,
                modifier = modifier,
                sublabel = sublabel,
                enabled = enabled,
                minHeight = minHeight
            )
        } else {
            PrimaryKey(
                text = text,
                onClick = onClick,
                modifier = modifier,
                sublabel = sublabel,
                enabled = enabled,
                ledColor = ledColor,
                minHeight = minHeight
            )
        }
    } else {
        SecondaryKey(
            text = text,
            onClick = onClick,
            modifier = modifier,
            sublabel = sublabel,
            accent = contentColorOverride ?: accent,
            enabled = enabled,
            ledColor = ledColor,
            minHeight = minHeight
        )
    }
}

@Deprecated("Use InterlockStrip() in Stage 2")
@Composable
fun InterlockHazardBanner(
    title: String,
    detail: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    InterlockStrip(
        title = title,
        detail = detail,
        actionLabel = actionLabel,
        onAction = onAction,
        modifier = modifier
    )
}

@Deprecated("Use InstrumentViewport() in Stage 2")
@Composable
fun ViewportFrame(
    modifier: Modifier = Modifier,
    borderColor: Color = Mc02Theme.palette.matrixLine,
    fiducialColor: Color = Mc02Theme.palette.matrixStrong,
    content: @Composable BoxScope.() -> Unit
) {
    InstrumentViewport(
        modifier = modifier,
        borderColor = borderColor,
        fiducialColor = fiducialColor,
        showGrid = false,
        content = content
    )
}

@Deprecated("Use BidirectionalGauge() in Stage 2")
@Composable
fun BidirectionalGaugeBar(
    value: Float,
    maxAbs: Float,
    positiveColor: Color = Mc02Theme.palette.mint,
    negativeColor: Color = Mc02Theme.palette.danger,
    toleranceBandAbs: Float? = null,
    modifier: Modifier = Modifier
) {
    BidirectionalGauge(
        value = value,
        maxAbs = maxAbs,
        positiveColor = positiveColor,
        negativeColor = negativeColor,
        toleranceBandAbs = toleranceBandAbs,
        modifier = modifier
    )
}
