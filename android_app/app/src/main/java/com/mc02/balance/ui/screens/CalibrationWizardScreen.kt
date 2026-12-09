package com.mc02.balance.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.kinematics.ImuAxisSolver
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.ui.components.BidirectionalGaugeBar
import com.mc02.balance.ui.components.ChecklistRow
import com.mc02.balance.ui.components.InstrumentModuleCard
import com.mc02.balance.ui.components.InterlockHazardBanner
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.components.TactileKeyButton
import com.mc02.balance.ui.components.TelemetryMetricCell
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BgPanel
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.CanvasDeep
import com.mc02.balance.ui.theme.DangerSurface
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.MintSurface
import com.mc02.balance.ui.theme.SignalAmber
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.ui.theme.SignalDanger
import com.mc02.balance.ui.theme.SignalMint
import com.mc02.balance.ui.theme.SignalViolet
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import kotlin.math.abs

@Composable
fun CalibrationWizardScreen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    var activeStep by rememberSaveable { mutableIntStateOf(0) }
    val t = state.telemetry

    // Local wheel map staging synchronized when telemetry config changes
    var stagedLeftEsc by remember { mutableIntStateOf(t.leftWheelEscId) }
    var stagedRightEsc by remember { mutableIntStateOf(t.rightWheelEscId) }
    var stagedLeftSign by remember { mutableIntStateOf(t.leftWheelSign) }
    var stagedRightSign by remember { mutableIntStateOf(t.rightWheelSign) }
    var manualAxisCode by remember { mutableIntStateOf(t.imuAxisCode) }

    LaunchedEffect(t.leftWheelEscId, t.rightWheelEscId, t.leftWheelSign, t.rightWheelSign) {
        stagedLeftEsc = t.leftWheelEscId
        stagedRightEsc = t.rightWheelEscId
        stagedLeftSign = t.leftWheelSign
        stagedRightSign = t.rightWheelSign
    }
    LaunchedEffect(t.imuAxisCode) {
        manualAxisCode = t.imuAxisCode
    }

    // Live hardware verification indicators for step rail top accent bars
    val step1Ready = t.isImuOnline && (t.accNormMps2 in 8.5f..11.2f) && t.areHipsOnline && t.areWheelsOnline
    val step2Ready = t.isImuOnline && t.upInBody[2] > 0.94f
    val step3Ready = t.areHipsOnline && (0..3).all {
        abs(((t.qHipRad[it] - BridgeProtocol.NOMINAL_HIPS_RAD[it]) * 1000f).toInt()) <= 35
    }
    val step4Ready = t.areWheelsOnline && (t.leftWheelEscId != t.rightWheelEscId)
    val step5Ready = t.isImuOnline && t.areHipsOnline && t.areWheelsOnline && t.upInBody[2] > 0.75f
    val stepVerified = listOf(step1Ready, step2Ready, step3Ready, step4Ready, step5Ready)

    val stepItems = listOf(
        "01" to "总线",
        "02" to "IMU",
        "03" to "零点",
        "04" to "轮极",
        "05" to "试车"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Mc02Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.ModuleSpacing)
    ) {
        // Single-row 5-column segmented calibration step rail
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Mc02Dimens.RadiusKey))
                .background(BgPanel)
                .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey)),
            horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            stepItems.forEachIndexed { idx, (code, label) ->
                val selected = activeStep == idx
                val verified = stepVerified[idx]
                val topAccent = when {
                    selected -> SignalCyan
                    verified -> SignalMint
                    else -> BorderHairline
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(if (selected) BgCell else BgPanel)
                        .clickable { activeStep = idx },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .background(topAccent)
                    )
                    Column(
                        modifier = Modifier.padding(vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = code,
                            color = when {
                                selected -> SignalCyan
                                verified -> SignalMint
                                else -> InkMuted
                            },
                            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = label,
                            color = if (selected) InkPrimary else InkSecondary,
                            style = Mc02TextStyles.labelUi.copy(fontSize = 11.sp),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // High-contrast ARMED safety interlock warning for Steps 1..4
        if (t.isArmed && activeStep != 4) {
            InterlockHazardBanner(
                title = "底盘处于解锁态 (ARMED) · 禁止写入校准参数",
                detail = "传感器轴向、四髋零点与双轮电调映射仅允许在安全锁定态写入。请先一键锁定或点击右上角急停。",
                actionLabel = "立即锁定为零力矩校准模式",
                onAction = { viewModel.setArmTeleop(false) }
            )
        }

        val writeAreaAlpha = if (t.isArmed && activeStep != 4) 0.62f else 1f

        when (activeStep) {
            // ================= STEP 1: PRE-FLIGHT SENSOR CHECK =================
            0 -> {
                InstrumentModuleCard(
                    indexTag = "01/05",
                    title = "CAN 总线与传感器零增益体检",
                    microTag = "0x02 PING_SENSORS",
                    subtitle = "向 FDCAN1/2/3 下发 kp=0, kd=0, tau=0 零力矩轮询帧，仅核对 BMI088、4 路小米髋关节与 2 路 M3508 编码器及在线状态。",
                    accent = SignalCyan
                ) {
                    TactileKeyButton(
                        text = "发送零增益编码器轮询 (0x02 PING)",
                        sublabel = "ZERO-TORQUE BUS PROBE",
                        onClick = viewModel::pingSensors,
                        accent = SignalCyan,
                        filled = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val accOk = t.isImuOnline && t.accNormMps2 in 8.5f..11.2f
                    ChecklistRow(
                        name = "板载 BMI088 (SPI2 500Hz)",
                        detail = "online=${t.isImuOnline} | |a|=%.2f m/s² [8.5..11.2]".format(t.accNormMps2),
                        ok = accOk
                    )

                    for (i in 0..3) {
                        val online = t.isHipMotorOnline(i)
                        ChecklistRow(
                            name = "髋关节 ${BridgeProtocol.HIP_NAMES[i]}",
                            detail = if (online) {
                                "p=%+.3f rad | q=%+.3f rad".format(t.pHipRawRad[i], t.qHipRad[i])
                            } else {
                                "无 0x006 反馈（点击轮询或检查 24V / CAN 线）"
                            },
                            ok = online
                        )
                    }

                    ChecklistRow(
                        name = "左驱动轮 M3508 (ESC${t.leftWheelEscId}, ${if (t.leftWheelSign > 0) "+1" else "-1"})",
                        detail = if (t.isWheelMotorOnline(0)) {
                            "0x20${t.leftWheelEscId} 在线 · dq=%+.2f rad/s".format(t.dqWheelRadS[0])
                        } else {
                            "未收到 0x20${t.leftWheelEscId} 反馈"
                        },
                        ok = t.isWheelMotorOnline(0)
                    )
                    ChecklistRow(
                        name = "右驱动轮 M3508 (ESC${t.rightWheelEscId}, ${if (t.rightWheelSign > 0) "+1" else "-1"})",
                        detail = if (t.isWheelMotorOnline(1)) {
                            "0x20${t.rightWheelEscId} 在线 · dq=%+.2f rad/s".format(t.dqWheelRadS[1])
                        } else {
                            "未收到 0x20${t.rightWheelEscId} 反馈"
                        },
                        ok = t.isWheelMotorOnline(1)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = if (step1Ready) "7/7 硬件在线通过" else "存在离线传感器",
                            color = if (step1Ready) SignalMint else SignalAmber,
                            showDot = true,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(end = 8.dp)
                        )
                        TactileKeyButton(
                            text = "下一步：IMU 轴向 →",
                            onClick = { activeStep = 1 },
                            accent = SignalCyan,
                            filled = false,
                            minHeight = 48.dp
                        )
                    }
                }
            }

            // ================= STEP 2: IMU AXIS AUTO-SOLVER & LEVEL =================
            1 -> {
                val curCfg = ImuAxisSolver.unpack(t.imuAxisCode)
                InstrumentModuleCard(
                    indexTag = "02/05",
                    title = "BMI088 安装轴向与水平校准",
                    microTag = "AXIS #${t.imuAxisCode}",
                    subtitle = "对齐 MuJoCo 机体系 (+X 前 / +Y 左 / +Z 上)。当前生效：${curCfg?.formatLabel() ?: "#${t.imuAxisCode}"}",
                    accent = SignalCyan
                ) {
                    // 3-column live attitude tabular matrix
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TelemetryMetricCell(
                            label = "ROLL",
                            value = "%+06.1f".format(t.rollDeg),
                            unit = "DEG",
                            valueColor = SignalCyan,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricCell(
                            label = "PITCH",
                            value = "%+06.1f".format(t.pitchDeg),
                            unit = "DEG",
                            valueColor = SignalMint,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricCell(
                            label = "YAW",
                            value = "%+06.1f".format(t.yawDeg),
                            unit = "DEG",
                            valueColor = SignalViolet,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // UpInBody & Gyro raw well
                    Text(
                        text = "UpInBody [%+.2f,%+.2f,%+.2f]\nGyro     [%+.2f,%+.2f,%+.2f] r/s".format(
                            t.upInBody[0], t.upInBody[1], t.upInBody[2],
                            t.gyroRadS[0], t.gyroRadS[1], t.gyroRadS[2]
                        ),
                        color = InkSecondary,
                        style = Mc02TextStyles.captionMono,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CanvasDeep, RoundedCornerShape(Mc02Dimens.RadiusKey))
                            .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )

                    ChecklistRow(
                        name = "准则 A：水平直立 up_z ≈ +1.00",
                        detail = "up_z = %+.3f (> +0.94)".format(t.upInBody[2]),
                        ok = t.upInBody[2] > 0.94f
                    )
                    ChecklistRow(
                        name = "准则 B：压车头低头 Pitch > 0° 且 up_x < 0",
                        detail = "Pitch=%+.1f° | up_x=%+.3f".format(t.pitchDeg, t.upInBody[0]),
                        ok = t.pitchDeg > 8f && t.upInBody[0] < -0.14f
                    )
                    ChecklistRow(
                        name = "准则 C：车身右倾 Roll > 0° 且 up_y > 0",
                        detail = "Roll=%+.1f° | up_y=%+.3f".format(t.rollDeg, t.upInBody[1]),
                        ok = t.rollDeg > 8f && t.upInBody[1] > 0.14f
                    )

                    HorizontalDivider(thickness = 1.dp, color = BorderHairline)

                    // Method 1: Two-Pose Static Gravity Auto-Solver
                    Text(
                        text = "AUTO-SOLVER // 方式一：两步静态重力自动解算 (免查原理图)",
                        color = SignalMint,
                        style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val p1Done = state.pose1LevelSensorAcc != null
                        TactileKeyButton(
                            text = if (p1Done) "1.水平已采 ✓" else "1.采水平直立",
                            sublabel = "POSE A LEVEL",
                            onClick = viewModel::captureImuPose1Level,
                            accent = if (p1Done) SignalMint else InkPrimary,
                            filled = false,
                            modifier = Modifier.weight(1f)
                        )
                        TactileKeyButton(
                            text = "2.低头30°解算",
                            sublabel = "POSE B PITCH+",
                            onClick = viewModel::captureImuPose2NoseDownAndSolve,
                            accent = SignalCyan,
                            filled = false,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    state.imuSolveResult?.let { res ->
                        if (res.ok && res.config != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MintSurface, RoundedCornerShape(Mc02Dimens.RadiusKey))
                                    .border(1.dp, SignalMint, RoundedCornerShape(Mc02Dimens.RadiusKey))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = res.config.formatLabel(),
                                        color = SignalMint,
                                        style = Mc02TextStyles.metricCompact,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    StatusPill(
                                        text = "置信度 ${(res.confidence * 100f).toInt()}%",
                                        color = SignalMint
                                    )
                                }
                                TactileKeyButton(
                                    text = "一键写入解算轴向并重校准",
                                    onClick = { viewModel.applyImuAxisCode(res.config.code) },
                                    accent = SignalMint,
                                    filled = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = BorderHairline)

                    // Method 2: Manual 48-State Selector & Stationary Gyro Calibration
                    Text(
                        text = "MANUAL 48-STATE // 方式二：手动轴向编码 & 静止陀螺零偏校准",
                        color = SignalViolet,
                        style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TactileKeyButton(
                            text = "-1",
                            onClick = { manualAxisCode = (manualAxisCode + 47) % 48 },
                            accent = SignalViolet,
                            filled = false,
                            minHeight = 48.dp
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(CanvasDeep, RoundedCornerShape(Mc02Dimens.RadiusKey))
                                .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ImuAxisSolver.unpack(manualAxisCode)?.formatLabel() ?: "#$manualAxisCode",
                                color = InkPrimary,
                                style = Mc02TextStyles.captionMono.copy(fontWeight = FontWeight.Bold),
                                textAlign = TextAlign.Center
                            )
                        }
                        TactileKeyButton(
                            text = "+1",
                            onClick = { manualAxisCode = (manualAxisCode + 1) % 48 },
                            accent = SignalViolet,
                            filled = false,
                            minHeight = 48.dp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TactileKeyButton(
                            text = "写入手动 #$manualAxisCode",
                            onClick = { viewModel.applyImuAxisCode(manualAxisCode) },
                            accent = SignalViolet,
                            filled = false,
                            modifier = Modifier.weight(1f)
                        )
                        TactileKeyButton(
                            text = "静止校准陀螺/水平",
                            onClick = viewModel::calibrateImuStationary,
                            accent = SignalCyan,
                            filled = true,
                            modifier = Modifier.weight(1.1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TactileKeyButton(
                            text = "下一步：四髋零点 →",
                            onClick = { activeStep = 2 },
                            accent = SignalCyan,
                            filled = false,
                            minHeight = 48.dp
                        )
                    }
                }
            }

            // ================= STEP 3: FOUR-HIP STANDING ZERO =================
            2 -> {
                InstrumentModuleCard(
                    indexTag = "03/05",
                    title = "四路小米髋关节站姿零点捕获",
                    microTag = "NOMINAL +0.425 / -0.225",
                    subtitle = "将底盘置于标定架名义站姿（前髋 +0.425 rad / +24.4°，后髋 -0.225 rad / -12.9°），一键捕获反推编码器零偏；绿区代表 ±35 mrad 合格带。",
                    accent = SignalMint
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TactileKeyButton(
                            text = "刷新编码器",
                            onClick = viewModel::pingSensors,
                            accent = SignalCyan,
                            filled = false,
                            modifier = Modifier.weight(0.9f)
                        )
                        TactileKeyButton(
                            text = "捕获名义站姿零点",
                            sublabel = "0x05 ZERO_HIPS",
                            onClick = viewModel::captureHipNominalStandingZero,
                            accent = SignalMint,
                            filled = true,
                            modifier = Modifier.weight(1.3f)
                        )
                    }

                    for (i in 0..3) {
                        val nom = BridgeProtocol.NOMINAL_HIPS_RAD[i]
                        val errMrad = ((t.qHipRad[i] - nom) * 1000f).toInt()
                        val inBand = abs(errMrad) <= 35
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BgCell, RoundedCornerShape(Mc02Dimens.RadiusKey))
                                .border(
                                    1.dp,
                                    if (inBand) SignalMint.copy(alpha = 0.35f) else BorderHairline,
                                    RoundedCornerShape(Mc02Dimens.RadiusKey)
                                )
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = BridgeProtocol.HIP_NAMES[i],
                                    color = InkPrimary,
                                    style = Mc02TextStyles.labelUi
                                )
                                StatusPill(
                                    text = "误差 %+d mrad".format(errMrad),
                                    color = if (inBand) SignalMint else SignalAmber
                                )
                            }

                            BidirectionalGaugeBar(
                                value = errMrad.toFloat(),
                                maxAbs = 120f,
                                toleranceBandAbs = 35f
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(CanvasDeep, RoundedCornerShape(Mc02Dimens.RadiusTag))
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("p=%+.3f".format(t.pHipRawRad[i]), color = InkSecondary, style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp))
                                Text("off=%+dm".format(state.hipOffsetsMrad[i]), color = SignalCyan, style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp))
                                Text("q=%+.3f".format(t.qHipRad[i]), color = InkPrimary, style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp))
                                Text("nom=%+.2f".format(nom), color = InkMuted, style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp))
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(writeAreaAlpha),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                listOf(-20, -5, +5, +20).forEach { delta ->
                                    SegmentedKeyChip(
                                        label = "%+d".format(delta),
                                        selected = false,
                                        onClick = { viewModel.nudgeHipZeroOffset(i, delta) },
                                        accent = SignalCyan,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TactileKeyButton(
                            text = "恢复实车预设零点",
                            onClick = { viewModel.applyHipZeroPreset(clearToRaw = false) },
                            accent = SignalCyan,
                            filled = false,
                            modifier = Modifier.weight(1f)
                        )
                        TactileKeyButton(
                            text = "清零偏移(原始角)",
                            onClick = { viewModel.applyHipZeroPreset(clearToRaw = true) },
                            accent = SignalAmber,
                            filled = false,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TactileKeyButton(
                            text = "下一步：双轮极性 →",
                            onClick = { activeStep = 3 },
                            accent = SignalCyan,
                            filled = false,
                            minHeight = 48.dp
                        )
                    }
                }
            }

            // ================= STEP 4: WHEEL ESC ID & POLARITY =================
            3 -> {
                InstrumentModuleCard(
                    indexTag = "04/05",
                    title = "M3508 双轮电调 ID 与前进极性",
                    microTag = "0x08 WHEEL_MAP",
                    subtitle = "悬空手推校验：向前拨动左轮应有 dq_L > 0，向前拨动右轮应有 dq_R > 0（进度条向右亮绿）。若向左亮红请翻转对应极性。",
                    accent = SignalCyan
                ) {
                    WheelConfigCard(
                        label = "左轮 M3508",
                        selectedEsc = stagedLeftEsc,
                        sign = stagedLeftSign,
                        liveSpeedRadS = t.dqWheelRadS[0],
                        onSelectEsc = { stagedLeftEsc = it },
                        onToggleSign = { stagedLeftSign = -stagedLeftSign }
                    )

                    WheelConfigCard(
                        label = "右轮 M3508",
                        selectedEsc = stagedRightEsc,
                        sign = stagedRightSign,
                        liveSpeedRadS = t.dqWheelRadS[1],
                        onSelectEsc = { stagedRightEsc = it },
                        onToggleSign = { stagedRightSign = -stagedRightSign }
                    )

                    val conflict = stagedLeftEsc == stagedRightEsc
                    if (conflict) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DangerSurface, RoundedCornerShape(Mc02Dimens.RadiusKey))
                                .border(1.dp, SignalDanger, RoundedCornerShape(Mc02Dimens.RadiusKey))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(text = "CONFLICT", color = SignalDanger, filled = true)
                            Text(
                                text = "左右轮电调 ESC ID 不能相同！",
                                color = SignalDanger,
                                style = Mc02TextStyles.labelUi
                            )
                        }
                    }

                    TactileKeyButton(
                        text = "写入轮映射 L=ESC$stagedLeftEsc(${if (stagedLeftSign > 0) "+1" else "-1"}) · R=ESC$stagedRightEsc(${if (stagedRightSign > 0) "+1" else "-1"})",
                        onClick = {
                            viewModel.applyWheelMap(stagedLeftEsc, stagedRightEsc, stagedLeftSign, stagedRightSign)
                        },
                        enabled = !conflict,
                        accent = SignalCyan,
                        filled = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TactileKeyButton(
                            text = "下一步：吊架试车 →",
                            onClick = { activeStep = 4 },
                            accent = SignalCyan,
                            filled = false,
                            minHeight = 48.dp
                        )
                    }
                }
            }

            // ================= STEP 5: TETHERED LOW-GAIN TRIAL =================
            4 -> {
                InstrumentModuleCard(
                    indexTag = "05/05",
                    title = "保护吊架低增益试车与遥控解锁",
                    microTag = "TETHERED TRIAL // ARM",
                    subtitle = "首次闭环强烈建议先设 25%~40% 力矩增益并在吊绳保护下运行 2.0s 定时试车，确认平衡收敛方向无误后再逐步升至 100%。",
                    accent = SignalMint,
                    showLeftStripe = t.isArmed
                ) {
                    ChecklistRow(
                        name = "试车前自动安全联锁检查",
                        detail = "IMU=${t.isImuOnline} · 四髋=${t.areHipsOnline} · 双轮=${t.areWheelsOnline} · cos=%.2f (>0.75)".format(t.upInBody[2]),
                        ok = step5Ready
                    )

                    // 1) Torque scale presets
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "1. 安全力矩总增益预设",
                            color = InkPrimary,
                            style = Mc02TextStyles.labelUi
                        )
                        StatusPill(
                            text = "MCU ${t.torqueScalePct}%",
                            color = if (t.torqueScalePct <= 40) SignalAmber else SignalCyan
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        listOf(25, 40, 60, 80, 100).forEach { pct ->
                            val active = abs(t.torqueScalePct - pct) <= 3
                            SegmentedKeyChip(
                                label = "$pct%",
                                selected = active,
                                onClick = { viewModel.applyTorqueScale(pct) },
                                accent = if (pct <= 40) SignalAmber else SignalCyan,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = BorderHairline)

                    // 2) Tethered timed runs
                    Text(
                        text = "2. 吊架原地定时闭环试运行 (到期或倾角超限自动失能)",
                        color = InkPrimary,
                        style = Mc02TextStyles.labelUi
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TactileKeyButton(
                            text = "试运行 2.0 秒",
                            sublabel = "TIMED 2000MS",
                            onClick = { viewModel.startTetheredTimedRun(durationMs = 2000) },
                            accent = SignalCyan,
                            filled = true,
                            modifier = Modifier.weight(1f)
                        )
                        TactileKeyButton(
                            text = "试运行 4.0 秒",
                            sublabel = "TIMED 4000MS",
                            onClick = { viewModel.startTetheredTimedRun(durationMs = 4000) },
                            accent = SignalViolet,
                            filled = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = BorderHairline)

                    // 3) Master Arm / Disarm control
                    Text(
                        text = "3. 正式交由 DualSense 手柄 L1 死区键控制",
                        color = InkPrimary,
                        style = Mc02TextStyles.labelUi
                    )
                    TactileKeyButton(
                        text = if (t.isArmed) "已解锁待命 — 点击立即上锁停机" else "解锁底盘 (按住 DS5 L1 使能闭环)",
                        sublabel = if (t.isArmed) "ARMED · TAP TO DISARM" else "SAFE LOCKED · TAP TO ARM",
                        onClick = { viewModel.setArmTeleop(!t.isArmed) },
                        accent = if (t.isArmed) SignalDanger else SignalMint,
                        filled = true,
                        minHeight = 54.dp,
                        contentColorOverride = if (t.isArmed) Color.White else Color(0xFF041D0E),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun WheelConfigCard(
    label: String,
    selectedEsc: Int,
    sign: Int,
    liveSpeedRadS: Float,
    onSelectEsc: (Int) -> Unit,
    onToggleSign: () -> Unit
) {
    val forwardOk = liveSpeedRadS > 0.4f
    val reverseWarn = liveSpeedRadS < -0.4f
    val statusColor = when {
        forwardOk -> SignalMint
        reverseWarn -> SignalDanger
        else -> SignalCyan
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCell, RoundedCornerShape(Mc02Dimens.RadiusKey))
            .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, color = InkPrimary, style = Mc02TextStyles.labelUi, maxLines = 1, modifier = Modifier.padding(end = 8.dp))
            StatusPill(
                text = "dq=%+.2f".format(liveSpeedRadS) + when {
                    forwardOk -> " 正向 ✓"
                    reverseWarn -> " 反向! 请翻转"
                    else -> " rad/s"
                },
                color = statusColor,
                modifier = Modifier.weight(1f, fill = false)
            )
        }

        // Centered bidirectional velocity gauge (-15 .. 0 .. +15 rad/s)
        BidirectionalGaugeBar(
            value = liveSpeedRadS,
            maxAbs = 15f,
            positiveColor = SignalMint,
            negativeColor = SignalDanger
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("-15 REV", color = InkMuted, style = Mc02TextStyles.microLabel.copy(fontSize = 9.sp))
            Text("0.0", color = InkSecondary, style = Mc02TextStyles.microLabel.copy(fontSize = 9.sp))
            Text("+15 FWD", color = InkMuted, style = Mc02TextStyles.microLabel.copy(fontSize = 9.sp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            (1..4).forEach { id ->
                SegmentedKeyChip(
                    label = "ESC$id",
                    selected = selectedEsc == id,
                    onClick = { onSelectEsc(id) },
                    accent = SignalCyan,
                    modifier = Modifier.weight(1f)
                )
            }
            TactileKeyButton(
                text = if (sign > 0) "+1" else "-1",
                sublabel = "极性",
                onClick = onToggleSign,
                accent = if (sign > 0) SignalMint else SignalAmber,
                filled = true,
                minHeight = 48.dp
            )
        }
    }
}
