package com.mc02.balance

import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.StandupMode
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.viewmodel.CalibrationStep
import com.mc02.balance.viewmodel.NavigationController
import com.mc02.balance.viewmodel.RlSubSheet
import com.mc02.balance.viewmodel.TelemetryDisplayThrottler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MenuNavigationAndTelemetryThrottleTest {

    @Test
    fun fiftyHzTelemetryNeverResetsOrClosesNavigationAndModals() {
        val nav = NavigationController(maxTabIndex = 5)
        val throttler = TelemetryDisplayThrottler(minDisplayIntervalMs = 125L, minPulseIntervalMs = 250L)

        // User enters Strategy -> Diagnostics sub-sheet, and also opens Calibration Wizard step 2
        nav.selectTab(4)
        nav.openRlSubSheet(RlSubSheet.DIAGNOSTICS)
        nav.openCalibrationWizard(CalibrationStep.IMU_SIGN_0X03)
        val snapshotBefore = nav.state.value

        var prevFrame: TelemetryFrame? = null
        var displayEmissions = 0
        var pulseEmissions = 0
        var forcedTransitions = 0

        // Simulate 500 continuous 50 Hz frames (10 seconds, 20 ms period) with changing pitch/roll/hips
        for (i in 0 until 500) {
            val nowMs = 10_000L + i * 20L
            val frame = TelemetryFrame(
                attitudeValid = true,
                seq = i and 0xFF,
                uptimeMs = nowMs,
                rlMode = 0,
                rlFault = 0,
                statusFlags = BridgeProtocol.TLM_STATUS_IMU_ONLINE or BridgeProtocol.TLM_STATUS_HIPS_ONLINE,
                pitchDeg = (i % 10) * 0.1f,
                rollDeg = (i % 7) * 0.05f,
                qHipRad = floatArrayOf(0.4f + i * 0.0001f, -0.2f, 0.4f, -0.2f)
            )
            val coarseChanged = throttler.hasCoarseGateTransition(prevFrame, frame)
            if (coarseChanged) forcedTransitions++
            if (throttler.shouldEmitDisplay(nowMs, force = coarseChanged)) displayEmissions++
            if (throttler.shouldEmitPulse(nowMs, force = coarseChanged)) pulseEmissions++
            prevFrame = frame

            // Verify navigation & modal visibility remain completely untouched on every single frame
            assertEquals(snapshotBefore, nav.state.value)
        }

        // Only the very first frame should trigger a coarse transition
        assertEquals(1, forcedTransitions)
        // Display updates must be throttled far below 500 Hz (~8 Hz => ~72-81 emissions in 10 s)
        assertTrue("Expected <= 85 display emissions, got $displayEmissions", displayEmissions <= 85)
        assertTrue("Expected >= 60 display emissions, got $displayEmissions", displayEmissions >= 60)
        // Heartbeat pulses must be throttled to ~4 Hz (~39-42 emissions in 10 s)
        assertTrue("Expected <= 45 pulse emissions, got $pulseEmissions", pulseEmissions <= 45)

        // Safety transition (e.g., rlFault or ARMED) must pass through with 0 ms latency
        val faultFrame = prevFrame!!.copy(rlFault = 4)
        assertTrue(throttler.hasCoarseGateTransition(prevFrame, faultFrame))
        assertTrue(throttler.shouldEmitDisplay(10_000L + 500 * 20L + 5L, force = true))

        // E-stop closes virtual pad / standup guide without kicking user off their tab or calibration wizard
        nav.setVirtualPadOpen(true)
        nav.setStandupGuideOpen(true)
        nav.onEmergencyStop()
        assertFalse(nav.state.value.virtualPadOpen)
        assertFalse(nav.state.value.standupGuideOpen)
        assertEquals(4, nav.state.value.currentTab)
        assertEquals(RlSubSheet.DIAGNOSTICS, nav.state.value.rlSubSheet)
        assertTrue(nav.state.value.calibrationWizardOpen)
        assertEquals(CalibrationStep.IMU_SIGN_0X03, nav.state.value.calibrationStep)
    }

    @Test
    fun profileLaunchGatesMatchSelectedP0ToP5WithoutLegacyP2Blocking() {
        val profiles = GroundSafeProfile.entries
        assertEquals(6, profiles.size)

        // Verify exact MC02-Infantry fd6bf504 kSafeProfiles specs
        assertEquals(0.0f, GroundSafeProfile.P0_DRY6.hipCapNm, 1e-4f)
        assertEquals(10.0f, GroundSafeProfile.P1_PROBE6.hipCapNm, 1e-4f)
        assertEquals(35, GroundSafeProfile.P1_PROBE6.torqueScalePct)
        assertEquals(12.5f, GroundSafeProfile.P2_STAND6_SAFE.hipCapNm, 1e-4f)
        assertEquals(3.0f, GroundSafeProfile.P2_STAND6_SAFE.wheelCapNm, 1e-4f)
        assertEquals(20.0f, GroundSafeProfile.P2_STAND6_SAFE.startTiltDeg, 1e-4f)
        assertEquals(0.940f, GroundSafeProfile.P2_STAND6_SAFE.startMinUpZ, 1e-4f)

        assertEquals(15.5f, GroundSafeProfile.P3_STAND8_STD.hipCapNm, 1e-4f)
        assertEquals(25.0f, GroundSafeProfile.P3_STAND8_STD.startTiltDeg, 1e-4f)
        assertEquals(0.906f, GroundSafeProfile.P3_STAND8_STD.startMinUpZ, 1e-4f)

        assertEquals(18.0f, GroundSafeProfile.P4_STAND8_FULL.hipCapNm, 1e-4f)
        assertEquals(30.0f, GroundSafeProfile.P4_STAND8_FULL.startTiltDeg, 1e-4f)
        assertEquals(0.866f, GroundSafeProfile.P4_STAND8_FULL.startMinUpZ, 1e-4f)

        assertEquals(StandupMode.LQR_HEADLESS, GroundSafeProfile.P5_LQR8_SAFE.standupMode)
        assertEquals(20.0f, GroundSafeProfile.P5_LQR8_SAFE.startTiltDeg, 1e-4f)
        assertEquals(40.0f, GroundSafeProfile.P5_LQR8_SAFE.runTiltDeg, 1e-4f)

        // up_z = 0.920 (~23.07 deg) must FAIL P2 (20 deg / 0.940) but PASS P3 (25 deg / 0.906) and P4 (30 deg / 0.866)
        assertFalse(BridgeProtocol.isTiltWithinProfile(0.920f, GroundSafeProfile.P2_STAND6_SAFE))
        assertTrue(BridgeProtocol.isTiltWithinProfile(0.920f, GroundSafeProfile.P3_STAND8_STD))
        assertTrue(BridgeProtocol.isTiltWithinProfile(0.920f, GroundSafeProfile.P4_STAND8_FULL))
        assertFalse(BridgeProtocol.isTiltWithinProfile(0.920f, GroundSafeProfile.P5_LQR8_SAFE))

        // Confirmed 0x18 override start tilt deg overrides legacy default
        assertTrue(BridgeProtocol.isTiltWithinProfile(0.920f, GroundSafeProfile.P2_STAND6_SAFE, overrideStartTiltDeg = 25.0f))
    }

    @Test
    fun hipComp0x1FQueryAndImuCal0x03MatchFd6bf504Contract() {
        val imuCmd = BridgeProtocol.encodeCalibrateImu(seq = 7)
        assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, imuCmd.size)
        assertEquals(BridgeProtocol.ACT_CALIBRATE_IMU, imuCmd[4].toInt() and 0xFF)
        assertEquals(0, imuCmd[5].toInt() and 0xFF)
        val imuCrc = ByteBuffer.wrap(imuCmd).order(ByteOrder.LITTLE_ENDIAN).getShort(26).toInt() and 0xFFFF
        assertEquals(BridgeProtocol.crc16Ccitt(imuCmd, 0, 26), imuCrc)

        val compQueryRf = BridgeProtocol.encodeQueryHipComp(seq = 9, hipIndex = 2)
        assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, compQueryRf.size)
        assertEquals(BridgeProtocol.ACT_SET_HIP_COMP, compQueryRf[4].toInt() and 0xFF)
        assertEquals(2, compQueryRf[5].toInt() and 0xFF)
        assertTrue((6..25).all { compQueryRf[it].toInt() == 0 })
        val compCrc = ByteBuffer.wrap(compQueryRf).order(ByteOrder.LITTLE_ENDIAN).getShort(26).toInt() and 0xFFFF
        assertEquals(BridgeProtocol.crc16Ccitt(compQueryRf, 0, 26), compCrc)

        val compMsg = BridgeProtocol.formatCommandAckMessage(
            cmdId = BridgeProtocol.ACT_SET_HIP_COMP,
            status = BridgeProtocol.ACK_OK,
            resultI16 = intArrayOf(180, 180, 320, 2800),
            detailU32 = 12L,
            reservedU32 = 2L
        )
        assertTrue(compMsg, compMsg.contains("RF") && compMsg.contains("180%") && compMsg.contains("3.20") && compMsg.contains("28.00"))
    }
}
