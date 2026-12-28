package com.mc02.balance.ui.components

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.CalibrationStep
import com.mc02.balance.viewmodel.SafetyGateUiState
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

/**
 * Jitter-free full-screen calibration wizard launched directly from Page 1 Home.
 * Driven strictly by [BalanceViewModel.navState] so 50 Hz telemetry never closes, blocks, or resets steps.
 */
@Composable
fun CalibrationWizardDialog(viewModel: BalanceViewModel) {
    val nav by viewModel.navState.collectAsState()
    val gate by viewModel.safetyGateState.collectAsState()
    if (!nav.calibrationWizardOpen) return

    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()

    Dialog(
        onDismissRequest = viewModel::closeCalibrationWizard,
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
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        ) {
            // Header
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
                        text = "校准向导 · 户外测试前核验",
                        color = p.ink,
                        style = Mc02TextStyles.titleModule,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "0x14 垂直标定 // 0x03 IMU 与符号 // P2·P3·P4 姿态裕度",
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
                        .clickable(role = Role.Button, onClick = viewModel::closeCalibrationWizard)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
            HorizontalDivider(thickness = hairline, color = p.matrixLine)

            // 3-step selector driven strictly by nav.calibrationStep
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    CalibrationStep.VERTICAL_SHIN_0X14 to "01 垂直标定",
                    CalibrationStep.IMU_SIGN_0X03 to "02 IMU/方向",
                    CalibrationStep.POSTURE_READINESS to "03 姿态/预蹲"
                ).forEach { (step, label) ->
                    SegmentedKeyChip(
                        label = label,
                        selected = nav.calibrationStep == step,
                        onClick = { viewModel.selectCalibrationStep(step) },
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            HorizontalDivider(thickness = hairline, color = p.matrixLine)

            // Body (leaf-collects 8 Hz uiState so header/tabs stay rock solid)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val state by viewModel.uiState.collectAsState()
                when (nav.calibrationStep) {
                    CalibrationStep.VERTICAL_SHIN_0X14 -> VerticalShinWizardStep(
                        state = state,
                        gate = gate,
                        viewModel = viewModel,
                        onNext = { viewModel.selectCalibrationStep(CalibrationStep.IMU_SIGN_0X03) }
                    )
                    CalibrationStep.IMU_SIGN_0X03 -> ImuSignWizardStep(
                        state = state,
                        gate = gate,
                        viewModel = viewModel,
                        onNext = { viewModel.selectCalibrationStep(CalibrationStep.POSTURE_READINESS) }
                    )
                    CalibrationStep.POSTURE_READINESS -> PostureReadinessWizardStep(
                        state = state,
                        onGoToStrategy = {
                            viewModel.closeCalibrationWizard()
                            viewModel.selectTab(4)
                        }
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Fixed bottom safety bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(thickness = hairline, color = p.matrixLine)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SecondaryKey(
                        text = "关闭",
                        onClick = viewModel::closeCalibrationWizard,
                        minHeight = 44.dp,
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryKey(
                        text = "失能",
                        onClick = { viewModel.armTeleopDirect(false) },
                        accent = p.amberInk,
                        minHeight = 44.dp,
                        modifier = Modifier.weight(1f)
                    )
                    DangerKey(
                        text = "急停",
                        onClick = viewModel::triggerEmergencyStop,
                        minHeight = 44.dp,
                        modifier = Modifier.weight(1.2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalShinWizardStep(
    state: BalanceUiState,
    gate: SafetyGateUiState,
    viewModel: BalanceViewModel,
    onNext: () -> Unit
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val freshHips = state.hasFreshTelemetry && t.areHipsOnline

    val (persistText, persistColor) = when (state.measuredZeroPersistState) {
        1 -> "Sector 7 Flash 已持久化（断电保留）" to p.mintInk
        2 -> "RAM 已更新，Flash 写入失败（重启需重标）" to p.danger
        0 -> "仅写入 RAM（旧固件未持久化）" to p.amberInk
        else -> "等待执行 0x14（新固件自动写入 Sector 7 Flash）" to p.ink3
    }

    Panel(
        index = 1,
        title = "小腿垂直标定",
        tag = "0x14 // SECTOR 7 FLASH",
        subtitle = "保持失能、松开 L1。在硬质水平地面正放车身（机腹导轮+双主轮贴地），用直角尺将左右膝轴到轮轴连线对齐垂线。"
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, if (state.measuredZeroPersistState == 1) p.mint else p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = "持久化状态：$persistText",
                color = persistColor,
                style = Mc02TextStyles.codeTag
            )
        }

        VerticalShinSchematic(
            telemetry = t,
            hasFreshTelemetry = state.hasFreshTelemetry,
            leftLegPose = state.leftLegPose,
            rightLegPose = state.rightLegPose
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            for (i in 0 until 4) {
                val measured = if (freshHips) String.format(Locale.ROOT, "%+.3f", t.qHipRad[i]) else "--"
                val refLabel = String.format(Locale.ROOT, "%+.3f", VERTICAL_SHIN_REF_HIPS_RAD[i])
                MatrixCell(
                    label = BridgeProtocol.HIP_NAMES[i].substringBefore(' '),
                    value = measured,
                    unit = refLabel,
                    valueColor = if (freshHips) p.ink else p.ink3,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecondaryKey(
                text = "预览候选零偏",
                sublabel = "0x14 op=2",
                enabled = gate.isDisarmedForCalibration && !state.measuredZeroPending,
                onClick = { viewModel.verticalHipCalibration(false) },
                minHeight = 48.dp,
                modifier = Modifier.weight(1f)
            )
            HoldToConfirmKey(
                text = "写入零偏 (Flash)",
                sublabel = "长按 1.2s · op=3",
                durationMs = 1200,
                enabled = gate.isDisarmedForCalibration && !state.measuredZeroPending,
                onConfirm = { viewModel.verticalHipCalibration(true) },
                minHeight = 48.dp,
                modifier = Modifier.weight(1.25f)
            )
        }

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

        PrimaryKey(
            text = "下一步：IMU 校准与 5 秒方向验证 ›",
            onClick = onNext,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ImuSignWizardStep(
    state: BalanceUiState,
    gate: SafetyGateUiState,
    viewModel: BalanceViewModel,
    onNext: () -> Unit
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val fresh = state.hasFreshTelemetry

    var verifyRunning by remember { mutableStateOf(false) }
    var remainSec by remember { mutableIntStateOf(0) }
    var peakPitchPos by remember { mutableFloatStateOf(0f) }
    var minUpX by remember { mutableFloatStateOf(0f) }
    var peakWheelLPos by remember { mutableFloatStateOf(0f) }
    var peakWheelRPos by remember { mutableFloatStateOf(0f) }

    val latestTelemetry by rememberUpdatedState(t)
    val latestFresh by rememberUpdatedState(fresh)

    LaunchedEffect(verifyRunning) {
        if (!verifyRunning) return@LaunchedEffect
        peakPitchPos = 0f
        minUpX = 0f
        peakWheelLPos = 0f
        peakWheelRPos = 0f
        val endMs = System.currentTimeMillis() + 5000L
        while (true) {
            val left = endMs - System.currentTimeMillis()
            if (left <= 0L) break
            remainSec = ((left + 999L) / 1000L).toInt().coerceIn(1, 5)
            if (latestFresh) {
                val cur = latestTelemetry
                if (cur.pitchDeg.isFinite()) peakPitchPos = maxOf(peakPitchPos, cur.pitchDeg)
                val upX = cur.upInBody.getOrElse(0) { 0f }
                if (upX.isFinite()) minUpX = minOf(minUpX, upX)
                val wL = cur.dqWheelRadS.getOrElse(0) { 0f }
                val wR = cur.dqWheelRadS.getOrElse(1) { 0f }
                if (wL.isFinite()) peakWheelLPos = maxOf(peakWheelLPos, wL)
                if (wR.isFinite()) peakWheelRPos = maxOf(peakWheelRPos, wR)
            }
            delay(100L)
        }
        remainSec = 0
        verifyRunning = false
    }

    val pitchSignPass = peakPitchPos > 3.0f && minUpX < -0.05f
    val wheelSignPass = peakWheelLPos > 0.5f && peakWheelRPos > 0.5f

    Panel(
        index = 2,
        title = "IMU 校准与 5 秒方向验证",
        tag = "0x03 // SIGN CHECK",
        subtitle = "先保持整机静止执行 0x03 陀螺零偏与水平校准，随后开启 5 秒验证：车头下压 (+X) 确认 pitch > 0、up_x < 0；前推双轮 (+X) 确认 dq_wheel > 0。"
    ) {
        HoldToConfirmKey(
            text = if (state.imuCalPending) "等待 0x03 应答..." else "执行 IMU 静止水平校准 [0x03]",
            sublabel = "长按 1.0s · 失能且保持静止",
            durationMs = 1000,
            enabled = gate.isDisarmedForCalibration && !state.imuCalPending,
            onConfirm = viewModel::calibrateImuStatic,
            modifier = Modifier.fillMaxWidth()
        )
        if (state.imuCalMessage.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(1.dp, if (state.imuCalMessage.contains("完成")) p.mint else p.amber)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(state.imuCalMessage, color = p.ink, style = Mc02TextStyles.bodyUi)
            }
        }

        HorizontalDivider(thickness = Mc02Dimens.hairlineDp(), color = p.matrixLine)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecondaryKey(
                text = if (verifyRunning) "采集中 · 剩余 ${remainSec}s" else "开始 5 秒方向验证",
                sublabel = if (verifyRunning) "请轻压车头并前推双轮" else "只读监测 10 Hz",
                ledColor = if (verifyRunning) p.amber else p.cobalt,
                enabled = fresh && !verifyRunning,
                onClick = { verifyRunning = true },
                minHeight = 46.dp,
                modifier = Modifier.weight(1f)
            )
        }

        // Live instantaneous readout
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            MatrixCell(
                label = "PITCH",
                value = if (fresh) String.format(Locale.ROOT, "%+.1f°", t.pitchDeg) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "UP_X",
                value = if (fresh) String.format(Locale.ROOT, "%+.3f", t.upInBody.getOrElse(0) { 0f }) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "W_L",
                value = if (fresh) String.format(Locale.ROOT, "%+.2f", t.dqWheelRadS.getOrElse(0) { 0f }) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "W_R",
                value = if (fresh) String.format(Locale.ROOT, "%+.2f", t.dqWheelRadS.getOrElse(1) { 0f }) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
        }

        // 5-second peak check results
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "+X 车头下压 (pitch>+3°, up_x<-0.05)",
                    color = p.ink2,
                    style = Mc02TextStyles.codeTag,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (pitchSignPass) {
                        String.format(Locale.ROOT, "PASS (%+.1f° / %+.2f)", peakPitchPos, minUpX)
                    } else {
                        String.format(Locale.ROOT, "待验证 (%+.1f° / %+.2f)", peakPitchPos, minUpX)
                    },
                    color = if (pitchSignPass) p.mintInk else p.amberInk,
                    style = Mc02TextStyles.codeTag
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "+X 前推滚轮 (dq_L, dq_R > +0.5 rad/s)",
                    color = p.ink2,
                    style = Mc02TextStyles.codeTag,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (wheelSignPass) {
                        String.format(Locale.ROOT, "PASS (%+.1f / %+.1f)", peakWheelLPos, peakWheelRPos)
                    } else {
                        String.format(Locale.ROOT, "待验证 (%+.1f / %+.1f)", peakWheelLPos, peakWheelRPos)
                    },
                    color = if (wheelSignPass) p.mintInk else p.amberInk,
                    style = Mc02TextStyles.codeTag
                )
            }
        }

        PrimaryKey(
            text = "下一步：P2 / P3 / P4 姿态裕度检查 ›",
            onClick = onNext,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PostureReadinessWizardStep(
    state: BalanceUiState,
    onGoToStrategy: () -> Unit
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val fresh = state.hasFreshTelemetry && t.attitudeValid && t.isImuOnline
    val upZ = t.upInBody.getOrElse(2) { Float.NaN }
    val tiltDeg = if (fresh) BridgeProtocol.tiltDegFromUpZ(upZ) else Float.NaN
    val freshHips = state.hasFreshTelemetry && t.areHipsOnline && t.qHipRad.size == 4
    val foldL = if (freshHips) 0.325f - (t.qHipRad[0] - t.qHipRad[1]) / 2f else Float.NaN
    val foldR = if (freshHips) 0.325f - (t.qHipRad[2] - t.qHipRad[3]) / 2f else Float.NaN
    val foldReady = freshHips && foldL in 0.45f..0.86f && foldR in 0.45f..0.86f

    Panel(
        index = 3,
        title = "姿态裕度与自动预蹲准备",
        tag = "P2 / P3 / P4 // STAGE-0",
        subtitle = "实时对照各档位启动倾角门限，不再用旧版 P2 单一 20° / 0.940 门限硬挡 P3/P4。"
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            MatrixCell(
                label = "TILT",
                value = if (fresh && tiltDeg.isFinite()) String.format(Locale.ROOT, "%.1f°", tiltDeg) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "ROLL",
                value = if (fresh) String.format(Locale.ROOT, "%+.1f°", t.rollDeg) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "PITCH",
                value = if (fresh) String.format(Locale.ROOT, "%+.1f°", t.pitchDeg) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "UP_Z",
                value = if (fresh && upZ.isFinite()) String.format(Locale.ROOT, "%.3f", upZ) else "--",
                valueColor = if (fresh) p.ink else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
        }

        // 3 side-by-side margin cards for P2 / P3 / P4
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                GroundSafeProfile.P2_STAND6_SAFE,
                GroundSafeProfile.P3_STAND8_STD,
                GroundSafeProfile.P4_STAND8_FULL
            ).forEach { prof ->
                val ok = fresh && BridgeProtocol.isTiltWithinProfile(upZ, prof)
                val marginDeg = if (fresh && tiltDeg.isFinite()) prof.startTiltDeg - tiltDeg else Float.NaN
                val borderCol = when {
                    !fresh -> p.matrixLine
                    ok -> p.mint
                    else -> p.danger
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(p.surfaceRaised)
                        .border(1.dp, borderCol)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "${prof.code.uppercase()} · ≤${prof.startTiltDeg.toInt()}°",
                        color = p.ink,
                        style = Mc02TextStyles.labelUi.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = String.format(Locale.ROOT, "up_z≥%.3f", prof.startMinUpZ),
                        color = p.ink3,
                        style = Mc02TextStyles.microLabel
                    )
                    Text(
                        text = when {
                            !fresh || !marginDeg.isFinite() -> "WAIT"
                            ok -> String.format(Locale.ROOT, "READY %+.1f°", marginDeg)
                            else -> String.format(Locale.ROOT, "超限 %+.1f°", marginDeg)
                        },
                        color = when {
                            !fresh -> p.ink3
                            ok -> p.mintInk
                            else -> p.danger
                        },
                        style = Mc02TextStyles.codeTag.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Fold window strip
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, if (foldReady) p.mint else p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = if (freshHips) {
                    String.format(
                        Locale.ROOT,
                        "双侧折叠量 L=%.2f / R=%.2f · 目标 [0.45, 0.86] · %s",
                        foldL, foldR, if (foldReady) "已收腿到位" else "请对称收腿"
                    )
                } else {
                    "双侧折叠量：等待四髋反馈（目标 [0.45, 0.86]）"
                },
                color = when {
                    !freshHips -> p.ink3
                    foldReady -> p.mintInk
                    else -> p.amberInk
                },
                style = Mc02TextStyles.codeTag
            )
        }

        // Reserved slot for upcoming firmware Stage-0 Auto-PreCrouch
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Stage-0 Auto-PreCrouch 自动预蹲（预留）",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi.copy(fontSize = 12.sp)
                )
                StatusBlock(
                    text = "SOON",
                    fillColor = p.surface,
                    textColor = p.ink3,
                    borderColor = p.matrixLine
                )
            }
            Text(
                text = "待车端固件合入 Stage-0 自动预蹲后，此处将提供一键对称收腿入口，无需垫高后部或手工摆腿。",
                color = p.ink3,
                style = Mc02TextStyles.bodyUi
            )
        }

        PrimaryKey(
            text = "完成校准 · 前往 05 策略页选择 P0..P5 启动",
            ledColor = p.mint,
            onClick = onGoToStrategy,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
