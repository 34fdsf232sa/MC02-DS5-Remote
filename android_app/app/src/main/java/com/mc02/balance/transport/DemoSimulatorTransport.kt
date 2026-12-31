package com.mc02.balance.transport

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.ChassisMode
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.KeymapWirePayload
import com.mc02.balance.protocol.StandupMode
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.protocol.TelemetryExtFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.protocol.TerminalChunk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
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

    // null runs the animated demo. Once a pad takes over, silence stays neutral until restart.
    private data class VirtualInput(
        val receivedNs: Long = 0, val connected: Boolean = false, val deadman: Boolean = false,
        val lx: Float = 0f, val ly: Float = 0f, val rx: Float = 0f, val ry: Float = 0f,
        val l2: Float = 0f, val r2: Float = 0f, val buttons: Int = 0, val battery: Int = 0
    )
    private val neutral = VirtualInput()
    @Volatile private var virtualInput: VirtualInput? = null
    @Volatile private var maxVx = BridgeProtocol.TELEOP_DEFAULT_MAX_VX
    @Volatile private var maxWz = BridgeProtocol.TELEOP_DEFAULT_MAX_WZ
    @Volatile private var maxDz = BridgeProtocol.TELEOP_DEFAULT_MAX_DZ

    @Volatile
    private var armed = false
    @Volatile
    private var fullModel = false
    @Volatile
    private var pureTorqueMit = false
    @Volatile
    private var torqueScale = 1.00f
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
    @Volatile
    private var standupMode = StandupMode.RL_UNIFIED_HEADLESS.id
    @Volatile
    private var chassisMode = ChassisMode.FOLLOW.id
    @Volatile
    private var gimbalHoldEnabled = true
    @Volatile
    private var recoveryActive = false
    @Volatile
    private var recoveryStartMs = 0L
    @Volatile
    private var activeStartMs = 0L

    @Volatile
    private var activeKeymapPayload: ByteArray = buildDefaultKeymapPayload()
    @Volatile
    private var activeKeymapId: Int = 0
    @Volatile
    private var activeKeymapHash: Int = extractKeymapHash(activeKeymapPayload)
    @Volatile
    private var activeProfileIdx: Int = 4
    @Volatile
    private var configVersion: Long = 1L
    @Volatile
    private var buzzerMuted: Boolean = false
    @Volatile
    private var buzzerLastTone: Int = 0
    @Volatile
    private var preCrouchEnabled: Boolean = true
    @Volatile
    private var preCrouchRampMs: Int = BridgeProtocol.PRECROUCH_RAMP_MS_DEFAULT
    @Volatile
    private var preCrouchMaxTauCNm: Int = BridgeProtocol.PRECROUCH_MAX_TAU_CNM_DEFAULT
    @Volatile
    private var preCrouchFfScalePct: Int = BridgeProtocol.PRECROUCH_FF_PCT_DEFAULT
    @Volatile
    private var preCrouchTimeoutMs: Int = BridgeProtocol.PRECROUCH_TIMEOUT_MS_DEFAULT
    @Volatile
    private var wheelGainPct: Int = BridgeProtocol.WHEEL_TUNE_GAIN_DEFAULT
    @Volatile
    private var dqwObsScalePct: Int = BridgeProtocol.WHEEL_TUNE_DQW_DEFAULT
    @Volatile
    private var firAlphaPct: Int = BridgeProtocol.WHEEL_TUNE_FIR_DEFAULT
    @Volatile
    private var pitchBiasCdeg: Int = BridgeProtocol.WHEEL_TUNE_PITCH_DEFAULT_CDEG
    @Volatile
    private var wheelTuneModified: Boolean = false
    private val hipCompTable: Array<IntArray> = arrayOf(
        BridgeProtocol.HIP_COMP_DEFAULT_OTHER.copyOf(),
        BridgeProtocol.HIP_COMP_DEFAULT_OTHER.copyOf(),
        BridgeProtocol.HIP_COMP_DEFAULT_RF.copyOf(),
        BridgeProtocol.HIP_COMP_DEFAULT_OTHER.copyOf()
    )
    private val cliRxAccum = StringBuilder()
    private var cliTxSeq: Int = 0

    private val hipOffsets = BridgeProtocol.PRESET_HIP_OFFSETS_RAD.copyOf()
    @Volatile
    private var floorZeroRecord: IntArray? = null
    private val hipSigns = floatArrayOf(-1f, -1f, 1f, 1f)

    fun start() {
        stop()
        virtualInput = null
        activeStartMs = 0L
        recoveryActive = false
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
                if (recoveryActive && now - recoveryStartMs >= 2400L) {
                    recoveryActive = false
                }

                val inTimedRun = timedRunEndMs > now
                val pad = virtualInput?.let {
                    if (it.connected && System.nanoTime() - it.receivedNs <= 300_000_000L) it else neutral
                }
                val deadman = pad?.deadman ?: (armed && !inTimedRun && !recoveryActive && (tSec.toInt() / 4) % 2 == 0)
                val driving = armed && deadman && !recoveryActive && !inTimedRun
                val active = recoveryActive || (armed && (inTimedRun || deadman))

                if (active && !recoveryActive) {
                    if (activeStartMs == 0L) activeStartMs = now
                } else {
                    activeStartMs = 0L
                }

                val standupPhase: Int
                val handoffDwellMs: Int
                val blendWeightPct: Int
                if (recoveryActive) {
                    standupPhase = StandupPhase.RECOVERY.id
                    handoffDwellMs = 0
                    blendWeightPct = 0
                } else if (!active) {
                    standupPhase = StandupPhase.IDLE.id
                    handoffDwellMs = 0
                    blendWeightPct = 0
                } else {
                    val elapsedMs = (now - activeStartMs).coerceAtLeast(0L)
                    if (standupMode == StandupMode.RL_UNIFIED_HEADLESS.id ||
                        standupMode == StandupMode.RL_UNIFIED_FULL.id ||
                        standupMode == StandupMode.LEGACY_DIRECT.id
                    ) {
                        if (elapsedMs < 300L) {
                            standupPhase = StandupPhase.RAMP.id
                            handoffDwellMs = 0
                            blendWeightPct = 0
                        } else {
                            standupPhase = StandupPhase.RL_ACTIVE.id
                            handoffDwellMs = 300
                            blendWeightPct = 100
                        }
                    } else {
                        when {
                            elapsedMs < 1150L -> {
                                standupPhase = StandupPhase.RAMP.id
                                handoffDwellMs = 0
                                blendWeightPct = 0
                            }
                            elapsedMs < 1450L -> {
                                standupPhase = StandupPhase.GATE_HOLD.id
                                handoffDwellMs = (elapsedMs - 1150L).toInt().coerceIn(0, 300)
                                blendWeightPct = 0
                            }
                            elapsedMs < 1650L -> {
                                standupPhase = StandupPhase.BLEND.id
                                handoffDwellMs = 300
                                blendWeightPct = (((elapsedMs - 1450L) * 100L) / 200L).toInt().coerceIn(0, 100)
                            }
                            else -> {
                                standupPhase = StandupPhase.RL_ACTIVE.id
                                handoffDwellMs = 300
                                blendWeightPct = 100
                            }
                        }
                    }
                }

                // Smooth simulated attitude & leg breathing oscillation
                val recoveryProgress = if (recoveryActive) ((now - recoveryStartMs) / 2400f).coerceIn(0f, 1f) else 1f
                val rollRad = if (recoveryActive) {
                    0.55f * (1f - recoveryProgress) * sin(recoveryProgress * 6.28f)
                } else if (active) {
                    0.04f * sin(tSec * 1.9f)
                } else {
                    0.015f * sin(tSec * 0.7f)
                }
                val pitchRad = if (recoveryActive) {
                    0.85f * (1f - recoveryProgress) * cos(recoveryProgress * 3.14f)
                } else if (active) {
                    0.06f * sin(tSec * 2.6f)
                } else {
                    0.02f * cos(tSec * 0.8f)
                }
                val yawRateSpin = if (active && chassisMode == ChassisMode.SPIN.id) 2.4f * tSec else 0f
                val yawRad = if (active && chassisMode == ChassisMode.SPIN.id) {
                    ((yawRateSpin % (2f * Math.PI.toFloat())) - Math.PI.toFloat())
                } else {
                    0.35f * sin(tSec * 0.45f)
                }

                val q = eulerToQuat(rollRad, pitchRad, yawRad)
                val upX = 2f * (q[1] * q[3] - q[0] * q[2])
                val upY = 2f * (q[2] * q[3] + q[0] * q[1])
                val upZ = 1f - 2f * (q[1] * q[1] + q[2] * q[2])

                val crouchBias = if (chassisMode == ChassisMode.CROUCH.id) -0.18f else 0f
                val squatWave = (if (active) 0.14f * sin(tSec * 2.1f) else 0.04f * sin(tSec * 0.9f)) + crouchBias
                val qHip = floatArrayOf(
                    0.425f + squatWave,
                    -0.225f - squatWave * 0.85f,
                    0.425f + squatWave,
                    -0.225f - squatWave * 0.85f
                )
                val qHipTarget = floatArrayOf(
                    0.425f + squatWave * 1.04f,
                    -0.225f - squatWave * 0.88f,
                    0.425f + squatWave * 1.04f,
                    -0.225f - squatWave * 0.88f
                )
                val dqScale = if (active) 1f else 0.25f
                val dqHip = floatArrayOf(
                    0.29f * cos(tSec * 2.1f) * dqScale,
                    -0.25f * cos(tSec * 2.1f) * dqScale,
                    0.29f * cos(tSec * 2.1f) * dqScale,
                    -0.25f * cos(tSec * 2.1f) * dqScale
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
                    BridgeProtocol.TLM_STATUS_WHEELS_ONLINE
                if (pad?.connected != false) sFlags = sFlags or BridgeProtocol.TLM_STATUS_DS5_ONLINE
                if (armed) sFlags = sFlags or BridgeProtocol.TLM_STATUS_ARMED
                if (active) sFlags = sFlags or BridgeProtocol.TLM_STATUS_HW_ENABLED
                if (deadman) sFlags = sFlags or BridgeProtocol.TLM_STATUS_DS5_DEADMAN
                if (fullModel) sFlags = sFlags or BridgeProtocol.TLM_STATUS_FULL_MODEL

                var cFlags = (((leftEsc - 1) and 0x03) shl BridgeProtocol.TLM_CFG_WL_ESC_SHIFT) or
                    (((rightEsc - 1) and 0x03) shl BridgeProtocol.TLM_CFG_WR_ESC_SHIFT)
                if (pad == null) cFlags = cFlags or BridgeProtocol.TLM_CFG_PICO_BT_ONLINE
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
                    cmdVxMps = when {
                        inTimedRun -> timedVx
                        pad != null -> if (driving) pad.ly * maxVx else 0f
                        active -> 0.35f * sin(tSec * 0.8f)
                        else -> 0f
                    },
                    cmdWzRadS = when {
                        inTimedRun -> timedWz
                        pad != null -> if (driving) pad.rx * maxWz else 0f
                        active && chassisMode == ChassisMode.SPIN.id -> 2.4f
                        else -> 0f
                    },
                    cmdDzM = if (inTimedRun) timedDz else if (chassisMode == ChassisMode.CROUCH.id) -0.08f else 0f,
                    torqueScalePct = (torqueScale * 100f).roundToInt(),
                    imuAxisCode = 0,
                    loopHz = 500,
                    inferLastUs = if (fullModel) 63 else 57,
                    inferMaxUs = if (fullModel) 81 else 73,
                    motorOnlineMask = 0x3F,
                    maxMotorTempC = if (active) 37 else 35,
                    ds5Battery = pad?.battery ?: 212,
                    linkMeta = 1,
                    leftWheelEscId = leftEsc,
                    rightWheelEscId = rightEsc,
                    leftWheelSign = leftSign,
                    rightWheelSign = rightSign
                )
                listener.onDownlinkFrame(frame)

                val nominalL0 = if (chassisMode == ChassisMode.CROUCH.id) 0.275f else 0.362f
                val l0Left = nominalL0 + 0.016f * sin(tSec * 2.1f)
                val l0Right = nominalL0 + 0.014f * sin(tSec * 2.1f + 0.12f)
                val vEst = if (pad != null) frame.cmdVxMps else if (inTimedRun) timedVx else if (active) 0.33f * sin(tSec * 0.8f) else 0.012f * sin(tSec)
                val staggerMm = if (active) abs(3.6f * sin(tSec * 1.4f)) else 1.2f + 0.4f * abs(sin(tSec * 0.6f))
                val busCurrentA = if (active) {
                    5.4f + 2.1f * abs(sin(tSec * 2.1f)) * torqueScale
                } else {
                    1.15f + 0.08f * sin(tSec * 0.9f)
                }
                val batteryV = 24.4f - busCurrentA * 0.03f
                val hipTempBase = if (active) 36 else 34
                val hipTempC = intArrayOf(
                    hipTempBase,
                    hipTempBase + 1,
                    hipTempBase,
                    (hipTempBase + 2).coerceAtMost(38)
                )
                val wheelTempC = if (active) intArrayOf(32, 33) else intArrayOf(31, 31)

                val gimbalYawRad = if (gimbalHoldEnabled) 0.014f * sin(tSec * 1.1f) else -yawRad * 0.35f
                val gimbalPitchRad = if (gimbalHoldEnabled) 0.010f * cos(tSec * 1.4f) else -pitchRad * 0.75f
                val gimbalDyaw = 0.016f * cos(tSec * 1.1f)
                val gimbalDpitch = -0.014f * sin(tSec * 1.4f)
                val gimbalTau = if (gimbalHoldEnabled && active) {
                    floatArrayOf(0.18f * sin(tSec * 1.6f), -0.14f * cos(tSec * 1.9f))
                } else {
                    floatArrayOf(0.02f * sin(tSec), 0.01f * cos(tSec))
                }
                val headRpyDeg = floatArrayOf(
                    Math.toDegrees((rollRad * (if (gimbalHoldEnabled) 0.18f else 0.95f)).toDouble()).toFloat(),
                    Math.toDegrees((pitchRad * (if (gimbalHoldEnabled) 0.12f else 0.95f) + gimbalPitchRad).toDouble()).toFloat(),
                    Math.toDegrees((yawRad + gimbalYawRad).toDouble()).toFloat()
                )
                val rlAction = FloatArray(6) { idx ->
                    if (active) (0.48f * sin(tSec * (1.7f + idx * 0.32f) + idx * 0.7f)).coerceIn(-1f, 1f) else 0f
                }

                val upright = abs(frame.rollDeg) < 20f && abs(frame.pitchDeg) < 20f
                var guardFlags = 0
                if (abs(frame.pitchDeg) < 18f) guardFlags = guardFlags or BridgeProtocol.GUARD_PITCH_OK
                if (abs(frame.rollDeg) < 18f) guardFlags = guardFlags or BridgeProtocol.GUARD_ROLL_OK
                if (upright) {
                    guardFlags = guardFlags or
                        BridgeProtocol.GUARD_GYRO_OK or
                        BridgeProtocol.GUARD_V_EST_OK or
                        BridgeProtocol.GUARD_HIP_NOM_OK
                }
                if (staggerMm < 8f) guardFlags = guardFlags or BridgeProtocol.GUARD_STAGGER_OK
                if (gimbalHoldEnabled) guardFlags = guardFlags or BridgeProtocol.GUARD_GIMBAL_HOLD_ACTIVE

                listener.onDownlinkFrame(
                    TelemetryExtFrame(
                        seq = seq and 0xFF,
                        uptimeMs = now - t0,
                        dqHipRadS = dqHip,
                        qHipTargetRad = qHipTarget,
                        hipTempC = hipTempC,
                        wheelTempC = wheelTempC,
                        hipFaultState = IntArray(4),
                        gimbalYawRad = gimbalYawRad,
                        gimbalPitchRad = gimbalPitchRad,
                        gimbalDyawRadS = gimbalDyaw,
                        gimbalDpitchRadS = gimbalDpitch,
                        gimbalTauNm = gimbalTau,
                        headImuRpyDeg = headRpyDeg,
                        rlAction = rlAction,
                        l0M = floatArrayOf(l0Left, l0Right),
                        vEstMps = vEst,
                        staggerMm = staggerMm,
                        batteryV = batteryV,
                        busCurrentA = busCurrentA,
                        handoffDwellMs = handoffDwellMs,
                        standupMode = standupMode,
                        standupPhase = standupPhase,
                        chassisMode = chassisMode,
                        blendWeightPct = blendWeightPct,
                        guardFlags = guardFlags,
                        activeKeymapId = activeKeymapId,
                        activeKeymapHash = activeKeymapHash
                    )
                )

                // 10 Hz (every 5 ticks @ 50 Hz) animated raw DS5 input for Live HUD & Press-to-Bind
                if (seq % 5 == 0) {
                    var bFlags = BridgeProtocol.BRIDGE_FLAG_MC02_ALIVE or BridgeProtocol.BRIDGE_FLAG_WIFI_AP_UP
                    if (pad == null) bFlags = bFlags or BridgeProtocol.BRIDGE_FLAG_BT_CONNECTED
                    if (deadman) bFlags = bFlags or BridgeProtocol.BRIDGE_FLAG_DEADMAN_L1
                    if (macLocked) bFlags = bFlags or BridgeProtocol.BRIDGE_FLAG_MAC_LOCKED

                    val pulseSlot = ((now - t0) / 400L).toInt()
                    val cycleBtn = when (pulseSlot % 18) {
                        2 -> BridgeProtocol.BTN_TRIANGLE
                        5 -> BridgeProtocol.BTN_CIRCLE
                        8 -> BridgeProtocol.BTN_CROSS
                        11 -> BridgeProtocol.BTN_SQUARE
                        14 -> BridgeProtocol.BTN_R1
                        17 -> BridgeProtocol.BTN_UP
                        else -> 0
                    }
                    val ds5Buttons = (if (deadman) BridgeProtocol.BTN_L1 else 0) or cycleBtn

                    listener.onDownlinkFrame(
                        BridgeStatusFrame(
                            seq = bridgeSeq++ and 0xFF,
                            picoUptimeMs = now - t0,
                            bridgeFlags = bFlags,
                            ds5Battery = pad?.battery ?: 212,
                            ds5Mac = if (pad == null) "E8:47:3A:91:C2:15" else "未绑定",
                            lx = pad?.lx ?: (0.24f * sin(tSec * 1.1f)).coerceIn(-1f, 1f),
                            ly = pad?.ly ?: (if (deadman) 0.55f * sin(tSec * 0.8f) else 0.18f * cos(tSec * 0.55f)).coerceIn(-1f, 1f),
                            rx = pad?.rx ?: (0.36f * cos(tSec * 0.9f)).coerceIn(-1f, 1f),
                            ry = pad?.ry ?: (0.20f * sin(tSec * 0.7f)).coerceIn(-1f, 1f),
                            l2 = pad?.l2 ?: (0.48f + 0.45f * sin(tSec * 0.65f)).coerceIn(0f, 1f),
                            r2 = pad?.r2 ?: (0.48f + 0.45f * cos(tSec * 0.75f)).coerceIn(0f, 1f),
                            buttons = pad?.buttons ?: ds5Buttons,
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
        if (raw.size < 3 || raw[0] != BridgeProtocol.SOF0 || raw[1] != BridgeProtocol.SOF1) return
        val msgType = raw[2].toInt() and 0xFF

        if (msgType == BridgeProtocol.MSG_CMD_UP) {
            if (raw.size != BridgeProtocol.CMD_FRAME_SIZE) return
            val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            fun u16(index: Int) = buf.getShort(index).toInt() and 0xFFFF
            if (u16(20) != BridgeProtocol.crc16Ccitt(raw, 0, 20)) return
            val flags = raw[18].toInt()
            virtualInput = VirtualInput(
                receivedNs = System.nanoTime(),
                connected = flags and BridgeProtocol.FLAG_BT_CONNECTED != 0,
                deadman = flags and BridgeProtocol.FLAG_DEADMAN_EN != 0,
                lx = buf.getShort(4) / 512f, ly = buf.getShort(6) / 512f,
                rx = buf.getShort(8) / 512f, ry = buf.getShort(10) / 512f,
                l2 = u16(12) / 1023f, r2 = u16(14) / 1023f,
                buttons = u16(16), battery = raw[19].toInt() and 0xFF
            )
            return
        }

        if (msgType == BridgeProtocol.MSG_KEYMAP_CFG_UP) {
            if (raw.size < BridgeProtocol.SIZE_KEYMAP_CFG) return
            val seq = raw[3].toInt() and 0xFF
            val wireCrc = ((raw[62].toInt() and 0xFF) or ((raw[63].toInt() and 0xFF) shl 8))
            val calcCrc = BridgeProtocol.crc16Ccitt(raw, 0, BridgeProtocol.SIZE_KEYMAP_CFG - 2)
            scope.launch {
                delay(18L)
                if (wireCrc != calcCrc) {
                    listener.onDownlinkFrame(
                        AckFrame(seq, BridgeProtocol.ACT_PICO_GET_KEYMAP, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                    )
                    return@launch
                }
                val echo = raw.copyOf(BridgeProtocol.SIZE_KEYMAP_CFG)
                echo[2] = BridgeProtocol.MSG_KEYMAP_CFG_DOWN.toByte()
                for (i in 56..61) echo[i] = 0
                val hash = BridgeProtocol.crc16Ccitt(echo, 4, 50)
                echo[54] = (hash and 0xFF).toByte()
                echo[55] = ((hash ushr 8) and 0xFF).toByte()
                val frameCrc = BridgeProtocol.crc16Ccitt(echo, 0, BridgeProtocol.SIZE_KEYMAP_CFG - 2)
                echo[62] = (frameCrc and 0xFF).toByte()
                echo[63] = ((frameCrc ushr 8) and 0xFF).toByte()

                activeKeymapPayload = echo
                activeKeymapId = echo[4].toInt() and 0xFF
                activeKeymapHash = hash

                listener.onDownlinkFrame(KeymapWirePayload(seq = seq, payload64 = echo.copyOf()))
                listener.onDownlinkFrame(
                    AckFrame(
                        seq = seq,
                        cmdId = BridgeProtocol.ACT_PICO_GET_KEYMAP,
                        status = BridgeProtocol.ACK_OK,
                        resultI16 = intArrayOf(activeKeymapId, activeKeymapHash.toShort().toInt(), 1, 0),
                        detailU32 = activeKeymapHash.toLong()
                    )
                )
            }
            return
        }

        if (msgType == BridgeProtocol.MSG_CLI_TX_UP) {
            if (raw.size != BridgeProtocol.SIZE_CLI_TX_UP) return
            val wireCrc = ((raw[62].toInt() and 0xFF) or ((raw[63].toInt() and 0xFF) shl 8))
            val calcCrc = BridgeProtocol.crc16Ccitt(raw, 0, BridgeProtocol.SIZE_CLI_TX_UP - 2)
            val payloadLen = raw[4].toInt() and 0xFF
            if (wireCrc != calcCrc || payloadLen > BridgeProtocol.CLI_TX_MAX_CHUNK) return
            val text = String(raw, 5, payloadLen, Charsets.UTF_8)
            val linesToReply = mutableListOf<String>()
            synchronized(cliRxAccum) {
                for (ch in text) {
                    if (ch == '\r' || ch == '\n') {
                        val line = cliRxAccum.toString().trim()
                        cliRxAccum.setLength(0)
                        if (line.isNotEmpty()) linesToReply.add(line)
                    } else if (cliRxAccum.length < 160) {
                        cliRxAccum.append(ch)
                    }
                }
            }
            if (linesToReply.isNotEmpty()) {
                scope.launch {
                    delay(18L)
                    for (line in linesToReply) {
                        val reply = when (line.lowercase()) {
                            "rl dump" -> {
                                val prof = GroundSafeProfile.entries.getOrNull(activeProfileIdx)
                                val pCode = prof?.code ?: "custom"
                                val defS = (prof?.durationMs ?: 6000) / 1000
                                val sm = StandupMode.fromId(standupMode).code
                                "{\"profile\":\"$pCode\",\"profile_default_s\":$defS,\"standup_mode\":\"$sm\",\"rl_mode\":\"${if (armed) "Active" else "Disabled"}\",\"rl_fault\":\"None\",\"last_fault\":\"None\",\"stop_incomplete\":false,\"disable_tx_fails\":0}\r\n"
                            }
                            "can stat" -> "FDCAN1: 4xMi Hips OK (0x006) | FDCAN2: 2xM3508 + M2006 ID5 OK\r\n"
                            "ds5" -> "ds5[uart7]: sim active, proto=4, profile=p$activeProfileIdx\r\n"
                            "help" -> "sim cmds: rl dump | can stat | ds5 | help\r\n"
                            else -> "[sim] unknown cmd: $line\r\n"
                        }
                        val bytes = reply.toByteArray(Charsets.UTF_8)
                        var off = 0
                        while (off < bytes.size) {
                            val n = minOf(BridgeProtocol.CLI_TX_MAX_CHUNK, bytes.size - off)
                            listener.onDownlinkFrame(TerminalChunk(cliTxSeq++ and 0xFF, bytes.copyOfRange(off, off + n)))
                            off += n
                        }
                    }
                }
            }
            return
        }

        if (msgType != BridgeProtocol.MSG_APP_CMD_UP || raw.size < BridgeProtocol.SIZE_APP_CMD_UP) return
        val rawCopy = raw.copyOf(BridgeProtocol.SIZE_APP_CMD_UP)
        val buf = ByteBuffer.wrap(rawCopy).order(ByteOrder.LITTLE_ENDIAN)
        val seq = buf.get(3).toInt() and 0xFF
        val cmdId = buf.get(4).toInt() and 0xFF
        val argU8 = buf.get(5).toInt() and 0xFF
        buf.position(6)
        val argI16 = IntArray(4) { buf.short.toInt() }
        val argF32 = FloatArray(3) { buf.float }

        scope.launch {
            delay(18L)
            if (cmdId == BridgeProtocol.ACT_PICO_GET_KEYMAP) {
                val echo = activeKeymapPayload.copyOf()
                echo[2] = BridgeProtocol.MSG_KEYMAP_CFG_DOWN.toByte()
                echo[3] = (seq and 0xFF).toByte()
                val crc = BridgeProtocol.crc16Ccitt(echo, 0, BridgeProtocol.SIZE_KEYMAP_CFG_DOWN - 2)
                echo[62] = (crc and 0xFF).toByte()
                echo[63] = ((crc ushr 8) and 0xFF).toByte()
                listener.onDownlinkFrame(KeymapWirePayload(seq = seq, payload64 = echo))
            }
            val ack = handleSimulatedCommand(seq, cmdId, argU8, argI16, argF32, rawCopy)
            listener.onDownlinkFrame(ack)
        }
    }

    @Suppress("DEPRECATION")
    private fun handleSimulatedCommand(
        seq: Int,
        cmdId: Int,
        argU8: Int,
        argI16: IntArray,
        argF32: FloatArray,
        raw: ByteArray
    ): AckFrame {
        return when (cmdId) {
            BridgeProtocol.ACT_EMERGENCY_STOP -> {
                armed = false
                recoveryActive = false
                timedRunEndMs = 0L
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, IntArray(4), 0L)
            }
            BridgeProtocol.ACT_CALIBRATE_IMU -> {
                if (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis()) {
                    AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                } else {
                    AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, IntArray(4), 0L)
                }
            }
            BridgeProtocol.ACT_PING_SENSORS -> {
                val offs = IntArray(4) { (hipOffsets[it] * 1000f).roundToInt() }
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, offs, 0x3FL, 0L)
            }
            BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM -> {
                val f32Zero = (14..25).all { raw[it].toInt() == 0 }
                if (argU8 != 0 || !f32Zero || argI16.size < 4 ||
                    argI16.any { it !in BridgeProtocol.HIP_ZERO_OFFSET_MIN_MRAD..BridgeProtocol.HIP_ZERO_OFFSET_MAX_MRAD }
                ) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L, 0L)
                }
                if (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis()) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L, 0L)
                }
                for (i in 0..3) hipOffsets[i] = argI16[i] * 0.001f
                configVersion++
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = argI16.copyOf(),
                    detailU32 = configVersion,
                    reservedU32 = BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK
                )
            }
            BridgeProtocol.ACT_SET_IMU_AXIS_MAP,
            BridgeProtocol.ACT_ZERO_HIPS_NOMINAL,
            BridgeProtocol.ACT_ZERO_HIPS_PRESET,
            BridgeProtocol.ACT_SET_WHEEL_MAP -> {
                AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_UNSUPPORTED, IntArray(4), 0L)
            }
            BridgeProtocol.ACT_ZERO_HIPS_FLOOR -> when (argU8) {
                BridgeProtocol.ZERO_FLOOR_OP_CHECK, BridgeProtocol.ZERO_FLOOR_OP_COMMIT -> {
                    if (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis()) {
                        AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 1L shl 24)
                    } else {
                        val canonical = IntArray(4) { (hipOffsets[it] * 1000f).roundToInt() }
                        if (argU8 == BridgeProtocol.ZERO_FLOOR_OP_COMMIT) {
                            floorZeroRecord = canonical.copyOf()
                        }
                        AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, canonical, 0L)
                    }
                }
                BridgeProtocol.ZERO_FLOOR_OP_SHOW -> {
                    val stored = floorZeroRecord
                    if (stored == null) {
                        AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_UNSUPPORTED, IntArray(4), 1L shl 28)
                    } else {
                        AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, stored.copyOf(), 0L)
                    }
                }
                else -> AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 1L shl 26)
            }
            BridgeProtocol.ACT_SET_MODEL_AND_MIT -> {
                if (armed) return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                fullModel = (argU8 and 0x01) != 0
                pureTorqueMit = (argU8 and 0x02) != 0
                val lqrRoute = (argU8 and 0x04) != 0
                val legacyDirect = (argU8 and 0x08) != 0
                val targetStandup = StandupMode.fromFlags(
                    fullVehicle = fullModel,
                    lqrRoute = lqrRoute,
                    legacyDirect = legacyDirect
                )
                standupMode = targetStandup.id
                fullModel = targetStandup.isFullVehicle
                AckFrame(
                    seq,
                    cmdId,
                    BridgeProtocol.ACK_OK,
                    intArrayOf(if (fullModel) 1 else 0, if (pureTorqueMit) 1 else 0, standupMode, 0),
                    0L
                )
            }
            BridgeProtocol.ACT_SET_TORQUE_SCALE -> {
                torqueScale = argF32[0].coerceIn(0f, 1f)
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf((torqueScale * 100f).roundToInt(), 0, 0, 0), 0L)
            }
            BridgeProtocol.ACT_SET_TELEOP_LIMITS -> {
                maxVx = BridgeProtocol.clampTeleopVx(argF32[0])
                maxWz = BridgeProtocol.clampTeleopWz(argF32[1])
                maxDz = BridgeProtocol.clampTeleopDz(argF32[2])
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = intArrayOf((maxVx * 100f).roundToInt(), (maxWz * 100f).roundToInt(), (maxDz * 1000f).roundToInt(), 0),
                    detailU32 = configVersion,
                    reservedU32 = 0L
                )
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
            BridgeProtocol.ACT_SET_STANDUP_MODE -> {
                if (argU8 !in 0..4) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                standupMode = argU8
                val resolved = StandupMode.fromId(argU8)
                fullModel = resolved.isFullVehicle
                gimbalHoldEnabled = argI16[0] != 0
                AckFrame(
                    seq,
                    cmdId,
                    BridgeProtocol.ACK_OK,
                    intArrayOf(standupMode, if (fullModel) 1 else 0, 0, 0),
                    0L
                )
            }
            BridgeProtocol.ACT_TRIGGER_RECOVERY -> {
                if (argU8 != 0) {
                    recoveryActive = true
                    recoveryStartMs = System.currentTimeMillis()
                    armed = true
                } else {
                    recoveryActive = false
                }
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf(if (recoveryActive) 1 else 0, 0, 0, 0), 0L)
            }
            BridgeProtocol.ACT_SET_CHASSIS_MODE -> {
                if (argU8 !in 0..3) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                chassisMode = argU8
                AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, intArrayOf(chassisMode, 0, 0, 0), 0L)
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
            BridgeProtocol.ACT_PICO_ENTER_BOOTSEL -> {
                if (argU8 == 0xB0) {
                    AckFrame(seq, cmdId, BridgeProtocol.ACK_OK, IntArray(4), 0L)
                } else {
                    AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
            }
            BridgeProtocol.ACT_PICO_GET_KEYMAP -> {
                AckFrame(
                    seq,
                    cmdId,
                    BridgeProtocol.ACK_OK,
                    intArrayOf(activeKeymapId, activeKeymapHash.toShort().toInt(), 0, 0),
                    activeKeymapHash.toLong()
                )
            }
            BridgeProtocol.ACT_CLEAR_HIP_ERROR -> {
                val tailZero = (6..25).all { raw[it].toInt() == 0 }
                if (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis()) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                }
                if (argU8 !in 0..3 || !tailZero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                // Match 289eb3a safety gate: online healthy Xiaomi hips reject MIT 0xFB clear.
                AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_UNSUPPORTED, IntArray(4), 0x1501L)
            }
            BridgeProtocol.ACT_SET_SAFE_PROFILE -> {
                val tailZero = (6..25).all { raw[it].toInt() == 0 }
                if (!tailZero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                val isQuery = argU8 == BridgeProtocol.SAFE_PROFILE_QUERY_ACTIVE
                if (!isQuery && argU8 !in 0..5) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                if (!isQuery) {
                    if (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis()) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                    }
                    val prof = GroundSafeProfile.entries[argU8]
                    activeProfileIdx = argU8
                    standupMode = prof.standupMode.id
                    fullModel = prof.standupMode.isFullVehicle
                    torqueScale = prof.torqueScalePct / 100f
                    preCrouchEnabled = prof.stage0Enabled
                    configVersion++
                }
                // Run 18+ exact kSafeProfiles raw caps and packed start/run tilt cdeg (P4 & P5 = 40/50 deg)
                val (hipCnm, wheelCnm, startCdeg, runCdeg) = when (activeProfileIdx) {
                    0 -> intArrayOf(0, 0, 1500, 3000)
                    1 -> intArrayOf(1000, 150, 1500, 3000)
                    2 -> intArrayOf(1250, 300, 1995, 3687)
                    3 -> intArrayOf(1550, 380, 2504, 4000)
                    4 -> intArrayOf(1800, 416, 4000, 5000)
                    5 -> intArrayOf(1500, 350, 4000, 5000)
                    else -> intArrayOf(1800, 416, 4000, 5000)
                }
                val reserved = (startCdeg.toLong() and 0xFFFFL) or ((runCdeg.toLong() and 0xFFFFL) shl 16)
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = intArrayOf(activeProfileIdx, standupMode, hipCnm, wheelCnm),
                    detailU32 = configVersion,
                    reservedU32 = reserved
                )
            }
            BridgeProtocol.ACT_SET_BUZZER_CFG -> {
                val tailZero = (8..25).all { raw[it].toInt() == 0 }
                val toneZero = raw[6].toInt() == 0 && raw[7].toInt() == 0
                if (argU8 !in BridgeProtocol.BUZZER_OP_QUERY..BridgeProtocol.BUZZER_OP_TEST || !tailZero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                if (argU8 != BridgeProtocol.BUZZER_OP_TEST && !toneZero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                if (argU8 == BridgeProtocol.BUZZER_OP_TEST) {
                    if (argI16[0] !in 0..15) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                    }
                    if (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis()) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                    }
                    buzzerLastTone = argI16[0]
                } else if (argU8 == BridgeProtocol.BUZZER_OP_UNMUTE) {
                    buzzerMuted = false
                } else if (argU8 == BridgeProtocol.BUZZER_OP_MUTE) {
                    buzzerMuted = true
                }
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = intArrayOf(if (buzzerMuted) 1 else 0, 0, buzzerLastTone, 1),
                    detailU32 = 0L,
                    reservedU32 = 0L
                )
            }
            BridgeProtocol.ACT_SET_PRECROUCH_CFG -> {
                val f32Zero = (14..25).all { raw[it].toInt() == 0 }
                if (argU8 !in BridgeProtocol.PRECROUCH_OP_QUERY..BridgeProtocol.PRECROUCH_OP_ENABLE || !f32Zero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                if (argU8 == BridgeProtocol.PRECROUCH_OP_QUERY || argU8 == BridgeProtocol.PRECROUCH_OP_DISABLE) {
                    val i16Zero = (6..13).all { raw[it].toInt() == 0 }
                    if (!i16Zero) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                    }
                }
                if (argU8 != BridgeProtocol.PRECROUCH_OP_QUERY &&
                    (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis())
                ) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                }
                if (argU8 == BridgeProtocol.PRECROUCH_OP_DISABLE) {
                    preCrouchEnabled = false
                    configVersion++
                } else if (argU8 == BridgeProtocol.PRECROUCH_OP_ENABLE) {
                    val reqRamp = argI16[0]
                    val reqTau = argI16[1]
                    val reqFf = argI16[2]
                    val reqTimeout = argI16[3]
                    val rampValid = reqRamp == 0 || reqRamp in BridgeProtocol.PRECROUCH_RAMP_MS_MIN..BridgeProtocol.PRECROUCH_RAMP_MS_MAX
                    val tauValid = reqTau == 0 || reqTau in BridgeProtocol.PRECROUCH_MAX_TAU_CNM_MIN..BridgeProtocol.PRECROUCH_MAX_TAU_CNM_MAX
                    val ffValid = reqFf in BridgeProtocol.PRECROUCH_FF_PCT_MIN..BridgeProtocol.PRECROUCH_FF_PCT_MAX
                    val timeoutValid = reqTimeout == 0 || reqTimeout in BridgeProtocol.PRECROUCH_TIMEOUT_MS_MIN..BridgeProtocol.PRECROUCH_TIMEOUT_MS_MAX
                    if (!rampValid || !tauValid || !ffValid || !timeoutValid) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                    }
                    if (reqRamp != 0) preCrouchRampMs = reqRamp
                    if (reqTau != 0) preCrouchMaxTauCNm = reqTau
                    if (reqFf != 0) preCrouchFfScalePct = reqFf
                    if (reqTimeout != 0) preCrouchTimeoutMs = reqTimeout
                    preCrouchEnabled = true
                    configVersion++
                }
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = intArrayOf(preCrouchRampMs, preCrouchMaxTauCNm, preCrouchFfScalePct, preCrouchTimeoutMs),
                    detailU32 = configVersion,
                    reservedU32 = if (preCrouchEnabled) 1L else 0L
                )
            }
            BridgeProtocol.ACT_SET_WHEEL_TUNE_CFG -> {
                val f32Zero = (14..25).all { raw[it].toInt() == 0 }
                if (argU8 !in BridgeProtocol.WHEEL_TUNE_OP_QUERY..BridgeProtocol.WHEEL_TUNE_OP_APPLY || !f32Zero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                if (argU8 == BridgeProtocol.WHEEL_TUNE_OP_QUERY || argU8 == BridgeProtocol.WHEEL_TUNE_OP_RESET) {
                    val i16Zero = (6..13).all { raw[it].toInt() == 0 }
                    if (!i16Zero) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                    }
                }
                if (argU8 != BridgeProtocol.WHEEL_TUNE_OP_QUERY &&
                    (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis())
                ) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                }
                if (argU8 == BridgeProtocol.WHEEL_TUNE_OP_RESET) {
                    wheelGainPct = BridgeProtocol.WHEEL_TUNE_GAIN_DEFAULT
                    dqwObsScalePct = BridgeProtocol.WHEEL_TUNE_DQW_DEFAULT
                    firAlphaPct = BridgeProtocol.WHEEL_TUNE_FIR_DEFAULT
                    pitchBiasCdeg = BridgeProtocol.WHEEL_TUNE_PITCH_DEFAULT_CDEG
                    wheelTuneModified = false
                    configVersion++
                } else if (argU8 == BridgeProtocol.WHEEL_TUNE_OP_APPLY) {
                    val reqGain = argI16[0]
                    val reqDqw = argI16[1]
                    val reqFir = argI16[2]
                    val reqBias = argI16[3]
                    val gainValid = reqGain == BridgeProtocol.WHEEL_TUNE_GAIN_UNCHANGED ||
                        reqGain in BridgeProtocol.WHEEL_TUNE_GAIN_MIN..BridgeProtocol.WHEEL_TUNE_GAIN_MAX
                    val dqwValid = reqDqw == BridgeProtocol.WHEEL_TUNE_DQW_UNCHANGED || reqDqw == 0 ||
                        reqDqw in BridgeProtocol.WHEEL_TUNE_DQW_MIN..BridgeProtocol.WHEEL_TUNE_DQW_MAX
                    val firValid = reqFir == BridgeProtocol.WHEEL_TUNE_FIR_UNCHANGED ||
                        reqFir in BridgeProtocol.WHEEL_TUNE_FIR_MIN..BridgeProtocol.WHEEL_TUNE_FIR_MAX
                    val biasValid = reqBias == BridgeProtocol.WHEEL_TUNE_PITCH_UNCHANGED ||
                        reqBias in BridgeProtocol.WHEEL_TUNE_PITCH_MIN_CDEG..BridgeProtocol.WHEEL_TUNE_PITCH_MAX_CDEG
                    if (!gainValid || !dqwValid || !firValid || !biasValid) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                    }
                    if (reqGain != BridgeProtocol.WHEEL_TUNE_GAIN_UNCHANGED) wheelGainPct = reqGain
                    if (reqDqw != BridgeProtocol.WHEEL_TUNE_DQW_UNCHANGED && reqDqw != 0) dqwObsScalePct = reqDqw
                    if (reqFir != BridgeProtocol.WHEEL_TUNE_FIR_UNCHANGED) firAlphaPct = reqFir
                    if (reqBias != BridgeProtocol.WHEEL_TUNE_PITCH_UNCHANGED) pitchBiasCdeg = reqBias
                    wheelTuneModified = wheelGainPct != BridgeProtocol.WHEEL_TUNE_GAIN_DEFAULT ||
                        dqwObsScalePct != BridgeProtocol.WHEEL_TUNE_DQW_DEFAULT ||
                        firAlphaPct != BridgeProtocol.WHEEL_TUNE_FIR_DEFAULT ||
                        pitchBiasCdeg != BridgeProtocol.WHEEL_TUNE_PITCH_DEFAULT_CDEG
                    configVersion++
                }
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = intArrayOf(wheelGainPct, dqwObsScalePct, firAlphaPct, pitchBiasCdeg),
                    detailU32 = configVersion,
                    reservedU32 = if (wheelTuneModified) 1L else 0L
                )
            }
            BridgeProtocol.ACT_SET_HIP_COMP -> {
                val f32Zero = (14..25).all { raw[it].toInt() == 0 }
                if (argU8 !in 0..3 || !f32Zero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                val isQuery = (6..13).all { raw[it].toInt() == 0 }
                if (!isQuery) {
                    if (armed || recoveryActive || timedRunEndMs > System.currentTimeMillis()) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_ARMED, IntArray(4), 0L)
                    }
                    val kp = argI16[0]
                    val ff = argI16[1]
                    val coul = argI16[2]
                    val maxTau = argI16[3]
                    if (kp !in BridgeProtocol.HIP_COMP_KP_MIN..BridgeProtocol.HIP_COMP_KP_MAX ||
                        ff !in BridgeProtocol.HIP_COMP_FF_MIN..BridgeProtocol.HIP_COMP_FF_MAX ||
                        coul !in BridgeProtocol.HIP_COMP_COULOMB_MIN_CNM..BridgeProtocol.HIP_COMP_COULOMB_MAX_CNM ||
                        maxTau !in 0..3200
                    ) {
                        return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                    }
                    hipCompTable[argU8] = intArrayOf(kp, ff, coul, maxTau)
                    configVersion++
                }
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = hipCompTable[argU8].copyOf(),
                    detailU32 = configVersion,
                    reservedU32 = argU8.toLong()
                )
            }
            BridgeProtocol.ACT_PICO_GET_VERSION -> {
                val allZero = (5..25).all { raw[it].toInt() == 0 }
                if (!allZero) {
                    return AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_INVALID_ARG, IntArray(4), 0L)
                }
                AckFrame(
                    seq = seq,
                    cmdId = cmdId,
                    status = BridgeProtocol.ACK_OK,
                    resultI16 = intArrayOf(3, 3, 0, 4),
                    detailU32 = 0x00C0FFEEL,
                    reservedU32 = BridgeProtocol.PICO_CAP_CLI_0X05 or BridgeProtocol.PICO_CAP_PROFILE_0X18
                )
            }
            else -> AckFrame(seq, cmdId, BridgeProtocol.ACK_ERR_UNSUPPORTED, IntArray(4), 0L)
        }
    }

    private fun extractKeymapHash(payload: ByteArray): Int =
        (payload[54].toInt() and 0xFF) or ((payload[55].toInt() and 0xFF) shl 8)

    private fun buildDefaultKeymapPayload(): ByteArray {
        val buf = ByteBuffer.allocate(BridgeProtocol.SIZE_KEYMAP_CFG_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(BridgeProtocol.SOF0)
        buf.put(BridgeProtocol.SOF1)
        buf.put(BridgeProtocol.MSG_KEYMAP_CFG_DOWN.toByte())
        buf.put(0.toByte()) // seq
        buf.put(0.toByte()) // preset_id = MC02_DEFAULT
        buf.put(0.toByte()) // profile_flags

        fun putAxis(source: Int, invert: Boolean, expoPct: Int, deadzonePct: Int, scalePct: Int) {
            val halfExpo = (expoPct.coerceIn(0, 100) / 2) and 0x7F
            val flagsExpo = (if (invert) 1 else 0) or (halfExpo shl 1)
            buf.put(source.toByte())
            buf.put(flagsExpo.toByte())
            buf.put(deadzonePct.toByte())
            buf.put(scalePct.toByte())
        }

        // Matches DS5_KEYMAP_PRESET_MC02_DEFAULT in firmware/pico_bridge/src/keymap.c
        putAxis(source = 2, invert = false, expoPct = 15, deadzonePct = 6, scalePct = 100) // VX <- LY
        putAxis(source = 3, invert = false, expoPct = 20, deadzonePct = 6, scalePct = 100) // WZ <- RX
        putAxis(source = 7, invert = false, expoPct = 0, deadzonePct = 3, scalePct = 100)  // DZ <- R2-L2
        putAxis(source = 0, invert = false, expoPct = 0, deadzonePct = 0, scalePct = 0)    // GIMBAL_YAW
        putAxis(source = 0, invert = false, expoPct = 0, deadzonePct = 0, scalePct = 0)    // GIMBAL_PITCH
        putAxis(source = 0, invert = false, expoPct = 0, deadzonePct = 0, scalePct = 0)    // AUX_ROLL

        val actionMasks = intArrayOf(
            BridgeProtocol.BTN_L1,
            BridgeProtocol.BTN_OPTIONS or BridgeProtocol.BTN_CREATE,
            BridgeProtocol.BTN_TRIANGLE,
            BridgeProtocol.BTN_CROSS,
            BridgeProtocol.BTN_CIRCLE,
            BridgeProtocol.BTN_R1,
            BridgeProtocol.BTN_SQUARE,
            BridgeProtocol.BTN_L3,
            BridgeProtocol.BTN_R3,
            BridgeProtocol.BTN_UP,
            BridgeProtocol.BTN_DOWN,
            BridgeProtocol.BTN_LEFT
        )
        for (mask in actionMasks) {
            buf.putShort(mask.toShort())
        }

        val raw = buf.array()
        val hash = BridgeProtocol.crc16Ccitt(raw, 4, 50)
        buf.putShort(54, hash.toShort())
        // reserved[6] at 56..61 remains 0
        val crc = BridgeProtocol.crc16Ccitt(raw, 0, BridgeProtocol.SIZE_KEYMAP_CFG_DOWN - 2)
        buf.putShort(BridgeProtocol.SIZE_KEYMAP_CFG_DOWN - 2, crc.toShort())
        return raw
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
