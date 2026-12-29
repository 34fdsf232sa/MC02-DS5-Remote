package com.mc02.balance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Complete 5x7 LED dot-matrix bitmap glyph table (Pin 2 LOSEVA.PRO inspired).
 * Covers uppercase A-Z, 0-9, and instrumentation symbols.
 * Each row is a 5-bit mask (MSB = leftmost column, bit 4 .. bit 0).
 */
internal val PIXEL_FONT_5X7: Map<Char, IntArray> = mapOf(
    '0' to intArrayOf(0b01110, 0b10001, 0b10011, 0b10101, 0b11001, 0b10001, 0b01110),
    '1' to intArrayOf(0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
    '2' to intArrayOf(0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111),
    '3' to intArrayOf(0b11111, 0b00010, 0b00100, 0b00110, 0b00001, 0b10001, 0b01110),
    '4' to intArrayOf(0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010),
    '5' to intArrayOf(0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110),
    '6' to intArrayOf(0b00110, 0b01000, 0b10000, 0b11110, 0b10001, 0b10001, 0b01110),
    '7' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000),
    '8' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110),
    '9' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00010, 0b01100),
    'A' to intArrayOf(0b01110, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
    'B' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10001, 0b10001, 0b11110),
    'C' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10000, 0b10000, 0b10001, 0b01110),
    'D' to intArrayOf(0b11100, 0b10010, 0b10001, 0b10001, 0b10001, 0b10010, 0b11100),
    'E' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111),
    'F' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b10000),
    'G' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10111, 0b10001, 0b10001, 0b01111),
    'H' to intArrayOf(0b10001, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
    'I' to intArrayOf(0b01110, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
    'J' to intArrayOf(0b00111, 0b00010, 0b00010, 0b00010, 0b10010, 0b10010, 0b01100),
    'K' to intArrayOf(0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001),
    'L' to intArrayOf(0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b11111),
    'M' to intArrayOf(0b10001, 0b11011, 0b10101, 0b10101, 0b10001, 0b10001, 0b10001),
    'N' to intArrayOf(0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001, 0b10001),
    'O' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
    'P' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000),
    'Q' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10101, 0b10010, 0b01101),
    'R' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10100, 0b10010, 0b10001),
    'S' to intArrayOf(0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110),
    'T' to intArrayOf(0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100),
    'U' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
    'V' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01010, 0b00100),
    'W' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10101, 0b10101, 0b11011, 0b10001),
    'X' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b01010, 0b10001, 0b10001),
    'Y' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100, 0b00100),
    'Z' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b10000, 0b11111),
    '-' to intArrayOf(0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000),
    '+' to intArrayOf(0b00000, 0b00100, 0b00100, 0b11111, 0b00100, 0b00100, 0b00000),
    '.' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b01100, 0b01100),
    ':' to intArrayOf(0b00000, 0b01100, 0b01100, 0b00000, 0b01100, 0b01100, 0b00000),
    '/' to intArrayOf(0b00001, 0b00010, 0b00010, 0b00100, 0b01000, 0b01000, 0b10000),
    '%' to intArrayOf(0b11001, 0b11010, 0b00010, 0b00100, 0b01000, 0b01011, 0b10011),
    '#' to intArrayOf(0b01010, 0b01010, 0b11111, 0b01010, 0b11111, 0b01010, 0b01010),
    '_' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b11111),
    '!' to intArrayOf(0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00000, 0b00100),
    ' ' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000)
)

private val BLANK_GLYPH = intArrayOf(0, 0, 0, 0, 0, 0, 0)

/**
 * Pure Canvas 5x7 dot-matrix numeral & alphanumeric renderer (zero external font deps).
 */
@Composable
fun PixelNumeral(
    text: String,
    cell: Dp = 3.dp,
    color: Color,
    dotGap: Dp = 0.dp,
    charGapCells: Int = 1,
    modifier: Modifier = Modifier
) {
    val upper = text.uppercase()
    val count = upper.length.coerceAtLeast(1)
    val totalCols = count * 5 + (count - 1) * charGapCells
    val widthDp = cell * totalCols
    val heightDp = cell * 7

    Canvas(modifier = modifier.size(width = widthDp, height = heightDp)) {
        val cPx = cell.toPx()
        val gPx = dotGap.toPx().coerceAtMost(cPx * 0.48f)
        val dotW = (cPx - gPx).coerceAtLeast(1f)
        val dotSize = Size(dotW, dotW)

        var colOffset = 0
        for (i in upper.indices) {
            val rows = PIXEL_FONT_5X7[upper[i]] ?: BLANK_GLYPH
            for (r in 0 until 7) {
                val bits = rows[r]
                for (c in 0 until 5) {
                    if (((bits shr (4 - c)) and 1) != 0) {
                        drawRect(
                            color = color,
                            topLeft = Offset((colOffset + c) * cPx, r * cPx),
                            size = dotSize
                        )
                    }
                }
            }
            colOffset += 5 + charGapCells
        }
    }
}

/**
 * Pin 2 LOSEVA.PRO 5x7 LED dot-matrix heading (spaced crisp LED dots with optional subtle unlit matrix ghost).
 */
@Composable
fun PixelDotHeading(
    text: String,
    color: Color,
    cell: Dp = 3.dp,
    dotGap: Dp = 0.9.dp,
    charGapCells: Int = 2,
    modifier: Modifier = Modifier
) {
    PixelNumeral(
        text = text.uppercase(),
        cell = cell,
        color = color,
        dotGap = dotGap,
        charGapCells = charGapCells,
        modifier = modifier
    )
}

/**
 * Pin 1 signature `*` pixel beacon (5x5 dot-matrix asterisk).
 */
@Composable
fun PixelAsterisk(
    size: Dp = 15.dp,
    color: Color,
    modifier: Modifier = Modifier
) {
    val rows = remember {
        intArrayOf(
            0b10101,
            0b01110,
            0b11111,
            0b01110,
            0b10101
        )
    }
    Canvas(modifier = modifier.size(size)) {
        val cPx = this.size.minDimension / 5f
        val dot = Size(cPx, cPx)
        for (r in 0 until 5) {
            val bits = rows[r]
            for (c in 0 until 5) {
                if (((bits shr (4 - c)) and 1) != 0) {
                    drawRect(color = color, topLeft = Offset(c * cPx, r * cPx), size = dot)
                }
            }
        }
    }
}

/**
 * Pin 2 8-segment stepped radial pixel spinner.
 */
@Composable
fun PixelSpinner(
    active: Boolean,
    size: Dp = 18.dp,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        if (!active) {
            step = 0
            return@LaunchedEffect
        }
        while (isActive) {
            delay(90L)
            step = (step + 1) and 7
        }
    }

    val spokeCells = remember {
        arrayOf(
            2 to 0, 3 to 0, 4 to 2, 3 to 4,
            2 to 4, 1 to 4, 0 to 2, 1 to 0
        )
    }

    Canvas(modifier = modifier.size(size)) {
        val cPx = this.size.minDimension / 5f
        val dot = Size(cPx, cPx)
        for (i in 0 until 8) {
            val (cx, cy) = spokeCells[i]
            val dist = (i - step + 8) and 7
            val cellColor = when {
                !active -> trackColor
                dist == 0 -> color
                dist == 7 -> color.copy(alpha = 0.65f)
                dist == 6 -> color.copy(alpha = 0.35f)
                else -> trackColor
            }
            drawRect(color = cellColor, topLeft = Offset(cx * cPx, cy * cPx), size = dot)
        }
    }
}

/**
 * 3-column pixel right arrow replacing text "->" glyphs on action buttons.
 */
@Composable
fun PixelArrowRight(
    cell: Dp = 2.dp,
    color: Color,
    modifier: Modifier = Modifier
) {
    val rows = remember {
        intArrayOf(
            0b100,
            0b010,
            0b001,
            0b010,
            0b100
        )
    }
    Canvas(modifier = modifier.size(width = cell * 3, height = cell * 5)) {
        val cPx = cell.toPx()
        val dot = Size(cPx, cPx)
        for (r in 0 until 5) {
            val bits = rows[r]
            for (c in 0 until 3) {
                if (((bits shr (2 - c)) and 1) != 0) {
                    drawRect(color = color, topLeft = Offset(c * cPx, r * cPx), size = dot)
                }
            }
        }
    }
}
