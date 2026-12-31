package com.mc02.balance.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.StandupMode
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.ui.canvas.DwtBudgetGauge
import com.mc02.balance.ui.components.BidirectionalGauge
import com.mc02.balance.ui.components.ChamferStageContainer
import com.mc02.balance.ui.components.ChecklistRow
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.FaderCapHalfWidth
import com.mc02.balance.ui.components.HairlineFader
import com.mc02.balance.ui.components.HardwareOledCard
import com.mc02.balance.ui.components.HipWrapRecoveryCard
import com.mc02.balance.ui.components.HoldToConfirmKey
import com.mc02.balance.ui.components.InterlockStrip
import com.mc02.balance.ui.components.LaunchDurationPresetRow
import com.mc02.balance.ui.components.ManualHipTurnAdjustCard
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.MicroAccentKind
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PixelDotHeading
import com.mc02.balance.ui.components.PressInvertIndication
import com.mc02.balance.ui.components.ProfileSelectorMatrix
import com.mc02.balance.ui.components.PrimaryKey
import com.mc02.balance.ui.components.ScaleTickLabels
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.SegmentedMatrixBar
import com.mc02.balance.ui.components.Stage0PoseStatusBanner
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.VERTICAL_SHIN_REF_HIPS_RAD
import com.mc02.balance.ui.components.VerticalShinSchematic
import com.mc02.balance.ui.components.Wave2OperatingNoticesBlock
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.HipCompEntry
import com.mc02.balance.viewmodel.NavUiState
import com.mc02.balance.viewmodel.RlSubSheet
import com.mc02.balance.viewmodel.detectHipPowerCycleWrap
import com.mc02.balance.viewmodel.evaluateTeleopOneTapReadiness
import com.mc02.balance.viewmodel.resolveEffectiveProfileLimits
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Consolidated Swiss/Braun Policy & Standup console:
 * Preserves v3.3.0's calm 4-block structure while adding compact P0..P5 [0x18] selection,
 * zero-recomposition Level-2 sheets (driven by 0-Hz NavUiState), read-only 0x1F hip-comp status,
 * and concise Wave 2 operating notices ("使用须知") cleanly at the bottom.
 */
@Composable
fun RlConsoleScreen(
    state: BalanceUiState,
    nav: NavUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val fresh = state.hasFreshTelemetry

    var teleopExpanded by rememberSaveable { mutableStateOf(false) }
    var stage0OptsExpanded by rememberSaveable { mutableStateOf(false) }
    var wheelTuneExpanded by rememberSaveable { mutableStateOf(false) }
    var torqueSliderPct by remember { mutableFloatStateOf(t.torqueScalePct.toFloat()) }
    var vxLimit by remember { mutableFloatStateOf(state.teleopMaxVx) }
    var wzLimit by remember { mutableFloatStateOf(state.teleopMaxWz) }
    var dzLimit by remember { mutableFloatStateOf(state.teleopMaxDz) }
    var preRampMs by remember { mutableFloatStateOf(state.preCrouchCfg.rampMs.toFloat()) }
    var preMaxTauNm by remember { mutableFloatStateOf(state.preCrouchCfg.maxTauCNm / 100f) }
    var preFfPct by remember { mutableFloatStateOf(state.preCrouchCfg.ffScalePct.toFloat()) }
    var preTimeoutMs by remember { mutableFloatStateOf(state.preCrouchCfg.timeoutMs.toFloat()) }
    var wtGainPct by remember { mutableFloatStateOf(state.wheelTuneCfg.wheelGainPct.toFloat()) }
    var wtDqwPct by remember { mutableFloatStateOf(state.wheelTuneCfg.dqwObsScalePct.toFloat()) }
    var wtFirPct by remember { mutableFloatStateOf(state.wheelTuneCfg.firAlphaPct.toFloat()) }
    var wtPitchDeg by remember { mutableFloatStateOf(state.wheelTuneCfg.pitchBiasCdeg / 100f) }

    LaunchedEffect(t.torqueScalePct) {
        torqueSliderPct = t.torqueScalePct.toFloat()
    }
    LaunchedEffect(state.teleopMaxVx, state.teleopMaxWz, state.teleopMaxDz) {
        vxLimit = state.teleopMaxVx
        wzLimit = state.teleopMaxWz
        dzLimit = state.teleopMaxDz
    }
    LaunchedEffect(state.preCrouchCfg.rampMs, state.preCrouchCfg.maxTauCNm, state.preCrouchCfg.ffScalePct, state.preCrouchCfg.timeoutMs) {
        preRampMs = state.preCrouchCfg.rampMs.toFloat()
        preMaxTauNm = state.preCrouchCfg.maxTauCNm / 100f
        preFfPct = state.preCrouchCfg.ffScalePct.toFloat()
        preTimeoutMs = state.preCrouchCfg.timeoutMs.toFloat()
    }
    LaunchedEffect(
        state.wheelTuneCfg.wheelGainPct,
        state.wheelTuneCfg.dqwObsScalePct,
        state.wheelTuneCfg.firAlphaPct,
        state.wheelTuneCfg.pitchBiasCdeg
    ) {
        wtGainPct = state.wheelTuneCfg.wheelGainPct.toFloat()
        wtDqwPct = state.wheelTuneCfg.dqwObsScalePct.toFloat()
        wtFirPct = state.wheelTuneCfg.firAlphaPct.toFloat()
        wtPitchDeg = state.wheelTuneCfg.pitchBiasCdeg / 100f
    }

    val torqueUiPct = torqueSliderPct.roundToInt()
    val torqueUnsynced = abs(torqueUiPct - t.torqueScalePct) > 1
    val teleopDirty = abs(vxLimit - state.teleopMaxVx) > 0.01f ||
        abs(wzLimit - state.teleopMaxWz) > 0.01f ||
        abs(dzLimit - state.teleopMaxDz) > 0.001f

    val activeMode = state.activeStandupMode
    val activeProfile = state.selectedGroundProfile
    val liveProfileLimits = state.liveProfileLimits[activeProfile.index]
    val effectiveLimits = resolveEffectiveProfileLimits(activeProfile, liveProfileLimits)
    val stage0Effective = state.preCrouchCfg.isEffectiveEnabled(activeProfile)
    val wrapDetection = remember(state.linkConnected, fresh, t, state.hipOffsetsMrad) {
        detectHipPowerCycleWrap(
            linkConnected = state.linkConnected,
            fresh = fresh,
            t = t,
            knownOffsetsMrad = state.hipOffsetsMrad
        )
    }
    val teleopReadiness = remember(
        activeProfile, state.linkConnected, fresh, t, state.bridgeStatus.isBtConnected,
        state.bridgeStatus.ds5Battery, state.preCrouchCfg.enabledOverride, liveProfileLimits, wrapDetection
    ) {
        evaluateTeleopOneTapReadiness(
            profile = activeProfile,
            linkConnected = state.linkConnected,
            fresh = fresh,
            t = t,
            bridgeBtConnected = state.bridgeStatus.isBtConnected,
            stage0EnabledOverride = state.preCrouchCfg.enabledOverride,
            liveLimits = liveProfileLimits,
            wrapDetection = wrapDetection,
            bridgeBatteryRaw = state.bridgeStatus.ds5Battery
        )
    }
    val readiness = teleopReadiness.launchReadiness
    val poseEval = readiness.poseEval

    val maxTiltDeg = max(abs(t.rollDeg), abs(t.pitchDeg))
    val onlineCount = listOf(
        t.isImuOnline,
        t.isHipMotorOnline(0),
        t.isHipMotorOnline(1),
        t.isHipMotorOnline(2),
        t.isHipMotorOnline(3),
        t.isWheelMotorOnline(0),
        t.isWheelMotorOnline(1)
    ).count { it }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ModuleIndexBand(
            index = "05",
            title = "策略与遥控",
            tag = activeMode.label,
            microAccent = MicroAccentKind.RADAR_CHECKER
        )

        // Block 1: First-class 1-tap unlimited DS5 teleop CTA [0x0C], clearly separated from secondary 8s timed test [0x0D]
        ChamferStageContainer(
            watermarkText = when {
                t.isArmed && t.isHwEnabled -> "DRIVE"
                t.isArmed -> "TELEOP"
                else -> state.selectedGroundProfile.code.uppercase()
            },
            contentPadding = 14.dp,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "DS5 无限时长遥控主控",
                        color = p.ink,
                        style = Mc02TextStyles.titlePanel
                    )
                    StatusBlock(
                        text = when {
                            t.isArmed && t.isHwEnabled -> "遥控行驶中"
                            t.isArmed -> "遥控待命"
                            teleopReadiness.canEnterTeleop -> "一键就绪"
                            else -> "待就绪"
                        },
                        fillColor = when {
                            t.isArmed -> p.spot
                            teleopReadiness.canEnterTeleop -> p.spot
                            else -> p.surfaceRaised
                        },
                        textColor = if (t.isArmed || teleopReadiness.canEnterTeleop) p.spotInk else p.ink2,
                        borderColor = if (!t.isArmed && !teleopReadiness.canEnterTeleop) p.matrixLine else null,
                        showDot = t.isArmed
                    )
                }

                if (state.ds5BtDroppedAlert) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.danger)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = BridgeProtocol.DS5_BT_DROPPED_BANNER,
                            color = Color.White,
                            style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
                        )
                        SecondaryKey(
                            text = "已知晓，关闭断连提醒",
                            onClick = viewModel::dismissDs5BtDropAlert,
                            minHeight = 34.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (t.isArmed) {
                    val activeLiveBanner = teleopReadiness.liveBanner ?: BridgeProtocol.TELEOP_STANDBY_BANNER
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (t.isHwEnabled) p.passSurface else p.surfaceRaised)
                            .border(1.dp, p.spot)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = activeLiveBanner,
                            color = p.ink,
                            style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "当前限幅 0x0B · VX %.2f m/s · WZ %.2f rad/s · DZ ±%.0f cm".format(
                                Locale.ROOT, state.teleopMaxVx, state.teleopMaxWz, state.teleopMaxDz * 100f
                            ),
                            color = p.spotText,
                            style = Mc02TextStyles.codeTag
                        )
                    }
                    DangerKey(
                        text = "退出遥控 / 急停 [0x0C=0]",
                        sublabel = if (t.isHwEnabled) "行驶中 · 点击立即卸力退出" else "待命中 · 点击立即退出锁定",
                        onClick = viewModel::exitTeleopMode,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    if (teleopReadiness.ds5Prompt != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(p.surfaceRaised)
                                .border(1.dp, p.amber)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "⚠ ${teleopReadiness.ds5Prompt}（不阻塞待命，解锁后轻点 L1 起身）",
                                color = p.amberInk,
                                style = Mc02TextStyles.codeTag
                            )
                        }
                    }

                    if (teleopReadiness.historicalFaultHint != null) {
                        Text(
                            text = teleopReadiness.historicalFaultHint,
                            color = p.mintInk,
                            style = Mc02TextStyles.codeTag
                        )
                    }

                    val showEstopLatchCallout = state.estopLatchedHint ||
                        t.rlFault == BridgeProtocol.RL_FAULT_EMERGENCY_STOP
                    if (showEstopLatchCallout) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(p.surfaceRaised)
                                .border(1.dp, p.amber)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "⚠ ${BridgeProtocol.TELEOP_ESTOP_LATCH_HINT}",
                                color = p.amberInk,
                                style = Mc02TextStyles.codeTag
                            )
                            SecondaryKey(
                                text = "解除急停 [0x0C=0]",
                                sublabel = "清除 floor_estop_ 锁存，恢复 DS5 L1 起身",
                                accent = p.amber,
                                enabled = state.linkConnected,
                                onClick = viewModel::clearEstopLatch,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (teleopReadiness.ds5LowBatteryPrompt != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(p.surfaceRaised)
                                .border(1.5.dp, p.danger)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = teleopReadiness.ds5LowBatteryPrompt,
                                color = p.danger,
                                style = Mc02TextStyles.codeTag.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }

                    PrimaryKey(
                        text = if (state.teleopEnterPending) "正在同步限幅并进入遥控..." else "一键进入遥控模式 [0x0C]",
                        ledColor = p.spot,
                        enabled = state.linkConnected && teleopReadiness.canEnterTeleop && !state.teleopEnterPending,
                        onClick = { viewModel.enterTeleopModeOneTap(vxLimit, wzLimit, dzLimit) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = if (teleopReadiness.canEnterTeleop) {
                            "无限时长 · 自动同步 0x0B (VX %.2f / WZ %.2f / DZ %.2f) → 0x0C=1 · 轻点 L1 起身，再点 L1 或按 ○ 0ms 急停".format(
                                Locale.ROOT,
                                BridgeProtocol.clampTeleopVx(vxLimit),
                                BridgeProtocol.clampTeleopWz(wzLimit),
                                BridgeProtocol.clampTeleopDz(dzLimit)
                            )
                        } else {
                            teleopReadiness.blockingReason ?: "等待链路与传感器就绪"
                        },
                        color = if (teleopReadiness.canEnterTeleop) p.ink2 else p.amberInk,
                        style = Mc02TextStyles.codeTag
                    )
                }

                if (state.teleopEnterMessage.isNotBlank() && !t.isArmed) {
                    Text(
                        text = state.teleopEnterMessage,
                        color = if (state.teleopEnterIsError) p.danger else p.spotText,
                        style = Mc02TextStyles.codeTag
                    )
                }

                if (state.ds5BtDroppedAlert) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.danger)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = BridgeProtocol.DS5_BT_DROPPED_BANNER,
                            color = Color.White,
                            style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
                        )
                        SecondaryKey(
                            text = "已知晓，关闭断连提醒",
                            onClick = viewModel::dismissDs5BtDropAlert,
                            minHeight = 34.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (t.isArmed) {
                    SecondaryKey(
                        text = "打开起身准备与标定引导",
                        sublabel = "0x14 垂直标定 · 0x03 IMU · 核验",
                        onClick = viewModel::openStandupGuide,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SecondaryKey(
                            text = "起身与标定引导",
                            sublabel = "0x14 · 0x03 · 核验",
                            onClick = viewModel::openStandupGuide,
                            modifier = Modifier.weight(1.25f)
                        )
                        SecondaryKey(
                            text = "解除急停 [0x0C=0]",
                            sublabel = "清急停锁存 / 锁定",
                            accent = if (state.estopLatchedHint || t.rlFault == BridgeProtocol.RL_FAULT_EMERGENCY_STOP) p.amber else null,
                            enabled = state.linkConnected,
                            onClick = viewModel::clearEstopLatch,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        val hairlinePx = with(LocalDensity.current) { hairline.toPx() }

        // Block 2A: Pin 2 Dithered OLED Policy Card + Stage-0 3-state pose + P0..P5 [0x18] + Secondary Timed Test [0x0D]
        val runSec = nav.launchDurationSec
        val torqueFrac = ((if (fresh) t.torqueScalePct else activeProfile.torqueScalePct) / 100f).coerceIn(0f, 1f)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HardwareOledCard(
                dotTitle = "POLICY",
                leftMeta = activeProfile.fullTitle,
                rightMeta = "H%.1f/W%.2f NM · %.0f°/%.0f°".format(
                    Locale.ROOT,
                    effectiveLimits.hipCapNm,
                    effectiveLimits.wheelCapNm,
                    effectiveLimits.startTiltDeg,
                    effectiveLimits.runTiltDeg
                ),
                accentColor = if (state.confirmedProfileIdx == activeProfile.index) p.spot else p.amber,
                badgeText = if (effectiveLimits.syncedFromFirmware) "LIVE" else if (stage0Effective) "STAGE-0" else activeProfile.routeShortLabel,
                showDitherBackdrop = true
            ) {
                SegmentedMatrixBar(
                    fraction = torqueFrac,
                    columns = 28,
                    rows = 3,
                    activeColor = Color.White,
                    warnFraction = 1.05f,
                    dangerFraction = 1.1f,
                    onOledSurface = true,
                    barHeight = 16.dp
                )

                // Prominent 3-state Stage-0 Auto-PreCrouch pose badge directly beside P0..P5
                Stage0PoseStatusBanner(
                    poseEval = poseEval,
                    batteryVoltageV = state.liveBatteryVoltageV,
                    onOledSurface = true
                )

                if (readiness.historicalFaultHint != null) {
                    Text(
                        text = readiness.historicalFaultHint,
                        color = p.spot,
                        style = Mc02TextStyles.codeTag
                    )
                }

                // Auto-detected Xiaomi 9:1 single-turn (+/-40 deg) power-cycle wrap inline recovery prompt
                HipWrapRecoveryCard(
                    detection = wrapDetection,
                    recoveryPending = state.hipWrapRecoveryPending,
                    recoveryMessage = state.hipWrapRecoveryMessage,
                    recoverySucceeded = state.hipWrapRecoverySucceeded,
                    enabled = state.isDisarmedForFloorZero,
                    onOledSurface = true,
                    onConfirmRecover = viewModel::applyDetectedHipWrap
                )

                ProfileSelectorMatrix(
                    selected = activeProfile,
                    confirmedIdx = state.confirmedProfileIdx,
                    liveLimits = liveProfileLimits,
                    enabled = !state.linkConnected || state.isDisarmedForFloorZero,
                    onSelect = { viewModel.setSafeProfile(it.index) }
                )

                // Launch duration presets (6s / 8s / 10s) right alongside P0..P5 and 0x0D
                LaunchDurationPresetRow(
                    selectedSec = runSec,
                    onSelectSec = viewModel::selectLaunchDurationSec,
                    onOledSurface = true
                )

                if (state.activeSafeProfileAck.isNotEmpty()) {
                    Text(
                        text = state.activeSafeProfileAck,
                        color = p.spot,
                        style = Mc02TextStyles.codeTag
                    )
                }

                HoldToConfirmKey(
                    text = "${runSec}s 定时平地起身测试 [0x0D] · ${activeProfile.code.uppercase()}",
                    sublabel = "次级定时测试 · 静置 ≥2s 后长按 1.2s · ${if (stage0Effective) "平地自动进蹲 -> RL" else "严格限位直起"}",
                    durationMs = 1200,
                    fillColor = p.amber,
                    fillInkColor = Color.Black,
                    enabled = state.linkConnected && !t.isArmed,
                    onConfirm = { viewModel.startTetheredTimedRun(runSec * 1000) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Block 2A+: Stage-0 Auto-PreCrouch runtime options [0x1A] (with graceful fallback on pre-0x1A firmware)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val preCfg = state.preCrouchCfg
            val preSummary = when (preCfg.supported) {
                true -> "%s · %dms · %.1fNm · FF%d%%".format(
                    Locale.ROOT,
                    if (stage0Effective) "ON" else "OFF",
                    preCfg.rampMs,
                    preCfg.maxTauCNm / 100f,
                    preCfg.ffScalePct
                )
                false -> "固件默认"
                null -> if (stage0Effective) "默认开启 · 可查 0x1A" else "P1 默认关闭"
            }
            AccordionToggleHeader(
                title = "Stage-0 自动进蹲姿选项 [0x1A]",
                expanded = stage0OptsExpanded,
                trailing = preSummary,
                borderColor = if (preCfg.supported == true && !stage0Effective) p.amber else null,
                onToggle = { stage0OptsExpanded = !stage0OptsExpanded }
            )
            if (stage0OptsExpanded) {
                Text(
                    text = preCfg.statusMessage,
                    color = if (preCfg.supported == true) p.spotText else p.ink2,
                    style = Mc02TextStyles.codeTag
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SecondaryKey(
                        text = "查询 [0x1A]",
                        enabled = state.linkConnected,
                        onClick = viewModel::queryPreCrouchConfig,
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryKey(
                        text = "关闭 Stage-0",
                        accent = p.amber,
                        enabled = state.linkConnected && state.isDisarmedForFloorZero && preCfg.supported != false,
                        onClick = viewModel::disablePreCrouch,
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryKey(
                        text = "开启默认",
                        accent = p.spot,
                        enabled = state.linkConnected && state.isDisarmedForFloorZero && preCfg.supported != false,
                        onClick = { viewModel.enablePreCrouch() },
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (preCfg.supported != false) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surfaceRaised)
                            .border(hairline, p.matrixLine)
                    ) {
                        TeleopLimitStrip(
                            paramCode = "RAMP_MS",
                            label = "预蹲收拢斜坡时长",
                            rangeTag = "500 —— 2500 ms",
                            formattedValue = "${preRampMs.roundToInt()} ms",
                            value = preRampMs,
                            appliedValue = preCfg.rampMs.toFloat(),
                            range = 500f..2500f,
                            scaleLabels = listOf("500", "1000", "1500", "2000", "2500"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { preRampMs = it }
                        )
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        TeleopLimitStrip(
                            paramCode = "MAX_TAU",
                            label = "预蹲单髋力矩上限",
                            rangeTag = "6.0 —— 18.0 Nm",
                            formattedValue = "%.1f Nm".format(Locale.ROOT, preMaxTauNm),
                            value = preMaxTauNm,
                            appliedValue = preCfg.maxTauCNm / 100f,
                            range = 6.0f..18.0f,
                            scaleLabels = listOf("6", "9", "12", "15", "18"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { preMaxTauNm = it }
                        )
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        TeleopLimitStrip(
                            paramCode = "FF_SCALE",
                            label = "重力前馈比例",
                            rangeTag = "0 —— 100 %",
                            formattedValue = "${preFfPct.roundToInt()} %",
                            value = preFfPct,
                            appliedValue = preCfg.ffScalePct.toFloat(),
                            range = 0f..100f,
                            scaleLabels = listOf("0%", "25%", "35%", "70%", "100%"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { preFfPct = it }
                        )
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        TeleopLimitStrip(
                            paramCode = "TIMEOUT",
                            label = "预蹲超时门限",
                            rangeTag = "1500 —— 4000 ms",
                            formattedValue = "${preTimeoutMs.roundToInt()} ms",
                            value = preTimeoutMs,
                            appliedValue = preCfg.timeoutMs.toFloat(),
                            range = 1500f..4000f,
                            scaleLabels = listOf("1.5s", "2.5s", "3.2s", "4.0s"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { preTimeoutMs = it }
                        )
                    }
                    PrimaryKey(
                        text = "下发启用 Stage-0 参数 [0x1A op=2]",
                        ledColor = p.spot,
                        enabled = state.linkConnected && state.isDisarmedForFloorZero,
                        onClick = {
                            viewModel.enablePreCrouch(
                                rampMs = preRampMs.roundToInt(),
                                maxTauCNm = (preMaxTauNm * 100f).roundToInt(),
                                ffScalePct = preFfPct.roundToInt(),
                                timeoutMs = preTimeoutMs.roundToInt()
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    text = "平地入口：|q|<1.30 rad · 髋差 (-1.28,+1.06) · 倾角 ≤35°；关闭或 P1 切回严格 |q|<0.80 rad",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel
                )
            }
        }

        // Block 2A++: Live Wheel & Rock-Damping Tuning [0x1B] (Run 18+ / Run 19A, graceful fallback)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val wt = state.wheelTuneCfg
            val wtSummary = when (wt.supported) {
                true -> "G%d%% · DQW%d%% · FIR%d%% · %+.2f°".format(
                    Locale.ROOT, wt.wheelGainPct, wt.dqwObsScalePct, wt.firAlphaPct, wt.pitchBiasCdeg / 100f
                )
                false -> "固件内置"
                null -> "v4.1 默认 · 可查 0x1B"
            }
            AccordionToggleHeader(
                title = "轮控与抗晃在线调参 [0x1B]",
                expanded = wheelTuneExpanded,
                trailing = wtSummary,
                borderColor = if (wt.modifiedFromDefault) p.amber else null,
                onToggle = { wheelTuneExpanded = !wheelTuneExpanded }
            )
            if (wheelTuneExpanded) {
                Text(
                    text = wt.statusMessage,
                    color = if (wt.supported == true) p.spotText else p.ink2,
                    style = Mc02TextStyles.codeTag
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SecondaryKey(
                        text = "查询 [0x1B]",
                        enabled = state.linkConnected,
                        onClick = viewModel::queryWheelTuneConfig,
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryKey(
                        text = "恢复默认 [op=1]",
                        accent = p.amber,
                        enabled = state.linkConnected && state.isDisarmedForFloorZero && wt.supported != false,
                        onClick = viewModel::resetWheelTuneConfig,
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (wt.supported != false) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surfaceRaised)
                            .border(hairline, p.matrixLine)
                    ) {
                        TeleopLimitStrip(
                            paramCode = "WHEEL_GAIN",
                            label = "轮速前馈增益补偿",
                            rangeTag = "0 —— 50 % (v4.1 默认: 0%)",
                            formattedValue = "${wtGainPct.roundToInt()} %",
                            value = wtGainPct,
                            appliedValue = wt.wheelGainPct.toFloat(),
                            range = 0f..50f,
                            scaleLabels = listOf("0%", "15%", "25%", "35%", "50%"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { wtGainPct = it }
                        )
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        TeleopLimitStrip(
                            paramCode = "DQW_OBS",
                            label = "轮速观测阻尼缩放",
                            rangeTag = "50 —— 100 % (v4.1 默认: 100%)",
                            formattedValue = "${wtDqwPct.roundToInt()} %",
                            value = wtDqwPct,
                            appliedValue = wt.dqwObsScalePct.toFloat(),
                            range = 50f..100f,
                            scaleLabels = listOf("50%", "70%", "85%", "90%", "100%"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { wtDqwPct = it }
                        )
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        TeleopLimitStrip(
                            paramCode = "FIR_ALPHA",
                            label = "2-Tap 轮控 FIR 权重",
                            rangeTag = "50 —— 100 % (v4.1 默认: 100%)",
                            formattedValue = "${wtFirPct.roundToInt()} %",
                            value = wtFirPct,
                            appliedValue = wt.firAlphaPct.toFloat(),
                            range = 50f..100f,
                            scaleLabels = listOf("50%", "65%", "80%", "100%"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { wtFirPct = it }
                        )
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        TeleopLimitStrip(
                            paramCode = "PITCH_BIAS",
                            label = "控制俯仰零偏",
                            rangeTag = "-3.00 —— +3.00° (v4.1 默认: 0.00°)",
                            formattedValue = "%+.2f°".format(Locale.ROOT, wtPitchDeg),
                            value = wtPitchDeg,
                            appliedValue = wt.pitchBiasCdeg / 100f,
                            range = -3.0f..3.0f,
                            scaleLabels = listOf("-3°", "-1.5°", "0°", "+1.5°", "+3°"),
                            labelColor = p.ink,
                            faderAccent = p.spot,
                            onChange = { wtPitchDeg = it }
                        )
                    }
                    PrimaryKey(
                        text = "下发轮控调参 [0x1B op=2]",
                        ledColor = p.spot,
                        enabled = state.linkConnected && state.isDisarmedForFloorZero,
                        onClick = {
                            viewModel.applyWheelTuneConfig(
                                wheelGainPct = wtGainPct.roundToInt(),
                                dqwObsScalePct = wtDqwPct.roundToInt(),
                                firAlphaPct = wtFirPct.roundToInt(),
                                pitchBiasCdeg = (wtPitchDeg * 100f).roundToInt()
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    text = "0x1B 失能态下发，保留当前安全档位护栏；老固件自动优雅降级",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel
                )
            }
        }

        // Block 2B: Safe teleop limits (0x0B preserves active_profile_idx_ == 2 & 0x17)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AccordionToggleHeader(
                title = "遥控限幅 [0x0B]",
                expanded = teleopExpanded,
                trailing = "VX %.2f · WZ %.2f · DZ %.3f".format(state.teleopMaxVx, state.teleopMaxWz, state.teleopMaxDz),
                borderColor = if (teleopDirty) p.amber else null,
                onToggle = { teleopExpanded = !teleopExpanded }
            )
            if (teleopExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.surfaceRaised)
                        .border(hairline, p.matrixLine)
                ) {
                    TeleopLimitStrip(
                        paramCode = "MAX_VX",
                        label = "满杆前进线速度 (硬上限 1.20)",
                        rangeTag = "0.10 —— 1.20 m/s (推荐 0.70)",
                        formattedValue = "%.2f m/s".format(Locale.ROOT, vxLimit),
                        value = vxLimit.coerceIn(BridgeProtocol.TELEOP_MIN_VX, BridgeProtocol.TELEOP_MAX_VX_CAP),
                        appliedValue = state.teleopMaxVx,
                        range = BridgeProtocol.TELEOP_MIN_VX..BridgeProtocol.TELEOP_MAX_VX_CAP,
                        scaleLabels = listOf("0.10", "0.40", "0.70", "1.00", "1.20"),
                        labelColor = p.ink,
                        faderAccent = p.ink,
                        onChange = { vxLimit = BridgeProtocol.clampTeleopVx(it) }
                    )
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                    TeleopLimitStrip(
                        paramCode = "MAX_WZ",
                        label = "满杆偏航角速度 (硬上限 2.50)",
                        rangeTag = "0.20 —— 2.50 rad/s (推荐 1.20)",
                        formattedValue = "%.2f rad/s".format(Locale.ROOT, wzLimit),
                        value = wzLimit.coerceIn(BridgeProtocol.TELEOP_MIN_WZ, BridgeProtocol.TELEOP_MAX_WZ_CAP),
                        appliedValue = state.teleopMaxWz,
                        range = BridgeProtocol.TELEOP_MIN_WZ..BridgeProtocol.TELEOP_MAX_WZ_CAP,
                        scaleLabels = listOf("0.20", "0.80", "1.20", "1.80", "2.50"),
                        labelColor = p.ink,
                        faderAccent = p.ink,
                        onChange = { wzLimit = BridgeProtocol.clampTeleopWz(it) }
                    )
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                    TeleopLimitStrip(
                        paramCode = "MAX_DZ",
                        label = "L2/R2 主动升降幅度 (硬上限 0.05)",
                        rangeTag = "0.000 —— 0.050 m (推荐 0.050)",
                        formattedValue = "%.3f m".format(Locale.ROOT, dzLimit),
                        value = dzLimit.coerceIn(BridgeProtocol.TELEOP_MIN_DZ, BridgeProtocol.TELEOP_MAX_DZ_CAP),
                        appliedValue = state.teleopMaxDz,
                        range = BridgeProtocol.TELEOP_MIN_DZ..BridgeProtocol.TELEOP_MAX_DZ_CAP,
                        scaleLabels = listOf("0.00", "0.01", "0.02", "0.03", "0.04", "0.05"),
                        labelColor = p.ink,
                        faderAccent = p.ink,
                        onChange = { dzLimit = BridgeProtocol.clampTeleopDz(it) }
                    )
                }
                PrimaryKey(
                    text = if (teleopDirty) "下发 DS5 遥控限幅 [0x0B] · 待同步" else "下发 DS5 遥控限幅 [0x0B]",
                    ledColor = if (teleopDirty) p.amber else null,
                    onClick = { viewModel.applyTeleopLimits(vxLimit, wzLimit, dzLimit) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "0x0B 不破坏当前 P4/P0..P5 档位护栏；一键进遥控时会自动同步安全限幅",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel
                )
            }
        }

        // Block 3: At-a-Glance Health Strip (4 metrics)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = false, strokePx = hairlinePx)
        ) {
            MatrixCell(
                label = "内环",
                value = if (fresh) "${t.loopHz}Hz" else "--",
                valueColor = when {
                    !fresh -> p.ink3
                    t.loopHz in 490..510 -> p.ink
                    else -> p.amberInk
                },
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "倾角",
                value = if (fresh) "%.1f°".format(maxTiltDeg) else "--",
                valueColor = when {
                    !fresh -> p.ink3
                    maxTiltDeg < 14f -> p.ink
                    maxTiltDeg < 30f -> p.amberInk
                    else -> p.danger
                },
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "最高温",
                value = if (fresh) "${t.maxMotorTempC}°C" else "--",
                valueColor = when {
                    !fresh -> p.ink3
                    t.maxMotorTempC < 50 -> p.ink
                    t.maxMotorTempC < 70 -> p.amberInk
                    else -> p.danger
                },
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "节点",
                value = if (fresh) "$onlineCount/7" else "--",
                valueColor = when {
                    !fresh -> p.ink3
                    onlineCount == 7 -> p.mintInk
                    else -> p.amberInk
                },
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
        }

        // Block 4: 2 consolidated Level-2 sheet entries
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
        ) {
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            RlDisclosureRow(
                title = "标定、试运行与台架覆盖",
                subtitle = "0x14 垂直标定 · 0x0D 定时运行 · 高危台架覆盖 0x0F/0x0A",
                onClick = { viewModel.openRlSubSheet(RlSubSheet.TUNING) }
            )
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            RlDisclosureRow(
                title = "诊断、过筛守卫与总线",
                subtitle = "0x13/0x16 髋诊断 · 0x1F 补偿 · 0x15 清错 · 0x0E DWT",
                onClick = { viewModel.openRlSubSheet(RlSubSheet.DIAGNOSTICS) }
            )
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
        }

        // Block 5: Bottom Wave 2 operating notices ("使用须知")
        Wave2OperatingNoticesBlock(modifier = Modifier.padding(horizontal = 12.dp))

        Spacer(modifier = Modifier.height(16.dp))
    }

    // ---- Level-2 Consolidated Modal Sheets (0-Hz NavUiState driven) ----
    when (nav.rlSubSheet) {
        RlSubSheet.NONE -> Unit

        RlSubSheet.TUNING -> {
            RlSubSheetDialog(
                title = "标定、试运行与台架覆盖",
                tag = "0x14 // 0x0D // BENCH 0x0F·0x0A",
                onDismiss = viewModel::closeRlSubSheet
            ) {
                VerticalCalibrationPanel(
                    state = state,
                    viewModel = viewModel,
                    onOpenStandupGuide = {
                        viewModel.closeRlSubSheet()
                        viewModel.openStandupGuide(initialStep = 1)
                    }
                )
                TimedRunPanel(
                    activeProfile = activeProfile,
                    onStartTimedRun = { durationMs -> viewModel.startTetheredTimedRun(durationMs) }
                )
                BenchOverrideAccordion(
                    state = state,
                    torqueSliderPct = torqueSliderPct,
                    torqueUiPct = torqueUiPct,
                    torqueUnsynced = torqueUnsynced,
                    onTorqueSliderChange = { torqueSliderPct = it },
                    onApplyTorqueScale = { pct ->
                        torqueSliderPct = pct.toFloat()
                        viewModel.applyTorqueScale(pct)
                    },
                    viewModel = viewModel
                )
                BuzzerConfigAccordion(state = state, viewModel = viewModel)
            }
        }

        RlSubSheet.DIAGNOSTICS -> {
            RlSubSheetDialog(
                title = "诊断、过筛守卫与总线",
                tag = "0x13..0x16 // 0x1F // ROUND 1 // 0x0E",
                onDismiss = viewModel::closeRlSubSheet
            ) {
                HipAndCanDiagnosticsPanel(state = state, viewModel = viewModel, columns = 2)
                Round1AndLivePolicyPanel(state = state, columns = 2)
                DwtBenchmarkPanel(state = state, viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun RlDisclosureRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val p = Mc02Theme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, color = p.ink, style = Mc02TextStyles.titlePanel)
            Text(
                subtitle,
                color = p.ink3,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text("›", color = p.ink2, style = Mc02TextStyles.titleModule)
    }
}

@Composable
private fun RlSubSheetDialog(
    title: String,
    tag: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(p.bg)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .heightIn(min = 54.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        title,
                        color = p.ink,
                        style = Mc02TextStyles.titleModule,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        tag,
                        color = p.ink3,
                        style = Mc02TextStyles.microLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "关闭",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                content()
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun AccordionToggleHeader(
    title: String,
    expanded: Boolean,
    trailing: String? = null,
    borderColor: Color? = null,
    onToggle: () -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Mc02Dimens.MinTouch)
            .background(p.surfaceRaised)
            .border(hairline, borderColor ?: p.matrixLine)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.ink),
                role = Role.Button,
                onClick = onToggle
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$title [${if (expanded) "收起" else "展开"}]",
            color = p.ink,
            style = Mc02TextStyles.labelUi,
            modifier = Modifier.weight(1f)
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                color = borderColor ?: p.ink3,
                style = Mc02TextStyles.microLabel,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

// =============================================================================
// Level-2 Sheet 1: TUNING (0x14 + 0x0D + collapsed bench override 0x0F/0x0A)
// =============================================================================

@Composable
private fun VerticalCalibrationPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel,
    onOpenStandupGuide: () -> Unit
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val freshHips = state.hasFreshTelemetry && t.areHipsOnline

    Panel(
        index = 1,
        title = "小腿垂直标定",
        tag = "0x14 // RAM + FLASH",
        subtitle = "保持底盘完全失能、松开 L1。在硬质水平地面正放车身，让机腹导轮和两个主轮同时贴地，用直角尺将左右膝轴到轮轴连线对齐垂线。"
    ) {
        Text(
            "模型参考角约为前髋 +0.724 rad、后髋 +1.188 rad。写入后执行 RAM + Flash Sector 7 持久化（断电保留），旧固件仅写 RAM。",
            color = p.ink2,
            style = Mc02TextStyles.bodyUi
        )

        VerticalShinSchematic(
            telemetry = t,
            hasFreshTelemetry = state.hasFreshTelemetry,
            leftLegPose = state.leftLegPose,
            rightLegPose = state.rightLegPose
        )

        SecondaryKey(
            text = "垂直标定预览",
            enabled = state.isDisarmedForFloorZero && !state.measuredZeroPending,
            onClick = { viewModel.verticalHipCalibration(false) },
            modifier = Modifier.fillMaxWidth()
        )
        HoldToConfirmKey(
            text = "垂直标定写入零偏",
            sublabel = "保持垂直姿态，长按提交",
            durationMs = 1200,
            enabled = state.isDisarmedForFloorZero && !state.measuredZeroPending,
            onConfirm = { viewModel.verticalHipCalibration(true) },
            modifier = Modifier.fillMaxWidth()
        )
        if (state.measuredZeroMessage.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(1.dp, if (state.measuredZeroSucceeded) p.mint else p.amber)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(state.measuredZeroMessage, color = p.ink, style = Mc02TextStyles.bodyUi)
            }
        }
        if (state.measuredZeroSucceeded) {
            val foldL = if (freshHips) 0.325f - (t.qHipRad[0] - t.qHipRad[1]) / 2f else Float.NaN
            val foldR = if (freshHips) 0.325f - (t.qHipRad[2] - t.qHipRad[3]) / 2f else Float.NaN
            val foldReady = freshHips && foldL in 0.45f..0.86f && foldR in 0.45f..0.86f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(1.dp, if (foldReady) p.mint else p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (freshHips) {
                        String.format(
                            Locale.ROOT,
                            "平地 Stage-0 可直接起立（|q|<1.30）；手动蹲姿窗口 [0.45, 0.84] · 当前 L %.2f / R %.2f",
                            foldL, foldR
                        )
                    } else {
                        "标定完成后 P0/P2–P5 可直接由平地 Stage-0 自动进蹲起立，仅 P1 需手动收腿"
                    },
                    color = if (foldReady) p.mintInk else p.spotText,
                    style = Mc02TextStyles.bodyUi
                )
                PrimaryKey(
                    text = "打开起身准备与核验引导",
                    ledColor = p.spot,
                    onClick = onOpenStandupGuide,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun TimedRunPanel(
    activeProfile: com.mc02.balance.protocol.GroundSafeProfile,
    onStartTimedRun: (Int) -> Unit
) {
    val p = Mc02Theme.palette
    var selectedTimedSec by rememberSaveable { mutableIntStateOf((activeProfile.durationMs / 1000).coerceIn(6, 10)) }
    val isShortBench = selectedTimedSec <= 4

    Panel(
        index = 2,
        title = "平地 / 点动定时起立",
        tag = "0x0D TIMED RUN",
        subtitle = "当前档位：${activeProfile.fullTitle}。上力前保持底盘静置 ≥2 秒让 Mahony 收敛陀螺零偏。"
    ) {
        Text("运行时长预设 [0x0D]", color = p.ink3, style = Mc02TextStyles.microLabel)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                2 to "2s 吊架点动",
                6 to "6s 短时起立",
                8 to "8s 标准起立",
                10 to "10s 长时起立"
            ).forEach { (sec, label) ->
                SegmentedKeyChip(
                    label = label,
                    selected = selectedTimedSec == sec,
                    onClick = { selectedTimedSec = sec },
                    minHeight = 42.dp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        HoldToConfirmKey(
            text = "启动 ${activeProfile.code.uppercase()} ${activeProfile.shortLabel} (${selectedTimedSec}s)",
            sublabel = "静置 ≥2s 后长按 1.2s · ${selectedTimedSec * 1000}ms · 0x0D",
            durationMs = 1200,
            fillColor = if (isShortBench) p.knockout else p.spot,
            fillInkColor = if (isShortBench) p.onKnockout else p.spotInk,
            onConfirm = { onStartTimedRun(selectedTimedSec * 1000) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun BenchOverrideAccordion(
    state: BalanceUiState,
    torqueSliderPct: Float,
    torqueUiPct: Int,
    torqueUnsynced: Boolean,
    onTorqueSliderChange: (Float) -> Unit,
    onApplyTorqueScale: (Int) -> Unit,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val activeMode = state.activeStandupMode
    var expanded by rememberSaveable { mutableStateOf(false) }

    Panel(
        index = 3,
        title = "高危台架覆盖",
        tag = "BENCH 0x0F // 0x0A",
        subtitle = "仅限吊架台架排障；修改会清除当前安全档位护栏。"
    ) {
        AccordionToggleHeader(
            title = "高危台架覆盖 · 会清除当前档位护栏",
            expanded = expanded,
            trailing = "BENCH ONLY",
            borderColor = if (expanded) p.amber else null,
            onToggle = { expanded = !expanded }
        )
        if (expanded) {
            InterlockStrip(
                title = "0x0A 台架缩放会重置车端为 custom",
                detail = "0x0F 会保留当前安全档位上限；0x0A 修改力矩增益后将重置档位为 custom，仅限吊架台架排障，恢复请重新下发 P0..P5 [0x18] 或重启。"
            )
            if (t.isArmed) {
                Text(
                    text = "当前处于 ARMED 解锁运行态，固件将拒绝 0x0F / 0x0A 下发。",
                    color = p.amberInk,
                    style = Mc02TextStyles.codeTag
                )
            }

            Text("无头起身路线覆盖 [0x0F]", color = p.ink3, style = Mc02TextStyles.microLabel)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SegmentedKeyChip(
                    label = "RL 一体 (P0/P2–P4)",
                    selected = activeMode == StandupMode.RL_UNIFIED_HEADLESS,
                    onClick = {
                        if (activeMode != StandupMode.RL_UNIFIED_HEADLESS) {
                            viewModel.applyStandupMode(
                                StandupMode.RL_UNIFIED_HEADLESS,
                                state.gimbalHoldEnabled
                            )
                        }
                    },
                    minHeight = 44.dp,
                    modifier = Modifier.weight(1f)
                )
                SegmentedKeyChip(
                    label = "LQR → RL (P5)",
                    selected = activeMode == StandupMode.LQR_HEADLESS,
                    onClick = {
                        if (activeMode != StandupMode.LQR_HEADLESS) {
                            viewModel.applyStandupMode(
                                StandupMode.LQR_HEADLESS,
                                state.gimbalHoldEnabled
                            )
                        }
                    },
                    minHeight = 44.dp,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(thickness = hairline, color = p.matrixLine)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("台架力矩增益 [0x0A]", color = p.ink, style = Mc02TextStyles.titlePanel)
                        Text(
                            text = if (torqueUnsynced) "MCU ${t.torqueScalePct}% · 待同步" else "MCU ${t.torqueScalePct}%",
                            color = if (torqueUnsynced) p.amberInk else p.ink3,
                            style = Mc02TextStyles.microLabel
                        )
                    }
                    Text(
                        text = "%3d%%".format(torqueUiPct),
                        color = p.ink,
                        style = Mc02TextStyles.telemetryHero
                    )
                }

                HairlineFader(
                    value = torqueSliderPct,
                    onValueChange = onTorqueSliderChange,
                    onValueChangeFinished = { onApplyTorqueScale(torqueSliderPct.roundToInt()) },
                    valueRange = 0f..100f,
                    accent = p.amber,
                    majorDivisions = 4,
                    referenceValue = t.torqueScalePct.toFloat(),
                    contentDescription = "台架力矩增益 ${torqueUiPct}%"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        35 to "35% 探针",
                        70 to "70% 保守",
                        100 to "100% 额定"
                    ).forEach { (pct, label) ->
                        SegmentedKeyChip(
                            label = label,
                            selected = abs(t.torqueScalePct - pct) <= 2,
                            onClick = { onApplyTorqueScale(pct) },
                            minHeight = 40.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BuzzerConfigAccordion(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    var expanded by rememberSaveable { mutableStateOf(false) }
    val statusLabel = when (state.buzzerMuted) {
        true -> "已静音"
        false -> "已开启"
        null -> "待查询"
    }
    val tierTag = if (state.buzzerTier > 0) "TIER ${state.buzzerTier}" else "TIM12"

    Panel(
        index = 4,
        title = "车端报错提示音",
        tag = "0x19 // $tierTag",
        subtitle = "仅在开机、0x17 预检、急停与故障停机边沿发声；运行态关闭中断确保零抖动。"
    ) {
        AccordionToggleHeader(
            title = "蜂鸣器静音与失能试音",
            expanded = expanded,
            trailing = statusLabel,
            onToggle = { expanded = !expanded }
        )
        if (expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SecondaryKey(
                    text = "查询",
                    enabled = state.linkConnected,
                    onClick = viewModel::queryBuzzerConfig,
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
                SecondaryKey(
                    text = "静音",
                    enabled = state.linkConnected,
                    onClick = { viewModel.setBuzzerMuted(true) },
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
                SecondaryKey(
                    text = "解除静音",
                    enabled = state.linkConnected,
                    onClick = { viewModel.setBuzzerMuted(false) },
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
            }
            SecondaryKey(
                text = "试音 #0 (失能限定)",
                sublabel = "0x19 op=3 · tone_id=0",
                enabled = state.isDisarmedForFloorZero,
                onClick = { viewModel.testBuzzerTone(0) },
                minHeight = 42.dp,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "当前状态：$statusLabel · tier=${if (state.buzzerTier > 0) state.buzzerTier else "--"}（RAM 静音，上电默认开启）",
                color = p.ink2,
                style = Mc02TextStyles.codeTag
            )
        }
    }
}

// =============================================================================
// Level-2 Sheet 2: DIAGNOSTICS (0x13/0x15/0x16 + Round1/6D + 0x0E DWT)
// =============================================================================

@Composable
private fun HipAndCanDiagnosticsPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel,
    columns: Int
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val floor = state.floorZero
    val connected = state.linkConnected
    val ready = connected && !floor.inFlight
    val success = floor.lastStatus == BridgeProtocol.ACK_OK
    val saved = success && floor.lastOp == BridgeProtocol.ZERO_FLOOR_OP_COMMIT
    val status = when {
        floor.inFlight -> "等待应答"
        floor.unknownOutcome -> "UNKNOWN"
        saved -> "0x00 已保存"
        success -> "0x00 OK"
        floor.lastStatus != null -> "0x%02X 拒绝".format(Locale.ROOT, floor.lastStatus)
        !connected -> "未连接"
        else -> "待操作"
    }
    val detail = if (floor.lastStatus == null) "—" else "0x%08X".format(Locale.ROOT, floor.lastDetailU32)
    val op = floor.lastOp?.let { " · op=$it" }.orEmpty()
    val diagEnabled = state.isDisarmedForFloorZero && !state.hipDiagPending
    var selectedDiagSubcode by rememberSaveable { mutableIntStateOf(0) }
    var selectedHipIndex by rememberSaveable { mutableIntStateOf(0) }
    var hipTurnToolExpanded by rememberSaveable { mutableStateOf(false) }
    var clearError0x15Expanded by rememberSaveable { mutableStateOf(false) }
    var legacy0x12Expanded by rememberSaveable { mutableStateOf(false) }
    val selectedHipHealthyOnline = state.hasFreshTelemetry &&
        state.telemetry.isHipMotorOnline(selectedHipIndex) &&
        (!state.hasTelemetryExt || state.telemetryExt.hipFaultState[selectedHipIndex] == 0)

    val diagMessageColor = when {
        state.hipDiagPending -> p.amberInk
        state.hipDiagMessage.contains("status=0 ") -> p.mintInk
        state.hipDiagMessage.contains("超时") || state.hipDiagMessage.contains("status=") -> p.amberInk
        else -> p.ink2
    }

    Panel(
        index = 1,
        title = "髋关节与 CAN 诊断",
        tag = "0x13 / 0x15 / 0x16"
    ) {
        // Compact 2-line CAN bus isolation summary
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = BridgeProtocol.FIRMWARE_SYNC_TAG,
                color = p.cobaltInk,
                style = Mc02TextStyles.codeTag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "FDCAN1: ${BridgeProtocol.BUS_FDCAN1_SUMMARY}  ·  FDCAN2: ${BridgeProtocol.BUS_FDCAN2_SUMMARY}",
                color = p.ink2,
                style = Mc02TextStyles.codeTag
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to "0 髋",
                8 to "8 CAN",
                35 to "35 心跳"
            ).forEach { (sub, label) ->
                SegmentedKeyChip(
                    label = label,
                    selected = selectedDiagSubcode == sub,
                    onClick = { selectedDiagSubcode = sub },
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecondaryKey(
                text = "0x13 读髋/CAN诊断",
                sublabel = "SUB=$selectedDiagSubcode · READ ONLY",
                enabled = diagEnabled,
                onClick = { viewModel.requestHipDiagnostic(selectedDiagSubcode) },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            SecondaryKey(
                text = "0x16 失能轮询 3s",
                sublabel = "MASK=0x0F · 50ms",
                enabled = diagEnabled,
                onClick = { viewModel.setIdleHipPollLease(mask = 0x0F, durationMs = 3000, intervalMs = 50) },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = state.hipDiagMessage.ifBlank { "> 等待失能态髋/CAN 诊断指令应答_" },
                color = if (state.hipDiagMessage.isBlank()) p.ink3 else diagMessageColor,
                style = Mc02TextStyles.codeTag
            )
        }

        // Live 0x1F hip compensation query + disarmed per-hip editor (Run 18+ RF={180,130,240,3000}, UI hard cap <= 30.0 Nm)
        var selectedCompHip by rememberSaveable { mutableIntStateOf(2) } // Default RF (idx=2)
        var editHipCompExpanded by rememberSaveable { mutableStateOf(false) }
        val activeCompEntry = state.hipCompEntries[selectedCompHip] ?: HipCompEntry.defaultFor(selectedCompHip)
        var compKp by remember(selectedCompHip) { mutableFloatStateOf(activeCompEntry.kpScalePct.toFloat()) }
        var compFf by remember(selectedCompHip) { mutableFloatStateOf(activeCompEntry.ffScalePct.toFloat()) }
        var compCoulNm by remember(selectedCompHip) { mutableFloatStateOf(activeCompEntry.coulombCNm / 100f) }
        var compMaxNm by remember(selectedCompHip) {
            mutableFloatStateOf((activeCompEntry.maxTauCNm.coerceAtMost(BridgeProtocol.HIP_COMP_MAX_TAU_UI_CAP_CNM)) / 100f)
        }
        LaunchedEffect(activeCompEntry) {
            compKp = activeCompEntry.kpScalePct.toFloat()
            compFf = activeCompEntry.ffScalePct.toFloat()
            compCoulNm = activeCompEntry.coulombCNm / 100f
            compMaxNm = (activeCompEntry.maxTauCNm.coerceAtMost(BridgeProtocol.HIP_COMP_MAX_TAU_UI_CAP_CNM)) / 100f
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("四髋补偿查询与调参 [0x1F]", color = p.ink2, style = Mc02TextStyles.microLabel)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SecondaryKey(
                        text = "读取 0x1F",
                        enabled = state.linkConnected,
                        onClick = viewModel::queryAllHipComp,
                        minHeight = 32.dp
                    )
                    SecondaryKey(
                        text = if (editHipCompExpanded) "收起" else "调参",
                        accent = p.spot,
                        enabled = state.linkConnected,
                        onClick = { editHipCompExpanded = !editHipCompExpanded },
                        minHeight = 32.dp
                    )
                }
            }
            if (state.hipCompReadouts.isEmpty()) {
                Text(
                    text = "Run 18 默认：RF={180%, 130%, 2.40Nm, 30.0Nm} · LF/LR/RR={100%, 100%, 0, 18.0Nm}",
                    color = p.ink3,
                    style = Mc02TextStyles.codeTag
                )
            } else {
                for (i in 0..3) {
                    val label = BridgeProtocol.HIP_NAMES[i].substringBefore(' ')
                    val line = state.hipCompReadouts[i] ?: "待应答"
                    Text(
                        text = "$label · $line",
                        color = if (i == 2) p.spotText else p.ink,
                        style = Mc02TextStyles.codeTag
                    )
                }
            }
            if (editHipCompExpanded) {
                HorizontalDivider(thickness = hairline, color = p.matrixLine)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "LF", 1 to "LR", 2 to "RF", 3 to "RR").forEach { (idx, lbl) ->
                        SegmentedKeyChip(
                            label = lbl,
                            selected = selectedCompHip == idx,
                            onClick = { selectedCompHip = idx },
                            minHeight = 34.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                TeleopLimitStrip(
                    paramCode = "KP_PCT",
                    label = "比例刚度缩放",
                    rangeTag = "50 —— 300 %",
                    formattedValue = "${compKp.roundToInt()} %",
                    value = compKp,
                    appliedValue = activeCompEntry.kpScalePct.toFloat(),
                    range = 50f..300f,
                    scaleLabels = listOf("50", "100", "180", "240", "300"),
                    labelColor = p.ink,
                    faderAccent = p.spot,
                    onChange = { compKp = it }
                )
                TeleopLimitStrip(
                    paramCode = "FF_PCT",
                    label = "前馈缩放",
                    rangeTag = "50 —— 300 %",
                    formattedValue = "${compFf.roundToInt()} %",
                    value = compFf,
                    appliedValue = activeCompEntry.ffScalePct.toFloat(),
                    range = 50f..300f,
                    scaleLabels = listOf("50", "100", "130", "200", "300"),
                    labelColor = p.ink,
                    faderAccent = p.spot,
                    onChange = { compFf = it }
                )
                TeleopLimitStrip(
                    paramCode = "COULOMB",
                    label = "库仑静摩擦补偿",
                    rangeTag = "0.00 —— 6.00 Nm",
                    formattedValue = "%.2f Nm".format(Locale.ROOT, compCoulNm),
                    value = compCoulNm,
                    appliedValue = activeCompEntry.coulombCNm / 100f,
                    range = 0f..6.0f,
                    scaleLabels = listOf("0", "1.5", "2.4", "4.0", "6.0"),
                    labelColor = p.ink,
                    faderAccent = p.spot,
                    onChange = { compCoulNm = it }
                )
                TeleopLimitStrip(
                    paramCode = "MAX_TAU",
                    label = "单髋输出硬上限 (UI ≤30.0 Nm)",
                    rangeTag = "0.0 —— 30.0 Nm",
                    formattedValue = "%.1f Nm".format(Locale.ROOT, compMaxNm),
                    value = compMaxNm,
                    appliedValue = (activeCompEntry.maxTauCNm.coerceAtMost(BridgeProtocol.HIP_COMP_MAX_TAU_UI_CAP_CNM)) / 100f,
                    range = 0f..30.0f,
                    scaleLabels = listOf("0", "10", "18", "24", "30"),
                    labelColor = p.ink,
                    faderAccent = p.amber,
                    onChange = { compMaxNm = it }
                )
                PrimaryKey(
                    text = "下发 ${BridgeProtocol.HIP_NAMES[selectedCompHip].substringBefore(' ')} 补偿 [0x1F · 失能限定]",
                    ledColor = p.spot,
                    enabled = state.isDisarmedForFloorZero,
                    onClick = {
                        viewModel.applyHipComp(
                            hipIndex = selectedCompHip,
                            kpScalePct = compKp.roundToInt(),
                            ffScalePct = compFf.roundToInt(),
                            coulombCNm = (compCoulNm * 100f).roundToInt(),
                            maxTauCNm = (compMaxNm * 100f).roundToInt().coerceAtMost(BridgeProtocol.HIP_COMP_MAX_TAU_UI_CAP_CNM)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // Disarmed manual +/-1-turn (+/-40 deg / +/-698 mrad) single-hip wrap fine-tune tool (0x02 -> 0x07)
        AccordionToggleHeader(
            title = "上电跳圈手动 ±1 圈微调 [0x02→0x07]",
            expanded = hipTurnToolExpanded,
            trailing = "±40° / 失能",
            borderColor = if (hipTurnToolExpanded) p.spot else null,
            onToggle = { hipTurnToolExpanded = !hipTurnToolExpanded }
        )
        if (hipTurnToolExpanded) {
            ManualHipTurnAdjustCard(state = state, viewModel = viewModel)
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // Guarded collapsed hazard accordion for 0x15 single-hip clear
        AccordionToggleHeader(
            title = "单髋清错 0x15 · 仅限离线/故障",
            expanded = clearError0x15Expanded,
            trailing = "HAZARD",
            borderColor = if (clearError0x15Expanded) p.amber else null,
            onToggle = { clearError0x15Expanded = !clearError0x15Expanded }
        )
        if (clearError0x15Expanded) {
            InterlockStrip(
                title = "严禁对在线正常小米髋发送 0x15 (MIT 0xFB)",
                detail = "12-18 实测证明在线发送会中断 1.5Hz 心跳并诱发 MIT+SETUP 交替掉线。仅在目标髋离线或报故障时启用。"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                arrayOf("LF", "LR", "RF", "RR").forEachIndexed { idx, hip ->
                    SegmentedKeyChip(
                        label = hip,
                        selected = selectedHipIndex == idx,
                        onClick = { selectedHipIndex = idx },
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            val selectedHipShort = BridgeProtocol.HIP_NAMES[selectedHipIndex].substringBefore(' ')
            HoldToConfirmKey(
                text = "0x15 清除单髋故障 ($selectedHipShort)",
                sublabel = if (selectedHipHealthyOnline) "该髋在线正常，已锁定防误触" else "长按 1.2s · 仅限离线或故障单髋",
                durationMs = 1200,
                fillColor = p.amber,
                fillInkColor = Color.Black,
                enabled = diagEnabled && !selectedHipHealthyOnline,
                onConfirm = { viewModel.clearHipMotorError(selectedHipIndex) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // Quiet collapsed accordion for legacy 0x12
        AccordionToggleHeader(
            title = "旧版 0x12 持久化诊断",
            expanded = legacy0x12Expanded,
            trailing = if (floor.unknownOutcome) "UNKNOWN" else status,
            borderColor = if (floor.unknownOutcome) p.amber else null,
            onToggle = { legacy0x12Expanded = !legacy0x12Expanded }
        )
        if (legacy0x12Expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "旧版 0x12 持久化诊断 · STM32H723xG_flash.ld 无 HZC1 扇区，持久化必被拒绝",
                    color = p.ink2,
                    style = Mc02TextStyles.bodyUi
                )
                if (floor.unknownOutcome) {
                    Text(
                        "OUTCOME UNKNOWN — 请点击 SHOW 查询",
                        color = p.amberInk,
                        style = Mc02TextStyles.labelUi,
                        modifier = Modifier.fillMaxWidth().border(1.dp, p.amber).padding(10.dp)
                    )
                }
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SecondaryKey(
                        text = "校验 CHECK (op=0)",
                        enabled = ready,
                        onClick = { viewModel.calibrateHipsOnFloor(BridgeProtocol.ZERO_FLOOR_OP_CHECK) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    SecondaryKey(
                        text = "读取记录 SHOW (op=2)",
                        enabled = ready,
                        accent = if (floor.unknownOutcome) p.amberInk else p.mintInk,
                        onClick = { viewModel.calibrateHipsOnFloor(BridgeProtocol.ZERO_FLOOR_OP_SHOW) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                HoldToConfirmKey(
                    text = "平地归零 CALIBRATE (op=1)",
                    sublabel = when {
                        floor.inFlight -> "等待车端应答"
                        !state.isDisarmedForFloorZero -> "等待失能遥测，松开 L1"
                        !state.canCommitFloorZero -> "先通过 CHECK"
                        else -> "保持标定姿态，按住 1 秒提交"
                    },
                    durationMs = 1000,
                    enabled = state.canCommitFloorZero,
                    onConfirm = { viewModel.calibrateHipsOnFloor(BridgeProtocol.ZERO_FLOOR_OP_COMMIT) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "STATUS $status$op   //   DETAIL $detail",
                    color = when {
                        success -> p.mintInk
                        floor.unknownOutcome || floor.lastStatus != null -> p.amberInk
                        else -> p.ink2
                    },
                    style = Mc02TextStyles.metricCompact
                )
                if (saved || (floor.unknownOutcome && floor.lastOp == BridgeProtocol.ZERO_FLOOR_OP_COMMIT)) {
                    FloorZeroRecoveryGuidance(state)
                }
                Column(
                    Modifier.fillMaxWidth().background(p.surfaceRaised)
                        .exposedMatrix(cols = columns, rows = 4 / columns, lineColor = p.matrixLine, drawOuterBorder = true)
                ) {
                    for (row in 0 until 4 / columns) {
                        Row(Modifier.fillMaxWidth()) {
                            for (col in 0 until columns) {
                                val i = row * columns + col
                                val mrad = floor.canonicalMrad[i]
                                MatrixCell(
                                    label = BridgeProtocol.HIP_NAMES[i].substringBefore(' '),
                                    value = if (success) "$mrad mrad" else "— mrad",
                                    unit = if (success) "%.3f rad".format(Locale.ROOT, mrad / 1000.0) else "— rad",
                                    valueColor = if (success) p.mintInk else p.ink3,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                if (floor.reasons.isNotEmpty()) {
                    val bits = remember(floor.lastDetailU32) {
                        (0..31).filter { floor.lastDetailU32 and (1L shl it) != 0L }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        floor.reasons.forEachIndexed { i, reason ->
                            val bit = bits[i]
                            val highlight = bit == 19 || bit == 23 || bit == 28
                            Text(
                                "BIT $bit  ·  $reason",
                                color = if (highlight) p.amberInk else p.ink,
                                style = Mc02TextStyles.bodyUi,
                                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                } else if (floor.lastStatus != null && !success) {
                    Text(
                        BridgeProtocol.ackStatusMessage(floor.lastStatus),
                        color = p.amberInk,
                        style = Mc02TextStyles.bodyUi
                    )
                }
                HorizontalDivider(thickness = hairline, color = p.matrixLine)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryKey(
                        text = "锁定底盘 DISARM",
                        enabled = connected,
                        onClick = { viewModel.setArmTeleop(false) },
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryKey(
                        text = "标记日志 MARK",
                        onClick = {
                            val offsets = if (success) floor.canonicalMrad.joinToString() else "—"
                            viewModel.addRecordingMarker(
                                "FLAT-FLOOR ZERO$op status=$status detail=$detail mrad=[$offsets]"
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun FloorZeroRecoveryGuidance(state: BalanceUiState) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val freshHips = state.hasFreshTelemetry && t.areHipsOnline
    Column(
        modifier = Modifier.fillMaxWidth().border(1.dp, p.amber).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("归零后起身说明 · Stage-0 平地自动进蹲", color = p.spotText, style = Mc02TextStyles.labelUi)
        Text(
            "小腿垂直姿态后髋约 +1.188 rad。Wave 2 Stage-0（P0/P2–P5）支持直接从平地/垂直姿自动进蹲起立（|q|<1.30 rad，髋差 -1.28..+1.06，无需垫尾或手扶折腿）；仅 P1 或手动关闭 Stage-0 时需先推回至 ±0.80 rad 内。",
            color = p.ink,
            style = Mc02TextStyles.bodyUi
        )
        Text(
            if (freshHips) String.format(
                Locale.ROOT,
                "LF %+.3f LR %+.3f RF %+.3f RR %+.3f rad\n髋差 L %+.3f / R %+.3f rad",
                t.qHipRad[0], t.qHipRad[1], t.qHipRad[2], t.qHipRad[3],
                state.hipDiffLeftRad, state.hipDiffRightRad
            ) else "等待新鲜的四髋反馈",
            color = if (freshHips) p.ink else p.amberInk,
            style = Mc02TextStyles.metricCompact
        )
    }
}

private enum class ScreeningState { PASS, WARN, FAIL, WAIT }

private data class ScreeningItem(
    val label: String,
    val valueText: String,
    val unitRule: String,
    val status: ScreeningState
)

@Composable
private fun Round1AndLivePolicyPanel(
    state: BalanceUiState,
    columns: Int
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val ext = state.telemetryExt
    val hasExt = state.hasTelemetryExt
    val wpm = state.wpmPower
    val fresh = state.hasFreshTelemetry

    var route2AndActionExpanded by rememberSaveable {
        mutableStateOf(state.activeStandupMode.isLqrRoute)
    }
    LaunchedEffect(state.activeStandupMode.isLqrRoute) {
        if (state.activeStandupMode.isLqrRoute) {
            route2AndActionExpanded = true
        }
    }

    val maxTiltDeg = max(abs(t.rollDeg), abs(t.pitchDeg))
    val maxAbsHip = t.qHipRad.maxOf { abs(it) }
    val leftDiff = state.hipDiffLeftRad
    val rightDiff = state.hipDiffRightRad
    val lrSym = max(abs(t.qHipRad[0] - t.qHipRad[2]), abs(t.qHipRad[1] - t.qHipRad[3]))

    val stage0Screening = !t.isArmed && state.preCrouchCfg.isEffectiveEnabled(state.selectedGroundProfile)
    val hipWarnLim = if (stage0Screening) 1.25f else 0.78f
    val hipFailLim = if (stage0Screening) BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD else BridgeProtocol.RL_STRICT_MAX_ABS_HIP_RAD
    val diffMinLim = if (stage0Screening) BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MIN_RAD else BridgeProtocol.RL_STRICT_PAIR_DIFF_MIN_RAD
    val diffWarnMin = diffMinLim + 0.02f

    val items = listOf(
        ScreeningItem("内环频率 Loop", if (fresh) "${t.loopHz} Hz" else "-- Hz", if (fresh) "目标 490..510Hz" else "WAIT · 无遥测",
            when { !fresh -> ScreeningState.WAIT; t.loopHz in 490..510 -> ScreeningState.PASS; t.loopHz in 450..550 -> ScreeningState.WARN; else -> ScreeningState.FAIL }),
        ScreeningItem("推理耗时 Infer", if (fresh) "${t.inferLastUs} µs" else "-- µs", "PASS <1500 / 2000",
            when { !fresh -> ScreeningState.WAIT; t.inferLastUs < 1500 -> ScreeningState.PASS; t.inferLastUs < 2000 -> ScreeningState.WARN; else -> ScreeningState.FAIL }),
        ScreeningItem("机身倾角 |R/P|", if (fresh) "%.1f°".format(maxTiltDeg) else "--°", if (stage0Screening) "Stage-0 ≤35°" else "R1 <14° / CAP 30°",
            when { !fresh -> ScreeningState.WAIT; maxTiltDeg < (if (stage0Screening) 25f else 14f) -> ScreeningState.PASS; maxTiltDeg < (if (stage0Screening) 35f else 30f) -> ScreeningState.WARN; else -> ScreeningState.FAIL }),
        ScreeningItem("最大单髋 |q|", if (fresh) "%.3f".format(maxAbsHip) else "--", "rad · <%.2f".format(Locale.ROOT, hipFailLim),
            when { !fresh -> ScreeningState.WAIT; maxAbsHip < hipWarnLim -> ScreeningState.PASS; maxAbsHip < hipFailLim -> ScreeningState.WARN; else -> ScreeningState.FAIL }),
        ScreeningItem("同侧髋差 Diff", if (fresh) "%+.2f/%+.2f".format(leftDiff, rightDiff) else "--", "(%.2f,+1.06)".format(Locale.ROOT, diffMinLim),
            when { !fresh -> ScreeningState.WAIT; leftDiff <= diffMinLim || leftDiff >= 1.06f || rightDiff <= diffMinLim || rightDiff >= 1.06f -> ScreeningState.FAIL; leftDiff <= diffWarnMin || leftDiff >= 1.04f || rightDiff <= diffWarnMin || rightDiff >= 1.04f -> ScreeningState.WARN; else -> ScreeningState.PASS }),
        ScreeningItem("左右对称 |L-R|", if (fresh) "%.3f".format(lrSym) else "--", "rad · PASS <0.08",
            when { !fresh -> ScreeningState.WAIT; lrSym < 0.08f -> ScreeningState.PASS; else -> ScreeningState.WARN }),
        ScreeningItem("电机最高温 Temp", if (fresh) "${t.maxMotorTempC} °C" else "-- °C", "PASS <50°C",
            when { !fresh -> ScreeningState.WAIT; t.maxMotorTempC < 50 -> ScreeningState.PASS; else -> ScreeningState.FAIL }),
        ScreeningItem("母线压降 WPM Sag", if (wpm.online) "%.2f %%".format(wpm.busSagPct) else "N/A", "PASS <10% ABORT",
            when { !wpm.online -> ScreeningState.WAIT; wpm.busSagPct >= 10f -> ScreeningState.FAIL; wpm.busSagPct >= 8f -> ScreeningState.WARN; else -> ScreeningState.PASS })
    )

    val phase = state.activeStandupPhase
    val phaseColor = when (phase) {
        StandupPhase.IDLE -> p.knockout
        StandupPhase.RAMP, StandupPhase.GATE_HOLD, StandupPhase.BLEND, StandupPhase.RECOVERY -> p.amber
        StandupPhase.RL_ACTIVE -> p.mint
        StandupPhase.FAULT -> p.danger
    }
    val phaseInk = when {
        phase == StandupPhase.IDLE -> p.onKnockout
        phaseColor == p.danger -> Color.White
        phaseColor.luminance() > 0.18f -> Color.Black
        else -> Color.White
    }
    val blendPct = if (hasExt) ext.blendWeightPct.coerceIn(0, 100) else 0
    val dwellMs = if (hasExt) ext.handoffDwellMs.coerceAtLeast(0) else 0
    val dwellFrac = (dwellMs / 300f).coerceIn(0f, 1f)
    val maxGyroXy = max(abs(t.gyroRadS[0]), abs(t.gyroRadS[1]))
    val maxHipNomErr = (0..3).maxOf { abs(t.qHipRad[it] - BridgeProtocol.NOMINAL_HIPS_RAD[it]) }
    val rows = (items.size + columns - 1) / columns

    Panel(
        index = 2,
        title = "Round 1 过筛守卫与实时策略输出",
        tag = "0x82 + 0x86 + 0x85"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = columns, rows = rows, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            for (r in 0 until rows) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    for (c in 0 until columns) {
                        val idx = r * columns + c
                        if (idx < items.size) {
                            val item = items[idx]
                            val valColor = when (item.status) {
                                ScreeningState.PASS -> p.mintInk
                                ScreeningState.WARN -> p.amberInk
                                ScreeningState.FAIL -> p.danger
                                ScreeningState.WAIT -> p.ink3
                            }
                            val badge = when (item.status) {
                                ScreeningState.PASS -> "PASS"
                                ScreeningState.WARN -> "WARN"
                                ScreeningState.FAIL -> "FAIL"
                                ScreeningState.WAIT -> "IDLE"
                            }
                            MatrixCell(
                                label = "${item.label} [$badge]",
                                value = item.valueText,
                                unit = item.unitRule,
                                valueColor = valColor,
                                valueStyle = Mc02TextStyles.metricCompact,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        val cli = state.mc02CliStatus
        if (cli != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(hairline, if (cli.stopIncomplete || cli.disableTxFails > 0L) p.amber else p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("MC02 CLI SNAPSHOT // 0x85 rl dump", color = p.ink, style = Mc02TextStyles.microLabel)
                    Text(cli.updatedTime.ifBlank { "LIVE" }, color = p.ink3, style = Mc02TextStyles.microLabel)
                }
                Text(
                    "profile=${cli.profile.ifBlank { "--" }} (${cli.profileDefaultS}s) · standup=${cli.standupMode.ifBlank { "--" }} · rl=${cli.rlMode.ifBlank { "--" }}",
                    color = p.ink,
                    style = Mc02TextStyles.codeTag
                )
                Text(
                    "fault=${cli.rlFault.ifBlank { "None" }} · last=${cli.lastFault.ifBlank { "None" }} · stopInc=${cli.stopIncomplete} · txFail=${cli.disableTxFails}",
                    color = if (cli.stopIncomplete || cli.disableTxFails > 0L) p.amberInk else p.ink2,
                    style = Mc02TextStyles.codeTag
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(hairline, p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    "> 被动等待 MC02 0x85 CLI 终端输出 rl dump JSON 状态快照_",
                    color = p.ink3,
                    style = Mc02TextStyles.codeTag
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(state.feedbackSummary, color = p.ink3, style = Mc02TextStyles.microLabel)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    "BMI088" to t.isImuOnline,
                    "LF" to t.isHipMotorOnline(0),
                    "LR" to t.isHipMotorOnline(1),
                    "RF" to t.isHipMotorOnline(2),
                    "RR" to t.isHipMotorOnline(3),
                    "WL" to t.isWheelMotorOnline(0),
                    "WR" to t.isWheelMotorOnline(1)
                ).forEach { (label, online) ->
                    PassiveNodeTile(
                        label = label,
                        online = fresh && online,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusBlock(text = phase.label, fillColor = phaseColor, textColor = phaseInk)
                    Text("RL 融合权重 BLEND", color = p.ink2, style = Mc02TextStyles.labelUi)
                }
                Text(
                    if (hasExt) "$blendPct%" else "--%",
                    color = p.ink,
                    style = Mc02TextStyles.metricValue
                )
            }
            LinearProgressStrip(fraction = blendPct / 100f, fillColor = p.mint)
        }

        AccordionToggleHeader(
            title = if (route2AndActionExpanded) "Route-2 门控与 6D 动作" else "展开 Route-2 门控与 6D 动作",
            expanded = route2AndActionExpanded,
            trailing = if (hasExt) "0x86 LIVE" else "WAIT",
            onToggle = { route2AndActionExpanded = !route2AndActionExpanded }
        )

        if (route2AndActionExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ROUTE-2 HANDOFF GATE", color = p.ink3, style = Mc02TextStyles.microLabel)
                ChecklistRow("|pitch| < 5°", "%.1f°".format(abs(t.pitchDeg)), ok = hasExt && ext.isPitchGateOk)
                ChecklistRow("|roll| < 5°", "%.1f°".format(abs(t.rollDeg)), ok = hasExt && ext.isRollGateOk)
                ChecklistRow("|gyro_xy| < 0.40 rad/s", "%.2f rad/s".format(maxGyroXy), ok = hasExt && ext.isGyroGateOk)
                ChecklistRow("|vEst| < 0.25 m/s", if (hasExt) "%.2f m/s".format(abs(ext.vEstMps)) else "--", ok = hasExt && ext.isVelGateOk)
                ChecklistRow("|q - nom| < 0.08 rad", "%.3f rad".format(maxHipNomErr), ok = hasExt && ext.isHipNomGateOk)
                ChecklistRow("stagger < 9 mm", if (hasExt) "%.1f mm".format(abs(ext.staggerMm)) else "--", ok = hasExt && ext.isStaggerGateOk)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("HANDOFF DWELL", color = p.ink2, style = Mc02TextStyles.microLabel)
                    Text(
                        if (hasExt) "$dwellMs / 300 ms" else "-- / 300 ms",
                        color = if (dwellMs >= 300) p.mintInk else p.amberInk,
                        style = Mc02TextStyles.metricCompact
                    )
                }
                LinearProgressStrip(fraction = dwellFrac, fillColor = if (dwellMs >= 300) p.mint else p.amber)
            }

            HorizontalDivider(thickness = hairline, color = p.matrixLine)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("RL POLICY 6D ACTION [-1..+1]", color = p.ink3, style = Mc02TextStyles.microLabel)
                val actLabels = arrayOf("ACT LF", "ACT LR", "ACT RF", "ACT RR", "ACT WL", "ACT WR")
                for (i in 0..5) {
                    val v = if (hasExt) ext.rlAction[i] else 0f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(actLabels[i], color = p.ink2, style = Mc02TextStyles.metricCompact, modifier = Modifier.width(52.dp))
                        BidirectionalGauge(
                            value = v,
                            maxAbs = 1f,
                            positiveColor = p.mint,
                            negativeColor = p.amber,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (hasExt) "%+.3f".format(v) else "--",
                            color = p.ink,
                            style = Mc02TextStyles.metricCompact,
                            modifier = Modifier.width(54.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DwtBenchmarkPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val budgetUs = 2000f
    val lastRatio = (t.inferLastUs / budgetUs).coerceIn(0f, 1f)
    val peakRatio = (t.inferMaxUs / budgetUs).coerceIn(0f, 1f)

    Panel(
        index = 3,
        title = "DWT 周期监控与推理基准",
        tag = "0x0E BENCHMARK"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PixelDotHeading(text = "DWT CPU", color = p.ink, cell = 2.2.dp, dotGap = 0.6.dp)
            Text("${t.inferLastUs} / 2000 µs", color = p.spotText, style = Mc02TextStyles.metricCompact)
        }
        DwtBudgetGauge(
            lastRatio = lastRatio,
            peakRatio = peakRatio,
            fillColor = p.spot
        )
        ScaleTickLabels(labels = listOf("0", "500", "1000", "1500", "2000µs"), edgeInset = 2.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 3, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            MatrixCell("LAST", "${t.inferLastUs}", "µs", p.ink, valueStyle = Mc02TextStyles.telemetryLarge, modifier = Modifier.weight(1f))
            MatrixCell("PEAK", "${t.inferMaxUs}", "µs", p.amberInk, valueStyle = Mc02TextStyles.telemetryLarge, modifier = Modifier.weight(1f))
            MatrixCell("BUDGET", "2000", "µs", p.ink2, valueStyle = Mc02TextStyles.telemetryLarge, modifier = Modifier.weight(1f))
        }
        state.benchmarkResult?.let { b ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(hairline, p.matrixLine)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("BENCHMARK // ${b.modelLabel}", color = p.ink, style = Mc02TextStyles.microLabel)
                    Text("${b.iterations} ITERS", color = p.ink3, style = Mc02TextStyles.microLabel)
                }
                HorizontalDivider(thickness = hairline, color = p.matrixLine)
                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    BenchmarkCol("MIN", "${b.minUs} µs", p.mintInk, Modifier.weight(1f))
                    Box(modifier = Modifier.width(hairline).fillMaxHeight().background(p.matrixLine))
                    BenchmarkCol("AVG", "${b.avgUs} µs", p.ink, Modifier.weight(1f))
                    Box(modifier = Modifier.width(hairline).fillMaxHeight().background(p.matrixLine))
                    BenchmarkCol("MAX", "${b.maxUs} µs", p.amberInk, Modifier.weight(1f))
                }
            }
        }
        SecondaryKey(
            text = "100次推理基准 [0x0E]",
            sublabel = if (t.isArmed) "当前 ARMED（由 MC02 固件裁决）" else "0x0E BENCHMARK",
            minHeight = Mc02Dimens.PrimaryKey,
            onClick = { viewModel.runInferenceBenchmark(100) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PassiveNodeTile(label: String, online: Boolean, modifier: Modifier = Modifier) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier
            .background(p.surfaceRaised)
            .border(1.dp, if (online) p.mint else p.matrixLine)
            .padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(modifier = Modifier.size(6.dp).background(if (online) p.mint else p.danger))
        Text(
            label,
            color = if (online) p.ink else p.ink3,
            style = Mc02TextStyles.microLabel.copy(fontSize = 9.sp, letterSpacing = 0.2.sp),
            maxLines = 1
        )
    }
}

@Composable
private fun LinearProgressStrip(fraction: Float, fillColor: Color) {
    SegmentedMatrixBar(
        fraction = fraction,
        columns = 24,
        rows = 3,
        activeColor = fillColor,
        warnFraction = 1.05f,
        dangerFraction = 1.1f,
        barHeight = 14.dp
    )
}

@Composable
private fun TeleopLimitStrip(
    paramCode: String,
    label: String,
    rangeTag: String,
    formattedValue: String,
    value: Float,
    appliedValue: Float,
    range: ClosedFloatingPointRange<Float>,
    scaleLabels: List<String>,
    labelColor: Color,
    faderAccent: Color,
    onChange: (Float) -> Unit
) {
    val p = Mc02Theme.palette
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f, fill = false),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(paramCode, color = labelColor, style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold))
                Text(label, color = p.ink2, style = Mc02TextStyles.bodyUi.copy(fontSize = 11.5.sp), maxLines = 1)
            }
            Text(formattedValue, color = p.ink, style = Mc02TextStyles.metricCompact, maxLines = 1)
        }
        Text(rangeTag, color = p.ink3, style = Mc02TextStyles.microLabel.copy(fontSize = 9.5.sp))
        HairlineFader(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            accent = faderAccent,
            majorDivisions = (scaleLabels.size - 1).coerceAtLeast(1),
            referenceValue = appliedValue,
            contentDescription = "$paramCode $label $formattedValue"
        )
        ScaleTickLabels(labels = scaleLabels, edgeInset = FaderCapHalfWidth)
    }
}

@Composable
private fun BenchmarkCol(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier.padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, color = p.ink3, style = Mc02TextStyles.microLabel)
        Text(text = value, color = color, style = Mc02TextStyles.metricCompact)
    }
}
