package com.mc02.balance.ui.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mc02.balance.kinematics.GuideAnimation
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.GuideCalTab
import com.mc02.balance.viewmodel.LiveProfileLimits
import com.mc02.balance.viewmodel.NavUiState
import com.mc02.balance.viewmodel.Stage0PoseClass
import com.mc02.balance.viewmodel.Stage0PoseEvaluation
import com.mc02.balance.viewmodel.detectHipPowerCycleWrap
import com.mc02.balance.viewmodel.evaluateProfileLaunchReadiness
import com.mc02.balance.viewmodel.evaluateTeleopOneTapReadiness
import com.mc02.balance.viewmodel.resolveEffectiveProfileLimits
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Unified Swiss/Braun 3-step standup & calibration flow aligned with MC02-Infantry Wave 2:
 * - Step 01 (标定): clean switch between 0x14 vertical-shin (Sector 7 Flash), 0x03 IMU + static sign check, and 3D preview.
 * - Step 02 (核验): P0..P5 profile-aware Stage-0 live readiness (up_z >= 0.819 / hard hip limits) + optional P2 0x17 pill.
 * - Step 03 (启动): calm high-gravity launch stage with zero 500 ms TTL kickout + concise bottom operating notices.
 *
 * Navigation state lives in 0-Hz [NavUiState] so 50 Hz telemetry never drops taps or resets steps.
 * Bottom safety bar reuses [GuideBottomSafetyBar] with proper gesture-bar lift so buttons are never clipped.
 */
@Composable
fun StandupGuideDialog(
    state: BalanceUiState,
    nav: NavUiState,
    viewModel: BalanceViewModel
) {
    if (!nav.standupGuideOpen) return

    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val context = LocalContext.current
    val profile = state.selectedGroundProfile
    val t = state.telemetry

    val animation = remember(context) {
        runCatching {
            GuideAnimation(
                context.assets.open("chassis/p2_guide.json").bufferedReader().use { it.readText() }
            )
        }.getOrNull()
    }

    var showOptionsSheet by remember { mutableStateOf(false) }
    var showDetailSheet by remember { mutableStateOf(false) }

    var stageMode by remember { mutableStateOf(GuideStageMode.ANIMATION) }
    var clip by remember { mutableStateOf("manual") }
    var timeMs by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    var looping by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var camAz by remember { mutableFloatStateOf(90f) }
    var camEl by remember { mutableFloatStateOf(8f) }
    var camZoom by remember { mutableFloatStateOf(0.96f) }

    val realLink = state.linkMode == LinkMode.WIFI_UDP || state.linkMode == LinkMode.BLE_GATT
    val linkKind = when {
        !state.linkConnected -> LinkKind.OFFLINE
        state.linkMode == LinkMode.WIFI_UDP -> LinkKind.UDP
        state.linkMode == LinkMode.BLE_GATT -> LinkKind.BLE
        state.linkMode == LinkMode.DEMO_SIM -> LinkKind.SIM
        else -> LinkKind.OFFLINE
    }
    val liveValid = realLink &&
        state.hasFreshTelemetry &&
        t.attitudeValid &&
        t.areHipsOnline &&
        t.qHipRad.size == 4 &&
        t.qHipRad.all { it.isFinite() } &&
        state.leftLegPose.valid &&
        state.rightLegPose.valid

    val liveLimits = state.liveProfileLimits[profile.index]
    val readiness = remember(profile, state.linkConnected, state.hasFreshTelemetry, t, state.preCrouchCfg.enabledOverride, liveLimits) {
        evaluateProfileLaunchReadiness(
            profile = profile,
            linkConnected = state.linkConnected,
            fresh = state.hasFreshTelemetry,
            t = t,
            stage0EnabledOverride = state.preCrouchCfg.enabledOverride,
            liveLimits = liveLimits
        )
    }
    val wrapDetection = remember(state.linkConnected, state.hasFreshTelemetry, t, state.hipOffsetsMrad) {
        detectHipPowerCycleWrap(
            linkConnected = state.linkConnected,
            fresh = state.hasFreshTelemetry,
            t = t,
            knownOffsetsMrad = state.hipOffsetsMrad
        )
    }

    val durationMs = remember(animation, clip) {
        animation?.let { runCatching { it.duration(clip) }.getOrDefault(0f) } ?: 0f
    }
    val safeTimeMs = timeMs.coerceIn(0f, durationMs.coerceAtLeast(0f))
    val activePhase = remember(animation, clip, safeTimeMs) {
        animation?.let { runCatching { it.phaseAt(clip, safeTimeMs) }.getOrNull() }
    }

    // Monotonic playback loop (runs only on 3D preview sub-tab)
    LaunchedEffect(nav.guideStep, nav.guideCalTab, playing, clip, playbackSpeed, looping, animation) {
        if (nav.guideStep != 0 || nav.guideCalTab != GuideCalTab.PREVIEW_3D) return@LaunchedEffect
        val data = animation ?: return@LaunchedEffect
        val end = runCatching { data.duration(clip) }.getOrDefault(0f)
        if (!playing || end <= 0f) return@LaunchedEffect
        var anchorRealMs = SystemClock.elapsedRealtime()
        var anchorAnimMs = timeMs.coerceIn(0f, end)
        while (playing) {
            val next = anchorAnimMs + (SystemClock.elapsedRealtime() - anchorRealMs) * playbackSpeed
            if (next >= end) {
                if (looping) {
                    anchorRealMs = SystemClock.elapsedRealtime()
                    anchorAnimMs = 0f
                    timeMs = 0f
                } else {
                    timeMs = end
                    playing = false
                }
            } else {
                timeMs = next
            }
            delay(33L)
        }
    }

    Dialog(
        onDismissRequest = viewModel::closeStandupGuide,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(p.surface)
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        ) {
            GuideHeaderBar(
                profileTitle = "起身引导 · ${profile.code.uppercase()} ${profile.shortLabel}",
                viewStep = nav.guideStep,
                onSelectStep = { nextStep ->
                    if (nextStep != 0) playing = false
                    viewModel.selectGuideStep(nextStep)
                },
                linkKind = linkKind,
                linkHz = state.telemetryHz,
                linkStale = state.isTelemetryStale,
                step0Done = state.measuredZeroSucceeded || state.imuCalSucceeded,
                step1Done = readiness.canAttemptLaunch && nav.guideChecklistConfirmed,
                showOptionsAction = nav.guideStep == 0 && nav.guideCalTab == GuideCalTab.PREVIEW_3D,
                onOpenOptions = { showOptionsSheet = true }
            )

            when (nav.guideStep) {
                0 -> {
                    Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        // Clean 3-way sub-selector: 0x14 小腿 | 0x03 IMU | 3D 示意
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(p.surface)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                GuideCalTab.VERTICAL_0X14 to "0x14 小腿标定",
                                GuideCalTab.IMU_0X03 to "0x03 IMU 校准",
                                GuideCalTab.PREVIEW_3D to "3D 示意"
                            ).forEach { (tab, label) ->
                                SegmentedKeyChip(
                                    label = label,
                                    selected = nav.guideCalTab == tab,
                                    onClick = {
                                        if (tab != GuideCalTab.PREVIEW_3D) playing = false
                                        viewModel.selectGuideCalTab(tab)
                                    },
                                    minHeight = 36.dp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)

                        when (nav.guideCalTab) {
                            GuideCalTab.VERTICAL_0X14 -> {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "硬质水平地面正放车身（导轮+双主轮贴地），用直角尺对齐小腿垂线。写入后自动落盘 Sector 7 Flash（掉电保留），日常无需重复标定。",
                                        color = p.ink2,
                                        style = Mc02TextStyles.bodyUi
                                    )

                                    VerticalShinSchematic(
                                        telemetry = t,
                                        hasFreshTelemetry = state.hasFreshTelemetry,
                                        leftLegPose = state.leftLegPose,
                                        rightLegPose = state.rightLegPose
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SecondaryKey(
                                            text = "预览零偏",
                                            sublabel = "0x14 op=2",
                                            enabled = state.isDisarmedForFloorZero && !state.measuredZeroPending,
                                            onClick = { viewModel.verticalHipCalibration(false) },
                                            modifier = Modifier.weight(1f)
                                        )
                                        HoldToConfirmKey(
                                            text = "写入零偏 (Flash)",
                                            sublabel = "长按 1.2s · op=3",
                                            durationMs = 1200,
                                            enabled = state.isDisarmedForFloorZero && !state.measuredZeroPending,
                                            onConfirm = { viewModel.verticalHipCalibration(true) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    if (state.measuredZeroMessage.isNotEmpty()) {
                                        GuideAlertLine(
                                            message = state.measuredZeroMessage,
                                            isError = !state.measuredZeroSucceeded && state.measuredZeroMessage.contains("拒绝")
                                        )
                                    }

                                    HipWrapRecoveryCard(
                                        detection = wrapDetection,
                                        recoveryPending = state.hipWrapRecoveryPending,
                                        recoveryMessage = state.hipWrapRecoveryMessage,
                                        recoverySucceeded = state.hipWrapRecoverySucceeded,
                                        enabled = state.isDisarmedForFloorZero,
                                        onConfirmRecover = viewModel::applyDetectedHipWrap
                                    )

                                    var calTurnToolOpen by remember { mutableStateOf(false) }
                                    SecondaryKey(
                                        text = if (calTurnToolOpen) "收起单髋 ±1 圈 (±40°) 微调" else "上电未动车跳圈？展开 ±1 圈微调 [0x02→0x07]",
                                        accent = p.amber,
                                        onClick = { calTurnToolOpen = !calTurnToolOpen },
                                        minHeight = 38.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (calTurnToolOpen) {
                                        ManualHipTurnAdjustCard(state = state, viewModel = viewModel)
                                    }

                                    PrimaryKey(
                                        text = "前往 02 核验 ›",
                                        onClick = { viewModel.selectGuideStep(1) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            GuideCalTab.IMU_0X03 -> {
                                val fresh = state.hasFreshTelemetry
                                val upX = if (fresh && t.upInBody.size >= 3) t.upInBody[0] else Float.NaN
                                val upZ = if (fresh && t.upInBody.size >= 3) t.upInBody[2] else Float.NaN
                                val noseDownOk = fresh && t.pitchDeg > 2f && upX < -0.03f
                                val wheelFwdOk = fresh && t.dqWheelRadS.size >= 2 &&
                                    t.dqWheelRadS[0] > 0.4f && t.dqWheelRadS[1] > 0.4f

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        text = "将底盘完全静置于水平面，松开 L1 后执行 0x03 BMI088 陀螺零偏校准；校准后顺手用 5 秒静态方向核对姿态与双轮符号。",
                                        color = p.ink2,
                                        style = Mc02TextStyles.bodyUi
                                    )

                                    HoldToConfirmKey(
                                        text = "执行 0x03 IMU 静置校准",
                                        sublabel = "保持机身静止 · 长按 1.2s",
                                        durationMs = 1200,
                                        enabled = state.isDisarmedForFloorZero && !state.imuCalPending,
                                        onConfirm = viewModel::calibrateImuStatic,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    if (state.imuCalMessage.isNotEmpty()) {
                                        GuideAlertLine(
                                            message = state.imuCalMessage,
                                            isError = !state.imuCalSucceeded && !state.imuCalPending
                                        )
                                    }

                                    // Compact live 5-second static sign verification readout
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(p.surfaceRaised)
                                            .border(hairline, p.matrixLine)
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("5 秒静态方向自检（实时 0x82）", color = p.ink3, style = Mc02TextStyles.microLabel)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = if (fresh) String.format(
                                                    Locale.ROOT,
                                                    "PITCH %+.1f°  ·  ROLL %+.1f°  ·  up_x %+.3f",
                                                    t.pitchDeg, t.rollDeg, upX
                                                ) else "等待 IMU 遥测...",
                                                color = p.ink,
                                                style = Mc02TextStyles.codeTag
                                            )
                                        }
                                        Text(
                                            text = if (noseDownOk) "✓ 已检出 +X 压头：pitch > 0 且 up_x < 0"
                                            else "• 轻压 +X 车头：应看到 pitch > 0 且 up_x < 0（up_z=${if (fresh) "%.3f".format(Locale.ROOT, upZ) else "--"}）",
                                            color = if (noseDownOk) p.mintInk else p.ink2,
                                            style = Mc02TextStyles.bodyUi
                                        )
                                        Text(
                                            text = if (fresh) String.format(
                                                Locale.ROOT,
                                                "%s 朝 +X 推轮：dq_wheel L %+.2f / R %+.2f rad/s（均应 > 0）",
                                                if (wheelFwdOk) "✓" else "•",
                                                t.dqWheelRadS.getOrElse(0) { 0f },
                                                t.dqWheelRadS.getOrElse(1) { 0f }
                                            ) else "• 朝 +X 方向轻推双轮：dq_wheel 左右均应 > 0",
                                            color = if (wheelFwdOk) p.mintInk else p.ink2,
                                            style = Mc02TextStyles.bodyUi
                                        )
                                    }

                                    PrimaryKey(
                                        text = "前往 02 核验 ›",
                                        onClick = { viewModel.selectGuideStep(1) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            GuideCalTab.PREVIEW_3D -> {
                                GuidePlacementHero(
                                    state = state,
                                    liveValid = liveValid,
                                    animation = animation,
                                    stageMode = stageMode,
                                    onStageModeChange = { next ->
                                        if (next == GuideStageMode.LIVE_ALIGN) playing = false
                                        stageMode = next
                                        camZoom = if (next == GuideStageMode.LIVE_ALIGN) 0.98f else 0.96f
                                    },
                                    clip = clip,
                                    activePhase = activePhase,
                                    safeTimeMs = safeTimeMs,
                                    durationMs = durationMs,
                                    playing = playing,
                                    onPlayingChange = { playing = it },
                                    onTimeChange = { timeMs = it },
                                    camAz = camAz,
                                    camEl = camEl,
                                    camZoom = camZoom,
                                    onCamChange = { az, el, zoom ->
                                        camAz = az
                                        camEl = el
                                        camZoom = zoom
                                    },
                                    onOpenOptions = { showOptionsSheet = true },
                                    onOpenDetail = { showDetailSheet = true },
                                    onProceedToVerify = {
                                        playing = false
                                        viewModel.selectGuideStep(1)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                1 -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(p.surface)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Compact P0..P5 selector so the user always verifies the exact target profile
                        ProfileSelectorMatrix(
                            selected = profile,
                            confirmedIdx = state.confirmedProfileIdx,
                            liveLimits = liveLimits,
                            enabled = !state.linkConnected || state.isDisarmedForFloorZero,
                            onSelect = { viewModel.setSafeProfile(it.index) }
                        )

                        // Prominent 3-state Stage-0 Auto-PreCrouch pose status + battery pre-check
                        Stage0PoseStatusBanner(
                            poseEval = readiness.poseEval,
                            batteryVoltageV = state.liveBatteryVoltageV
                        )

                        HipWrapRecoveryCard(
                            detection = wrapDetection,
                            recoveryPending = state.hipWrapRecoveryPending,
                            recoveryMessage = state.hipWrapRecoveryMessage,
                            recoverySucceeded = state.hipWrapRecoverySucceeded,
                            enabled = state.isDisarmedForFloorZero,
                            onConfirmRecover = viewModel::applyDetectedHipWrap
                        )

                        Text(
                            text = readiness.summary,
                            color = if (readiness.canAttemptLaunch) p.mintInk else p.amberInk,
                            style = Mc02TextStyles.labelUi
                        )

                        // Calm hairline live Wave 2 readiness checks
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            readiness.items.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .background(
                                                when (item.passed) {
                                                    true -> p.mint
                                                    false -> p.danger
                                                    null -> p.ink3
                                                }
                                            )
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(item.label, color = p.ink, style = Mc02TextStyles.labelUi.copy(fontSize = 12.5.sp))
                                        Text(item.detail, color = p.ink2, style = Mc02TextStyles.bodyUi.copy(fontSize = 12.sp))
                                    }
                                    Text(
                                        text = when (item.passed) {
                                            true -> "OK"
                                            false -> "未过"
                                            null -> "WAIT"
                                        },
                                        color = when (item.passed) {
                                            true -> p.mintInk
                                            false -> p.danger
                                            null -> p.ink3
                                        },
                                        style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                                HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            }
                        }

                        // Optional P2-only 0x17 advisory check (never blocks P0..P5 or kicks out Step 3)
                        if (profile == GroundSafeProfile.P2_STAND6_SAFE) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(p.surfaceRaised)
                                    .border(hairline, p.matrixLine)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("P2 固件只读快照 [0x17]（可选参考）", color = p.ink2, style = Mc02TextStyles.microLabel)
                                    Text(
                                        text = state.p2AdvisoryStatus.ifBlank { "仅作只读参考，不阻塞启动或踢回菜单" },
                                        color = when (state.p2AdvisoryPassed) {
                                            true -> p.mintInk
                                            false -> p.amberInk
                                            null -> p.ink3
                                        },
                                        style = Mc02TextStyles.codeTag
                                    )
                                }
                                SecondaryKey(
                                    text = "查询",
                                    enabled = state.linkConnected,
                                    onClick = viewModel::requestP2PreflightAdvisory,
                                    minHeight = 34.dp
                                )
                            }
                        }

                        // 3 quiet hairline safety confirmation rows (stored in 0-Hz NavUiState, never reset by 50 Hz noise)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            GuideSafetyCheckRow(
                                text = "底盘已置于防滑橡胶垫（μ≥0.8），无需车尾垫块",
                                checked = nav.guideSupported,
                                onCheckedChange = {
                                    viewModel.setGuideConfirmation(it, nav.guidePeopleClear, nav.guideTipProtected)
                                }
                            )
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            GuideSafetyCheckRow(
                                text = "人员已撤离运动范围",
                                checked = nav.guidePeopleClear,
                                onCheckedChange = {
                                    viewModel.setGuideConfirmation(nav.guideSupported, it, nav.guideTipProtected)
                                }
                            )
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            GuideSafetyCheckRow(
                                text = "防翻保护与急停手段已就绪",
                                checked = nav.guideTipProtected,
                                onCheckedChange = {
                                    viewModel.setGuideConfirmation(nav.guideSupported, nav.guidePeopleClear, it)
                                }
                            )
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        }

                        PrimaryKey(
                            text = "进入 03 启动 ›",
                            ledColor = if (readiness.canAttemptLaunch) p.mint else p.amber,
                            onClick = { viewModel.selectGuideStep(2) },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }

                else -> {
                    val runSec = nav.launchDurationSec
                    val stage0Effective = state.preCrouchCfg.isEffectiveEnabled(profile)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(p.surface)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "03 · 自动进蹲姿与独立启动",
                                color = p.ink,
                                style = Mc02TextStyles.titleModule.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            val eff = readiness.effectiveLimits
                            Text(
                                text = if (stage0Effective) {
                                    "当前 ${profile.fullTitle}（${profile.routeShortLabel} · H%.1f/W%.2f Nm · 交接/运行 %.0f°/%.0f°%s · 平地自动进蹲 |q|<1.30 / 差角>-1.28 / ≤35°）。上力前请静置 ≥2s，长按 1.2s 直接下发。".format(
                                        Locale.ROOT,
                                        eff.hipCapNm,
                                        eff.wheelCapNm,
                                        eff.startTiltDeg,
                                        eff.runTiltDeg,
                                        if (eff.syncedFromFirmware) "·实测同步" else ""
                                    )
                                } else {
                                    "当前 ${profile.fullTitle}（Stage-0 关闭 · 严格限位 |q|<0.80 / 差角>-1.16 / ≤%.0f°）。上力前请静置 ≥2s，长按 1.2s 直接下发。".format(
                                        Locale.ROOT, eff.startTiltDeg
                                    )
                                },
                                color = p.ink2,
                                style = Mc02TextStyles.bodyUi
                            )
                        }

                        // Prominent 3-state Stage-0 live pose status + battery pre-check
                        Stage0PoseStatusBanner(
                            poseEval = readiness.poseEval,
                            batteryVoltageV = state.liveBatteryVoltageV
                        )

                        HipWrapRecoveryCard(
                            detection = wrapDetection,
                            recoveryPending = state.hipWrapRecoveryPending,
                            recoveryMessage = state.hipWrapRecoveryMessage,
                            recoverySucceeded = state.hipWrapRecoverySucceeded,
                            enabled = state.isDisarmedForFloorZero,
                            onConfirmRecover = viewModel::applyDetectedHipWrap
                        )

                        ProfileSelectorMatrix(
                            selected = profile,
                            confirmedIdx = state.confirmedProfileIdx,
                            liveLimits = liveLimits,
                            enabled = !state.linkConnected || state.isDisarmedForFloorZero,
                            onSelect = { viewModel.setSafeProfile(it.index) }
                        )

                        // Launch duration presets (6s / 8s / 10s) right alongside P0..P5 and 0x0D/0x0C
                        LaunchDurationPresetRow(
                            selectedSec = runSec,
                            onSelectSec = viewModel::selectLaunchDurationSec
                        )

                        // Compact 0x1A Stage-0 quick toggle & status strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(Mc02ShapeTokens.KeyChipShape)
                                .background(p.surfaceRaised, Mc02ShapeTokens.KeyChipShape)
                                .border(hairline, p.matrixLine, Mc02ShapeTokens.KeyChipShape)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Stage-0 自动进蹲 [0x1A]", color = p.ink, style = Mc02TextStyles.microLabel)
                                Text(
                                    text = state.preCrouchCfg.statusMessage,
                                    color = if (state.preCrouchCfg.supported == true) p.spotText else p.ink2,
                                    style = Mc02TextStyles.codeTag
                                )
                            }
                            SecondaryKey(
                                text = "查询",
                                enabled = state.linkConnected,
                                onClick = viewModel::queryPreCrouchConfig,
                                minHeight = 34.dp
                            )
                            if (state.preCrouchCfg.supported != false) {
                                SecondaryKey(
                                    text = if (stage0Effective) "关闭" else "开启",
                                    accent = if (stage0Effective) p.amber else p.spot,
                                    enabled = state.linkConnected && state.isDisarmedForFloorZero,
                                    onClick = {
                                        if (stage0Effective) viewModel.disablePreCrouch()
                                        else viewModel.enablePreCrouch()
                                    },
                                    minHeight = 34.dp
                                )
                            }
                        }

                        if (state.activeSafeProfileAck.isNotBlank()) {
                            Text(
                                text = "0x18: ${state.activeSafeProfileAck}",
                                color = p.ink2,
                                style = Mc02TextStyles.codeTag
                            )
                        }

                        if (!readiness.canAttemptLaunch) {
                            GuideAlertLine(
                                message = readiness.summary,
                                isError = false
                            )
                        }

                        val teleopStep3 = remember(
                            profile, state.linkConnected, state.hasFreshTelemetry, t,
                            state.bridgeStatus.isBtConnected, state.bridgeStatus.ds5Battery,
                            state.preCrouchCfg.enabledOverride, liveLimits, wrapDetection
                        ) {
                            evaluateTeleopOneTapReadiness(
                                profile = profile,
                                linkConnected = state.linkConnected,
                                fresh = state.hasFreshTelemetry,
                                t = t,
                                bridgeBtConnected = state.bridgeStatus.isBtConnected,
                                stage0EnabledOverride = state.preCrouchCfg.enabledOverride,
                                liveLimits = liveLimits,
                                wrapDetection = wrapDetection,
                                bridgeBatteryRaw = state.bridgeStatus.ds5Battery
                            )
                        }
                        if (teleopStep3.ds5LowBatteryPrompt != null) {
                            GuideAlertLine(
                                message = teleopStep3.ds5LowBatteryPrompt,
                                isError = true
                            )
                        }
                        if (teleopStep3.ds5Prompt != null) {
                            GuideAlertLine(
                                message = "⚠ ${teleopStep3.ds5Prompt}（不阻塞待命，解锁后轻点 L1 起身）",
                                isError = false
                            )
                        }
                        if (teleopStep3.liveBanner != null) {
                            GuideAlertLine(
                                message = teleopStep3.liveBanner,
                                isError = false
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (t.isArmed) {
                                DangerKey(
                                    text = "退出遥控 / 急停 [0x0C=0]",
                                    sublabel = "点击立即卸力锁定",
                                    onClick = viewModel::exitTeleopMode,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                if (state.estopLatchedHint || t.rlFault == BridgeProtocol.RL_FAULT_EMERGENCY_STOP) {
                                    GuideAlertLine(
                                        message = "⚠ ${BridgeProtocol.TELEOP_ESTOP_LATCH_HINT}",
                                        isError = false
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
                                PrimaryKey(
                                    text = if (state.teleopEnterPending) "正在同步限幅并进入遥控..." else "一键进入遥控模式 [0x0C]",
                                    ledColor = p.spot,
                                    enabled = state.linkConnected && teleopStep3.canEnterTeleop && !state.teleopEnterPending,
                                    onClick = { viewModel.enterTeleopModeOneTap() },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            HoldToConfirmKey(
                                text = "${runSec}s 定时平地起身测试 [0x0D] · ${profile.code.uppercase()}",
                                sublabel = "次级定时测试 · 静置 ≥2s 后长按 1.2s · ${if (stage0Effective) "平地自动进蹲 -> RL" else "严格限位直起"}",
                                durationMs = 1200,
                                fillColor = p.amber,
                                fillInkColor = Color.Black,
                                enabled = state.linkConnected && !t.isArmed,
                                onConfirm = { viewModel.startTetheredTimedRun(runSec * 1000) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (state.launchOutcomeMessage.isNotEmpty()) {
                            GuideAlertLine(
                                message = state.launchOutcomeMessage,
                                isError = state.launchOutcomeIsError
                            )
                        }

                        HorizontalDivider(thickness = hairline, color = p.matrixLine)

                        // Concise bottom operating notices ("使用须知")
                        Wave2OperatingNoticesBlock(
                            modifier = Modifier.border(hairline, p.matrixLine)
                        )
                    }
                }
            }

            GuideBottomSafetyBar(
                onCancel = viewModel::closeStandupGuide,
                onDisarm = { viewModel.setArmTeleop(false) },
                onEmergencyStop = viewModel::triggerEmergencyStop
            )
        }
    }

    if (showOptionsSheet) {
        GuideOptionsSheet(
            animation = animation,
            stageMode = stageMode,
            clip = clip,
            camAz = camAz,
            camEl = camEl,
            camZoom = camZoom,
            playing = playing,
            looping = looping,
            playbackSpeed = playbackSpeed,
            onSelectClip = { nextClip ->
                playing = false
                stageMode = GuideStageMode.ANIMATION
                clip = nextClip
                timeMs = 0f
                showOptionsSheet = false
            },
            onCamChange = { az, el, zoom ->
                camAz = az
                camEl = el
                camZoom = zoom
            },
            onResetCamera = {
                camAz = 90f
                camEl = 8f
                camZoom = if (stageMode == GuideStageMode.LIVE_ALIGN) 0.98f else 0.96f
            },
            onReplay = {
                playing = false
                timeMs = 0f
                showOptionsSheet = false
            },
            onToggleSpeed = {
                playbackSpeed = if (playbackSpeed < 0.75f) 1.0f else 0.5f
            },
            onLoopingChange = { looping = it },
            onOpenDetail = {
                showOptionsSheet = false
                showDetailSheet = true
            },
            onDismiss = { showOptionsSheet = false }
        )
    }

    if (showDetailSheet) {
        GuideDetailSheet(
            state = state,
            guide = state.standupGuide,
            liveValid = liveValid,
            onShow3dGhost = {
                showDetailSheet = false
                playing = false
                stageMode = GuideStageMode.LIVE_ALIGN
                camAz = 90f
                camEl = 8f
                camZoom = 0.98f
                viewModel.selectGuideStep(0)
                viewModel.selectGuideCalTab(GuideCalTab.PREVIEW_3D)
            },
            onDismiss = { showDetailSheet = false }
        )
    }
}

/**
 * Compact 2x3 P0..P5 safe-profile selector shared cleanly between Strategy (05) and StandupGuide.
 */
@Composable
fun ProfileSelectorMatrix(
    selected: GroundSafeProfile,
    confirmedIdx: Int?,
    enabled: Boolean,
    onSelect: (GroundSafeProfile) -> Unit,
    liveLimits: LiveProfileLimits? = null,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val eff = resolveEffectiveProfileLimits(selected, liveLimits)
    val rows = listOf(
        GroundSafeProfile.entries.subList(0, 3),
        GroundSafeProfile.entries.subList(3, 6)
    )
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        rows.forEach { rowProfiles ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowProfiles.forEach { prof ->
                    val isSelected = prof == selected
                    val isConfirmed = confirmedIdx == prof.index
                    val chipText = buildString {
                        append(prof.code.uppercase())
                        append(" ")
                        append(prof.shortLabel)
                        if (isConfirmed) append(" ✓")
                    }
                    SegmentedKeyChip(
                        label = chipText,
                        selected = isSelected,
                        onClick = { if (enabled) onSelect(prof) },
                        minHeight = 40.dp,
                        modifier = Modifier
                            .weight(1f)
                            .alpha(if (enabled) 1f else 0.48f)
                    )
                }
            }
        }
        val syncTag = if (eff.syncedFromFirmware) " · 车端实时 v${eff.configVersion ?: "--"}" else ""
        val capLine = if (selected.stage0Enabled) {
            "%s · %s · H%.1f/W%.2f Nm · 交接%.0f°/运行%.0f° · 超时%.1fs%s".format(
                Locale.ROOT,
                selected.fullTitle,
                selected.routeShortLabel,
                eff.hipCapNm,
                eff.wheelCapNm,
                eff.startTiltDeg,
                eff.runTiltDeg,
                selected.timeoutSec,
                syncTag
            )
        } else {
            "%s · %s · %d%% · H%.1f/W%.1f Nm · 无 Stage-0 (|q|<0.80/≤%.0f°)%s".format(
                Locale.ROOT,
                selected.fullTitle,
                selected.routeShortLabel,
                selected.torqueScalePct,
                eff.hipCapNm,
                eff.wheelCapNm,
                eff.startTiltDeg,
                syncTag
            )
        }
        Text(
            text = capLine,
            color = if (eff.syncedFromFirmware) p.spotText else p.ink3,
            style = Mc02TextStyles.codeTag
        )
    }
}

private data class Stage0BannerColors(
    val accent: Color,
    val badgeFill: Color,
    val badgeInk: Color,
    val bg: Color,
    val borderColor: Color
)

/**
 * Shared 3-state Stage-0 Auto-PreCrouch pose badge + optional low-voltage pre-launch warning.
 * Used in Strategy Tab 05 (OLED card) and StandupGuide Step 02/03.
 */
@Composable
fun Stage0PoseStatusBanner(
    poseEval: Stage0PoseEvaluation,
    batteryVoltageV: Float?,
    onOledSurface: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val colors = when (poseEval.poseClass) {
        Stage0PoseClass.CROUCH_DIRECT_RL, Stage0PoseClass.FLAT_STAGE0_READY -> Stage0BannerColors(
            accent = p.spot,
            badgeFill = p.spot,
            badgeInk = p.spotInk,
            bg = if (onOledSurface) Color(0xFF0A1A13) else p.passSurface,
            borderColor = p.spot.copy(alpha = 0.72f)
        )
        Stage0PoseClass.OUT_OF_BOUNDS -> Stage0BannerColors(
            accent = p.danger,
            badgeFill = p.danger,
            badgeInk = Color.White,
            bg = if (onOledSurface) Color(0xFF240B10) else p.faultSurface,
            borderColor = p.danger
        )
        Stage0PoseClass.WAITING -> Stage0BannerColors(
            accent = if (onOledSurface) Color(0xFF626C7E) else p.ink3,
            badgeFill = if (onOledSurface) Color(0xFF282C36) else p.surfaceRaised,
            badgeInk = if (onOledSurface) Color(0xFFD0D7E2) else p.ink2,
            bg = if (onOledSurface) Color(0xFF101319) else p.surfaceRaised,
            borderColor = if (onOledSurface) Color(0xFF2A2F3A) else p.matrixLine
        )
    }
    val (accent, badgeFill, badgeInk, bg, borderColor) = colors
    val titleInk = if (onOledSurface) Color(0xFFF5F7FA) else p.ink
    val detailInk = when {
        poseEval.poseClass == Stage0PoseClass.OUT_OF_BOUNDS -> p.danger
        onOledSurface -> Color(0xFF9CA6B8)
        else -> p.ink2
    }
    val lowBattery = batteryVoltageV != null && batteryVoltageV < BridgeProtocol.PRELAUNCH_RECOMMENDED_BATTERY_V

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Mc02ShapeTokens.KeyChipShape)
            .background(bg, Mc02ShapeTokens.KeyChipShape)
            .border(1.dp, borderColor, Mc02ShapeTokens.KeyChipShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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
                OrbitCircleAnchor(size = 7.dp, color = accent)
                Text(
                    text = poseEval.headline,
                    color = titleInk,
                    style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
                )
            }
            StatusBlock(
                text = poseEval.badgeShort,
                fillColor = badgeFill,
                textColor = badgeInk,
                showDot = false
            )
        }
        Text(
            text = poseEval.detail,
            color = detailInk,
            style = Mc02TextStyles.codeTag
        )
        if (lowBattery && batteryVoltageV != null) {
            Text(
                text = "⚠ 电池电压 %.2f V 偏低（建议 ≥23.0 V 起立，防止峰值压降掉电）".format(Locale.ROOT, batteryVoltageV),
                color = p.amber,
                style = Mc02TextStyles.codeTag
            )
        }
    }
}

/**
 * Shared 6s / 8s / 10s timed-run duration selector placed right alongside P0..P5 and 0x0D launch controls.
 */
@Composable
fun LaunchDurationPresetRow(
    selectedSec: Int,
    onSelectSec: (Int) -> Unit,
    onOledSurface: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "定时时长",
            color = if (onOledSurface) Color(0xFF9CA6B8) else p.ink2,
            style = Mc02TextStyles.microLabel
        )
        listOf(6, 8, 10).forEach { sec ->
            SegmentedKeyChip(
                label = "${sec}s",
                selected = selectedSec == sec,
                onClick = { onSelectSec(sec) },
                minHeight = 36.dp,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
