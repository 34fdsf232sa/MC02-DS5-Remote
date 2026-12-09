package com.mc02.balance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BgPanel
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.DangerDeep
import com.mc02.balance.ui.theme.DangerSurface
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.SignalAmber
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.ui.theme.SignalDanger
import com.mc02.balance.ui.theme.SignalMint
import com.mc02.balance.viewmodel.BalanceUiState

/**
 * Compact persistent ISO-13850 Safety & Live Telemetry Header.
 * Handles targetSdk 35 edge-to-edge statusBarsPadding(), fixed-width tabular 50 Hz readouts,
 * isolated 1-tap 3-burst E-STOP actuator, and a slim dismissible ACK strip.
 */
@Composable
fun SafetyTopBar(
    state: BalanceUiState,
    onEmergencyStop: () -> Unit,
    onDismissAck: () -> Unit = {}
) {
    val t = state.telemetry
    val hasFault = t.rlMode == 3 || t.rlFault != 0

    val linkColor = when {
        !state.linkConnected -> InkMuted
        state.linkMode == LinkMode.DEMO_SIM -> SignalAmber
        else -> SignalMint
    }
    val linkBadgeText = when {
        !state.linkConnected -> "OFFLINE"
        state.linkMode == LinkMode.WIFI_UDP -> "UDP ${state.telemetryHz}Hz"
        state.linkMode == LinkMode.BLE_GATT -> "BLE ${state.telemetryHz}Hz"
        state.linkMode == LinkMode.DEMO_SIM -> "SIM ${state.telemetryHz}Hz"
        else -> "OFFLINE"
    }

    val stateLabel = when {
        hasFault -> "FAULT"
        t.isArmed && t.rlMode == 2 -> "ACTIVE"
        t.isArmed && t.rlMode == 1 -> "SOFT"
        t.isArmed -> "ARMED"
        else -> "LOCKED"
    }
    val stateColor = when {
        hasFault -> SignalDanger
        t.isArmed && (t.rlMode == 1 || t.rlMode == 2) -> SignalMint
        t.isArmed -> SignalAmber
        else -> SignalCyan
    }

    val thermalColor = when {
        t.maxMotorTempC >= 70 -> SignalDanger
        t.maxMotorTempC >= 55 -> SignalAmber
        else -> InkPrimary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgPanel)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left telemetry zone
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Row 1: Brand index + link dot + mode tag
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "MC02",
                            color = InkPrimary,
                            style = Mc02TextStyles.indexTag.copy(fontSize = 13.sp, letterSpacing = 1.4.sp)
                        )
                        Text(
                            text = "轮腿调参台",
                            color = InkSecondary,
                            style = Mc02TextStyles.labelUi.copy(fontSize = 12.sp)
                        )
                    }
                    StatusPill(
                        text = linkBadgeText,
                        color = linkColor,
                        showDot = true
                    )
                }

                // Row 2: Fixed 3-cell hairline telemetry strip (zero wrapping/bounce at 50 Hz)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .background(BgCell)
                        .border(1.dp, if (hasFault) SignalDanger else BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusTag)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Cell 1: Safety / RL State
                    // Fixed-width state cell: LOCKED/ARMED/ACTIVE/SOFT/FAULT never shift neighbouring cells
                    Box(
                        modifier = Modifier
                            .width(58.dp)
                            .fillMaxHeight()
                            .background(if (hasFault) SignalDanger else stateColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stateLabel,
                            color = if (hasFault) Color.White else stateColor,
                            style = Mc02TextStyles.indexTag.copy(fontSize = 10.sp, letterSpacing = 0.6.sp),
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(BorderHairline)
                    )

                    // Cell 2: Control Loop Hz + AI DWT us
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "%3dHz".format(t.loopHz),
                            color = if (t.loopHz >= 450) SignalCyan else InkSecondary,
                            style = Mc02TextStyles.captionMono.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = "·",
                            color = InkMuted,
                            style = Mc02TextStyles.captionMono.copy(fontSize = 10.5.sp),
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                        Text(
                            text = "%4dµs".format(t.inferLastUs),
                            color = InkPrimary,
                            style = Mc02TextStyles.captionMono.copy(fontSize = 10.5.sp),
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(BorderHairline)
                    )

                    // Cell 3: Torque Scale % + Max Temp °C
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "%3d%%".format(t.torqueScalePct),
                            color = if (t.torqueScalePct <= 40) SignalAmber else InkPrimary,
                            style = Mc02TextStyles.captionMono.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = "·",
                            color = InkMuted,
                            style = Mc02TextStyles.captionMono.copy(fontSize = 10.5.sp),
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                        Text(
                            text = "%2d°C".format(t.maxMotorTempC),
                            color = thermalColor,
                            style = Mc02TextStyles.captionMono.copy(fontSize = 10.5.sp),
                            maxLines = 1
                        )
                    }
                }
            }

            // Dead-zone spacer to prevent thumb-slip onto E-STOP
            Spacer(modifier = Modifier.width(10.dp))

            // Right Zone: ISO-13850 tactile E-STOP actuator (1-tap 3-burst)
            EmergencyStopKeycap(onClick = onEmergencyStop)
        }

        // Active fault detail bar (only visible when MCU reports a fault code)
        if (t.rlFault != 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DangerSurface)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(SignalDanger, CircleShape)
                )
                Text(
                    text = "FAULT #${t.rlFault}",
                    color = SignalDanger,
                    style = Mc02TextStyles.indexTag.copy(fontSize = 10.sp)
                )
                Text(
                    text = BridgeProtocol.rlFaultName(t.rlFault),
                    color = InkPrimary,
                    style = Mc02TextStyles.bodyUi.copy(fontSize = 11.5.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Slim dismissible ACK telemetry strip
        if (state.ackBannerVisible && state.lastAckBanner.isNotBlank()) {
            val ackColor = if (state.lastAckSuccess) SignalMint else SignalAmber
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgCell)
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(ackColor.copy(alpha = 0.16f), RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .border(1.dp, ackColor.copy(alpha = 0.5f), RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (state.lastAckSuccess) "OK" else "WARN",
                        color = ackColor,
                        style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                    )
                }
                if (state.lastAckTimestamp.isNotBlank()) {
                    Text(
                        text = state.lastAckTimestamp,
                        color = InkMuted,
                        style = Mc02TextStyles.microLabel
                    )
                }
                Text(
                    text = state.lastAckBanner,
                    color = ackColor,
                    style = Mc02TextStyles.bodyUi.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .clickable(onClick = onDismissAck),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "关闭提示",
                        tint = InkMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = BorderHairline)
    }
}

@Composable
private fun EmergencyStopKeycap(onClick: () -> Unit) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .width(92.dp)
            .height(54.dp)
            .clip(shape)
            .background(DangerDeep, shape)
            .border(1.5.dp, SignalDanger, shape)
            .clickable(role = Role.Button, onClickLabel = "紧急停机（三连发）") {
                // Safety first: dispatch the 3-burst E-STOP before any UI feedback
                onClick()
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            .semantics { contentDescription = "急停 E-STOP" },
        contentAlignment = Alignment.Center
    ) {
        // Subtle ISO-13850 corner registration ticks
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tick = 6.dp.toPx()
            val inset = 3.dp.toPx()
            val stroke = 1.2.dp.toPx()
            val c = Color.White.copy(alpha = 0.45f)
            drawLine(c, Offset(inset, inset), Offset(inset + tick, inset), stroke)
            drawLine(c, Offset(inset, inset), Offset(inset, inset + tick), stroke)
            drawLine(c, Offset(size.width - inset, inset), Offset(size.width - inset - tick, inset), stroke)
            drawLine(c, Offset(size.width - inset, inset), Offset(size.width - inset, inset + tick), stroke)
            drawLine(c, Offset(inset, size.height - inset), Offset(inset + tick, size.height - inset), stroke)
            drawLine(c, Offset(inset, size.height - inset), Offset(inset, size.height - inset - tick), stroke)
            drawLine(
                c,
                Offset(size.width - inset, size.height - inset),
                Offset(size.width - inset - tick, size.height - inset),
                stroke
            )
            drawLine(
                c,
                Offset(size.width - inset, size.height - inset),
                Offset(size.width - inset, size.height - inset - tick),
                stroke
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "急停",
                color = Color.White,
                style = Mc02TextStyles.sectionTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            )
            Text(
                text = "E-STOP",
                color = Color.White.copy(alpha = 0.92f),
                style = Mc02TextStyles.indexTag.copy(fontSize = 9.5.sp, letterSpacing = 1.3.sp)
            )
        }
    }
}
