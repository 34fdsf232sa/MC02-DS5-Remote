package com.mc02.balance.transport

import com.mc02.balance.kinematics.ImuAxisSolver
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.TelemetryFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Built-in 50 Hz closed-loop wheel-leg physics & protocol simulator.
 * Allows pit crews to rehearse the entire 5-step calibration workflow, 3D quaternion attitude HUD,
 * CAD multi-bar leg kinematics, and 60 fps oscilloscope without live hardware.
 */
class DemoSimulatorTransport(
    private val listener: TransportListener
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var simJob: Job? = null

    @Volatile
    private var armed = false
    @Volatile
    private var fullModel = false
    @Volatile
    private var pureTorqueMit = false
    @Volatile
    private var torqueScale = 0.60f
    @Volatile
    private var imuAxisCode = 0
    @Volatile
    private var leftEsc = 2
    @Volatile
    private var rightEsc = 4
    @Volatile
    private var leftSign = 1
    @Volatile
    private var rightSign = -1
    @Volatile
    private var macLocked = true
    @Volatile
    private var timedRunEndMs = 0L
    @Volatile
    private var timedVx = 0f
    @Volatile
    private var timedWz = 0f
    @Volatile
    private var timedDz = 0f

    private val hipOffsets = BridgeProtocol.PRESET_HIP_OFFSETS_RAD.copyOf()
    private val hipSigns = floatArrayOf(-1f, -1f, 1f, 1f)

    fun start() {
        stop()
        listener.onConnectionChanged(true, "离线物理仿真已启动 (50 Hz 闭环轮腿动力学)")
        simJob = scope.launch {
            val t0 = System.currentTimeMillis()
            var seq = 0
            var bridgeSeq = 0
            while (isActive) {
                val now = System.currentTimeMillis()
                val tSec = (now - t0) * 0.001f

                if (timedRunEndMs in 1..now) {
                    timedRunEndMs = 0L
                    armed = false
                }
                val inTimedRun = timedRunEndMs > now
                val deadman = armed && !inTimedRun && ((tSec.toInt() / 4) % 2 == 0)
                val active = armed && (inTimedRun || deadman)

                // Smooth simulated attitude & leg breathing oscillation
                val rollRad = if (active) 0.04f * sin(tSec * 1.9f) else 0.015f * sin(tSec * 0.7f)
                val pitchRad = if (active) 0.06f * sin(tSec * 2.6f) else 0.02f * cos(tSec * 0.8f)
                val yawRad = 0.35f * sin(tSec * 0.45f)

                val q = eulerToQuat(rollRad, pitchRad, yawRad)
                val upX = 2f * (q[1] * q[3] - q[0] * q[2])
                val upY = 2f * (q[2] * q[3] + q[0] * q[1])
                val upZ = 1f - 2f * (q[1] * q[1] + q[2] * q[2])

                val squatWave = if (active) 0.14f * sin(tSec * 2.1f) else 0.04f * sin(tSec * 0.9f)
                val qHip = floatArrayOf(
                    0.425f + squatWave,
                    -0.225f - squatWave * 0.85f,
                    0.425f + squatWave,
                    -0.225f - squatWave * 0.85f
                )
                val pRaw = FloatArray(4) { i -> hipOffsets[i] + hipSigns[i] * qHip[i] }
                val tauHip = if (active) {
                    floatArrayOf(
                        (5.2f + 1.8f * sin(tSec * 2.1f)) * torqueScale,
                        (-5.7f - 1.9f * sin(tSec * 2.1f)) * torqueScale,
                        (5.2f + 1.7f * sin(tSec * 2.1f)) * torqueScale,
                        (-5.7f - 1.8f * sin(tSec * 2.1f)) * torqueScale
                    )
                } else {
                    FloatArray(4)
                }
                val wheelBase = if (active) 4.8f * cos(tSec * 2.6f) + (if (inTimedRun) timedVx * 10f else 0f) else 0.4f * sin(tSec * 1.4f)
                val dqWheel = floatArrayOf(wheelBase, wheelBase - 0.6f * sin(tSec * 1.1f))
                val tauWheel = if (active) {
                    floatArrayOf(0.85f * sin(tSec * 2.6f) * torqueScale, 0.82f * sin(tSec * 2.6f) * torqueScale)
                } else {
                    FloatArray(2)
                }

                var sFlags = BridgeProtocol.TLM_STATUS_IMU_ONLINE or
                    BridgeProtocol.TLM_STATUS_HIPS_ONLINE or
                    BridgeProtocol.TLM_STATUS_WHEELS_ONLINE or
                    BridgeProtocol.TLM_STATUS_DS5_ONLINE
                if (armed) sFlags = sFlags or BridgeProtocol.TLM_STATUS_ARMED
                if (active) sFlags = sFlags or BridgeProtocol.TLM_STATUS_HW_ENABLED
                if (deadman) sFlags = sFlags or BridgeProtocol.TLM_STATUS_DS5_DEADMAN
                if (fullModel) sFlags = sFlags or BridgeProtocol.TLM_STATUS_FULL_MODEL

                var cFlags = (((leftEsc - 1) and 0x03) shl BridgeProtocol.TLM_CFG_WL_ESC_SHIFT) or
                    (((rightEsc - 1) and 0x03) shl BridgeProtocol.TLM_CFG_WR_ESC_SHIFT)
                if (pureTorqueMit) cFlags = cFlags or BridgeProtocol.TLM_CFG_PURE_TORQUE
                if (leftSign < 0) cFlags = cFlags or BridgeProtocol.TLM_CFG_WL_SIGN_NEG
                if (rightSign < 0) cFlags = cFlags or BridgeProtocol.TLM_CFG_WR_SIGN_NEG

                val frame = TelemetryFrame(
                    seq = seq and 0xFF,
                    uptimeMs = now - t0,
                    rlMode = if (active) 2 else 0,
                    rlFault = 0,
                    statusFlags = sFlags,
                    configFlags = cFlags,
                    qw = q[0],
                    qx = q[1],
                    qy = q[2],
                    qz = q[3],
                    rollDeg = Math.toDegrees(rollRad.toDouble()).toFloat(),
                    pitchDeg = Math.toDegrees(pitchRad.toDouble()).toFloat(),
                    yawDeg = Math.toDegrees(yawRad.toDouble()).toFloat(),
                    upInBody = floatArrayOf(upX, upY, upZ),
                    gyroRadS = floatArrayOf(
                        0.08f * cos(tSec * 1.9f),
                        0.15f * cos(tSec * 2.6f),
                        0.15f * cos(tSec * 0.45f)
                    ),
                    accMps2 = floatArrayOf(upX * 9.81f, upY * 9.81f, upZ * 9.81f),
                    qHipRad = qHip,
                    pHipRawRad = pRaw,
                    tauHipNm = tauHip,
                    dqWheelRadS = dqWheel,
                    tauWheelNm = tauWheel,
                    cmdVxMps = if (inTimedRun) timedVx else if (active) 0.35f * sin(tSec * 0.8f) else 0f,
                    cmdWzRadS = if (inTimedRun) timedWz else 0f,
                    cmdDzM = if (inTimedRun) timedDz else 0f,
                    torqueScalePct = (torqueScale * 100f).roundToInt(),
                    imuAxisCode = imuAxisCode,
                    loopHz = 500,
                    inferLastUs = if (fullModel) 63 else 57,
                    inferMaxUs = if (fullModel) 81 else 73,
                    motorOnlineMask = 0x3F,
                    maxMotorTempC = 34,
                    ds5Battery = 212,
                    linkMeta = 1,
                    leftWheelEscId = leftEsc,
                    rightWheelEscId = rightEsc,
                    leftWheelSign = leftSign,
                    rightWheelSign = rightSign
                )
                listener.onDownlinkFrame(frame)

                if (seq % 10 == 0) {
                    var bFlags = BridgeProtocol.BRIDGE_FLAG_BT_CONNECTED or
                        BridgeProtocol.BRIDGE_FLAG_MC02_ALIVE or
                        BridgeProtocol.BRIDGE_FLAG_WIFI_AP_UP
                    if (deadman) bFlags = bFlags or BridgeProtocol.BRIDGE_FLAG_DEADMAN_L1
                    if (macLocked) bFlags = bFlags or BridgeProtocol.BRIDGE_FLAG_MAC_LOCKED
                    listener.onDownlinkFrame(
                        BridgeStatusFrame(
                            seq = bridgeSeq++ and 0xFF,
                            picoUptimeMs = now - t0,
                            bridgeFlags = bFlags,
                            ds5Battery = 212,
                            ds5Mac = "E8:47:3A:91:C2:15",
                            lx = 0.05f * sin(tSec),
                            ly = if (deadman) 0.30f * sin(tSec * 0.8f) else 0f,
                            rx = 0.12f * cos(tSec * 0.6f),
                            ry = 0f,
                            l2 = 0.10f,
                            r2 = 0.25f,
                            buttons = if (deadman) BridgeProtocol.BTN_L1 else 0,
                            mc02RxFramesLo = seq and 0xFFFF,
                            uartTxFramesLo = (seq * 2) and 0xFFFF
                        )
                    )
                }

                seq++
                delay(20L)
            }
        }
    }

    fun sendCommand(raw: ByteArray) {
        if (raw.size < BridgeProtocol.SIZE_APP_CMD_UP) return
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val seq = buf.get(3).toInt() and 0xFF
        val cmdId = buf.get(4).toInt() and 0xFF
        val argU8 = buf.get(5).toInt() and 0xFF
        buf.position(6)
        val argI16 = IntArray(4) { buf.short.toInt() }
        val argF32 = FloatArray(3) { buf.float }

        scope.launch {
            delay(18L)
            val ack = handleSimulatedCommand(seq, cmdId, argU8, argI16, argF32)
            listener.onDownlinkFrame(ack)
        }
    }

    private fun handleSimulatedCommand(
        seq: Int,
        cmdId: Int,
        argU8: Int,
        argI16: IntArray,
        argF32: FloatArray
    ): AckFrame {
        return when (cmdId) {
            BridgeProtocol.ACT_EMERGENCY_STOP -> {
                armed = false
                timedRunEndMs = 0L
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, IntArray(4), 0L)
            }
            BridgeProtocol.ACT_PING_SENSORS -> {
                val offs = IntArray(4) { (hipOffsets[it] * 1000f).roundToInt() }
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, offs, 0x3FL)
            }
            BridgeProtocol.ACT_CALIBRATE_IMU -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf(0, 0, 981, 1), 0L)
            }
            BridgeProtocol.ACT_SET_IMU_AXIS_MAP -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                if (ImuAxisSolver.unpack(argU8) == null) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                imuAxisCode = argU8
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf(0, 0, 981, 1), 0L)
            }
            BridgeProtocol.ACT_ZERO_HIPS_NOMINAL -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                val offs = IntArray(4) { (hipOffsets[it] * 1000f).roundToInt() }
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, offs, 0L)
            }
            BridgeProtocol.ACT_ZERO_HIPS_PRESET -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                for (i in 0..3) {
                    hipOffsets[i] = if (argU8 == 0) BridgeProtocol.PRESET_HIP_OFFSETS_RAD[i] else 0f
                }
                val offs = IntArray(4) { (hipOffsets[it] * 1000f).roundToInt() }
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, offs, 0L)
            }
            BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                for (i in 0..3) hipOffsets[i] = argI16[i] * 0.001f
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, argI16.copyOf(), 0L)
            }
            BridgeProtocol.ACT_SET_WHEEL_MAP -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                if (argI16[0] !in 1..4 || argI16[1] !in 1..4 || argI16[0] == argI16[1]) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                leftEsc = argI16[0]
                rightEsc = argI16[1]
                leftSign = if (argI16[2] >= 0) 1 else -1
                rightSign = if (argI16[3] >= 0) 1 else -1
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, argI16.copyOf(), 0L)
            }
            BridgeProtocol.ACT_SET_MODEL_AND_MIT -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                fullModel = (argU8 and 0x01) != 0
                pureTorqueMit = (argU8 and 0x02) != 0
                AckFrame(
                    seq,
                    cmdId,
                    BridgeProtocol.ACK_OK,
                    intArrayOf(if (fullModel) 1 else 0, if (pureTorqueMit) 1 else 0, 0, 0),
                    0L
                )
            }
            BridgeProtocol.ACT_SET_TORQUE_SCALE -> {
                torqueScale = argF32[0].coerceIn(0f, 1f)
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf((torqueScale * 100f).roundToInt(), 0, 0, 0), 0L)
            }
            BridgeProtocol.ACT_SET_TELEOP_LIMITS -> {
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, IntArray(4), 0L)
            }
            BridgeProtocol.ACT_ARM_TELEOP -> {
                armed = argU8 != 0
                if (!armed) timedRunEndMs = 0L
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf(if (armed) 1 else 0, 0, 0, 0), 0L)
            }
            BridgeProtocol.ACT_TIMED_RUN -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                val dur = argI16[0].coerceIn(500, 15000)
                timedVx = argF32[0]
                timedWz = argF32[1]
                timedDz = argF32[2]
                timedRunEndMs = System.currentTimeMillis() + dur
                armed = true
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf(dur, 0, 0, 0), 0L)
            }
            BridgeProtocol.ACT_RUN_BENCHMARK -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                val res = if (fullModel) intArrayOf(56, 63, 79, argI16[0]) else intArrayOf(51, 57, 72, argI16[0])
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, res, 0L)
            }
            BridgeProtocol.ACT_PICO_RUMBLE_LED_TEST -> {
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, argI16.copyOf(), 0L)
            }
            BridgeProtocol.ACT_PICO_LOCK_DS5_MAC -> {
                macLocked = argU8 != 0
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf(if (macLocked) 1 else 0, 0, 0, 0), 0L)
            }
            BridgeProtocol.ACT_PICO_FORGET_BT_KEYS -> {
                macLocked = false
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, IntArray(4), 0L)
            }
            else -> AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_UNSUPPORTED, IntArray(4), 0L)
        }
    }

    fun stop() {
        simJob?.cancel()
        simJob = null
    }

    private fun eulerToQuat(roll: Float, pitch: Float, yaw: Float): FloatArray {
        val cr = cos(roll * 0.5f)
        val sr = sin(roll * 0.5f)
        val cp = cos(pitch * 0.5f)
        val sp = sin(pitch * 0.5f)
        val cy = cos(yaw * 0.5f)
        val sy = sin(yaw * 0.5f)
        val w = cr * cp * cy + sr * sp * sy
        val x = sr * cp * cy - cr * sp * sy
        val y = cr * sp * cy + sr * cp * sy
        val z = cr * cp * sy - sr * sp * cy
        val n = sqrt(w * w + x * x + y * y + z * z).coerceAtLeast(1e-6f)
        return floatArrayOf(w / n, x / n, y / n, z / n)
    }
}
