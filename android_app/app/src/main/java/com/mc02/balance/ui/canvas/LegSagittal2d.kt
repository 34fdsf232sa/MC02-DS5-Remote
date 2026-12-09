package com.mc02.balance.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.ui.components.InstrumentViewport
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.theme.Mc02Palette
import com.mc02.balance.ui.theme.Mc02Theme
import kotlin.math.sqrt

/**
 * 2D Sagittal Closed-Chain 8-Pin (`O-A-C-E-F-Q-K-W`) CAD Wheel-Leg Renderer.
 * Uses `cad1..5` theme tokens, 8.dp matrixFaint background grid, 4x4.dp corner fiducials,
 * and displays an amber `NOMINAL` StatusBlock when `pose.valid == false`.
 */
@Composable
fun LegSagittal2d(
    pose: ClosedChainLegPose,
    rockerPath: Path,
    cache: PoseDrawCache,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette

    InstrumentViewport(
        modifier = modifier,
        borderColor = if (pose.valid) p.matrixLine else p.amber,
        fiducialColor = if (pose.valid) p.matrixStrong else p.amber,
        showGrid = true
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawClosedChainLeg2d(
                pose = pose,
                rockerPath = rockerPath,
                palette = p,
                cache = cache
            )
        }

        if (!pose.valid) {
            StatusBlock(
                text = "NOMINAL",
                fillColor = p.amber,
                textColor = Color.Black,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            )
        }
    }
}

private fun DrawScope.drawClosedChainLeg2d(
    pose: ClosedChainLegPose,
    rockerPath: Path,
    palette: Mc02Palette,
    cache: PoseDrawCache
) {
    val u = 1.dp.toPx()

    // Sagittal frame: +fwdM -> right (+X screen), +upM -> up (-Y screen)
    val scale = size.width * 1.72f
    val ox = size.width * 0.50f
    val oy = size.height * 0.25f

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

    // Ground datum: line + 45° hatch + contact tick + GND label
    drawLine(palette.matrixStrong, Offset(6f * u, groundY), Offset(size.width - 6f * u, groundY), 1.4f * u)
    var hx = 6f * u
    while (hx < size.width - 10f * u) {
        drawLine(palette.matrixLine, Offset(hx + 5f * u, groundY), Offset(hx, groundY + 5f * u), u)
        hx += 7f * u
    }
    drawLine(palette.amberInk, Offset(pW.x, groundY - 4f * u), Offset(pW.x, groundY + 4f * u), 1.5f * u)
    drawText(cache.groundTag, topLeft = Offset(8f * u, groundY - cache.groundTag.size.height - 2f * u))

    // Plumb reference from hip O + virtual pendulum O -> W (amber dashed) with angle arc
    val plumbLen = (groundY - pO.y).coerceAtLeast(1f)
    drawLine(
        color = palette.ink3.copy(alpha = 0.7f),
        start = pO,
        end = Offset(pO.x, pO.y + plumbLen),
        strokeWidth = u,
        pathEffect = cache.dashFine
    )
    drawLine(
        color = palette.amberInk.copy(alpha = 0.75f),
        start = pO,
        end = pW,
        strokeWidth = 1.6f * u,
        pathEffect = cache.dashLong
    )
    val arcR = 20f * u
    drawArc(
        color = palette.amberInk.copy(alpha = 0.8f),
        startAngle = 90f,
        sweepAngle = -Math.toDegrees(pose.virtualPitchRad.toDouble()).toFloat(),
        useCenter = false,
        topLeft = Offset(pO.x - arcR, pO.y - arcR),
        size = Size(arcR * 2f, arcR * 2f),
        style = Stroke(width = 1.2f * u)
    )

    // Chassis top bar around hip O + red forward +X marker
    val barHalf = 0.14f * scale
    drawLine(palette.ink.copy(alpha = 0.85f), Offset(pO.x - barHalf, pO.y), Offset(pO.x + barHalf, pO.y), 3.6f * u, StrokeCap.Square)
    val fwdSq = 5f * u
    drawRect(palette.danger, topLeft = Offset(pO.x + barHalf - fwdSq * 0.5f, pO.y - fwdSq * 0.5f), size = Size(fwdSq, fwdSq))

    // Three-hole rocker triangle C - E - F (cad3, reused Path)
    rockerPath.reset()
    rockerPath.moveTo(pC.x, pC.y)
    rockerPath.lineTo(pE.x, pE.y)
    rockerPath.lineTo(pF.x, pF.y)
    rockerPath.close()
    drawPath(rockerPath, color = palette.cad3.copy(alpha = 0.22f))
    drawPath(rockerPath, color = palette.cad3, style = Stroke(width = 1.8f * u, join = StrokeJoin.Miter))

    // Front crank O -> A (cad1) & two-hole coupler A -> C (cad3)
    drawLine(palette.cad1, pO, pA, 3.2f * u, StrokeCap.Square)
    drawLine(palette.cad3, pA, pC, 2.4f * u, StrokeCap.Square)

    // Rear thigh O -> K (cad2)
    drawLine(palette.cad2, pO, pK, 4.0f * u, StrokeCap.Square)

    // Upper short tie rod F -> Q (cad4)
    drawLine(palette.cad4, pF, pQ, 2.2f * u, StrokeCap.Square)

    // Lower shin K -> W (cad2)
    drawLine(palette.cad2, pK, pW, 3.4f * u, StrokeCap.Square)

    // 6-inch tire & hub at W (cad5)
    drawCircle(palette.cad5.copy(alpha = 0.14f), radius = wheelRadiusPx, center = pW)
    drawCircle(palette.cad5, radius = wheelRadiusPx, center = pW, style = Stroke(width = 2.4f * u))
    drawLine(palette.cad5.copy(alpha = 0.55f), Offset(pW.x - wheelRadiusPx, pW.y), Offset(pW.x + wheelRadiusPx, pW.y), u)
    drawLine(palette.cad5.copy(alpha = 0.55f), Offset(pW.x, pW.y - wheelRadiusPx), Offset(pW.x, pW.y + wheelRadiusPx), u)

    // 0px square pin bearings (4..6.dp)
    fun squarePin(pt: Offset, halfDp: Float, strokeColor: Color, strokeDp: Float) {
        val half = halfDp * u
        val sz = Size(half * 2f, half * 2f)
        val tl = Offset(pt.x - half, pt.y - half)
        drawRect(color = palette.surface, topLeft = tl, size = sz)
        drawRect(color = strokeColor, topLeft = tl, size = sz, style = Stroke(width = strokeDp * u))
    }

    squarePin(pA, 2.6f, palette.cad1, 1.3f)
    squarePin(pC, 2.6f, palette.cad3, 1.3f)
    squarePin(pE, 2.6f, palette.cad3, 1.3f)
    squarePin(pF, 2.6f, palette.cad3, 1.3f)
    squarePin(pQ, 2.6f, palette.cad4, 1.3f)
    squarePin(pK, 3.2f, palette.cad2, 1.6f)
    squarePin(pO, 3.6f, palette.cad1, 1.8f)
    val wSq = 5f * u
    drawRect(palette.cad5, topLeft = Offset(pW.x - wSq * 0.5f, pW.y - wSq * 0.5f), size = Size(wSq, wSq))

    // Radial pin labels O A C E F Q K W
    val cx = (pO.x + pA.x + pC.x + pE.x + pF.x + pQ.x + pK.x) / 7f
    val cy = (pO.y + pA.y + pC.y + pE.y + pF.y + pQ.y + pK.y) / 7f
    fun tag(idx: Int, pt: Offset) {
        val lbl = cache.pinLabels[idx]
        var dx = pt.x - cx
        var dy = pt.y - cy
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        dx /= len
        dy /= len
        val push = 8f * u + lbl.size.width * 0.5f
        val tx = (pt.x + dx * push - lbl.size.width * 0.5f).coerceIn(2f * u, size.width - lbl.size.width - 2f * u)
        val ty = (pt.y + dy * push - lbl.size.height * 0.5f).coerceIn(2f * u, size.height - lbl.size.height - 2f * u)
        drawText(lbl, topLeft = Offset(tx, ty))
    }

    tag(0, pO); tag(1, pA); tag(2, pC); tag(3, pE)
    tag(4, pF); tag(5, pQ); tag(6, pK); tag(7, pW)
}
