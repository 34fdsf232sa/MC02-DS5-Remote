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
import androidx.compose.ui.draw.clip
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
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.SafetyTopBarUiState
import kotlinx.coroutines.delay

/**
 * UI v4 ORBIT TERMINAL × LOSEVA.PRO instrument top bar:
 * - Left: solid circle brand anchor `●MC02` + wireframe globe micro-icon + link Hz + active profile/state.
 * - Right: inverted capsule `手柄` button + high-contrast chamfered vermilion `急停` E-STOP (1-tap 3-burst).
 * - Preserves leaf-level [SafetyTopBarUiState] 50 Hz decoupling.
 */
@Composable
fun SafetyTopBar(
    state: SafetyTopBarUiState,
    onEmergencyStop: () -> Unit,
    onOpenVirtualPad: () -> Unit,
    onDismissAck: () -> Unit = {},
    onDismissDs5DropAlert: () -> Unit = {},
    compact: Boolean = false
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val hasFault = state.rlMode == 3 || state.rlFault != 0

    val linkKind = when {
        !state.linkConnected -> LinkKind.OFFLINE
        state.linkMode == LinkMode.WIFI_UDP -> LinkKind.UDP
        state.linkMode == LinkMode.BLE_GATT -> LinkKind.BLE
        state.linkMode == LinkMode.DEMO_SIM -> LinkKind.SIM
        else -> LinkKind.OFFLINE
    }
    val linkLabel = when {
        !state.linkConnected -> "OFFLINE"
        state.linkMode == LinkMode.WIFI_UDP -> if (state.isTelemetryStale) "UDP STALE" else "UDP ${state.telemetryHz}Hz"
        state.linkMode == LinkMode.BLE_GATT -> if (state.isTelemetryStale) "BLE STALE" else "BLE ${state.telemetryHz}Hz"
        state.linkMode == LinkMode.DEMO_SIM -> "SIM ${state.telemetryHz}Hz"
        else -> "OFFLINE"
    }

    val stateKind = when {
        hasFault -> StateKind.FAULT
        state.activeStandupPhase == StandupPhase.RECOVERY -> StateKind.RECOVERY
        state.isArmed && state.rlMode == 2 -> StateKind.ACTIVE
        state.isArmed && state.rlMode == 1 -> StateKind.SOFT
        state.isArmed -> StateKind.ARMED
        else -> StateKind.LOCKED
    }
    val stateTone = when (stateKind) {
        StateKind.FAULT -> OrbitStripTone.DANGER
        StateKind.ARMED, StateKind.RECOVERY -> OrbitStripTone.AMBER
        StateKind.SOFT, StateKind.ACTIVE -> OrbitStripTone.MINT
        StateKind.LOCKED -> if (state.linkConnected) OrbitStripTone.MINT else OrbitStripTone.OFFLINE
    }
    val stateShort = when (stateKind) {
        StateKind.LOCKED -> state.activeProfileCode
        StateKind.ARMED -> "ARM"
        StateKind.SOFT -> "SOFT"
        StateKind.ACTIVE -> "RL"
        StateKind.RECOVERY -> "REC"
        StateKind.FAULT -> "FLT"
    }

    val barHeight = if (compact) 50.dp else 58.dp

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
                .padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // Pin 1 brand anchor: ●MC02
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    OrbitCircleAnchor(
                        size = 10.dp,
                        color = if (hasFault) p.danger else if (state.linkConnected) p.spot else p.ink
                    )
                    Text(
                        text = "MC02",
                        color = p.ink,
                        style = Mc02TextStyles.metricCompact.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.6.sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Box(
                    modifier = Modifier
                        .width(hairline)
                        .height(16.dp)
                        .background(p.matrixLine)
                )

                WireframeGlobeMicroIcon(
                    linkKind = linkKind,
                    stale = state.isTelemetryStale,
                    size = 17.dp
                )

                Text(
                    text = linkLabel,
                    color = if (state.linkConnected) p.ink else p.ink3,
                    style = Mc02TextStyles.metricCompact.copy(fontSize = 10.5.sp),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )

                VerticalStatusStripBadge(
                    label = stateShort,
                    tone = stateTone
                )
            }

            PadLaunchCell(onClick = onOpenVirtualPad)

            EmergencyStopKey(
                onClick = onEmergencyStop,
                compact = compact,
                modifier = Modifier
                    .widthIn(min = 74.dp)
                    .height(if (compact) 36.dp else 40.dp)
            )
        }

        HeartbeatTickStrip(
            rxCount = state.heartbeatPulseTick.toLong(),
            isLive = state.linkConnected,
            isStale = state.isTelemetryStale
        )

        if (state.ds5BtDroppedAlert) {
            Ds5CriticalAlertStrip(
                tag = "BT DROP",
                message = BridgeProtocol.DS5_BT_DROPPED_BANNER,
                onDismiss = onDismissDs5DropAlert
            )
        }

        if (state.ds5LowBattery) {
            // Non-dismissible red alert while DS5 is connected at critically low battery (<=15%, raw 1..38)
            Ds5CriticalAlertStrip(
                tag = "LOW BAT",
                message = BridgeProtocol.formatDs5LowBatteryBanner(state.ds5BatteryRaw),
                onDismiss = null
            )
        }

        if (state.rlFault != 0) {
            FaultStrip(
                faultCode = state.rlFault,
                faultMessage = BridgeProtocol.rlFaultName(state.rlFault)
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
            .heightIn(min = 38.dp)
            .clip(Mc02ShapeTokens.PillActionShape)
            .background(p.surfaceRaised, Mc02ShapeTokens.PillActionShape)
            .border(1.dp, p.matrixStrong, Mc02ShapeTokens.PillActionShape)
            .semantics { contentDescription = "虚拟手柄 PAD" }
            .clickable(role = Role.Button) {
                Mc02Haptics.tap(context, view, haptics)
                onClick()
            }
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "手柄",
            color = p.ink,
            style = Mc02TextStyles.labelUi.copy(fontSize = 12.sp),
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
            .clip(Mc02ShapeTokens.ChamferBadgeShape)
            .background(if (flashActive) p.ink else p.danger, Mc02ShapeTokens.ChamferBadgeShape)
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
private fun Ds5CriticalAlertStrip(
    tag: String,
    message: String,
    onDismiss: (() -> Unit)?
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp)
                .background(p.danger)
                .padding(start = 14.dp, end = if (onDismiss == null) 14.dp else 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(Color.White)
            )
            Text(
                text = tag,
                color = Color.White,
                style = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Black),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = message,
                color = Color.White,
                style = Mc02TextStyles.bodyUi.copy(fontWeight = FontWeight.Bold, fontSize = 11.5.sp, lineHeight = 15.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onDismiss != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp, 34.dp)
                        .clickable(role = Role.Button, onClick = {
                            Mc02Haptics.tap(context, view, haptics)
                            onDismiss()
                        })
                        .semantics { contentDescription = "关闭 DS5 断连告警" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "关闭 DS5 断连告警",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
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
