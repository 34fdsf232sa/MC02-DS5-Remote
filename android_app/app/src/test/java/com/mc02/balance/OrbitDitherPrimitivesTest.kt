package com.mc02.balance

import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.components.LinkKind
import com.mc02.balance.ui.components.MatrixCellState
import com.mc02.balance.ui.components.OrbitStripTone
import com.mc02.balance.ui.components.PIXEL_FONT_5X7
import com.mc02.balance.ui.components.bayer4x4PixelLit
import com.mc02.balance.ui.components.computeSegmentedMatrixCells
import com.mc02.balance.ui.components.deriveOrbitHeaderStatus
import com.mc02.balance.viewmodel.SafetyTopBarUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitDitherPrimitivesTest {

    @Test
    fun pixelFont5x7_coversFullUppercaseAlphabetDigitsAndSymbols() {
        val required = ('A'..'Z') + ('0'..'9') + listOf('-', '+', '.', ':', '/', '%', '#', '_', '!', ' ')
        for (ch in required) {
            val glyph = PIXEL_FONT_5X7[ch]
            assertTrue("Missing 5x7 glyph for '$ch'", glyph != null)
            assertEquals("Glyph '$ch' must have 7 rows", 7, glyph!!.size)
            for (row in glyph) {
                assertTrue("Glyph '$ch' row mask $row out of 5-bit bounds", row in 0..0b11111)
            }
        }
    }

    @Test
    fun bayer4x4Dither_producesAuthenticLeftDenseToRightSparseTransition() {
        val width = 96
        val height = 36
        var leftLit = 0
        var rightLit = 0
        for (y in 0 until height) {
            for (x in 0 until 20) {
                if (bayer4x4PixelLit(x, y, width, height, lightEdgeFraction = 0.42f)) leftLit++
            }
            for (x in (width - 20) until width) {
                if (bayer4x4PixelLit(x, y, width, height, lightEdgeFraction = 0.42f)) rightLit++
            }
        }
        assertTrue("Left edge should be densely lit ($leftLit)", leftLit > 500)
        assertTrue("Right edge should be dark ($rightLit)", rightLit < 20)
    }

    @Test
    fun segmentedMatrixCells_classifyNominalWarnDangerAndUnlitAccurately() {
        assertTrue(computeSegmentedMatrixCells(0f, columns = 24).all { it == MatrixCellState.UNLIT })

        val dwtQuarter = computeSegmentedMatrixCells(0.20f, columns = 20, warnFraction = 0.25f, dangerFraction = 0.60f)
        assertEquals(4, dwtQuarter.count { it == MatrixCellState.NOMINAL })
        assertEquals(16, dwtQuarter.count { it == MatrixCellState.UNLIT })

        val full = computeSegmentedMatrixCells(1.0f, columns = 20, warnFraction = 0.25f, dangerFraction = 0.60f)
        assertEquals(0, full.count { it == MatrixCellState.UNLIT })
        assertEquals(5, full.count { it == MatrixCellState.NOMINAL })
        assertEquals(7, full.count { it == MatrixCellState.WARN })
        assertEquals(8, full.count { it == MatrixCellState.DANGER })
    }

    @Test
    fun deriveOrbitHeaderStatus_mapsAllDiscreteStatesWithoutFloatTelemetry() {
        val offline = deriveOrbitHeaderStatus(SafetyTopBarUiState(linkConnected = false))
        assertEquals("NO LINK", offline.watermark)
        assertEquals("OFFLINE", offline.stripLabel)
        assertEquals(OrbitStripTone.OFFLINE, offline.stripTone)
        assertEquals(LinkKind.OFFLINE, offline.linkKind)

        val standby = deriveOrbitHeaderStatus(
            SafetyTopBarUiState(linkMode = LinkMode.WIFI_UDP, linkConnected = true, activeProfileCode = "P3")
        )
        assertEquals("STANDBY", standby.watermark)
        assertEquals("P3", standby.stripLabel)
        assertEquals(OrbitStripTone.MINT, standby.stripTone)

        val recording = deriveOrbitHeaderStatus(
            SafetyTopBarUiState(linkMode = LinkMode.WIFI_UDP, linkConnected = true, activeProfileCode = "P3"),
            isRecording = true
        )
        assertEquals("REC 153", recording.watermark)
        assertEquals("REC", recording.stripLabel)

        val rlRun = deriveOrbitHeaderStatus(
            SafetyTopBarUiState(
                linkMode = LinkMode.WIFI_UDP,
                linkConnected = true,
                isArmed = true,
                rlMode = 2,
                activeProfileCode = "P4"
            )
        )
        assertEquals("RL-RUN", rlRun.watermark)
        assertEquals("RL", rlRun.stripLabel)
        assertEquals(OrbitStripTone.MINT, rlRun.stripTone)

        val lqrRun = deriveOrbitHeaderStatus(
            SafetyTopBarUiState(
                linkMode = LinkMode.WIFI_UDP,
                linkConnected = true,
                isArmed = true,
                rlMode = 2,
                activeProfileCode = "P5"
            )
        )
        assertEquals("LQR 04", lqrRun.watermark)
        assertEquals("LQR", lqrRun.stripLabel)

        val fault = deriveOrbitHeaderStatus(
            SafetyTopBarUiState(
                linkMode = LinkMode.WIFI_UDP,
                linkConnected = true,
                rlMode = 3,
                rlFault = 4,
                activeStandupPhase = StandupPhase.FAULT
            )
        )
        assertEquals("E-STOP", fault.watermark)
        assertEquals("FAULT", fault.stripLabel)
        assertEquals(OrbitStripTone.DANGER, fault.stripTone)
    }
}
