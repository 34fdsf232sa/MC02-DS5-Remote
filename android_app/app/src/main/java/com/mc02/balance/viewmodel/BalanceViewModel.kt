package com.mc02.balance.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.ImuAxisSolver
import com.mc02.balance.kinematics.TwoPoseSolveResult
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.ParsedDownlinkFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.BleDiscoveredDevice
import com.mc02.balance.transport.BleGattTransport
import com.mc02.balance.transport.DemoSimulatorTransport
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.transport.TransportListener
import com.mc02.balance.transport.WifiUdpTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

data class ScopeSample(
    val timeSec: Float,
    val rollDeg: Float,
    val pitchDeg: Float,
    val gyroYRadS: Float,
    val qHipLf: Float,
    val qHipLr: Float,
    val qHipRf: Float,
    val qHipRr: Float,
    val tauHipLf: Float,
    val tauHipLr: Float,
    val dqWheelL: Float,
    val dqWheelR: Float,
    val tauWheelL: Float,
    val tauWheelR: Float
)

data class BenchmarkResultUi(
    val minUs: Int,
    val avgUs: Int,
    val maxUs: Int,
    val iterations: Int,
    val modelLabel: String
)

data class BalanceUiState(
    val linkMode: LinkMode = LinkMode.DISCONNECTED,
    val linkConnected: Boolean = false,
    val linkMessage: String = "未连接（支持 Pico 2 W Wi-Fi SoftAP 192.168.4.1 / BLE GATT / 离线仿真）",
    val wifiHostInput: String = BridgeProtocol.DEFAULT_WIFI_HOST,
    val telemetryHz: Int = 0,
    val rxTelemetryCount: Long = 0L,
    val telemetry: TelemetryFrame = TelemetryFrame(),
    val bridgeStatus: BridgeStatusFrame = BridgeStatusFrame(),
    val leftLegPose: ClosedChainLegPose = WheelLegKinematics.solveLeft(0.425f, -0.225f),
    val rightLegPose: ClosedChainLegPose = WheelLegKinematics.solveRight(0.425f, -0.225f),
    val hipOffsetsMrad: IntArray = IntArray(4) {
        (BridgeProtocol.PRESET_HIP_OFFSETS_RAD[it] * 1000f).roundToInt()
    },
    val lastAckBanner: String = "",
    val lastAckSuccess: Boolean = true,
    val lastAckTimestamp: String = "",
    val ackBannerVisible: Boolean = false,
    val pose1LevelSensorAcc: FloatArray? = null,
    val pose2NoseDownSensorAcc: FloatArray? = null,
    val imuSolveResult: TwoPoseSolveResult? = null,
    val scopePaused: Boolean = false,
    val scopeSamples: List<ScopeSample> = emptyList(),
    val benchmarkResult: BenchmarkResultUi? = null,
    val teleopMaxVx: Float = 1.2f,
    val teleopMaxWz: Float = 2.5f,
    val teleopMaxDz: Float = 0.04f
)

class BalanceViewModel(application: Application) : AndroidViewModel(application), TransportListener {
    companion object {
        const val MAX_SCOPE_SAMPLES = 240

        /** Commands the MCU rejects with ACK_ERR_ARMED; blocked locally too while telemetry reports ARMED. */
        private val ARMED_INTERLOCKED_CMDS = setOf(
            BridgeProtocol.ACT_CALIBRATE_IMU,
            BridgeProtocol.ACT_SET_IMU_AXIS_MAP,
            BridgeProtocol.ACT_ZERO_HIPS_NOMINAL,
            BridgeProtocol.ACT_ZERO_HIPS_PRESET,
            BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM,
            BridgeProtocol.ACT_SET_WHEEL_MAP,
            BridgeProtocol.ACT_SET_MODEL_AND_MIT,
            BridgeProtocol.ACT_TIMED_RUN,
            BridgeProtocol.ACT_RUN_BENCHMARK
        )
    }

    private val _uiState = MutableStateFlow(BalanceUiState())
    val uiState: StateFlow<BalanceUiState> = _uiState.asStateFlow()

    private val wifiTransport = WifiUdpTransport(application, this)
    private val bleTransport = BleGattTransport(application, this)
    private val simTransport = DemoSimulatorTransport(this)

    val bleDevices: StateFlow<List<BleDiscoveredDevice>> = bleTransport.discoveredDevices
    val bleScanning: StateFlow<Boolean> = bleTransport.isScanning

    private val cmdSeq = AtomicInteger(1)
    private val rxWindowCount = AtomicInteger(0)
    private val scopeLock = Any()
    private val scopeRing = ArrayDeque<ScopeSample>(MAX_SCOPE_SAMPLES)
    private var scopeStartMs = System.currentTimeMillis()
    private var scopeDecimator = 0

    init {
        // Measure live incoming 0x82 telemetry Hz once per second
        viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(1000L)
                val hz = rxWindowCount.getAndSet(0)
                _uiState.update { it.copy(telemetryHz = hz) }
            }
        }
    }

    override fun onConnectionChanged(connected: Boolean, message: String) {
        _uiState.update { it.copy(linkConnected = connected, linkMessage = message) }
    }

    override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
        when (frame) {
            is TelemetryFrame -> {
                rxWindowCount.incrementAndGet()
                val leftPose = WheelLegKinematics.solveLeft(frame.qHipRad[0], frame.qHipRad[1])
                val rightPose = WheelLegKinematics.solveRight(frame.qHipRad[2], frame.qHipRad[3])

                // Derive current hip zero offsets from p_raw - sgn * q_hip when motors are online
                val hipSigns = intArrayOf(-1, -1, 1, 1)
                val derivedOffsets = _uiState.value.hipOffsetsMrad.copyOf()
                for (i in 0..3) {
                    if (frame.isHipMotorOnline(i)) {
                        val offRad = frame.pHipRawRad[i] - hipSigns[i] * frame.qHipRad[i]
                        derivedOffsets[i] = (offRad * 1000f).roundToInt()
                    }
                }

                // Append to oscilloscope buffer at 25 Hz (every 2nd 50 Hz packet) -> ~10 s window
                var updatedScope: List<ScopeSample>? = null
                if (!_uiState.value.scopePaused) {
                    scopeDecimator++
                    if ((scopeDecimator and 1) == 0) {
                        val tSec = (System.currentTimeMillis() - scopeStartMs) * 0.001f
                        val sample = ScopeSample(
                            timeSec = tSec,
                            rollDeg = frame.rollDeg,
                            pitchDeg = frame.pitchDeg,
                            gyroYRadS = frame.gyroRadS[1],
                            qHipLf = frame.qHipRad[0],
                            qHipLr = frame.qHipRad[1],
                            qHipRf = frame.qHipRad[2],
                            qHipRr = frame.qHipRad[3],
                            tauHipLf = frame.tauHipNm[0],
                            tauHipLr = frame.tauHipNm[1],
                            dqWheelL = frame.dqWheelRadS[0],
                            dqWheelR = frame.dqWheelRadS[1],
                            tauWheelL = frame.tauWheelNm[0],
                            tauWheelR = frame.tauWheelNm[1]
                        )
                        synchronized(scopeLock) {
                            if (scopeRing.size >= MAX_SCOPE_SAMPLES) {
                                scopeRing.removeFirst()
                            }
                            scopeRing.addLast(sample)
                            updatedScope = scopeRing.toList()
                        }
                    }
                }

                _uiState.update { prev ->
                    prev.copy(
                        linkConnected = true,
                        rxTelemetryCount = prev.rxTelemetryCount + 1L,
                        telemetry = frame,
                        leftLegPose = leftPose,
                        rightLegPose = rightPose,
                        hipOffsetsMrad = derivedOffsets,
                        scopeSamples = updatedScope ?: prev.scopeSamples
                    )
                }
            }

            is BridgeStatusFrame -> {
                _uiState.update { prev ->
                    prev.copy(
                        linkConnected = true,
                        bridgeStatus = frame
                    )
                }
            }

            is AckFrame -> {
                handleAckFrame(frame)
            }
        }
    }

    private fun handleAckFrame(ack: AckFrame) {
        val cmdLabel = BridgeProtocol.cmdName(ack.cmdId)
        val statusMsg = BridgeProtocol.ackStatusMessage(ack.status)
        val banner = if (ack.isOk) {
            when (ack.cmdId) {
                BridgeProtocol.ACT_ZERO_HIPS_NOMINAL,
                BridgeProtocol.ACT_ZERO_HIPS_PRESET,
                BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM ->
                    "[$cmdLabel] 成功: off=[${ack.resultI16.joinToString(", ")}] mrad"
                BridgeProtocol.ACT_RUN_BENCHMARK ->
                    "[$cmdLabel] min=${ack.resultI16[0]}µs avg=${ack.resultI16[1]}µs max=${ack.resultI16[2]}µs (${ack.resultI16[3]}次)"
                else -> "[$cmdLabel] $statusMsg"
            }
        } else {
            "[$cmdLabel] 失败: $statusMsg"
        }

        _uiState.update { prev ->
            val newBench = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_RUN_BENCHMARK) {
                BenchmarkResultUi(
                    minUs = ack.resultI16[0],
                    avgUs = ack.resultI16[1],
                    maxUs = ack.resultI16[2],
                    iterations = ack.resultI16[3],
                    modelLabel = if (prev.telemetry.isFullModel) "full_actor (145D)" else "chassis_actor (125D)"
                )
            } else {
                prev.benchmarkResult
            }
            val newOffsets = if (ack.isOk && (
                    ack.cmdId == BridgeProtocol.ACT_ZERO_HIPS_NOMINAL ||
                        ack.cmdId == BridgeProtocol.ACT_ZERO_HIPS_PRESET ||
                        ack.cmdId == BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM ||
                        ack.cmdId == BridgeProtocol.ACT_PING_SENSORS
                    )
            ) {
                ack.resultI16.copyOf()
            } else {
                prev.hipOffsetsMrad
            }
            prev.copy(
                lastAckBanner = banner,
                lastAckSuccess = ack.isOk,
                lastAckTimestamp = nowHms(),
                ackBannerVisible = true,
                benchmarkResult = newBench,
                hipOffsetsMrad = newOffsets
            )
        }
    }

    private fun nowHms(): String {
        val cal = java.util.Calendar.getInstance()
        return "%02d:%02d:%02d".format(
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
            cal.get(java.util.Calendar.SECOND)
        )
    }

    fun dismissAckBanner() {
        _uiState.update { it.copy(ackBannerVisible = false) }
    }

    // ---- Link Lifecycle ----

    fun updateWifiHostInput(host: String) {
        _uiState.update { it.copy(wifiHostInput = host.trim()) }
    }

    fun connectWifi() {
        val host = _uiState.value.wifiHostInput.ifBlank { BridgeProtocol.DEFAULT_WIFI_HOST }
        disconnectAllInternal()
        resetScope()
        _uiState.update { it.copy(linkMode = LinkMode.WIFI_UDP) }
        wifiTransport.start(host, BridgeProtocol.DEFAULT_UDP_PORT)
    }

    fun startBleScan() {
        bleTransport.startScan()
    }

    fun stopBleScan() {
        bleTransport.stopScan()
    }

    fun connectBle(address: String) {
        disconnectAllInternal()
        resetScope()
        _uiState.update { it.copy(linkMode = LinkMode.BLE_GATT) }
        bleTransport.connect(address)
    }

    fun startDemoSimulator() {
        disconnectAllInternal()
        resetScope()
        _uiState.update { it.copy(linkMode = LinkMode.DEMO_SIM) }
        simTransport.start()
    }

    fun disconnectLink() {
        disconnectAllInternal()
        _uiState.update {
            it.copy(
                linkMode = LinkMode.DISCONNECTED,
                linkConnected = false,
                telemetryHz = 0,
                linkMessage = "已断开连接"
            )
        }
    }

    private fun disconnectAllInternal() {
        wifiTransport.stop()
        bleTransport.disconnect()
        simTransport.stop()
    }

    override fun onCleared() {
        disconnectAllInternal()
        super.onCleared()
    }

    // ---- Command Dispatch ----

    private fun dispatchRawCommand(bytes: ByteArray) {
        when (_uiState.value.linkMode) {
            LinkMode.WIFI_UDP -> wifiTransport.sendCommand(bytes)
            LinkMode.BLE_GATT -> bleTransport.sendCommand(bytes)
            LinkMode.DEMO_SIM -> simTransport.sendCommand(bytes)
            LinkMode.DISCONNECTED -> {
                _uiState.update {
                    it.copy(
                        lastAckBanner = "尚未连接 Pico 2 W（可先开启 Wi-Fi / BLE 或离线仿真）",
                        lastAckSuccess = false,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
            }
        }
    }

    private fun sendAppCommand(
        cmdId: Int,
        argU8: Int = 0,
        argI16: IntArray = IntArray(4),
        argF32: FloatArray = FloatArray(3)
    ) {
        // Defense-in-depth ARMED interlock: mirror the MCU-side ACK_ERR_ARMED command set so
        // calibration / policy-switch writes are never even transmitted while the chassis is armed.
        // The firmware interlock remains authoritative; E-STOP never passes through this path.
        val snapshot = _uiState.value
        if (cmdId in ARMED_INTERLOCKED_CMDS && snapshot.linkConnected && snapshot.telemetry.isArmed) {
            _uiState.update {
                it.copy(
                    lastAckBanner = "[${BridgeProtocol.cmdName(cmdId)}] 已在本机拦截: " +
                        BridgeProtocol.ackStatusMessage(BridgeProtocol.ACK_ERR_ARMED),
                    lastAckSuccess = false,
                    lastAckTimestamp = nowHms(),
                    ackBannerVisible = true
                )
            }
            return
        }
        val raw = BridgeProtocol.encodeAppCommand(
            seq = cmdSeq.getAndIncrement(),
            cmdId = cmdId,
            argU8 = argU8,
            argI16 = argI16,
            argF32 = argF32
        )
        dispatchRawCommand(raw)
    }

    /**
     * Highest-priority emergency stop: sends a 3-packet burst spaced by 15 ms so even lossy RF
     * links disarm the chassis immediately.
     */
    fun triggerEmergencyStop() {
        viewModelScope.launch(Dispatchers.IO) {
            repeat(3) { idx ->
                val raw = BridgeProtocol.encodeAppCommand(
                    seq = cmdSeq.getAndIncrement(),
                    cmdId = BridgeProtocol.ACT_EMERGENCY_STOP
                )
                dispatchRawCommand(raw)
                if (idx < 2) delay(15L)
            }
        }
    }

    fun pingSensors() = sendAppCommand(BridgeProtocol.ACT_PING_SENSORS)

    fun calibrateImuStationary() = sendAppCommand(BridgeProtocol.ACT_CALIBRATE_IMU)

    fun applyImuAxisCode(code: Int) =
        sendAppCommand(BridgeProtocol.ACT_SET_IMU_AXIS_MAP, argU8 = code.coerceIn(0, 47))

    fun captureImuPose1Level() {
        val t = _uiState.value.telemetry
        val sensorAcc = ImuAxisSolver.unmapBodyAccToSensor(t.accMps2, t.imuAxisCode)
        _uiState.update {
            it.copy(
                pose1LevelSensorAcc = sensorAcc,
                imuSolveResult = null,
                lastAckBanner = "已采样姿态 1（水平直立）: sensor=[%.2f, %.2f, %.2f] m/s²"
                    .format(sensorAcc[0], sensorAcc[1], sensorAcc[2]),
                lastAckSuccess = true,
                lastAckTimestamp = nowHms(),
                ackBannerVisible = true
            )
        }
    }

    fun captureImuPose2NoseDownAndSolve() {
        val pose1 = _uiState.value.pose1LevelSensorAcc
        if (pose1 == null) {
            _uiState.update {
                it.copy(
                    lastAckBanner = "请先采集【姿态 1：水平直立】后再采集低头姿态",
                    lastAckSuccess = false,
                    lastAckTimestamp = nowHms(),
                    ackBannerVisible = true
                )
            }
            return
        }
        val t = _uiState.value.telemetry
        val sensorAcc2 = ImuAxisSolver.unmapBodyAccToSensor(t.accMps2, t.imuAxisCode)
        val solved = ImuAxisSolver.solveFromTwoPoses(pose1, sensorAcc2)
        _uiState.update {
            it.copy(
                pose2NoseDownSensorAcc = sensorAcc2,
                imuSolveResult = solved,
                lastAckBanner = solved.message,
                lastAckSuccess = solved.ok,
                lastAckTimestamp = nowHms(),
                ackBannerVisible = true
            )
        }
    }

    fun captureHipNominalStandingZero() = sendAppCommand(BridgeProtocol.ACT_ZERO_HIPS_NOMINAL)

    fun applyHipZeroPreset(clearToRaw: Boolean) =
        sendAppCommand(BridgeProtocol.ACT_ZERO_HIPS_PRESET, argU8 = if (clearToRaw) 1 else 0)

    fun nudgeHipZeroOffset(hipIdx: Int, deltaMrad: Int) {
        if (hipIdx !in 0..3) return
        val next = _uiState.value.hipOffsetsMrad.copyOf()
        next[hipIdx] = (next[hipIdx] + deltaMrad).coerceIn(-12500, 12500)
        sendAppCommand(BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM, argI16 = next)
    }

    fun applyWheelMap(leftEscId: Int, rightEscId: Int, leftSign: Int, rightSign: Int) {
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_SET_WHEEL_MAP,
            argI16 = intArrayOf(leftEscId, rightEscId, leftSign, rightSign)
        )
    }

    fun applyModelAndMitMode(fullVehicleModel: Boolean, pureTorqueMit: Boolean) {
        val bits = (if (fullVehicleModel) 0x01 else 0x00) or (if (pureTorqueMit) 0x02 else 0x00)
        sendAppCommand(BridgeProtocol.ACT_SET_MODEL_AND_MIT, argU8 = bits)
    }

    fun applyTorqueScale(scalePct: Int) {
        val s = (scalePct.coerceIn(0, 100) / 100f)
        sendAppCommand(BridgeProtocol.ACT_SET_TORQUE_SCALE, argF32 = floatArrayOf(s, 0f, 0f))
    }

    fun applyTeleopLimits(maxVx: Float, maxWz: Float, maxDz: Float) {
        _uiState.update { it.copy(teleopMaxVx = maxVx, teleopMaxWz = maxWz, teleopMaxDz = maxDz) }
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_SET_TELEOP_LIMITS,
            argF32 = floatArrayOf(maxVx, maxWz, maxDz)
        )
    }

    fun setArmTeleop(arm: Boolean) =
        sendAppCommand(BridgeProtocol.ACT_ARM_TELEOP, argU8 = if (arm) 1 else 0)

    fun startTetheredTimedRun(durationMs: Int, vx: Float = 0f, wz: Float = 0f, dz: Float = 0f) {
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_TIMED_RUN,
            argI16 = intArrayOf(durationMs.coerceIn(500, 15000), 0, 0, 0),
            argF32 = floatArrayOf(vx, wz, dz)
        )
    }

    fun runInferenceBenchmark(iterations: Int = 100) {
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_RUN_BENCHMARK,
            argI16 = intArrayOf(iterations.coerceIn(10, 200), 0, 0, 0)
        )
    }

    fun testPicoDs5RumbleAndLed(r: Int, g: Int, b: Int, rumble: Int) {
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_PICO_RUMBLE_LED_TEST,
            argI16 = intArrayOf(r, g, b, rumble)
        )
    }

    fun setPicoDs5MacLock(locked: Boolean) =
        sendAppCommand(BridgeProtocol.ACT_PICO_LOCK_DS5_MAC, argU8 = if (locked) 1 else 0)

    fun forgetPicoBtKeys() = sendAppCommand(BridgeProtocol.ACT_PICO_FORGET_BT_KEYS)

    // ---- Oscilloscope Controls ----

    fun toggleScopePaused() {
        _uiState.update { it.copy(scopePaused = !it.scopePaused) }
    }

    fun resetScope() {
        synchronized(scopeLock) {
            scopeRing.clear()
            scopeStartMs = System.currentTimeMillis()
        }
        _uiState.update { it.copy(scopeSamples = emptyList()) }
    }

    fun exportScopeCsv(): String {
        val samples = _uiState.value.scopeSamples
        val sb = StringBuilder(samples.size * 80 + 128)
        sb.appendLine("time_s,roll_deg,pitch_deg,gyro_y_rads,q_lf_rad,q_lr_rad,q_rf_rad,q_rr_rad,tau_lf_nm,tau_lr_nm,dq_wl_rads,dq_wr_rads,tau_wl_nm,tau_wr_nm")
        for (s in samples) {
            sb.append("%.3f,%.2f,%.2f,%.3f,%.3f,%.3f,%.3f,%.3f,%.2f,%.2f,%.2f,%.2f,%.3f,%.3f\n".format(
                s.timeSec, s.rollDeg, s.pitchDeg, s.gyroYRadS,
                s.qHipLf, s.qHipLr, s.qHipRf, s.qHipRr,
                s.tauHipLf, s.tauHipLr, s.dqWheelL, s.dqWheelR, s.tauWheelL, s.tauWheelR
            ))
        }
        return sb.toString()
    }
}
