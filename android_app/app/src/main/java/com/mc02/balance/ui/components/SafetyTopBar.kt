package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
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
 * Persistent MATRIX // VOID Safety & Live Telemetry TopBar.
 * - Portrait (`compact = false`): 8-column x 2-row 48.dp matrix (cols 1..6 telemetry, cols 7..8 96.dp ISO-13850 E-STOP).
 * - Landscape (`compact = true`): single 48.dp matrix row with right-pinned E-STOP clear of gesture edges.
 * - Bottom 4.dp [HeartbeatTickStrip] marches 1 tick unit per incoming frame and freezes if stale (>500 ms).
 */
@Composable
fun SafetyTopBar(
    state: BalanceUiState,
    onEmergencyStop: () -> Unit,
    onDismissAck: () -> Unit = {},
    compact: Boolean = false
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val hasFault = t.rlMode == 3 || t.rlFault != 0

    val linkKind = when {
        !state.linkConnected -> LinkKind.OFFLINE
        state.linkMode == LinkMode.WIFI_UDP -> LinkKind.UDP
        state.linkMode == LinkMode.BLE_GATT -> LinkKind.BLE
        state.linkMode == LinkMode.DEMO_SIM -> LinkKind.SIM
        else -> LinkKind.OFFLINE
    }

    val stateKind = when {
        hasFault -> StateKind.FAULT
        state.activeStandupPhase == StandupPhase.RECOVERY -> StateKind.RECOVERY
        t.isArmed && t.rlMode == 2 -> StateKind.ACTIVE
        t.isArmed && t.rlMode == 1 -> StateKind.SOFT
        t.isArmed -> StateKind.ARMED
        else -> StateKind.LOCKED
    }

    val uptimeSec = (t.uptimeMs / 1000L).coerceAtLeast(0L)
    val upHh = (uptimeSec / 3600L).coerceAtMost(99L)
    val upMm = (uptimeSec % 3600L) / 60L
    val upSs = uptimeSec % 60L
    val uptimeStr = "%02d:%02d:%02d".format(upHh, upMm, upSs)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surface)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        if (compact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(6f)
                        .fillMaxHeight()
                        .exposedMatrix(cols = 6, rows = 1, lineColor = p.matrixLine),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrandCell(
                        live = state.linkConnected,
                        stale = state.isTelemetryStale,
                        compact = true,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LinkStatusBlock(kind = linkKind, hz = state.telemetryHz, stale = state.isTelemetryStale)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MachineStateBlock(kind = stateKind)
                    }
                    LoopDwtCell(
                        loopHz = t.loopHz,
                        inferLastUs = t.inferLastUs,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    TorqueThermalCell(
                        torqueScalePct = t.torqueScalePct,
                        maxMotorTempC = t.maxMotorTempC,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    CounterCell(
                        rxCount = state.rxTelemetryCount,
                        uptimeStr = uptimeStr,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }

                Box(
                    modifier = Modifier
                        .size(width = 1.dp, height = 48.dp)
                        .background(p.matrixLine)
                )

                EmergencyStopKey(
                    onClick = onEmergencyStop,
                    compact = true,
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight()
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(6f)
                        .fillMaxHeight()
                        .exposedMatrix(cols = 3, rows = 2, lineColor = p.matrixLine)
                ) {
                    // Row 1: Brand | Link | Counter
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrandCell(
                            live = state.linkConnected,
                            stale = state.isTelemetryStale,
                            compact = false,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            LinkStatusBlock(kind = linkKind, hz = state.telemetryHz, stale = state.isTelemetryStale)
                        }
                        CounterCell(
                            rxCount = state.rxTelemetryCount,
                            uptimeStr = uptimeStr,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    // Row 2: State | Loop·DWT | Torque·Thermal
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            MachineStateBlock(kind = stateKind)
                        }
                        LoopDwtCell(
                            loopHz = t.loopHz,
                            inferLastUs = t.inferLastUs,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        TorqueThermalCell(
                            torqueScalePct = t.torqueScalePct,
                            maxMotorTempC = t.maxMotorTempC,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(width = 1.dp, height = 96.dp)
                        .background(p.matrixLine)
                )

                EmergencyStopKey(
                    onClick = onEmergencyStop,
                    compact = false,
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight()
                )
            }
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // 4.dp telemetry heartbeat tick strip
        HeartbeatTickStrip(
            rxCount = state.rxTelemetryCount,
            isLive = state.linkConnected,
            isStale = state.isTelemetryStale
        )

        // Conditional Fault Strip (36.dp red fill, black ink)
        if (t.rlFault != 0) {
            FaultStrip(
                faultCode = t.rlFault,
                faultMessage = BridgeProtocol.rlFaultName(t.rlFault)
            )
        }

        // Conditional Dismissible ACK Strip (44.dp knockout fill)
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
private fun BrandCell(
    live: Boolean,
    stale: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val beaconColor = if (live && !stale) p.mint else p.ink3

    Column(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            PixelAsterisk(size = 11.dp, color = beaconColor)
            Text(
                text = "MC02",
                color = p.ink,
                style = Mc02TextStyles.metricCompact.copy(fontSize = 12.sp, letterSpacing = 0.8.sp),
                maxLines = 1,
                softWrap = false
            )
        }
        if (!compact) {
            Text(
                text = "轮腿调参台",
                color = p.ink2,
                style = Mc02TextStyles.labelUi.copy(fontSize = 10.5.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun CounterCell(
    rxCount: Long,
    uptimeStr: String,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "RX %06d".format(rxCount.coerceAtMost(999999L)),
            color = p.ink,
            style = Mc02TextStyles.metricCompact.copy(fontSize = 10.5.sp),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = "UP $uptimeStr",
            color = p.ink3,
            style = Mc02TextStyles.microLabel.copy(fontSize = 9.5.sp, letterSpacing = 0.2.sp),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun LoopDwtCell(
    loopHz: Int,
    inferLastUs: Int,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "LOOP %3dHz".format(loopHz.coerceIn(0, 999)),
            color = if (loopHz >= 450) p.mintInk else p.amberInk,
            style = Mc02TextStyles.metricCompact.copy(fontSize = 10.5.sp),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = "DWT %4dµs".format(inferLastUs.coerceIn(0, 9999)),
            color = p.ink2,
            style = Mc02TextStyles.microLabel.copy(fontSize = 10.sp, letterSpacing = 0.2.sp),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun TorqueThermalCell(
    torqueScalePct: Int,
    maxMotorTempC: Int,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val tempCritical = maxMotorTempC >= 70
    val tempWarn = maxMotorTempC >= 55

    Column(
        modifier = modifier
            .background(if (tempCritical) p.danger else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "TQ %3d%%".format(torqueScalePct.coerceIn(0, 100)),
            color = when {
                tempCritical -> Color.Black
                torqueScalePct <= 40 -> p.amberInk
                else -> p.ink
            },
            style = Mc02TextStyles.metricCompact.copy(fontSize = 10.5.sp),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = "%2d°C".format(maxMotorTempC.coerceIn(0, 199)),
            color = when {
                tempCritical -> Color.Black
                tempWarn -> p.amberInk
                else -> p.ink2
            },
            style = Mc02TextStyles.metricCompact.copy(fontSize = 10.5.sp),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

/**
 * Sole circular element in the entire app (ISO-13850 E-STOP):
 * Square yellow plate (`estopPlate`) + circular red actuator (`danger`) + 1-tap 3-burst dispatch.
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

    BoxWithConstraints(
        modifier = modifier
            .background(if (flashActive) Color.White else p.estopPlate)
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
            .semantics { contentDescription = "急停 E-STOP" },
        contentAlignment = Alignment.Center
    ) {
        if (compact) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(horizontal = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(p.danger),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "STOP",
                        color = Color.White,
                        style = Mc02TextStyles.microLabel.copy(
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.2.sp
                        ),
                        maxLines = 1
                    )
                }
                Text(
                    text = "急停",
                    color = Color.Black,
                    style = Mc02TextStyles.titlePanel.copy(fontWeight = FontWeight.ExtraBold),
                    maxLines = 1
                )
            }
        } else {
            val circleDiameter = (min(maxWidth, maxHeight) * 0.72f).coerceIn(56.dp, 72.dp)
            Box(
                modifier = Modifier
                    .size(circleDiameter)
                    .clip(CircleShape)
                    .background(p.danger),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = "急停",
                        color = Color.White,
                        style = Mc02TextStyles.titlePanel.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = "E-STOP",
                        color = Color.White,
                        style = Mc02TextStyles.microLabel.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun FaultStrip(
    faultCode: Int,
    faultMessage: String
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
                .height(36.dp)
                .background(p.danger)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(Color.Black)
            )
            Text(
                text = "FAULT #$faultCode",
                color = Color.Black,
                style = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = faultMessage,
                color = Color.Black,
                style = Mc02TextStyles.bodyUi.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(thickness = hairline, color = p.matrixStrong)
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
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(p.knockout)
                .padding(start = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusBlock(
                text = if (success) "OK" else "WARN",
                fillColor = if (success) p.mint else p.amber,
                textColor = Color.Black
            )
            if (timestamp.isNotBlank()) {
                Text(
                    text = timestamp,
                    color = p.onKnockout.copy(alpha = 0.7f),
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = message,
                color = p.onKnockout,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 12.sp, lineHeight = 15.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(48.dp, 44.dp)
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
                    tint = p.onKnockout,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}
