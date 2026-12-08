package com.mc02.balance.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlin.math.roundToInt

@Composable
fun RlConsoleScreen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val t = state.telemetry
    var torqueSliderPct by remember { mutableFloatStateOf(t.torqueScalePct.toFloat()) }
    var vxLimit by remember { mutableFloatStateOf(state.teleopMaxVx) }
    var wzLimit by remember { mutableFloatStateOf(state.teleopMaxWz) }
    var dzLimit by remember { mutableFloatStateOf(state.teleopMaxDz) }

    LaunchedEffect(t.torqueScalePct) {
        torqueSliderPct = t.torqueScalePct.toFloat()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1) Dual X-CUBE-AI Policy Model & MIT Execution Switcher
        SectionCard(
            title = "1. X-CUBE-AI 策略网络与关节 MIT 闭环模式切换",
            subtitle = "STM32H723 同时驻留两套硬浮点策略权重，仅允许在未解锁安全态切换。"
        ) {
            Text("强化学习策略网络选择:", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isFull = t.isFullModel
                Button(
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = false, pureTorqueMit = t.isPureTorqueMit) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!isFull) CyanAccent else BgCardElevated,
                        contentColor = if (!isFull) Color.Black else TextPrimary
                    )
                ) {
                    Column {
                        Text("chassis_actor", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("5×25D=125D 纯底盘", fontSize = 10.sp)
                    }
                }

                Button(
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = true, pureTorqueMit = t.isPureTorqueMit) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isFull) VioletAccent else BgCardElevated,
                        contentColor = if (isFull) Color.Black else TextPrimary
                    )
                ) {
                    Column {
                        Text("full_actor", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("5×29D=145D 整车五地形", fontSize = 10.sp)
                    }
                }
            }

            Text("小米髋关节 MIT 执行方式:", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isTau = t.isPureTorqueMit
                Button(
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = t.isFullModel, pureTorqueMit = false) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!isTau) EmeraldOk else BgCardElevated,
                        contentColor = if (!isTau) Color.Black else TextPrimary
                    )
                ) {
                    Column {
                        Text("Impedance 阻抗", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("电机 20kHz FOC PD+前馈", fontSize = 10.sp)
                    }
                }

                Button(
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = t.isFullModel, pureTorqueMit = true) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isTau) AmberWarn else BgCardElevated,
                        contentColor = if (isTau) Color.Black else TextPrimary
                    )
                ) {
                    Column {
                        Text("Pure Torque 纯力矩", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("MCU 500Hz PD+速度包络", fontSize = 10.sp)
                    }
                }
            }
        }

        // 2) Live Torque Scale & Teleop Speed Limits
        SectionCard(
            title = "2. 安全力矩总增益与 DS5 遥控限幅在线调参",
            subtitle = "力矩总增益支持运行态实时下调；遥控限幅直接控制左杆前进 vx、右杆转向 wz 与扳机腿高 dz。",
            accent = EmeraldOk
        ) {
            Text(
                text = "安全力矩总增益 torque_scale: ${torqueSliderPct.roundToInt()}% (MCU 当前 ${t.torqueScalePct}%)",
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Slider(
                value = torqueSliderPct,
                onValueChange = { torqueSliderPct = it },
                onValueChangeFinished = { viewModel.applyTorqueScale(torqueSliderPct.roundToInt()) },
                valueRange = 0f..100f
            )

            Text(
                text = "满杆前进线速度 max_vx: %.2f m/s".format(vxLimit),
                color = TextSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Slider(
                value = vxLimit,
                onValueChange = { vxLimit = it },
                valueRange = 0.2f..2.2f
            )

            Text(
                text = "满杆偏航角速度 max_wz: %.2f rad/s".format(wzLimit),
                color = TextSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Slider(
                value = wzLimit,
                onValueChange = { wzLimit = it },
                valueRange = 0.5f..4.5f
            )

            Text(
                text = "扳机腿长调节幅度 max_dz: %.3f m".format(dzLimit),
                color = TextSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Slider(
                value = dzLimit,
                onValueChange = { dzLimit = it },
                valueRange = 0.0f..0.055f
            )

            Button(
                onClick = { viewModel.applyTeleopLimits(vxLimit, wzLimit, dzLimit) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black)
            ) {
                Text("下发 DS5 遥控速度与高度限幅 (0x0B)", fontWeight = FontWeight.Bold)
            }
        }

        // 3) Cortex-M7 DWT Inference Benchmark & Arm Master Control
        SectionCard(
            title = "3. STM32H7 Cortex-M7 DWT 推理基准测试与主控开关",
            subtitle = "500 Hz 控制内环周期预算为 2000 µs（策略推理 50 Hz 分频）。",
            accent = VioletAccent
        ) {
            val budgetRatio = (t.inferLastUs / 2000f).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "实时推理耗时: last=${t.inferLastUs} µs · peak=${t.inferMaxUs} µs",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
                StatusPill(
                    text = "占空 %.1f%%".format(budgetRatio * 100f),
                    color = if (budgetRatio < 0.25f) EmeraldOk else AmberWarn
                )
            }
            LinearProgressIndicator(
                progress = { budgetRatio },
                modifier = Modifier.fillMaxWidth().height(7.dp),
                color = VioletAccent
            )

            state.benchmarkResult?.let { b ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BgCardElevated, RoundedCornerShape(8.dp))
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("最近一次基准实测 (${b.modelLabel}, ${b.iterations} 次):", color = VioletAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "min = ${b.minUs} µs   avg = ${b.avgUs} µs   max = ${b.maxUs} µs",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            OutlinedButton(
                onClick = { viewModel.runInferenceBenchmark(100) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("运行 100 次 Cortex-M7 X-CUBE-AI 基准测试 (仅锁定态)", color = VioletAccent)
            }

            Button(
                onClick = { viewModel.setArmTeleop(!t.isArmed) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (t.isArmed) CrimsonDanger else EmeraldOk,
                    contentColor = if (t.isArmed) Color.White else Color.Black
                )
            ) {
                Text(
                    text = if (t.isArmed) "当前已解锁 (ARMED) — 点击立即锁定停机" else "解锁遥控待命 (按住 DS5 L1 激活闭环)",
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
