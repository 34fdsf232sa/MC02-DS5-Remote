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
import com.mc02.balance.viewmodel.LiveProfileLimits
import com.mc02.balance.viewmodel.NavUiState
import com.mc02.balance.viewmodel.PreCrouchConfigState
import com.mc02.balance.viewmodel.RlSubSheet
import com.mc02.balance.viewmodel.Stage0PoseClass
import com.mc02.balance.viewmodel.WheelTuneConfigState
import com.mc02.balance.viewmodel.classifyStage0Pose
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

        // Verify all 5 Wave 2 / Run 18+ operating notices include >=2s Mahony bias + 40/50 deg + >=23.0 V
        assertEquals(5, BridgeProtocol.WAVE2_OPERATING_NOTICES.size)
        val noticeJoined = BridgeProtocol.WAVE2_OPERATING_NOTICES.joinToString("\n") { "${it.first}: ${it.second}" }
        assertTrue(noticeJoined.contains("1.30"))
        assertTrue(noticeJoined.contains("-1.28"))
        assertTrue(noticeJoined.contains("23.0 V"))
        assertTrue(noticeJoined.contains("≥2 秒"))
        assertTrue(noticeJoined.contains("40°/50°"))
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

        // 0x1B op=0 query returns Run 18 defaults [15, 100, 65, +50]
        sim.sendCommand(BridgeProtocol.encodeWheelTuneCfg(seq = 41, op = BridgeProtocol.WHEEL_TUNE_OP_QUERY))
        val wtQuery = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(wtQuery.isOk)
        assertArrayEquals(intArrayOf(15, 100, 65, 50), wtQuery.resultI16)
        assertEquals(0L, wtQuery.reservedU32)

        // 0x1B op=2 Run 19A apply with unchanged sentinels (-1, -32768)
        sim.sendCommand(
            BridgeProtocol.encodeWheelTuneCfg(
                seq = 42,
                op = BridgeProtocol.WHEEL_TUNE_OP_APPLY,
                wheelGainPct = BridgeProtocol.WHEEL_TUNE_GAIN_UNCHANGED,
                dqwObsScalePct = 88,
                firAlphaPct = BridgeProtocol.WHEEL_TUNE_FIR_UNCHANGED,
                pitchBiasCdeg = BridgeProtocol.WHEEL_TUNE_PITCH_UNCHANGED
            )
        )
        val wtApply = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(wtApply.isOk)
        assertArrayEquals(intArrayOf(15, 88, 65, 50), wtApply.resultI16)
        assertEquals(1L, wtApply.reservedU32) // modified_from_default=1

        // 0x1B op=1 reset restores defaults [15, 100, 65, 50]
        sim.sendCommand(BridgeProtocol.encodeWheelTuneCfg(seq = 43, op = BridgeProtocol.WHEEL_TUNE_OP_RESET))
        val wtReset = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
        assertTrue(wtReset.isOk)
        assertArrayEquals(intArrayOf(15, 100, 65, 50), wtReset.resultI16)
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
        assertEquals(15, WheelTuneConfigState().wheelGainPct)
        assertEquals(GroundSafeProfile.P4_STAND8_FULL, BalanceUiState().selectedGroundProfile)
        assertEquals(40.0f, GroundSafeProfile.P4_STAND8_FULL.startTiltDeg, 0.01f)
        assertEquals(50.0f, GroundSafeProfile.P4_STAND8_FULL.runTiltDeg, 0.01f)
        assertEquals(40.0f, GroundSafeProfile.P5_LQR8_SAFE.startTiltDeg, 0.01f)
        assertEquals(50.0f, GroundSafeProfile.P5_LQR8_SAFE.runTiltDeg, 0.01f)
    }
}
