package com.mc02.balance.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.components.InstrumentViewport
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import kotlin.math.sqrt

/**
 * DualSense stick radar viewport rendered in MATRIX // VOID style:
 * 8.dp matrixFaint grid, matrixStrong crosshairs, 10% dashed deadzone ring,
 * 50% concentric ring, 100% saturation rim (highlights in lime at full deflection),
 * vector ray, 0px/dot puck, and knockout X/Y coordinate badges.
 */
@Composable
fun StickRadarViewport(
    title: String,
    axisTag: String,
    x: Float,
    y: Float,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val d = LocalDensity.current.density
    val radarDash = remember(d) { PathEffect.dashPathEffect(floatArrayOf(3f * d, 3f * d)) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title, color = p.ink, style = Mc02TextStyles.labelUi)
            Text(text = axisTag, color = p.ink3, style = Mc02TextStyles.microLabel)
        }

        InstrumentViewport(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .heightIn(min = 124.dp),
            showGrid = true
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val u = 1.dp.toPx()
                val c = Offset(size.width * 0.5f, size.height * 0.5f)
                val r = size.minDimension * 0.37f

                val clampedX = x.coerceIn(-1f, 1f)
                val clampedY = y.coerceIn(-1f, 1f)
                val mag = sqrt(clampedX * clampedX + clampedY * clampedY)
                val saturated = mag >= 0.98f
                val outOfDeadzone = mag > 0.10f

                // 10% deadzone disc + dashed rim
                drawCircle(color = p.ink3.copy(alpha = 0.12f), radius = r * 0.10f, center = c)
                drawCircle(
                    color = p.ink3,
                    radius = r * 0.10f,
                    center = c,
                    style = Stroke(width = u, pathEffect = radarDash)
                )
                // 50% concentric ring
                drawCircle(
                    color = p.matrixLine,
                    radius = r * 0.5f,
                    center = c,
                    style = Stroke(width = u)
                )
                // Outer 100% ring (lights lime at full deflection)
                drawCircle(
                    color = if (saturated) p.lime else p.matrixStrong,
                    radius = r,
                    center = c,
                    style = Stroke(width = if (saturated) 1.8f * u else 1.2f * u)
                )

                // Crosshair axes with 50% / 100% graduations
                drawLine(p.matrixStrong, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = u)
                drawLine(p.matrixStrong, Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = u)
                val tk = 3f * u
                for (k in -2..2) {
                    if (k == 0) continue
                    val dist = k * r * 0.5f
                    drawLine(p.matrixStrong, Offset(c.x + dist, c.y - tk), Offset(c.x + dist, c.y + tk), u)
                    drawLine(p.matrixStrong, Offset(c.x - tk, c.y + dist), Offset(c.x + tk, c.y + dist), u)
                }

                val dot = Offset(c.x + clampedX * r, c.y - clampedY * r)
                val puck = if (outOfDeadzone) accent else p.ink2

                if (outOfDeadzone) {
                    drawLine(
                        color = accent.copy(alpha = 0.78f),
                        start = c,
                        end = dot,
                        strokeWidth = 2.2f * u,
                        cap = StrokeCap.Butt
                    )
                }
                val sqHalf = 4.5f * u
                drawRect(
                    color = puck,
                    topLeft = Offset(dot.x - sqHalf, dot.y - sqHalf),
                    size = Size(sqHalf * 2f, sqHalf * 2f)
                )
                drawRect(
                    color = p.surface,
                    topLeft = Offset(dot.x - 1.5f * u, dot.y - 1.5f * u),
                    size = Size(3f * u, 3f * u)
                )
            }

            // Knockout coordinate readouts (never sit directly on crosshairs)
            Text(
                text = "X%+05.2f".format(x.coerceIn(-1f, 1f)),
                color = p.ink2,
                style = Mc02TextStyles.microLabel,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(p.surface)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
            Text(
                text = "Y%+05.2f".format(y.coerceIn(-1f, 1f)),
                color = accent,
                style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(p.surface)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}
