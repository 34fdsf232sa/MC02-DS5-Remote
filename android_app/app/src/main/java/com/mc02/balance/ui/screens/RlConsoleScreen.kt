package com.mc02.balance.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.canvas.DwtBudgetGauge
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.FaderCapHalfWidth
import com.mc02.balance.ui.components.HairlineFader
import com.mc02.balance.ui.components.HoldToConfirmKey
import com.mc02.balance.ui.components.InterlockStrip
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PressInvertIndication
import com.mc02.balance.ui.components.PrimaryKey
import com.mc02.balance.ui.components.ScaleTickLabels
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun RlConsoleScreen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val widthClass = LocalMc02WidthClass.current
    val t = state.telemetry
    var torqueSliderPct by remember { mutableFloatStateOf(t.torqueScalePct.toFloat()) }
    var vxLimit by remember { mutableFloatStateOf(state.teleopMaxVx) }
    var wzLimit by remember { mutableFloatStateOf(state.teleopMaxWz) }
    var dzLimit by remember { mutableFloatStateOf(state.teleopMaxDz) }

    LaunchedEffect(t.torqueScalePct) {
        torqueSliderPct = t.torqueScalePct.toFloat()
    }
    LaunchedEffect(state.teleopMaxVx, state.teleopMaxWz, state.teleopMaxDz) {
        vxLimit = state.teleopMaxVx
        wzLimit = state.teleopMaxWz
        dzLimit = state.teleopMaxDz
    }

    val torqueUiPct = torqueSliderPct.roundToInt()
    val torqueUnsynced = abs(torqueUiPct - t.torqueScalePct) > 1
    val teleopDirty = abs(vxLimit - state.teleopMaxVx) > 0.01f ||
        abs(wzLimit - state.teleopMaxWz) > 0.01f ||
        abs(dzLimit - state.teleopMaxDz) > 0.001f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
    ) {
        ModuleIndexBand(
            index = "05",
            title = "策略与安全增益",
            tag = "RL POLICY // TORQUE // DWT"
        )

        when (widthClass) {
            Mc02WidthClass.COMPACT -> {
                PolicyAndMitPanel(state = state, viewModel = viewModel)
                TorqueAndLimitsPanel(
                    state = state,
                    torqueSliderPct = torqueSliderPct,
                    torqueUiPct = torqueUiPct,
                    torqueUnsynced = torqueUnsynced,
                    vxLimit = vxLimit,
                    wzLimit = wzLimit,
                    dzLimit = dzLimit,
                    teleopDirty = teleopDirty,
                    onTorqueSlide = { torqueSliderPct = it },
                    onTorqueCommit = { pct ->
                        torqueSliderPct = pct.toFloat()
                        viewModel.applyTorqueScale(pct)
                    },
                    onVxChange = { vxLimit = it },
                    onWzChange = { wzLimit = it },
                    onDzChange = { dzLimit = it },
                    onApplyLimits = { viewModel.applyTeleopLimits(vxLimit, wzLimit, dzLimit) }
                )
                DwtAndArmPanel(state = state, viewModel = viewModel)
            }
            Mc02WidthClass.MEDIUM -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Mc02Dimens.ContentInset),
                    horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.ContentInset),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                    ) {
                        PolicyAndMitPanel(state = state, viewModel = viewModel)
                        DwtAndArmPanel(state = state, viewModel = viewModel)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                    ) {
                        TorqueAndLimitsPanel(
                            state = state,
                            torqueSliderPct = torqueSliderPct,
                            torqueUiPct = torqueUiPct,
                            torqueUnsynced = torqueUnsynced,
                            vxLimit = vxLimit,
                            wzLimit = wzLimit,
                            dzLimit = dzLimit,
                            teleopDirty = teleopDirty,
                            onTorqueSlide = { torqueSliderPct = it },
                            onTorqueCommit = { pct ->
                                torqueSliderPct = pct.toFloat()
                                viewModel.applyTorqueScale(pct)
                            },
                            onVxChange = { vxLimit = it },
                            onWzChange = { wzLimit = it },
                            onDzChange = { dzLimit = it },
                            onApplyLimits = { viewModel.applyTeleopLimits(vxLimit, wzLimit, dzLimit) }
                        )
                    }
                }
            }
            Mc02WidthClass.EXPANDED -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Mc02Dimens.ContentInset),
                    horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.ContentInset),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        PolicyAndMitPanel(state = state, viewModel = viewModel)
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        TorqueAndLimitsPanel(
                            state = state,
                            torqueSliderPct = torqueSliderPct,
                            torqueUiPct = torqueUiPct,
                            torqueUnsynced = torqueUnsynced,
                            vxLimit = vxLimit,
                            wzLimit = wzLimit,
                            dzLimit = dzLimit,
                            teleopDirty = teleopDirty,
                            onTorqueSlide = { torqueSliderPct = it },
                            onTorqueCommit = { pct ->
                                torqueSliderPct = pct.toFloat()
                                viewModel.applyTorqueScale(pct)
                            },
                            onVxChange = { vxLimit = it },
                            onWzChange = { wzLimit = it },
                            onDzChange = { dzLimit = it },
                            onApplyLimits = { viewModel.applyTeleopLimits(vxLimit, wzLimit, dzLimit) }
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        DwtAndArmPanel(state = state, viewModel = viewModel)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(Mc02Dimens.PanelGap))
    }
}

@Composable
private fun PolicyAndMitPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val selectorAlpha = if (t.isArmed) 0.58f else 1f

    Panel(
        index = 1,
        title = "X-CUBE-AI 策略与 MIT 闭环模式",
        tag = "STM32H723 // 0x09",
        subtitle = "MCU 同时驻留两套硬浮点权重，仅允许在未解锁安全态切换策略与 MIT 执行模式。",
        accentShardColor = p.violet
    ) {
        if (t.isArmed) {
            InterlockStrip(
                title = "运行态禁止切换策略 / MIT 模式",
                detail = "请先停机解除护锁，再写入策略网络与髋关节执行器模式。"
            )
        }

        Text(
            text = "RL POLICY NETWORK // 强化学习策略网络",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(selectorAlpha),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SelectorPad(
                title = "chassis_actor",
                spec = "5×25D",
                badgeValue = "125D",
                desc = "纯底盘轮腿平衡",
                selected = !t.isFullModel,
                bandFill = p.cobalt,
                bandInk = p.lime,
                enabled = !t.isArmed,
                onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = false, pureTorqueMit = t.isPureTorqueMit) },
                modifier = Modifier.weight(1f)
            )
            SelectorPad(
                title = "full_actor",
                spec = "5×29D",
                badgeValue = "145D",
                desc = "整车五地形适应",
                selected = t.isFullModel,
                bandFill = p.violet,
                bandInk = Color.White,
                enabled = !t.isArmed,
                onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = true, pureTorqueMit = t.isPureTorqueMit) },
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = "HIP ACTUATOR LOOP // 小米髋关节 MIT 执行方式",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(selectorAlpha),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SelectorPad(
                title = "Impedance 阻抗",
                spec = "20kHz FOC",
                badgeValue = "IMP",
                desc = "电机内环 PD + 前馈",
                selected = !t.isPureTorqueMit,
                bandFill = p.cobalt,
                bandInk = p.lime,
                enabled = !t.isArmed,
                onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = t.isFullModel, pureTorqueMit = false) },
                modifier = Modifier.weight(1f)
            )
            SelectorPad(
                title = "Pure Torque 纯力矩",
                spec = "500Hz MCU",
                badgeValue = "TAU",
                desc = "主控 PD + 速度包络",
                selected = t.isPureTorqueMit,
                bandFill = p.amber,
                bandInk = Color.Black,
                enabled = !t.isArmed,
                onClick = { viewModel.applyModelAndMitMode(fullVehicleModel = t.isFullModel, pureTorqueMit = true) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TorqueAndLimitsPanel(
    state: BalanceUiState,
    torqueSliderPct: Float,
    torqueUiPct: Int,
    torqueUnsynced: Boolean,
    vxLimit: Float,
    wzLimit: Float,
    dzLimit: Float,
    teleopDirty: Boolean,
    onTorqueSlide: (Float) -> Unit,
    onTorqueCommit: (Int) -> Unit,
    onVxChange: (Float) -> Unit,
    onWzChange: (Float) -> Unit,
    onDzChange: (Float) -> Unit,
    onApplyLimits: () -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry

    Panel(
        index = 2,
        title = "安全力矩总增益与遥控限幅",
        tag = "0x0A // 0x0B FADER",
        subtitle = "力矩总增益支持运行态实时下调；遥控限幅映射至左杆 vx、右杆 wz 与扳机腿高 dz。"
    ) {
        // Torque Scale Fader Well
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("TORQUE_SCALE", color = p.ink3, style = Mc02TextStyles.microLabel)
                    Text("安全力矩总增益", color = p.ink, style = Mc02TextStyles.titlePanel)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusBlock(
                        text = "MCU %03d%%".format(t.torqueScalePct.coerceIn(0, 100)),
                        fillColor = if (torqueUnsynced) p.amber else p.mint,
                        textColor = Color.Black
                    )
                    Text(
                        text = "%3d%%".format(torqueUiPct),
                        color = p.ink,
                        style = Mc02TextStyles.telemetryHero
                    )
                }
            }

            HairlineFader(
                value = torqueSliderPct,
                onValueChange = onTorqueSlide,
                onValueChangeFinished = { onTorqueCommit(torqueSliderPct.roundToInt()) },
                valueRange = 0f..100f,
                accent = p.cobalt,
                majorDivisions = 4,
                referenceValue = t.torqueScalePct.toFloat(),
                contentDescription = "安全力矩总增益 ${torqueUiPct}%"
            )
            ScaleTickLabels(
                labels = listOf("0%", "25", "50", "75", "100%"),
                edgeInset = FaderCapHalfWidth
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(25, 50, 75, 100).forEach { pct ->
                    SegmentedKeyChip(
                        label = "$pct%",
                        selected = abs(t.torqueScalePct - pct) <= 2,
                        onClick = { onTorqueCommit(pct) },
                        accent = if (pct <= 50) p.amber else p.cobalt,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Stacked Teleop Limit Strips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
        ) {
            TeleopLimitStrip(
                paramCode = "MAX_VX",
                label = "满杆前进线速度",
                rangeTag = "0.20 —— 2.20 m/s",
                formattedValue = "%.2f m/s".format(vxLimit),
                value = vxLimit,
                appliedValue = state.teleopMaxVx,
                range = 0.2f..2.2f,
                scaleLabels = listOf("0.20", "0.70", "1.20", "1.70", "2.20"),
                labelColor = p.cobaltInk,
                faderAccent = p.cobalt,
                onChange = onVxChange
            )
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            TeleopLimitStrip(
                paramCode = "MAX_WZ",
                label = "满杆偏航角速度",
                rangeTag = "0.50 —— 4.50 rad/s",
                formattedValue = "%.2f rad/s".format(wzLimit),
                value = wzLimit,
                appliedValue = state.teleopMaxWz,
                range = 0.5f..4.5f,
                scaleLabels = listOf("0.50", "1.50", "2.50", "3.50", "4.50"),
                labelColor = p.mintInk,
                faderAccent = p.mint,
                onChange = onWzChange
            )
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            TeleopLimitStrip(
                paramCode = "MAX_DZ",
                label = "扳机腿高调节幅度",
                rangeTag = "0.000 —— 0.055 m",
                formattedValue = "%.3f m".format(dzLimit),
                value = dzLimit,
                appliedValue = state.teleopMaxDz,
                range = 0.0f..0.055f,
                scaleLabels = listOf("0.000", "0.011", "0.022", "0.033", "0.044", "0.055"),
                labelColor = p.cad3,
                faderAccent = p.violet,
                onChange = onDzChange
            )
        }

        PrimaryKey(
            text = if (teleopDirty) "下发 DS5 遥控限幅 [0x0B] · 待同步" else "下发 DS5 遥控限幅 [0x0B]",
            ledColor = if (teleopDirty) p.amber else null,
            onClick = onApplyLimits,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DwtAndArmPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val budgetUs = 2000f
    val lastRatio = (t.inferLastUs / budgetUs).coerceIn(0f, 1f)
    val peakRatio = (t.inferMaxUs / budgetUs).coerceIn(0f, 1f)
    val dutyFill = when {
        lastRatio < 0.25f -> p.violet
        lastRatio < 0.60f -> p.amber
        else -> p.danger
    }
    val dutyInk = if (lastRatio < 0.25f) Color.White else Color.Black

    Panel(
        index = 3,
        title = "Cortex-M7 DWT 推理监控与主控开关",
        tag = "500HZ // 2000µS BUDGET"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DWT CYCLE METER // 实时推理占空比",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            StatusBlock(
                text = "占空 %.1f%%".format(lastRatio * 100f),
                fillColor = dutyFill,
                textColor = dutyInk
            )
        }

        DwtBudgetGauge(
            lastRatio = lastRatio,
            peakRatio = peakRatio,
            fillColor = p.mint
        )
        ScaleTickLabels(
            labels = listOf("0", "500", "1000", "1500", "2000µs"),
            edgeInset = 2.dp
        )

        // 3-Column Live DWT Readout Matrix
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 3, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            MatrixCell(
                label = "LAST",
                value = "${t.inferLastUs}",
                unit = "µs",
                valueColor = p.cad3,
                valueStyle = Mc02TextStyles.telemetryLarge,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "PEAK",
                value = "${t.inferMaxUs}",
                unit = "µs",
                valueColor = p.amberInk,
                valueStyle = Mc02TextStyles.telemetryLarge,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "BUDGET",
                value = "2000",
                unit = "µs",
                valueColor = p.ink2,
                valueStyle = Mc02TextStyles.telemetryLarge,
                modifier = Modifier.weight(1f)
            )
        }

        // 100-Iteration Benchmark Result Card
        state.benchmarkResult?.let { b ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .border(1.dp, p.violet)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.violet)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "BENCHMARK // ${b.modelLabel}",
                        color = Color.White,
                        style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "${b.iterations} ITERS",
                        color = Color.White.copy(alpha = 0.85f),
                        style = Mc02TextStyles.microLabel
                    )
                }
                HorizontalDivider(thickness = hairline, color = p.matrixLine)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    BenchmarkCol("MIN", "${b.minUs} µs", p.mintInk, Modifier.weight(1f))
                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(p.matrixLine))
                    BenchmarkCol("AVG", "${b.avgUs} µs", p.cobaltInk, Modifier.weight(1f))
                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(p.matrixLine))
                    BenchmarkCol("MAX", "${b.maxUs} µs", p.amberInk, Modifier.weight(1f))
                }
            }
        }

        SecondaryKey(
            text = "运行 100 次 Cortex-M7 推理基准测试",
            sublabel = if (t.isArmed) "运行态已联锁（仅锁定态可用）" else "0x0E BENCHMARK (仅锁定态)",
            accent = p.violet,
            enabled = !t.isArmed,
            minHeight = Mc02Dimens.PrimaryKey,
            onClick = { viewModel.runInferenceBenchmark(100) },
            modifier = Modifier.fillMaxWidth()
        )

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // Precondition Row (decoded status flags surfaced)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ARM PRECONDITIONS // 解锁前置条件",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusBlock(
                    text = "HW_EN",
                    fillColor = if (t.isHwEnabled) p.mint else p.surfaceRaised,
                    textColor = if (t.isHwEnabled) Color.Black else p.ink3,
                    borderColor = if (t.isHwEnabled) null else p.matrixLine
                )
                StatusBlock(
                    text = "DS5_BT",
                    fillColor = if (t.isDs5Online) p.mint else p.surfaceRaised,
                    textColor = if (t.isDs5Online) Color.Black else p.ink3,
                    borderColor = if (t.isDs5Online) null else p.matrixLine
                )
                StatusBlock(
                    text = "L1_DEAD",
                    fillColor = if (t.isDs5Deadman) p.mint else p.surfaceRaised,
                    textColor = if (t.isDs5Deadman) Color.Black else p.ink3,
                    borderColor = if (t.isDs5Deadman) null else p.matrixLine
                )
            }
        }

        // Master Arm / Disarm Industrial Switch (Hold 1.2s to arm, 1-tap DangerKey to disarm)
        if (t.isArmed) {
            DangerKey(
                text = "ARMED 运行待命中 — 点击立即锁定停机",
                sublabel = "ACTIVE INTERLOCK · TAP TO DISARM",
                onClick = { viewModel.setArmTeleop(false) },
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            HoldToConfirmKey(
                text = "解锁遥控待命 (按住 DS5 L1 激活闭环)",
                sublabel = if (state.feedbackWait.isEmpty()) "HOLD 1.2S TO ARM"
                    else "WAIT · ${state.feedbackWait.joinToString("、")}",
                enabled = state.feedbackWait.isEmpty(),
                durationMs = 1200,
                fillColor = p.amber,
                fillInkColor = Color.Black,
                onConfirm = { viewModel.setArmTeleop(true) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Pin 2 asymmetric 2-zone card split: top ~62% title/desc, bottom ~38% solid band + spec tag.
 */
@Composable
private fun SelectorPad(
    title: String,
    spec: String,
    badgeValue: String,
    desc: String,
    selected: Boolean,
    bandFill: Color,
    bandInk: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .background(if (selected) p.surface else p.surfaceRaised)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) bandFill else p.matrixLine)
            .heightIn(min = 84.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(bandFill),
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                color = p.ink,
                style = Mc02TextStyles.labelUi.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            Text(
                text = desc,
                color = p.ink2,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 11.5.sp),
                maxLines = 2
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (selected) bandFill else p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = spec,
                color = if (selected) bandInk.copy(alpha = 0.85f) else p.ink2,
                style = Mc02TextStyles.microLabel
            )
            Text(
                text = badgeValue,
                color = if (selected) bandInk else p.ink,
                style = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Bold)
            )
        }
    }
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
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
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
                Text(
                    text = paramCode,
                    color = labelColor,
                    style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = label,
                    color = p.ink2,
                    style = Mc02TextStyles.bodyUi.copy(fontSize = 11.5.sp),
                    maxLines = 1
                )
            }
            Text(
                text = formattedValue,
                color = p.ink,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1
            )
        }
        Text(
            text = rangeTag,
            color = p.ink3,
            style = Mc02TextStyles.microLabel.copy(fontSize = 9.5.sp)
        )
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
private fun BenchmarkCol(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier.padding(vertical = 7.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, color = p.ink3, style = Mc02TextStyles.microLabel)
        Text(text = value, color = color, style = Mc02TextStyles.metricCompact)
    }
}
