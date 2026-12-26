package com.mc02.balance.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.StandupMode
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.ui.canvas.DwtBudgetGauge
import com.mc02.balance.ui.components.BidirectionalGauge
import com.mc02.balance.ui.components.ChecklistRow
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.FaderCapHalfWidth
import com.mc02.balance.ui.components.HairlineFader
import com.mc02.balance.ui.components.HoldToConfirmKey
import com.mc02.balance.ui.components.InterlockStrip
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.Mc02Haptics
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PressInvertIndication
import com.mc02.balance.ui.components.PrimaryKey
import com.mc02.balance.ui.components.ScaleTickLabels
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.VERTICAL_SHIN_REF_HIPS_RAD
import com.mc02.balance.ui.components.VerticalShinSchematic
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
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
            title = "策略与起身控制",
            tag = "RL POLICY // STANDUP // DWT // 500HZ"
        )

        when (widthClass) {
            Mc02WidthClass.COMPACT -> {
                StandupAndRecoveryPanel(
                    state = state,
                    columns = 2,
                    viewModel = viewModel
                )
                GroundProfilesPanel(
                    state = state,
                    columns = 2,
                    viewModel = viewModel
                )
                Round1ScreeningPanel(
                    state = state,
                    columns = 2
                )
                FloorZeroPanel(state, viewModel, columns = 2)
                PassiveTelemetryAndActionPanel(state = state)
                ChassisPolicyAndMitPanel(state = state, viewModel = viewModel)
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
                TetheredDwtAndArmPanel(state = state, viewModel = viewModel)
            }
            Mc02WidthClass.MEDIUM -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Mc02Dimens.ContentInset),
                    verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                ) {
                    StandupAndRecoveryPanel(
                        state = state,
                        columns = 3,
                        viewModel = viewModel
                    )
                    GroundProfilesPanel(
                        state = state,
                        columns = 3,
                        viewModel = viewModel
                    )
                    Round1ScreeningPanel(
                        state = state,
                        columns = 4
                    )
                    FloorZeroPanel(state, viewModel, columns = 4)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.ContentInset),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                        ) {
                            PassiveTelemetryAndActionPanel(state = state)
                            TetheredDwtAndArmPanel(state = state, viewModel = viewModel)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                        ) {
                            ChassisPolicyAndMitPanel(state = state, viewModel = viewModel)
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
            }
            Mc02WidthClass.EXPANDED -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Mc02Dimens.ContentInset),
                    verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                ) {
                    StandupAndRecoveryPanel(
                        state = state,
                        columns = 3,
                        viewModel = viewModel
                    )
                    GroundProfilesPanel(
                        state = state,
                        columns = 3,
                        viewModel = viewModel
                    )
                    Round1ScreeningPanel(
                        state = state,
                        columns = 4
                    )
                    FloorZeroPanel(state, viewModel, columns = 4)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.ContentInset),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            PassiveTelemetryAndActionPanel(state = state)
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                        ) {
                            ChassisPolicyAndMitPanel(state = state, viewModel = viewModel)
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
                            TetheredDwtAndArmPanel(state = state, viewModel = viewModel)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(Mc02Dimens.PanelGap))
    }
}

@Composable
private fun FloorZeroPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel,
    columns: Int
) {
    val p = Mc02Theme.palette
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
    val t = state.telemetry
    val freshHips = state.hasFreshTelemetry && t.areHipsOnline
    val diagEnabled = state.isDisarmedForFloorZero && !state.hipDiagPending
    var selectedDiagSubcode by rememberSaveable { mutableIntStateOf(0) }
    var selectedHipIndex by rememberSaveable { mutableIntStateOf(0) }
    var legacy0x12Expanded by rememberSaveable { mutableStateOf(false) }
    val diagMessageColor = when {
        state.hipDiagPending -> p.amberInk
        state.hipDiagMessage.contains("status=0 ") -> p.mintInk
        state.hipDiagMessage.contains("超时") || state.hipDiagMessage.contains("status=") -> p.amberInk
        else -> p.ink2
    }
    val diagBorderColor = when {
        state.hipDiagPending -> p.amber
        state.hipDiagMessage.contains("status=0 ") -> p.mint
        state.hipDiagMessage.contains("超时") || state.hipDiagMessage.contains("status=") -> p.amber
        else -> p.matrixLine
    }

    Panel(
        index = 8,
        title = "小腿垂直标定与起身准备",
        tag = "0x14 // RAM // CAN",
        subtitle = "双侧小腿垂直标定与失能态 CAN/髋快捷诊断",
        accentShardColor = p.mint
    ) {
        // ---- 上半区：0x14 小腿垂直标定（RAM） ----
        Text(
            "保持底盘完全失能、松开 L1。在硬质水平地面正放车身，让机腹导轮和两个主轮同时贴地。" +
                "用直角尺将左右两侧的膝轴到主轮轴连线分别对齐地面垂线，放稳后预览。",
            color = p.ink,
            style = Mc02TextStyles.bodyUi
        )
        Text(
            "该姿态的模型参考角约为前髋 +0.724 rad、后髋 +1.188 rad。保持同一姿态写入 RAM，重启后需核对零偏。",
            color = p.ink2,
            style = Mc02TextStyles.bodyUi
        )

        VerticalShinSchematic(
            telemetry = t,
            hasFreshTelemetry = state.hasFreshTelemetry,
            leftLegPose = state.leftLegPose,
            rightLegPose = state.rightLegPose
        )

        // 4 栏 ExposedMatrix：LF/LR/RF/RR 参考角与实测值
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

        SecondaryKey(
            text = "垂直标定预览",
            enabled = state.isDisarmedForFloorZero && !state.measuredZeroPending,
            onClick = { viewModel.verticalHipCalibration(false) },
            modifier = Modifier.fillMaxWidth()
        )
        HoldToConfirmKey(
            text = "垂直标定写入 RAM",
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
                    .border(1.dp, p.amber)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(state.measuredZeroMessage, color = p.ink, style = Mc02TextStyles.bodyUi)
            }
        }
        PrimaryKey("打开起身准备引导", viewModel::openStandupGuide, Modifier.fillMaxWidth())

        HorizontalDivider(thickness = Mc02Dimens.hairlineDp(), color = p.matrixLine)

        // ---- 中区：v6.3 CAN 总线硬隔离与失能限定髋诊断 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "v6.3 CAN ISOLATION // 髋诊断",
                color = p.ink3,
                style = Mc02TextStyles.microLabel,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            StatusBlock(
                text = "v3b best · kd_min=1.00",
                fillColor = p.surfaceRaised,
                textColor = p.mintInk,
                borderColor = p.mint
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
        ) {
            listOf(
                Triple("FIRMWARE SYNC", "TAG", BridgeProtocol.FIRMWARE_SYNC_TAG to p.cobaltInk),
                Triple("FDCAN1", "BUS 1", BridgeProtocol.BUS_FDCAN1_SUMMARY to p.ink),
                Triple("FDCAN2", "BUS 2", BridgeProtocol.BUS_FDCAN2_SUMMARY to p.ink)
            ).forEachIndexed { idx, (label, unit, valAndColor) ->
                if (idx > 0) {
                    HorizontalDivider(thickness = Mc02Dimens.hairlineDp(), color = p.matrixLine)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = p.ink3, style = Mc02TextStyles.microLabel, maxLines = 1)
                        Text(unit, color = p.ink2, style = Mc02TextStyles.microLabel, maxLines = 1, softWrap = false)
                    }
                    Text(
                        text = valAndColor.first,
                        color = valAndColor.second,
                        style = Mc02TextStyles.codeTag,
                        softWrap = true
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "DISARMED ONLY // 失能限定快捷诊断 (0x13 / 0x15 / 0x16)",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(0, 8, 35).forEach { sub ->
                    SegmentedKeyChip(
                        label = "SUB $sub",
                        selected = selectedDiagSubcode == sub,
                        onClick = { selectedDiagSubcode = sub },
                        minHeight = 40.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            SecondaryKey(
                text = "0x13 读髋/CAN诊断",
                sublabel = "SUB=$selectedDiagSubcode · READ ONLY",
                enabled = diagEnabled,
                onClick = { viewModel.requestHipDiagnostic(selectedDiagSubcode) },
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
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
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SecondaryKey(
                    text = "0x15 清除单髋故障",
                    sublabel = BridgeProtocol.HIP_NAMES[selectedHipIndex].substringBefore(' '),
                    enabled = diagEnabled,
                    onClick = { viewModel.clearHipMotorError(selectedHipIndex) },
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                SecondaryKey(
                    text = "0x16 失能轮询租约 3s",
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
                    .border(1.dp, diagBorderColor)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = state.hipDiagMessage.ifBlank { "> 等待失能态髋/CAN 诊断指令应答_" },
                    color = if (state.hipDiagMessage.isBlank()) p.ink3 else diagMessageColor,
                    style = Mc02TextStyles.codeTag
                )
            }
        }

        HorizontalDivider(thickness = Mc02Dimens.hairlineDp(), color = p.matrixLine)

        // ---- 下半区：旧版 0x12 持久化诊断（默认折叠抽屉） ----
        val toggleInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Mc02Dimens.MinTouch)
                .background(p.surfaceRaised)
                .border(1.dp, if (floor.unknownOutcome) p.amber else p.matrixLine)
                .clickable(
                    interactionSource = toggleInteraction,
                    indication = PressInvertIndication(p.ink),
                    role = Role.Button,
                    onClick = { legacy0x12Expanded = !legacy0x12Expanded }
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "旧版 0x12 持久化诊断 [${if (legacy0x12Expanded) "收起" else "展开"}]",
                color = p.ink,
                style = Mc02TextStyles.labelUi,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (floor.unknownOutcome) "UNKNOWN" else status,
                color = if (floor.unknownOutcome) p.amberInk else p.ink3,
                style = Mc02TextStyles.microLabel
            )
        }

        if (legacy0x12Expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("旧版 0x12 持久化诊断 · 当前 NUC 缺参考和存储，操作将被拒绝", color = p.ink2, style = Mc02TextStyles.bodyUi)
                if (floor.unknownOutcome) {
                    Text(
                        "OUTCOME UNKNOWN — 请点击 SHOW 查询",
                        color = p.amberInk,
                        style = Mc02TextStyles.labelUi,
                        modifier = Modifier.fillMaxWidth().border(1.dp, p.amber).padding(10.dp)
                    )
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text(BridgeProtocol.ackStatusMessage(floor.lastStatus), color = p.amberInk, style = Mc02TextStyles.bodyUi)
                }
                HorizontalDivider(thickness = Mc02Dimens.hairlineDp(), color = p.matrixLine)
                Text("DEBUG // 快捷调试", color = p.ink3, style = Mc02TextStyles.microLabel)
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
                            viewModel.addRecordingMarker("FLAT-FLOOR ZERO$op status=$status detail=$detail mrad=[$offsets]")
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
        Text(
            "归零后起身前 · 失能推回双轮",
            color = p.amberInk,
            style = Mc02TextStyles.labelUi
        )
        Text(
            "小腿垂直姿态仅用于标定。后髋约 +1.188 rad，超过 p2 的 ±0.80 rad 运行护栏。" +
                "双腿仍处于标定姿态时，保持底盘失能，手动将两侧主轮朝车头方向推回。起身前确认四髋反馈新鲜，" +
                "单髋角及每侧前髋减后髋的差值均满足车端当前档位的护栏。",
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

@Composable
private fun StandupAndRecoveryPanel(
    state: BalanceUiState,
    columns: Int,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val modes = StandupMode.entries
    val rows = (modes.size + columns - 1) / columns

    Panel(
        index = 1,
        title = "起身模式与路由策略",
        tag = "0x0F STANDUP // 0x10 EXT",
        subtitle = "对齐 MC02 rl-v6.3-deploy 0..4 起身路由；所有解锁与安全门控由 MC02 固件裁决。"
    ) {
        // Pin-2 asymmetric 62% / 38% StandupMode grid
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (c in 0 until columns) {
                        val idx = r * columns + c
                        if (idx < modes.size) {
                            val mode = modes[idx]
                            val selected = state.activeStandupMode == mode
                            val bandFill = when {
                                mode.isLegacyDirect -> p.amber
                                mode.isLqrRoute -> p.violet
                                else -> p.cobalt
                            }
                            val bandInk = if (mode.isLegacyDirect) Color.Black else Color.White
                            StandupModeCard(
                                mode = mode,
                                selected = selected,
                                bandFill = bandFill,
                                bandInk = bandInk,
                                onClick = { if (!selected) viewModel.applyStandupMode(mode, state.gimbalHoldEnabled) },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        Text(
            text = "切换路由 (0x0F) 会重置车端档位上限为 custom。请用 rl profile 核实。",
            color = p.amberInk,
            style = Mc02TextStyles.bodyUi
        )
        Text(
            text = "360° 自扶正 (0x10) · 云台保持扩展 · 车端 v6.3 暂未启用",
            color = p.ink2,
            style = Mc02TextStyles.bodyUi
        )
    }
}

@Composable
private fun StandupModeCard(
    mode: StandupMode,
    selected: Boolean,
    bandFill: Color,
    bandInk: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .height(112.dp)
            .background(if (selected) p.surface else p.surfaceRaised)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) bandFill else p.matrixLine)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(bandFill),
                role = Role.RadioButton,
                onClick = {
                    Mc02Haptics.toggle(context, view, haptics)
                    onClick()
                }
            )
    ) {
        // Top 62%: title + description
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.62f)
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = mode.label,
                color = p.ink,
                style = Mc02TextStyles.labelUi.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = mode.desc,
                color = p.ink2,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        // Bottom 38%: protocol code + active badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.38f)
                .background(if (selected) bandFill else p.matrixLine)
                .padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = mode.code,
                color = if (selected) bandInk.copy(alpha = 0.88f) else p.ink2,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (selected) "ACTIVE" else "0${mode.id}",
                color = if (selected) bandInk else p.ink,
                style = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun PassiveTelemetryAndActionPanel(
    state: BalanceUiState
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val ext = state.telemetryExt
    val hasExt = state.hasTelemetryExt
    val phase = state.activeStandupPhase
    val phaseColor = when (phase) {
        StandupPhase.IDLE -> p.knockout
        StandupPhase.RAMP, StandupPhase.GATE_HOLD, StandupPhase.BLEND, StandupPhase.RECOVERY -> p.amber
        StandupPhase.RL_ACTIVE -> p.mint
        StandupPhase.FAULT -> p.danger
    }
    val phaseInk = if (phase == StandupPhase.IDLE) p.onKnockout else Color.Black
    val blendPct = if (hasExt) ext.blendWeightPct.coerceIn(0, 100) else 0
    val dwellMs = if (hasExt) ext.handoffDwellMs.coerceAtLeast(0) else 0
    val dwellFrac = (dwellMs / 300f).coerceIn(0f, 1f)

    val maxGyroXy = max(abs(t.gyroRadS[0]), abs(t.gyroRadS[1]))
    val maxHipNomErr = (0..3).maxOf { abs(t.qHipRad[it] - BridgeProtocol.NOMINAL_HIPS_RAD[it]) }

    Panel(
        index = 2,
        title = "被动遥测监视与 6D 策略输出",
        tag = "PASSIVE BUS // 0x82 + 0x86",
        badgeColor = p.mint
    ) {
        // Phase + Blend weight bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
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
                    StatusBlock(
                        text = phase.label,
                        fillColor = phaseColor,
                        textColor = phaseInk
                    )
                    Text(
                        text = "RL 融合权重 BLEND",
                        color = p.ink2,
                        style = Mc02TextStyles.labelUi
                    )
                }
                Text(
                    text = if (hasExt) "$blendPct%" else "--%",
                    color = p.ink,
                    style = Mc02TextStyles.metricValue
                )
            }
            LinearProgressStrip(
                fraction = blendPct / 100f,
                fillColor = p.mint
            )
        }

        // Motor presence can include standby heartbeats.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = state.feedbackSummary,
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val nodes = listOf(
                    "BMI088" to t.isImuOnline,
                    "LF" to t.isHipMotorOnline(0),
                    "LR" to t.isHipMotorOnline(1),
                    "RF" to t.isHipMotorOnline(2),
                    "RR" to t.isHipMotorOnline(3),
                    "WL" to t.isWheelMotorOnline(0),
                    "WR" to t.isWheelMotorOnline(1)
                )
                nodes.forEach { (label, online) ->
                    PassiveNodeTile(
                        label = label,
                        online = state.hasFreshTelemetry && online,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Passive 6-row Route-2 gate indicators + 300ms dwell progress
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "ROUTE-2 HANDOFF GATE // 起身切换稳态门控",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            ChecklistRow(
                name = "|pitch| < 5°",
                detail = "%.1f°".format(abs(t.pitchDeg)),
                ok = hasExt && ext.isPitchGateOk
            )
            ChecklistRow(
                name = "|roll| < 5°",
                detail = "%.1f°".format(abs(t.rollDeg)),
                ok = hasExt && ext.isRollGateOk
            )
            ChecklistRow(
                name = "|gyro_xy| < 0.40 rad/s",
                detail = "%.2f rad/s".format(maxGyroXy),
                ok = hasExt && ext.isGyroGateOk
            )
            ChecklistRow(
                name = "|vEst| < 0.25 m/s",
                detail = if (hasExt) "%.2f m/s".format(abs(ext.vEstMps)) else "--",
                ok = hasExt && ext.isVelGateOk
            )
            ChecklistRow(
                name = "|q - nom| < 0.08 rad",
                detail = "%.3f rad".format(maxHipNomErr),
                ok = hasExt && ext.isHipNomGateOk
            )
            ChecklistRow(
                name = "stagger < 9 mm",
                detail = if (hasExt) "%.1f mm".format(abs(ext.staggerMm)) else "--",
                ok = hasExt && ext.isStaggerGateOk
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HANDOFF DWELL // 稳态驻留",
                    color = p.ink2,
                    style = Mc02TextStyles.microLabel
                )
                Text(
                    text = if (hasExt) "$dwellMs / 300 ms" else "-- / 300 ms",
                    color = if (dwellMs >= 300) p.mintInk else p.amberInk,
                    style = Mc02TextStyles.metricCompact
                )
            }
            LinearProgressStrip(
                fraction = dwellFrac,
                fillColor = if (dwellMs >= 300) p.mint else p.amber
            )
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // 6-Channel Live RL Policy Action Monitor
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "RL POLICY 6D ACTION // 实时策略动作输出 [-1..+1]",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            val actLabels = arrayOf("ACT LF", "ACT LR", "ACT RF", "ACT RR", "ACT WL", "ACT WR")
            for (i in 0..5) {
                val v = if (hasExt) ext.rlAction[i] else 0f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = actLabels[i],
                        color = if (i < 4) p.cobaltInk else p.mintInk,
                        style = Mc02TextStyles.metricCompact,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.width(52.dp)
                    )
                    BidirectionalGauge(
                        value = v,
                        maxAbs = 1f,
                        positiveColor = p.mint,
                        negativeColor = p.amber,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (hasExt) "%+.3f".format(v) else "--",
                        color = p.ink,
                        style = Mc02TextStyles.metricCompact,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.width(54.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PassiveNodeTile(
    label: String,
    online: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Column(
        modifier = modifier
            .background(p.surfaceRaised)
            .border(1.dp, if (online) p.mint else p.matrixLine)
            .padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(if (online) p.mint else p.danger)
        )
        Text(
            text = label,
            color = if (online) p.ink else p.ink3,
            style = Mc02TextStyles.microLabel.copy(fontSize = 9.sp, letterSpacing = 0.2.sp),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun LinearProgressStrip(
    fraction: Float,
    fillColor: Color
) {
    val p = Mc02Theme.palette
    val clamped = fraction.coerceIn(0f, 1f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(p.surface)
            .border(1.dp, p.matrixLine)
    ) {
        if (clamped > 0f) {
            drawRect(
                color = fillColor,
                topLeft = Offset.Zero,
                size = Size(size.width * clamped, size.height)
            )
        }
    }
}

@Composable
private fun ChassisPolicyAndMitPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry

    Panel(
        index = 3,
        title = "底盘模态、策略网络与 MIT 模式",
        tag = "0x11 // 0x09",
        subtitle = "策略网络与 MIT 闭环由 MC02 固件裁决合法性。",
        accentShardColor = p.violet
    ) {
        Text(
            text = "底盘模态 (0x11) · 车端 v6.3 暂未启用",
            color = p.ink2,
            style = Mc02TextStyles.bodyUi
        )

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        if (t.isArmed) {
            InterlockStrip(
                title = "当前处于 ARMED 解锁运行态",
                detail = "策略网络与 MIT 模式由 MC02 固件裁决；解锁态下发将被固件安全拒绝。"
            )
        }

        Text(
            text = "RL POLICY NETWORK // 强化学习策略网络 [0x09]",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SelectorPad(
                title = "v6_headless",
                spec = "5×29D",
                badgeValue = "145D",
                desc = "无头纯底盘 [19..22]=[0,1,0,0]",
                selected = !t.isFullModel,
                bandFill = p.cobalt,
                bandInk = p.lime,
                enabled = true,
                onClick = { viewModel.applyModelAndMitMode(false, t.isPureTorqueMit) },
                modifier = Modifier.weight(1f)
            )
            SelectorPad(
                title = "v6_full",
                spec = "5×29D",
                badgeValue = "145D",
                desc = "整车云台闭环五地形适应",
                selected = t.isFullModel,
                bandFill = p.violet,
                bandInk = Color.White,
                enabled = true,
                onClick = { viewModel.applyModelAndMitMode(true, t.isPureTorqueMit) },
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = "HIP ACTUATOR LOOP // 小米髋关节 MIT 执行方式",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                enabled = true,
                onClick = { viewModel.applyModelAndMitMode(t.isFullModel, false) },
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
                enabled = true,
                onClick = { viewModel.applyModelAndMitMode(t.isFullModel, true) },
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
        index = 4,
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
private fun TetheredDwtAndArmPanel(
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
        index = 5,
        title = "吊架平衡试运行、DWT 监控与主控开关",
        tag = "0x0D // 0x0E // 0x0C"
    ) {
        PrimaryKey("起身准备引导", viewModel::openStandupGuide, Modifier.fillMaxWidth())
        // Timed Bench & Round 1 Ground Runs [0x0D]
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "TIMED BENCH & GROUND RUN // 定时平衡与地面自起立 [0x0D]",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HoldToConfirmKey(
                    text = "吊架试运行 2.0S",
                    sublabel = "HOLD 1.2S · 2000MS",
                    enabled = true,
                    durationMs = 1200,
                    fillColor = p.cobalt,
                    fillInkColor = Color.White,
                    onConfirm = { viewModel.startTetheredTimedRun(2000) },
                    modifier = Modifier.weight(1f)
                )
                HoldToConfirmKey(
                    text = "吊架试运行 4.0S",
                    sublabel = "HOLD 1.2S · 4000MS",
                    enabled = true,
                    durationMs = 1200,
                    fillColor = p.cobalt,
                    fillInkColor = Color.White,
                    onConfirm = { viewModel.startTetheredTimedRun(4000) },
                    modifier = Modifier.weight(1f)
                )
            }
            StatusBlock(
                text = "标定后需推回双轮 · 请走上方起身准备引导",
                fillColor = p.cautionSurface,
                textColor = p.amberInk,
                borderColor = p.amber,
                showDot = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HoldToConfirmKey(
                    text = "地面自起立 6.0S",
                    sublabel = "HOLD 1.2S · 6000MS",
                    enabled = true,
                    durationMs = 1200,
                    fillColor = p.mint,
                    fillInkColor = Color.Black,
                    onConfirm = { viewModel.startTetheredTimedRun(6000) },
                    modifier = Modifier.weight(1f)
                )
                HoldToConfirmKey(
                    text = "地面自起立 8.0S",
                    sublabel = "HOLD 1.2S · 8000MS",
                    enabled = true,
                    durationMs = 1200,
                    fillColor = p.mint,
                    fillInkColor = Color.Black,
                    onConfirm = { viewModel.startTetheredTimedRun(8000) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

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
            text = "100次推理基准 [0x0E]",
            sublabel = if (t.isArmed) "当前 ARMED（由 MC02 固件裁决）" else "0x0E BENCHMARK",
            accent = p.violet,
            enabled = true,
            minHeight = Mc02Dimens.PrimaryKey,
            onClick = { viewModel.runInferenceBenchmark(100) },
            modifier = Modifier.fillMaxWidth()
        )

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // Passive hardware/link precondition status pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PASSIVE STATUS // 被动前置状态",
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

        // Master Arm / Disarm Industrial Switch (never blocked on App side; MC02 owns readiness checks)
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
                    else "TLM WAIT · ${state.feedbackWait.joinToString("、")}",
                enabled = true,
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
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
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
                onClick = {
                    Mc02Haptics.toggle(context, view, haptics)
                    onClick()
                }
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

@Composable
private fun GroundProfilesPanel(
    state: BalanceUiState,
    columns: Int,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val profiles = GroundSafeProfile.entries
    val rows = (profiles.size + columns - 1) / columns
    val cliActive = state.mc02CliStatus?.profile?.takeIf { it.isNotBlank() }

    Panel(
        index = 6,
        title = "Round 1 地面自起立安全档位 (p0..p5)",
        tag = if (cliActive != null) "MCU CLI: $cliActive" else "CURRENT_PARAMS // 6S & 8S",
        subtitle = "仅请求有变化的路由与力矩比例。同一路由跳过 0x0F，切换路由会重置上限，改比例可能清除档位名。无 0x86 时按本地记录判断，请用 rl profile 核实车端档位。",
        accentShardColor = p.mint
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (c in 0 until columns) {
                        val idx = r * columns + c
                        if (idx < profiles.size) {
                            val prof = profiles[idx]
                            val selected = state.selectedGroundProfile == prof
                            val isBaseline = prof == GroundSafeProfile.P2_STAND6_SAFE
                            val bandFill = when {
                                prof == GroundSafeProfile.P0_DRY6 -> p.ink2
                                prof == GroundSafeProfile.P1_PROBE6 -> p.amber
                                isBaseline -> p.mint
                                prof.standupMode.isLqrRoute -> p.violet
                                prof == GroundSafeProfile.P4_STAND8_FULL -> p.danger
                                else -> p.cobalt
                            }
                            val bandInk = when {
                                prof == GroundSafeProfile.P1_PROBE6 || isBaseline || prof == GroundSafeProfile.P4_STAND8_FULL -> Color.Black
                                else -> Color.White
                            }
                            GroundProfileCard(
                                profile = prof,
                                selected = selected,
                                isBaseline = isBaseline,
                                bandFill = bandFill,
                                bandInk = bandInk,
                                onClick = { viewModel.applyGroundProfilePreset(prof) },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroundProfileCard(
    profile: GroundSafeProfile,
    selected: Boolean,
    isBaseline: Boolean,
    bandFill: Color,
    bandInk: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val sec = profile.durationMs / 1000

    Column(
        modifier = modifier
            .height(118.dp)
            .background(if (selected) p.surface else p.surfaceRaised)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) bandFill else p.matrixLine)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(bandFill),
                role = Role.RadioButton,
                onClick = {
                    Mc02Haptics.toggle(context, view, haptics)
                    onClick()
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.62f)
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${profile.code} · ${profile.nameTag}",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isBaseline) {
                    StatusBlock(
                        text = "R1首选",
                        fillColor = p.mint,
                        textColor = Color.Black
                    )
                }
            }
            Text(
                text = profile.summary,
                color = p.ink2,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 10.5.sp, lineHeight = 13.5.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.38f)
                .background(if (selected) bandFill else p.matrixLine)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${sec}s · H%.1f/W%.1fNm".format(profile.hipCapNm, profile.wheelCapNm),
                color = if (selected) bandInk.copy(alpha = 0.88f) else p.ink2,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (selected) "ACTIVE" else "${profile.torqueScalePct}%",
                color = if (selected) bandInk else p.ink,
                style = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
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
private fun Round1ScreeningPanel(
    state: BalanceUiState,
    columns: Int
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val wpm = state.wpmPower
    val fresh = state.hasFreshTelemetry

    val maxTiltDeg = max(abs(t.rollDeg), abs(t.pitchDeg))
    val maxAbsHip = t.qHipRad.maxOf { abs(it) }
    val leftDiff = state.hipDiffLeftRad
    val rightDiff = state.hipDiffRightRad
    val lrSym = max(abs(t.qHipRad[0] - t.qHipRad[2]), abs(t.qHipRad[1] - t.qHipRad[3]))

    val items = listOf(
        ScreeningItem(
            label = "内环频率 Loop",
            valueText = if (fresh) "${t.loopHz} Hz" else "-- Hz",
            unitRule = if (fresh) "目标 490..510Hz" else "WAIT · 无遥测",
            status = when {
                !fresh -> ScreeningState.WAIT
                t.loopHz in 490..510 -> ScreeningState.PASS
                t.loopHz in 450..550 -> ScreeningState.WARN
                else -> ScreeningState.FAIL
            }
        ),
        ScreeningItem(
            label = "推理耗时 Infer",
            valueText = if (fresh) "${t.inferLastUs} µs" else "-- µs",
            unitRule = "PASS <1500 / 2000",
            status = when {
                !fresh -> ScreeningState.WAIT
                t.inferLastUs < 1500 -> ScreeningState.PASS
                t.inferLastUs < 2000 -> ScreeningState.WARN
                else -> ScreeningState.FAIL
            }
        ),
        ScreeningItem(
            label = "机身倾角 |R/P|",
            valueText = if (fresh) "%.1f°".format(maxTiltDeg) else "--°",
            unitRule = "R1 <14° / CAP 30°",
            status = when {
                !fresh -> ScreeningState.WAIT
                maxTiltDeg < 14f -> ScreeningState.PASS
                maxTiltDeg < 30f -> ScreeningState.WARN
                else -> ScreeningState.FAIL
            }
        ),
        ScreeningItem(
            label = "最大单髋 |q|",
            valueText = if (fresh) "%.3f".format(maxAbsHip) else "--",
            unitRule = "rad · <0.78 / 0.80",
            status = when {
                !fresh -> ScreeningState.WAIT
                maxAbsHip < 0.78f -> ScreeningState.PASS
                maxAbsHip < 0.80f -> ScreeningState.WARN
                else -> ScreeningState.FAIL
            }
        ),
        ScreeningItem(
            label = "同侧髋差 Diff",
            valueText = if (fresh) "%+.2f/%+.2f".format(leftDiff, rightDiff) else "--",
            unitRule = "(-1.14,+1.04)",
            status = when {
                !fresh -> ScreeningState.WAIT
                leftDiff < -1.16f || leftDiff > 1.06f || rightDiff < -1.16f || rightDiff > 1.06f -> ScreeningState.FAIL
                leftDiff <= -1.14f || leftDiff >= 1.04f || rightDiff <= -1.14f || rightDiff >= 1.04f -> ScreeningState.WARN
                else -> ScreeningState.PASS
            }
        ),
        ScreeningItem(
            label = "左右对称 |L-R|",
            valueText = if (fresh) "%.3f".format(lrSym) else "--",
            unitRule = "rad · PASS <0.08",
            status = when {
                !fresh -> ScreeningState.WAIT
                lrSym < 0.08f -> ScreeningState.PASS
                else -> ScreeningState.WARN
            }
        ),
        ScreeningItem(
            label = "电机最高温 Temp",
            valueText = if (fresh) "${t.maxMotorTempC} °C" else "-- °C",
            unitRule = "PASS <50°C",
            status = when {
                !fresh -> ScreeningState.WAIT
                t.maxMotorTempC < 50 -> ScreeningState.PASS
                else -> ScreeningState.FAIL
            }
        ),
        ScreeningItem(
            label = "母线压降 WPM Sag",
            valueText = if (wpm.online) "%.2f %%".format(wpm.busSagPct) else "N/A",
            unitRule = "PASS <10% ABORT",
            status = when {
                !wpm.online -> ScreeningState.WAIT
                wpm.busSagPct >= 10f -> ScreeningState.FAIL
                wpm.busSagPct >= 8f -> ScreeningState.WARN
                else -> ScreeningState.PASS
            }
        )
    )

    val rows = (items.size + columns - 1) / columns
    val failCount = items.count { it.status == ScreeningState.FAIL }
    val warnCount = items.count { it.status == ScreeningState.WARN }
    val headerAccent = when {
        failCount > 0 -> p.danger
        warnCount > 0 -> p.amber
        fresh -> p.mint
        else -> p.cobalt
    }

    Panel(
        index = 7,
        title = "Round 1 过筛守卫与 CLI 状态 (rl dump)",
        tag = "SCREENING // 0x85 JSON",
        badgeColor = headerAccent,
        accentShardColor = headerAccent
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
                    .border(1.dp, if (cli.stopIncomplete || cli.disableTxFails > 0L) p.amber else p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MC02 CLI SNAPSHOT // 0x85 rl dump",
                        color = p.cobaltInk,
                        style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = cli.updatedTime.ifBlank { "LIVE" },
                        color = p.ink3,
                        style = Mc02TextStyles.microLabel
                    )
                }
                Text(
                    text = "profile=${cli.profile.ifBlank { "--" }} (${cli.profileDefaultS}s) · standup=${cli.standupMode.ifBlank { "--" }} · rl=${cli.rlMode.ifBlank { "--" }}",
                    color = p.ink,
                    style = Mc02TextStyles.codeTag
                )
                Text(
                    text = "fault=${cli.rlFault.ifBlank { "None" }} · last=${cli.lastFault.ifBlank { "None" }} · stopInc=${cli.stopIncomplete} · txFail=${cli.disableTxFails}",
                    color = if (cli.stopIncomplete || cli.disableTxFails > 0L) p.amberInk else p.ink2,
                    style = Mc02TextStyles.codeTag
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "> 被动等待 MC02 0x85 CLI 终端输出 rl dump JSON 状态快照_",
                    color = p.ink3,
                    style = Mc02TextStyles.codeTag
                )
            }
        }
    }
}
