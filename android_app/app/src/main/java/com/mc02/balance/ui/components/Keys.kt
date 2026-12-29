package com.mc02.balance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.floor

/**
 * 0px instant press-invert indication replacing Material circular ripple.
 */
data class PressInvertIndication(val overlayColor: Color = Color.White) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressInvertNode(interactionSource, overlayColor)

    private class PressInvertNode(
        private val interactionSource: InteractionSource,
        private val overlayColor: Color
    ) : Modifier.Node(), DrawModifierNode {
        private var isPressed = false

        override fun onAttach() {
            coroutineScope.launch {
                interactionSource.interactions.collect { interaction ->
                    val next = when (interaction) {
                        is PressInteraction.Press -> true
                        is PressInteraction.Release, is PressInteraction.Cancel -> false
                        else -> isPressed
                    }
                    if (next != isPressed) {
                        isPressed = next
                        invalidateDraw()
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (isPressed) {
                drawRect(
                    Color.White.copy(alpha = 0.24f),
                    blendMode = androidx.compose.ui.graphics.BlendMode.Difference
                )
            }
        }
    }
}

@Composable
private fun KeyBody(
    text: String,
    sublabel: String?,
    textColor: Color,
    sublabelColor: Color,
    ledColor: Color?,
    enabled: Boolean,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val p = Mc02Theme.palette
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (ledColor != null) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (enabled) ledColor else p.ink3)
            )
        }
        Column(
            modifier = Modifier.weight(1f, fill = false),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = text,
                color = textColor,
                style = Mc02TextStyles.keyLabel,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!sublabel.isNullOrBlank()) {
                Text(
                    text = sublabel,
                    color = sublabelColor,
                    style = Mc02TextStyles.microLabel,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * Primary action key: high-contrast knockout block (0px, 56.dp default height).
 */
@Composable
fun PrimaryKey(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    enabled: Boolean = true,
    ledColor: Color? = null,
    minHeight: Dp = Mc02Dimens.PrimaryKey,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val bg = when {
        !enabled -> p.surfaceRaised
        ledColor == p.mint || ledColor == p.spot -> p.spot
        else -> p.knockout
    }
    val fg = when {
        !enabled -> p.ink3
        ledColor == p.mint || ledColor == p.spot -> p.spotInk
        else -> p.onKnockout
    }
    val border = if (enabled) bg else p.matrixLine
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(Mc02ShapeTokens.PillActionShape)
            .background(bg, Mc02ShapeTokens.PillActionShape)
            .border(1.dp, border, Mc02ShapeTokens.PillActionShape)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.spot),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    Mc02Haptics.tap(context, view, haptics)
                    onClick()
                }
            )
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        KeyBody(
            text = text,
            sublabel = sublabel,
            textColor = fg,
            sublabelColor = fg.copy(alpha = 0.72f),
            ledColor = if (bg == p.spot) p.spotInk else ledColor,
            enabled = enabled,
            trailing = trailing
        )
    }
}

/**
 * Secondary action key: raised surface with strong 1.dp frame (0px, 48.dp default height).
 */
@Composable
fun SecondaryKey(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    accent: Color? = null,
    enabled: Boolean = true,
    ledColor: Color? = null,
    minHeight: Dp = Mc02Dimens.MinTouch,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val fg = if (enabled) (accent ?: p.ink) else p.ink3
    val border = if (enabled) (accent ?: p.matrixStrong) else p.matrixLine
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(Mc02ShapeTokens.PillActionShape)
            .background(if (enabled) p.surfaceRaised else p.surface, Mc02ShapeTokens.PillActionShape)
            .border(1.dp, border, Mc02ShapeTokens.PillActionShape)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.ink),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    Mc02Haptics.tap(context, view, haptics)
                    onClick()
                }
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        KeyBody(
            text = text,
            sublabel = sublabel,
            textColor = fg,
            sublabelColor = p.ink2,
            ledColor = ledColor,
            enabled = enabled,
            trailing = trailing
        )
    }
}

/**
 * Immediate danger / disarm key (ISO red fill, black ink, 0px). Never requires hold-to-confirm.
 */
@Composable
fun DangerKey(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    enabled: Boolean = true,
    minHeight: Dp = Mc02Dimens.PrimaryKey
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val bg = if (enabled) p.danger else p.surfaceRaised
    val fg = if (enabled) Color.White else p.ink3
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(Mc02ShapeTokens.PillActionShape)
            .background(bg, Mc02ShapeTokens.PillActionShape)
            .border(1.dp, if (enabled) p.danger else p.matrixLine, Mc02ShapeTokens.PillActionShape)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(Color.Black),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    Mc02Haptics.danger(context, view, haptics)
                    onClick()
                }
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        KeyBody(
            text = text,
            sublabel = sublabel,
            textColor = fg,
            sublabelColor = fg.copy(alpha = 0.85f),
            ledColor = null,
            enabled = enabled
        )
    }
}

/**
 * Tactile 0px toggle key with quiet monochrome/cobalt active polarity inversion.
 */
@Composable
fun ToggleKey(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    checkedFill: Color? = null,
    checkedInk: Color = Color.White,
    enabled: Boolean = true,
    minHeight: Dp = Mc02Dimens.MinTouch
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val activeBg = checkedFill ?: p.knockout
    val activeInk = if (checkedFill == null) {
        p.onKnockout
    } else if (activeBg == p.danger) {
        Color.White
    } else if (activeBg.luminance() > 0.18f) {
        Color.Black
    } else {
        checkedInk
    }
    val bg = when {
        !enabled -> p.surfaceRaised
        checked -> activeBg
        else -> p.surface
    }
    val fg = when {
        !enabled -> p.ink3
        checked -> activeInk
        else -> p.ink2
    }
    val border = when {
        !enabled -> p.matrixLine
        checked -> activeBg
        else -> p.matrixLine
    }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(Mc02ShapeTokens.KeyChipShape)
            .background(bg, Mc02ShapeTokens.KeyChipShape)
            .border(1.dp, border, Mc02ShapeTokens.KeyChipShape)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.ink),
                enabled = enabled,
                role = Role.Switch,
                onClick = {
                    Mc02Haptics.toggle(context, view, haptics)
                    onCheckedChange(!checked)
                }
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        KeyBody(
            text = text,
            sublabel = sublabel,
            textColor = fg,
            sublabelColor = fg.copy(alpha = 0.78f),
            ledColor = null,
            enabled = enabled
        )
    }
}

/**
 * Pin 3 stepped 10-block hold-to-confirm actuator (default 1.2s) for destructive or arming actions.
 * Releasing or sliding off cancels immediately without firing [onConfirm].
 * Exposes TalkBack long-click semantics ("持续按住确认").
 */
@Composable
fun HoldToConfirmKey(
    text: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    holdLabel: String = "持续按住确认",
    durationMs: Int = 1200,
    fillColor: Color? = null,
    fillInkColor: Color = Color.White,
    enabled: Boolean = true,
    minHeight: Dp = Mc02Dimens.PrimaryKey
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val latestOnConfirm by rememberUpdatedState(onConfirm)
    val latestEnabled by rememberUpdatedState(enabled)
    val safeDuration = durationMs.coerceAtLeast(200)
    val barColor = fillColor ?: p.spot

    var holding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var lastStep by remember { mutableIntStateOf(-1) }

    LaunchedEffect(holding, enabled, safeDuration) {
        if (!holding || !enabled) {
            holding = false
            progress = 0f
            lastStep = -1
            return@LaunchedEffect
        }
        val startMs = System.currentTimeMillis()
        progress = 0f
        lastStep = -1
        while (holding) {
            if (!latestEnabled) {
                holding = false
                progress = 0f
                return@LaunchedEffect
            }
            val elapsed = (System.currentTimeMillis() - startMs).toFloat()
            val frac = (elapsed / safeDuration).coerceIn(0f, 1f)
            progress = frac
            if (frac >= 1f) {
                if (latestEnabled) {
                    Mc02Haptics.holdConfirm(context, view, haptics)
                    latestOnConfirm()
                }
                holding = false
                progress = 0f
                break
            }
            val step = floor(frac * 10f).toInt().coerceIn(0, 9)
            if (step > lastStep) {
                lastStep = step
                Mc02Haptics.holdStep(context, view, haptics, step + 1)
            }
            delay(16L)
        }
    }

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(Mc02ShapeTokens.OledSubCardShape)
            .background(if (enabled) p.surfaceRaised else p.surface, Mc02ShapeTokens.OledSubCardShape)
            .border(1.dp, if (enabled) (if (holding) barColor else p.matrixStrong) else p.matrixLine, Mc02ShapeTokens.OledSubCardShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (enabled) {
                    onLongClick(label = holdLabel) {
                        latestOnConfirm()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        holding = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            holding = false
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // 10-step discrete Pin 3 cobalt/amber block fill behind label
        Canvas(modifier = Modifier.matchParentSize()) {
            val steps = 10
            val lit = floor(progress * steps).toInt().coerceIn(0, steps)
            if (lit > 0) {
                val cellW = size.width / steps
                for (i in 0 until lit) {
                    drawRect(
                        color = barColor,
                        topLeft = Offset(i * cellW, 0f),
                        size = Size(cellW + 0.5f, size.height)
                    )
                }
            }
        }

        val activeText = when {
            !enabled -> p.ink3
            holding && progress >= 0.45f -> fillInkColor
            else -> p.ink
        }
        val activeSub = when {
            !enabled -> p.ink3
            holding && progress >= 0.45f -> fillInkColor.copy(alpha = 0.85f)
            else -> p.ink2
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            KeyBody(
                text = if (holding) "$holdLabel ${(progress * 100).toInt()}%" else text,
                sublabel = sublabel ?: if (holding) null else "HOLD %.1fS".format(safeDuration / 1000f),
                textColor = activeText,
                sublabelColor = activeSub,
                ledColor = if (enabled) barColor else null,
                enabled = enabled
            )
        }
    }
}
