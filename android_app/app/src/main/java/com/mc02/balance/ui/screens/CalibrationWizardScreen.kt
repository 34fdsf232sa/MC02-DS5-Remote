package com.mc02.balance.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.kinematics.ImuAxisSolver
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.ui.components.SectionCard
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.theme.AmberWarn
import com.mc02.balance.ui.theme.BgCardElevated
import com.mc02.balance.ui.theme.BorderSubtle
import com.mc02.balance.ui.theme.CrimsonDanger
import com.mc02.balance.ui.theme.CyanAccent
import com.mc02.balance.ui.theme.EmeraldOk
import com.mc02.balance.ui.theme.TextPrimary
import com.mc02.balance.ui.theme.TextSecondary
import com.mc02.balance.ui.theme.VioletAccent
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalibrationWizardScreen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    var activeStep by remember { mutableIntStateOf(0) }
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

    val stepTitles = listOf(
        "1.总线体检",
        "2.IMU轴向",
        "3.四髋零点",
        "4.双轮极性",
        "5.吊架试车"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Wizard Step Bar
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            stepTitles.forEachIndexed { index, label ->
                val selected = activeStep == index
                val bg = if (selected) CyanAccent else BgCardElevated
                val fg = if (selected) Color.Black else TextPrimary
                Row(
                    modifier = Modifier
                        .background(bg, RoundedCornerShape(8.dp))
                        .border(1.dp, if (selected) CyanAccent else BorderSubtle, RoundedCornerShape(8.dp))
                        .clickable { activeStep = index }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (t.isArmed && activeStep != 4) {
            SectionCard(
                title = "安全互锁提示：底盘当前处于解锁态 (ARMED)",
                subtitle = "所有传感器轴向、关节零点与电调映射校准仅允许在安全锁定态执行。点击右上角【急停】或下方锁定按钮后再校准。",
                accent = AmberWarn
            ) {
                Button(
                    onClick = { viewModel.setArmTeleop(false) },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberWarn, contentColor = Color.Black)
                ) {
                    Text("立即锁定为零力矩校准模式", fontWeight = FontWeight.Bold)
                }
            }
        }

        when (activeStep) {
            // ================= STEP 1: PRE-FLIGHT SENSOR CHECK =================
            0 -> {
                SectionCard(
                    title = "步骤 1 / 5：CAN 总线、6 路电机与板载 BMI088 零增益体检",
                    subtitle = "点击【零增益轮询】向 FDCAN1/2/3 下发 kp=0, kd=0, tau=0 查询帧，只读取编码器角度与温度，绝不产生电机力矩。"
                ) {
                    Button(
                        onClick = viewModel::pingSensors,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black)
                    ) {
                        Text("发送零增益编码器轮询 (0x02 PING_SENSORS)", fontWeight = FontWeight.Bold)
                    }

                    // BMI088 check
                    val accOk = t.isImuOnline && t.accNormMps2 in 8.5f..11.2f
                    CheckItemRow(
                        name = "板载 BMI088 (SPI2 500Hz)",
                        detail = "online=${t.isImuOnline} | |a|=%.2f m/s² (预期 ~9.81)".format(t.accNormMps2),
                        ok = accOk
                    )

                    // 4 Xiaomi CyberGear / TieDan hips
                    for (i in 0..3) {
                        val online = t.isHipMotorOnline(i)
                        CheckItemRow(
                            name = "髋关节 ${BridgeProtocol.HIP_NAMES[i]}",
                            detail = if (online) {
                                "在线 · 原始 p=%.3f rad · 模型 q=%.3f rad".format(t.pHipRawRad[i], t.qHipRad[i])
                            } else {
                                "无 0x006 反馈（点击上方零增益轮询或检查 24V / CAN 线）"
                            },
                            ok = online
                        )
                    }

                    // 2 DJI M3508 wheels
                    CheckItemRow(
                        name = "左驱动轮 M3508 (ESC ID=${t.leftWheelEscId}, 符号=${if (t.leftWheelSign > 0) "+1" else "-1"})",
                        detail = if (t.isWheelMotorOnline(0)) "在线 (0x20${t.leftWheelEscId}) · dq=%.2f rad/s".format(t.dqWheelRadS[0]) else "未收到 0x20${t.leftWheelEscId} 反馈",
                        ok = t.isWheelMotorOnline(0)
                    )
                    CheckItemRow(
                        name = "右驱动轮 M3508 (ESC ID=${t.rightWheelEscId}, 符号=${if (t.rightWheelSign > 0) "+1" else "-1"})",
                        detail = if (t.isWheelMotorOnline(1)) "在线 (0x20${t.rightWheelEscId}) · dq=%.2f rad/s".format(t.dqWheelRadS[1]) else "未收到 0x20${t.rightWheelEscId} 反馈",
                        ok = t.isWheelMotorOnline(1)
                    )

                    val allPass = accOk && t.areHipsOnline && t.areWheelsOnline
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = if (allPass) "全部 7 项硬件在线通过" else "存在离线传感器，请核对供电",
                            color = if (allPass) EmeraldOk else AmberWarn
                        )
                        Button(onClick = { activeStep = 1 }) {
                            Text("下一步：IMU 轴向 →")
                        }
                    }
                }
            }

            // ================= STEP 2: IMU AXIS AUTO-SOLVER & LEVEL =================
            1 -> {
                val curCfg = ImuAxisSolver.unpack(t.imuAxisCode)
                SectionCard(
                    title = "步骤 2 / 5：BMI088 安装轴向自动识别与静止水平校准",
                    subtitle = "与 MuJoCo 训练环境严格对齐：机体系 +X 向前、+Y 向左、+Z 向上。当前生效轴向：${curCfg?.formatLabel() ?: t.imuAxisCode}"
                ) {
                    // Live attitude & UpInBody verification box
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BgCardElevated, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "实时姿态: Roll=%+.1f°  Pitch=%+.1f°  Yaw=%+.1f°".format(t.rollDeg, t.pitchDeg, t.yawDeg),
                            color = CyanAccent,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "UpInBody=[%+.2f, %+.2f, %+.2f]  Gyro=[%+.2f, %+.2f, %+.2f] rad/s".format(
                                t.upInBody[0], t.upInBody[1], t.upInBody[2],
                                t.gyroRadS[0], t.gyroRadS[1], t.gyroRadS[2]
                            ),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        CheckItemRow(
                            name = "准则 A：水平直立时 up_z ≈ +1.00",
                            detail = "当前 up_z = %+.3f".format(t.upInBody[2]),
                            ok = t.upInBody[2] > 0.94f
                        )
                        CheckItemRow(
                            name = "准则 B：手压车头低头时 Pitch > 0° 且 up_x < 0",
                            detail = "当前 Pitch = %+.1f°, up_x = %+.3f".format(t.pitchDeg, t.upInBody[0]),
                            ok = t.pitchDeg > 8f && t.upInBody[0] < -0.14f
                        )
                        CheckItemRow(
                            name = "准则 C：车身向右倾斜时 Roll > 0° 且 up_y > 0",
                            detail = "当前 Roll = %+.1f°, up_y = %+.3f".format(t.rollDeg, t.upInBody[1]),
                            ok = t.rollDeg > 8f && t.upInBody[1] > 0.14f
                        )
                    }

                    Text("方式一：两步静态重力自动解算安装旋转 (无需查原理图)", color = EmeraldOk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = viewModel::captureImuPose1Level,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (state.pose1LevelSensorAcc != null) "1.水平已采 ✓" else "1.采集水平直立",
                                color = if (state.pose1LevelSensorAcc != null) EmeraldOk else TextPrimary,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = viewModel::captureImuPose2NoseDownAndSolve,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("2.车头低头30°解算", color = CyanAccent, fontSize = 12.sp)
                        }
                    }

                    state.imuSolveResult?.let { res ->
                        if (res.ok && res.config != null) {
                            Button(
                                onClick = { viewModel.applyImuAxisCode(res.config.code) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk, contentColor = Color.Black)
                            ) {
                                Text("一键写入解算轴向 ${res.config.formatLabel()} 并重校准", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }

                    Text("方式二：手动选择 48 态轴向编码 & 静止陀螺零偏校准", color = VioletAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = { manualAxisCode = (manualAxisCode + 47) % 48 }) {
                            Text("-1")
                        }
                        Text(
                            text = ImuAxisSolver.unpack(manualAxisCode)?.formatLabel() ?: "#$manualAxisCode",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        OutlinedButton(onClick = { manualAxisCode = (manualAxisCode + 1) % 48 }) {
                            Text("+1")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.applyImuAxisCode(manualAxisCode) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("写入手动轴向 #$manualAxisCode", fontSize = 12.sp)
                        }
                        Button(
                            onClick = viewModel::calibrateImuStationary,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black)
                        ) {
                            Text("静止校准陀螺与水平", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = { activeStep = 2 }) {
                            Text("下一步：四髋零点 →")
                        }
                    }
                }
            }

            // ================= STEP 3: FOUR-HIP STANDING ZERO =================
            2 -> {
                SectionCard(
                    title = "步骤 3 / 5：四路小米髋关节名义站姿零点捕获与微调",
                    subtitle = "将底盘置于标定架名义站姿（前髋 +0.425 rad / +24.4°，后髋 -0.225 rad / -12.9°），点击一键捕获即可自动反推四路编码器零点偏移。"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = viewModel::pingSensors,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("刷新编码器读数", fontSize = 12.sp)
                        }
                        Button(
                            onClick = viewModel::captureHipNominalStandingZero,
                            modifier = Modifier.weight(1.3f),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk, contentColor = Color.Black)
                        ) {
                            Text("按当前站姿捕获名义零点", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    for (i in 0..3) {
                        val nom = BridgeProtocol.NOMINAL_HIPS_RAD[i]
                        val errMrad = ((t.qHipRad[i] - nom) * 1000f).toInt()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BgCardElevated, RoundedCornerShape(10.dp))
                                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = BridgeProtocol.HIP_NAMES[i],
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                StatusPill(
                                    text = "误差 %+d mrad".format(errMrad),
                                    color = if (abs(errMrad) <= 35) EmeraldOk else AmberWarn
                                )
                            }
                            Text(
                                text = "原始 p=%+.3f | 偏移 off=%+d mrad | 模型 q=%+.3f (名义 %+.3f)".format(
                                    t.pHipRawRad[i],
                                    state.hipOffsetsMrad[i],
                                    t.qHipRad[i],
                                    nom
                                ),
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(-20, -5, +5, +20).forEach { delta ->
                                    OutlinedButton(
                                        onClick = { viewModel.nudgeHipZeroOffset(i, delta) },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                                    ) {
                                        Text("%+d mrad".format(delta), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.applyHipZeroPreset(clearToRaw = false) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("恢复实车预设零点", color = CyanAccent, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { viewModel.applyHipZeroPreset(clearToRaw = true) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("清零偏移(原始角)", color = AmberWarn, fontSize = 12.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = { activeStep = 3 }) {
                            Text("下一步：双轮极性 →")
                        }
                    }
                }
            }

            // ================= STEP 4: WHEEL ESC ID & POLARITY =================
            3 -> {
                SectionCard(
                    title = "步骤 4 / 5：M3508 双轮电调 ID 分配与前进正方向验证",
                    subtitle = "核对准则：车辆悬空时，用手向前拨动左轮应有 dq_L > 0，向前拨动右轮应有 dq_R > 0。若为负值请一键翻转对应极性。"
                ) {
                    WheelConfigSelector(
                        label = "左轮 M3508",
                        selectedEsc = stagedLeftEsc,
                        sign = stagedLeftSign,
                        liveSpeedRadS = t.dqWheelRadS[0],
                        onSelectEsc = { stagedLeftEsc = it },
                        onToggleSign = { stagedLeftSign = -stagedLeftSign }
                    )

                    WheelConfigSelector(
                        label = "右轮 M3508",
                        selectedEsc = stagedRightEsc,
                        sign = stagedRightSign,
                        liveSpeedRadS = t.dqWheelRadS[1],
                        onSelectEsc = { stagedRightEsc = it },
                        onToggleSign = { stagedRightSign = -stagedRightSign }
                    )

                    val conflict = stagedLeftEsc == stagedRightEsc
                    if (conflict) {
                        Text("错误：左右轮电调 ESC ID 不能相同！", color = CrimsonDanger, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            viewModel.applyWheelMap(stagedLeftEsc, stagedRightEsc, stagedLeftSign, stagedRightSign)
                        },
                        enabled = !conflict,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black)
                    ) {
                        Text(
                            text = "写入轮映射: L=ESC$stagedLeftEsc(${if (stagedLeftSign > 0) "+1" else "-1"}), R=ESC$stagedRightEsc(${if (stagedRightSign > 0) "+1" else "-1"})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = { activeStep = 4 }) {
                            Text("下一步：吊架试车 →")
                        }
                    }
                }
            }

            // ================= STEP 5: TETHERED LOW-GAIN TRIAL =================
            4 -> {
                SectionCard(
                    title = "步骤 5 / 5：保护吊架低增益闭环试运行与 DS5 遥控解锁",
                    subtitle = "首次上电闭环强烈建议先设 25%~40% 力矩增益并在吊绳保护下运行 2 秒定时试车，确认平衡收敛方向无误后再逐步升至 100%。",
                    accent = EmeraldOk
                ) {
                    val readyForRun = t.isImuOnline && t.areHipsOnline && t.areWheelsOnline && t.upInBody[2] > 0.75f
                    CheckItemRow(
                        name = "试车前自动安全联锁检查",
                        detail = "IMU=${t.isImuOnline} · 四髋=${t.areHipsOnline} · 双轮=${t.areWheelsOnline} · cos(tilt)=%.2f (>0.75)".format(t.upInBody[2]),
                        ok = readyForRun
                    )

                    Text("1. 选择安全力矩总增益 (当前 ${t.torqueScalePct}%):", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(25, 40, 60, 80, 100).forEach { pct ->
                            val active = abs(t.torqueScalePct - pct) <= 3
                            OutlinedButton(
                                onClick = { viewModel.applyTorqueScale(pct) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (active) CyanAccent.copy(alpha = 0.22f) else Color.Transparent
                                )
                            ) {
                                Text("$pct%", color = if (active) CyanAccent else TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }

                    Text("2. 吊架原地定时试运行 (到期或倾角超限自动失能停机):", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.startTetheredTimedRun(durationMs = 2000) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black)
                        ) {
                            Text("试运行 2.0 秒", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { viewModel.startTetheredTimedRun(durationMs = 4000) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = VioletAccent, contentColor = Color.Black)
                        ) {
                            Text("试运行 4.0 秒", fontWeight = FontWeight.Bold)
                        }
                    }

                    Text("3. 正式交由 DualSense 手柄 L1 死区键控制:", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Button(
                        onClick = { viewModel.setArmTeleop(!t.isArmed) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (t.isArmed) CrimsonDanger else EmeraldOk,
                            contentColor = if (t.isArmed) Color.White else Color.Black
                        )
                    ) {
                        Text(
                            text = if (t.isArmed) "已解锁待命 — 点击立即上锁停机" else "解锁底盘 (按住 DS5 L1 使能平衡闭环)",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun CheckItemRow(name: String, detail: String, ok: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCardElevated, RoundedCornerShape(8.dp))
            .border(1.dp, if (ok) EmeraldOk.copy(alpha = 0.35f) else BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(text = detail, color = TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        StatusPill(text = if (ok) "PASS" else "WAIT", color = if (ok) EmeraldOk else AmberWarn)
    }
}

@Composable
private fun WheelConfigSelector(
    label: String,
    selectedEsc: Int,
    sign: Int,
    liveSpeedRadS: Float,
    onSelectEsc: (Int) -> Unit,
    onToggleSign: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCardElevated, RoundedCornerShape(10.dp))
            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            val forwardOk = liveSpeedRadS > 0.4f
            val reverseWarn = liveSpeedRadS < -0.4f
            StatusPill(
                text = "实测 dq = %+.2f rad/s".format(liveSpeedRadS) + when {
                    forwardOk -> " (前进方向正确 ✓)"
                    reverseWarn -> " (反向！请点翻转)"
                    else -> ""
                },
                color = when {
                    forwardOk -> EmeraldOk
                    reverseWarn -> CrimsonDanger
                    else -> CyanAccent
                }
            )
        }

        LinearProgressIndicator(
            progress = { ((liveSpeedRadS + 15f) / 30f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (liveSpeedRadS >= 0f) EmeraldOk else CrimsonDanger
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            (1..4).forEach { id ->
                val chosen = selectedEsc == id
                OutlinedButton(
                    onClick = { onSelectEsc(id) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (chosen) CyanAccent.copy(alpha = 0.25f) else Color.Transparent
                    )
                ) {
                    Text("ESC$id", color = if (chosen) CyanAccent else TextSecondary, fontSize = 11.sp)
                }
            }
            Button(
                onClick = onToggleSign,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (sign > 0) EmeraldOk else AmberWarn,
                    contentColor = Color.Black
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(if (sign > 0) "极性 +1" else "极性 -1", fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
        }
    }
}
