package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import kotlinx.coroutines.delay

/**
 * Calm Swiss/Braun single-row instrument top bar (56.dp portrait / 50.dp compact landscape):
 * - Left: quiet live link dot + concise label + hairline divider + concise machine state.
 * - Right: outlined 手柄 button + authoritative solid vermilion 急停 (1-tap 3-burst).
 * - Bottom: sleek 2.dp [HeartbeatTickStrip], plus conditional fault and dismissible ACK strips.
 */
@Composable
fun SafetyTopBar(
    state: BalanceUiState,
    onEmergencyStop: () -> Unit,
    onOpenVirtualPad: () -> Unit,
    onDismissAck: () -> Unit = {},
    compact: Boolean = false
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val hasFault = t.rlMode == 3 || t.rlFault != 0

    val linkDotColor = when {
        !state.linkConnected -> p.ink3
        state.isTelemetryStale -> p.amber
        state.linkMode == LinkMode.WIFI_UDP -> p.mint
        state.linkMode == LinkMode.BLE_GATT -> p.magenta
        state.linkMode == LinkMode.DEMO_SIM -> p.amber
        else -> p.ink3
    }
    val linkLabel = when {
        !state.linkConnected -> "离线"
        state.linkMode == LinkMode.WIFI_UDP -> if (state.isTelemetryStale) "UDP 中断" else "UDP ${state.telemetryHz}Hz"
        state.linkMode == LinkMode.BLE_GATT -> if (state.isTelemetryStale) "BLE 中断" else "BLE ${state.telemetryHz}Hz"
        state.linkMode == LinkMode.DEMO_SIM -> "SIM ${state.telemetryHz}Hz"
        else -> "离线"
    }

    val stateKind = when {
        hasFault -> StateKind.FAULT
        state.activeStandupPhase == StandupPhase.RECOVERY -> StateKind.RECOVERY
        t.isArmed && t.rlMode == 2 -> StateKind.ACTIVE
        t.isArmed && t.rlMode == 1 -> StateKind.SOFT
        t.isArmed -> StateKind.ARMED
        else -> StateKind.LOCKED
    }
    val (stateLabel, stateDotColor, stateTextColor) = when (stateKind) {
        StateKind.LOCKED -> Triple("LOCKED", p.ink3, p.ink2)
        StateKind.ARMED -> Triple("ARMED", p.amber, p.amberInk)
        StateKind.SOFT -> Triple("SOFT", p.mint, p.mintInk)
        StateKind.ACTIVE -> Triple("ACTIVE", p.mint, p.mintInk)
        StateKind.RECOVERY -> Triple("RECOV", p.amber, p.amberInk)
        StateKind.FAULT -> Triple("FAULT", p.danger, p.danger)
    }

    val barHeight = if (compact) 50.dp else 56.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surface)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(linkDotColor)
                    )
                    Text(
                        text = linkLabel,
                        color = if (state.linkConnected) p.ink else p.ink3,
                        style = Mc02TextStyles.metricCompact.copy(fontSize = 11.5.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Box(
                    modifier = Modifier
                        .width(hairline)
                        .height(14.dp)
                        .background(p.matrixLine)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (stateKind != StateKind.LOCKED) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(stateDotColor)
                        )
                    }
                    Text(
                        text = stateLabel,
                        color = stateTextColor,
                        style = Mc02TextStyles.metricCompact.copy(fontSize = 11.sp, letterSpacing = 0.5.sp),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            PadLaunchCell(onClick = onOpenVirtualPad)

            EmergencyStopKey(
                onClick = onEmergencyStop,
                compact = compact,
                modifier = Modifier
                    .widthIn(min = 72.dp)
                    .height(if (compact) 36.dp else 40.dp)
            )
        }

        HeartbeatTickStrip(
            rxCount = state.rxTelemetryCount,
            isLive = state.linkConnected,
            isStale = state.isTelemetryStale
        )

        if (t.rlFault != 0) {
            FaultStrip(
                faultCode = t.rlFault,
                faultMessage = BridgeProtocol.rlFaultName(t.rlFault)
            )
        }

        if (state.ackBannerVisible && state.lastAckBanner.isNotBlank()) {
            AckStrip(
                success = state.lastAckSuccess,
                timestamp = state.lastAckTimestamp,
                message = state.lastAckBanner,
                onDismiss = onDismissAck
            )
        }
    }
}

@Composable
private fun PadLaunchCell(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .heightIn(min = 40.dp)
            .background(p.surface)
            .border(1.dp, p.matrixLine)
            .semantics { contentDescription = "虚拟手柄 PAD" }
            .clickable(role = Role.Button) {
                Mc02Haptics.tap(context, view, haptics)
                onClick()
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "手柄",
            color = p.ink,
            style = Mc02TextStyles.labelUi.copy(fontSize = 12.5.sp),
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Authoritative solid vermilion E-STOP button with crisp white ink and 1-tap 3-burst dispatch.
 */
@Composable
fun EmergencyStopKey(
    onClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    var flashActive by remember { mutableStateOf(false) }

    LaunchedEffect(flashActive) {
        if (flashActive) {
            delay(120L)
            flashActive = false
        }
    }

    Box(
        modifier = modifier
            .background(if (flashActive) p.ink else p.danger)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "紧急停机（三连发）"
            ) {
                // Safety first: dispatch 3-burst E-STOP immediately before UI feedback
                onClick()
                flashActive = true
                Mc02Haptics.danger(context, view, haptics)
            }
            .semantics { contentDescription = "急停 E-STOP" }
            .padding(horizontal = if (compact) 12.dp else 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "急停",
            color = if (flashActive) p.surface else Color.White,
            style = Mc02TextStyles.keyLabel.copy(
                fontSize = if (compact) 13.sp else 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun FaultStrip(
    faultCode: Int,
    faultMessage: String
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .background(p.danger)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(Color.White)
            )
            Text(
                text = "FAULT #$faultCode",
                color = Color.White,
                style = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = faultMessage,
                color = Color.White,
                style = Mc02TextStyles.bodyUi.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}

@Composable
private fun AckStrip(
    success: Boolean,
    timestamp: String,
    message: String,
    onDismiss: () -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val badgeFill = if (success) p.mint else p.amber
    val badgeInk = if (badgeFill.luminance() > 0.18f) Color.Black else Color.White

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 42.dp)
                .background(p.surfaceRaised)
                .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusBlock(
                text = if (success) "OK" else "WARN",
                fillColor = badgeFill,
                textColor = badgeInk
            )
            if (timestamp.isNotBlank()) {
                Text(
                    text = timestamp,
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = message,
                color = p.ink,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 12.sp, lineHeight = 16.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(44.dp, 40.dp)
                    .clickable(role = Role.Button, onClick = {
                        Mc02Haptics.tap(context, view, haptics)
                        onDismiss()
                    })
                    .semantics { contentDescription = "关闭提示" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "关闭提示",
                    tint = p.ink2,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}
