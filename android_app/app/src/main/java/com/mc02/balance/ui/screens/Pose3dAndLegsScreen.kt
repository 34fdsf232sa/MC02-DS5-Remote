package com.mc02.balance.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.ui.canvas.AttitudeIndicator
import com.mc02.balance.ui.canvas.DEFAULT_POSE_AZ_DEG
import com.mc02.balance.ui.canvas.DEFAULT_POSE_EL_DEG
import com.mc02.balance.ui.canvas.DEFAULT_POSE_ZOOM
import com.mc02.balance.ui.canvas.LegSagittal2d
import com.mc02.balance.ui.canvas.MAX_POSE_ZOOM
import com.mc02.balance.ui.canvas.MIN_POSE_ZOOM
import com.mc02.balance.ui.canvas.Pose3dScene
import com.mc02.balance.ui.canvas.PoseDrawCache
import com.mc02.balance.ui.canvas.rememberPoseDrawCache
import com.mc02.balance.ui.components.ChamferStageContainer
import com.mc02.balance.ui.components.HardwareOledCard
import com.mc02.balance.ui.components.HipDifferentialGuardBar
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.MicroAccentKind
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.SegmentedMatrixBar
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import kotlin.math.abs

@Composable
fun Pose3dAndLegsScreen(state: BalanceUiState) {
    val p = Mc02Theme.palette
    val widthClass = LocalMc02WidthClass.current

    var camAzimuthDeg by remember { mutableFloatStateOf(DEFAULT_POSE_AZ_DEG) }
    var camElevationDeg by remember { mutableFloatStateOf(DEFAULT_POSE_EL_DEG) }
    var camZoom by remember { mutableFloatStateOf(DEFAULT_POSE_ZOOM) }
    var glossaryExpanded by remember { mutableStateOf(false) }

    val cache = rememberPoseDrawCache()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
    ) {
        ModuleIndexBand(
            index = "03",
            title = "姿态与轮腿",
            tag = "50HZ QUATERNION PFD // O-A-C-E-F-Q-K-W",
            microAccent = MicroAccentKind.ORBITAL_SPRING
        )

        if (widthClass == Mc02WidthClass.COMPACT) {
            PosePfdPanel(
                state = state,
                camAzimuthDeg = camAzimuthDeg,
                camElevationDeg = camElevationDeg,
                camZoom = camZoom,
                onAzimuthChange = { camAzimuthDeg = it },
                onElevationChange = { camElevationDeg = it },
                onZoomChange = { camZoom = it },
                onResetCamera = {
                    camAzimuthDeg = DEFAULT_POSE_AZ_DEG
                    camElevationDeg = DEFAULT_POSE_EL_DEG
                    camZoom = DEFAULT_POSE_ZOOM
                },
                cache = cache
            )

            DualLegsPanel(
                state = state,
                glossaryExpanded = glossaryExpanded,
                onToggleGlossary = { glossaryExpanded = !glossaryExpanded },
                cache = cache
            )

            FullVehicleHealthPanel(state = state, compact = true)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap),
                verticalAlignment = Alignment.Top
            ) {
                PosePfdPanel(
                    state = state,
                    camAzimuthDeg = camAzimuthDeg,
                    camElevationDeg = camElevationDeg,
                    camZoom = camZoom,
                    onAzimuthChange = { camAzimuthDeg = it },
                    onElevationChange = { camElevationDeg = it },
                    onZoomChange = { camZoom = it },
                    onResetCamera = {
                        camAzimuthDeg = DEFAULT_POSE_AZ_DEG
                        camElevationDeg = DEFAULT_POSE_EL_DEG
                        camZoom = DEFAULT_POSE_ZOOM
                    },
                    cache = cache,
                    modifier = Modifier.weight(0.52f)
                )

                DualLegsPanel(
                    state = state,
                    glossaryExpanded = glossaryExpanded,
                    onToggleGlossary = { glossaryExpanded = !glossaryExpanded },
                    cache = cache,
                    modifier = Modifier.weight(0.48f)
                )
            }

            FullVehicleHealthPanel(state = state, compact = false)
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun PosePfdPanel(
    state: BalanceUiState,
    camAzimuthDeg: Float,
    camElevationDeg: Float,
    camZoom: Float,
    onAzimuthChange: (Float) -> Unit,
    onElevationChange: (Float) -> Unit,
    onZoomChange: (Float) -> Unit,
    onResetCamera: () -> Unit,
    cache: PoseDrawCache,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val ext = state.telemetryExt
    var showCad by remember { mutableStateOf(true) }
    val source = when {
        !state.linkConnected -> "未连接"
        state.lastTelemetryEpochMs == 0L -> "等待遥测"
        state.isTelemetryStale -> "数据中断"
        !state.leftLegPose.valid || !state.rightLegPose.valid -> "腿角无效"
        else -> "${state.linkMode.label} · ${state.telemetryHz} Hz"
    }
    Panel(
        index = 1,
        title = if (showCad) "整车外观 · 轮腿姿态" else "底盘简图",
        tag = source,
        modifier = modifier
    ) {
        ChamferStageContainer(
            watermarkText = if (t.isArmed) "RL-RUN" else "POSE 3D",
            contentPadding = 6.dp
        ) {
            Pose3dScene(
                cad = showCad,
                frameMs = if (state.linkConnected && !state.isTelemetryStale) state.lastTelemetryEpochMs else 0L,
                telemetry = t,
                leftPose = state.leftLegPose,
                rightPose = state.rightLegPose,
                camAzimuthDeg = camAzimuthDeg,
                camElevationDeg = camElevationDeg,
                zoom = camZoom,
                onAzimuthChange = onAzimuthChange,
                onElevationChange = onElevationChange,
                onZoomChange = onZoomChange,
                cache = cache,
                gimbalYawRad = ext.gimbalYawRad,
                gimbalPitchRad = ext.gimbalPitchRad,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.45f)
                    .heightIn(min = 220.dp)
            )
        }

        // Pin 2 OLED attitude & virtual leg length 3-row matrix strip
        val maxTiltDeg = maxOf(abs(t.rollDeg), abs(t.pitchDeg))
        val tiltFrac = (maxTiltDeg / 45f).coerceIn(0f, 1f)
        HardwareOledCard(
            dotTitle = "POSE 3D",
            leftMeta = "R %+.1f° · P %+.1f°".format(t.rollDeg, t.pitchDeg),
            rightMeta = "L0 %.2f / %.2f M".format(state.leftLegPose.virtualLengthM, state.rightLegPose.virtualLengthM),
            accentColor = if (maxTiltDeg >= 30f) p.danger else if (maxTiltDeg >= 20f) p.amber else p.spot
        ) {
            SegmentedMatrixBar(
                fraction = tiltFrac,
                columns = 28,
                rows = 3,
                activeColor = Color.White,
                warnFraction = 0.45f,
                dangerFraction = 0.72f,
                onOledSurface = true,
                barHeight = 14.dp
            )
        }

        // Quick-view camera SegmentedKeyChip strip (ISO / 侧视 / 正视 / 俯视 / 复位)
        val isIso = abs(camAzimuthDeg - DEFAULT_POSE_AZ_DEG) < 2f && abs(camElevationDeg - DEFAULT_POSE_EL_DEG) < 2f
        val isSide = abs(camAzimuthDeg - 90f) < 2f && abs(camElevationDeg) < 2f
        val isFront = abs(camAzimuthDeg) < 2f && abs(camElevationDeg) < 2f
        val isTop = abs(camElevationDeg - 89f) < 2f
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SegmentedKeyChip(
                label = "ISO",
                selected = isIso,
                onClick = {
                    onAzimuthChange(DEFAULT_POSE_AZ_DEG)
                    onElevationChange(DEFAULT_POSE_EL_DEG)
                },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "侧视",
                selected = isSide,
                onClick = {
                    onAzimuthChange(90f)
                    onElevationChange(0f)
                },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "正视",
                selected = isFront,
                onClick = {
                    onAzimuthChange(0f)
                    onElevationChange(0f)
                },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "俯视",
                selected = isTop,
                onClick = {
                    onAzimuthChange(90f)
                    onElevationChange(89f)
                },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "复位",
                selected = false,
                onClick = onResetCamera,
                modifier = Modifier.weight(1f)
            )
        }

        // CAD / 简图 toggle + zoom keys (- / +)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SegmentedKeyChip(
                label = if (showCad) "CAD 38-LINK" else "简图",
                selected = showCad,
                onClick = { showCad = !showCad },
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "−",
                onClick = {
                    onZoomChange((camZoom / 1.15f).coerceIn(MIN_POSE_ZOOM, MAX_POSE_ZOOM))
                },
                modifier = Modifier.width(58.dp)
            )
            Text(
                text = "%.1fX".format(camZoom),
                color = Mc02Theme.palette.ink2,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1
            )
            SecondaryKey(
                text = "＋",
                onClick = {
                    onZoomChange((camZoom * 1.15f).coerceIn(MIN_POSE_ZOOM, MAX_POSE_ZOOM))
                },
                modifier = Modifier.width(58.dp)
            )
        }

        AttitudeIndicator(
            rollDeg = t.rollDeg,
            pitchDeg = t.pitchDeg,
            tiltAlarm = t.upInBody[2] <= 0.72f,
            cache = cache,
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DualLegsPanel(
    state: BalanceUiState,
    glossaryExpanded: Boolean,
    onToggleGlossary: () -> Unit,
    cache: PoseDrawCache,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val t = state.telemetry

    Panel(
        index = 2,
        title = "双侧 CAD 闭链多连杆轮腿",
        tag = "O-A-C-E-F-Q-K-W",
        modifier = modifier
    ) {
        // 5-color CAD legend (0px solid squares)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CadLegendSquare("前曲柄", p.cad1)
            CadLegendSquare("大小腿", p.cad2)
            CadLegendSquare("连杆摇臂", p.cad3)
            CadLegendSquare("上拉杆", p.cad4)
            CadLegendSquare("六寸轮", p.cad5)
        }

        SecondaryKey(
            text = if (glossaryExpanded) "收起针脚说明 O..W" else "针脚说明 O..W",
            onClick = onToggleGlossary,
            minHeight = Mc02Dimens.MinTouch,
            modifier = Modifier.fillMaxWidth()
        )

        if (glossaryExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("O 髋关节主轴（小米电机）   A 前曲柄销", color = p.ink2, style = Mc02TextStyles.codeTag)
                Text("C 连杆-摇臂销             E 三孔摇臂机架轴", color = p.ink2, style = Mc02TextStyles.codeTag)
                Text("F 摇臂上拉销              Q 上拉杆-小腿销", color = p.ink2, style = Mc02TextStyles.codeTag)
                Text("K 膝关节                  W 六寸轮心 (R=75mm)", color = p.ink2, style = Mc02TextStyles.codeTag)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LegSagittalColumn(
                sideTag = "L",
                title = "左腿",
                chainTag = "LF / LR",
                pose = state.leftLegPose,
                tauFront = t.tauHipNm[0],
                tauRear = t.tauHipNm[1],
                wheelSpeed = t.dqWheelRadS[0],
                wheelTorque = t.tauWheelNm[0],
                rockerPath = cache.leftRocker,
                cache = cache,
                modifier = Modifier.weight(1f)
            )
            LegSagittalColumn(
                sideTag = "R",
                title = "右腿",
                chainTag = "RF / RR",
                pose = state.rightLegPose,
                tauFront = t.tauHipNm[2],
                tauRear = t.tauHipNm[3],
                wheelSpeed = t.dqWheelRadS[1],
                wheelTorque = t.tauWheelNm[1],
                rockerPath = cache.rightRocker,
                cache = cache,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun CadLegendSquare(label: String, color: Color) {
    val p = Mc02Theme.palette
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color)
                .border(0.5.dp, p.matrixStrong)
        )
        Text(
            text = label,
            color = p.ink2,
            style = Mc02TextStyles.labelUi,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun LegSagittalColumn(
    sideTag: String,
    title: String,
    chainTag: String,
    pose: ClosedChainLegPose,
    tauFront: Float,
    tauRear: Float,
    wheelSpeed: Float,
    wheelTorque: Float,
    rockerPath: Path,
    cache: PoseDrawCache,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairlinePx = with(LocalDensity.current) { Mc02Dimens.hairlineDp().toPx() }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusBlock(
                text = sideTag,
                fillColor = p.cobalt,
                textColor = Color.White
            )
            Text(
                text = title,
                color = p.ink,
                style = Mc02TextStyles.titlePanel,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = chainTag,
                color = p.ink3,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                softWrap = false
            )
        }

        LegSagittal2d(
            pose = pose,
            rockerPath = rockerPath,
            cache = cache,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )

        // Exposed 2-col x 5-row spec matrix (hip, tau, wheel, legLen, knee)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .exposedMatrix(
                    cols = 2,
                    rows = 5,
                    lineColor = p.matrixLine,
                    drawOuterBorder = true,
                    strokePx = hairlinePx
                )
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "HIP qF",
                    value = "%+.3f".format(pose.qFrontRad),
                    valueColor = p.cad1,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "HIP qR",
                    value = "%+.3f".format(pose.qRearRad),
                    valueColor = p.cad2,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "TAU τF",
                    value = "%+.2f".format(tauFront),
                    valueColor = p.ink2,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "TAU τR",
                    value = "%+.2f".format(tauRear),
                    valueColor = p.ink2,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "WHEEL ω",
                    value = "%+.1f".format(wheelSpeed),
                    valueColor = p.cad5,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "TAU τW",
                    value = "%+.2f".format(wheelTorque),
                    valueColor = p.cad4,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "LEG L0",
                    value = "%3.0fmm".format(pose.virtualLengthM * 1000f),
                    valueColor = p.ink,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "LEG θ",
                    value = "%+.1f°".format(Math.toDegrees(pose.virtualPitchRad.toDouble())),
                    valueColor = p.ink,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "KNEE",
                    value = "%+.1f°".format(Math.toDegrees(pose.kneeRelAngleRad.toDouble())),
                    valueColor = p.cad2,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "IK",
                    value = if (pose.valid) "VALID" else "NOMINAL",
                    valueColor = if (pose.valid) p.mintInk else p.amberInk,
                    valueStyle = Mc02TextStyles.metricCompact.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun FullVehicleHealthPanel(
    state: BalanceUiState,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val ext = state.telemetryExt
    val hasExt = state.hasTelemetryExt

    Panel(
        index = 3,
        title = "全车执行器健康、髋差动限位与云台/头部 IMU",
        tag = if (hasExt) "0x86 EXT // 6-MOTOR" else "0x86 EXT WAIT",
        badgeColor = if (hasExt && ext.isHipDiffGuardTripped) p.danger else p.cobalt,
        modifier = modifier
    ) {
        // Paired Hip Differential Guards (-1.16..+1.06 rad)
        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HipDifferentialGuardBar(
                    label = "左腿差动 (qLF - qLR)",
                    diffRad = state.hipDiffLeftRad
                )
                HipDifferentialGuardBar(
                    label = "右腿差动 (qRF - qRR)",
                    diffRad = state.hipDiffRightRad
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                HipDifferentialGuardBar(
                    label = "左腿差动 (qLF - qLR)",
                    diffRad = state.hipDiffLeftRad,
                    modifier = Modifier.weight(1f)
                )
                HipDifferentialGuardBar(
                    label = "右腿差动 (qRF - qRR)",
                    diffRad = state.hipDiffRightRad,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        if (compact) {
            MotorHealthStrip(state = state)
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            TurretImuOdomMatrix(state = state)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                MotorHealthStrip(
                    state = state,
                    modifier = Modifier.weight(0.54f)
                )
                TurretImuOdomMatrix(
                    state = state,
                    modifier = Modifier.weight(0.46f)
                )
            }
        }
    }
}

@Composable
private fun MotorHealthStrip(
    state: BalanceUiState,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val t = state.telemetry
    val ext = state.telemetryExt
    val hasExt = state.hasTelemetryExt

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "6-ACTUATOR HEALTH & THERMAL // 六电机健康与温升",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
        ) {
            val hipLabels = arrayOf("LF 髋前", "LR 髋后", "RF 髋前", "RR 髋后")
            for (i in 0..3) {
                val qTgtText = if (hasExt) "%+.3f".format(ext.qHipTargetRad.getOrElse(i) { 0f }) else "--"
                MotorHealthRow(
                    name = hipLabels[i],
                    online = t.isHipMotorOnline(i),
                    primaryMetric = "q %+.3f / tgt %s".format(t.qHipRad.getOrElse(i) { 0f }, qTgtText),
                    torqueMetric = "τ %+.2fNm".format(t.tauHipNm.getOrElse(i) { 0f }),
                    tempC = if (hasExt) ext.hipTempC.getOrNull(i) else null,
                    faultCode = if (hasExt) ext.hipFaultState.getOrNull(i) else null
                )
                HorizontalDivider(thickness = hairline, color = p.matrixLine)
            }
            val wheelLabels = arrayOf("WL 左轮", "WR 右轮")
            for (i in 0..1) {
                MotorHealthRow(
                    name = wheelLabels[i],
                    online = t.isWheelMotorOnline(i),
                    primaryMetric = "ω %+.2f rad/s".format(t.dqWheelRadS.getOrElse(i) { 0f }),
                    torqueMetric = "τ %+.2fNm".format(t.tauWheelNm.getOrElse(i) { 0f }),
                    tempC = if (hasExt) ext.wheelTempC.getOrNull(i) else null,
                    faultCode = null
                )
                if (i == 0) HorizontalDivider(thickness = hairline, color = p.matrixLine)
            }
        }
    }
}

@Composable
private fun MotorHealthRow(
    name: String,
    online: Boolean,
    primaryMetric: String,
    torqueMetric: String,
    tempC: Int?,
    faultCode: Int?
) {
    val p = Mc02Theme.palette
    val tempVal = tempC ?: 0
    val tempColor = when {
        tempC == null -> p.ink3
        tempVal >= 65 -> p.danger
        tempVal >= 50 -> p.amber
        else -> p.mint
    }
    val tempTextColor = when {
        tempC == null -> p.ink3
        tempVal >= 65 -> p.danger
        tempVal >= 50 -> p.amberInk
        else -> p.mintInk
    }
    val tempText = if (tempC != null) "%2d°C".format(tempVal) else "--°C"
    val tempFrac = if (tempC != null) (tempVal / 80f).coerceIn(0f, 1f) else 0f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(if (online) p.mint else p.danger)
        )
        Text(
            text = name,
            color = p.ink,
            style = Mc02TextStyles.labelUi,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(56.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = primaryMetric,
                color = p.ink,
                style = Mc02TextStyles.codeTag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = torqueMetric,
                color = p.ink2,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                softWrap = false
            )
        }
        // Thermal bar + °C readout
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.width(66.dp)
        ) {
            Text(
                text = tempText,
                color = tempTextColor,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                softWrap = false
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(p.surface)
                    .border(0.5.dp, p.matrixLine)
            ) {
                if (tempFrac > 0f) {
                    drawRect(
                        color = tempColor,
                        topLeft = Offset.Zero,
                        size = Size(size.width * tempFrac, size.height)
                    )
                }
            }
        }
        if (faultCode != null) {
            StatusBlock(
                text = if (faultCode == 0) "OK" else "F$faultCode",
                fillColor = if (faultCode == 0) p.mint else p.danger,
                textColor = Color.Black
            )
        }
    }
}

@Composable
private fun TurretImuOdomMatrix(
    state: BalanceUiState,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairlinePx = with(LocalDensity.current) { Mc02Dimens.hairlineDp().toPx() }
    val ext = state.telemetryExt
    val hasExt = state.hasTelemetryExt

    val yawDegText = if (hasExt) "%+.1f°".format(Math.toDegrees(ext.gimbalYawRad.toDouble())) else "--"
    val pitchDegText = if (hasExt) "%+.1f°".format(Math.toDegrees(ext.gimbalPitchRad.toDouble())) else "--"
    val yawVelTau = if (hasExt) "%+.2fr/s %+.2fNm".format(ext.gimbalDyawRadS, ext.gimbalTauNm.getOrElse(0) { 0f }) else "--"
    val pitchVelTau = if (hasExt) "%+.2fr/s %+.2fNm".format(ext.gimbalDpitchRadS, ext.gimbalTauNm.getOrElse(1) { 0f }) else "--"
    val headRpyText = if (hasExt) {
        "%+.1f / %+.1f / %+.1f".format(
            ext.headImuRpyDeg.getOrElse(0) { 0f },
            ext.headImuRpyDeg.getOrElse(1) { 0f },
            ext.headImuRpyDeg.getOrElse(2) { 0f }
        )
    } else "-- / -- / --"
    val l0Text = if (hasExt) {
        "%.0f / %.0f".format(ext.l0M.getOrElse(0) { 0f } * 1000f, ext.l0M.getOrElse(1) { 0f } * 1000f)
    } else "-- / --"
    val staggerText = if (hasExt) "%+.1f".format(ext.staggerMm) else "--"
    val vEstText = if (hasExt) "%+.2f".format(ext.vEstMps) else "--"
    val busVatText = if (hasExt) {
        "%.1fV  %.1fA  %.0fW".format(ext.batteryV, ext.busCurrentA, state.busPowerW)
    } else "--V  --A  --W"

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "TURRET / HEAD IMU / ODOM / POWER // 云台与里程计",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .exposedMatrix(
                    cols = 2,
                    rows = 4,
                    lineColor = p.matrixLine,
                    drawOuterBorder = true,
                    strokePx = hairlinePx
                )
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "云台 YAW",
                    value = yawDegText,
                    unit = "deg",
                    valueColor = p.violet,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "云台 PITCH",
                    value = pitchDegText,
                    unit = "deg",
                    valueColor = p.cobaltInk,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "YAW ω / τ",
                    value = yawVelTau,
                    valueColor = p.ink2,
                    valueStyle = Mc02TextStyles.codeTag,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "PITCH ω / τ",
                    value = pitchVelTau,
                    valueColor = p.ink2,
                    valueStyle = Mc02TextStyles.codeTag,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "头部 IMU R/P/Y",
                    value = headRpyText,
                    unit = "deg",
                    valueColor = p.ink,
                    valueStyle = Mc02TextStyles.codeTag,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "MCU 腿长 L0 L/R",
                    value = l0Text,
                    unit = "mm",
                    valueColor = p.mintInk,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = "轮距错位 / vEst",
                    value = "$staggerText mm · $vEstText m/s",
                    valueColor = if (hasExt && abs(ext.staggerMm) > 9f) p.amberInk else p.ink,
                    valueStyle = Mc02TextStyles.codeTag,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "母线 V / A / W",
                    value = busVatText,
                    valueColor = if (hasExt && ext.batteryV in 0.1f..21.5f) p.danger else p.amberInk,
                    valueStyle = Mc02TextStyles.codeTag,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
