package com.mc02.balance

import com.mc02.balance.keymap.AxisBinding
import com.mc02.balance.keymap.ConflictSeverity
import com.mc02.balance.keymap.Ds5Button
import com.mc02.balance.keymap.GamepadProfile
import com.mc02.balance.keymap.PhysicalAxisSource
import com.mc02.balance.keymap.RobotAction
import com.mc02.balance.keymap.RobotAxis
import com.mc02.balance.keymap.TeamKeymapPresets
import com.mc02.balance.keymap.crc16Ccitt
import com.mc02.balance.keymap.formatButtonMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadKeymapTest {

    @Test
    fun allFivePresetsAreValidAndHaveDistinctHashes() {
        val presets = TeamKeymapPresets.ALL
        assertEquals(5, presets.size)

        val hashes = mutableSetOf<Int>()
        for ((expectedId, preset) in presets.withIndex()) {
            assertEquals(expectedId, preset.presetId)
            assertTrue(preset.isBuiltIn)
            assertEquals(RobotAxis.COUNT, preset.axes.size)
            assertEquals(RobotAction.COUNT, preset.actionMasks.size)

            val errors = preset.detectConflicts().filter { it.severity == ConflictSeverity.ERROR }
            assertTrue("Preset ${preset.name} has ERROR conflicts: $errors", errors.isEmpty())

            val hash = preset.computeHash()
            assertTrue("Duplicate hash for preset ${preset.name}", hashes.add(hash))
        }
        assertEquals(5, hashes.size)
    }

    @Test
    fun wireFrameRoundTripAndYueluByteLayoutMatchPicoFirmware() {
        val yuelu = TeamKeymapPresets.YUELU_RM
        val wireUp = yuelu.toWireFrame(seq = 0x2A)
        assertEquals(64, wireUp.size)
        assertEquals(0xA5.toByte(), wireUp[0])
        assertEquals(0x5A.toByte(), wireUp[1])
        assertEquals(0x04.toByte(), wireUp[2])
        assertEquals(0x2A.toByte(), wireUp[3])
        assertEquals(1.toByte(), wireUp[4]) // DS5_KEYMAP_PRESET_YUELU_RM
        assertEquals(0x01.toByte(), wireUp[5]) // persistToFlash = true

        // Verify YUELU_RM axes byte layout:
        // VX: LY(2), inv=0, expo=20 (half=10 -> flags_expo=20), dz=5, scale=100
        assertEquals(2.toByte(), wireUp[6])
        assertEquals((10 shl 1).toByte(), wireUp[7])
        assertEquals(5.toByte(), wireUp[8])
        assertEquals(100.toByte(), wireUp[9])
        // WZ: LX(1), inv=0, expo=15 (half=7 -> flags_expo=14), dz=6, scale=90
        assertEquals(1.toByte(), wireUp[10])
        assertEquals((7 shl 1).toByte(), wireUp[11])
        assertEquals(6.toByte(), wireUp[12])
        assertEquals(90.toByte(), wireUp[13])
        // DZ: R2_MINUS_L2(7), inv=0, expo=0, dz=4, scale=100
        assertEquals(7.toByte(), wireUp[14])
        assertEquals(0.toByte(), wireUp[15])
        assertEquals(4.toByte(), wireUp[16])
        assertEquals(100.toByte(), wireUp[17])
        // GIMBAL_YAW: RX(3), inv=0, expo=10 (half=5 -> flags_expo=10), dz=4, scale=100
        assertEquals(3.toByte(), wireUp[18])
        assertEquals((5 shl 1).toByte(), wireUp[19])
        assertEquals(4.toByte(), wireUp[20])
        assertEquals(100.toByte(), wireUp[21])
        // GIMBAL_PITCH: RY(4), inv=1, expo=10 (half=5 -> flags_expo=(5<<1)|1=11), dz=4, scale=85
        assertEquals(4.toByte(), wireUp[22])
        assertEquals(((5 shl 1) or 1).toByte(), wireUp[23])
        assertEquals(4.toByte(), wireUp[24])
        assertEquals(85.toByte(), wireUp[25])
        // AUX_ROLL: NONE(0), 0, 0, 0
        assertEquals(0.toByte(), wireUp[26])
        assertEquals(0.toByte(), wireUp[27])
        assertEquals(0.toByte(), wireUp[28])
        assertEquals(0.toByte(), wireUp[29])

        // Verify actionMasks[0] = L1 (0x0010), actionMasks[1] = CREATE|OPTIONS (0xC000)
        assertEquals(0x10.toByte(), wireUp[30])
        assertEquals(0x00.toByte(), wireUp[31])
        assertEquals(0x00.toByte(), wireUp[32])
        assertEquals(0xC0.toByte(), wireUp[33])

        // Verify reserved[6] = 0
        for (i in 56..61) {
            assertEquals("Reserved byte $i must be 0", 0.toByte(), wireUp[i])
        }

        // Verify CRC-16/CCITT-FALSE
        val expectedCrc = crc16Ccitt(wireUp, 0, 62)
        val actualCrc = (wireUp[62].toInt() and 0xFF) or ((wireUp[63].toInt() and 0xFF) shl 8)
        assertEquals(expectedCrc, actualCrc)

        // Decode with existing presets list (should match YUELU_RM)
        val decodedMatched = GamepadProfile.fromWireFrame(wireUp, TeamKeymapPresets.ALL)
        assertNotNull(decodedMatched)
        assertEquals(yuelu.id, decodedMatched!!.id)
        assertEquals(yuelu.presetId, decodedMatched.presetId)

        // Decode standalone (no existing list)
        val decodedRaw = GamepadProfile.fromWireFrame(wireUp)
        assertNotNull(decodedRaw)
        assertEquals(PhysicalAxisSource.RY, decodedRaw!!.axes[RobotAxis.GIMBAL_PITCH.index].source)
        assertTrue(decodedRaw.axes[RobotAxis.GIMBAL_PITCH.index].invert)
        assertEquals(85, decodedRaw.axes[RobotAxis.GIMBAL_PITCH.index].scalePct)
        assertEquals(14, decodedRaw.axes[RobotAxis.WZ.index].expoPct) // 15% quantized to 2%-step 14% on wire

        // Corrupt CRC must fail
        val badCrc = wireUp.copyOf()
        badCrc[63] = (badCrc[63].toInt() xor 0xFF).toByte()
        assertNull(GamepadProfile.fromWireFrame(badCrc))
    }

    @Test
    fun presetsWithFlashFlagOffMatchPicoFirmwareDocumentedHashesAndCrcs() {
        val expectedHashes = listOf(0x15F3, 0x9918, 0xE54E, 0x8E6C, 0x01F8)
        val expectedDownCrcs = listOf(0xD623, 0x36DD, 0x4171, 0x1888, 0x8FC7)

        TeamKeymapPresets.ALL.forEachIndexed { idx, preset ->
            val firmwarePreset = preset.copy(persistToFlash = false, deadmanLatchMode = false)
            assertEquals(expectedHashes[idx], firmwarePreset.computeHash())

            val downFrame = firmwarePreset.encodeWireFrame(GamepadProfile.MSG_KEYMAP_CFG_DOWN, seq = 0)
            val downCrc = (downFrame[62].toInt() and 0xFF) or ((downFrame[63].toInt() and 0xFF) shl 8)
            assertEquals(expectedDownCrcs[idx], downCrc)

            val roundTripped = GamepadProfile.fromWireFrame(downFrame, TeamKeymapPresets.ALL)
            assertNotNull(roundTripped)
            assertEquals(preset.id, roundTripped!!.id)
            assertEquals(false, roundTripped.persistToFlash)
        }
    }

    @Test
    fun axisBindingEvaluateAppliesDeadzoneInvertExpoAndScaleClamp() {
        val unbound = AxisBinding(PhysicalAxisSource.NONE, invert = true, deadzonePct = 0, expoPct = 0, scalePct = 200)
        assertEquals(0f, unbound.evaluate(0.8f), 1e-6f)

        val linearDz = AxisBinding(PhysicalAxisSource.LX, invert = false, deadzonePct = 10, expoPct = 0, scalePct = 100)
        assertEquals(0f, linearDz.evaluate(0.10f), 1e-6f)
        assertEquals(0f, linearDz.evaluate(-0.05f), 1e-6f)
        assertEquals(0.5f, linearDz.evaluate(0.55f), 1e-5f)
        assertEquals(1.0f, linearDz.evaluate(1.5f), 1e-6f) // input clamped to 1.0

        val invertedExpoScaled = AxisBinding(
            source = PhysicalAxisSource.RY,
            invert = true,
            deadzonePct = 0,
            expoPct = 50,
            scalePct = 150
        )
        // x = 0.5 -> inverted y = -0.5 -> expo(0.5): 0.5*(-0.5) + 0.5*(-0.125) = -0.3125 -> *1.5 = -0.46875
        assertEquals(-0.46875f, invertedExpoScaled.evaluate(0.5f), 1e-5f)
        // x = 1.0 -> -1.5, x = -1.0 -> +1.5 (clamped to [-2, 2])
        assertEquals(-1.5f, invertedExpoScaled.evaluate(1.0f), 1e-5f)
        assertEquals(1.5f, invertedExpoScaled.evaluate(-1.0f), 1e-5f)

        val overMax = AxisBinding(PhysicalAxisSource.LY, invert = false, deadzonePct = 0, expoPct = 0, scalePct = 250)
        assertEquals(2.0f, overMax.evaluate(1.0f), 1e-6f)

        val curve = linearDz.sampleCurve(41)
        assertEquals(41, curve.size)
        assertEquals(-1f, curve.first().first, 1e-6f)
        assertEquals(1f, curve.last().first, 1e-6f)
        assertEquals(0f, curve[20].second, 1e-6f)
    }

    @Test
    fun detectConflictsReportsCriticalErrorsAndActionWarnings() {
        val base = TeamKeymapPresets.MC02_DEFAULT

        // Unbound deadman -> ERROR
        val unboundDeadman = base.copy(
            actionMasks = base.actionMasks.toMutableList().apply {
                this[RobotAction.DEADMAN_ENABLE.index] = 0
            }
        )
        assertTrue(unboundDeadman.detectConflicts().any { it.severity == ConflictSeverity.ERROR })

        // Deadman overlaps Estop -> ERROR
        val overlapDeadmanEstop = base.copy(
            actionMasks = base.actionMasks.toMutableList().apply {
                this[RobotAction.DEADMAN_ENABLE.index] = Ds5Button.L1.mask
                this[RobotAction.ESTOP_CUT.index] = Ds5Button.L1.mask or Ds5Button.OPTIONS.mask
            }
        )
        assertTrue(overlapDeadmanEstop.detectConflicts().any { it.severity == ConflictSeverity.ERROR })

        // Duplicate non-zero action binding + unbound VX -> WARN (no ERROR)
        val duplicateAndUnboundVx = base.copy(
            axes = base.axes.toMutableList().apply {
                this[RobotAxis.VX.index] = AxisBinding(PhysicalAxisSource.NONE, false, 0, 0, 0)
            },
            actionMasks = base.actionMasks.toMutableList().apply {
                this[RobotAction.JUMP_TRIGGER.index] = this[RobotAction.SPIN_TOGGLE.index]
            }
        )
        val conflicts = duplicateAndUnboundVx.detectConflicts()
        assertTrue(conflicts.none { it.severity == ConflictSeverity.ERROR })
        assertTrue(conflicts.count { it.severity == ConflictSeverity.WARN } >= 2)
    }

    @Test
    fun pureKotlinJsonRoundTripAndButtonMaskFormatting() {
        assertEquals("未绑定", formatButtonMask(0))
        assertEquals("L1", formatButtonMask(Ds5Button.L1.mask))
        assertEquals("Share + Menu", formatButtonMask(Ds5Button.CREATE.mask or Ds5Button.OPTIONS.mask))

        val custom = TeamKeymapPresets.SCUT_FPS.copy(
            id = "custom_special_01",
            name = "华南虎 \"极限\\测试\"\n换行\t制表符 🎮",
            presetId = GamepadProfile.PRESET_CUSTOM,
            teamTag = "TEST\\TAG",
            description = "包含中文、引号\"abc\"、反斜杠\\与特殊符号 <>&",
            isBuiltIn = false,
            persistToFlash = false,
            deadmanLatchMode = true
        )

        val json = GamepadProfile.toJson(custom)
        val parsed = GamepadProfile.fromJson(json)
        assertEquals(custom, parsed)
        assertEquals(custom.computeHash(), parsed.computeHash())
    }
}
