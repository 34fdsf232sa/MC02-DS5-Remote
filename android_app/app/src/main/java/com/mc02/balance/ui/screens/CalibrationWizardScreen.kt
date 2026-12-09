package com.mc02.balance.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.kinematics.ImuAxisSolver
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.ui.components.BidirectionalGauge
import com.mc02.balance.ui.components.ChecklistRow
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.HoldToConfirmKey
import com.mc02.balance.ui.components.InterlockStrip
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PixelArrowRight
import com.mc02.balance.ui.components.PixelNumeral
import com.mc02.balance.ui.components.PressInvertIndication
import com.mc02.balance.ui.components.PrimaryKey
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.ToggleKey
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import kotlin.math.abs

@Composable
fun CalibrationWizardScreen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val widthClass = LocalMc02WidthClass.current
    var activeStep by rememberSaveable { mutableIntStateOf(0) }
    val t = state.telemetry

    // Local wheel map staging synchronized when telemetry config changes
    var stagedLeftEsc by remember { mutableIntStateOf(t.leftWheelEscId) }
    var stagedRightEsc by remember { mutableIntStateOf(t.rightWheelEscId) }
    var stagedLeftSign by remember { mutableIntStateOf(t.leftWheelSign) }
    var stagedRightSign by remember { mutableIntStateOf(t.rightWheelSign) }
    var manualAxisCode by remember { mutableIntStateOf(t.imuAxisCode) }
    var rightHandedOnly by rememberSaveable { mutableStateOf(true) }

    val rhCodes = remember { ImuAxisSolver.allProperRightHandedConfigs().map { it.code } }

    LaunchedEffect(t.leftWheelEscId, t.rightWheelEscId, t.leftWheelSign, t.rightWheelSign) {
        stagedLeftEsc = t.leftWheelEscId
        stagedRightEsc = t.rightWheelEscId
        stagedLeftSign = t.leftWheelSign
        stagedRightSign = t.rightWheelSign
    }
    LaunchedEffect(t.imuAxisCode) {
        manualAxisCode = t.imuAxisCode
    }

    // Live hardware verification indicators for step rail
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
            .background(p.bg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ModuleIndexBand(
                index = "02",
                title = "五步校准向导",
                tag = "CALIBRATION // 5-STEP WIZARD"
            )

            // 5-Step Pixel StepRail (Pin 2 cobalt + lime active block, exposed matrix)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .exposedMatrix(cols = 5, rows = 1, lineColor = p.matrixLine)
            ) {
                stepItems.forEachIndexed { idx, (code, label) ->
                    val isSelected = activeStep == idx
                    val verified = stepVerified[idx]
                    val interactionSource = remember { MutableInteractionSource() }
                    val topBar = when {
                        isSelected -> p.lime
                        verified -> p.mint
                        else -> Color.Transparent
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Mc02Dimens.MinTouch)
                            .background(if (isSelected) p.cobalt else Color.Transparent)
                            .semantics {
                                role = Role.Tab
                                selected = isSelected
                            }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = PressInvertIndication(p.ink),
                                onClick = { activeStep = idx }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(Mc02Dimens.ActiveBar)
                                .background(topBar)
                        )
                        Column(
                            modifier = Modifier.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            PixelNumeral(
                                text = code,
                                cell = 2.5.dp,
                                color = when {
                                    isSelected -> p.lime
                                    verified -> p.mintInk
                                    else -> p.ink3
                                }
                            )
                            Text(
                                text = label,
                                color = if (isSelected) Color.White else p.ink2,
                                style = Mc02TextStyles.labelUi.copy(fontSize = 11.sp),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
        }

        // High-contrast ARMED safety interlock warning for Steps 1..4
        if (t.isArmed && activeStep != 4) {
            InterlockStrip(
                title = "底盘处于解锁态 (ARMED) · 禁止写入校准参数",
                detail = "传感器轴向、四髋零点与双轮电调映射仅允许在安全锁定态写入。请先一键锁定或点击右上角急停。",
                actionLabel = "立即锁定为零力矩校准模式",
                onAction = { viewModel.setArmTeleop(false) }
            )
        }

        val writeAreaAlpha = if (t.isArmed && activeStep != 4) 0.58f else 1f

        when (activeStep) {
            // ================= STEP 1: PRE-FLIGHT SENSOR CHECK =================
            0 -> {
                Panel(
                    index = 1,
                    title = "CAN 总线与传感器零增益体检",
                    tag = "0x02 PING_SENSORS",
                    subtitle = "向 FDCAN1/2/3 下发 kp=0, kd=0, tau=0 零力矩轮询帧，仅核对 BMI088、4 路小米髋关节与 2 路 M3508 编码器及在线状态。"
                ) {
                    PrimaryKey(
                        text = "发送零增益编码器轮询 (0x02 PING)",
                        sublabel = "ZERO-TORQUE BUS PROBE",
                        onClick = viewModel::pingSensors,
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

                    StatusBlock(
                        text = if (step1Ready) "7/7 硬件在线通过" else "存在离线传感器",
                        fillColor = if (step1Ready) p.mint else p.amber,
                        textColor = Color.Black,
                        showDot = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    NextStepKey(
                        text = "下一步：IMU 轴向",
                        onClick = { activeStep = 1 }
                    )
                }
            }

            // ================= STEP 2: IMU AXIS AUTO-SOLVER & LEVEL =================
            1 -> {
                val curCfg = ImuAxisSolver.unpack(t.imuAxisCode)
                Panel(
                    index = 2,
                    title = "BMI088 安装轴向与水平校准",
                    tag = "AXIS #${t.imuAxisCode}",
                    subtitle = "对齐 MuJoCo 机体系 (+X 前 / +Y 左 / +Z 上)。当前生效：${curCfg?.formatLabel() ?: "#${t.imuAxisCode}"}"
                ) {
                    // 3-column live attitude matrix
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surfaceRaised)
                            .exposedMatrix(cols = 3, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
                    ) {
                        MatrixCell(
                            label = "ROLL",
                            value = "%+06.1f".format(t.rollDeg),
                            unit = "DEG",
                            valueColor = p.cobaltInk,
                            valueStyle = Mc02TextStyles.telemetryLarge,
                            modifier = Modifier.weight(1f)
                        )
                        MatrixCell(
                            label = "PITCH",
                            value = "%+06.1f".format(t.pitchDeg),
                            unit = "DEG",
                            valueColor = p.mintInk,
                            valueStyle = Mc02TextStyles.telemetryLarge,
                            modifier = Modifier.weight(1f)
                        )
                        MatrixCell(
                            label = "YAW",
                            value = "%+06.1f".format(t.yawDeg),
                            unit = "DEG",
                            valueColor = p.cad3,
                            valueStyle = Mc02TextStyles.telemetryLarge,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // UpInBody & Gyro readout well
                    Text(
                        text = "UpInBody [%+.2f,%+.2f,%+.2f]\nGyro     [%+.2f,%+.2f,%+.2f] r/s".format(
                            t.upInBody[0], t.upInBody[1], t.upInBody[2],
                            t.gyroRadS[0], t.gyroRadS[1], t.gyroRadS[2]
                        ),
                        color = p.ink2,
                        style = Mc02TextStyles.codeTag,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surfaceRaised)
                            .border(1.dp, p.matrixLine)
                            .padding(horizontal = 8.dp, vertical = 7.dp)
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

                    HorizontalDivider(thickness = hairline, color = p.matrixLine)

                    // Method 1: Two-Pose Static Gravity Auto-Solver
                    Text(
                        text = "AUTO-SOLVER // 方式一：两步静态重力自动解算 (免查原理图)",
                        color = p.mintInk,
                        style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val p1Done = state.pose1LevelSensorAcc != null
                        SecondaryKey(
                            text = if (p1Done) "1.水平已采 ✓" else "1.采水平直立",
                            sublabel = "POSE A LEVEL",
                            accent = if (p1Done) p.mintInk else p.ink,
                            ledColor = if (p1Done) p.mint else null,
                            onClick = viewModel::captureImuPose1Level,
                            modifier = Modifier.weight(1f)
                        )
                        SecondaryKey(
                            text = "2.低头30°解算",
                            sublabel = "POSE B PITCH+",
                            accent = p.cobaltInk,
                            onClick = viewModel::captureImuPose2NoseDownAndSolve,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    state.imuSolveResult?.let { res ->
                        if (res.ok && res.config != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(p.surfaceRaised)
                                    .border(1.5.dp, p.mint)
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
                                        color = p.mintInk,
                                        style = Mc02TextStyles.metricCompact,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    StatusBlock(
                                        text = "置信度 ${(res.confidence * 100f).toInt()}%",
                                        fillColor = p.mint,
                                        textColor = Color.Black
                                    )
                                }
                                PrimaryKey(
                                    text = "一键写入解算轴向并重校准",
                                    onClick = { viewModel.applyImuAxisCode(res.config.code) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = hairline, color = p.matrixLine)

                    // Method 2: Manual Stepper with Right-Handed 24-State Filter
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "MANUAL // 手动轴向编码 & 静止校准",
                            color = p.ink2,
                            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        SegmentedKeyChip(
                            label = if (rightHandedOnly) "仅右手系 24" else "全部 48 态",
                            selected = rightHandedOnly,
                            onClick = { rightHandedOnly = !rightHandedOnly },
                            accent = p.cobalt,
                            minHeight = 36.dp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SecondaryKey(
                            text = "-1",
                            onClick = {
                                manualAxisCode = if (rightHandedOnly) {
                                    val idx = rhCodes.indexOf(manualAxisCode)
                                    if (idx >= 0) rhCodes[(idx - 1 + rhCodes.size) % rhCodes.size] else rhCodes.first()
                                } else {
                                    (manualAxisCode + 47) % 48
                                }
                            },
                            accent = p.cobaltInk,
                            minHeight = Mc02Dimens.MinTouch
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = Mc02Dimens.MinTouch)
                                .background(p.surfaceRaised)
                                .border(1.dp, p.matrixLine)
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ImuAxisSolver.unpack(manualAxisCode)?.formatLabel() ?: "#$manualAxisCode",
                                color = p.ink,
                                style = Mc02TextStyles.codeTag.copy(fontWeight = FontWeight.Bold),
                                textAlign = TextAlign.Center
                            )
                        }
                        SecondaryKey(
                            text = "+1",
                            onClick = {
                                manualAxisCode = if (rightHandedOnly) {
                                    val idx = rhCodes.indexOf(manualAxisCode)
                                    if (idx >= 0) rhCodes[(idx + 1) % rhCodes.size] else rhCodes.first()
                                } else {
                                    (manualAxisCode + 1) % 48
                                }
                            },
                            accent = p.cobaltInk,
                            minHeight = Mc02Dimens.MinTouch
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SecondaryKey(
                            text = "写入手动 #$manualAxisCode",
                            onClick = { viewModel.applyImuAxisCode(manualAxisCode) },
                            accent = p.cobaltInk,
                            minHeight = Mc02Dimens.PrimaryKey,
                            modifier = Modifier.weight(1f)
                        )
                        PrimaryKey(
                            text = "静止校准陀螺/水平",
                            onClick = viewModel::calibrateImuStationary,
                            modifier = Modifier.weight(1.1f)
                        )
                    }

                    NextStepKey(
                        text = "下一步：四髋零点",
                        onClick = { activeStep = 2 }
                    )
                }
            }

            // ================= STEP 3: FOUR-HIP STANDING ZERO =================
            2 -> {
                Panel(
                    index = 3,
                    title = "四路小米髋关节站姿零点捕获",
                    tag = "NOMINAL +0.425 / -0.225",
                    subtitle = "将底盘置于标定架名义站姿（前髋 +0.425 rad / +24.4°，后髋 -0.225 rad / -12.9°），一键捕获反推编码器零偏；斜纹绿区代表 ±35 mrad 合格带。"
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SecondaryKey(
                            text = "刷新编码器",
                            onClick = viewModel::pingSensors,
                            minHeight = Mc02Dimens.PrimaryKey,
                            modifier = Modifier.weight(0.9f)
                        )
                        PrimaryKey(
                            text = "捕获名义站姿零点",
                            sublabel = "0x05 ZERO_HIPS",
                            onClick = viewModel::captureHipNominalStandingZero,
                            modifier = Modifier.weight(1.3f)
                        )
                    }

                    if (widthClass == Mc02WidthClass.COMPACT) {
                        for (i in 0..3) {
                            HipZeroCell(
                                hipIdx = i,
                                pRawRad = t.pHipRawRad[i],
                                qHipRad = t.qHipRad[i],
                                offsetMrad = state.hipOffsetsMrad[i],
                                writeAreaAlpha = writeAreaAlpha,
                                onNudge = { delta -> viewModel.nudgeHipZeroOffset(i, delta) }
                            )
                        }
                    } else {
                        for (row in 0..1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                for (col in 0..1) {
                                    val i = row * 2 + col
                                    HipZeroCell(
                                        hipIdx = i,
                                        pRawRad = t.pHipRawRad[i],
                                        qHipRad = t.qHipRad[i],
                                        offsetMrad = state.hipOffsetsMrad[i],
                                        writeAreaAlpha = writeAreaAlpha,
                                        onNudge = { delta -> viewModel.nudgeHipZeroOffset(i, delta) },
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
                        horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.DeadZone)
                    ) {
                        SecondaryKey(
                            text = "恢复实车预设零点",
                            onClick = { viewModel.applyHipZeroPreset(clearToRaw = false) },
                            minHeight = Mc02Dimens.PrimaryKey,
                            modifier = Modifier.weight(1f)
                        )
                        HoldToConfirmKey(
                            text = "清零偏移(原始角)",
                            sublabel = "HOLD 1.2S CLEAR",
                            durationMs = 1200,
                            fillColor = p.amber,
                            fillInkColor = Color.Black,
                            onConfirm = { viewModel.applyHipZeroPreset(clearToRaw = true) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    NextStepKey(
                        text = "下一步：双轮极性",
                        onClick = { activeStep = 3 }
                    )
                }
            }

            // ================= STEP 4: WHEEL ESC ID & POLARITY =================
            3 -> {
                Panel(
                    index = 4,
                    title = "M3508 双轮电调 ID 与前进极性",
                    tag = "0x08 WHEEL_MAP",
                    subtitle = "悬空手推校验：向前拨动左轮应有 dq_L > 0，向前拨动右轮应有 dq_R > 0（进度条向右亮绿）。若向左亮红请翻转对应极性。"
                ) {
                    if (widthClass == Mc02WidthClass.COMPACT) {
                        WheelConfigCell(
                            label = "左轮 M3508",
                            selectedEsc = stagedLeftEsc,
                            sign = stagedLeftSign,
                            liveSpeedRadS = t.dqWheelRadS[0],
                            onSelectEsc = { stagedLeftEsc = it },
                            onToggleSign = { stagedLeftSign = -stagedLeftSign }
                        )
                        WheelConfigCell(
                            label = "右轮 M3508",
                            selectedEsc = stagedRightEsc,
                            sign = stagedRightSign,
                            liveSpeedRadS = t.dqWheelRadS[1],
                            onSelectEsc = { stagedRightEsc = it },
                            onToggleSign = { stagedRightSign = -stagedRightSign }
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WheelConfigCell(
                                label = "左轮 M3508",
                                selectedEsc = stagedLeftEsc,
                                sign = stagedLeftSign,
                                liveSpeedRadS = t.dqWheelRadS[0],
                                onSelectEsc = { stagedLeftEsc = it },
                                onToggleSign = { stagedLeftSign = -stagedLeftSign },
                                modifier = Modifier.weight(1f)
                            )
                            WheelConfigCell(
                                label = "右轮 M3508",
                                selectedEsc = stagedRightEsc,
                                sign = stagedRightSign,
                                liveSpeedRadS = t.dqWheelRadS[1],
                                onSelectEsc = { stagedRightEsc = it },
                                onToggleSign = { stagedRightSign = -stagedRightSign },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    val conflict = stagedLeftEsc == stagedRightEsc
                    if (conflict) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(p.danger)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusBlock(text = "CONFLICT", fillColor = Color.Black, textColor = p.danger)
                            Text(
                                text = "左右轮电调 ESC ID 不能相同！",
                                color = Color.Black,
                                style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }

                    PrimaryKey(
                        text = "写入轮映射 L=ESC$stagedLeftEsc(${if (stagedLeftSign > 0) "+1" else "-1"}) · R=ESC$stagedRightEsc(${if (stagedRightSign > 0) "+1" else "-1"})",
                        onClick = {
                            viewModel.applyWheelMap(stagedLeftEsc, stagedRightEsc, stagedLeftSign, stagedRightSign)
                        },
                        enabled = !conflict,
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(writeAreaAlpha)
                    )

                    NextStepKey(
                        text = "下一步：吊架试车",
                        onClick = { activeStep = 4 }
                    )
                }
            }

            // ================= STEP 5: TETHERED LOW-GAIN TRIAL =================
            4 -> {
                Panel(
                    index = 5,
                    title = "保护吊架低增益试车与遥控解锁",
                    tag = "TETHERED TRIAL // ARM",
                    subtitle = "首次闭环强烈建议先设 25%~40% 力矩增益并在吊绳保护下运行 2.0s 定时试车，确认平衡收敛方向无误后再逐步升至 100%。"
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
                            color = p.ink,
                            style = Mc02TextStyles.labelUi
                        )
                        StatusBlock(
                            text = "MCU ${t.torqueScalePct}%",
                            fillColor = if (t.torqueScalePct <= 40) p.amber else p.mint,
                            textColor = Color.Black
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
                                accent = if (pct <= 40) p.amber else p.cobalt,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    HorizontalDivider(thickness = hairline, color = p.matrixLine)

                    // 2) Tethered timed runs (HoldToConfirmKey 1.2s safety gate)
                    Text(
                        text = "2. 吊架原地定时闭环试运行 (长按 1.2s 触发，到期或倾角超限自动失能)",
                        color = p.ink,
                        style = Mc02TextStyles.labelUi
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HoldToConfirmKey(
                            text = "试运行 2.0 秒",
                            sublabel = "HOLD 1.2S · 2000MS",
                            durationMs = 1200,
                            fillColor = p.cobalt,
                            fillInkColor = Color.White,
                            onConfirm = { viewModel.startTetheredTimedRun(durationMs = 2000) },
                            modifier = Modifier.weight(1f)
                        )
                        HoldToConfirmKey(
                            text = "试运行 4.0 秒",
                            sublabel = "HOLD 1.2S · 4000MS",
                            durationMs = 1200,
                            fillColor = p.violet,
                            fillInkColor = Color.White,
                            onConfirm = { viewModel.startTetheredTimedRun(durationMs = 4000) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HorizontalDivider(thickness = hairline, color = p.matrixLine)

                    // 3) Master Arm / Disarm control
                    Text(
                        text = "3. 正式交由 DualSense 手柄 L1 死区键控制",
                        color = p.ink,
                        style = Mc02TextStyles.labelUi
                    )
                    if (t.isArmed) {
                        DangerKey(
                            text = "已解锁待命 — 点击立即上锁停机",
                            sublabel = "ARMED · TAP TO DISARM",
                            onClick = { viewModel.setArmTeleop(false) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        HoldToConfirmKey(
                            text = "解锁底盘 (按住 DS5 L1 使能闭环)",
                            sublabel = "SAFE LOCKED · HOLD 1.2S TO ARM",
                            durationMs = 1200,
                            fillColor = p.amber,
                            fillInkColor = Color.Black,
                            onConfirm = { viewModel.setArmTeleop(true) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(Mc02Dimens.PanelGap))
    }
}

@Composable
private fun NextStepKey(
    text: String,
    onClick: () -> Unit
) {
    val p = Mc02Theme.palette
    SecondaryKey(
        text = text,
        onClick = onClick,
        accent = p.cobaltInk,
        minHeight = Mc02Dimens.MinTouch,
        trailing = {
            PixelArrowRight(cell = 2.dp, color = p.cobaltInk)
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun HipZeroCell(
    hipIdx: Int,
    pRawRad: Float,
    qHipRad: Float,
    offsetMrad: Int,
    writeAreaAlpha: Float,
    onNudge: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val nom = BridgeProtocol.NOMINAL_HIPS_RAD[hipIdx]
    val errMrad = ((qHipRad - nom) * 1000f).toInt()
    val inBand = abs(errMrad) <= 35

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(1.dp, if (inBand) p.mint else p.matrixLine)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = BridgeProtocol.HIP_NAMES[hipIdx],
                color = p.ink,
                style = Mc02TextStyles.labelUi
            )
            StatusBlock(
                text = "误差 %+d mrad".format(errMrad),
                fillColor = if (inBand) p.mint else p.amber,
                textColor = Color.Black
            )
        }

        BidirectionalGauge(
            value = errMrad.toFloat(),
            maxAbs = 120f,
            toleranceBandAbs = 35f
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("p=%+.3f".format(pRawRad), color = p.ink2, style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp))
            Text("off=%+dm".format(offsetMrad), color = p.cobaltInk, style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp))
            Text("q=%+.3f".format(qHipRad), color = p.ink, style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp))
            Text("nom=%+.2f".format(nom), color = p.ink3, style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp))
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
                    onClick = { onNudge(delta) },
                    accent = p.cobalt,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun WheelConfigCell(
    label: String,
    selectedEsc: Int,
    sign: Int,
    liveSpeedRadS: Float,
    onSelectEsc: (Int) -> Unit,
    onToggleSign: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val forwardOk = liveSpeedRadS > 0.4f
    val reverseWarn = liveSpeedRadS < -0.4f
    val badgeFill = when {
        forwardOk -> p.mint
        reverseWarn -> p.danger
        else -> p.knockout
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(1.dp, p.matrixLine)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = p.ink,
                style = Mc02TextStyles.labelUi,
                maxLines = 1,
                modifier = Modifier.padding(end = 8.dp)
            )
            StatusBlock(
                text = "dq=%+.2f".format(liveSpeedRadS) + when {
                    forwardOk -> " 正向 ✓"
                    reverseWarn -> " 反向! 请翻转"
                    else -> " rad/s"
                },
                fillColor = badgeFill,
                textColor = if (forwardOk || reverseWarn) Color.Black else p.onKnockout
            )
        }

        BidirectionalGauge(
            value = liveSpeedRadS,
            maxAbs = 15f,
            positiveColor = p.mint,
            negativeColor = p.danger
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("-15 REV", color = p.ink3, style = Mc02TextStyles.microLabel)
            Text("0.0", color = p.ink2, style = Mc02TextStyles.microLabel)
            Text("+15 FWD", color = p.ink3, style = Mc02TextStyles.microLabel)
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
                    accent = p.cobalt,
                    modifier = Modifier.weight(1f)
                )
            }
            ToggleKey(
                text = if (sign > 0) "+1" else "-1",
                sublabel = "极性",
                checked = sign > 0,
                onCheckedChange = { onToggleSign() },
                checkedFill = p.mint,
                checkedInk = Color.Black,
                minHeight = Mc02Dimens.MinTouch,
                modifier = Modifier.weight(1.25f)
            )
        }
    }
}
