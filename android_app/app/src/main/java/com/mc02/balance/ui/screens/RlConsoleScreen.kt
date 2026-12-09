package com.mc02.balance.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.FaderCapHalfWidth
import com.mc02.balance.ui.components.HairlineFader
import com.mc02.balance.ui.components.InstrumentModuleCard
import com.mc02.balance.ui.components.ScaleTickLabels
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.components.TactileKeyButton
import com.mc02.balance.ui.components.TelemetryMetricCell
import com.mc02.balance.ui.theme.AmberSurface
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.BorderStrong
import com.mc02.balance.ui.theme.CanvasDeep
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.SignalAmber
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.ui.theme.SignalDanger
import com.mc02.balance.ui.theme.SignalMint
import com.mc02.balance.ui.theme.SignalViolet
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import kotlin.math.abs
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

    val torqueUiPct = torqueSliderPct.roundToInt()
    val torqueUnsynced = abs(torqueUiPct - t.torqueScalePct) > 1
    val teleopDirty = abs(vxLimit - state.teleopMaxVx) > 0.01f ||
        abs(wzLimit - state.teleopMaxWz) > 0.01f ||
        abs(dzLimit - state.teleopMaxDz) > 0.001f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Mc02Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.ModuleSpacing)
    ) {
        // 01) Dual X-CUBE-AI Policy & MIT Hardware Selector Rack
        InstrumentModuleCard(
            indexTag = "01",
            title = "X-CUBE-AI 策略与 MIT 闭环模式",
            microTag = "STM32H723 // 0x09",
            subtitle = "MCU 同时驻留两套硬浮点权重，仅允许在未解锁安全态切换策略与 MIT 执行模式。",
            accent = SignalCyan
        ) {
            if (t.isArmed) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AmberSurface, RoundedCornerShape(Mc02Dimens.RadiusKey))
                        .border(1.dp, SignalAmber, RoundedCornerShape(Mc02Dimens.RadiusKey))
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(text = "LOCKED", color = SignalAmber, filled = true)
                    Text(
                        text = "运行态禁止切换策略 / MIT 模式，请先停机解锁护锁",
                        color = SignalAmber,
                        style = Mc02TextStyles.bodyUi.copy(fontSize = 11.5.sp),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val selectorAlpha = if (t.isArmed) 0.58f else 1f

            Text(
                text = "RL POLICY NETWORK // 强化学习策略网络",
                color = InkMuted,
                style = Mc02TextStyles.microLabel
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(selectorAlpha),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HardwareSelectorPad(
                    title = "chassis_actor",
                    spec = "5×25D = 125D",
                    desc = "纯底盘轮腿平衡",
                    selected = !t.isFullModel,
                    accent = SignalCyan,
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = false, pureTorqueMit = t.isPureTorqueMit) },
                    modifier = Modifier.weight(1f)
                )
                HardwareSelectorPad(
                    title = "full_actor",
                    spec = "5×29D = 145D",
                    desc = "整车五地形适应",
                    selected = t.isFullModel,
                    accent = SignalViolet,
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = true, pureTorqueMit = t.isPureTorqueMit) },
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "HIP ACTUATOR LOOP // 小米髋关节 MIT 执行方式",
                color = InkMuted,
                style = Mc02TextStyles.microLabel
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(selectorAlpha),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HardwareSelectorPad(
                    title = "Impedance 阻抗",
                    spec = "20kHz FOC",
                    desc = "电机内环 PD + 前馈",
                    selected = !t.isPureTorqueMit,
                    accent = SignalMint,
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = t.isFullModel, pureTorqueMit = false) },
                    modifier = Modifier.weight(1f)
                )
                HardwareSelectorPad(
                    title = "Pure Torque 纯力矩",
                    spec = "500Hz MCU",
                    desc = "主控 PD + 速度包络",
                    selected = t.isPureTorqueMit,
                    accent = SignalAmber,
                    onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = t.isFullModel, pureTorqueMit = true) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 02) Live Torque Scale Fader & Teleop Speed/Height Channel Strips
        InstrumentModuleCard(
            indexTag = "02",
            title = "安全力矩总增益与遥控限幅",
            microTag = "0x0A // 0x0B FADER",
            subtitle = "力矩总增益支持运行态实时下调；遥控限幅映射至左杆 vx、右杆 wz 与扳机腿高 dz。",
            accent = SignalMint
        ) {
            // Torque Gain Fader Block
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgCell, RoundedCornerShape(Mc02Dimens.RadiusKey))
                    .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("TORQUE_SCALE", color = InkMuted, style = Mc02TextStyles.microLabel)
                        Text("安全力矩总增益", color = InkPrimary, style = Mc02TextStyles.labelUi)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            text = "MCU ${t.torqueScalePct}%",
                            color = if (torqueUnsynced) SignalAmber else SignalMint
                        )
                        Text(
                            text = "%3d%%".format(torqueUiPct),
                            color = SignalCyan,
                            style = Mc02TextStyles.heroTelemetry.copy(fontSize = 20.sp, lineHeight = 22.sp)
                        )
                    }
                }

                HairlineFader(
                    value = torqueSliderPct,
                    onValueChange = { torqueSliderPct = it },
                    onValueChangeFinished = { viewModel.applyTorqueScale(torqueSliderPct.roundToInt()) },
                    valueRange = 0f..100f,
                    accent = SignalCyan,
                    majorDivisions = 4,
                    referenceValue = t.torqueScalePct.toFloat(),
                    contentDescription = "安全力矩总增益 ${torqueUiPct}%"
                )
                ScaleTickLabels(
                    labels = listOf("0%", "25", "50", "75", "100%"),
                    edgeInset = FaderCapHalfWidth
                )

                // Quick-tap arena safety presets
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    listOf(25, 50, 75, 100).forEach { pct ->
                        SegmentedKeyChip(
                            label = "$pct%",
                            selected = abs(t.torqueScalePct - pct) <= 2,
                            onClick = {
                                torqueSliderPct = pct.toFloat()
                                viewModel.applyTorqueScale(pct)
                            },
                            accent = if (pct <= 50) SignalAmber else SignalCyan,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Stacked Synth Channel Strips for Teleop Limits
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgCell, RoundedCornerShape(Mc02Dimens.RadiusKey))
                    .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
            ) {
                TeleopLimitStrip(
                    paramCode = "MAX_VX",
                    label = "满杆前进线速度",
                    formattedValue = "%.2f m/s".format(vxLimit),
                    value = vxLimit,
                    appliedValue = state.teleopMaxVx,
                    range = 0.2f..2.2f,
                    scaleLabels = listOf("0.20", "0.70", "1.20", "1.70", "2.20"),
                    accent = SignalCyan,
                    onChange = { vxLimit = it }
                )
                HorizontalDivider(thickness = 1.dp, color = BorderHairline)
                TeleopLimitStrip(
                    paramCode = "MAX_WZ",
                    label = "满杆偏航角速度",
                    formattedValue = "%.2f rad/s".format(wzLimit),
                    value = wzLimit,
                    appliedValue = state.teleopMaxWz,
                    range = 0.5f..4.5f,
                    scaleLabels = listOf("0.50", "1.50", "2.50", "3.50", "4.50"),
                    accent = SignalMint,
                    onChange = { wzLimit = it }
                )
                HorizontalDivider(thickness = 1.dp, color = BorderHairline)
                TeleopLimitStrip(
                    paramCode = "MAX_DZ",
                    label = "扳机腿高调节幅度",
                    formattedValue = "%.3f m".format(dzLimit),
                    value = dzLimit,
                    appliedValue = state.teleopMaxDz,
                    range = 0.0f..0.055f,
                    scaleLabels = listOf("0.000", "0.011", "0.022", "0.033", "0.044", "0.055"),
                    accent = SignalViolet,
                    onChange = { dzLimit = it }
                )
            }

            TactileKeyButton(
                text = if (teleopDirty) "下发 DS5 遥控限幅 [0x0B] · 待同步" else "下发 DS5 遥控限幅 [0x0B]",
                onClick = { viewModel.applyTeleopLimits(vxLimit, wzLimit, dzLimit) },
                accent = SignalCyan,
                filled = true,
                ledColor = if (teleopDirty) SignalAmber else null,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 03) Cortex-M7 DWT Inference Budget Gauge, Benchmark & Master Arm Switch
        InstrumentModuleCard(
            indexTag = "03",
            title = "Cortex-M7 DWT 推理监控与主控开关",
            microTag = "500HZ // 2000µS BUDGET",
            accent = SignalViolet,
            showLeftStripe = t.isArmed
        ) {
            val budgetUs = 2000f
            val lastRatio = (t.inferLastUs / budgetUs).coerceIn(0f, 1f)
            val peakRatio = (t.inferMaxUs / budgetUs).coerceIn(0f, 1f)
            val dutyColor = when {
                lastRatio < 0.25f -> SignalMint
                lastRatio < 0.60f -> SignalAmber
                else -> SignalDanger
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DWT CYCLE METER // 实时推理占空比",
                    color = InkMuted,
                    style = Mc02TextStyles.microLabel
                )
                StatusPill(
                    text = "占空 %.1f%%".format(lastRatio * 100f),
                    color = dutyColor
                )
            }

            // 20-Block Segmented LED DWT Budget Bar + Peak-Hold Tick
            DwtBudgetGauge(
                lastRatio = lastRatio,
                peakRatio = peakRatio,
                fillColor = SignalViolet
            )
            ScaleTickLabels(
                labels = listOf("0", "500", "1000", "1500", "2000µs"),
                edgeInset = 2.dp
            )

            // 3-Column Live DWT Readout Matrix
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryMetricCell(
                    label = "LAST",
                    value = "${t.inferLastUs}",
                    unit = "µs",
                    valueColor = SignalViolet,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricCell(
                    label = "PEAK",
                    value = "${t.inferMaxUs}",
                    unit = "µs",
                    valueColor = SignalAmber,
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricCell(
                    label = "BUDGET",
                    value = "2000",
                    unit = "µs",
                    valueColor = InkSecondary,
                    modifier = Modifier.weight(1f)
                )
            }

            // 100-Iteration Benchmark Result Card
            state.benchmarkResult?.let { b ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CanvasDeep, RoundedCornerShape(Mc02Dimens.RadiusKey))
                        .border(1.dp, SignalViolet.copy(alpha = 0.45f), RoundedCornerShape(Mc02Dimens.RadiusKey))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "BENCHMARK // ${b.modelLabel}",
                            color = SignalViolet,
                            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "${b.iterations} ITERS",
                            color = InkMuted,
                            style = Mc02TextStyles.microLabel
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = BorderHairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        BenchmarkCol("MIN", "${b.minUs} µs", SignalMint, Modifier.weight(1f))
                        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(BorderHairline))
                        BenchmarkCol("AVG", "${b.avgUs} µs", SignalCyan, Modifier.weight(1f))
                        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(BorderHairline))
                        BenchmarkCol("MAX", "${b.maxUs} µs", SignalAmber, Modifier.weight(1f))
                    }
                }
            }

            TactileKeyButton(
                text = "运行 100 次 Cortex-M7 推理基准测试",
                sublabel = "0x0E BENCHMARK (仅锁定态)",
                onClick = { viewModel.runInferenceBenchmark(100) },
                accent = SignalViolet,
                filled = false,
                modifier = Modifier.fillMaxWidth()
            )

            // Master Arm / Disarm Industrial Switch
            TactileKeyButton(
                text = if (t.isArmed) "ARMED 运行待命中 — 点击立即锁定停机" else "解锁遥控待命 (按住 DS5 L1 激活闭环)",
                sublabel = if (t.isArmed) "ACTIVE INTERLOCK · TAP TO DISARM" else "SAFE LOCKED · TAP TO ARM",
                onClick = { viewModel.setArmTeleop(!t.isArmed) },
                accent = if (t.isArmed) SignalDanger else SignalMint,
                filled = true,
                minHeight = 54.dp,
                contentColorOverride = if (t.isArmed) Color.White else Color(0xFF041D0E),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun HardwareSelectorPad(
    title: String,
    spec: String,
    desc: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.14f) else BgCell, shape)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else BorderHairline, shape)
            .heightIn(min = 64.dp)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = spec,
                color = if (selected) accent else InkMuted,
                style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(if (selected) accent else BorderHairline, CircleShape)
            )
        }
        Text(
            text = title,
            color = InkPrimary,
            style = Mc02TextStyles.labelUi.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 2
        )
        Text(
            text = desc,
            color = InkSecondary,
            style = Mc02TextStyles.bodyUi.copy(fontSize = 11.sp),
            maxLines = 2
        )
    }
}

@Composable
private fun TeleopLimitStrip(
    paramCode: String,
    label: String,
    formattedValue: String,
    value: Float,
    appliedValue: Float,
    range: ClosedFloatingPointRange<Float>,
    scaleLabels: List<String>,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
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
                Text(text = paramCode, color = accent, style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold))
                Text(
                    text = label,
                    color = InkSecondary,
                    style = Mc02TextStyles.bodyUi.copy(fontSize = 11.5.sp),
                    maxLines = 1
                )
            }
            Text(
                text = formattedValue,
                color = InkPrimary,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1
            )
        }
        // Amber reference notch = last value pushed with [0x0B]; divisions match the scale label count
        HairlineFader(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            accent = accent,
            majorDivisions = (scaleLabels.size - 1).coerceAtLeast(1),
            referenceValue = appliedValue,
            contentDescription = "$paramCode $label $formattedValue"
        )
        ScaleTickLabels(labels = scaleLabels, edgeInset = FaderCapHalfWidth)
    }
}

@Composable
private fun DwtBudgetGauge(
    lastRatio: Float,
    peakRatio: Float,
    fillColor: Color
) {
    val segments = 20
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp)
            .clip(RoundedCornerShape(Mc02Dimens.RadiusTag))
            .background(CanvasDeep)
            .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusTag))
            .padding(2.dp)
    ) {
        val gap = 2.dp.toPx()
        val segW = (size.width - gap * (segments - 1)) / segments
        val litCount = (lastRatio * segments).roundToInt().coerceIn(0, segments)

        for (i in 0 until segments) {
            val x = i * (segW + gap)
            // Segment zones mirror the duty badge thresholds: <25 % nominal, 25–60 % caution, ≥60 % danger
            val color = if (i < litCount) {
                when {
                    i >= 12 -> SignalDanger
                    i >= 5 -> SignalAmber
                    else -> fillColor
                }
            } else {
                BgCell
            }
            drawRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height)
            )
        }

        // 25 / 50 / 75 % scale notches (500 / 1000 / 1500 µs) above the segment bar
        val notchW = 1.dp.toPx()
        for (k in 1..3) {
            val nx = size.width * (k / 4f)
            drawLine(BorderStrong, Offset(nx, 0f), Offset(nx, size.height * 0.28f), notchW)
            drawLine(BorderStrong, Offset(nx, size.height * 0.72f), Offset(nx, size.height), notchW)
        }

        // Peak-hold vertical amber marker
        if (peakRatio > 0.005f) {
            val px = (peakRatio.coerceIn(0f, 1f) * size.width).coerceIn(1f, size.width - 1f)
            drawLine(
                color = SignalAmber,
                start = Offset(px, 0f),
                end = Offset(px, size.height),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

@Composable
private fun BenchmarkCol(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(vertical = 7.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, color = InkMuted, style = Mc02TextStyles.microLabel)
        Text(text = value, color = color, style = Mc02TextStyles.metricCompact)
    }
}
