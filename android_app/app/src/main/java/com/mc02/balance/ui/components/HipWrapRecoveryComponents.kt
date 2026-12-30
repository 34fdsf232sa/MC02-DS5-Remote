package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.HipWrapDetection
import com.mc02.balance.viewmodel.estimateHipOffsetsMrad
import com.mc02.balance.viewmodel.previewManualHipTurnAdjust
import java.util.Locale

/**
 * Uncluttered inline recovery prompt for Xiaomi 9:1 single-turn (+/-2*pi/9 = +/-40 deg)
 * power-cycle wrap. Renders nothing when no wrap is detected and no recovery feedback exists.
 * Captures an immutable snapshot of [detection] when opening the 1-step confirm dialog so
 * 50 Hz telemetry updates can never flicker or dismiss the confirmation modal.
 */
@Composable
fun HipWrapRecoveryCard(
    detection: HipWrapDetection?,
    recoveryPending: Boolean,
    recoveryMessage: String,
    recoverySucceeded: Boolean,
    enabled: Boolean,
    onOledSurface: Boolean = false,
    onConfirmRecover: (HipWrapDetection) -> Unit,
    modifier: Modifier = Modifier
) {
    if (detection == null && recoveryMessage.isBlank()) return

    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    var confirmSnapshot by remember { mutableStateOf<HipWrapDetection?>(null) }

    val cardBg = when {
        detection != null -> if (onOledSurface) Color(0xFF211808) else p.surfaceRaised
        recoverySucceeded -> if (onOledSurface) Color(0xFF0A1A13) else p.passSurface
        else -> if (onOledSurface) Color(0xFF1A1416) else p.surfaceRaised
    }
    val borderColor = when {
        detection != null -> p.amber
        recoverySucceeded -> p.spot.copy(alpha = 0.72f)
        else -> p.danger.copy(alpha = 0.72f)
    }
    val titleInk = if (onOledSurface) Color(0xFFF5F7FA) else p.ink
    val subInk = if (onOledSurface) Color(0xFFC5CCD8) else p.ink2

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Mc02ShapeTokens.KeyChipShape)
            .background(cardBg, Mc02ShapeTokens.KeyChipShape)
            .border(1.dp, borderColor, Mc02ShapeTokens.KeyChipShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (detection != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    OrbitCircleAnchor(size = 7.dp, color = p.amber)
                    Text(
                        text = detection.summaryText,
                        color = titleInk,
                        style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
                    )
                }
                StatusBlock(
                    text = "±40° 跳圈",
                    fillColor = p.amber,
                    textColor = Color.Black,
                    showDot = false
                )
            }
            Text(
                text = detection.detailText,
                color = subInk,
                style = Mc02TextStyles.codeTag
            )
            PrimaryKey(
                text = if (recoveryPending) "正在读取零偏并写入 Flash..." else "一键修正跳圈 [0x02→0x07]",
                ledColor = p.amber,
                enabled = enabled && !recoveryPending,
                onClick = { confirmSnapshot = detection },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (recoveryMessage.isNotBlank()) {
            Text(
                text = recoveryMessage,
                color = when {
                    recoveryPending -> p.amber
                    recoverySucceeded -> if (onOledSurface) p.spot else p.mintInk
                    else -> p.danger
                },
                style = Mc02TextStyles.codeTag
            )
        }
    }

    val snap = confirmSnapshot
    if (snap != null) {
        Dialog(
            onDismissRequest = { confirmSnapshot = null },
            properties = DialogProperties(usePlatformDefaultWidth = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .border(1.dp, p.amber)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "确认单髋跳圈恢复 [0x02→0x07]",
                        color = p.ink,
                        style = Mc02TextStyles.titlePanel
                    )
                    StatusBlock(
                        text = "不给电机上力",
                        fillColor = p.spot,
                        textColor = p.spotInk,
                        showDot = false
                    )
                }
                InterlockStrip(
                    title = "仅在未动车且物理姿态与对侧腿对称时使用",
                    detail = "若机器人物理腿位已不对称或发生碰撞偏移，请勿盲目加减整圈，应放平车身后执行 0x14 小腿垂直标定。"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.surfaceRaised)
                        .border(hairline, p.matrixLine)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    snap.fixes.forEach { fix ->
                        Text(
                            text = "%s: %+.3f -> %+.3f rad (%s · 对侧 %s %+.3f)".format(
                                Locale.ROOT,
                                fix.hipName,
                                fix.currentQRad,
                                fix.correctedQRad,
                                fix.turnLabel,
                                fix.mirrorHipName,
                                fix.mirrorQRad
                            ),
                            color = p.ink,
                            style = Mc02TextStyles.codeTag
                        )
                        Text(
                            text = "   零偏补偿 %+d mrad (约 %d -> %d mrad，执行时先经 0x02 读实测值)".format(
                                Locale.ROOT,
                                fix.deltaOffsetMrad,
                                fix.estimatedOldOffsetMrad,
                                fix.estimatedNewOffsetMrad
                            ),
                            color = p.ink2,
                            style = Mc02TextStyles.codeTag
                        )
                    }
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                    Text(
                        text = "修正后髋差 L%+.2f / R%+.2f rad · 写入 Sector 7 Flash 并保持 P4 档位".format(
                            Locale.ROOT,
                            snap.correctedDiffL,
                            snap.correctedDiffR
                        ),
                        color = p.spotText,
                        style = Mc02TextStyles.codeTag
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SecondaryKey(
                        text = "取消",
                        onClick = { confirmSnapshot = null },
                        minHeight = 42.dp,
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryKey(
                        text = "确认写入 Flash",
                        ledColor = p.spot,
                        enabled = enabled && !recoveryPending,
                        onClick = {
                            confirmSnapshot = null
                            onConfirmRecover(snap)
                        },
                        modifier = Modifier.weight(1.3f)
                    )
                }
            }
        }
    }
}

/**
 * Disarmed-only manual per-hip "-1 圈 (-40°)" / "+1 圈 (+40°)" fine-tune tool with live preview
 * of resulting q_hip, pair_diff, and estimated mrad offset before firing 0x02 -> 0x07.
 */
@Composable
fun ManualHipTurnAdjustCard(
    state: BalanceUiState,
    viewModel: BalanceViewModel,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val disarmed = state.isDisarmedForFloorZero
    val busy = state.hipWrapRecoveryPending
    val hipShortNames = arrayOf("LF", "LR", "RF", "RR")

    var pendingAction by remember { mutableStateOf<Pair<Int, Int>?>(null) } // (hipIdx, deltaQTurns)

    val offsetsMrad = remember(t.qHipRad, t.pHipRawRad, state.hipOffsetsMrad) {
        estimateHipOffsetsMrad(t.qHipRad, t.pHipRawRad, state.hipOffsetsMrad)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(hairline, p.matrixLine)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "小米 9:1 单髋 ±1 圈 (±40° / ±698 mrad) 微调",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi
                )
                Text(
                    text = if (state.hipOffsetsMrad != null) {
                        "已同步 0x02 零偏: [${state.hipOffsetsMrad.joinToString(", ")}] mrad"
                    } else {
                        "估算零偏: [${offsetsMrad.joinToString(", ")}] mrad（写入前自动 0x02 读实测值）"
                    },
                    color = p.ink3,
                    style = Mc02TextStyles.codeTag
                )
            }
            SecondaryKey(
                text = "读 0x02",
                enabled = state.linkConnected && !busy,
                onClick = viewModel::queryHipOffsetsPing,
                minHeight = 32.dp
            )
        }

        for (i in 0..3) {
            val qVal = t.qHipRad.getOrElse(i) { 0f }
            val offVal = offsetsMrad[i]
            val selectedNeg = pendingAction == (i to -1)
            val selectedPos = pendingAction == (i to +1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(modifier = Modifier.weight(1.1f)) {
                    Text(
                        text = "%s  %+.3f rad".format(Locale.ROOT, hipShortNames[i], qVal),
                        color = p.ink,
                        style = Mc02TextStyles.codeTag.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "off %+d mrad".format(Locale.ROOT, offVal),
                        color = p.ink3,
                        style = Mc02TextStyles.codeTag
                    )
                }
                SegmentedKeyChip(
                    label = "-1 圈 (-40°)",
                    selected = selectedNeg,
                    onClick = { if (disarmed && !busy) pendingAction = i to -1 },
                    minHeight = 34.dp,
                    modifier = Modifier.weight(1f)
                )
                SegmentedKeyChip(
                    label = "+1 圈 (+40°)",
                    selected = selectedPos,
                    onClick = { if (disarmed && !busy) pendingAction = i to +1 },
                    minHeight = 34.dp,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        val action = pendingAction
        if (action != null) {
            val (hipIdx, deltaTurns) = action
            val preview = previewManualHipTurnAdjust(
                qHipRad = t.qHipRad,
                pHipRawRad = t.pHipRawRad,
                knownOffsetsMrad = state.hipOffsetsMrad,
                hipIdx = hipIdx,
                deltaQTurns = deltaTurns
            )
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .border(1.dp, if (preview.offsetInBounds) p.amber else p.danger)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "预览 ${preview.hipName} (${if (deltaTurns < 0) "-1 圈 / -40°" else "+1 圈 / +40°"})",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "q_${preview.hipName}: %+.3f -> %+.3f rad · 同侧髋差 %+.2f -> %+.2f rad".format(
                        Locale.ROOT,
                        preview.currentQRad,
                        preview.correctedQRad,
                        preview.currentDiffRad,
                        preview.correctedDiffRad
                    ),
                    color = if (preview.withinFlatLimits) p.spotText else p.amberInk,
                    style = Mc02TextStyles.codeTag
                )
                Text(
                    text = "零偏变动 %+d mrad (%d -> %d mrad) · ${if (preview.withinFlatLimits) "满足平地限位" else "仍超出平地限位，请核对"}".format(
                        Locale.ROOT,
                        preview.deltaOffsetMrad,
                        preview.estimatedOldOffsetMrad,
                        preview.estimatedNewOffsetMrad
                    ),
                    color = if (preview.offsetInBounds) p.ink2 else p.danger,
                    style = Mc02TextStyles.codeTag
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SecondaryKey(
                        text = "取消",
                        onClick = { pendingAction = null },
                        minHeight = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryKey(
                        text = "确认写入 [0x02→0x07]",
                        ledColor = p.spot,
                        enabled = disarmed && !busy && preview.offsetInBounds,
                        onClick = {
                            pendingAction = null
                            viewModel.adjustSingleHipByTurns(hipIdx, deltaTurns)
                        },
                        modifier = Modifier.weight(1.4f)
                    )
                }
            }
        }

        if (state.hipWrapRecoveryMessage.isNotBlank()) {
            Text(
                text = state.hipWrapRecoveryMessage,
                color = when {
                    busy -> p.amberInk
                    state.hipWrapRecoverySucceeded -> p.mintInk
                    else -> p.danger
                },
                style = Mc02TextStyles.codeTag
            )
        }
        if (!disarmed) {
            Text(
                text = "仅失能静止态可写入 0x07 四髋零偏。",
                color = p.ink3,
                style = Mc02TextStyles.codeTag
            )
        }
    }
}
