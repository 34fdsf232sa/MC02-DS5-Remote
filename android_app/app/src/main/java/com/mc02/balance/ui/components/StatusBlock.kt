package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme

enum class LinkKind {
    OFFLINE,
    UDP,
    BLE,
    SIM
}

enum class StateKind {
    LOCKED,
    ARMED,
    SOFT,
    ACTIVE,
    RECOVERY,
    FAULT
}

/**
 * Pin 2 inverted solid status block (0px corners).
 * Uses solid semantic fill + #000000 ink for >= 12:1 sunlight legibility.
 */
@Composable
fun StatusBlock(
    text: String,
    fillColor: Color,
    textColor: Color = Color.Black,
    borderColor: Color? = null,
    striped: Boolean = false,
    stripeColor: Color? = null,
    showDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = Mc02ShapeTokens.MicroBadgeShape
    val stripeMod = if (striped) {
        Modifier.hazardStripes(
            stripeColor = stripeColor ?: Color.Black.copy(alpha = 0.22f),
            backgroundColor = fillColor,
            stripeWidth = 4.dp
        )
    } else {
        Modifier.background(fillColor, shape)
    }

    val borderMod = if (borderColor != null) {
        Modifier.border(1.dp, borderColor, shape)
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .clip(shape)
            .then(stripeMod)
            .then(borderMod)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(textColor)
            )
        }
        Text(
            text = text,
            color = textColor,
            style = Mc02TextStyles.metricCompact.copy(fontSize = 10.5.sp, letterSpacing = 0.4.sp),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun autoInkOn(fill: Color, danger: Color): Color = when {
    fill == danger -> Color.White
    fill.luminance() > 0.18f -> Color.Black
    else -> Color.White
}

@Composable
fun LinkStatusBlock(
    kind: LinkKind,
    hz: Int,
    stale: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val text = when (kind) {
        LinkKind.OFFLINE -> "OFFLINE"
        LinkKind.UDP -> if (stale) "UDP STALE" else "UDP %2dHz".format(hz.coerceIn(0, 99))
        LinkKind.BLE -> if (stale) "BLE STALE" else "BLE %2dHz".format(hz.coerceIn(0, 99))
        LinkKind.SIM -> "SIM %2dHz".format(hz.coerceIn(0, 99))
    }
    when (kind) {
        LinkKind.OFFLINE -> StatusBlock(
            text = text,
            fillColor = Color.Transparent,
            textColor = p.ink3,
            borderColor = p.matrixLine,
            modifier = modifier
        )
        LinkKind.UDP -> {
            val fill = if (stale) p.amber else p.mint
            StatusBlock(
                text = text,
                fillColor = fill,
                textColor = autoInkOn(fill, p.danger),
                striped = stale,
                showDot = !stale,
                modifier = modifier
            )
        }
        LinkKind.BLE -> {
            val fill = if (stale) p.amber else p.magenta
            StatusBlock(
                text = text,
                fillColor = fill,
                textColor = autoInkOn(fill, p.danger),
                striped = stale,
                showDot = !stale,
                modifier = modifier
            )
        }
        LinkKind.SIM -> StatusBlock(
            text = text,
            fillColor = p.amber,
            textColor = autoInkOn(p.amber, p.danger),
            showDot = true,
            modifier = modifier
        )
    }
}

@Composable
fun MachineStateBlock(
    kind: StateKind,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    when (kind) {
        StateKind.LOCKED -> StatusBlock(
            text = "LOCKED",
            fillColor = p.knockout,
            textColor = p.onKnockout,
            modifier = modifier
        )
        StateKind.ARMED -> StatusBlock(
            text = "ARMED",
            fillColor = p.amber,
            textColor = autoInkOn(p.amber, p.danger),
            modifier = modifier
        )
        StateKind.SOFT -> StatusBlock(
            text = "SOFT",
            fillColor = p.mint,
            textColor = autoInkOn(p.mint, p.danger),
            striped = false,
            modifier = modifier
        )
        StateKind.ACTIVE -> StatusBlock(
            text = "ACTIVE",
            fillColor = p.mint,
            textColor = autoInkOn(p.mint, p.danger),
            modifier = modifier
        )
        StateKind.RECOVERY -> StatusBlock(
            text = "RECOV",
            fillColor = p.amber,
            textColor = autoInkOn(p.amber, p.danger),
            modifier = modifier
        )
        StateKind.FAULT -> StatusBlock(
            text = "FAULT",
            fillColor = p.danger,
            textColor = Color.White,
            modifier = modifier
        )
    }
}
