package com.mc02.balance.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.Vec2M
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.ui.components.SectionCard
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.theme.AmberWarn
import com.mc02.balance.ui.theme.BgCardElevated
import com.mc02.balance.ui.theme.BgDeep
import com.mc02.balance.ui.theme.BorderSubtle
import com.mc02.balance.ui.theme.CrimsonDanger
import com.mc02.balance.ui.theme.CyanAccent
import com.mc02.balance.ui.theme.EmeraldOk
import com.mc02.balance.ui.theme.OrangeAccent
import com.mc02.balance.ui.theme.TextPrimary
import com.mc02.balance.ui.theme.TextSecondary
import com.mc02.balance.ui.theme.VioletAccent
import com.mc02.balance.viewmodel.BalanceUiState
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun Pose3dAndLegsScreen(state: BalanceUiState) {
    val t = state.telemetry
    var camAzimuthDeg by remember { mutableFloatStateOf(-36f) }
    var camElevationDeg by remember { mutableFloatStateOf(22f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1) 3D Quaternion Attitude & Chassis Wireframe Visualizer
        SectionCard(
            title = "三维四元数姿态同步与虚拟地平线 (50 Hz 实时渲染)",
            subtitle = "手指拖拽画布可自由旋转 3D 观察视角；+X 红轴朝车头正前，+Y 绿轴朝左，+Z 蓝轴朝上。"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill("Roll %+.1f°".format(t.rollDeg), CyanAccent)
                    StatusPill("Pitch %+.1f°".format(t.pitchDeg), EmeraldOk)
                    StatusPill("Yaw %+.1f°".format(t.yawDeg), VioletAccent)
                }
                OutlinedButton(
                    onClick = {
                        camAzimuthDeg = -36f
                        camElevationDeg = 22f
                    }
                ) {
                    Text("复位视角", fontSize = 11.sp)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .background(BgDeep, RoundedCornerShape(12.dp))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            camAzimuthDeg = (camAzimuthDeg + dragAmount.x * 0.35f) % 360f
                            camElevationDeg = (camElevationDeg + dragAmount.y * 0.25f).coerceIn(-65f, 75f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawChassis3dScene(
                        telemetry = t,
                        leftPose = state.leftLegPose,
                        rightPose = state.rightLegPose,
                        camAzDeg = camAzimuthDeg,
                        camElDeg = camElevationDeg
                    )
                }

                Text(
                    text = "q=[%+.2f, %+.2f, %+.2f, %+.2f]  cos(tilt)=%.3f".format(
                        t.qw, t.qx, t.qy, t.qz, t.upInBody[2]
                    ),
                    color = if (t.upInBody[2] > 0.72f) TextSecondary else CrimsonDanger,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                )
            }
        }

        // 2) Dual Closed-Chain CAD Multi-Bar Wheel-Leg Kinematics Visualizer
        SectionCard(
            title = "双侧 CAD 闭链多连杆轮腿运动学同步 (O-A-C-E-F-Q-K-W)",
            subtitle = "精确解算自 MC02-Infantry-RL 实车 CAD 轴位：蓝=前曲柄(LF/RF)，绿=大腿与小腿(LR/RR)，紫=二孔连杆与三孔摇臂，橙=上拉杆与六寸轮。",
            accent = EmeraldOk
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LegSagittalCard(
                    title = "左腿 (LF/LR)",
                    pose = state.leftLegPose,
                    tauFront = t.tauHipNm[0],
                    tauRear = t.tauHipNm[1],
                    wheelSpeed = t.dqWheelRadS[0],
                    wheelTorque = t.tauWheelNm[0],
                    modifier = Modifier.weight(1f)
                )
                LegSagittalCard(
                    title = "右腿 (RF/RR)",
                    pose = state.rightLegPose,
                    tauFront = t.tauHipNm[2],
                    tauRear = t.tauHipNm[3],
                    wheelSpeed = t.dqWheelRadS[1],
                    wheelTorque = t.tauWheelNm[1],
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun LegSagittalCard(
    title: String,
    pose: ClosedChainLegPose,
    tauFront: Float,
    tauRear: Float,
    wheelSpeed: Float,
    wheelTorque: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(BgCardElevated, RoundedCornerShape(12.dp))
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(
                text = "L0=%.0fmm".format(pose.virtualLengthM * 1000f),
                color = CyanAccent,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .background(BgDeep, RoundedCornerShape(8.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawClosedChainLeg2d(pose)
            }
        }

        Text(
            text = "qF=%+.2f qR=%+.2f rad".format(pose.qFrontRad, pose.qRearRad),
            color = TextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = "τ=[%+.1f, %+.1f]Nm".format(tauFront, tauRear),
            color = EmeraldOk,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = "轮 ω=%+.1fr/s τ=%+.2fNm".format(wheelSpeed, wheelTorque),
            color = AmberWarn,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

private fun DrawScope.drawClosedChainLeg2d(pose: ClosedChainLegPose) {
    // Sagittal frame: +fwdM -> right (+X screen), +upM -> up (-Y screen)
    // Hip O anchored in upper-middle so full 0.45m leg + 0.075m tire fits comfortably
    val scale = size.minDimension * 1.65f // pixels per meter
    val origin = Offset(size.width * 0.56f, size.height * 0.24f)

    fun mapPt(v: Vec2M): Offset = Offset(
        x = origin.x + v.fwdM * scale,
        y = origin.y - v.upM * scale
    )

    val pO = mapPt(pose.hipO)
    val pA = mapPt(pose.frontPinA)
    val pC = mapPt(pose.rockerPinC)
    val pE = mapPt(pose.thighPinE)
    val pK = mapPt(pose.kneeBearingK)
    val pF = mapPt(pose.rockerTiePinF)
    val pQ = mapPt(pose.shinTiePinQ)
    val pW = mapPt(pose.wheelAxleW)

    val wheelRadiusPx = WheelLegKinematics.WHEEL_RADIUS_M * scale
    val groundY = pW.y + wheelRadiusPx

    // Ground contact reference line
    drawLine(
        color = BorderSubtle,
        start = Offset(8f, groundY),
        end = Offset(size.width - 8f, groundY),
        strokeWidth = 2f
    )

    // Virtual leg pendulum O -> W (dashed cyan)
    drawLine(
        color = CyanAccent.copy(alpha = 0.45f),
        start = pO,
        end = pW,
        strokeWidth = 2.5f,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    )

    // Chassis top bar around hip O
    drawLine(
        color = TextPrimary.copy(alpha = 0.8f),
        start = Offset(pO.x - 0.14f * scale, pO.y),
        end = Offset(pO.x + 0.14f * scale, pO.y),
        strokeWidth = 6f,
        cap = StrokeCap.Round
    )
    // Small forward nose arrow on chassis bar
    drawCircle(color = CrimsonDanger, radius = 4.5f, center = Offset(pO.x + 0.14f * scale, pO.y))

    // Three-hole rocker triangle C - E - F (filled translucent violet + stroke)
    val rockerPath = Path().apply {
        moveTo(pC.x, pC.y)
        lineTo(pE.x, pE.y)
        lineTo(pF.x, pF.y)
        close()
    }
    drawPath(rockerPath, color = VioletAccent.copy(alpha = 0.22f))
    drawPath(rockerPath, color = VioletAccent, style = Stroke(width = 3f))

    // Front crank O -> A (Cyan) & Two-hole coupler A -> C (Violet)
    drawLine(CyanAccent, pO, pA, strokeWidth = 5.5f, cap = StrokeCap.Round)
    drawLine(VioletAccent, pA, pC, strokeWidth = 4f, cap = StrokeCap.Round)

    // Rear thigh O -> E -> K (Emerald)
    drawLine(EmeraldOk, pO, pK, strokeWidth = 6.5f, cap = StrokeCap.Round)

    // Upper short tie rod F -> Q (Orange)
    drawLine(OrangeAccent, pF, pQ, strokeWidth = 3.5f, cap = StrokeCap.Round)

    // Lower shin K -> Q -> W (Emerald bright)
    drawLine(EmeraldOk, pK, pW, strokeWidth = 5.5f, cap = StrokeCap.Round)

    // 6-inch Tire & Wheel Hub at W
    drawCircle(
        color = AmberWarn.copy(alpha = 0.20f),
        radius = wheelRadiusPx,
        center = pW
    )
    drawCircle(
        color = AmberWarn,
        radius = wheelRadiusPx,
        center = pW,
        style = Stroke(width = 4f)
    )

    // Joint pins
    listOf(pA, pC, pE, pF, pQ).forEach { pt ->
        drawCircle(color = TextPrimary, radius = 3.5f, center = pt)
    }
    drawCircle(color = EmeraldOk, radius = 5f, center = pK)
    drawCircle(color = CyanAccent, radius = 6f, center = pO)
    drawCircle(color = AmberWarn, radius = 5f, center = pW)
}

private fun DrawScope.drawChassis3dScene(
    telemetry: TelemetryFrame,
    leftPose: ClosedChainLegPose,
    rightPose: ClosedChainLegPose,
    camAzDeg: Float,
    camElDeg: Float
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.48f
    val scale = size.minDimension * 1.15f

    val az = Math.toRadians(camAzDeg.toDouble()).toFloat()
    val el = Math.toRadians(camElDeg.toDouble()).toFloat()
    val cosAz = cos(az)
    val sinAz = sin(az)
    val cosEl = cos(el)
    val sinEl = sin(el)

    // Rotate body vector v_body -> v_world by unit quaternion q = (w, x, y, z)
    val qw = telemetry.qw
    val qx = telemetry.qx
    val qy = telemetry.qy
    val qz = telemetry.qz

    fun bodyToWorld(bx: Float, by: Float, bz: Float): FloatArray {
        // t = 2 * cross(q_vec, v)
        val tx = 2f * (qy * bz - qz * by)
        val ty = 2f * (qz * bx - qx * bz)
        val tz = 2f * (qx * by - qy * bx)
        val wx = bx + qw * tx + (qy * tz - qz * ty)
        val wy = by + qw * ty + (qz * tx - qx * tz)
        val wz = bz + qw * tz + (qx * ty - qy * tx)
        return floatArrayOf(wx, wy, wz)
    }

    // World (+X fwd, +Y left, +Z up) -> Isometric perspective 2D screen coordinates
    fun projectWorld(wx: Float, wy: Float, wz: Float): Offset {
        // Orbit around world Z by az, then tilt by el
        val rx = wx * cosAz - wy * sinAz
        val ry = wx * sinAz + wy * cosAz
        val screenRight = ry
        val screenUp = wz * cosEl - rx * sinEl
        val depth = rx * cosEl + wz * sinEl
        val persp = 1.4f / (1.8f - depth.coerceIn(-0.9f, 0.9f))
        return Offset(
            x = cx + screenRight * scale * persp,
            y = cy - screenUp * scale * persp
        )
    }

    fun projectBody(bx: Float, by: Float, bz: Float): Offset {
        val w = bodyToWorld(bx, by, bz)
        return projectWorld(w[0], w[1], w[2])
    }

    // 1) Draw fixed world ground grid at Z = -0.36m
    val gridZ = -0.36f
    for (g in -2..2) {
        val coord = g * 0.16f
        drawLine(
            color = BorderSubtle.copy(alpha = 0.55f),
            start = projectWorld(-0.32f, coord, gridZ),
            end = projectWorld(0.32f, coord, gridZ),
            strokeWidth = 1.5f
        )
        drawLine(
            color = BorderSubtle.copy(alpha = 0.55f),
            start = projectWorld(coord, -0.32f, gridZ),
            end = projectWorld(coord, 0.32f, gridZ),
            strokeWidth = 1.5f
        )
    }

    // 2) Draw 3D chassis body box (0.36m x 0.30m x 0.10m)
    val hx = WheelLegKinematics.CHASSIS_LENGTH_M * 0.5f
    val hy = WheelLegKinematics.CHASSIS_WIDTH_M * 0.5f
    val hz = WheelLegKinematics.CHASSIS_HEIGHT_M * 0.5f
    val corners = arrayOf(
        projectBody(-hx, -hy, -hz), projectBody(+hx, -hy, -hz),
        projectBody(+hx, +hy, -hz), projectBody(-hx, +hy, -hz),
        projectBody(-hx, -hy, +hz), projectBody(+hx, -hy, +hz),
        projectBody(+hx, +hy, +hz), projectBody(-hx, +hy, +hz)
    )
    val edges = arrayOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 0,
        4 to 5, 5 to 6, 6 to 7, 7 to 4,
        0 to 4, 1 to 5, 2 to 6, 3 to 7
    )
    for ((a, b) in edges) {
        val isFrontEdge = (a == 1 && b == 2) || (a == 5 && b == 6) || (a == 1 && b == 5) || (a == 2 && b == 6)
        drawLine(
            color = if (isFrontEdge) CrimsonDanger else CyanAccent,
            start = corners[a],
            end = corners[b],
            strokeWidth = if (isFrontEdge) 4f else 2.8f
        )
    }

    // 3) Draw 3D Left (+Y = +0.20m) and Right (-Y = -0.20m) leg chains & wheels
    val halfTrack = WheelLegKinematics.TRACK_WIDTH_M * 0.5f
    fun drawLeg3d(pose: ClosedChainLegPose, ySide: Float) {
        val hip = projectBody(0f, ySide, 0f)
        val knee = projectBody(pose.kneeBearingK.fwdM, ySide, pose.kneeBearingK.upM)
        val wheel = projectBody(pose.wheelAxleW.fwdM, ySide, pose.wheelAxleW.upM)
        val crank = projectBody(pose.frontPinA.fwdM, ySide, pose.frontPinA.upM)
        val coupler = projectBody(pose.rockerPinC.fwdM, ySide, pose.rockerPinC.upM)

        drawLine(CyanAccent, hip, crank, strokeWidth = 3.5f, cap = StrokeCap.Round)
        drawLine(VioletAccent, crank, coupler, strokeWidth = 2.8f, cap = StrokeCap.Round)
        drawLine(EmeraldOk, hip, knee, strokeWidth = 5f, cap = StrokeCap.Round)
        drawLine(EmeraldOk, knee, wheel, strokeWidth = 4.5f, cap = StrokeCap.Round)

        // 3D wheel rim circle approximated by 16-segment polygon in sagittal plane at y = ySide
        val r = WheelLegKinematics.WHEEL_RADIUS_M
        var prev = projectBody(pose.wheelAxleW.fwdM + r, ySide, pose.wheelAxleW.upM)
        for (seg in 1..16) {
            val ang = (seg * 2.0 * Math.PI / 16.0).toFloat()
            val next = projectBody(
                pose.wheelAxleW.fwdM + r * cos(ang),
                ySide,
                pose.wheelAxleW.upM + r * sin(ang)
            )
            drawLine(AmberWarn, prev, next, strokeWidth = 3.5f)
            prev = next
        }
        drawCircle(AmberWarn, radius = 4.5f, center = wheel)
    }

    drawLeg3d(rightPose, -halfTrack)
    drawLeg3d(leftPose, +halfTrack)

    // 4) Draw Body Coordinate Triad (+X Red Forward, +Y Green Left, +Z Blue Up)
    val origin = projectBody(0f, 0f, 0f)
    drawLine(CrimsonDanger, origin, projectBody(0.24f, 0f, 0f), strokeWidth = 4.5f, cap = StrokeCap.Round)
    drawLine(EmeraldOk, origin, projectBody(0f, 0.22f, 0f), strokeWidth = 3.5f, cap = StrokeCap.Round)
    drawLine(CyanAccent, origin, projectBody(0f, 0f, 0.22f), strokeWidth = 3.5f, cap = StrokeCap.Round)
}
