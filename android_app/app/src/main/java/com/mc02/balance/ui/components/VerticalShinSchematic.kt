package com.mc02.balance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02Palette
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min

/** Reference hip angles (rad) for the `0x14` vertical-shin calibration pose (LF, LR, RF, RR). */
val VERTICAL_SHIN_REF_HIPS_RAD = floatArrayOf(0.724f, 1.188f, 0.724f, 1.189f)

private val HIP_SHORT_TAGS = arrayOf("LF", "LR", "RF", "RR")

/**
 * Pure Compose Canvas side-view schematic for `0x14` vertical-shin RAM calibration,
 * paired with a compact 4-column `ExposedMatrix` + `BidirectionalGauge` error readout.
 */
@Composable
fun VerticalShinSchematic(
    telemetry: TelemetryFrame,
    hasFreshTelemetry: Boolean,
    leftLegPose: ClosedChainLegPose,
    rightLegPose: ClosedChainLegPose,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val refLeft = remember { WheelLegKinematics.solveLeft(0.7239f, 1.1876f) }
    val liveOverlay = hasFreshTelemetry && telemetry.areHipsOnline && leftLegPose.valid
    val freshHips = hasFreshTelemetry && telemetry.areHipsOnline

    val textMeasurer = rememberTextMeasurer()
    val rockerPath = remember { Path() }
    val dashRef = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 4f)) }
    val dashPlumb = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 4f)) }

    val labels = remember(p.isDark) {
        val micro = Mc02TextStyles.microLabel.copy(fontSize = 9.sp, letterSpacing = 0.2.sp)
        val tag = Mc02TextStyles.codeTag.copy(fontSize = 9.5.sp, letterSpacing = 0.2.sp)
        VerticalSchematicLabels(
            ground = textMeasurer.measure("GND Z=0", micro),
            casterGnd = textMeasurer.measure("GND", micro),
            fwdX = textMeasurer.measure("+X FWD", micro),
            rightAngle = textMeasurer.measure("90°", tag),
            pinO = textMeasurer.measure("O", micro),
            pinK = textMeasurer.measure("K", micro),
            pinW = textMeasurer.measure("W", micro),
            pinA = textMeasurer.measure("A", micro),
            pinC = textMeasurer.measure("C", micro),
            pinE = textMeasurer.measure("E", micro),
            pinF = textMeasurer.measure("F", micro),
            pinQ = textMeasurer.measure("Q", micro)
        )
    }

    val deltaWxMm = (leftLegPose.wheelAxleW.fwdM - refLeft.wheelAxleW.fwdM) * 1000f
    val shinTiltDeg = Math.toDegrees(
        atan2(
            (leftLegPose.wheelAxleW.fwdM - leftLegPose.kneeBearingK.fwdM).toDouble(),
            (leftLegPose.kneeBearingK.upM - leftLegPose.wheelAxleW.upM).toDouble()
        )
    ).toFloat()

    val hairline = Mc02Dimens.hairlineDp()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(206.dp)
                .background(p.surfaceRaised)
                .border(hairline, if (liveOverlay) p.matrixLine else p.amber)
                .clipToBounds()
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawVerticalShinScene(
                    refPose = refLeft,
                    liveLeft = if (liveOverlay) leftLegPose else null,
                    liveRight = if (liveOverlay && rightLegPose.valid) rightLegPose else null,
                    palette = p,
                    labels = labels,
                    rockerPath = rockerPath,
                    dashRef = dashRef,
                    dashPlumb = dashPlumb
                )
            }

            // Top-left compact legend / pose tag
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "0x14 // SIDE REF",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel
                )
                if (liveOverlay) {
                    Text(
                        text = String.format(Locale.ROOT, "L ΔW %+.1fmm · ∠KW %+.1f°", deltaWxMm, shinTiltDeg),
                        color = if (abs(shinTiltDeg) <= 2.0f) p.mintInk else p.amberInk,
                        style = Mc02TextStyles.microLabel,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Top-right status block
            if (!liveOverlay) {
                StatusBlock(
                    text = "REF ONLY",
                    fillColor = p.amber,
                    textColor = Color.Black,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                )
            } else {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusBlock(
                        text = "L",
                        fillColor = p.surfaceRaised,
                        textColor = p.cad5,
                        borderColor = p.cad5
                    )
                    if (rightLegPose.valid) {
                        StatusBlock(
                            text = "R",
                            fillColor = p.surfaceRaised,
                            textColor = p.cad2,
                            borderColor = p.cad2
                        )
                    }
                }
            }
        }

        // Compact 4-column relative-error matrix with BidirectionalGauge per hip joint
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = false)
        ) {
            for (i in 0 until 4) {
                val refRad = VERTICAL_SHIN_REF_HIPS_RAD[i]
                val errRad = if (freshHips) telemetry.qHipRad[i] - refRad else 0f
                val errColor = when {
                    !freshHips -> p.ink3
                    abs(errRad) <= 0.035f -> p.mintInk
                    abs(errRad) <= 0.12f -> p.amberInk
                    else -> p.danger
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = HIP_SHORT_TAGS[i],
                            color = p.ink2,
                            style = Mc02TextStyles.microLabel,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = if (freshHips) String.format(Locale.ROOT, "%+.3f", errRad) else "--",
                            color = errColor,
                            style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.sp),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip
                        )
                    }
                    BidirectionalGauge(
                        value = if (freshHips) errRad else 0f,
                        maxAbs = 0.25f,
                        positiveColor = p.mint,
                        negativeColor = p.amber,
                        toleranceBandAbs = 0.035f
                    )
                    Text(
                        text = String.format(Locale.ROOT, "REF %+.3f", refRad),
                        color = p.ink3,
                        style = Mc02TextStyles.microLabel.copy(fontSize = 8.5.sp, letterSpacing = 0.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Flat-ground level pre-check synced to MC02 0x14 relaxed gate (up_z >= 0.9945, |up_x|,|up_y| <= 0.090)
        val freshImu = hasFreshTelemetry && telemetry.isImuOnline && telemetry.attitudeValid && telemetry.upInBody.size >= 3
        val levelPass = freshImu && BridgeProtocol.isVerticalShinLevelOk(telemetry.upInBody)
        val upX = if (freshImu) telemetry.upInBody[0] else 0f
        val upY = if (freshImu) telemetry.upInBody[1] else 0f
        val upZ = if (freshImu) telemetry.upInBody[2] else 0f
        val levelColor = when {
            !freshImu -> p.ink3
            levelPass -> p.mintInk
            else -> p.danger
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, if (freshImu && !levelPass) p.danger else p.matrixLine)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = false)
            ) {
                MatrixCell(
                    label = "ROLL",
                    value = if (freshImu) String.format(Locale.ROOT, "%+.2f°", telemetry.rollDeg) else "--",
                    valueColor = if (freshImu) p.ink else p.ink3,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "PITCH",
                    value = if (freshImu) String.format(Locale.ROOT, "%+.2f°", telemetry.pitchDeg) else "--",
                    valueColor = if (freshImu) p.ink else p.ink3,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "UP_Z",
                    value = if (freshImu) String.format(Locale.ROOT, "%.4f", upZ) else "--",
                    valueColor = when {
                        !freshImu -> p.ink3
                        upZ >= 0.9945f -> p.mintInk
                        else -> p.danger
                    },
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = "LEVEL",
                    value = when {
                        !freshImu -> "WAIT"
                        levelPass -> "PASS"
                        else -> "TILT"
                    },
                    valueColor = levelColor,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(hairline, p.matrixLine)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (freshImu) {
                        String.format(Locale.ROOT, "up_x %+.4f · up_y %+.4f", upX, upY)
                    } else {
                        "等待 IMU 水平反馈"
                    },
                    color = levelColor,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "|up_x|,|up_y|≤0.090 · up_z≥0.9945",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel.copy(fontSize = 8.5.sp, letterSpacing = 0.sp),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

private class VerticalSchematicLabels(
    val ground: androidx.compose.ui.text.TextLayoutResult,
    val casterGnd: androidx.compose.ui.text.TextLayoutResult,
    val fwdX: androidx.compose.ui.text.TextLayoutResult,
    val rightAngle: androidx.compose.ui.text.TextLayoutResult,
    val pinO: androidx.compose.ui.text.TextLayoutResult,
    val pinK: androidx.compose.ui.text.TextLayoutResult,
    val pinW: androidx.compose.ui.text.TextLayoutResult,
    val pinA: androidx.compose.ui.text.TextLayoutResult,
    val pinC: androidx.compose.ui.text.TextLayoutResult,
    val pinE: androidx.compose.ui.text.TextLayoutResult,
    val pinF: androidx.compose.ui.text.TextLayoutResult,
    val pinQ: androidx.compose.ui.text.TextLayoutResult
)

private fun DrawScope.drawVerticalShinScene(
    refPose: ClosedChainLegPose,
    liveLeft: ClosedChainLegPose?,
    liveRight: ClosedChainLegPose?,
    palette: Mc02Palette,
    labels: VerticalSchematicLabels,
    rockerPath: Path,
    dashRef: PathEffect,
    dashPlumb: PathEffect
) {
    val u = 1.dp.toPx()

    // Fit full side view comfortably inside 206.dp tall InstrumentViewport with top clearance
    val verticalSpanM = 0.62f
    val horizSpanM = 0.72f
    val scale = min(size.height / verticalSpanM, size.width / horizSpanM)
    val groundY = size.height * 0.855f
    val groundUpM = refPose.wheelAxleW.upM - WheelLegKinematics.WHEEL_RADIUS_M
    val ox = size.width * 0.53f
    val oy = groundY + groundUpM * scale

    fun toScreen(fwdM: Float, upM: Float): Offset = Offset(ox + fwdM * scale, oy - upM * scale)

    // 1. Hard horizontal ground line (Z = 0) + 45-degree hatch marks
    val floorLeft = 8f * u
    val floorRight = size.width - 8f * u
    drawLine(palette.matrixStrong, Offset(floorLeft, groundY), Offset(floorRight, groundY), 1.6f * u)
    var hx = floorLeft
    while (hx < floorRight - 6f * u) {
        drawLine(palette.matrixLine, Offset(hx + 6f * u, groundY), Offset(hx, groundY + 6f * u), 1f * u)
        hx += 8f * u
    }
    drawText(
        textLayoutResult = labels.ground,
        color = palette.ink3,
        topLeft = Offset(floorLeft + 2f * u, groundY + 3f * u)
    )

    // 2. Horizontal chassis outline around hip O + forward +X arrow
    val chassisBack = -0.155f
    val chassisFront = 0.185f
    val chassisHalfH = WheelLegKinematics.CHASSIS_HEIGHT_M * 0.44f
    val chTL = toScreen(chassisBack, chassisHalfH)
    val chBR = toScreen(chassisFront, -chassisHalfH)
    val chSize = Size(chBR.x - chTL.x, chBR.y - chTL.y)
    drawRect(palette.cad1.copy(alpha = 0.06f), topLeft = chTL, size = chSize)
    drawRect(palette.cad1.copy(alpha = 0.72f), topLeft = chTL, size = chSize, style = Stroke(width = 1.6f * u))

    // Center datum axis along chassis midplane
    drawLine(
        palette.matrixStrong.copy(alpha = 0.7f),
        Offset(chTL.x - 6f * u, oy),
        Offset(chBR.x + 8f * u, oy),
        1f * u,
        pathEffect = dashPlumb
    )

    // +X Forward direction arrow
    val arrowY = oy - chassisHalfH * scale - 10f * u
    val arrowStart = Offset(ox + 0.11f * scale, arrowY)
    val arrowEnd = Offset(ox + 0.25f * scale, arrowY)
    drawLine(palette.cobaltInk, arrowStart, arrowEnd, 1.6f * u, StrokeCap.Square)
    drawLine(palette.cobaltInk, arrowEnd, Offset(arrowEnd.x - 5f * u, arrowEnd.y - 3.5f * u), 1.6f * u, StrokeCap.Square)
    drawLine(palette.cobaltInk, arrowEnd, Offset(arrowEnd.x - 5f * u, arrowEnd.y + 3.5f * u), 1.6f * u, StrokeCap.Square)
    drawText(
        textLayoutResult = labels.fwdX,
        color = palette.cobaltInk,
        topLeft = Offset(arrowEnd.x - labels.fwdX.size.width, arrowY - labels.fwdX.size.height - 2f * u)
    )

    // 3. Belly guide wheel / skid touching the floor (amber circle + GND marker)
    val casterX = ox + 0.138f * scale
    val casterR = 5.5f * u
    val casterCy = groundY - casterR
    val chassisBottomY = chBR.y
    drawLine(palette.amber.copy(alpha = 0.75f), Offset(casterX, chassisBottomY), Offset(casterX, casterCy - casterR), 1.6f * u)
    drawCircle(palette.amber.copy(alpha = 0.16f), radius = casterR, center = Offset(casterX, casterCy))
    drawCircle(palette.amber, radius = casterR, center = Offset(casterX, casterCy), style = Stroke(width = 1.6f * u))
    drawLine(palette.amber, Offset(casterX - 5f * u, groundY), Offset(casterX + 5f * u, groundY), 2f * u)
    drawText(
        textLayoutResult = labels.casterGnd,
        color = palette.amberInk,
        topLeft = Offset(casterX + casterR + 4f * u, groundY - labels.casterGnd.size.height - 1f * u)
    )

    // 4. Reference vertical-shin closed-chain pose (0.7239, 1.1876)
    val refStrokeAlpha = if (liveLeft != null) 0.48f else 0.92f
    val refO = toScreen(refPose.hipO.fwdM, refPose.hipO.upM)
    val refA = toScreen(refPose.frontPinA.fwdM, refPose.frontPinA.upM)
    val refC = toScreen(refPose.rockerPinC.fwdM, refPose.rockerPinC.upM)
    val refE = toScreen(refPose.thighPinE.fwdM, refPose.thighPinE.upM)
    val refK = toScreen(refPose.kneeBearingK.fwdM, refPose.kneeBearingK.upM)
    val refF = toScreen(refPose.rockerTiePinF.fwdM, refPose.rockerTiePinF.upM)
    val refQ = toScreen(refPose.shinTiePinQ.fwdM, refPose.shinTiePinQ.upM)
    val refW = toScreen(refPose.wheelAxleW.fwdM, refPose.wheelAxleW.upM)
    val wheelR = WheelLegKinematics.WHEEL_RADIUS_M * scale

    // Reference wheel tire outline
    drawCircle(
        palette.ink2.copy(alpha = refStrokeAlpha * 0.12f),
        radius = wheelR,
        center = refW
    )
    drawCircle(
        palette.ink2.copy(alpha = refStrokeAlpha),
        radius = wheelR,
        center = refW,
        style = Stroke(width = 1.6f * u, pathEffect = if (liveLeft != null) dashRef else null)
    )

    // Reference three-hole rocker C-E-F
    rockerPath.reset()
    rockerPath.moveTo(refC.x, refC.y)
    rockerPath.lineTo(refE.x, refE.y)
    rockerPath.lineTo(refF.x, refF.y)
    rockerPath.close()
    drawPath(rockerPath, palette.cad3.copy(alpha = refStrokeAlpha * 0.18f))
    drawPath(
        rockerPath,
        palette.cad3.copy(alpha = refStrokeAlpha),
        style = Stroke(width = 1.4f * u, join = StrokeJoin.Miter, pathEffect = if (liveLeft != null) dashRef else null)
    )

    // Reference linkages
    val linkEffect = if (liveLeft != null) dashRef else null
    drawLine(palette.cad1.copy(alpha = refStrokeAlpha), refO, refA, 2.0f * u, StrokeCap.Square, linkEffect)
    drawLine(palette.cad3.copy(alpha = refStrokeAlpha), refA, refC, 1.6f * u, StrokeCap.Square, linkEffect)
    drawLine(palette.cad2.copy(alpha = refStrokeAlpha), refO, refK, 2.4f * u, StrokeCap.Square, linkEffect)
    drawLine(palette.cad4.copy(alpha = refStrokeAlpha), refF, refQ, 1.5f * u, StrokeCap.Square, linkEffect)
    drawLine(palette.ink.copy(alpha = refStrokeAlpha), refK, refW, 2.2f * u, StrokeCap.Square, linkEffect)

    // Vertical plumb line K -> W -> Ground (Z = 0) + 90-degree carpenter square marker
    drawLine(
        palette.mint.copy(alpha = 0.85f),
        Offset(refK.x, refK.y - 6f * u),
        Offset(refW.x, groundY),
        1.2f * u,
        pathEffect = dashPlumb
    )
    val sqSize = 11f * u
    drawLine(palette.mint, Offset(refW.x, groundY - sqSize), Offset(refW.x + sqSize, groundY - sqSize), 1.6f * u)
    drawLine(palette.mint, Offset(refW.x + sqSize, groundY - sqSize), Offset(refW.x + sqSize, groundY), 1.6f * u)
    drawText(
        textLayoutResult = labels.rightAngle,
        color = palette.mintInk,
        topLeft = Offset(refW.x + sqSize + 3f * u, groundY - sqSize - 3f * u)
    )

    // Reference joint square pins
    fun refPin(pt: Offset, halfDp: Float, color: Color) {
        val h = halfDp * u
        drawRect(palette.surface, Offset(pt.x - h, pt.y - h), Size(h * 2f, h * 2f))
        drawRect(color.copy(alpha = refStrokeAlpha), Offset(pt.x - h, pt.y - h), Size(h * 2f, h * 2f), style = Stroke(1.2f * u))
    }
    refPin(refA, 2.0f, palette.cad1)
    refPin(refC, 2.0f, palette.cad3)
    refPin(refE, 2.0f, palette.cad3)
    refPin(refF, 2.0f, palette.cad3)
    refPin(refQ, 2.0f, palette.cad4)
    refPin(refK, 2.6f, palette.cad2)
    refPin(refO, 3.0f, palette.cad1)
    refPin(refW, 2.6f, palette.ink)

    // Key labels (O, K, W prominent; A, C, E, F, Q subtle)
    drawText(labels.pinO, color = palette.ink, topLeft = Offset(refO.x + 5f * u, refO.y - labels.pinO.size.height - 2f * u))
    drawText(labels.pinK, color = palette.ink, topLeft = Offset(refK.x - labels.pinK.size.width - 5f * u, refK.y - labels.pinK.size.height * 0.5f))
    drawText(labels.pinW, color = palette.ink, topLeft = Offset(refW.x - labels.pinW.size.width - 6f * u, refW.y - labels.pinW.size.height * 0.5f))
    drawText(labels.pinA, color = palette.ink3, topLeft = Offset(refA.x + 4f * u, refA.y - 4f * u))
    drawText(labels.pinC, color = palette.ink3, topLeft = Offset(refC.x - labels.pinC.size.width - 4f * u, refC.y + 1f * u))
    drawText(labels.pinE, color = palette.ink3, topLeft = Offset(refE.x + 4f * u, refE.y - labels.pinE.size.height * 0.5f))
    drawText(labels.pinF, color = palette.ink3, topLeft = Offset(refF.x + 4f * u, refF.y - labels.pinF.size.height * 0.6f))
    drawText(labels.pinQ, color = palette.ink3, topLeft = Offset(refQ.x - labels.pinQ.size.width - 4f * u, refQ.y - labels.pinQ.size.height * 0.5f))

    // 5. Live solid overlays (Right behind Left so Left remains clearest foreground)
    fun drawLiveLeg(pose: ClosedChainLegPose, color: Color, strokeScale: Float) {
        val pO = toScreen(pose.hipO.fwdM, pose.hipO.upM)
        val pA = toScreen(pose.frontPinA.fwdM, pose.frontPinA.upM)
        val pC = toScreen(pose.rockerPinC.fwdM, pose.rockerPinC.upM)
        val pE = toScreen(pose.thighPinE.fwdM, pose.thighPinE.upM)
        val pK = toScreen(pose.kneeBearingK.fwdM, pose.kneeBearingK.upM)
        val pF = toScreen(pose.rockerTiePinF.fwdM, pose.rockerTiePinF.upM)
        val pQ = toScreen(pose.shinTiePinQ.fwdM, pose.shinTiePinQ.upM)
        val pW = toScreen(pose.wheelAxleW.fwdM, pose.wheelAxleW.upM)

        drawCircle(color, radius = wheelR, center = pW, style = Stroke(width = 1.8f * u * strokeScale))
        drawLine(color, pO, pA, 2.2f * u * strokeScale, StrokeCap.Square)
        drawLine(color, pA, pC, 1.8f * u * strokeScale, StrokeCap.Square)
        drawLine(color, pC, pE, 1.6f * u * strokeScale, StrokeCap.Square)
        drawLine(color, pE, pF, 1.6f * u * strokeScale, StrokeCap.Square)
        drawLine(color, pF, pC, 1.6f * u * strokeScale, StrokeCap.Square)
        drawLine(color, pO, pK, 2.6f * u * strokeScale, StrokeCap.Square)
        drawLine(color, pF, pQ, 1.6f * u * strokeScale, StrokeCap.Square)
        drawLine(color, pK, pW, 2.8f * u * strokeScale, StrokeCap.Square)

        val sq = 4.6f * u
        drawRect(color, Offset(pK.x - sq * 0.5f, pK.y - sq * 0.5f), Size(sq, sq))
        drawRect(color, Offset(pW.x - sq * 0.5f, pW.y - sq * 0.5f), Size(sq, sq))
    }

    if (liveRight != null) {
        drawLiveLeg(liveRight, palette.cad2, 0.85f)
    }
    if (liveLeft != null) {
        drawLiveLeg(liveLeft, palette.cad5, 1.0f)
        val liveW = toScreen(liveLeft.wheelAxleW.fwdM, liveLeft.wheelAxleW.upM)
        // Wheel-center horizontal deviation connector relative to reference W
        if (abs(liveW.x - refW.x) > 1f) {
            drawLine(palette.amber, refW, Offset(liveW.x, refW.y), 1.6f * u)
        }
    }
}
