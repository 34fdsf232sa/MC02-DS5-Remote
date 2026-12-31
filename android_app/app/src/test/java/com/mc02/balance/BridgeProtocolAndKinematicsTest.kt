package com.mc02.balance

import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.ChassisMode
import com.mc02.balance.protocol.KeymapWirePayload
import com.mc02.balance.protocol.ParsedDownlinkFrame
import com.mc02.balance.protocol.StandupMode
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.protocol.StreamFrameParser
import com.mc02.balance.protocol.TelemetryExtFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.DemoSimulatorTransport
import com.mc02.balance.transport.TransportListener
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.FloorZeroState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class BridgeProtocolAndKinematicsTest {

    @Test
    fun virtualPad_matchesPackedFirmwareFrameAndCrc() {
        val frame = BridgeProtocol.encodeVirtualCmd(
            0x12A, -2f, 3f, -0.25f, 0.5f, -1f, 2f, 0x8021, deadman = true, batteryPct = 50
        )
        assertEquals(22, frame.size)
        // Independent CRC-16/CCITT-FALSE vector, little-endian 0x3A77.
        val expected = "a5 5a 01 2a 00 fe 00 02 80 ff 00 01 00 00 ff 03 21 80 03 7f 77 3a"
        assertArrayEquals(expected.split(' ').map { it.toInt(16).toByte() }.toByteArray(), frame)
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(-512, buf.getShort(4).toInt())
        assertEquals(512, buf.getShort(6).toInt())
        assertEquals(0, buf.getShort(12).toInt())
        assertEquals(1023, buf.getShort(14).toInt())
        assertEquals(BridgeProtocol.crc16Ccitt(frame, 0, 20), buf.getShort(20).toInt() and 0xFFFF)
    }

    @Test
    fun virtualPad_encodesIndependentFlagsAndBatteryLimits() {
        for (flags in 0..3) {
            val frame = BridgeProtocol.encodeVirtualCmd(
                0, 0f, 0f, 0f, 0f, 0.5f, 0f, 0,
                deadman = flags and 2 != 0, connected = flags and 1 != 0,
                batteryPct = if (flags == 0) -1 else 110
            )
            assertEquals(flags, frame[18].toInt())
            assertEquals(if (flags == 0) 0 else 255, frame[19].toInt() and 255)
            assertEquals(512, ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN).getShort(12).toInt())
        }
    }

    @Test
    fun virtualPad_demoHonorsDeadmanCrcTimeoutAndDisconnect() {
        val frames = LinkedBlockingQueue<ParsedDownlinkFrame>()
        val sim = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) = Unit
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) { frames.add(frame) }
        })
        fun awaitFrame(match: (ParsedDownlinkFrame) -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (System.nanoTime() < deadline) {
                val frame = frames.poll(100, TimeUnit.MILLISECONDS) ?: continue
                if (match(frame)) return
            }
            error("Timed out waiting for simulator frame")
        }
        val drive = BridgeProtocol.encodeVirtualCmd(
            1, -0.5f, 0.5f, -0.25f, 1f, 0f, 0f, BridgeProtocol.BTN_L1, deadman = true
        )
        try {
            sim.start()
            sim.sendCommand(BridgeProtocol.encodeAction(1, BridgeProtocol.ACT_ARM_TELEOP, 1))
            awaitFrame { it is TelemetryFrame && it.isArmed }
            sim.sendCommand(drive)
            sim.sendCommand(drive.copyOf().apply { this[7] = 0 })
            awaitFrame {
                it is TelemetryFrame && it.isDs5Deadman &&
                    kotlin.math.abs(it.cmdVxMps - 0.35f) < 1e-4f &&
                    kotlin.math.abs(it.cmdWzRadS - (-0.30f)) < 1e-4f
            }
            awaitFrame { it is BridgeStatusFrame && it.lx == -0.5f && it.ry == 1f && it.buttons == BridgeProtocol.BTN_L1 }
            awaitFrame { it is TelemetryFrame && !it.isDs5Online && !it.isDs5Deadman && it.cmdVxMps == 0f }
            sim.sendCommand(drive)
            awaitFrame { it is TelemetryFrame && it.isDs5Deadman }
            sim.sendCommand(BridgeProtocol.encodeVirtualCmd(2, 0f, 0f, 0f, 0f, 0f, 0f, 0, false, false))
            awaitFrame { it is TelemetryFrame && !it.isDs5Online && !it.isDs5Deadman && it.cmdWzRadS == 0f }
        } finally {
            sim.stop()
        }
    }

    @Test
    fun floorZeroCommit_matchesFirmwareCommandAndAck() {
        fun bytes(hex: String) = hex.split(' ').map { it.toInt(16).toByte() }.toByteArray()
        val command = BridgeProtocol.encodeAction(
            seq = 42,
            cmdId = BridgeProtocol.ACT_ZERO_HIPS_FLOOR,
            argU8 = BridgeProtocol.ZERO_FLOOR_OP_COMMIT
        )
        assertArrayEquals(
            bytes("a5 5a 02 2a 12 01 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 77 54"),
            command
        )
        val ack = requireNotNull(BridgeProtocol.decodeAck(
            bytes("a5 5a 83 2a 12 00 a8 00 3d f8 58 ff c3 07 00 00 00 00 00 00 00 00 64 66")
        ))
        assertEquals(42, ack.seq)
        assertEquals(BridgeProtocol.ACT_ZERO_HIPS_FLOOR, ack.cmdId)
        assertEquals("平地髋关节归零", BridgeProtocol.actionLabel(ack.cmdId))
        assertEquals(BridgeProtocol.ACK_OK, ack.status)
        assertArrayEquals(intArrayOf(168, -1987, -168, 1987), ack.resultI16)
        assertEquals(0L, ack.detailU32)
        assertTrue(BridgeProtocol.floorZeroDetailReasons(ack.detailU32).isEmpty())
    }

    @Test
    fun floorZeroDetail_decodesMotorAndGlobalBitsInWireOrder() {
        val mask = (1L shl 0) or (1L shl 19) or (1L shl 23) or (1L shl 24) or (1L shl 28)
        assertEquals(
            listOf(
                "LF 缺采样、超时(>120ms)或仅心跳帧",
                "缺少独立前后位置X/触地见证参考(防盲目归零)",
                "缺少或歧义的已标定电机映射表",
                "底盘未完全失能/已武装/忙",
                "无有效持久化记录(或未保留HZC1扇区)"
            ),
            BridgeProtocol.floorZeroDetailReasons(mask)
        )
        assertEquals(32, BridgeProtocol.floorZeroDetailReasons(0xFFFFFFFFL).distinct().size)
        assertEquals(listOf("固件内部错误"), BridgeProtocol.floorZeroDetailReasons(1L shl 31))
        val fault = AckFrame(
            42, BridgeProtocol.ACT_ZERO_HIPS_FLOOR, BridgeProtocol.ACK_ERR_SENSOR_OFFLINE, IntArray(4), 1L shl 8
        )
        assertEquals("LF 过圈歧义/跳变/残差过大", fault.statusMessage)
    }

    @Test
    fun floorZeroCommitRequiresSuccessfulCheckAndDisarmedTelemetry() {
        val check = FloorZeroState(lastOp = BridgeProtocol.ZERO_FLOOR_OP_CHECK, lastStatus = BridgeProtocol.ACK_OK)
        val ready = BalanceUiState(linkConnected = true, lastTelemetryRxMs = 1L, floorZero = check)
        assertTrue(ready.canCommitFloorZero)
        assertFalse(ready.copy(linkConnected = false).canCommitFloorZero)
        assertFalse(ready.copy(isTelemetryStale = true).canCommitFloorZero)
        assertFalse(ready.copy(floorZero = check.copy(inFlight = true)).canCommitFloorZero)
        assertFalse(ready.copy(floorZero = check.copy(lastOp = BridgeProtocol.ZERO_FLOOR_OP_SHOW)).canCommitFloorZero)
        assertFalse(ready.copy(floorZero = check.copy(lastStatus = BridgeProtocol.ACK_ERR_UNSUPPORTED)).canCommitFloorZero)
        val activeFlags = listOf(
            BridgeProtocol.TLM_STATUS_ARMED, BridgeProtocol.TLM_STATUS_HW_ENABLED, BridgeProtocol.TLM_STATUS_DS5_DEADMAN
        )
        for (flag in activeFlags) {
            assertFalse(ready.copy(telemetry = TelemetryFrame(statusFlags = flag)).canCommitFloorZero)
        }
    }

    @Test
    fun floorZeroDemo_showsRecordsAndRejectsCalibrationWhileArmed() {
        val replies = LinkedBlockingQueue<AckFrame>()
        val simulator = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) = Unit
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
                if (frame is AckFrame) replies.add(frame)
            }
        })
        var seq = 0
        fun send(arg: Int, cmd: Int = BridgeProtocol.ACT_ZERO_HIPS_FLOOR): AckFrame {
            simulator.sendCommand(BridgeProtocol.encodeAction(++seq, cmd, arg))
            val ack = requireNotNull(replies.poll(2, TimeUnit.SECONDS))
            assertEquals(seq, ack.seq)
            assertEquals(cmd, ack.cmdId)
            return ack
        }

        val missing = send(BridgeProtocol.ZERO_FLOOR_OP_SHOW)
        assertEquals(BridgeProtocol.ACK_ERR_UNSUPPORTED, missing.status)
        assertEquals(1L shl 28, missing.detailU32)
        val preset = intArrayOf(168, -1987, -168, 1987)
        val calibrationOps = listOf(BridgeProtocol.ZERO_FLOOR_OP_CHECK, BridgeProtocol.ZERO_FLOOR_OP_COMMIT)
        val checked = send(BridgeProtocol.ZERO_FLOOR_OP_CHECK)
        assertTrue(checked.isOk)
        assertArrayEquals(preset, checked.resultI16)
        assertEquals(BridgeProtocol.ACK_ERR_UNSUPPORTED, send(BridgeProtocol.ZERO_FLOOR_OP_SHOW).status)
        val committed = send(BridgeProtocol.ZERO_FLOOR_OP_COMMIT)
        assertTrue(committed.isOk)
        assertArrayEquals(preset, committed.resultI16)
        assertTrue(send(1, BridgeProtocol.ACT_ARM_TELEOP).isOk)
        for (op in calibrationOps) {
            val denied = send(op)
            assertEquals(BridgeProtocol.ACK_ERR_ARMED, denied.status)
            assertEquals(1L shl 24, denied.detailU32)
            assertArrayEquals(IntArray(4), denied.resultI16)
        }
        val stored = send(BridgeProtocol.ZERO_FLOOR_OP_SHOW)
        assertTrue(stored.isOk)
        assertArrayEquals(preset, stored.resultI16)
    }

    @Suppress("DEPRECATION")
    @Test
    fun appCommandAndHelloEncoding_hasValidLengthAndCrc() {
        val hello = BridgeProtocol.encodeAppHello(seq = 5, subscribeTelemetry = true)
        assertEquals(BridgeProtocol.SIZE_APP_HELLO, hello.size)
        val helloCrc = ByteBuffer.wrap(hello).order(ByteOrder.LITTLE_ENDIAN)
            .getShort(BridgeProtocol.SIZE_APP_HELLO - 2).toInt() and 0xFFFF
        assertEquals(BridgeProtocol.crc16Ccitt(hello, 0, BridgeProtocol.SIZE_APP_HELLO - 2), helloCrc)

        val cmd = BridgeProtocol.encodeAppCommand(
            seq = 19,
            cmdId = BridgeProtocol.ACT_SET_WHEEL_MAP,
            argU8 = 1,
            argI16 = intArrayOf(2, 4, 1, -1),
            argF32 = floatArrayOf(0.45f, 1.8f, 0.03f)
        )
        assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, cmd.size)
        val cmdCrc = ByteBuffer.wrap(cmd).order(ByteOrder.LITTLE_ENDIAN)
            .getShort(BridgeProtocol.SIZE_APP_CMD_UP - 2).toInt() and 0xFFFF
        assertEquals(BridgeProtocol.crc16Ccitt(cmd, 0, BridgeProtocol.SIZE_APP_CMD_UP - 2), cmdCrc)
    }

    @Test
    fun streamFrameParser_reassemblesChunkedBleMtu20PacketsWithFakePrefixResync() {
        // Build a synthetic 84-byte 0x82 telemetry frame + 24-byte 0x83 ACK frame
        val tlmBuf = ByteBuffer.allocate(BridgeProtocol.SIZE_TELEMETRY_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        tlmBuf.put(BridgeProtocol.SOF0)
        tlmBuf.put(BridgeProtocol.SOF1)
        tlmBuf.put(BridgeProtocol.MSG_TELEMETRY_DOWN.toByte())
        tlmBuf.put(42.toByte())
        tlmBuf.putInt(88000) // uptime_ms
        tlmBuf.put(2.toByte()) // rlMode = Active
        tlmBuf.put(0.toByte()) // rlFault = None
        tlmBuf.put((BridgeProtocol.TLM_STATUS_ARMED or BridgeProtocol.TLM_STATUS_IMU_ONLINE).toByte())
        tlmBuf.put(0.toByte())
        tlmBuf.putShort(32767) // qw = 1
        tlmBuf.putShort(0)
        tlmBuf.putShort(0)
        tlmBuf.putShort(0)
        // Skip remaining zeros up to loop_hz @ offset 72
        tlmBuf.position(70)
        tlmBuf.put(65.toByte()) // torque_scale_pct
        tlmBuf.put(0.toByte())  // imu_axis_code
        tlmBuf.putShort(500)    // loop_hz
        tlmBuf.putShort(58)     // infer_last_us
        tlmBuf.putShort(74)     // infer_max_us
        tlmBuf.put(0x3F.toByte())
        tlmBuf.put(36.toByte())
        tlmBuf.put(200.toByte())
        tlmBuf.put(1.toByte())
        val tlmBytes = tlmBuf.array()
        val tlmCrc = BridgeProtocol.crc16Ccitt(tlmBytes, 0, BridgeProtocol.SIZE_TELEMETRY_DOWN - 2)
        tlmBuf.putShort(BridgeProtocol.SIZE_TELEMETRY_DOWN - 2, tlmCrc.toShort())

        val ackBuf = ByteBuffer.allocate(BridgeProtocol.SIZE_ACK_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        ackBuf.put(BridgeProtocol.SOF0)
        ackBuf.put(BridgeProtocol.SOF1)
        ackBuf.put(BridgeProtocol.MSG_ACK_DOWN.toByte())
        ackBuf.put(9.toByte())
        ackBuf.put(BridgeProtocol.ACT_RUN_BENCHMARK.toByte())
        ackBuf.put(BridgeProtocol.ACK_OK.toByte())
        ackBuf.putShort(52)
        ackBuf.putShort(58)
        ackBuf.putShort(71)
        ackBuf.putShort(100)
        ackBuf.putInt(0)
        ackBuf.putInt(0)
        val ackBytes = ackBuf.array()
        val ackCrc = BridgeProtocol.crc16Ccitt(ackBytes, 0, BridgeProtocol.SIZE_ACK_DOWN - 2)
        ackBuf.putShort(BridgeProtocol.SIZE_ACK_DOWN - 2, ackCrc.toShort())

        // Prepend corrupted fake SOF prefix [0x99, 0xA5, 0x5A, 0x83, 0x11] and feed in 20-byte BLE MTU-23 chunks
        val stream = byteArrayOf(0x99.toByte(), BridgeProtocol.SOF0, BridgeProtocol.SOF1, BridgeProtocol.MSG_ACK_DOWN.toByte(), 0x11) +
            tlmBytes + ackBytes

        val parser = StreamFrameParser()
        val decoded = mutableListOf<Any>()
        var offset = 0
        while (offset < stream.size) {
            val chunk = minOf(20, stream.size - offset)
            decoded.addAll(parser.feed(stream, offset, chunk))
            offset += chunk
        }

        assertEquals(2, decoded.size)
        val tlm = decoded[0] as TelemetryFrame
        assertEquals(42, tlm.seq)
        assertEquals(500, tlm.loopHz)
        assertEquals(58, tlm.inferLastUs)
        assertEquals(65, tlm.torqueScalePct)
        assertTrue(tlm.isArmed)

        val ack = decoded[1] as AckFrame
        assertEquals(9, ack.seq)
        assertEquals(58, ack.resultI16[1])

        val directTlm = BridgeProtocol.decodeTelemetry(stream, 5)
        assertNotNull(directTlm)
        assertEquals(42, directTlm!!.seq)
        val directAck = BridgeProtocol.decodeAck(stream, 5 + BridgeProtocol.SIZE_TELEMETRY_DOWN)
        assertNotNull(directAck)
        assertEquals(9, directAck!!.seq)
    }

    @Test
    fun cadLinkRotations_matchIndependentUrdfClosure() {
        // Reference from balance_chassis_description/scripts/closed_joint_states.py
        // --angles 0.425 -0.225 0.21 -0.15 0 0
        val left = WheelLegKinematics.solveLeft(0.425f, -0.225f)
        val right = WheelLegKinematics.solveRight(0.21f, -0.15f)
        assertTrue(left.valid && right.valid)
        assertEquals(-0.5389492f, left.couplerRelAngleRad, 0.0001f)
        assertEquals(-0.2919212f, right.couplerRelAngleRad, 0.0001f)
        assertEquals(0.5389492f, left.kneeRelAngleRad, 0.0001f)
        assertEquals(0.2919212f, right.kneeRelAngleRad, 0.0001f)
    }

    @Test
    fun wheelLegKinematics_matchesCadNominalStandAndCrouchPoses() {
        val cadZero = WheelLegKinematics.solveLeft(0f, 0f)
        assertTrue(cadZero.valid)
        assertEquals(0.2693f, cadZero.virtualLengthM, 0.002f)

        val nominal = WheelLegKinematics.solveLeft(0.425f, -0.225f)
        assertTrue(nominal.valid)
        assertEquals(0.3623f, nominal.virtualLengthM, 0.002f)
        assertTrue("Wheel must be below hip at nominal stand", nominal.wheelAxleW.upM < -0.34f)

        val rightNominal = WheelLegKinematics.solveRight(0.425f, -0.225f)
        assertTrue(rightNominal.valid)
        assertEquals(nominal.virtualLengthM, rightNominal.virtualLengthM, 0.003f)
    }

    @Test
    fun decodeTelemetryExt_viaChunkedStreamFrameParser_decodesAll96ByteFields() {
        val extBuf = ByteBuffer.allocate(BridgeProtocol.SIZE_TELEMETRY_EXT_DOWN)
            .order(ByteOrder.LITTLE_ENDIAN)
        extBuf.put(BridgeProtocol.SOF0)
        extBuf.put(BridgeProtocol.SOF1)
        extBuf.put(BridgeProtocol.MSG_TELEMETRY_EXT_DOWN.toByte())
        extBuf.put(0xAB.toByte()) // seq = 171
        extBuf.putInt(0x12345678) // uptime_ms
        // dq_hip_mrad_s[4] (negative & positive)
        extBuf.putShort(-1250)
        extBuf.putShort(2340)
        extBuf.putShort(-512)
        extBuf.putShort(890)
        // q_hip_target_mrad[4]
        extBuf.putShort(425)
        extBuf.putShort(-225)
        extBuf.putShort(410)
        extBuf.putShort(-240)
        // hip_temp_c[4], wheel_temp_c[2], hip_fault_state[4]
        extBuf.put(35.toByte())
        extBuf.put(38.toByte())
        extBuf.put(36.toByte())
        extBuf.put(41.toByte())
        extBuf.put(31.toByte())
        extBuf.put(33.toByte())
        extBuf.put(0.toByte())
        extBuf.put(1.toByte())
        extBuf.put(0.toByte())
        extBuf.put(2.toByte())
        // gimbal_yaw_mrad, gimbal_pitch_mrad, gimbal_dyaw_mrad_s, gimbal_dpitch_mrad_s
        extBuf.putShort(-314)
        extBuf.putShort(157)
        extBuf.putShort(1200)
        extBuf.putShort(-850)
        // gimbal_tau_cNm[2]
        extBuf.putShort(-145)
        extBuf.putShort(220)
        // head_imu_rpy_cdeg[3]
        extBuf.putShort(-1234)
        extBuf.putShort(567)
        extBuf.putShort(-8901)
        // rl_action_q14[6]
        val q14Values = shortArrayOf(-16384, 8192, -4096, 16384, 0, -12288)
        for (v in q14Values) extBuf.putShort(v)
        // l0_mm[2], v_est_mmps, stagger_tenth_mm
        extBuf.putShort(362)
        extBuf.putShort(358)
        extBuf.putShort(-450)
        extBuf.putShort(-65) // -6.5 mm
        // battery_mv, bus_current_cA, handoff_dwell_ms
        extBuf.putShort(24150.toShort())
        extBuf.putShort(-325) // -3.25 A regen
        extBuf.putShort(280.toShort())
        // standup_mode, standup_phase, chassis_mode, blend_weight_pct, guard_flags, active_keymap_id
        extBuf.put(StandupMode.LEGACY_DIRECT.id.toByte())
        extBuf.put(StandupPhase.BLEND.id.toByte())
        extBuf.put(ChassisMode.CROUCH.id.toByte())
        extBuf.put(75.toByte())
        val guardFlags = BridgeProtocol.GUARD_PITCH_OK or
            BridgeProtocol.GUARD_ROLL_OK or
            BridgeProtocol.GUARD_STAGGER_OK or
            BridgeProtocol.GUARD_HIP_DIFF_TRIPPED or
            BridgeProtocol.GUARD_GIMBAL_HOLD_ACTIVE
        extBuf.put(guardFlags.toByte())
        extBuf.put(3.toByte()) // active_keymap_id
        extBuf.putShort(0x8E6C.toShort()) // active_keymap_hash
        // reserved[8]
        for (i in 0 until 8) extBuf.put(0.toByte())

        val extBytes = extBuf.array()
        val extCrc = BridgeProtocol.crc16Ccitt(extBytes, 0, BridgeProtocol.SIZE_TELEMETRY_EXT_DOWN - 2)
        extBuf.putShort(BridgeProtocol.SIZE_TELEMETRY_EXT_DOWN - 2, extCrc.toShort())

        // Feed in 20-byte BLE MTU-23 chunks
        val parser = StreamFrameParser()
        val decoded = mutableListOf<Any>()
        var offset = 0
        while (offset < extBytes.size) {
            val chunk = minOf(20, extBytes.size - offset)
            decoded.addAll(parser.feed(extBytes, offset, chunk))
            offset += chunk
        }

        assertEquals(1, decoded.size)
        assertEquals(0L, parser.crcErrors)
        val ext = decoded[0] as TelemetryExtFrame
        assertEquals(171, ext.seq)
        assertEquals(0x12345678L, ext.uptimeMs)
        assertArrayEquals(floatArrayOf(-1.25f, 2.34f, -0.512f, 0.89f), ext.dqHipRadS, 0.0001f)
        assertArrayEquals(floatArrayOf(0.425f, -0.225f, 0.41f, -0.24f), ext.qHipTargetRad, 0.0001f)
        assertArrayEquals(intArrayOf(35, 38, 36, 41), ext.hipTempC)
        assertArrayEquals(intArrayOf(31, 33), ext.wheelTempC)
        assertArrayEquals(intArrayOf(0, 1, 0, 2), ext.hipFaultState)
        assertEquals(-0.314f, ext.gimbalYawRad, 0.0001f)
        assertEquals(0.157f, ext.gimbalPitchRad, 0.0001f)
        assertEquals(1.2f, ext.gimbalDyawRadS, 0.0001f)
        assertEquals(-0.85f, ext.gimbalDpitchRadS, 0.0001f)
        assertArrayEquals(floatArrayOf(-1.45f, 2.20f), ext.gimbalTauNm, 0.0001f)
        assertArrayEquals(floatArrayOf(-12.34f, 5.67f, -89.01f), ext.headImuRpyDeg, 0.001f)
        assertArrayEquals(floatArrayOf(-1.0f, 0.5f, -0.25f, 1.0f, 0.0f, -0.75f), ext.rlAction, 0.0001f)
        assertArrayEquals(floatArrayOf(0.362f, 0.358f), ext.l0M, 0.0001f)
        assertEquals(-0.45f, ext.vEstMps, 0.0001f)
        assertEquals(-6.5f, ext.staggerMm, 0.01f)
        assertEquals(24.15f, ext.batteryV, 0.001f)
        assertEquals(-3.25f, ext.busCurrentA, 0.001f)
        assertEquals(280, ext.handoffDwellMs)
        assertEquals(StandupMode.LEGACY_DIRECT.id, ext.standupMode)
        assertEquals(StandupPhase.BLEND.id, ext.standupPhase)
        assertEquals(ChassisMode.CROUCH.id, ext.chassisMode)
        assertEquals(75, ext.blendWeightPct)
        assertEquals(guardFlags, ext.guardFlags)
        assertEquals(3, ext.activeKeymapId)
        assertEquals(0x8E6C, ext.activeKeymapHash)

        assertTrue(ext.isPitchGateOk)
        assertTrue(ext.isRollGateOk)
        assertFalse(ext.isGyroGateOk)
        assertFalse(ext.isVelGateOk)
        assertFalse(ext.isHipNomGateOk)
        assertTrue(ext.isStaggerGateOk)
        assertTrue(ext.isHipDiffGuardTripped)
        assertTrue(ext.isGimbalHoldActive)
    }

    @Test
    fun decodeKeymapConfigDown_validatesFrameAndRejectsCorruptedCrc() {
        val buf = ByteBuffer.allocate(BridgeProtocol.SIZE_KEYMAP_CFG_DOWN)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.put(BridgeProtocol.SOF0)
        buf.put(BridgeProtocol.SOF1)
        buf.put(BridgeProtocol.MSG_KEYMAP_CFG_DOWN.toByte())
        buf.put(17.toByte()) // seq
        buf.put(2.toByte())  // preset_id
        buf.put(0x03.toByte()) // profile_flags
        for (i in 0 until 6) {
            buf.put((i + 1).toByte())
            buf.put((i * 4).toByte())
            buf.put(5.toByte())
            buf.put(100.toByte())
        }
        for (i in 0 until 12) {
            buf.putShort((1 shl i).toShort())
        }
        val raw = buf.array()
        val hash = BridgeProtocol.crc16Ccitt(raw, 4, 50)
        buf.putShort(54, hash.toShort())
        val crc = BridgeProtocol.crc16Ccitt(raw, 0, BridgeProtocol.SIZE_KEYMAP_CFG_DOWN - 2)
        buf.putShort(BridgeProtocol.SIZE_KEYMAP_CFG_DOWN - 2, crc.toShort())

        val decoded = BridgeProtocol.decodeKeymapConfigDown(raw)
        assertNotNull(decoded)
        assertEquals(17, decoded!!.seq)
        assertEquals(BridgeProtocol.SIZE_KEYMAP_CFG_DOWN, decoded.payload64.size)
        assertArrayEquals(raw, decoded.payload64)

        val parser = StreamFrameParser()
        val streamFrames = parser.feed(raw, 0, 20) + parser.feed(raw, 20, raw.size - 20)
        assertEquals(1, streamFrames.size)
        assertTrue(streamFrames[0] is KeymapWirePayload)

        // Corrupt a payload byte and verify CRC rejection
        val corrupted = raw.copyOf()
        corrupted[10] = (corrupted[10].toInt() xor 0x55).toByte()
        assertNull(BridgeProtocol.decodeKeymapConfigDown(corrupted))
        assertTrue(parser.feed(corrupted).isEmpty())
        assertTrue(parser.crcErrors > 0L)
    }

    @Test
    fun encodeAppCommand_v3Commands_haveValidFieldsAndCrc() {
        val commands = listOf(
            BridgeProtocol.encodeAppCommand(
                seq = 1,
                cmdId = BridgeProtocol.ACT_SET_STANDUP_MODE,
                argU8 = StandupMode.RL_UNIFIED_HEADLESS.id,
                argI16 = intArrayOf(1, 0, 0, 0),
                argF32 = floatArrayOf(0.012f, 0f, 0f)
            ),
            BridgeProtocol.encodeAppCommand(
                seq = 2,
                cmdId = BridgeProtocol.ACT_TRIGGER_RECOVERY,
                argU8 = 1
            ),
            BridgeProtocol.encodeAppCommand(
                seq = 3,
                cmdId = BridgeProtocol.ACT_SET_CHASSIS_MODE,
                argU8 = ChassisMode.SPIN.id
            ),
            BridgeProtocol.encodeAppCommand(
                seq = 4,
                cmdId = BridgeProtocol.ACT_PICO_GET_KEYMAP
            )
        )

        val expectedCmdIds = intArrayOf(
            BridgeProtocol.ACT_SET_STANDUP_MODE,
            BridgeProtocol.ACT_TRIGGER_RECOVERY,
            BridgeProtocol.ACT_SET_CHASSIS_MODE,
            BridgeProtocol.ACT_PICO_GET_KEYMAP
        )

        commands.forEachIndexed { idx, bytes ->
            assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, bytes.size)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(BridgeProtocol.SOF0, bb.get(0))
            assertEquals(BridgeProtocol.SOF1, bb.get(1))
            assertEquals(BridgeProtocol.MSG_APP_CMD_UP, bb.get(2).toInt() and 0xFF)
            assertEquals(idx + 1, bb.get(3).toInt() and 0xFF)
            assertEquals(expectedCmdIds[idx], bb.get(4).toInt() and 0xFF)
            val wireCrc = bb.getShort(BridgeProtocol.SIZE_APP_CMD_UP - 2).toInt() and 0xFFFF
            assertEquals(BridgeProtocol.crc16Ccitt(bytes, 0, BridgeProtocol.SIZE_APP_CMD_UP - 2), wireCrc)
        }

        assertEquals(0x23, BridgeProtocol.ACT_PICO_ENTER_BOOTSEL)
        assertEquals(0x24, BridgeProtocol.ACT_PICO_GET_KEYMAP)
        assertEquals("起身超时 (StandupTimeout)", BridgeProtocol.rlFaultName(7))
        assertEquals("CAN 发送失败 (CanTxFailed)", BridgeProtocol.rlFaultName(8))
        assertTrue(BridgeProtocol.ackStatusMessage(BridgeProtocol.ACK_ERR_SENSOR_OFFLINE, BridgeProtocol.ACK_DETAIL_IMU_OFFLINE).contains("0x100"))
        assertTrue(BridgeProtocol.ackStatusMessage(BridgeProtocol.ACK_ERR_SENSOR_OFFLINE, BridgeProtocol.ACK_DETAIL_STOP_INCOMPLETE).contains("0x200"))

        assertEquals(StandupMode.RL_UNIFIED_HEADLESS, StandupMode.fromId(0))
        assertEquals(StandupMode.LQR_HEADLESS, StandupMode.fromId(1))
        assertEquals(StandupMode.RL_UNIFIED_FULL, StandupMode.fromId(2))
        assertEquals(StandupMode.LQR_TO_RL_FULL, StandupMode.fromId(3))
        assertEquals(StandupMode.LEGACY_DIRECT, StandupMode.fromId(4))
        assertEquals(StandupMode.RL_UNIFIED_HEADLESS, StandupMode.fromId(99))
        assertEquals(StandupPhase.RECOVERY, StandupPhase.fromId(5))
        assertEquals(StandupPhase.IDLE, StandupPhase.fromId(-1))
        assertEquals(ChassisMode.SPIN, ChassisMode.fromId(1))
        assertEquals(ChassisMode.FOLLOW, ChassisMode.fromId(42))
    }

    @Test
    fun hipDiagClearAndIdlePoll_encodeCommandsAndDecodeAcks() {
        fun buildAck(seq: Int, cmdId: Int, status: Int, result: IntArray, detail: Int = 0): ByteArray {
            val bb = ByteBuffer.allocate(BridgeProtocol.SIZE_ACK_DOWN).order(ByteOrder.LITTLE_ENDIAN)
            bb.put(BridgeProtocol.SOF0)
            bb.put(BridgeProtocol.SOF1)
            bb.put(BridgeProtocol.MSG_ACK_DOWN.toByte())
            bb.put((seq and 0xFF).toByte())
            bb.put((cmdId and 0xFF).toByte())
            bb.put((status and 0xFF).toByte())
            for (i in 0 until 4) bb.putShort((if (i < result.size) result[i] else 0).toShort())
            bb.putInt(detail)
            bb.putInt(0)
            val raw = bb.array()
            val crc = BridgeProtocol.crc16Ccitt(raw, 0, BridgeProtocol.SIZE_ACK_DOWN - 2)
            bb.putShort(BridgeProtocol.SIZE_ACK_DOWN - 2, crc.toShort())
            return raw
        }

        // Verify locked constants and sync metadata
        assertEquals(0x13, BridgeProtocol.ACT_READ_HIP_DIAG)
        assertEquals(0x14, BridgeProtocol.ACT_ZERO_HIPS_MEASURED)
        assertEquals(0x15, BridgeProtocol.ACT_CLEAR_HIP_ERROR)
        assertEquals(0x16, BridgeProtocol.ACT_SET_IDLE_HIP_POLL)
        assertEquals("v6.3 v4.1 · P4 · 零PID连续巡航", BridgeProtocol.FIRMWARE_SYNC_TAG)
        assertEquals("FDCAN1 · 4×Mi Hips (ID2..5 / 0x006)", BridgeProtocol.BUS_FDCAN1_SUMMARY)
        assertEquals(
            "FDCAN2 · 2×M3508 (0x202/0x204) + M2006 ID5 (0x205/0x1FF)",
            BridgeProtocol.BUS_FDCAN2_SUMMARY
        )

        // Verify 0x13 / 0x15 / 0x16 command encodings (length, operands, zero padding, CRC)
        val diagCmd = BridgeProtocol.encodeAction(seq = 10, cmdId = BridgeProtocol.ACT_READ_HIP_DIAG, argU8 = 8)
        val clearCmd = BridgeProtocol.encodeAction(seq = 11, cmdId = BridgeProtocol.ACT_CLEAR_HIP_ERROR, argU8 = 2)
        val pollCmd = BridgeProtocol.encodeAppCommand(
            seq = 12,
            cmdId = BridgeProtocol.ACT_SET_IDLE_HIP_POLL,
            argU8 = 0x0F,
            argI16 = intArrayOf(5000, 20, 0, 0)
        )

        listOf(diagCmd to 0x13, clearCmd to 0x15, pollCmd to 0x16).forEachIndexed { idx, (bytes, expectedCmd) ->
            assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, bytes.size)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(BridgeProtocol.SOF0, bb.get(0))
            assertEquals(BridgeProtocol.SOF1, bb.get(1))
            assertEquals(BridgeProtocol.MSG_APP_CMD_UP, bb.get(2).toInt() and 0xFF)
            assertEquals(10 + idx, bb.get(3).toInt() and 0xFF)
            assertEquals(expectedCmd, bb.get(4).toInt() and 0xFF)
            val wireCrc = bb.getShort(BridgeProtocol.SIZE_APP_CMD_UP - 2).toInt() and 0xFFFF
            assertEquals(BridgeProtocol.crc16Ccitt(bytes, 0, BridgeProtocol.SIZE_APP_CMD_UP - 2), wireCrc)
        }
        assertEquals(8, diagCmd[5].toInt() and 0xFF)
        assertEquals(2, clearCmd[5].toInt() and 0xFF)
        val pollBuf = ByteBuffer.wrap(pollCmd).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x0F, pollBuf.get(5).toInt() and 0xFF)
        assertEquals(5000, pollBuf.getShort(6).toInt())
        assertEquals(20, pollBuf.getShort(8).toInt())
        assertEquals(0, pollBuf.getShort(10).toInt())
        assertEquals(0, pollBuf.getShort(12).toInt())

        // Verify labels
        assertEquals("读取髋关节/CAN 诊断", BridgeProtocol.cmdName(BridgeProtocol.ACT_READ_HIP_DIAG))
        assertEquals("实测/竖直小腿髋关节归零", BridgeProtocol.actionLabel(BridgeProtocol.ACT_ZERO_HIPS_MEASURED))
        assertEquals("清除单髋电机故障 (MIT 0xFB)", BridgeProtocol.cmdName(BridgeProtocol.ACT_CLEAR_HIP_ERROR))
        val clearBlockedMsg = BridgeProtocol.formatCommandAckMessage(
            cmdId = BridgeProtocol.ACT_CLEAR_HIP_ERROR,
            status = BridgeProtocol.ACK_ERR_UNSUPPORTED,
            resultI16 = IntArray(4),
            detailU32 = 0x1501L
        )
        assertTrue(clearBlockedMsg, clearBlockedMsg.contains("0x1501") && clearBlockedMsg.contains("在线且健康"))

        // Verify 0x14 rejection detail bit decoding, level gate & Sector 7 Flash persistence ACK formatting
        val notStatHipXy = BridgeProtocol.formatMeasuredZeroRejectReason(BridgeProtocol.ACK_ERR_NOT_STATIONARY, 0x11L)
        assertTrue(notStatHipXy, notStatHipXy.contains("髋关节抖动") && notStatHipXy.contains("机身俯仰/横滚超限") && notStatHipXy.contains("0x11"))
        val notStatSkewGyroZ = BridgeProtocol.formatMeasuredZeroRejectReason(BridgeProtocol.ACK_ERR_NOT_STATIONARY, 0x0EL)
        assertTrue(notStatSkewGyroZ, notStatSkewGyroZ.contains("四髋采样时间差过大") && notStatSkewGyroZ.contains("机体角速度超限") && notStatSkewGyroZ.contains("机身Z倾角超限"))
        assertTrue(BridgeProtocol.isVerticalShinLevelOk(floatArrayOf(0.04908f, 0.02555f, 0.99847f)))
        assertFalse(BridgeProtocol.isVerticalShinLevelOk(floatArrayOf(0.095f, 0f, 0.9955f)))
        assertFalse(BridgeProtocol.isVerticalShinLevelOk(floatArrayOf(0f, 0f, 0.990f)))
        val imuOffline = BridgeProtocol.formatMeasuredZeroRejectReason(BridgeProtocol.ACK_ERR_SENSOR_OFFLINE, 0x10L)
        assertTrue(imuOffline, imuOffline.contains("IMU 离线") && imuOffline.contains("0x10"))
        val persistedMsg = BridgeProtocol.formatCommandAckMessage(
            cmdId = BridgeProtocol.ACT_ZERO_HIPS_MEASURED,
            status = BridgeProtocol.ACK_OK,
            resultI16 = intArrayOf(-1524, 4071, -109, -38),
            detailU32 = 0L,
            reservedU32 = BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK
        )
        assertTrue(persistedMsg, persistedMsg.contains("Sector 7 Flash") && persistedMsg.contains("持久化"))
        val flashErrMsg = BridgeProtocol.formatCommandAckMessage(
            cmdId = BridgeProtocol.ACT_ZERO_HIPS_MEASURED,
            status = BridgeProtocol.ACK_OK,
            resultI16 = intArrayOf(-1524, 4071, -109, -38),
            detailU32 = 0L,
            reservedU32 = BridgeProtocol.ZERO_MEASURED_RES_PERSIST_ERR
        )
        assertTrue(flashErrMsg, flashErrMsg.contains("写入失败") && flashErrMsg.contains("RAM"))
        assertEquals("设置失能髋关节轮询租约", BridgeProtocol.actionLabel(BridgeProtocol.ACT_SET_IDLE_HIP_POLL))

        // Verify ACK wire decode and formatted status messages
        val diagOk = requireNotNull(BridgeProtocol.decodeAck(buildAck(10, 0x13, BridgeProtocol.ACK_OK, intArrayOf(0, 0, 0, 0))))
        assertTrue(diagOk.isOk)
        assertTrue(diagOk.statusMessage.contains("0x85"))

        val diagBad = requireNotNull(BridgeProtocol.decodeAck(buildAck(10, 0x13, BridgeProtocol.ACK_ERR_INVALID_ARG, intArrayOf())))
        assertFalse(diagBad.isOk)
        assertTrue(diagBad.statusMessage.contains("0..60"))

        val clearOk = requireNotNull(BridgeProtocol.decodeAck(buildAck(11, 0x15, BridgeProtocol.ACK_OK, intArrayOf(2, 4, 1, 0))))
        assertTrue(clearOk.isOk)
        assertTrue(clearOk.statusMessage.contains("RF"))
        assertTrue(clearOk.statusMessage.contains("ID4"))
        assertTrue(clearOk.statusMessage.contains("FDCAN1"))

        val clearArmed = requireNotNull(BridgeProtocol.decodeAck(buildAck(11, 0x15, BridgeProtocol.ACK_ERR_ARMED, intArrayOf())))
        assertFalse(clearArmed.isOk)
        assertTrue(clearArmed.statusMessage.contains("0xFB"))

        val pollOk = requireNotNull(BridgeProtocol.decodeAck(buildAck(12, 0x16, BridgeProtocol.ACK_OK, intArrayOf(0x0F, 5000, 20, 0))))
        assertTrue(pollOk.isOk)
        assertTrue(pollOk.statusMessage.contains("mask=0xF"))
        assertTrue(pollOk.statusMessage.contains("5000ms"))
        assertTrue(pollOk.statusMessage.contains("20ms"))

        val pollBad = requireNotNull(BridgeProtocol.decodeAck(buildAck(12, 0x16, BridgeProtocol.ACK_ERR_INVALID_ARG, intArrayOf())))
        assertFalse(pollBad.isOk)
        assertTrue(pollBad.statusMessage.contains("duration"))
    }

    @Test
    fun vNext_cliTx0x05_encodes64ByteMirroredChunksWithCrc() {
        val longLine = "rl profile p2 && echo " + "0123456789".repeat(6)
        val frames = BridgeProtocol.encodeCliLineFrames(startSeq = 254, commandLine = longLine)
        assertEquals(2, frames.size)
        for ((idx, raw) in frames.withIndex()) {
            assertEquals(BridgeProtocol.SIZE_CLI_TX_UP, raw.size)
            assertEquals(BridgeProtocol.SOF0, raw[0])
            assertEquals(BridgeProtocol.SOF1, raw[1])
            assertEquals(BridgeProtocol.MSG_CLI_TX_UP, raw[2].toInt() and 0xFF)
            assertEquals((254 + idx) and 0xFF, raw[3].toInt() and 0xFF)
            val len = raw[4].toInt() and 0xFF
            assertTrue(len in 1..BridgeProtocol.CLI_TX_MAX_CHUNK)
            for (i in (5 + len) until 62) {
                assertEquals("unused tail byte $i must be zero", 0, raw[i].toInt())
            }
            val wireCrc = (raw[62].toInt() and 0xFF) or ((raw[63].toInt() and 0xFF) shl 8)
            assertEquals(BridgeProtocol.crc16Ccitt(raw, 0, 62), wireCrc)
        }
        assertEquals(64, BridgeProtocol.expectedFrameSize(BridgeProtocol.MSG_CLI_TX_UP))
    }

    @Test
    fun vNext_safeProfile0x18_buzzer0x19_picoVersion0x25_matchContractAndSimulator() {
        // Strict zero-padding checks on encoders
        val p2Cmd = BridgeProtocol.encodeSetSafeProfile(seq = 1, profileIdx = 2)
        assertEquals(BridgeProtocol.SIZE_APP_CMD_UP, p2Cmd.size)
        assertEquals(0x18, p2Cmd[4].toInt() and 0xFF)
        assertEquals(2, p2Cmd[5].toInt() and 0xFF)
        for (i in 6..25) assertEquals(0, p2Cmd[i].toInt())

        val muteCmd = BridgeProtocol.encodeBuzzerCfg(seq = 2, op = BridgeProtocol.BUZZER_OP_MUTE)
        assertEquals(0x19, muteCmd[4].toInt() and 0xFF)
        assertEquals(2, muteCmd[5].toInt() and 0xFF)
        for (i in 6..25) assertEquals(0, muteCmd[i].toInt())

        val testToneCmd = BridgeProtocol.encodeBuzzerCfg(seq = 3, op = BridgeProtocol.BUZZER_OP_TEST, toneId = 7)
        assertEquals(3, testToneCmd[5].toInt() and 0xFF)
        assertEquals(7, testToneCmd[6].toInt() and 0xFF)
        for (i in 8..25) assertEquals(0, testToneCmd[i].toInt())

        val verCmd = BridgeProtocol.encodePicoGetVersion(seq = 4)
        assertEquals(0x25, verCmd[4].toInt() and 0xFF)
        for (i in 5..25) assertEquals(0, verCmd[i].toInt())

        // Verify DemoSimulator responses for 0x18, 0x19, 0x25, and 0x05 CLI
        val frames = LinkedBlockingQueue<ParsedDownlinkFrame>()
        val sim = DemoSimulatorTransport(object : TransportListener {
            override fun onConnectionChanged(connected: Boolean, message: String) {}
            override fun onDownlinkFrame(frame: ParsedDownlinkFrame) { frames.offer(frame) }
        })
        fun awaitAck(cmdId: Int, seq: Int): AckFrame {
            val deadline = System.currentTimeMillis() + 1500L
            while (System.currentTimeMillis() < deadline) {
                val f = frames.poll(100, TimeUnit.MILLISECONDS)
                if (f is AckFrame && f.cmdId == cmdId && f.seq == seq) return f
            }
            throw AssertionError("Timed out waiting for ACK cmd=0x${cmdId.toString(16)} seq=$seq")
        }

        // 0x18 p1 raw limits (1000/150 cNm even though torque_scale_pct=35)
        sim.sendCommand(BridgeProtocol.encodeSetSafeProfile(seq = 10, profileIdx = 1))
        val p1Ack = awaitAck(0x18, 10)
        assertTrue(p1Ack.isOk)
        assertEquals(1, p1Ack.resultI16[0])
        assertEquals(1000, p1Ack.resultI16[2])
        assertEquals(150, p1Ack.resultI16[3])

        // 0x18 p2 raw limits (1250/300 cNm, 1995/3687 cdeg)
        sim.sendCommand(BridgeProtocol.encodeSetSafeProfile(seq = 11, profileIdx = 2))
        val p2Ack = awaitAck(0x18, 11)
        assertTrue(p2Ack.isOk)
        assertEquals(1250, p2Ack.resultI16[2])
        assertEquals(300, p2Ack.resultI16[3])
        assertEquals(1995L, p2Ack.reservedU32 and 0xFFFFL)
        assertEquals(3687L, (p2Ack.reservedU32 ushr 16) and 0xFFFFL)
        assertTrue(p2Ack.statusMessage.contains("12.50"))
        assertTrue(p2Ack.statusMessage.contains("19.95"))
        assertTrue(p2Ack.statusMessage.contains("36.87"))

        // 0x18 rejects non-zero bytes[6..25] (e.g. -0.0f)
        val badNegZero = BridgeProtocol.encodeAppCommand(
            seq = 12,
            cmdId = 0x18,
            argU8 = 2,
            argF32 = floatArrayOf(-0.0f, 0f, 0f)
        )
        sim.sendCommand(badNegZero)
        val badAck = awaitAck(0x18, 12)
        assertEquals(BridgeProtocol.ACK_ERR_INVALID_ARG, badAck.status)

        // 0x19 mute / test / query
        sim.sendCommand(BridgeProtocol.encodeBuzzerCfg(seq = 13, op = BridgeProtocol.BUZZER_OP_MUTE))
        val mAck = awaitAck(0x19, 13)
        assertTrue(mAck.isOk)
        assertEquals(1, mAck.resultI16[0])
        assertEquals(1, mAck.resultI16[3])

        sim.sendCommand(BridgeProtocol.encodeBuzzerCfg(seq = 14, op = BridgeProtocol.BUZZER_OP_TEST, toneId = 5))
        val tAck = awaitAck(0x19, 14)
        assertTrue(tAck.isOk)
        assertEquals(5, tAck.resultI16[2])

        // 0x25 Pico version
        sim.sendCommand(BridgeProtocol.encodePicoGetVersion(seq = 15))
        val vAck = awaitAck(0x25, 15)
        assertTrue(vAck.isOk)
        assertEquals(3, vAck.resultI16[0])
        assertEquals(3, vAck.resultI16[1])
        assertEquals(4, vAck.resultI16[3])
        assertTrue((vAck.reservedU32 and BridgeProtocol.PICO_CAP_CLI_0X05) != 0L)
        assertTrue((vAck.reservedU32 and BridgeProtocol.PICO_CAP_PROFILE_0X18) != 0L)
        assertTrue(vAck.statusMessage.contains("CLI·PROF"))

        // 0x18 rejected when armed
        sim.sendCommand(BridgeProtocol.encodeAction(seq = 16, cmdId = BridgeProtocol.ACT_ARM_TELEOP, argU8 = 1))
        assertTrue(awaitAck(BridgeProtocol.ACT_ARM_TELEOP, 16).isOk)
        sim.sendCommand(BridgeProtocol.encodeSetSafeProfile(seq = 17, profileIdx = 2))
        assertEquals(BridgeProtocol.ACK_ERR_ARMED, awaitAck(0x18, 17).status)
        sim.stop()
    }
}
