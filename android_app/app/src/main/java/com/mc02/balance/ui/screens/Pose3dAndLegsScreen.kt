package com.mc02.balance.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.Vec2M
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.ui.components.InstrumentModuleCard
import com.mc02.balance.ui.components.ViewportFrame
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BgPanel
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.BorderStrong
import com.mc02.balance.ui.theme.CanvasDeep
import com.mc02.balance.ui.theme.GridSubtle
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.SignalAmber
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.ui.theme.SignalDanger
import com.mc02.balance.ui.theme.SignalMint
import com.mc02.balance.ui.theme.SignalOrange
import com.mc02.balance.ui.theme.SignalViolet
import com.mc02.balance.viewmodel.BalanceUiState
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun Pose3dAndLegsScreen(state: BalanceUiState) {
    val t = state.telemetry
    var camAzimuthDeg by remember { mutableFloatStateOf(DEFAULT_AZ_DEG) }
    var camElevationDeg by remember { mutableFloatStateOf(DEFAULT_EL_DEG) }
    val density = LocalDensity.current
    val flingScope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    // Everything the draw scopes need (Paths, dash effects, pre-measured labels, trig tables) is built once.
    val cache = remember(measurer, density) { PoseDrawCache(measurer, density.density) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Mc02Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.ModuleSpacing)
    ) {
        // 01) 3D Quaternion Attitude & Chassis Wireframe PFD Viewport
        InstrumentModuleCard(
            indexTag = "01",
            title = "三维四元数姿态与机身线框",
            microTag = "50HZ QUATERNION PFD",
            subtitle = "拖拽视口可旋转 3D 观察视角（松手有惯性）；+X 红轴向前、+Y 绿轴向左、+Z 青轴向上，白色虚线为重力方向。",
            accent = SignalCyan
        ) {
            ViewportFrame(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(284.dp)
                    .pointerInput(Unit) {
                        val tracker = VelocityTracker()
                        var fling: Job? = null
                        detectDragGestures(
                            onDragStart = {
                                fling?.cancel()
                                tracker.resetTracking()
                            },
                            onDragEnd = {
                                // Horizontal inertia: smooth, decaying orbit after release
                                val v = tracker.calculateVelocity().x * 0.35f
                                if (abs(v) > 20f) {
                                    fling = flingScope.launch {
                                        AnimationState(camAzimuthDeg, v).animateDecay(
                                            exponentialDecay<Float>(frictionMultiplier = 2.2f)
                                        ) {
                                            camAzimuthDeg = value % 360f
                                        }
                                    }
                                }
                            },
                            onDragCancel = {}
                        ) { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            camAzimuthDeg = (camAzimuthDeg + dragAmount.x * 0.35f) % 360f
                            camElevationDeg = (camElevationDeg + dragAmount.y * 0.25f).coerceIn(-65f, 75f)
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Camera angles are read here (draw phase) so dragging never recomposes the screen.
                    drawChassis3dScene(
                        telemetry = t,
                        leftPose = state.leftLegPose,
                        rightPose = state.rightLegPose,
                        camAzDeg = camAzimuthDeg,
                        camElDeg = camElevationDeg,
                        cache = cache
                    )
                }

                // Top-Left HUD: Compact R / P / Y tabular strip
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(BgPanel.copy(alpha = 0.88f), RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AttitudeHudItem("R", t.rollDeg, SignalCyan)
                    AttitudeHudItem("P", t.pitchDeg, SignalMint)
                    AttitudeHudItem("Y", t.yawDeg, SignalViolet)
                }

                // Top-Right HUD: 44.dp reset-camera key
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .heightIn(min = 44.dp)
                        .widthIn(min = 64.dp)
                        .clip(RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .background(BgCell.copy(alpha = 0.92f))
                        .border(1.dp, BorderStrong, RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .clickable(role = Role.Button) {
                            camAzimuthDeg = DEFAULT_AZ_DEG
                            camElevationDeg = DEFAULT_EL_DEG
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "复位视角",
                        color = InkPrimary,
                        style = Mc02TextStyles.labelUi.copy(fontSize = 11.sp),
                        maxLines = 1
                    )
                }

                // Bottom HUD: quaternion (left) and tilt cosine safety indicator (right)
                val tiltSafe = t.upInBody[2] > 0.72f
                Text(
                    text = "q %+.2f %+.2f %+.2f %+.2f".format(t.qw, t.qx, t.qy, t.qz),
                    color = InkSecondary,
                    style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.3.sp),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .background(BgPanel.copy(alpha = 0.86f), RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
                Text(
                    text = "cos %.3f".format(t.upInBody[2]),
                    color = if (tiltSafe) SignalMint else SignalDanger,
                    style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(BgPanel.copy(alpha = 0.86f), RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .border(1.dp, if (tiltSafe) BorderHairline else SignalDanger, RoundedCornerShape(Mc02Dimens.RadiusTag))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }

            // Attitude director strip: world-referenced pitch ladder + roll scale with sky pointer.
            // Convention matches telemetry: Pitch > 0 = nose-down (horizon rises), Roll > 0 = right side down.
            ViewportFrame(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(78.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawAttitudeLadder(
                        rollDeg = t.rollDeg,
                        pitchDeg = t.pitchDeg,
                        alarm = t.upInBody[2] <= 0.72f,
                        cache = cache
                    )
                }
                Text(
                    text = "ADI",
                    color = InkMuted,
                    style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 6.dp)
                )
                Text(
                    text = "±12° · 5°/DIV",
                    color = InkMuted,
                    style = Mc02TextStyles.microLabel.copy(fontSize = 8.5.sp, letterSpacing = 0.4.sp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 8.dp, bottom = 5.dp)
                )
            }
        }

        // 02) Dual Closed-Chain CAD Multi-Bar Wheel-Leg Kinematics Visualizer
        InstrumentModuleCard(
            indexTag = "02",
            title = "双侧 CAD 闭链多连杆轮腿",
            microTag = "O-A-C-E-F-Q-K-W",
            accent = SignalMint
        ) {
            // Compact CAD link color legend
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgCell, RoundedCornerShape(Mc02Dimens.RadiusTag))
                    .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusTag))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CadLegendDot("前曲柄", SignalCyan)
                CadLegendDot("大小腿", SignalMint)
                CadLegendDot("连杆摇臂", SignalViolet)
                CadLegendDot("上拉杆", SignalOrange)
                CadLegendDot("六寸轮", SignalAmber)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LegSagittalCard(
                    sideTag = "L",
                    title = "左腿",
                    chainTag = "LF/LR",
                    pose = state.leftLegPose,
                    tauFront = t.tauHipNm[0],
                    tauRear = t.tauHipNm[1],
                    wheelSpeed = t.dqWheelRadS[0],
                    wheelTorque = t.tauWheelNm[0],
                    rockerPath = cache.leftRocker,
                    cache = cache,
                    modifier = Modifier.weight(1f)
                )
                LegSagittalCard(
                    sideTag = "R",
                    title = "右腿",
                    chainTag = "RF/RR",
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

        Spacer(modifier = Modifier.height(12.dp))
    }
}

private const val DEFAULT_AZ_DEG = -36f
private const val DEFAULT_EL_DEG = 22f

/**
 * Per-density immutable-ish draw cache: reused Paths, dash effects, trig tables and pre-measured
 * glyph runs so neither the 3D scene nor the 2D CAD canvases allocate during the 50 Hz draw loop.
 */
private class PoseDrawCache(private val measurer: TextMeasurer, d: Float) {
    val leftRocker = Path()
    val rightRocker = Path()
    val boxFront = Path()
    val boxTop = Path()

    val dashLong = PathEffect.dashPathEffect(floatArrayOf(7f * d, 5f * d))
    val dashFine = PathEffect.dashPathEffect(floatArrayOf(3f * d, 3f * d))

    // Horizon ring (36 segments) and wheel rim (16 segments) unit-circle tables
    val ringCos = FloatArray(RING_SEGS + 1) { cos(it * 2.0 * Math.PI / RING_SEGS).toFloat() }
    val ringSin = FloatArray(RING_SEGS + 1) { sin(it * 2.0 * Math.PI / RING_SEGS).toFloat() }
    val rimCos = FloatArray(RIM_SEGS + 1) { cos(it * 2.0 * Math.PI / RIM_SEGS).toFloat() }
    val rimSin = FloatArray(RIM_SEGS + 1) { sin(it * 2.0 * Math.PI / RIM_SEGS).toFloat() }

    private fun glyph(text: String, color: Color, size: Float = 10f) = measurer.measure(
        text,
        Mc02TextStyles.microLabel.copy(
            fontSize = size.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.sp,
            color = color
        )
    )

    val triadX = glyph("X", SignalDanger, 11f)
    val triadY = glyph("Y", SignalMint, 11f)
    val triadZ = glyph("Z", SignalCyan, 11f)
    val gravity = glyph("g", InkPrimary, 10f)
    val horizonTag = glyph("HORIZON", InkMuted, 8.5f)

    // O A C E F Q K W — CAD pin tags in link colours
    val pinLabels: Array<TextLayoutResult> = arrayOf(
        glyph("O", SignalCyan, 10.5f),
        glyph("A", SignalCyan, 10.5f),
        glyph("C", SignalViolet, 10.5f),
        glyph("E", SignalViolet, 10.5f),
        glyph("F", SignalViolet, 10.5f),
        glyph("Q", SignalOrange, 10.5f),
        glyph("K", SignalMint, 10.5f),
        glyph("W", SignalAmber, 10.5f)
    )
    val groundTag = glyph("GND", InkMuted, 8.5f)

    // ADI pitch-ladder rung labels (10° / 20° / 30°) and reusable sky-pointer path
    val ladderLabels: Array<TextLayoutResult> = arrayOf(
        glyph("10", InkSecondary, 8.5f),
        glyph("20", InkSecondary, 8.5f),
        glyph("30", InkSecondary, 8.5f)
    )
    val skyPointer = Path()

    companion object {
        const val RING_SEGS = 36
        const val RIM_SEGS = 16
    }
}

@Composable
private fun AttitudeHudItem(axis: String, deg: Float, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = axis,
            color = color,
            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
        )
        // Fixed 6-char field ("+123.4") keeps the HUD width constant at 50 Hz
        Text(
            text = "%+06.1f°".format(deg),
            color = InkPrimary,
            style = Mc02TextStyles.captionMono.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun CadLegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            color = InkSecondary,
            style = Mc02TextStyles.bodyUi.copy(fontSize = 10.sp),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun LegSagittalCard(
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
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    val specStyle = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(BgCell, shape)
            .border(1.dp, BorderHairline, shape)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .background(SignalCyan.copy(alpha = 0.16f), RoundedCornerShape(2.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(text = sideTag, color = SignalCyan, style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold))
            }
            Text(
                text = title,
                color = InkPrimary,
                style = Mc02TextStyles.labelUi.copy(fontSize = 11.5.sp),
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Text(text = chainTag, color = InkMuted, style = Mc02TextStyles.microLabel, maxLines = 1, softWrap = false)
        }

        ViewportFrame(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawClosedChainLeg2d(pose, rockerPath, cache)
            }
        }

        // Hairline 4-row x 2-col tabular spec matrix (fixed cells: zero reflow at 50 Hz)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CanvasDeep, RoundedCornerShape(Mc02Dimens.RadiusTag))
                .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusTag))
        ) {
            SpecRow("qF %+.2f".format(pose.qFrontRad), SignalCyan, "qR %+.2f".format(pose.qRearRad), SignalMint, specStyle)
            HorizontalDivider(thickness = 1.dp, color = BorderHairline)
            SpecRow("τF %+.1f".format(tauFront), InkSecondary, "τR %+.1f".format(tauRear), InkSecondary, specStyle)
            HorizontalDivider(thickness = 1.dp, color = BorderHairline)
            SpecRow("ω %+.1f".format(wheelSpeed), SignalAmber, "τW %+.2f".format(wheelTorque), SignalAmber, specStyle)
            HorizontalDivider(thickness = 1.dp, color = BorderHairline)
            SpecRow(
                "L0 %3.0f".format(pose.virtualLengthM * 1000f), SignalCyan,
                "θ %+.1f°".format(Math.toDegrees(pose.virtualPitchRad.toDouble())), SignalCyan,
                specStyle
            )
        }
    }
}

@Composable
private fun SpecRow(left: String, leftColor: Color, right: String, rightColor: Color, style: TextStyle) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 5.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(text = left, color = leftColor, style = style, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
        Text(
            text = right,
            color = rightColor,
            style = style,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun DrawScope.drawClosedChainLeg2d(pose: ClosedChainLegPose, rockerPath: Path, cache: PoseDrawCache) {
    val u = 1.dp.toPx()

    // Faint CAD reference grid (hairline, 1/6 min-dimension pitch)
    val step = size.minDimension / 6f
    var gx = step
    while (gx < size.width) {
        drawLine(GridSubtle, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = u)
        gx += step
    }
    var gy = step
    while (gy < size.height) {
        drawLine(GridSubtle, Offset(0f, gy), Offset(size.width, gy), strokeWidth = u)
        gy += step
    }

    // Sagittal frame: +fwdM -> right (+X screen), +upM -> up (-Y screen)
    val scale = size.width * 1.75f
    val ox = size.width * 0.5f
    val oy = size.height * 0.27f

    val pO = Offset(ox + pose.hipO.fwdM * scale, oy - pose.hipO.upM * scale)
    val pA = Offset(ox + pose.frontPinA.fwdM * scale, oy - pose.frontPinA.upM * scale)
    val pC = Offset(ox + pose.rockerPinC.fwdM * scale, oy - pose.rockerPinC.upM * scale)
    val pE = Offset(ox + pose.thighPinE.fwdM * scale, oy - pose.thighPinE.upM * scale)
    val pK = Offset(ox + pose.kneeBearingK.fwdM * scale, oy - pose.kneeBearingK.upM * scale)
    val pF = Offset(ox + pose.rockerTiePinF.fwdM * scale, oy - pose.rockerTiePinF.upM * scale)
    val pQ = Offset(ox + pose.shinTiePinQ.fwdM * scale, oy - pose.shinTiePinQ.upM * scale)
    val pW = Offset(ox + pose.wheelAxleW.fwdM * scale, oy - pose.wheelAxleW.upM * scale)

    val wheelRadiusPx = WheelLegKinematics.WHEEL_RADIUS_M * scale
    val groundY = pW.y + wheelRadiusPx

    // Ground datum: line + hatch + contact tick + tag
    drawLine(BorderStrong, Offset(6f * u, groundY), Offset(size.width - 6f * u, groundY), 1.5f * u)
    var hx = 6f * u
    while (hx < size.width - 10f * u) {
        drawLine(BorderHairline, Offset(hx + 5f * u, groundY), Offset(hx, groundY + 5f * u), u)
        hx += 7f * u
    }
    drawLine(SignalAmber.copy(alpha = 0.85f), Offset(pW.x, groundY - 4f * u), Offset(pW.x, groundY + 4f * u), 1.5f * u)
    drawText(cache.groundTag, topLeft = Offset(8f * u, groundY - cache.groundTag.size.height - 2f * u))

    // Plumb reference from hip O + virtual pendulum O -> W (dashed cyan) with angle arc
    val plumbLen = (groundY - pO.y).coerceAtLeast(1f)
    drawLine(
        color = InkMuted.copy(alpha = 0.7f),
        start = pO,
        end = Offset(pO.x, pO.y + plumbLen),
        strokeWidth = u,
        pathEffect = cache.dashFine
    )
    drawLine(
        color = SignalCyan.copy(alpha = 0.6f),
        start = pO,
        end = pW,
        strokeWidth = 1.8f * u,
        pathEffect = cache.dashLong
    )
    val arcR = 22f * u
    // Canvas angles: 90° = straight down, 0° = forward (+X). virtualPitch is measured down -> forward.
    drawArc(
        color = SignalCyan.copy(alpha = 0.75f),
        startAngle = 90f,
        sweepAngle = -Math.toDegrees(pose.virtualPitchRad.toDouble()).toFloat(),
        useCenter = false,
        topLeft = Offset(pO.x - arcR, pO.y - arcR),
        size = Size(arcR * 2f, arcR * 2f),
        style = Stroke(width = 1.4f * u)
    )

    // Chassis top bar around hip O + red forward +X marker
    val barHalf = 0.14f * scale
    drawLine(InkPrimary.copy(alpha = 0.85f), Offset(pO.x - barHalf, pO.y), Offset(pO.x + barHalf, pO.y), 4f * u, StrokeCap.Round)
    drawCircle(SignalDanger, radius = 3.2f * u, center = Offset(pO.x + barHalf, pO.y))

    // Three-hole rocker triangle C - E - F (reused Path)
    rockerPath.reset()
    rockerPath.moveTo(pC.x, pC.y)
    rockerPath.lineTo(pE.x, pE.y)
    rockerPath.lineTo(pF.x, pF.y)
    rockerPath.close()
    drawPath(rockerPath, color = SignalViolet.copy(alpha = 0.22f))
    drawPath(rockerPath, color = SignalViolet, style = Stroke(width = 2f * u, join = StrokeJoin.Round))

    // Front crank O -> A (Cyan) & Two-hole coupler A -> C (Violet)
    drawLine(SignalCyan, pO, pA, 3.6f * u, StrokeCap.Round)
    drawLine(SignalViolet, pA, pC, 2.8f * u, StrokeCap.Round)

    // Rear thigh O -> K (Mint)
    drawLine(SignalMint, pO, pK, 4.4f * u, StrokeCap.Round)

    // Upper short tie rod F -> Q (Orange)
    drawLine(SignalOrange, pF, pQ, 2.4f * u, StrokeCap.Round)

    // Lower shin K -> W (Mint)
    drawLine(SignalMint, pK, pW, 3.8f * u, StrokeCap.Round)

    // 6-inch tire & wheel hub at W (rim + hub cross)
    drawCircle(SignalAmber.copy(alpha = 0.14f), radius = wheelRadiusPx, center = pW)
    drawCircle(SignalAmber, radius = wheelRadiusPx, center = pW, style = Stroke(width = 2.4f * u))
    drawLine(SignalAmber.copy(alpha = 0.5f), Offset(pW.x - wheelRadiusPx, pW.y), Offset(pW.x + wheelRadiusPx, pW.y), u)
    drawLine(SignalAmber.copy(alpha = 0.5f), Offset(pW.x, pW.y - wheelRadiusPx), Offset(pW.x, pW.y + wheelRadiusPx), u)

    // CAD bearing pin rings (hollow dark core + crisp stroke), sized in dp for crisp results on any density
    fun pin(pt: Offset, r: Float, color: Color, w: Float) {
        drawCircle(color = CanvasDeep, radius = r, center = pt)
        drawCircle(color = color, radius = r, center = pt, style = Stroke(width = w))
    }
    pin(pA, 3.2f * u, InkPrimary, 1.4f * u)
    pin(pC, 3.2f * u, InkPrimary, 1.4f * u)
    pin(pE, 3.2f * u, InkPrimary, 1.4f * u)
    pin(pF, 3.2f * u, InkPrimary, 1.4f * u)
    pin(pQ, 3.2f * u, InkPrimary, 1.4f * u)
    pin(pK, 4.2f * u, SignalMint, 1.8f * u)
    pin(pO, 4.8f * u, SignalCyan, 2f * u)
    drawCircle(SignalAmber, radius = 3.4f * u, center = pW)

    // Pin tags O A C E F Q K W pushed radially away from the linkage centroid to avoid overlaps
    val cx = (pO.x + pA.x + pC.x + pE.x + pF.x + pQ.x + pK.x) / 7f
    val cy = (pO.y + pA.y + pC.y + pE.y + pF.y + pQ.y + pK.y) / 7f
    fun tag(idx: Int, pt: Offset) {
        val lbl = cache.pinLabels[idx]
        var dx = pt.x - cx
        var dy = pt.y - cy
        val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        dx /= len
        dy /= len
        val push = 8f * u + lbl.size.width * 0.5f
        val tx = (pt.x + dx * push - lbl.size.width * 0.5f).coerceIn(1f * u, size.width - lbl.size.width - 1f * u)
        val ty = (pt.y + dy * push - lbl.size.height * 0.5f).coerceIn(1f * u, size.height - lbl.size.height - 1f * u)
        drawText(lbl, topLeft = Offset(tx, ty))
    }
    tag(0, pO); tag(1, pA); tag(2, pC); tag(3, pE); tag(4, pF); tag(5, pQ); tag(6, pK); tag(7, pW)
}

private fun DrawScope.drawChassis3dScene(
    telemetry: TelemetryFrame,
    leftPose: ClosedChainLegPose,
    rightPose: ClosedChainLegPose,
    camAzDeg: Float,
    camElDeg: Float,
    cache: PoseDrawCache
) {
    val u = 1.dp.toPx()
    val cx = size.width * 0.5f
    val cy = size.height * 0.54f
    val scale = size.minDimension * 1.12f

    val az = Math.toRadians(camAzDeg.toDouble()).toFloat()
    val el = Math.toRadians(camElDeg.toDouble()).toFloat()
    val cosAz = cos(az)
    val sinAz = sin(az)
    val cosEl = cos(el)
    val sinEl = sin(el)

    val qw = telemetry.qw
    val qx = telemetry.qx
    val qy = telemetry.qy
    val qz = telemetry.qz

    fun projectWorld(wx: Float, wy: Float, wz: Float): Offset {
        val rx = wx * cosAz - wy * sinAz
        val ry = wx * sinAz + wy * cosAz
        val screenUp = wz * cosEl - rx * sinEl
        val depth = rx * cosEl + wz * sinEl
        val persp = 1.4f / (1.8f - depth.coerceIn(-0.9f, 0.9f))
        return Offset(
            x = cx + ry * scale * persp,
            y = cy - screenUp * scale * persp
        )
    }

    // Camera-space depth (larger = nearer to the viewer) used for depth-cued line alpha
    fun depthWorld(wx: Float, wy: Float, wz: Float): Float {
        val rx = wx * cosAz - wy * sinAz
        return rx * cosEl + wz * sinEl
    }
    fun depthAlpha(d: Float): Float = 0.38f + 0.62f * ((d + 0.32f) / 0.64f).coerceIn(0f, 1f)

    // Allocation-free body-to-world quaternion rotation (one component per helper) + projection
    fun bodyWx(bx: Float, by: Float, bz: Float): Float {
        val ty = 2f * (qz * bx - qx * bz)
        val tz = 2f * (qx * by - qy * bx)
        val tx = 2f * (qy * bz - qz * by)
        return bx + qw * tx + (qy * tz - qz * ty)
    }
    fun bodyWy(bx: Float, by: Float, bz: Float): Float {
        val tx = 2f * (qy * bz - qz * by)
        val tz = 2f * (qx * by - qy * bx)
        val ty = 2f * (qz * bx - qx * bz)
        return by + qw * ty + (qz * tx - qx * tz)
    }
    fun bodyWz(bx: Float, by: Float, bz: Float): Float {
        val tx = 2f * (qy * bz - qz * by)
        val ty = 2f * (qz * bx - qx * bz)
        val tz = 2f * (qx * by - qy * bx)
        return bz + qw * tz + (qx * ty - qy * tx)
    }
    fun projectBody(bx: Float, by: Float, bz: Float): Offset =
        projectWorld(bodyWx(bx, by, bz), bodyWy(bx, by, bz), bodyWz(bx, by, bz))
    fun depthBody(bx: Float, by: Float, bz: Float): Float =
        depthWorld(bodyWx(bx, by, bz), bodyWy(bx, by, bz), bodyWz(bx, by, bz))

    // 1) Fixed world ground reference grid at Z = -0.36m
    val gridZ = -0.36f
    for (g in -2..2) {
        val coord = g * 0.16f
        val lineColor = if (g == 0) BorderStrong.copy(alpha = 0.75f) else BorderHairline.copy(alpha = 0.60f)
        val sw = if (g == 0) 1.4f * u else u
        drawLine(lineColor, projectWorld(-0.32f, coord, gridZ), projectWorld(0.32f, coord, gridZ), sw)
        drawLine(lineColor, projectWorld(coord, -0.32f, gridZ), projectWorld(coord, 0.32f, gridZ), sw)
    }

    // 2) Virtual horizon ring (world XY plane through the chassis centre) with 30° graduations
    val ringR = 0.34f
    var prev = projectWorld(ringR, 0f, 0f)
    for (i in 1..PoseDrawCache.RING_SEGS) {
        val wx = ringR * cache.ringCos[i]
        val wy = ringR * cache.ringSin[i]
        val next = projectWorld(wx, wy, 0f)
        val a = depthAlpha(depthWorld(wx, wy, 0f)) * 0.55f
        drawLine(InkSecondary.copy(alpha = a), prev, next, u)
        if (i % 3 == 0) {
            val inner = projectWorld(wx * 0.92f, wy * 0.92f, 0f)
            drawLine(InkSecondary.copy(alpha = a), next, inner, u)
        }
        prev = next
    }
    drawText(
        cache.horizonTag,
        topLeft = projectWorld(ringR, 0f, 0f).let { Offset(it.x + 4f * u, it.y - cache.horizonTag.size.height * 0.5f) }
    )

    // 3) Ground shadow of the chassis footprint + plumb line (depth / height cue)
    val hx = WheelLegKinematics.CHASSIS_LENGTH_M * 0.5f
    val hy = WheelLegKinematics.CHASSIS_WIDTH_M * 0.5f
    val hz = WheelLegKinematics.CHASSIS_HEIGHT_M * 0.5f
    val s0 = projectWorld(bodyWx(-hx, -hy, -hz), bodyWy(-hx, -hy, -hz), gridZ)
    val s1 = projectWorld(bodyWx(+hx, -hy, -hz), bodyWy(+hx, -hy, -hz), gridZ)
    val s2 = projectWorld(bodyWx(+hx, +hy, -hz), bodyWy(+hx, +hy, -hz), gridZ)
    val s3 = projectWorld(bodyWx(-hx, +hy, -hz), bodyWy(-hx, +hy, -hz), gridZ)
    val shadow = SignalCyan.copy(alpha = 0.28f)
    drawLine(shadow, s0, s1, u)
    drawLine(shadow, s1, s2, u)
    drawLine(shadow, s2, s3, u)
    drawLine(shadow, s3, s0, u)
    val centre = projectWorld(0f, 0f, 0f)
    val plumbFoot = projectWorld(0f, 0f, gridZ)
    drawLine(InkMuted.copy(alpha = 0.8f), centre, plumbFoot, u, pathEffect = cache.dashFine)
    drawCircle(InkMuted.copy(alpha = 0.8f), radius = 2.5f * u, center = plumbFoot, style = Stroke(width = u))

    // 4) 3D chassis body box with depth-cued edges and faint face tints
    val c0 = projectBody(-hx, -hy, -hz)
    val c1 = projectBody(+hx, -hy, -hz)
    val c2 = projectBody(+hx, +hy, -hz)
    val c3 = projectBody(-hx, +hy, -hz)
    val c4 = projectBody(-hx, -hy, +hz)
    val c5 = projectBody(+hx, -hy, +hz)
    val c6 = projectBody(+hx, +hy, +hz)
    val c7 = projectBody(-hx, +hy, +hz)
    val d0 = depthBody(-hx, -hy, -hz)
    val d1 = depthBody(+hx, -hy, -hz)
    val d2 = depthBody(+hx, +hy, -hz)
    val d3 = depthBody(-hx, +hy, -hz)
    val d4 = depthBody(-hx, -hy, +hz)
    val d5 = depthBody(+hx, -hy, +hz)
    val d6 = depthBody(+hx, +hy, +hz)
    val d7 = depthBody(-hx, +hy, +hz)

    cache.boxFront.reset()
    cache.boxFront.moveTo(c1.x, c1.y)
    cache.boxFront.lineTo(c2.x, c2.y)
    cache.boxFront.lineTo(c6.x, c6.y)
    cache.boxFront.lineTo(c5.x, c5.y)
    cache.boxFront.close()
    drawPath(cache.boxFront, SignalDanger.copy(alpha = 0.12f))
    cache.boxTop.reset()
    cache.boxTop.moveTo(c4.x, c4.y)
    cache.boxTop.lineTo(c5.x, c5.y)
    cache.boxTop.lineTo(c6.x, c6.y)
    cache.boxTop.lineTo(c7.x, c7.y)
    cache.boxTop.close()
    drawPath(cache.boxTop, SignalCyan.copy(alpha = 0.07f))

    fun edge(a: Offset, da: Float, b: Offset, db: Float, color: Color, width: Float) {
        drawLine(color.copy(alpha = depthAlpha((da + db) * 0.5f)), a, b, width, StrokeCap.Round)
    }
    val bodyW = 1.8f * u
    edge(c0, d0, c1, d1, SignalCyan, bodyW)
    edge(c2, d2, c3, d3, SignalCyan, bodyW)
    edge(c3, d3, c0, d0, SignalCyan, bodyW)
    edge(c4, d4, c5, d5, SignalCyan, bodyW)
    edge(c6, d6, c7, d7, SignalCyan, bodyW)
    edge(c7, d7, c4, d4, SignalCyan, bodyW)
    edge(c0, d0, c4, d4, SignalCyan, bodyW)
    edge(c3, d3, c7, d7, SignalCyan, bodyW)
    // Front +X face edges highlighted in SignalDanger
    val frontW = 2.4f * u
    edge(c1, d1, c2, d2, SignalDanger, frontW)
    edge(c5, d5, c6, d6, SignalDanger, frontW)
    edge(c1, d1, c5, d5, SignalDanger, frontW)
    edge(c2, d2, c6, d6, SignalDanger, frontW)

    // 5) Left (+Y) and Right (-Y) 3D closed-chain legs & wheels (far leg depth-dimmed)
    val halfTrack = WheelLegKinematics.TRACK_WIDTH_M * 0.5f
    fun drawLeg3d(pose: ClosedChainLegPose, ySide: Float) {
        val la = depthAlpha(depthBody(0f, ySide, 0f))
        val hip = projectBody(0f, ySide, 0f)
        val knee = projectBody(pose.kneeBearingK.fwdM, ySide, pose.kneeBearingK.upM)
        val wheel = projectBody(pose.wheelAxleW.fwdM, ySide, pose.wheelAxleW.upM)
        val crank = projectBody(pose.frontPinA.fwdM, ySide, pose.frontPinA.upM)
        val coupler = projectBody(pose.rockerPinC.fwdM, ySide, pose.rockerPinC.upM)

        drawLine(SignalCyan.copy(alpha = la), hip, crank, 2.4f * u, StrokeCap.Round)
        drawLine(SignalViolet.copy(alpha = la), crank, coupler, 2f * u, StrokeCap.Round)
        drawLine(SignalMint.copy(alpha = la), hip, knee, 3.2f * u, StrokeCap.Round)
        drawLine(SignalMint.copy(alpha = la), knee, wheel, 3f * u, StrokeCap.Round)

        val r = WheelLegKinematics.WHEEL_RADIUS_M
        var p0 = projectBody(pose.wheelAxleW.fwdM + r, ySide, pose.wheelAxleW.upM)
        for (seg in 1..PoseDrawCache.RIM_SEGS) {
            val next = projectBody(
                pose.wheelAxleW.fwdM + r * cache.rimCos[seg],
                ySide,
                pose.wheelAxleW.upM + r * cache.rimSin[seg]
            )
            drawLine(SignalAmber.copy(alpha = la), p0, next, 2.2f * u)
            p0 = next
        }
        drawCircle(SignalAmber.copy(alpha = la), radius = 3f * u, center = wheel)
        drawCircle(SignalMint.copy(alpha = la), radius = 2.6f * u, center = knee)
    }

    // Draw far leg first so the near leg overlays it
    val leftNear = depthBody(0f, +halfTrack, 0f) >= depthBody(0f, -halfTrack, 0f)
    if (leftNear) {
        drawLeg3d(rightPose, -halfTrack)
        drawLeg3d(leftPose, +halfTrack)
    } else {
        drawLeg3d(leftPose, +halfTrack)
        drawLeg3d(rightPose, -halfTrack)
    }

    // 6) World gravity reference (dashed white) + body coordinate triad with axis labels
    val gTip = projectWorld(0f, 0f, 0.30f)
    drawLine(InkPrimary.copy(alpha = 0.55f), centre, gTip, u, pathEffect = cache.dashLong)
    drawText(cache.gravity, topLeft = Offset(gTip.x + 3f * u, gTip.y - cache.gravity.size.height * 0.5f))

    val tipX = projectBody(0.24f, 0f, 0f)
    val tipY = projectBody(0f, 0.22f, 0f)
    val tipZ = projectBody(0f, 0f, 0.22f)
    drawLine(SignalDanger, centre, tipX, 3.2f * u, StrokeCap.Round)
    drawLine(SignalMint, centre, tipY, 2.6f * u, StrokeCap.Round)
    drawLine(SignalCyan, centre, tipZ, 2.6f * u, StrokeCap.Round)
    drawCircle(InkPrimary, radius = 2.2f * u, center = centre)
    val lx = projectBody(0.30f, 0f, 0f)
    val ly = projectBody(0f, 0.28f, 0f)
    val lz = projectBody(0f, 0f, 0.28f)
    drawText(cache.triadX, topLeft = Offset(lx.x - cache.triadX.size.width * 0.5f, lx.y - cache.triadX.size.height * 0.5f))
    drawText(cache.triadY, topLeft = Offset(ly.x - cache.triadY.size.width * 0.5f, ly.y - cache.triadY.size.height * 0.5f))
    drawText(cache.triadZ, topLeft = Offset(lz.x - cache.triadZ.size.width * 0.5f, lz.y - cache.triadZ.size.height * 0.5f))
}

/**
 * Compact attitude director indicator (ADI): world-referenced horizon + pitch ladder (5°/div, solid
 * nose-up rungs above, dashed nose-down rungs below), screen-fixed roll scale (0/±10/±20/±30/±45°)
 * with a world-referenced sky pointer, and a fixed amber aircraft reticle that turns red past the
 * tilt-safety threshold. Allocation-free: only cached glyphs and the reusable [PoseDrawCache.skyPointer].
 */
private fun DrawScope.drawAttitudeLadder(
    rollDeg: Float,
    pitchDeg: Float,
    alarm: Boolean,
    cache: PoseDrawCache
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val pxPerDeg = size.height * 0.5f / 12f
    val hair = 1.dp.toPx()
    val ext = size.width + size.height
    // Telemetry convention: Pitch > 0 = nose-down, so the horizon rises on screen
    val horizonShift = (-pitchDeg).coerceIn(-40f, 40f) * pxPerDeg
    val reticleColor = if (alarm) SignalDanger else SignalAmber

    clipRect {
        withTransform({
            rotate(degrees = -rollDeg, pivot = Offset(cx, cy))
            translate(top = horizonShift)
        }) {
            // Sky / ground tints and the horizon datum
            drawRect(SignalCyan.copy(alpha = 0.07f), topLeft = Offset(cx - ext, cy - ext), size = Size(ext * 2f, ext))
            drawRect(SignalAmber.copy(alpha = 0.05f), topLeft = Offset(cx - ext, cy), size = Size(ext * 2f, ext))
            drawLine(InkPrimary.copy(alpha = 0.9f), Offset(cx - ext, cy), Offset(cx + ext, cy), 1.5.dp.toPx())

            for (i in 1..6) {
                val deg = i * 5
                val major = deg % 10 == 0
                val half = if (major) 30.dp.toPx() else 15.dp.toPx()
                val yUp = cy - deg * pxPerDeg   // nose-up rung (pitch = -deg)
                val yDn = cy + deg * pxPerDeg   // nose-down rung (pitch = +deg)
                drawLine(InkSecondary, Offset(cx - half, yUp), Offset(cx + half, yUp), hair)
                drawLine(InkSecondary, Offset(cx - half, yDn), Offset(cx + half, yDn), hair, pathEffect = cache.dashFine)
                if (major) {
                    val label = cache.ladderLabels[deg / 10 - 1]
                    val lh = label.size.height * 0.5f
                    val gap = 4.dp.toPx()
                    drawText(label, topLeft = Offset(cx + half + gap, yUp - lh))
                    drawText(label, topLeft = Offset(cx + half + gap, yDn - lh))
                    drawText(label, topLeft = Offset(cx - half - gap - label.size.width, yUp - lh))
                    drawText(label, topLeft = Offset(cx - half - gap - label.size.width, yDn - lh))
                }
            }
        }

        // Screen-fixed roll scale arc ticks
        val r = size.height * 0.40f
        for (a in ROLL_SCALE_DEG) {
            val rad = Math.toRadians(a.toDouble())
            val s = sin(rad).toFloat()
            val c = cos(rad).toFloat()
            val len = if (a == 0 || abs(a) == 30) 6.dp.toPx() else 4.dp.toPx()
            drawLine(
                color = if (a == 0) InkPrimary else BorderStrong,
                start = Offset(cx + r * s, cy - r * c),
                end = Offset(cx + (r + len) * s, cy - (r + len) * c),
                strokeWidth = hair
            )
        }

        // World-referenced sky pointer (rotates with the horizon)
        withTransform({ rotate(degrees = -rollDeg, pivot = Offset(cx, cy)) }) {
            val tipY = cy - r + 1.dp.toPx()
            val w = 4.dp.toPx()
            val p = cache.skyPointer
            p.reset()
            p.moveTo(cx, tipY)
            p.lineTo(cx - w, tipY + w * 1.5f)
            p.lineTo(cx + w, tipY + w * 1.5f)
            p.close()
            drawPath(p, reticleColor)
        }

        // Fixed aircraft reticle
        val wing = 40.dp.toPx()
        val inner = 14.dp.toPx()
        val drop = 5.dp.toPx()
        val sw = 2.dp.toPx()
        drawLine(reticleColor, Offset(cx - wing, cy), Offset(cx - inner, cy), sw, StrokeCap.Square)
        drawLine(reticleColor, Offset(cx - inner, cy), Offset(cx - inner, cy + drop), sw, StrokeCap.Square)
        drawLine(reticleColor, Offset(cx + inner, cy), Offset(cx + wing, cy), sw, StrokeCap.Square)
        drawLine(reticleColor, Offset(cx + inner, cy), Offset(cx + inner, cy + drop), sw, StrokeCap.Square)
        drawRect(reticleColor, topLeft = Offset(cx - sw, cy - sw), size = Size(sw * 2f, sw * 2f))
    }
}

private val ROLL_SCALE_DEG = intArrayOf(-45, -30, -20, -10, 0, 10, 20, 30, 45)
