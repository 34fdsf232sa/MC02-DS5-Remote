package com.mc02.balance

import com.mc02.balance.kinematics.ImuAxisSolver
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.StreamFrameParser
import com.mc02.balance.protocol.TelemetryFrame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

class BridgeProtocolAndKinematicsTest {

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
    }

    @Test
    fun imuAxisSolver_roundTripsAll48States_andSolvesAll24ProperRotationsFromTwoPoses() {
        val all = ImuAxisSolver.all48Configs()
        assertEquals(48, all.size)
        assertEquals(24, ImuAxisSolver.allProperRightHandedConfigs().size)

        val g = 9.81f
        val pitchRad = Math.toRadians(35.0).toFloat()
        // In body frame: level = [0, 0, +g]; nose pitched down (+pitch about +Y) -> [-g*sin(p), 0, +g*cos(p)]
        val bodyLevel = floatArrayOf(0f, 0f, g)
        val bodyNoseDown = floatArrayOf(-g * sin(pitchRad), 0f, g * kotlin.math.cos(pitchRad))

        for (trueCfg in ImuAxisSolver.allProperRightHandedConfigs()) {
            val sensorPose1 = trueCfg.unmapBodyToSensor(bodyLevel)
            val sensorPose2 = trueCfg.unmapBodyToSensor(bodyNoseDown)
            val solved = ImuAxisSolver.solveFromTwoPoses(sensorPose1, sensorPose2)
            assertTrue("Failed for ${trueCfg.formatLabel()}: ${solved.message}", solved.ok)
            assertNotNull(solved.config)
            assertEquals(trueCfg.code, solved.config!!.code)
            assertArrayEquals(trueCfg.axis, solved.config!!.axis)
            assertArrayEquals(trueCfg.sign, solved.config!!.sign)
        }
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
}
