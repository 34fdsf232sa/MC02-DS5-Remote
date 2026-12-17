package com.mc02.balance.ui.canvas

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.ui.components.InstrumentViewport
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.theme.Mc02Palette
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

const val DEFAULT_POSE_AZ_DEG = -58f
const val DEFAULT_POSE_EL_DEG = 15f
const val DEFAULT_POSE_ZOOM = 1f
const val MIN_POSE_ZOOM = 0.6f
const val MAX_POSE_ZOOM = 2.0f

/**
 * Per-density & per-palette draw cache shared by 3D PFD, ADI, and 2D closed-chain leg canvases.
 * Reuses Paths, dash effects, trig lookup tables, and pre-measured glyph runs so the 50 Hz draw
 * loop allocates zero objects.
 */
class PoseDrawCache(
    private val measurer: TextMeasurer,
    d: Float,
    palette: Mc02Palette
) {
    val leftRocker = Path()
    val rightRocker = Path()
    val boxFront = Path()
    val boxTop = Path()
    val skyPointer = Path()

    val dashLong = PathEffect.dashPathEffect(floatArrayOf(6f * d, 4f * d))
    val dashFine = PathEffect.dashPathEffect(floatArrayOf(3f * d, 3f * d))

    // Horizon ring (36 segments) and wheel rim (16 segments) unit-circle tables
    val ringCos = FloatArray(RING_SEGS + 1) { cos(it * 2.0 * Math.PI / RING_SEGS).toFloat() }
    val ringSin = FloatArray(RING_SEGS + 1) { sin(it * 2.0 * Math.PI / RING_SEGS).toFloat() }
    val rimCos = FloatArray(RIM_SEGS + 1) { cos(it * 2.0 * Math.PI / RIM_SEGS).toFloat() }
    val rimSin = FloatArray(RIM_SEGS + 1) { sin(it * 2.0 * Math.PI / RIM_SEGS).toFloat() }

    private fun glyph(text: String, color: Color, size: Float = 10f): TextLayoutResult = measurer.measure(
        text = text,
        style = Mc02TextStyles.microLabel.copy(
            fontSize = size.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.sp,
            color = color
        )
    )

    val triadX = glyph("X", palette.danger, 11f)
    val triadY = glyph("Y", palette.mintInk, 11f)
    val triadZ = glyph("Z", palette.cobaltInk, 11f)
    val gravity = glyph("g", palette.amberInk, 10.5f)
    val horizonTag = glyph("HORIZON", palette.ink3, 9f)

    // O A C E F Q K W — CAD pin tags in link colours
    val pinLabels: Array<TextLayoutResult> = arrayOf(
        glyph("O", palette.cad1, 10f),
        glyph("A", palette.cad1, 10f),
        glyph("C", palette.cad3, 10f),
        glyph("E", palette.cad3, 10f),
        glyph("F", palette.cad3, 10f),
        glyph("Q", palette.cad4, 10f),
        glyph("K", palette.cad2, 10f),
        glyph("W", palette.cad5, 10f)
    )
    val groundTag = glyph("GND", palette.ink3, 9f)

    // ADI pitch-ladder rung labels (10° / 20° / 30°): white on cobalt sky, ink2 on surface ground
    val ladderLabelsSky: Array<TextLayoutResult> = arrayOf(
        glyph("10", Color.White, 9f),
        glyph("20", Color.White, 9f),
        glyph("30", Color.White, 9f)
    )
    val ladderLabelsGround: Array<TextLayoutResult> = arrayOf(
        glyph("10", palette.ink2, 9f),
        glyph("20", palette.ink2, 9f),
        glyph("30", palette.ink2, 9f)
    )

    companion object {
        const val RING_SEGS = 36
        const val RIM_SEGS = 16
    }
}

@Composable
fun rememberPoseDrawCache(): PoseDrawCache {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val palette = Mc02Theme.palette
    return remember(measurer, density, palette) {
        PoseDrawCache(measurer, density.density, palette)
    }
}

/**
 * 3D Quaternion Attitude & Closed-Chain Chassis Wireframe Viewport (50 Hz zero-alloc).
 * Supports single-finger orbit drag + fling decay, two-finger pinch zoom (0.6x..2.0x),
 * 8.dp matrixFaint background grid, and Pin 3 knockout HUD telemetry cells.
 */
@Composable
fun Pose3dScene(
    cad: Boolean,
    frameMs: Long,
    telemetry: TelemetryFrame,
    leftPose: ClosedChainLegPose,
    rightPose: ClosedChainLegPose,
    camAzimuthDeg: Float,
    camElevationDeg: Float,
    zoom: Float,
    onAzimuthChange: (Float) -> Unit,
    onElevationChange: (Float) -> Unit,
    onZoomChange: (Float) -> Unit,
    cache: PoseDrawCache,
    modifier: Modifier = Modifier,
    gimbalYawRad: Float = 0f,
    gimbalPitchRad: Float = 0f
) {
    val p = Mc02Theme.palette
    val flingScope = rememberCoroutineScope()
    val tiltSafe = telemetry.upInBody[2] > 0.72f

    val latestAz by rememberUpdatedState(camAzimuthDeg)
    val latestEl by rememberUpdatedState(camElevationDeg)
    val latestZoom by rememberUpdatedState(zoom)
    val latestOnAz by rememberUpdatedState(onAzimuthChange)
    val latestOnEl by rememberUpdatedState(onElevationChange)
    val latestOnZoom by rememberUpdatedState(onZoomChange)

    InstrumentViewport(
        modifier = modifier.pointerInput(Unit) {
            val tracker = VelocityTracker()
            var fling: Job? = null

            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                fling?.cancel()
                tracker.resetTracking()
                var curAz = latestAz
                var curEl = latestEl
                var curZoom = latestZoom
                var wasPinching = false

                do {
                    val event = awaitPointerEvent()
                    val canceled = event.changes.any { it.isConsumed }
                    if (!canceled) {
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomFactor = event.calculateZoom()
                        val pan = event.calculatePan()

                        if (pointerCount >= 2) {
                            wasPinching = true
                            if (abs(zoomFactor - 1f) > 0.001f) {
                                curZoom = (curZoom * zoomFactor).coerceIn(MIN_POSE_ZOOM, MAX_POSE_ZOOM)
                                latestOnZoom(curZoom)
                            }
                        } else if (!wasPinching && pan != Offset.Zero) {
                            val primary = event.changes.firstOrNull { it.pressed }
                            if (primary != null) {
                                tracker.addPosition(primary.uptimeMillis, primary.position)
                            }
                            curAz = (curAz + pan.x * 0.35f) % 360f
                            curEl = (curEl + pan.y * 0.25f).coerceIn(-65f, 75f)
                            latestOnAz(curAz)
                            latestOnEl(curEl)
                        }
                        event.changes.forEach {
                            if (it.position != it.previousPosition) it.consume()
                        }
                    }
                } while (!canceled && event.changes.any { it.pressed })

                if (!wasPinching) {
                    val v = tracker.calculateVelocity().x * 0.35f
                    if (abs(v) > 20f) {
                        val startAz = curAz
                        fling = flingScope.launch {
                            AnimationState(startAz, v).animateDecay(
                                exponentialDecay(frictionMultiplier = 2.2f)
                            ) {
                                latestOnAz(value % 360f)
                            }
                        }
                    }
                }
            }
        },
        showGrid = true
    ) {
        if (cad) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { CadViewport(it) },
                modifier = Modifier.fillMaxSize(),
                update = {
                    it.submit(
                        t = telemetry,
                        l = leftPose,
                        r = rightPose,
                        ms = frameMs,
                        az = camAzimuthDeg,
                        el = camElevationDeg,
                        zoom = zoom,
                        gimbalYawRad = gimbalYawRad,
                        gimbalPitchRad = gimbalPitchRad
                    )
                }
            )
        } else Canvas(modifier = Modifier.fillMaxSize()) {
            drawChassis3dScene(
                telemetry = telemetry,
                leftPose = leftPose,
                rightPose = rightPose,
                camAzDeg = camAzimuthDeg,
                camElDeg = camElevationDeg,
                zoom = zoom,
                palette = p,
                cache = cache
            )
        }

        // Top-left knockout HUD cells: R / P / Y (Pin 3: text never sits directly on wireframe)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            PoseHudCell("R", telemetry.rollDeg, p.cobaltInk)
            PoseHudCell("P", telemetry.pitchDeg, p.mintInk)
            PoseHudCell("Y", telemetry.yawDeg, p.violet)
        }

        // Bottom-left knockout quaternion cell
        Text(
            text = "q %+.3f %+.3f %+.3f %+.3f".format(
                telemetry.qw, telemetry.qx, telemetry.qy, telemetry.qz
            ),
            color = p.ink2,
            style = Mc02TextStyles.codeTag.copy(letterSpacing = 0.2.sp),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .background(p.surface)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )

        // Bottom-right tilt cosine safety block (mint when > 0.72, danger red when <= 0.72)
        StatusBlock(
            text = "cos %.3f".format(telemetry.upInBody[2]),
            fillColor = if (tiltSafe) p.mint else p.danger,
            textColor = Color.Black,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
        )
    }
}

@Composable
private fun PoseHudCell(axis: String, deg: Float, axisColor: Color) {
    val p = Mc02Theme.palette
    Row(
        modifier = Modifier
            .background(p.surface)
            .border(1.dp, p.matrixLine)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = axis,
            color = axisColor,
            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = "%+06.1f°".format(deg),
            color = p.ink,
            style = Mc02TextStyles.metricCompact,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun DrawScope.drawChassis3dScene(
    telemetry: TelemetryFrame,
    leftPose: ClosedChainLegPose,
    rightPose: ClosedChainLegPose,
    camAzDeg: Float,
    camElDeg: Float,
    zoom: Float,
    palette: Mc02Palette,
    cache: PoseDrawCache
) {
    val u = 1.dp.toPx()
    val cx = size.width * 0.5f
    val cy = size.height * 0.52f
    val scale = size.minDimension * 1.12f * zoom.coerceIn(MIN_POSE_ZOOM, MAX_POSE_ZOOM)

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

    fun depthWorld(wx: Float, wy: Float, wz: Float): Float {
        val rx = wx * cosAz - wy * sinAz
        return rx * cosEl + wz * sinEl
    }

    fun depthAlpha(d: Float): Float = 0.40f + 0.60f * ((d + 0.32f) / 0.64f).coerceIn(0f, 1f)

    // Allocation-free body-to-world quaternion rotation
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

    // 1) World ground reference grid at Z = -0.36m
    val gridZ = -0.36f
    for (g in -3..3) {
        val coord = g * 0.14f
        val lineColor = if (g == 0) palette.matrixStrong else palette.matrixLine
        val sw = if (g == 0) 1.4f * u else u
        drawLine(lineColor, projectWorld(-0.42f, coord, gridZ), projectWorld(0.42f, coord, gridZ), sw)
        drawLine(lineColor, projectWorld(coord, -0.42f, gridZ), projectWorld(coord, 0.42f, gridZ), sw)
    }

    // 2) Virtual horizon ring (world XY plane through chassis center) with 30° graduations
    val ringR = 0.34f
    var prev = projectWorld(ringR, 0f, 0f)
    for (i in 1..PoseDrawCache.RING_SEGS) {
        val wx = ringR * cache.ringCos[i]
        val wy = ringR * cache.ringSin[i]
        val next = projectWorld(wx, wy, 0f)
        val a = depthAlpha(depthWorld(wx, wy, 0f)) * 0.65f
        drawLine(palette.ink3.copy(alpha = a), prev, next, u)
        if (i % 3 == 0) {
            val inner = projectWorld(wx * 0.92f, wy * 0.92f, 0f)
            drawLine(palette.ink2.copy(alpha = a), next, inner, u)
        }
        prev = next
    }
    drawText(
        textLayoutResult = cache.horizonTag,
        topLeft = projectWorld(ringR, 0f, 0f).let {
            Offset(it.x + 4f * u, it.y - cache.horizonTag.size.height * 0.5f)
        }
    )

    // 3) Ground shadow of the chassis footprint + plumb line
    val hx = WheelLegKinematics.CHASSIS_LENGTH_M * 0.5f
    val hy = WheelLegKinematics.CHASSIS_WIDTH_M * 0.5f
    val hz = WheelLegKinematics.CHASSIS_HEIGHT_M * 0.5f
    val s0 = projectWorld(bodyWx(-hx, -hy, -hz), bodyWy(-hx, -hy, -hz), gridZ)
    val s1 = projectWorld(bodyWx(+hx, -hy, -hz), bodyWy(+hx, -hy, -hz), gridZ)
    val s2 = projectWorld(bodyWx(+hx, +hy, -hz), bodyWy(+hx, +hy, -hz), gridZ)
    val s3 = projectWorld(bodyWx(-hx, +hy, -hz), bodyWy(-hx, +hy, -hz), gridZ)
    val shadowColor = palette.cobaltInk.copy(alpha = 0.32f)
    drawLine(shadowColor, s0, s1, u)
    drawLine(shadowColor, s1, s2, u)
    drawLine(shadowColor, s2, s3, u)
    drawLine(shadowColor, s3, s0, u)

    val centre = projectWorld(0f, 0f, 0f)
    val plumbFoot = projectWorld(0f, 0f, gridZ)
    drawLine(palette.ink3.copy(alpha = 0.8f), centre, plumbFoot, u, pathEffect = cache.dashFine)
    val plumbSq = 5f * u
    drawRect(
        color = palette.ink3.copy(alpha = 0.8f),
        topLeft = Offset(plumbFoot.x - plumbSq * 0.5f, plumbFoot.y - plumbSq * 0.5f),
        size = Size(plumbSq, plumbSq),
        style = Stroke(width = u)
    )

    // 4) 3D chassis body box with depth-cued edges & red +X front highlight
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
    drawPath(cache.boxFront, palette.danger.copy(alpha = 0.16f))

    cache.boxTop.reset()
    cache.boxTop.moveTo(c4.x, c4.y)
    cache.boxTop.lineTo(c5.x, c5.y)
    cache.boxTop.lineTo(c6.x, c6.y)
    cache.boxTop.lineTo(c7.x, c7.y)
    cache.boxTop.close()
    drawPath(cache.boxTop, palette.ink.copy(alpha = 0.05f))

    fun edge(a: Offset, da: Float, b: Offset, db: Float, color: Color, width: Float) {
        drawLine(color.copy(alpha = depthAlpha((da + db) * 0.5f)), a, b, width, StrokeCap.Square)
    }

    val bodyW = 1.6f * u
    edge(c0, d0, c1, d1, palette.ink, bodyW)
    edge(c2, d2, c3, d3, palette.ink, bodyW)
    edge(c3, d3, c0, d0, palette.ink, bodyW)
    edge(c4, d4, c5, d5, palette.ink, bodyW)
    edge(c6, d6, c7, d7, palette.ink, bodyW)
    edge(c7, d7, c4, d4, palette.ink, bodyW)
    edge(c0, d0, c4, d4, palette.ink, bodyW)
    edge(c3, d3, c7, d7, palette.ink, bodyW)

    val frontW = 2.4f * u
    edge(c1, d1, c2, d2, palette.danger, frontW)
    edge(c5, d5, c6, d6, palette.danger, frontW)
    edge(c1, d1, c5, d5, palette.danger, frontW)
    edge(c2, d2, c6, d6, palette.danger, frontW)

    // 5) Left (+Y) and Right (-Y) 3D closed-chain legs & wheels using cad1..5
    val halfTrack = WheelLegKinematics.TRACK_WIDTH_M * 0.5f
    fun drawLeg3d(pose: ClosedChainLegPose, ySide: Float) {
        val la = depthAlpha(depthBody(0f, ySide, 0f))
        val hip = projectBody(0f, ySide, 0f)
        val crank = projectBody(pose.frontPinA.fwdM, ySide, pose.frontPinA.upM)
        val coupler = projectBody(pose.rockerPinC.fwdM, ySide, pose.rockerPinC.upM)
        val rockerE = projectBody(pose.thighPinE.fwdM, ySide, pose.thighPinE.upM)
        val rockerF = projectBody(pose.rockerTiePinF.fwdM, ySide, pose.rockerTiePinF.upM)
        val tieQ = projectBody(pose.shinTiePinQ.fwdM, ySide, pose.shinTiePinQ.upM)
        val knee = projectBody(pose.kneeBearingK.fwdM, ySide, pose.kneeBearingK.upM)
        val wheel = projectBody(pose.wheelAxleW.fwdM, ySide, pose.wheelAxleW.upM)

        drawLine(palette.cad1.copy(alpha = la), hip, crank, 2.2f * u, StrokeCap.Square)
        drawLine(palette.cad3.copy(alpha = la), crank, coupler, 1.6f * u, StrokeCap.Square)
        drawLine(palette.cad3.copy(alpha = la), coupler, rockerE, 1.6f * u, StrokeCap.Square)
        drawLine(palette.cad3.copy(alpha = la), rockerE, rockerF, 1.6f * u, StrokeCap.Square)
        drawLine(palette.cad3.copy(alpha = la), rockerF, coupler, 1.2f * u, StrokeCap.Square)
        drawLine(palette.cad4.copy(alpha = la), rockerF, tieQ, 1.6f * u, StrokeCap.Square)
        drawLine(palette.cad2.copy(alpha = la), hip, knee, 3.0f * u, StrokeCap.Square)
        drawLine(palette.cad2.copy(alpha = la), knee, wheel, 2.8f * u, StrokeCap.Square)

        val r = WheelLegKinematics.WHEEL_RADIUS_M
        var p0 = projectBody(pose.wheelAxleW.fwdM + r, ySide, pose.wheelAxleW.upM)
        for (seg in 1..PoseDrawCache.RIM_SEGS) {
            val next = projectBody(
                pose.wheelAxleW.fwdM + r * cache.rimCos[seg],
                ySide,
                pose.wheelAxleW.upM + r * cache.rimSin[seg]
            )
            drawLine(palette.cad5.copy(alpha = la), p0, next, 2.0f * u)
            p0 = next
        }
        val sq = 4f * u
        drawRect(palette.ink.copy(alpha = la), topLeft = Offset(hip.x - sq * 0.5f, hip.y - sq * 0.5f), size = Size(sq, sq))
        drawRect(palette.cad2.copy(alpha = la), topLeft = Offset(knee.x - sq * 0.5f, knee.y - sq * 0.5f), size = Size(sq, sq))
        drawRect(palette.cad5.copy(alpha = la), topLeft = Offset(wheel.x - sq * 0.5f, wheel.y - sq * 0.5f), size = Size(sq, sq))
    }

    val leftNear = depthBody(0f, +halfTrack, 0f) >= depthBody(0f, -halfTrack, 0f)
    if (leftNear) {
        drawLeg3d(rightPose, -halfTrack)
        drawLeg3d(leftPose, +halfTrack)
    } else {
        drawLeg3d(leftPose, +halfTrack)
        drawLeg3d(rightPose, -halfTrack)
    }

    // 6) World gravity reference (amberInk dashed) + body coordinate triad (X=danger, Y=mintInk, Z=cobaltInk)
    val gTip = projectWorld(0f, 0f, -0.26f)
    drawLine(palette.amberInk, centre, gTip, 1.5f * u, pathEffect = cache.dashLong)
    drawText(cache.gravity, topLeft = Offset(gTip.x + 4f * u, gTip.y - cache.gravity.size.height * 0.5f))

    val tipX = projectBody(0.24f, 0f, 0f)
    val tipY = projectBody(0f, 0.22f, 0f)
    val tipZ = projectBody(0f, 0f, 0.22f)
    drawLine(palette.danger, centre, tipX, 2.8f * u, StrokeCap.Square)
    drawLine(palette.mintInk, centre, tipY, 2.4f * u, StrokeCap.Square)
    drawLine(palette.cobaltInk, centre, tipZ, 2.4f * u, StrokeCap.Square)
    drawRect(palette.ink, topLeft = Offset(centre.x - 2f * u, centre.y - 2f * u), size = Size(4f * u, 4f * u))

    val lx = projectBody(0.30f, 0f, 0f)
    val ly = projectBody(0f, 0.28f, 0f)
    val lz = projectBody(0f, 0f, 0.28f)
    drawText(cache.triadX, topLeft = Offset(lx.x - cache.triadX.size.width * 0.5f, lx.y - cache.triadX.size.height * 0.5f))
    drawText(cache.triadY, topLeft = Offset(ly.x - cache.triadY.size.width * 0.5f, ly.y - cache.triadY.size.height * 0.5f))
    drawText(cache.triadZ, topLeft = Offset(lz.x - cache.triadZ.size.width * 0.5f, lz.y - cache.triadZ.size.height * 0.5f))
}
