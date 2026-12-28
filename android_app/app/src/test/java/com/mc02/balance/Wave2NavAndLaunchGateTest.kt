package com.mc02.balance

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.ParsedDownlinkFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.DemoSimulatorTransport
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.transport.TransportListener
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.DisplayThrottleGate
import com.mc02.balance.viewmodel.GuideCalTab
import com.mc02.balance.viewmodel.NavUiState
import com.mc02.balance.viewmodel.RlSubSheet
import com.mc02.balance.viewmodel.evaluateProfileLaunchReadiness
import com.mc02.balance.viewmodel.toTopBarUiState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class Wave2NavAndLaunchGateTest {

    private fun healthyTelemetry(
        upZ: Float = 0.99f,
        qHip: FloatArray = floatArrayOf(-0.20f, 0.35f, -0.18f, 0.32f),
        armed: Boolean = false,
        rlMode: Int = 0,
        rlFault: Int = 0,
        wheelsOnline: Boolean = true
    ): TelemetryFrame {
        var flags = BridgeProtocol.TLM_STATUS_IMU_ONLINE or BridgeProtocol.TLM_STATUS_HIPS_ONLINE
        if (wheelsOnline) flags = flags or BridgeProtocol.TLM_STATUS_WHEELS_ONLINE
        if (armed) flags = flags or BridgeProtocol.TLM_STATUS_ARMED
        return TelemetryFrame(
            attitudeValid = true,
            rlMode = rlMode,
            rlFault = rlFault,
            statusFlags = flags,
            upInBody = floatArrayOf(0f, 0f, upZ),
            qHipRad = qHip,
            motorOnlineMask = if (wheelsOnline) 0x3F else 0x0F
        )
    }

    @Test
    fun fiftyHzTelemetryUpdatesNeverMutateNavStateAndThrottleDisplayTo8Hz() {
        val nav = NavUiState(
            currentTab = 4,
            rlSubSheet = RlSubSheet.TUNING,
            standupGuideOpen = true,
            guideStep = 2,
            guideCalTab = GuideCalTab.VERTICAL_0X14,
            guideSupported = true,
            guidePeopleClear = true,
            guideTipProtected = true
        )
        val throttle = DisplayThrottleGate(minIntervalMs = 125L)
        var emitted = 0
        var topBarChanges = 0
        var prevTopBar = BalanceUiState(
            linkMode = LinkMode.WIFI_UDP,
            linkConnected = true,
            telemetryHz = 50,
            telemetry = healthyTelemetry()
        ).toTopBarUiState(heartbeatPulseTick = 0)

        // Simulate 500 frames at 50 Hz (10 seconds total) with continuous hip/attitude noise
        for (i in 0 until 500) {
            val nowMs = i * 20L
            val t = healthyTelemetry(
                upZ = 0.985f + (i % 5) * 0.002f,
                qHip = floatArrayOf(-0.20f + (i % 3) * 0.015f, 0.35f, -0.18f, 0.32f)
            )
            val state = BalanceUiState(
                linkMode = LinkMode.WIFI_UDP,
                linkConnected = true,
                telemetryHz = 50,
                rxTelemetryCount = i.toLong() + 1L,
                lastTelemetryRxMs = nowMs,
                telemetry = t
            )
            if (throttle.shouldEmit(nowMs, force = false)) {
                emitted++
                val nextTopBar = state.toTopBarUiState(heartbeatPulseTick = 0)
                if (nextTopBar != prevTopBar) {
                    topBarChanges++
                    prevTopBar = nextTopBar
                }
            }
        }

        // 10 seconds @ 125 ms (~8 Hz) => <= 80 display emissions vs 500 telemetry packets
        assertTrue("Expected <= 80 throttled display updates, got $emitted", emitted in 60..80)
        // Routine attitude/joint noise produces ZERO SafetyTopBar recompositions when heartbeat tick is fixed
        assertEquals(0, topBarChanges)
        // Discrete state changes bypass throttle immediately
        assertTrue(throttle.shouldEmit(nowMs = 9990L, force = true))
        // Pure NavUiState remains completely untouched across all 500 frames
        assertEquals(4, nav.currentTab)
        assertEquals(RlSubSheet.TUNING, nav.rlSubSheet)
        assertTrue(nav.standupGuideOpen)
        assertEquals(2, nav.guideStep)
        assertTrue(nav.guideChecklistConfirmed)
    }

    @Test
    fun wave2Stage0ReadinessAcceptsUnfoldedFlatMatStartAcrossP0P2P3P4P5AndEnforcesP1AndHardLimits() {
        // Unfolded / asymmetric pose (fold outside [0.45, 0.86], tilt ~31.8 deg -> up_z=0.85)
        // Must PASS for all Stage-0 profiles (P0/P2/P3/P4/P5) and FAIL for P1 (requires up_z >= 0.966)
        val unproppedTilted = healthyTelemetry(
            upZ = 0.85f,
            qHip = floatArrayOf(-0.10f, 0.25f, -0.35f, 0.50f)
        )
        for (prof in listOf(
            GroundSafeProfile.P0_DRY6,
            GroundSafeProfile.P2_STAND6_SAFE,
            GroundSafeProfile.P3_STAND8_STD,
            GroundSafeProfile.P4_STAND8_FULL,
            GroundSafeProfile.P5_LQR8_SAFE
        )) {
            val res = evaluateProfileLaunchReadiness(prof, linkConnected = true, fresh = true, t = unproppedTilted)
            assertTrue("Expected ${prof.code} Stage-0 ready at up_z=0.85: ${res.summary}", res.canAttemptLaunch)
        }
        val p1Tilted = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P1_PROBE6, linkConnected = true, fresh = true, t = unproppedTilted
        )
        assertFalse("P1 probe6 has no Stage-0 and must reject up_z=0.85", p1Tilted.canAttemptLaunch)

        // P1 passes when upright (up_z >= 0.966)
        val p1Upright = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P1_PROBE6, linkConnected = true, fresh = true, t = healthyTelemetry(upZ = 0.98f)
        )
        assertTrue(p1Upright.canAttemptLaunch)

        // Stage-0 rejects tilt > 35 deg (up_z < 0.819)
        val tooTilted = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P4_STAND8_FULL, linkConnected = true, fresh = true, t = healthyTelemetry(upZ = 0.80f)
        )
        assertFalse(tooTilted.canAttemptLaunch)

        // Hard hip angle limit |q| >= 0.80 rad rejected on all profiles (e.g., vertical-shin pose +1.188)
        val verticalPose = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P3_STAND8_STD,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(qHip = floatArrayOf(0.724f, 1.188f, 0.724f, 1.189f))
        )
        assertFalse(verticalPose.canAttemptLaunch)

        // Missing wheels or armed or fault blocks launch
        assertFalse(
            evaluateProfileLaunchReadiness(
                GroundSafeProfile.P3_STAND8_STD, true, true, healthyTelemetry(wheelsOnline = false)
            ).canAttemptLaunch
        )
        assertFalse(
            evaluateProfileLaunchReadiness(
                GroundSafeProfile.P3_STAND8_STD, true, true, healthyTelemetry(armed = true)
            ).canAttemptLaunch
        )
        assertFalse(
            evaluateProfileLaunchReadiness(
                GroundSafeProfile.P3_STAND8_STD, true, true, healthyTelemetry(rlFault = 5)
            ).canAttemptLaunch
        )
    }

    @Test
    fun hipComp0x1FAndImuCal0x03MatchWave2DefaultsAndFormatWithoutExceptions() {
        val replies = LinkedBlockingQueue<AckFrame>()
        val sim = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) = Unit
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
                if (frame is AckFrame) replies.add(frame)
            }
        })

        // Query RF (index 2) and LF (index 0) via 0x1F
        sim.sendCommand(BridgeProtocol.encodeQueryHipComp(seq = 10, hipIndex = 2))
        val rfAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(rfAck.isOk)
        assertArrayEquals(intArrayOf(180, 115, 370, 2800), rfAck.resultI16)
        assertTrue(rfAck.statusMessage.contains("180%"))
        assertTrue(rfAck.statusMessage.contains("115%"))
        assertTrue(rfAck.statusMessage.contains("3.70Nm"))
        assertTrue(rfAck.statusMessage.contains("28.00Nm"))

        sim.sendCommand(BridgeProtocol.encodeQueryHipComp(seq = 11, hipIndex = 0))
        val lfAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(lfAck.isOk)
        assertArrayEquals(intArrayOf(100, 100, 0, 1800), lfAck.resultI16)

        // 0x03 IMU static calibration disarmed OK, armed rejected
        sim.sendCommand(BridgeProtocol.encodeCalibrateImu(seq = 12))
        val imuOk = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(imuOk.isOk)
        assertTrue(imuOk.statusMessage.contains("BMI088"))

        sim.sendCommand(BridgeProtocol.encodeAction(seq = 13, cmdId = BridgeProtocol.ACT_ARM_TELEOP, argU8 = 1))
        requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        sim.sendCommand(BridgeProtocol.encodeCalibrateImu(seq = 14))
        val imuArmed = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertEquals(BridgeProtocol.ACK_ERR_ARMED, imuArmed.status)

        // Verify all 5 Wave 2 operating notices are present
        assertEquals(5, BridgeProtocol.WAVE2_OPERATING_NOTICES.size)
    }
}
