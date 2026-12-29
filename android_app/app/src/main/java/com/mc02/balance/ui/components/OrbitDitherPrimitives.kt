package com.mc02.balance.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.SafetyTopBarUiState
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

// =============================================================================
// UI v4 Mandatory Primitives — ORBIT TERMINAL (Pin 1) × LOSEVA.PRO (Pin 2)
//   1. GhostWatermarkLayer       — oversized discrete-state background typography
//   2. OrbitStatusMicroCluster   — 1.25dp wireframe globe + vertical strip + dot arrow + accents
//   3. SegmentedMatrixBar        — 3-row x N-col square pixel matrix gauge (Pin 2 killer widget)
//   4. DitherBackdropBand        — cached 1-bit Bayer 4x4 coarse pixel dither band (0% 50Hz cost)
//   5. HardwareOledCard          — 22dp OLED black hardware card + 5x7 dot heading + pill CTA
//   6. ChamferStageContainer     — 45° diagonal cut-corner architectural stage (Pin 1)
// =============================================================================

enum class MicroAccentKind {
    NONE,
    DOT_ARRAY,
    ORBITAL_SPRING,
    RADAR_CHECKER,
    WAVE_TICKS
}

enum class OrbitStripTone {
    OFFLINE,
    MINT,
    AMBER,
    DANGER
}

@Immutable
data class OrbitHeaderStatus(
    val watermark: String = "NO LINK",
    val stripLabel: String = "UNIT 04",
    val stripTone: OrbitStripTone = OrbitStripTone.OFFLINE,
    val linkKind: LinkKind = LinkKind.OFFLINE,
    val isStale: Boolean = false,
    val activeProfileCode: String = "P2",
    val isRecording: Boolean = false
)

val LocalOrbitHeaderStatus = compositionLocalOf { OrbitHeaderStatus() }

/**
 * Pure, discrete projection from [SafetyTopBarUiState] to [OrbitHeaderStatus].
 * Zero floating-point telemetry fields => never causes 50 Hz recomposition of watermarks or micro-icons.
 */
fun deriveOrbitHeaderStatus(
    topBar: SafetyTopBarUiState,
    isRecording: Boolean = false
): OrbitHeaderStatus {
    val linkKind = when {
        !topBar.linkConnected -> LinkKind.OFFLINE
        topBar.linkMode == LinkMode.WIFI_UDP -> LinkKind.UDP
        topBar.linkMode == LinkMode.BLE_GATT -> LinkKind.BLE
        topBar.linkMode == LinkMode.DEMO_SIM -> LinkKind.SIM
        else -> LinkKind.OFFLINE
    }
    val hasFault = topBar.rlMode == 3 || topBar.rlFault != 0
    val watermark = when {
        hasFault -> "E-STOP"
        !topBar.linkConnected -> "NO LINK"
        topBar.activeStandupPhase == StandupPhase.RECOVERY -> "RECOV 04"
        topBar.isArmed && topBar.rlMode == 2 -> {
            if (topBar.activeProfileCode == "P5") "LQR 04" else "RL-RUN"
        }
        topBar.isArmed -> "ARMED 04"
        isRecording -> "REC 153"
        else -> "STANDBY"
    }
    val stripLabel = when {
        hasFault -> "FAULT"
        !topBar.linkConnected -> "OFFLINE"
        topBar.isArmed && topBar.rlMode == 2 -> if (topBar.activeProfileCode == "P5") "LQR" else "RL"
        topBar.isArmed -> "ARMED"
        isRecording -> "REC"
        else -> topBar.activeProfileCode
    }
    val stripTone = when {
        hasFault -> OrbitStripTone.DANGER
        !topBar.linkConnected -> OrbitStripTone.OFFLINE
        topBar.isTelemetryStale || (topBar.isArmed && topBar.rlMode == 0) -> OrbitStripTone.AMBER
        else -> OrbitStripTone.MINT
    }
    return OrbitHeaderStatus(
        watermark = watermark,
        stripLabel = stripLabel,
        stripTone = stripTone,
        linkKind = linkKind,
        isStale = topBar.isTelemetryStale,
        activeProfileCode = topBar.activeProfileCode,
        isRecording = isRecording
    )
}

// ---- 1. GhostWatermarkLayer ----

/**
 * Oversized ultra-low-contrast geometric background watermark (VOID ~4%, PAPER ~4.8%).
 * Pure visual backdrop — never intercepts touch and only recomposes on discrete state changes.
 */
@Composable
fun GhostWatermarkLayer(
    text: String,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.CenterStart,
    tintOverride: Color? = null
) {
    val p = Mc02Theme.palette
    Box(
        modifier = modifier.clipToBounds(),
        contentAlignment = alignment
    ) {
        Text(
            text = text.uppercase(),
            color = tintOverride ?: p.ghostType,
            style = Mc02TextStyles.ghostWatermark,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

// ---- 2. OrbitStatusMicroCluster & Individual Fine-Line Vector Micro-Symbols ----

/**
 * Pin 1 solid circle brand anchor (`●MC02`, `●LINK`, `●POLICY`).
 */
@Composable
fun OrbitCircleAnchor(
    size: Dp = 10.dp,
    color: Color = Mc02Theme.palette.spot,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
    )
}

/**
 * Pin 1 fine-line (1.25dp) Wireframe Globe indicating real wireless link state:
 * - Live UDP/BLE: crisp full-opacity wireframe + glowing center core dot
 * - Stale / Demo Sim: dashed outer orbit ring
 * - Offline: quiet 35% muted wireframe
 */
@Composable
fun WireframeGlobeMicroIcon(
    linkKind: LinkKind,
    stale: Boolean,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val online = linkKind != LinkKind.OFFLINE
    val strokeColor = when {
        !online -> p.ink3.copy(alpha = 0.42f)
        stale -> p.amber
        linkKind == LinkKind.SIM -> p.amber
        else -> p.ink
    }
    val coreColor = when {
        !online -> Color.Transparent
        stale || linkKind == LinkKind.SIM -> p.amber
        linkKind == LinkKind.BLE -> p.magenta
        else -> p.spot
    }
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 4f)) }

    Canvas(modifier = modifier.size(size)) {
        val sw = 1.25.dp.toPx()
        val r = (this.size.minDimension - sw) * 0.5f
        val c = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
        val outerEffect = if (linkKind == LinkKind.SIM || stale) dash else null

        // Outer meridian ring
        drawCircle(
            color = strokeColor,
            radius = r,
            center = c,
            style = Stroke(width = sw, pathEffect = outerEffect)
        )
        // Equator + tilted latitude arcs
        drawLine(strokeColor, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = sw * 0.85f)
        drawOval(
            color = strokeColor.copy(alpha = 0.78f),
            topLeft = Offset(c.x - r * 0.52f, c.y - r),
            size = Size(r * 1.04f, r * 2f),
            style = Stroke(width = sw * 0.85f)
        )
        drawOval(
            color = strokeColor.copy(alpha = 0.65f),
            topLeft = Offset(c.x - r, c.y - r * 0.48f),
            size = Size(r * 2f, r * 0.96f),
            style = Stroke(width = sw * 0.8f)
        )
        // Live telemetry pulse core dot
        if (coreColor != Color.Transparent) {
            drawCircle(color = coreColor, radius = 2.4.dp.toPx(), center = c)
        }
    }
}

/**
 * Pin 1 vertical rotated solid status strip (`UNIT 04` / `P2` / `ARMED` / `RL` / `FAULT`).
 * Uses true vertical layout measurement so it aligns crisply inside horizontal rows.
 */
@Composable
fun VerticalStatusStripBadge(
    label: String,
    tone: OrbitStripTone,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val fill = when (tone) {
        OrbitStripTone.MINT -> p.spot
        OrbitStripTone.AMBER -> p.amber
        OrbitStripTone.DANGER -> p.danger
        OrbitStripTone.OFFLINE -> p.surfaceRaised
    }
    val ink = when (tone) {
        OrbitStripTone.MINT -> p.spotInk
        OrbitStripTone.AMBER -> Color(0xFF05080A)
        OrbitStripTone.DANGER -> Color.White
        OrbitStripTone.OFFLINE -> p.ink3
    }
    val border = if (tone == OrbitStripTone.OFFLINE) p.matrixLine else fill

    Box(
        modifier = modifier
            .background(fill, Mc02ShapeTokens.MicroPixelShape)
            .border(1.dp, border, Mc02ShapeTokens.MicroPixelShape)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label.uppercase(),
            color = ink,
            style = Mc02TextStyles.verticalStrip,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(placeable.height, placeable.width) {
                        placeable.place(
                            x = -(placeable.width - placeable.height) / 2,
                            y = -(placeable.height - placeable.width) / 2
                        )
                    }
                }
                .rotate(-90f)
        )
    }
}

/**
 * Pin 1 graduated dot-matrix + 45° directional arrow block representing active telemetry/control flow.
 */
@Composable
fun DotMatrixArrowMicroIcon(
    active: Boolean,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val baseColor = if (active) p.ink else p.ink3.copy(alpha = 0.45f)
    val arrowColor = if (active) p.spotText else p.ink3.copy(alpha = 0.5f)

    Canvas(modifier = modifier.size(size)) {
        val step = this.size.minDimension / 5f
        val dotR = step * 0.28f
        // Top-left fading 4x4 matrix excluding bottom-right arrow quadrant
        for (r in 0..3) {
            for (c in 0..3) {
                if (r >= 2 && c >= 2) continue
                val dist = r + c
                val alpha = (1f - dist * 0.16f).coerceIn(0.25f, 1f)
                drawCircle(
                    color = baseColor.copy(alpha = alpha),
                    radius = dotR,
                    center = Offset((c + 0.5f) * step, (r + 0.5f) * step)
                )
            }
        }
        // Bottom-right crisp diagonal arrow (up-left / directional vector)
        val sw = 1.4.dp.toPx()
        val x0 = step * 2.55f
        val y0 = step * 2.55f
        val x1 = step * 4.45f
        val y1 = step * 4.45f
        drawLine(arrowColor, Offset(x1, y1), Offset(x0, y0), strokeWidth = sw)
        drawLine(arrowColor, Offset(x0, y0), Offset(x0 + step * 1.15f, y0), strokeWidth = sw)
        drawLine(arrowColor, Offset(x0, y0), Offset(x0, y0 + step * 1.15f), strokeWidth = sw)
    }
}

/**
 * Page-specific Pin 1 geometric micro-accents placed quietly in open whitespace.
 */
@Composable
fun PageSemanticMicroAccent(
    kind: MicroAccentKind,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    if (kind == MicroAccentKind.NONE) return
    val p = Mc02Theme.palette
    val lineColor = if (active) p.ink2 else p.ink3.copy(alpha = 0.55f)
    val spotColor = if (active) p.spot else p.ink3.copy(alpha = 0.45f)

    when (kind) {
        MicroAccentKind.DOT_ARRAY -> {
            Canvas(modifier = modifier.size(width = 36.dp, height = 14.dp)) {
                val cols = 9
                val rows = 3
                val sx = size.width / cols
                val sy = size.height / rows
                val r = (minOf(sx, sy) * 0.24f).coerceAtLeast(1f)
                for (row in 0 until rows) {
                    for (col in 0 until cols) {
                        drawCircle(
                            color = if (col >= cols - 2 && row == 0) spotColor else lineColor,
                            radius = r,
                            center = Offset((col + 0.5f) * sx, (row + 0.5f) * sy)
                        )
                    }
                }
            }
        }

        MicroAccentKind.ORBITAL_SPRING -> {
            Canvas(modifier = modifier.size(width = 34.dp, height = 16.dp)) {
                val sw = 1.15.dp.toPx()
                val cy = size.height * 0.5f
                for (i in 0 until 4) {
                    drawOval(
                        color = if (i == 3) spotColor else lineColor,
                        topLeft = Offset(2.dp.toPx() + i * 5.2.dp.toPx(), cy - 6.dp.toPx()),
                        size = Size(9.5.dp.toPx(), 12.dp.toPx()),
                        style = Stroke(width = sw)
                    )
                }
            }
        }

        MicroAccentKind.RADAR_CHECKER -> {
            Canvas(modifier = modifier.size(width = 36.dp, height = 16.dp)) {
                val sw = 1.15.dp.toPx()
                // Left radar semicircle
                val r = size.height * 0.82f
                drawArc(
                    color = lineColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(1.dp.toPx(), size.height - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = sw)
                )
                drawArc(
                    color = spotColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(1.dp.toPx() + r * 0.45f, size.height - r * 0.55f),
                    size = Size(r * 1.1f, r * 1.1f),
                    style = Stroke(width = sw)
                )
                // Right 2x4 micro checkerboard
                val cell = 3.2.dp.toPx()
                val ox = size.width - cell * 4f
                val oy = (size.height - cell * 2f) * 0.5f
                for (row in 0..1) {
                    for (col in 0..3) {
                        if ((row + col) and 1 == 0) {
                            drawRect(
                                color = if (col == 3) spotColor else lineColor,
                                topLeft = Offset(ox + col * cell, oy + row * cell),
                                size = Size(cell, cell)
                            )
                        }
                    }
                }
            }
        }

        MicroAccentKind.WAVE_TICKS -> {
            Canvas(modifier = modifier.size(width = 34.dp, height = 14.dp)) {
                val heights = floatArrayOf(0.35f, 0.72f, 1.0f, 0.55f, 0.85f, 0.42f, 0.92f, 0.5f)
                val barW = 2.dp.toPx()
                val gap = (size.width - barW * heights.size) / (heights.size - 1)
                heights.forEachIndexed { idx, frac ->
                    val h = size.height * frac
                    drawRect(
                        color = if (idx == 2 || idx == 6) spotColor else lineColor,
                        topLeft = Offset(idx * (barW + gap), size.height - h),
                        size = Size(barW, h)
                    )
                }
            }
        }

        MicroAccentKind.NONE -> Unit
    }
}

/**
 * Top-right compact fine-line micro-symbol cluster anchored to real discrete system state:
 * Wireframe Globe + Dot-Matrix Arrow + Vertical Rotated Status Strip.
 */
@Composable
fun OrbitStatusMicroCluster(
    status: OrbitHeaderStatus,
    accentKind: MicroAccentKind = MicroAccentKind.NONE,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (accentKind != MicroAccentKind.NONE) {
            PageSemanticMicroAccent(
                kind = accentKind,
                active = status.linkKind != LinkKind.OFFLINE
            )
        }
        WireframeGlobeMicroIcon(
            linkKind = status.linkKind,
            stale = status.isStale,
            size = 20.dp
        )
        DotMatrixArrowMicroIcon(
            active = status.linkKind != LinkKind.OFFLINE && !status.isStale,
            size = 18.dp
        )
        VerticalStatusStripBadge(
            label = status.stripLabel,
            tone = status.stripTone
        )
    }
}

// ---- 3. SegmentedMatrixBar (Pin 2 Killer Widget) ----

enum class MatrixCellState {
    UNLIT,
    NOMINAL,
    WARN,
    DANGER
}

/**
 * Pure threshold classifier for [SegmentedMatrixBar] columns (unit-tested on JVM).
 */
fun computeSegmentedMatrixCells(
    fraction: Float,
    columns: Int,
    warnFraction: Float = 0.75f,
    dangerFraction: Float = 0.90f
): List<MatrixCellState> {
    val safeCols = columns.coerceAtLeast(1)
    val clamped = fraction.coerceIn(0f, 1f)
    val litCols = (clamped * safeCols).roundToInt().coerceIn(0, safeCols)
    return List(safeCols) { col ->
        if (col >= litCols) {
            MatrixCellState.UNLIT
        } else {
            val colPos = (col + 0.5f) / safeCols
            when {
                colPos >= dangerFraction -> MatrixCellState.DANGER
                colPos >= warnFraction -> MatrixCellState.WARN
                else -> MatrixCellState.NOMINAL
            }
        }
    }
}

/**
 * Pin 2 LOSEVA.PRO 3-row × N-column square pixel segmented matrix progress bar.
 * Single Canvas draw pass — crisp 0px square LED pixels, threshold escalation, optional
 * 25/50/75% scale notches and amber peak-hold marker.
 */
@Composable
fun SegmentedMatrixBar(
    fraction: Float,
    columns: Int = 28,
    rows: Int = 3,
    activeColor: Color = Color.Unspecified,
    unlitColor: Color = Color.Unspecified,
    warnFraction: Float = 0.78f,
    warnColor: Color = Mc02Theme.palette.amber,
    dangerFraction: Float = 0.92f,
    dangerColor: Color = Mc02Theme.palette.danger,
    peakFraction: Float? = null,
    showQuarterNotches: Boolean = false,
    onOledSurface: Boolean = false,
    barHeight: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val resolvedActive = when {
        activeColor != Color.Unspecified -> activeColor
        onOledSurface -> Color.White
        p.isDark -> Color.White
        else -> p.ink
    }
    val resolvedUnlit = when {
        unlitColor != Color.Unspecified -> unlitColor
        onOledSurface -> Color(0xFF33363E)
        else -> p.matrixUnlit
    }
    val cells = remember(fraction, columns, warnFraction, dangerFraction) {
        computeSegmentedMatrixCells(fraction, columns, warnFraction, dangerFraction)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
    ) {
        val safeCols = cells.size.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val gapX = 1.8.dp.toPx()
        val gapY = 1.8.dp.toPx()
        val cellW = ((size.width - gapX * (safeCols - 1)) / safeCols).coerceAtLeast(1.5f)
        val cellH = ((size.height - gapY * (safeRows - 1)) / safeRows).coerceAtLeast(1.5f)
        val cellSize = Size(cellW, cellH)

        for (c in 0 until safeCols) {
            val fill = when (cells[c]) {
                MatrixCellState.UNLIT -> resolvedUnlit
                MatrixCellState.NOMINAL -> resolvedActive
                MatrixCellState.WARN -> warnColor
                MatrixCellState.DANGER -> dangerColor
            }
            val x = c * (cellW + gapX)
            for (r in 0 until safeRows) {
                drawRect(
                    color = fill,
                    topLeft = Offset(x, r * (cellH + gapY)),
                    size = cellSize
                )
            }
        }

        if (showQuarterNotches) {
            val notchColor = if (onOledSurface) Color(0xFF555B6A) else p.matrixStrong
            val nw = 1.dp.toPx()
            for (k in 1..3) {
                val nx = size.width * (k / 4f)
                drawLine(notchColor, Offset(nx, 0f), Offset(nx, size.height * 0.24f), nw)
                drawLine(notchColor, Offset(nx, size.height * 0.76f), Offset(nx, size.height), nw)
            }
        }

        if (peakFraction != null && peakFraction > 0.005f) {
            val px = (peakFraction.coerceIn(0f, 1f) * size.width).coerceIn(1f, size.width - 1f)
            drawLine(
                color = warnColor,
                start = Offset(px, 0f),
                end = Offset(px, size.height),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

// ---- 4. DitherBackdropBand (Cached 1-Bit Bayer 4x4 Ordered Dithering) ----

private val BAYER_4X4 = arrayOf(
    intArrayOf(0, 8, 2, 10),
    intArrayOf(12, 4, 14, 6),
    intArrayOf(3, 11, 1, 9),
    intArrayOf(15, 7, 13, 5)
)

/**
 * Pure deterministic 1-bit Bayer 4x4 ordered dithering cell evaluator (unit-tested on JVM).
 * Produces an organic left-light -> right-dark wave transition matching Pin 2 (LOSEVA.PRO).
 */
fun bayer4x4PixelLit(x: Int, y: Int, width: Int, height: Int, lightEdgeFraction: Float = 0.42f): Boolean {
    val safeW = width.coerceAtLeast(1).toFloat()
    val safeH = height.coerceAtLeast(1).toFloat()
    val nx = x / safeW
    val ny = y / safeH
    // Organic S-wave boundary matching Pin 2's diagonal cloud-like dither silhouette
    val wave = 0.10f * sin(ny * 2.0 * PI + 0.6).toFloat() +
        0.05f * sin(ny * 5.0 * PI - 0.4).toFloat()
    val boundary = (lightEdgeFraction + wave - ny * 0.08f).coerceIn(0.12f, 0.82f)
    val bandHalf = 0.16f
    val density = ((boundary + bandHalf - nx) / (2f * bandHalf)).coerceIn(0f, 1f)
    val threshold = (BAYER_4X4[y and 3][x and 3] + 0.5f) / 16f
    return density > threshold
}

/**
 * Zero-redraw cached 1-bit coarse pixel Bayer 4x4 dither backdrop (Pin 2 LOSEVA.PRO).
 * Rasterized once per theme into a tiny nearest-neighbor [ImageBitmap] (~16 KB), blitted in 1 draw call.
 */
@Composable
fun DitherBackdropBand(
    modifier: Modifier = Modifier,
    lightEdgeFraction: Float = 0.36f,
    gridCols: Int = 96,
    gridRows: Int = 36
) {
    val p = Mc02Theme.palette
    val lightArgb = p.ditherLight.toArgb()
    val darkArgb = p.ditherDark.toArgb()

    val ditherBitmap = remember(lightArgb, darkArgb, lightEdgeFraction, gridCols, gridRows) {
        val pixels = IntArray(gridCols * gridRows)
        for (y in 0 until gridRows) {
            val rowOff = y * gridCols
            for (x in 0 until gridCols) {
                pixels[rowOff + x] = if (bayer4x4PixelLit(x, y, gridCols, gridRows, lightEdgeFraction)) {
                    lightArgb
                } else {
                    darkArgb
                }
            }
        }
        val bmp = Bitmap.createBitmap(gridCols, gridRows, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, gridCols, 0, 0, gridCols, gridRows)
        bmp.asImageBitmap()
    }

    Canvas(modifier = modifier.clipToBounds()) {
        drawImage(
            image = ditherBitmap,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
            filterQuality = FilterQuality.None
        )
    }
}

// ---- 5. HardwareOledCard (Pin 2 22dp Pure-Black OLED Card) ----

/**
 * Pin 2 LOSEVA.PRO pure-black OLED rounded hardware telemetry card (`RoundedCornerShape(22.dp)`):
 * - Top: 5x7 LED [PixelDotHeading] + optional right status pill/dot
 * - Meta row: two-end aligned monospace readout (`LEFT` ... `RIGHT`)
 * - Body: [SegmentedMatrixBar] + concise prose + inverted pill action button
 */
@Composable
fun HardwareOledCard(
    dotTitle: String,
    modifier: Modifier = Modifier,
    leftMeta: String? = null,
    rightMeta: String? = null,
    accentColor: Color = Mc02Theme.palette.spot,
    badgeText: String? = null,
    badgeColor: Color? = null,
    showDitherBackdrop: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = Mc02Theme.palette
    val cardBg = p.oledCard
    val cardBorder = if (p.isDark) Color(0xFF282C36) else Color(0xFF0A0D14)
    val oledInk = Color(0xFFF5F7FA)
    val oledInk2 = Color(0xFF9CA6B8)

    Box(modifier = modifier.fillMaxWidth()) {
        if (showDitherBackdrop) {
            DitherBackdropBand(
                modifier = Modifier
                    .matchParentSize()
                    .clip(Mc02ShapeTokens.OledCardShape),
                lightEdgeFraction = 0.24f
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (showDitherBackdrop) Modifier.padding(10.dp) else Modifier)
                .clip(Mc02ShapeTokens.OledCardShape)
                .background(cardBg, Mc02ShapeTokens.OledCardShape)
                .border(1.dp, cardBorder, Mc02ShapeTokens.OledCardShape)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    PixelDotHeading(
                        text = dotTitle,
                        color = oledInk,
                        cell = 2.6.dp,
                        dotGap = 0.7.dp,
                        charGapCells = 2
                    )
                }
                if (!badgeText.isNullOrBlank()) {
                    val bFill = badgeColor ?: accentColor
                    StatusBlock(
                        text = badgeText,
                        fillColor = bFill,
                        textColor = if (bFill.luminance() < 0.42f) Color.White else p.spotInk,
                        showDot = false
                    )
                }
            }

            if (!leftMeta.isNullOrBlank() || !rightMeta.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = leftMeta.orEmpty(),
                        color = oledInk,
                        style = Mc02TextStyles.codeTag.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = rightMeta.orEmpty(),
                        color = oledInk2,
                        style = Mc02TextStyles.codeTag,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            content()
        }
    }
}

// ---- 6. ChamferStageContainer (Pin 1 45° Cut-Corner Architectural Stage) ----

/**
 * Pin 1 ORBIT TERMINAL 45° diagonal cut-corner stage with subtle background ghost watermark.
 */
@Composable
fun ChamferStageContainer(
    watermarkText: String,
    modifier: Modifier = Modifier,
    contentPadding: Dp = 14.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(Mc02ShapeTokens.ChamferStageShape)
            .background(p.stage, Mc02ShapeTokens.ChamferStageShape)
            .border(hairline, p.matrixLine, Mc02ShapeTokens.ChamferStageShape)
    ) {
        GhostWatermarkLayer(
            text = watermarkText,
            alignment = Alignment.BottomEnd,
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

// ---- 7. PillActionButton (Pin 2 High-Contrast Inverted Pill CTA) ----

/**
 * Pin 2 inverted pill CTA (`RoundedCornerShape(999.dp)`):
 * Default on OLED card: pure white fill + pure black bold monospace text.
 */
@Composable
fun PillActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillColor: Color = Color.White,
    textColor: Color = Color(0xFF050505),
    enabled: Boolean = true
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val bg = if (enabled) fillColor else p.surfaceRaised
    val fg = if (enabled) textColor else p.ink3

    Box(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(Mc02ShapeTokens.PillActionShape)
            .background(bg, Mc02ShapeTokens.PillActionShape)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.spot),
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    Mc02Haptics.tap(context, view, haptics)
                    onClick()
                }
            )
            .padding(horizontal = 18.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            color = fg,
            style = Mc02TextStyles.pillCta,
            maxLines = 1,
            softWrap = false
        )
    }
}
