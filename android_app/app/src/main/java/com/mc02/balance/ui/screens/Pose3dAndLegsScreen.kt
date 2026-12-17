package com.mc02.balance.ui.screens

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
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
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState

@Composable
fun Pose3dAndLegsScreen(state: BalanceUiState) {
    val p = Mc02Theme.palette
    val widthClass = LocalMc02WidthClass.current
    val t = state.telemetry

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
            tag = "50HZ QUATERNION PFD // O-A-C-E-F-Q-K-W"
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
    val t = state.telemetry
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
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.45f)
                .heightIn(min = 220.dp)
        )

        // Orbit reset + zoom keys (- / reset / +)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SecondaryKey(
                text = if (showCad) "切换简图" else "切换 CAD",
                sublabel = if (showCad) "轮角估算" else "简图",
                onClick = { showCad = !showCad },
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "复位视角",
                sublabel = "%.1fX".format(camZoom),
                onClick = onResetCamera,
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "−",
                onClick = {
                    onZoomChange((camZoom / 1.15f).coerceIn(MIN_POSE_ZOOM, MAX_POSE_ZOOM))
                },
                modifier = Modifier.width(64.dp)
            )
            SecondaryKey(
                text = "＋",
                onClick = {
                    onZoomChange((camZoom * 1.15f).coerceIn(MIN_POSE_ZOOM, MAX_POSE_ZOOM))
                },
                modifier = Modifier.width(64.dp)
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
