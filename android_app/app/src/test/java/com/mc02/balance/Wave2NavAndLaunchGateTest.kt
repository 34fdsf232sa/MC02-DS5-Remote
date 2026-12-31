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
import com.mc02.balance.viewmodel.Ds5LinkDropDetector
import com.mc02.balance.viewmodel.GuideCalTab
import com.mc02.balance.viewmodel.LiveProfileLimits
import com.mc02.balance.viewmodel.NavUiState
import com.mc02.balance.viewmodel.PreCrouchConfigState
import com.mc02.balance.viewmodel.RlSubSheet
import com.mc02.balance.viewmodel.Stage0PoseClass
import com.mc02.balance.viewmodel.TeleopArmAckAction
import com.mc02.balance.viewmodel.TeleopEnterTxnState
import com.mc02.balance.viewmodel.WheelTuneConfigState
import com.mc02.balance.viewmodel.classifyStage0Pose
import com.mc02.balance.viewmodel.detectHipPowerCycleWrap
import com.mc02.balance.viewmodel.evaluateProfileLaunchReadiness
import com.mc02.balance.viewmodel.evaluateTeleopOneTapReadiness
import com.mc02.balance.viewmodel.previewManualHipTurnAdjust
import com.mc02.balance.viewmodel.startAckOutcome
import com.mc02.balance.viewmodel.toTopBarUiState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class Wave2NavAndLaunchGateTest {

    private fun healthyTelemetry(
        upZ: Float = 0.99f,
        qHip: FloatArray = floatArrayOf(-0.20f, 0.35f, -0.18f, 0.32f),
        pHipRaw: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
        gyroRadS: FloatArray = floatArrayOf(0f, 0f, 0f),
        armed: Boolean = false,
        rlMode: Int = 0,
        rlFault: Int = 0,
        wheelsOnline: Boolean = true,
        motorOnlineMask: Int? = null
    ): TelemetryFrame {
        var flags = BridgeProtocol.TLM_STATUS_IMU_ONLINE or BridgeProtocol.TLM_STATUS_HIPS_ONLINE
        if (wheelsOnline) flags = flags or BridgeProtocol.TLM_STATUS_WHEELS_ONLINE
        if (armed) flags = flags or BridgeProtocol.TLM_STATUS_ARMED
        val resolvedMask = motorOnlineMask ?: if (wheelsOnline) 0x3F else 0x0F
        return TelemetryFrame(
            attitudeValid = true,
            rlMode = rlMode,
            rlFault = rlFault,
            statusFlags = flags,
            upInBody = floatArrayOf(0f, 0f, upZ),
            gyroRadS = gyroRadS,
            qHipRad = qHip,
            pHipRawRad = pHipRaw,
            motorOnlineMask = resolvedMask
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

        // Run 1 hardware-proven flat-floor pose ([-0.367, +0.812, -0.269, +0.914], no rear prop)
        // and vertical-shin pose ([+0.724, +1.188, +0.724, +1.189]) MUST PASS Stage-0 profiles (|q|<1.30, pair>-1.28)
        val run1FlatFloor = healthyTelemetry(
            upZ = 0.998f,
            qHip = floatArrayOf(-0.367f, 0.812f, -0.269f, 0.914f)
        )
        val run1Ready = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P3_STAND8_STD, linkConnected = true, fresh = true, t = run1FlatFloor
        )
        assertTrue("Run 1 flat-floor pose must pass Stage-0: ${run1Ready.summary}", run1Ready.canAttemptLaunch)
        assertEquals(Stage0PoseClass.FLAT_STAGE0_READY, run1Ready.poseEval.poseClass)

        val verticalShin = healthyTelemetry(
            upZ = 0.998f,
            qHip = floatArrayOf(0.724f, 1.188f, 0.724f, 1.189f)
        )
        val vertReady = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P2_STAND6_SAFE, linkConnected = true, fresh = true, t = verticalShin
        )
        assertTrue("Vertical-shin pose must pass Stage-0 flat-floor gate: ${vertReady.summary}", vertReady.canAttemptLaunch)
        assertEquals(Stage0PoseClass.FLAT_STAGE0_READY, vertReady.poseEval.poseClass)

        // P1 (Stage-0 OFF) or Stage-0 explicitly disabled via 0x1A MUST reject Run 1 flat-floor pose (|q| >= 0.80)
        val p1Run1 = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P1_PROBE6, linkConnected = true, fresh = true, t = run1FlatFloor
        )
        assertFalse("P1 must enforce strict |q|<0.80", p1Run1.canAttemptLaunch)
        assertEquals(Stage0PoseClass.OUT_OF_BOUNDS, p1Run1.poseEval.poseClass)

        val p2DisabledRun1 = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P2_STAND6_SAFE,
            linkConnected = true,
            fresh = true,
            t = run1FlatFloor,
            stage0EnabledOverride = false
        )
        assertFalse("Stage-0 explicitly disabled via 0x1A must enforce strict |q|<0.80", p2DisabledRun1.canAttemptLaunch)
        assertEquals(Stage0PoseClass.OUT_OF_BOUNDS, p2DisabledRun1.poseEval.poseClass)

        // Stage-0 hard limits: |q| >= 1.30 or pair_diff <= -1.28 MUST be rejected with exact axis reported
        val over130 = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P3_STAND8_STD,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(qHip = floatArrayOf(0.10f, 1.31f, 0.10f, 0.50f))
        )
        assertFalse(over130.canAttemptLaunch)
        assertEquals(Stage0PoseClass.OUT_OF_BOUNDS, over130.poseEval.poseClass)
        assertTrue(over130.poseEval.detail.contains("LR"))

        val overPair128 = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P3_STAND8_STD,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(qHip = floatArrayOf(-0.20f, 1.10f, -0.20f, 0.50f))
        )
        assertFalse("pair_diff=-1.30 <= -1.28 must fail Stage-0", overPair128.canAttemptLaunch)
        assertEquals(Stage0PoseClass.OUT_OF_BOUNDS, overPair128.poseEval.poseClass)
        assertTrue(overPair128.poseEval.detail.contains("左髋差"))

        // State 1: Symmetric launch crouch skips Stage-0 directly into RL
        val crouched = classifyStage0Pose(
            GroundSafeProfile.P2_STAND6_SAFE,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(upZ = 0.995f, qHip = floatArrayOf(-0.35f, 0.50f, -0.35f, 0.50f))
        )
        assertEquals(Stage0PoseClass.CROUCH_DIRECT_RL, crouched.poseClass)
        assertTrue(crouched.headline.contains("跳过 Stage-0"))

        // Missing wheels or armed or non-5 / active-mode fault blocks launch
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
                GroundSafeProfile.P3_STAND8_STD, true, true, healthyTelemetry(rlFault = 4)
            ).canAttemptLaunch
        )
        assertFalse(
            evaluateProfileLaunchReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true, healthyTelemetry(rlMode = 3, rlFault = 5)
            ).canAttemptLaunch
        )
        // Historical latched fault==5 while disarmed & mode==0 with all live poses/nodes green MUST NOT block launch
        val histCleared = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P4_STAND8_FULL,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(
                upZ = 0.998f,
                qHip = floatArrayOf(0.225f, 1.174f, 0.219f, 1.156f),
                rlMode = 0,
                rlFault = BridgeProtocol.RL_FAULT_HIP_LIMIT
            )
        )
        assertTrue("Disarmed mode==0 historical fault==5 with green pose must not block launch", histCleared.canAttemptLaunch)
        assertTrue(histCleared.historicalHipLimitCleared)
        assertEquals(BridgeProtocol.RL_FAULT_HIP_LIMIT, histCleared.historicalFaultClearedCode)
        assertTrue(histCleared.items.any { it.detail.contains("上次锁存故障: 超限 (已修正，可直接起立/进遥控)") })

        // Historical fault==5 STILL blocks if live hip is still out of bounds (e.g. before 0x07 recovery)
        val stillOverLimit = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P4_STAND8_FULL,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(
                upZ = 0.998f,
                qHip = floatArrayOf(0.225f, 1.174f, 0.219f, 1.854f),
                rlMode = 0,
                rlFault = BridgeProtocol.RL_FAULT_HIP_LIMIT
            )
        )
        assertFalse(stillOverLimit.canAttemptLaunch)
        assertFalse(stillOverLimit.historicalHipLimitCleared)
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

        // Query RF (index 2) and LF (index 0) via 0x1F (Run 18+ defaults: RF={180,130,240,3000})
        sim.sendCommand(BridgeProtocol.encodeQueryHipComp(seq = 10, hipIndex = 2))
        val rfAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(rfAck.isOk)
        assertArrayEquals(intArrayOf(180, 130, 240, 3000), rfAck.resultI16)
        assertEquals(2L, rfAck.reservedU32)
        assertTrue(rfAck.statusMessage.contains("180%"))
        assertTrue(rfAck.statusMessage.contains("130%"))
        assertTrue(rfAck.statusMessage.contains("2.40Nm"))
        assertTrue(rfAck.statusMessage.contains("30.00Nm"))

        sim.sendCommand(BridgeProtocol.encodeQueryHipComp(seq = 11, hipIndex = 0))
        val lfAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(lfAck.isOk)
        assertArrayEquals(intArrayOf(100, 100, 0, 1800), lfAck.resultI16)
        assertEquals(0L, lfAck.reservedU32)

        // Disarmed 0x1F write updates RF and enforces UI hard cap <= 3000 cNm
        sim.sendCommand(
            BridgeProtocol.encodeSetHipComp(
                seq = 15, hipIndex = 2, kpScalePct = 185, ffScalePct = 135, coulombCNm = 250, maxTauCNm = 2900
            )
        )
        val rfWrite = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(rfWrite.isOk)
        assertArrayEquals(intArrayOf(185, 135, 250, 2900), rfWrite.resultI16)
        assertEquals(2L, rfWrite.reservedU32)

        var threwOverCap = false
        try {
            BridgeProtocol.encodeSetHipComp(seq = 16, hipIndex = 2, kpScalePct = 180, ffScalePct = 130, coulombCNm = 240, maxTauCNm = 3100)
        } catch (_: IllegalArgumentException) {
            threwOverCap = true
        }
        assertTrue("UI must hard-cap 0x1F max_tau_cNm <= 3000", threwOverCap)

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

        // 0x1F query still works while armed, write is rejected with ACK_ERR_ARMED
        sim.sendCommand(BridgeProtocol.encodeQueryHipComp(seq = 17, hipIndex = 2))
        val rfQueryArmed = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(rfQueryArmed.isOk)
        sim.sendCommand(BridgeProtocol.encodeSetHipComp(seq = 18, hipIndex = 2, kpScalePct = 180, ffScalePct = 130, coulombCNm = 240, maxTauCNm = 3000))
        val rfWriteArmed = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertEquals(BridgeProtocol.ACK_ERR_ARMED, rfWriteArmed.status)

        // Verify all 6 operating notices include >=2s Mahony bias + 40/50 deg + >=23.0 V + DS5 low-battery / 0.8s BT drop
        assertEquals(6, BridgeProtocol.WAVE2_OPERATING_NOTICES.size)
        val noticeJoined = BridgeProtocol.WAVE2_OPERATING_NOTICES.joinToString("\n") { "${it.first}: ${it.second}" }
        assertTrue(noticeJoined.contains("1.30"))
        assertTrue(noticeJoined.contains("-1.28"))
        assertTrue(noticeJoined.contains("23.0 V"))
        assertTrue(noticeJoined.contains("≥2 秒"))
        assertTrue(noticeJoined.contains("40°/50°"))
        assertTrue(noticeJoined.contains("DS5_BT_DROPPED"))
    }

    @Test
    fun preCrouch0x1AProtocolAndSimulatorEnforceContractAndFallback() {
        val replies = LinkedBlockingQueue<AckFrame>()
        val sim = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) = Unit
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
                if (frame is AckFrame) replies.add(frame)
            }
        })

        // 0x1A op=0 query returns Run 18+ defaults [1200, 1400, 45, 3000] and enabled=1 on P4
        val qFrame = BridgeProtocol.encodePreCrouchCfg(seq = 30, op = BridgeProtocol.PRECROUCH_OP_QUERY)
        assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, qFrame.size)
        assertEquals(BridgeProtocol.ACT_SET_PRECROUCH_CFG, qFrame[4].toInt() and 0xFF)
        assertEquals(0, qFrame[5].toInt() and 0xFF)
        assertTrue((6..25).all { qFrame[it].toInt() == 0 })
        sim.sendCommand(qFrame)
        val qAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(qAck.isOk)
        assertArrayEquals(intArrayOf(1200, 1400, 45, 3000), qAck.resultI16)
        assertEquals(1L, qAck.reservedU32)

        // 0x1A op=1 disable turns Stage-0 off and bumps config_version
        sim.sendCommand(BridgeProtocol.encodePreCrouchCfg(seq = 31, op = BridgeProtocol.PRECROUCH_OP_DISABLE))
        val disAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(disAck.isOk)
        assertEquals(0L, disAck.reservedU32)
        assertTrue(disAck.detailU32 > qAck.detailU32)

        // 0x1A op=2 enable with custom params
        sim.sendCommand(
            BridgeProtocol.encodePreCrouchCfg(
                seq = 32,
                op = BridgeProtocol.PRECROUCH_OP_ENABLE,
                rampMs = 1300,
                maxTauCNm = 1500,
                ffScalePct = 50,
                timeoutMs = 3200
            )
        )
        val enAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(enAck.isOk)
        assertArrayEquals(intArrayOf(1300, 1500, 50, 3200), enAck.resultI16)
        assertEquals(1L, enAck.reservedU32)
        assertTrue(enAck.statusMessage.contains("15.0Nm"))

        // Armed rejection on op=1 / op=2
        sim.sendCommand(BridgeProtocol.encodeAction(seq = 33, cmdId = BridgeProtocol.ACT_ARM_TELEOP, argU8 = 1))
        requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        sim.sendCommand(BridgeProtocol.encodePreCrouchCfg(seq = 34, op = BridgeProtocol.PRECROUCH_OP_DISABLE))
        val armedAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertEquals(BridgeProtocol.ACK_ERR_ARMED, armedAck.status)

        // Unsupported fallback formatting matches exact operator copy
        val fallbackMsg = BridgeProtocol.formatCommandAckMessage(
            cmdId = BridgeProtocol.ACT_SET_PRECROUCH_CFG,
            status = BridgeProtocol.ACK_ERR_UNSUPPORTED
        )
        assertEquals(BridgeProtocol.PRECROUCH_UNSUPPORTED_FALLBACK, fallbackMsg)
        assertTrue(PreCrouchConfigState(supported = false).isEffectiveEnabled(GroundSafeProfile.P4_STAND8_FULL))
        assertFalse(PreCrouchConfigState(supported = false).isEffectiveEnabled(GroundSafeProfile.P1_PROBE6))
    }

    @Test
    fun activeProfile0x18QueryLiveLimitsAnd0x1BWheelTuneEnforceRun18And19AContracts() {
        val replies = LinkedBlockingQueue<AckFrame>()
        val sim = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) = Unit
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
                if (frame is AckFrame) replies.add(frame)
            }
        })

        // 0x18 arg_u8=0xFF non-mutating active profile query returns P4 (40/50 deg = 4000/5000 cdeg)
        sim.sendCommand(BridgeProtocol.encodeQueryActiveSafeProfile(seq = 40))
        val p4Ack = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(p4Ack.isOk)
        assertEquals(4, p4Ack.resultI16[0])
        assertEquals(1800, p4Ack.resultI16[2])
        assertEquals(416, p4Ack.resultI16[3])
        assertEquals(4000L, p4Ack.reservedU32 and 0xFFFFL)
        assertEquals(5000L, (p4Ack.reservedU32 ushr 16) and 0xFFFFL)

        // Live 0x18 ACK overrides compiled fallback limits automatically (zero-rebuild adaptation)
        val hypotheticalLive = LiveProfileLimits.from0x18Ack(
            profileIdx = 1,
            standupModeId = 0,
            hipCNm = 1100,
            wheelCNm = 200,
            packedTiltReserved = 2500L or (3500L shl 16), // 25 deg start (up_z ~0.906) instead of P1 compiled 15 deg
            configVersion = 9L
        )
        val p1Tilted20Deg = healthyTelemetry(upZ = 0.940f) // ~19.95 deg: fails compiled P1 (15 deg), passes live 25 deg
        assertFalse(evaluateProfileLaunchReadiness(GroundSafeProfile.P1_PROBE6, true, true, p1Tilted20Deg).canAttemptLaunch)
        val adapted = evaluateProfileLaunchReadiness(
            GroundSafeProfile.P1_PROBE6, true, true, p1Tilted20Deg, liveLimits = hypotheticalLive
        )
        assertTrue("Live 0x18 tilt cap must override hardcoded fallback", adapted.canAttemptLaunch)
        assertTrue(adapted.effectiveLimits.syncedFromFirmware)

        // 0x1B op=0 query returns v4.1 verified defaults [0, 100, 100, 0]
        sim.sendCommand(BridgeProtocol.encodeWheelTuneCfg(seq = 41, op = BridgeProtocol.WHEEL_TUNE_OP_QUERY))
        val wtQuery = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(wtQuery.isOk)
        assertArrayEquals(intArrayOf(0, 100, 100, 0), wtQuery.resultI16)
        assertEquals(0L, wtQuery.reservedU32)

        // 0x1B op=2 apply with unchanged sentinels (-1, -32768)
        sim.sendCommand(
            BridgeProtocol.encodeWheelTuneCfg(
                seq = 42,
                op = BridgeProtocol.WHEEL_TUNE_OP_APPLY,
                wheelGainPct = BridgeProtocol.WHEEL_TUNE_GAIN_UNCHANGED,
                dqwObsScalePct = 85,
                firAlphaPct = BridgeProtocol.WHEEL_TUNE_FIR_UNCHANGED,
                pitchBiasCdeg = BridgeProtocol.WHEEL_TUNE_PITCH_UNCHANGED
            )
        )
        val wtApply = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(wtApply.isOk)
        assertArrayEquals(intArrayOf(0, 85, 100, 0), wtApply.resultI16)
        assertEquals(1L, wtApply.reservedU32) // modified_from_default=1

        // 0x1B op=1 reset restores v4.1 defaults [0, 100, 100, 0]
        sim.sendCommand(BridgeProtocol.encodeWheelTuneCfg(seq = 43, op = BridgeProtocol.WHEEL_TUNE_OP_RESET))
        val wtReset = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(wtReset.isOk)
        assertArrayEquals(intArrayOf(0, 100, 100, 0), wtReset.resultI16)
        assertEquals(0L, wtReset.reservedU32)

        // 0x1B armed check: query allowed, apply/reset rejected; 0x18(0xFF) allowed while armed
        sim.sendCommand(BridgeProtocol.encodeAction(seq = 44, cmdId = BridgeProtocol.ACT_ARM_TELEOP, argU8 = 1))
        requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        sim.sendCommand(BridgeProtocol.encodeQueryActiveSafeProfile(seq = 45))
        assertTrue(requireNotNull(replies.poll(2, TimeUnit.SECONDS)).isOk)
        sim.sendCommand(BridgeProtocol.encodeWheelTuneCfg(seq = 46, op = BridgeProtocol.WHEEL_TUNE_OP_QUERY))
        assertTrue(requireNotNull(replies.poll(2, TimeUnit.SECONDS)).isOk)
        sim.sendCommand(BridgeProtocol.encodeWheelTuneCfg(seq = 47, op = BridgeProtocol.WHEEL_TUNE_OP_RESET))
        assertEquals(BridgeProtocol.ACK_ERR_ARMED, requireNotNull(replies.poll(2, TimeUnit.SECONDS)).status)

        // 0x1B unsupported fallback formatting
        assertEquals(
            BridgeProtocol.WHEEL_TUNE_UNSUPPORTED_FALLBACK,
            BridgeProtocol.formatCommandAckMessage(BridgeProtocol.ACT_SET_WHEEL_TUNE_CFG, BridgeProtocol.ACK_ERR_UNSUPPORTED)
        )
        assertEquals(0, WheelTuneConfigState().wheelGainPct)
        assertEquals(100, WheelTuneConfigState().dqwObsScalePct)
        assertEquals(100, WheelTuneConfigState().firAlphaPct)
        assertEquals(0, WheelTuneConfigState().pitchBiasCdeg)
        assertEquals(GroundSafeProfile.P4_STAND8_FULL, BalanceUiState().selectedGroundProfile)
        assertEquals(40.0f, GroundSafeProfile.P4_STAND8_FULL.startTiltDeg, 0.01f)
        assertEquals(50.0f, GroundSafeProfile.P4_STAND8_FULL.runTiltDeg, 0.01f)
        assertEquals(40.0f, GroundSafeProfile.P5_LQR8_SAFE.startTiltDeg, 0.01f)
        assertEquals(50.0f, GroundSafeProfile.P5_LQR8_SAFE.runTiltDeg, 0.01f)
    }

    @Test
    fun hipWrapSignMath_allFourHipsLfLrRfRr_exactOneAndTwoTurns() {
        // Live Slot 23 baseline: p_raw = [-1.710, +2.891, +0.243, +1.052], off = [-1.485, +4.065, +0.024, -0.104]
        val baseRaw = floatArrayOf(-1.710f, 2.891f, 0.243f, 1.052f)
        val baseOffMrad = intArrayOf(-1485, 4065, 24, -104)
        val baseQ = FloatArray(4) { k -> BridgeProtocol.HIP_SIGNS[k] * (baseRaw[k] - baseOffMrad[k] * 0.001f) }
        assertEquals(0.225f, baseQ[0], 0.001f)
        assertEquals(1.174f, baseQ[1], 0.001f)
        assertEquals(0.219f, baseQ[2], 0.001f)
        assertEquals(1.156f, baseQ[3], 0.001f)

        // Exact delta_offset_mrad signs for all 4 hips
        assertEquals(-698, BridgeProtocol.hipWrapDeltaOffsetMrad(0, 1))  // LF sign=-1, m=+1
        assertEquals(698, BridgeProtocol.hipWrapDeltaOffsetMrad(0, -1))  // LF sign=-1, m=-1
        assertEquals(-698, BridgeProtocol.hipWrapDeltaOffsetMrad(1, 1))  // LR sign=-1, m=+1
        assertEquals(698, BridgeProtocol.hipWrapDeltaOffsetMrad(1, -1))  // LR sign=-1, m=-1
        assertEquals(698, BridgeProtocol.hipWrapDeltaOffsetMrad(2, 1))   // RF sign=+1, m=+1
        assertEquals(-698, BridgeProtocol.hipWrapDeltaOffsetMrad(2, -1)) // RF sign=+1, m=-1
        assertEquals(698, BridgeProtocol.hipWrapDeltaOffsetMrad(3, 1))   // RR sign=+1, m=+1
        assertEquals(-698, BridgeProtocol.hipWrapDeltaOffsetMrad(3, -1)) // RR sign=+1, m=-1
        assertEquals(-1396, BridgeProtocol.hipWrapDeltaOffsetMrad(0, 2))
        assertEquals(1396, BridgeProtocol.hipWrapDeltaOffsetMrad(3, 2))

        // Closed-loop verification: simulating +m rotor wrap in q[k] for every hip & m in {-2,-1,+1,+2}
        val step = BridgeProtocol.ONE_ROTOR_TURN_RAD
        for (k in 0..3) {
            val sign = BridgeProtocol.HIP_SIGNS[k]
            for (m in intArrayOf(-2, -1, 1, 2)) {
                // Encoder jumped so q_wrapped = baseQ[k] + m * step => raw_wrapped = baseRaw[k] + sign * m * step
                val rawWrapped = baseRaw[k] + sign * m * step
                val deltaMrad = BridgeProtocol.hipWrapDeltaOffsetMrad(k, m)
                val newOffRad = (baseOffMrad[k] + deltaMrad) * 0.001f
                val restoredQ = sign * (rawWrapped - newOffRad)
                assertEquals("Hip $k wrap m=$m must restore exact q", baseQ[k], restoredQ, 0.0015f)
            }
        }
    }

    @Test
    fun hipWrapDetector_reproducesLiveBenchIncidentAndRejectsFalsePositives() {
        // 1. Exact Dec 30 17:00 live bench RR +2*pi/9 power-cycle incident
        val liveOffsets = listOf(-1485, 4065, 24, -104)
        val liveRRWrap = healthyTelemetry(
            upZ = 0.998f,
            qHip = floatArrayOf(0.225f, 1.174f, 0.219f, 1.854f),
            pHipRaw = floatArrayOf(-1.710f, 2.891f, 0.243f, 1.750f),
            gyroRadS = floatArrayOf(0.01f, -0.02f, 0.005f),
            rlFault = BridgeProtocol.RL_FAULT_HIP_LIMIT
        )
        val det = requireNotNull(detectHipPowerCycleWrap(true, true, liveRRWrap, liveOffsets))
        assertEquals(1, det.fixes.size)
        val rrFix = det.fixes[0]
        assertEquals(3, rrFix.hipIdx)
        assertEquals("RR", rrFix.hipName)
        assertEquals(1, rrFix.removeTurnsM)
        assertEquals(-1, rrFix.deltaQTurns)
        assertEquals(698, rrFix.deltaOffsetMrad)
        assertEquals(594, rrFix.estimatedNewOffsetMrad)
        assertEquals(1.156f, rrFix.correctedQRad, 0.002f)
        assertEquals(-0.937f, det.correctedDiffR, 0.003f)
        assertTrue(det.summaryText.contains("检测到上电单髋跳圈"))
        assertTrue(det.summaryText.contains("RR +1.854 -> +1.156 rad (-1 圈)"))

        // 2. Same live incident WITHOUT pre-synced knownOffsets (live p_raw - sign*q estimate must match exact -104 -> +594!)
        val detEst = requireNotNull(detectHipPowerCycleWrap(true, true, liveRRWrap, knownOffsetsMrad = null))
        assertEquals(-104, detEst.fixes[0].estimatedOldOffsetMrad)
        assertEquals(594, detEst.fixes[0].estimatedNewOffsetMrad)

        // 3. Single-hip wraps across LF (m=-1, sign=-1 -> +698), LR (m=+1, sign=-1 -> -698), RF (m=-2, sign=+1 -> -1396)
        val step = BridgeProtocol.ONE_ROTOR_TURN_RAD
        val lfNegWrap = healthyTelemetry(
            qHip = floatArrayOf(0.225f - step, 1.174f, 0.219f, 1.156f),
            pHipRaw = floatArrayOf(-1.710f + step, 2.891f, 0.243f, 1.052f)
        )
        val detLf = requireNotNull(detectHipPowerCycleWrap(true, true, lfNegWrap, liveOffsets))
        assertEquals(0, detLf.fixes[0].hipIdx)
        assertEquals(-1, detLf.fixes[0].removeTurnsM)
        assertEquals(698, detLf.fixes[0].deltaOffsetMrad)

        val lrPosWrap = healthyTelemetry(
            qHip = floatArrayOf(0.225f, 1.174f + step, 0.219f, 1.156f),
            pHipRaw = floatArrayOf(-1.710f, 2.891f - step, 0.243f, 1.052f)
        )
        val detLr = requireNotNull(detectHipPowerCycleWrap(true, true, lrPosWrap, liveOffsets))
        assertEquals(1, detLr.fixes[0].hipIdx)
        assertEquals(1, detLr.fixes[0].removeTurnsM)
        assertEquals(-698, detLr.fixes[0].deltaOffsetMrad)

        val rfTwoTurnWrap = healthyTelemetry(
            qHip = floatArrayOf(0.225f, 1.174f, 0.219f - 2f * step, 1.156f),
            pHipRaw = floatArrayOf(-1.710f, 2.891f, 0.243f - 2f * step, 1.052f)
        )
        val detRf2 = requireNotNull(detectHipPowerCycleWrap(true, true, rfTwoTurnWrap, liveOffsets))
        assertEquals(2, detRf2.fixes[0].hipIdx)
        assertEquals(-2, detRf2.fixes[0].removeTurnsM)
        assertEquals(-1396, detRf2.fixes[0].deltaOffsetMrad)

        // 4. False-positive rejection: genuinely moved asymmetric leg (+0.40 rad, NOT a +/-0.698 rad wrap -> residual 0.298 > 0.25)
        val realAsymMoved = healthyTelemetry(
            qHip = floatArrayOf(0.225f, 1.174f, 0.219f, 1.556f), // +0.400 rad off, over 1.30 limit
            pHipRaw = floatArrayOf(-1.710f, 2.891f, 0.243f, 1.452f)
        )
        assertNull("Real non-wrap asymmetric leg movement (+0.40 rad) must NOT trigger wrap recovery",
            detectHipPowerCycleWrap(true, true, realAsymMoved, liveOffsets))

        // 5. Precondition rejections: armed, moving gyro >= 0.15, missing motor, offset > +-12500 mrad
        assertNull(detectHipPowerCycleWrap(true, true, liveRRWrap.copy(statusFlags = liveRRWrap.statusFlags or BridgeProtocol.TLM_STATUS_ARMED), liveOffsets))
        assertNull(detectHipPowerCycleWrap(true, true, liveRRWrap.copy(gyroRadS = floatArrayOf(0.16f, 0f, 0f)), liveOffsets))
        assertNull(detectHipPowerCycleWrap(true, true, liveRRWrap.copy(motorOnlineMask = 0x3E), liveOffsets))
        assertNull(detectHipPowerCycleWrap(true, true, liveRRWrap, listOf(-1485, 4065, 24, 12000))) // 12000 + 698 > 12500

        // 6. Manual +/-1-turn preview helper matches exact RR -1 turn math
        val preview = previewManualHipTurnAdjust(liveRRWrap.qHipRad, liveRRWrap.pHipRawRad, liveOffsets, hipIdx = 3, deltaQTurns = -1)
        assertEquals(698, preview.deltaOffsetMrad)
        assertEquals(594, preview.estimatedNewOffsetMrad)
        assertTrue(preview.offsetInBounds)
        assertTrue(preview.withinFlatLimits)
        assertTrue(abs(preview.correctedQRad - 1.156f) < 0.002f)
    }

    @Test
    fun hipWrapRecovery0x02To0x07ProtocolAndSimulatorEndToEndFlow() {
        val replies = LinkedBlockingQueue<AckFrame>()
        val sim = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) = Unit
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
                if (frame is AckFrame) replies.add(frame)
            }
        })

        // Step 1: 0x02 read live hip offsets in mrad
        val pingFrame = BridgeProtocol.encodePingSensors(seq = 50)
        assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, pingFrame.size)
        assertEquals(BridgeProtocol.ACT_PING_SENSORS, pingFrame[4].toInt() and 0xFF)
        sim.sendCommand(pingFrame)
        val pingAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(pingAck.isOk)
        assertEquals(0x3FL, pingAck.detailU32)

        // Step 2: Apply +698 mrad ONLY to RR (hipIdx = 3) and send 0x07
        val targetOffsets = pingAck.resultI16.copyOf()
        targetOffsets[3] += BridgeProtocol.hipWrapDeltaOffsetMrad(3, 1)
        val writeFrame = BridgeProtocol.encodeSetHipZeroCustom(seq = 51, offsetsMrad = targetOffsets)
        assertEquals(BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM, writeFrame[4].toInt() and 0xFF)
        assertTrue((14..25).all { writeFrame[it].toInt() == 0 })
        sim.sendCommand(writeFrame)
        val writeAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(writeAck.isOk)
        assertArrayEquals(targetOffsets, writeAck.resultI16)
        assertEquals(BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK, writeAck.reservedU32)
        assertTrue(writeAck.statusMessage.contains("Sector 7 Flash"))

        // Step 3: Re-query via 0x02 confirms updated offsets persisted
        sim.sendCommand(BridgeProtocol.encodePingSensors(seq = 52))
        val verifyAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(verifyAck.isOk)
        assertArrayEquals(targetOffsets, verifyAck.resultI16)

        // Step 4: Safety rejections: encoder rejects > 12500 mrad; simulator rejects armed & non-zero f32
        var threwBound = false
        try {
            BridgeProtocol.encodeSetHipZeroCustom(seq = 53, offsetsMrad = intArrayOf(0, 0, 0, 12501))
        } catch (_: IllegalArgumentException) {
            threwBound = true
        }
        assertTrue(threwBound)

        val badF32 = BridgeProtocol.encodeAppCommand(
            seq = 54, cmdId = BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM,
            argU8 = 0, argI16 = targetOffsets, argF32 = floatArrayOf(1f, 0f, 0f)
        )
        sim.sendCommand(badF32)
        assertEquals(BridgeProtocol.ACK_ERR_INVALID_ARG, requireNotNull(replies.poll(2, TimeUnit.SECONDS)).status)

        sim.sendCommand(BridgeProtocol.encodeAction(seq = 55, cmdId = BridgeProtocol.ACT_ARM_TELEOP, argU8 = 1))
        requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        sim.sendCommand(BridgeProtocol.encodeSetHipZeroCustom(seq = 56, offsetsMrad = targetOffsets))
        assertEquals(BridgeProtocol.ACK_ERR_ARMED, requireNotNull(replies.poll(2, TimeUnit.SECONDS)).status)
    }

    @Test
    fun teleopOneTapEntry0x0BTo0x0C_historicalFault5And7_hardCapsAndLiveBanners() {
        // 1. v4.1 cold-boot defaults & hard caps (max_vx <= 1.20, max_wz <= 2.50, max_dz <= 0.05)
        val uiDefaults = BalanceUiState()
        assertEquals(0.70f, uiDefaults.teleopMaxVx, 1e-4f)
        assertEquals(1.20f, uiDefaults.teleopMaxWz, 1e-4f)
        assertEquals(0.05f, uiDefaults.teleopMaxDz, 1e-4f)
        assertEquals(1.20f, BridgeProtocol.clampTeleopVx(2.14f), 1e-4f)
        assertEquals(0.10f, BridgeProtocol.clampTeleopVx(-0.5f), 1e-4f)
        assertEquals(0.70f, BridgeProtocol.clampTeleopVx(Float.NaN), 1e-4f)
        assertEquals(2.50f, BridgeProtocol.clampTeleopWz(4.00f), 1e-4f)
        assertEquals(0.05f, BridgeProtocol.clampTeleopDz(0.08f), 1e-4f)

        // 2. Historical latched rl_fault==7 (StandupTimeout) & rl_fault==5 (JointLimit) non-blocking when disarmed & mode==0
        val timeoutCleared = evaluateTeleopOneTapReadiness(
            profile = GroundSafeProfile.P4_STAND8_FULL,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(rlMode = 0, rlFault = BridgeProtocol.RL_FAULT_STANDUP_TIMEOUT)
        )
        assertTrue("Historical fault==7 with green live sensors must allow 1-tap teleop", timeoutCleared.canEnterTeleop)
        assertEquals("上次锁存故障: 起身超时 (已就绪，可直接进遥控)", timeoutCleared.historicalFaultHint)
        assertEquals(BridgeProtocol.TELEOP_DS5_OFFLINE_HINT, timeoutCleared.ds5Prompt) // Non-blocking DS5 prompt when ds5_online==0

        // 3. Strict rejections: rl_mode==3, mask!=0x3F, fault in {1,2,3,8,16}, non-stationary gyro, and unrecovered wrap
        for (fatalFault in intArrayOf(1, 2, 3, 8, 16)) {
            assertFalse(
                "Fatal fault=$fatalFault must strictly block teleop",
                evaluateTeleopOneTapReadiness(
                    GroundSafeProfile.P4_STAND8_FULL, true, true, healthyTelemetry(rlMode = 0, rlFault = fatalFault)
                ).canEnterTeleop
            )
        }
        assertFalse(
            evaluateTeleopOneTapReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true,
                healthyTelemetry(rlMode = 3, rlFault = BridgeProtocol.RL_FAULT_STANDUP_TIMEOUT)
            ).canEnterTeleop
        )
        assertFalse(
            evaluateTeleopOneTapReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true,
                healthyTelemetry(motorOnlineMask = 0x3E)
            ).canEnterTeleop
        )
        assertFalse(
            evaluateTeleopOneTapReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true,
                healthyTelemetry(gyroRadS = floatArrayOf(0.45f, 0f, 0f))
            ).canEnterTeleop
        )
        val wrapFrame = healthyTelemetry(
            qHip = floatArrayOf(0.225f, 1.174f, 0.219f, 1.854f),
            pHipRaw = floatArrayOf(-1.710f, 2.891f, 0.243f, 1.750f)
        )
        val wrapDet = requireNotNull(detectHipPowerCycleWrap(true, true, wrapFrame))
        assertFalse(
            evaluateTeleopOneTapReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true, wrapFrame, wrapDetection = wrapDet
            ).canEnterTeleop
        )

        // 4. Armed live banners (standby vs active drive)
        val standby = evaluateTeleopOneTapReadiness(
            GroundSafeProfile.P4_STAND8_FULL, true, true,
            healthyTelemetry(armed = true, rlMode = 0)
        )
        assertTrue(standby.isArmed)
        assertFalse(standby.isHwEnabled)
        assertEquals(BridgeProtocol.TELEOP_STANDBY_BANNER, standby.liveBanner)

        val drivingFrame = healthyTelemetry(armed = true, rlMode = 2).let {
            it.copy(statusFlags = it.statusFlags or BridgeProtocol.TLM_STATUS_HW_ENABLED)
        }
        val driving = evaluateTeleopOneTapReadiness(GroundSafeProfile.P4_STAND8_FULL, true, true, drivingFrame)
        assertTrue(driving.isArmed)
        assertTrue(driving.isHwEnabled)
        assertEquals(BridgeProtocol.TELEOP_ACTIVE_BANNER, driving.liveBanner)

        // 5. End-to-end 0x0B (clamped) -> 0x0C(1) -> 0x0C(0) protocol flow on DemoSimulator
        val replies = LinkedBlockingQueue<AckFrame>()
        val sim = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) = Unit
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
                if (frame is AckFrame) replies.add(frame)
            }
        })
        sim.sendCommand(
            BridgeProtocol.encodeAppCommand(
                seq = 60,
                cmdId = BridgeProtocol.ACT_SET_TELEOP_LIMITS,
                argF32 = floatArrayOf(2.14f, 3.00f, 0.09f)
            )
        )
        val limAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(limAck.isOk)
        assertArrayEquals(intArrayOf(120, 250, 50, 0), limAck.resultI16)

        sim.sendCommand(BridgeProtocol.encodeAction(seq = 61, cmdId = BridgeProtocol.ACT_ARM_TELEOP, argU8 = 1))
        val armAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(armAck.isOk)
        assertEquals(1, armAck.resultI16[0])

        sim.sendCommand(BridgeProtocol.encodeAction(seq = 62, cmdId = BridgeProtocol.ACT_ARM_TELEOP, argU8 = 0))
        val exitAck = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(exitAck.isOk)
        assertEquals(0, exitAck.resultI16[0])
    }

    @Test
    fun teleopStartFeedback0x0BTo0x0C_singleRetryOnFault13AndHistoricalFault13Relaxation() {
        // 1. Retry predicate matches 0x0C + result_i16[0]==13 on NOT_STATIONARY (4) and defensively INVALID_ARG (3)
        assertEquals(350L, BridgeProtocol.TELEOP_START_FEEDBACK_RETRY_DELAY_MS)
        val fault13Status4 = AckFrame(
            seq = 70, cmdId = BridgeProtocol.ACT_ARM_TELEOP,
            status = BridgeProtocol.ACK_ERR_NOT_STATIONARY,
            resultI16 = intArrayOf(BridgeProtocol.RL_FAULT_START_FEEDBACK, 0, 0, 0),
            detailU32 = 0L
        )
        val fault13Status3 = fault13Status4.copy(status = BridgeProtocol.ACK_ERR_INVALID_ARG)
        assertTrue(BridgeProtocol.isTeleopStartFeedbackRetryable(fault13Status4))
        assertTrue(BridgeProtocol.isTeleopStartFeedbackRetryable(fault13Status3))
        assertTrue(startAckOutcome(fault13Status4).contains("StartFeedback"))
        assertTrue(startAckOutcome(fault13Status3).contains("StartFeedback"))

        // Zero false positives: real invalid-arg (result[0]=0), other faults, offline, OK, or 0x0D never retry
        assertFalse(BridgeProtocol.isTeleopStartFeedbackRetryable(fault13Status3.copy(resultI16 = intArrayOf(0, 0, 0, 0))))
        assertFalse(BridgeProtocol.isTeleopStartFeedbackRetryable(fault13Status4.copy(resultI16 = intArrayOf(16, 0, 0, 0))))
        assertFalse(BridgeProtocol.isTeleopStartFeedbackRetryable(fault13Status4.copy(status = BridgeProtocol.ACK_ERR_SENSOR_OFFLINE)))
        assertFalse(BridgeProtocol.isTeleopStartFeedbackRetryable(fault13Status4.copy(status = BridgeProtocol.ACK_OK)))
        assertFalse(BridgeProtocol.isTeleopStartFeedbackRetryable(fault13Status4.copy(cmdId = BridgeProtocol.ACT_TIMED_RUN)))

        // 2. TeleopEnterTxnState state machine: 0 ms extra delay on OK, single 350 ms retry on fault=13, never loops
        val txnFirst = TeleopEnterTxnState(limitsSeq = null, armSeq = 70, retryUsed = false, generation = 5L)
        assertEquals(
            TeleopArmAckAction.SUCCESS,
            txnFirst.evaluateArmAck(
                AckFrame(70, BridgeProtocol.ACT_ARM_TELEOP, BridgeProtocol.ACK_OK, intArrayOf(1, 0, 0, 0), 0L),
                currentGeneration = 5L
            )
        )
        assertEquals(TeleopArmAckAction.RETRY_AFTER_DELAY, txnFirst.evaluateArmAck(fault13Status4, currentGeneration = 5L))
        assertEquals(TeleopArmAckAction.RETRY_AFTER_DELAY, txnFirst.evaluateArmAck(fault13Status3, currentGeneration = 5L))
        assertEquals(TeleopArmAckAction.IGNORE, txnFirst.evaluateArmAck(fault13Status4, currentGeneration = 6L))
        assertEquals(TeleopArmAckAction.IGNORE, txnFirst.evaluateArmAck(fault13Status4.copy(seq = 71), currentGeneration = 5L))
        assertEquals(
            TeleopArmAckAction.FAIL,
            txnFirst.evaluateArmAck(
                fault13Status4.copy(resultI16 = intArrayOf(BridgeProtocol.RL_FAULT_EMERGENCY_STOP, 0, 0, 0)),
                currentGeneration = 5L
            )
        )

        val txnRetry = txnFirst.copy(armSeq = 71, retryUsed = true)
        assertEquals(
            TeleopArmAckAction.SUCCESS,
            txnRetry.evaluateArmAck(
                AckFrame(71, BridgeProtocol.ACT_ARM_TELEOP, BridgeProtocol.ACK_OK, intArrayOf(1, 0, 0, 0), 0L),
                currentGeneration = 5L
            )
        )
        assertEquals(
            TeleopArmAckAction.FAIL,
            txnRetry.evaluateArmAck(fault13Status4.copy(seq = 71), currentGeneration = 5L)
        )

        // 3. Historical latched rl_fault==13 (StartFeedback) allowed when disarmed & mode==0 with all live checks green
        val sfCleared = evaluateTeleopOneTapReadiness(
            profile = GroundSafeProfile.P4_STAND8_FULL,
            linkConnected = true,
            fresh = true,
            t = healthyTelemetry(rlMode = 0, rlFault = BridgeProtocol.RL_FAULT_START_FEEDBACK)
        )
        assertTrue("Historical fault==13 with green live sensors must allow 1-tap teleop", sfCleared.canEnterTeleop)
        assertEquals(BridgeProtocol.RL_FAULT_START_FEEDBACK, sfCleared.launchReadiness.historicalFaultClearedCode)
        assertEquals("上次锁存故障: 启动反馈缺失 (已就绪，可直接进遥控)", sfCleared.historicalFaultHint)

        // Fault 13 must still block when rl_mode==3, offline node, moving gyro, or wrapped pose
        assertFalse(
            evaluateTeleopOneTapReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true,
                healthyTelemetry(rlMode = 3, rlFault = BridgeProtocol.RL_FAULT_START_FEEDBACK)
            ).canEnterTeleop
        )
        assertFalse(
            evaluateTeleopOneTapReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true,
                healthyTelemetry(rlMode = 0, rlFault = BridgeProtocol.RL_FAULT_START_FEEDBACK, motorOnlineMask = 0x3E)
            ).canEnterTeleop
        )
        assertFalse(
            evaluateTeleopOneTapReadiness(
                GroundSafeProfile.P4_STAND8_FULL, true, true,
                healthyTelemetry(rlMode = 0, rlFault = BridgeProtocol.RL_FAULT_START_FEEDBACK, gyroRadS = floatArrayOf(0.45f, 0f, 0f))
            ).canEnterTeleop
        )

        // Fault 16 (EmergencyStop) strictly blocks and prompts 解除急停 [0x0C=0]
        val estopBlocked = evaluateTeleopOneTapReadiness(
            GroundSafeProfile.P4_STAND8_FULL, true, true,
            healthyTelemetry(rlMode = 0, rlFault = BridgeProtocol.RL_FAULT_EMERGENCY_STOP)
        )
        assertFalse(estopBlocked.canEnterTeleop)
        assertTrue(
            estopBlocked.launchReadiness.items.any { it.detail.contains("解除急停 [0x0C=0]") }
        )
    }

    @Test
    fun ds5LowBatteryAuditAndMidDriveDisconnectDetector() {
        // 1. Audited Bluepad32 scale: raw=0 unavailable (never alert), raw=1 (<10% Level 0), raw=26 (Level 1), raw=38 (15%)
        assertFalse(BridgeProtocol.isDs5LowBattery(ds5Online = false, rawBattery = 1))
        assertFalse(BridgeProtocol.isDs5LowBattery(ds5Online = true, rawBattery = 0))
        assertTrue(BridgeProtocol.isDs5LowBattery(ds5Online = true, rawBattery = 1))
        assertTrue(BridgeProtocol.isDs5LowBattery(ds5Online = true, rawBattery = 26))
        assertTrue(BridgeProtocol.isDs5LowBattery(ds5Online = true, rawBattery = 38))
        assertFalse(BridgeProtocol.isDs5LowBattery(ds5Online = true, rawBattery = 39))
        assertFalse(BridgeProtocol.isDs5LowBattery(ds5Online = true, rawBattery = 51))
        assertFalse(BridgeProtocol.isDs5LowBattery(ds5Online = true, rawBattery = 251))

        val label1 = BridgeProtocol.formatDs5BatteryLabel(1)
        assertTrue(label1.contains("<10%") && label1.contains("raw=1"))
        assertEquals("--", BridgeProtocol.formatDs5BatteryLabel(0))
        assertTrue(BridgeProtocol.formatDs5LowBatteryBanner(1).contains("<10% (raw=1)"))

        // 2. Teleop readiness attaches non-blocking low-battery warning hint only when online and raw in 1..38
        val onlineBase = healthyTelemetry().let {
            it.copy(
                statusFlags = it.statusFlags or BridgeProtocol.TLM_STATUS_DS5_ONLINE,
                ds5Battery = 1
            )
        }
        val lowReadiness = evaluateTeleopOneTapReadiness(
            GroundSafeProfile.P4_STAND8_FULL, true, true, onlineBase
        )
        assertTrue(lowReadiness.canEnterTeleop)
        assertNotNull(lowReadiness.ds5LowBatteryPrompt)
        assertTrue(lowReadiness.ds5LowBatteryPrompt!!.contains("<10% (raw=1)"))

        val unavailReadiness = evaluateTeleopOneTapReadiness(
            GroundSafeProfile.P4_STAND8_FULL, true, true, onlineBase.copy(ds5Battery = 0)
        )
        assertNull(unavailReadiness.ds5LowBatteryPrompt)

        val healthyReadiness = evaluateTeleopOneTapReadiness(
            GroundSafeProfile.P4_STAND8_FULL, true, true, onlineBase.copy(ds5Battery = 200)
        )
        assertNull(healthyReadiness.ds5LowBatteryPrompt)

        // 3. Deduplicated mid-drive 1 -> 0 DS5 BT drop detector across 0x82 and 0x84
        val detector = Ds5LinkDropDetector()
        assertFalse(detector.observe(nowOnline = true, batteryRaw = 1, isArmed = true, rlMode = 2))
        assertEquals(1, detector.lastBatteryRaw)
        assertTrue(detector.observe(nowOnline = false, batteryRaw = 0, isArmed = true, rlMode = 2))
        assertTrue(detector.alertActive)
        // Second 0 frame (e.g., matching 0x84 or 0x82) must NOT emit duplicate alert
        assertFalse(detector.observe(nowOnline = false, batteryRaw = 0, isArmed = true, rlMode = 2))

        // Reset + rlMode==2 (even if armed flag cleared) still fires once
        detector.dismissAlert()
        assertFalse(detector.observe(nowOnline = true, batteryRaw = 26, isArmed = false, rlMode = 0))
        assertTrue(detector.observe(nowOnline = false, batteryRaw = 0, isArmed = false, rlMode = 2))

        // Disarmed idle 1 -> 0 must NOT trigger mid-drive alert
        detector.reset()
        assertFalse(detector.observe(nowOnline = true, batteryRaw = 200, isArmed = false, rlMode = 0))
        assertFalse(detector.observe(nowOnline = false, batteryRaw = 0, isArmed = false, rlMode = 0))
    }
}
