package com.mc02.balance.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.components.InstrumentViewport
import com.mc02.balance.ui.theme.Mc02Palette
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val ROLL_SCALE_DEG = intArrayOf(-45, -30, -20, -10, 0, 10, 20, 30, 45)

/**
 * MATRIX // VOID Attitude Director Indicator (ADI):
 * Solid #0102FD cobalt sky, surface ground, 5°/div pitch ladder, screen-fixed roll scale,
 * lime sky pointer, amber aircraft reticle turning ISO danger red when `tiltAlarm` (`upInBody[2] <= 0.72f`),
 * and knockout telemetry readouts.
 */
@Composable
fun AttitudeIndicator(
    rollDeg: Float,
    pitchDeg: Float,
    tiltAlarm: Boolean,
    cache: PoseDrawCache,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette

    InstrumentViewport(
        modifier = modifier,
        borderColor = if (tiltAlarm) p.danger else p.matrixLine,
        fiducialColor = if (tiltAlarm) p.danger else p.matrixStrong,
        showGrid = false
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawAttitudeLadder(
                rollDeg = rollDeg,
                pitchDeg = pitchDeg,
                alarm = tiltAlarm,
                palette = p,
                cache = cache
            )
        }

        // Knockout labels (Pin 3: small text never floats directly on cobalt/horizon graphics)
        Text(
            text = "PITCH %+05.1f°".format(pitchDeg),
            color = p.ink,
            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .background(p.surface)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 5.dp, vertical = 2.dp)
        )
        Text(
            text = "ROLL %+05.1f°".format(rollDeg),
            color = p.ink,
            style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .background(p.surface)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 5.dp, vertical = 2.dp)
        )
        Text(
            text = "ADI 5°/DIV",
            color = p.ink3,
            style = Mc02TextStyles.microLabel,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .background(p.surface)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

private fun DrawScope.drawAttitudeLadder(
    rollDeg: Float,
    pitchDeg: Float,
    alarm: Boolean,
    palette: Mc02Palette,
    cache: PoseDrawCache
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.52f
    val pxPerDeg = size.height / 34f
    val hair = 1.dp.toPx()
    val ext = size.width + size.height
    // Telemetry convention: Pitch > 0 = nose-down, so the horizon rises on screen
    val horizonShift = (-pitchDeg).coerceIn(-40f, 40f) * pxPerDeg
    val reticleColor = if (alarm) palette.danger else palette.amber

    clipRect {
        withTransform({
            rotate(degrees = -rollDeg, pivot = Offset(cx, cy))
            translate(top = horizonShift)
        }) {
            // Solid #0102FD cobalt sky & surface ground (Pin 3 two-zone split)
            drawRect(palette.cobalt, topLeft = Offset(cx - ext, cy - ext), size = Size(ext * 2f, ext))
            drawRect(palette.surface, topLeft = Offset(cx - ext, cy), size = Size(ext * 2f, ext))
            drawLine(palette.ink, Offset(cx - ext, cy), Offset(cx + ext, cy), 1.5.dp.toPx())

            for (i in 1..6) {
                val deg = i * 5
                val major = deg % 10 == 0
                val half = if (major) 28.dp.toPx() else 13.dp.toPx()
                val yUp = cy - deg * pxPerDeg // nose-up rung in cobalt sky
                val yDn = cy + deg * pxPerDeg // nose-down rung on ground surface

                drawLine(Color.White, Offset(cx - half, yUp), Offset(cx + half, yUp), hair)
                drawLine(palette.ink2, Offset(cx - half, yDn), Offset(cx + half, yDn), hair, pathEffect = cache.dashFine)

                if (major) {
                    val idx = deg / 10 - 1
                    val skyLbl = cache.ladderLabelsSky[idx]
                    val gndLbl = cache.ladderLabelsGround[idx]
                    val gap = 4.dp.toPx()
                    val sh = skyLbl.size.height * 0.5f
                    val gh = gndLbl.size.height * 0.5f

                    drawText(skyLbl, topLeft = Offset(cx + half + gap, yUp - sh))
                    drawText(skyLbl, topLeft = Offset(cx - half - gap - skyLbl.size.width, yUp - sh))
                    drawText(gndLbl, topLeft = Offset(cx + half + gap, yDn - gh))
                    drawText(gndLbl, topLeft = Offset(cx - half - gap - gndLbl.size.width, yDn - gh))
                }
            }
        }

        // Screen-fixed roll scale arc ticks (high-contrast white over sky)
        val r = size.height * 0.42f
        for (a in ROLL_SCALE_DEG) {
            val rad = Math.toRadians(a.toDouble())
            val s = sin(rad).toFloat()
            val c = cos(rad).toFloat()
            val len = if (a == 0 || abs(a) == 30) 6.dp.toPx() else 4.dp.toPx()
            drawLine(
                color = if (a == 0) palette.lime else Color.White.copy(alpha = 0.85f),
                start = Offset(cx + r * s, cy - r * c),
                end = Offset(cx + (r + len) * s, cy - (r + len) * c),
                strokeWidth = if (a == 0) 1.5.dp.toPx() else hair
            )
        }

        // World-referenced sky pointer (rotates with horizon)
        withTransform({ rotate(degrees = -rollDeg, pivot = Offset(cx, cy)) }) {
            val tipY = cy - r + 1.dp.toPx()
            val w = 4.dp.toPx()
            val p = cache.skyPointer
            p.reset()
            p.moveTo(cx, tipY)
            p.lineTo(cx - w, tipY + w * 1.6f)
            p.lineTo(cx + w, tipY + w * 1.6f)
            p.close()
            drawPath(p, if (alarm) palette.danger else palette.lime)
        }

        // Fixed aircraft reticle (amber normal, ISO red on tilt limit)
        val wing = 44.dp.toPx()
        val inner = 14.dp.toPx()
        val drop = 5.dp.toPx()
        val sw = 2.5.dp.toPx()
        drawLine(reticleColor, Offset(cx - wing, cy), Offset(cx - inner, cy), sw, StrokeCap.Square)
        drawLine(reticleColor, Offset(cx - inner, cy), Offset(cx - inner, cy + drop), sw, StrokeCap.Square)
        drawLine(reticleColor, Offset(cx + inner, cy), Offset(cx + wing, cy), sw, StrokeCap.Square)
        drawLine(reticleColor, Offset(cx + inner, cy), Offset(cx + inner, cy + drop), sw, StrokeCap.Square)
        drawRect(reticleColor, topLeft = Offset(cx - sw, cy - sw), size = Size(sw * 2f, sw * 2f))
    }
}
