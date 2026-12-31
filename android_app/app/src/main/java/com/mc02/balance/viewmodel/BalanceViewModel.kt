package com.mc02.balance.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mc02.balance.keymap.AxisBinding
import com.mc02.balance.keymap.ConflictSeverity
import com.mc02.balance.keymap.GamepadProfile
import com.mc02.balance.keymap.KeymapRepository
import com.mc02.balance.keymap.PhysicalAxisSource
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.ChassisMode
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.KeymapWirePayload
import com.mc02.balance.protocol.ParsedDownlinkFrame
import com.mc02.balance.protocol.StandupMode
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.protocol.TelemetryExtFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.protocol.TerminalChunk
import com.mc02.balance.recording.RecordingForegroundService
import com.mc02.balance.transport.BleDiscoveredDevice
import com.mc02.balance.transport.BleGattTransport
import com.mc02.balance.transport.DemoSimulatorTransport
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.transport.TransportListener
import com.mc02.balance.transport.WifiUdpTransport
import com.mc02.balance.transport.WpmListener
import com.mc02.balance.transport.WpmPowerTelemetry
import com.mc02.balance.transport.WpmPowerTransport
import com.mc02.balance.ui.components.OrbitHeaderStatus
import com.mc02.balance.ui.components.deriveOrbitHeaderStatus
import com.mc02.balance.ui.theme.Mc02ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

data class ScopeSample(
    val timeSec: Float,
    val rollDeg: Float,
    val pitchDeg: Float,
    val yawDeg: Float = 0f,
    val gyroYRadS: Float,
    val qHipLf: Float,
    val qHipLr: Float,
    val qHipRf: Float,
    val qHipRr: Float,
    val tauHipLf: Float,
    val tauHipLr: Float,
    val tauHipRf: Float = 0f,
    val tauHipRr: Float = 0f,
    val dqWheelL: Float,
    val dqWheelR: Float,
    val tauWheelL: Float,
    val tauWheelR: Float,
    val gimbalYawDeg: Float = 0f,
    val gimbalPitchDeg: Float = 0f,
    val vEstMps: Float = 0f,
    val inferLastUs: Float = 0f,
    val wpmVoltageV: Float = 0f,
    val wpmCurrentA: Float = 0f,
    val wpmPowerW: Float = 0f,
    val wpmSagPct: Float = 0f
)

data class BenchmarkResultUi(
    val minUs: Int,
    val avgUs: Int,
    val maxUs: Int,
    val iterations: Int,
    val modelLabel: String
)

data class FloorZeroState(
    val inFlight: Boolean = false,
    val lastOp: Int? = null,
    val lastStatus: Int? = null,
    val lastDetailU32: Long = 0L,
    val canonicalMrad: List<Int> = List(4) { 0 },
    val reasons: List<String> = emptyList(),
    val unknownOutcome: Boolean = false,
    val lastUpdatedMs: Long = 0L
) {
    val checkPassed: Boolean
        get() = !inFlight && lastOp == BridgeProtocol.ZERO_FLOOR_OP_CHECK && lastStatus == BridgeProtocol.ACK_OK
}

// Some presets only bind LY and RX. Keep both dimensions of each virtual
// stick usable, sharing its configured deadzone when the other axis is unbound.
internal fun GamepadProfile.virtualAxis(source: PhysicalAxisSource): AxisBinding {
    axes.firstOrNull { it.source == source }?.let { return it }
    val sibling = when (source) {
        PhysicalAxisSource.LX -> PhysicalAxisSource.LY
        PhysicalAxisSource.LY -> PhysicalAxisSource.LX
        PhysicalAxisSource.RX -> PhysicalAxisSource.RY
        PhysicalAxisSource.RY -> PhysicalAxisSource.RX
        else -> error("Expected a stick axis")
    }
    return AxisBinding(source, deadzonePct = axes.firstOrNull { it.source == sibling }?.deadzonePct ?: 5, expoPct = 0)
}

data class BalanceUiState(
    val standupGuide: StandupGuideState = StandupGuideState(),
    val measuredZeroPending: Boolean = false,
    val measuredZeroSucceeded: Boolean = false,
    val measuredZeroMessage: String = "",
    val hipDiagMessage: String = "",
    val hipDiagPending: Boolean = false,
    val virtualPadOpen: Boolean = false,
    val virtualPadActive: Boolean = false,
    val linkMode: LinkMode = LinkMode.DISCONNECTED,
    val linkConnected: Boolean = false,
    val linkMessage: String = "未连接（支持 Pico 2 W Wi-Fi SoftAP 192.168.4.1 / BLE GATT / 离线仿真）",
    val wifiHostInput: String = BridgeProtocol.DEFAULT_WIFI_HOST,
    val telemetryHz: Int = 0,
    val rxTelemetryCount: Long = 0L,
    val lastTelemetryRxMs: Long? = null,
    val lastTelemetryEpochMs: Long = 0L,
    val isTelemetryStale: Boolean = false,
    val telemetry: TelemetryFrame = TelemetryFrame(),
    val telemetryExt: TelemetryExtFrame = TelemetryExtFrame(),
    val hasTelemetryExt: Boolean = false,
    val bridgeStatus: BridgeStatusFrame = BridgeStatusFrame(),
    val leftLegPose: ClosedChainLegPose = WheelLegKinematics.solveLeft(0.425f, -0.225f),
    val rightLegPose: ClosedChainLegPose = WheelLegKinematics.solveRight(0.425f, -0.225f),
    val lastAckBanner: String = "",
    val lastAckSuccess: Boolean = true,
    val lastAckTimestamp: String = "",
    val ackBannerVisible: Boolean = false,
    val scopePaused: Boolean = false,
    val scopeSamples: List<ScopeSample> = emptyList(),
    val benchmarkResult: BenchmarkResultUi? = null,
    val floorZero: FloorZeroState = FloorZeroState(),
    val teleopMaxVx: Float = BridgeProtocol.TELEOP_DEFAULT_MAX_VX,
    val teleopMaxWz: Float = BridgeProtocol.TELEOP_DEFAULT_MAX_WZ,
    val teleopMaxDz: Float = BridgeProtocol.TELEOP_DEFAULT_MAX_DZ,
    val teleopEnterPending: Boolean = false,
    val teleopEnterMessage: String = "",
    val teleopEnterIsError: Boolean = false,
    val estopLatchedHint: Boolean = false,
    val ds5BtDroppedAlert: Boolean = false,
    val selectedStandupMode: StandupMode = StandupMode.RL_UNIFIED_HEADLESS,
    val gimbalHoldEnabled: Boolean = true,
    val selectedChassisMode: ChassisMode = ChassisMode.FOLLOW,
    val keymapSyncStatus: String = "未同步",
    val lastPicoKeymapHash: Int? = null,
    val wpmPower: WpmPowerTelemetry = WpmPowerTelemetry(),
    val wpmHostInput: String = "192.168.4.100",
    val wpmPollingActive: Boolean = false,
    val wpmStatusMessage: String = "未连接（支持 WPM-PRO 只读 HTTP GET /api/state）",
    val mc02CliStatus: Mc02CliStatus? = null,
    val selectedGroundProfile: GroundSafeProfile = GroundSafeProfile.P4_STAND8_FULL,
    val confirmedProfileIdx: Int? = null,
    val confirmedProfileConfigVersion: Long? = null,
    val confirmedProfileHipCapCNm: Int? = null,
    val confirmedProfileWheelCapCNm: Int? = null,
    val confirmedProfileStartTiltCdeg: Int? = null,
    val confirmedProfileRunTiltCdeg: Int? = null,
    val liveProfileLimits: Map<Int, LiveProfileLimits> = emptyMap(),
    val picoVersionLabel: String = "",
    val picoCapabilities: Long = 0L,
    val buzzerMuted: Boolean? = null,
    val buzzerTier: Int = 0,
    val activeSafeProfileAck: String = "",
    val imuCalPending: Boolean = false,
    val imuCalSucceeded: Boolean = false,
    val imuCalMessage: String = "",
    val p2AdvisoryPassed: Boolean? = null,
    val p2AdvisoryStatus: String = "",
    val hipCompReadouts: Map<Int, String> = emptyMap(),
    val hipCompEntries: Map<Int, HipCompEntry> = emptyMap(),
    val preCrouchCfg: PreCrouchConfigState = PreCrouchConfigState(),
    val wheelTuneCfg: WheelTuneConfigState = WheelTuneConfigState(),
    val hipOffsetsMrad: List<Int>? = null,
    val hipWrapRecoveryPending: Boolean = false,
    val hipWrapRecoverySucceeded: Boolean = false,
    val hipWrapRecoveryMessage: String = "",
    val launchOutcomeMessage: String = "",
    val launchOutcomeIsError: Boolean = false
) {
    val hasFreshTelemetry get() = linkConnected && lastTelemetryRxMs != null && !isTelemetryStale
    val isDisarmedForFloorZero: Boolean
        get() = hasFreshTelemetry && !telemetry.isArmed && !telemetry.isHwEnabled && !telemetry.isDs5Deadman
    val canCommitFloorZero: Boolean
        get() = isDisarmedForFloorZero && floorZero.checkPassed
    val feedbackSummary get() = BusMonitor.feedbackSummary(hasFreshTelemetry, telemetry)
    val feedbackWait get() = BusMonitor.waitingFor(hasFreshTelemetry, telemetry)
    val hipDiffLeftRad: Float get() = telemetry.qHipRad[0] - telemetry.qHipRad[1]
    val hipDiffRightRad: Float get() = telemetry.qHipRad[2] - telemetry.qHipRad[3]
    val activeStandupMode: StandupMode
        get() = if (hasTelemetryExt) StandupMode.fromId(telemetryExt.standupMode) else selectedStandupMode
    val activeStandupPhase: StandupPhase
        get() = StandupPhase.fromId(telemetryExt.standupPhase)
    val activeChassisMode: ChassisMode
        get() = if (hasTelemetryExt) ChassisMode.fromId(telemetryExt.chassisMode) else selectedChassisMode
    val busPowerW: Float get() = if (wpmPower.online) wpmPower.powerW else telemetryExt.batteryV * telemetryExt.busCurrentA
    val liveBatteryVoltageV: Float?
        get() = when {
            wpmPower.online && wpmPower.voltageV > 1f -> wpmPower.voltageV
            hasTelemetryExt && telemetryExt.batteryV > 1f -> telemetryExt.batteryV
            else -> null
        }
}

class BalanceViewModel(application: Application) : AndroidViewModel(application), TransportListener, WpmListener {
    private var connectionGeneration = 0L
    private var guideConfigRevision = 0L
    private val measuredZeroRequests = GuideRequestTracker()
    private val startRequests = GuideRequestTracker()
    private val preflightRequests = StandPreflightRequests()
    private val preflightRandom = java.security.SecureRandom()
    private val pendingHipCompSeq = mutableMapOf<Int, Int>()
    private val silentProbeSeqs = mutableSetOf<Int>()
    private var connectSyncJob: Job? = null
    private var pendingImuCalSeq: Int? = null
    private var imuCalTimeout: Job? = null

    private data class PendingWrapTxn(
        val pingSeq: Int?,
        val writeSeq: Int?,
        val deltaMradByHip: Map<Int, Int>,
        val label: String,
        val generation: Long
    )
    private var pendingWrapTxn: PendingWrapTxn? = null
    private var wrapTxnTimeout: Job? = null

    private var pendingTeleopEnterTxn: TeleopEnterTxnState? = null
    private var teleopEnterTimeout: Job? = null
    private var teleopRetryJob: Job? = null
    private val ds5DropDetector = Ds5LinkDropDetector()

    @Synchronized fun dismissDs5BtDropAlert() {
        ds5DropDetector.dismissAlert()
        _uiState.update { it.copy(ds5BtDroppedAlert = false) }
        publishUiProjection(forceDisplay = true)
    }

    private val displayThrottle = DisplayThrottleGate(125L)
    private var heartbeatPulseTick: Int = 0
    private var lastProjectedRxCount: Long = -1L

    private val _navState = MutableStateFlow(NavUiState())
    val navState: StateFlow<NavUiState> = _navState.asStateFlow()

    private val _displayState = MutableStateFlow(BalanceUiState())
    val displayState: StateFlow<BalanceUiState> = _displayState.asStateFlow()

    private val _topBarState = MutableStateFlow(SafetyTopBarUiState())
    val topBarState: StateFlow<SafetyTopBarUiState> = _topBarState.asStateFlow()

    private val _orbitHeaderStatus = MutableStateFlow(OrbitHeaderStatus())
    val orbitHeaderStatus: StateFlow<OrbitHeaderStatus> = _orbitHeaderStatus.asStateFlow()

    private val _linkConnectedFlow = MutableStateFlow(false)
    val linkConnectedFlow: StateFlow<Boolean> = _linkConnectedFlow.asStateFlow()

    private fun publishUiProjection(forceDisplay: Boolean) {
        val cur = _uiState.value
        _linkConnectedFlow.value = cur.linkConnected
        val nowMs = SystemClock.elapsedRealtime()
        if (displayThrottle.shouldEmit(nowMs, force = forceDisplay)) {
            if (cur.rxTelemetryCount != lastProjectedRxCount) {
                lastProjectedRxCount = cur.rxTelemetryCount
                heartbeatPulseTick++
            }
            _displayState.value = cur
            val nextTop = cur.toTopBarUiState(heartbeatPulseTick)
            _topBarState.value = nextTop
            val isRec = diagnostics.recorder.state.value.active != null
            _orbitHeaderStatus.value = deriveOrbitHeaderStatus(nextTop, isRecording = isRec)
        }
    }

    fun selectTab(tabIndex: Int) {
        val safe = tabIndex.coerceIn(0, 5)
        _navState.update { it.copy(currentTab = safe, rlSubSheet = RlSubSheet.NONE) }
    }

    fun openRlSubSheet(sheet: RlSubSheet) {
        _navState.update { it.copy(rlSubSheet = sheet) }
    }

    fun closeRlSubSheet() {
        _navState.update { it.copy(rlSubSheet = RlSubSheet.NONE) }
    }

    fun selectGuideStep(step: Int) {
        _navState.update { it.copy(guideStep = step.coerceIn(0, 2)) }
    }

    fun selectGuideCalTab(tab: GuideCalTab) {
        _navState.update { it.copy(guideCalTab = tab) }
    }

    @Synchronized fun openStandupGuide(
        initialStep: Int = 1,
        calTab: GuideCalTab = GuideCalTab.VERTICAL_0X14
    ) {
        setVirtualPadOpen(false)
        _navState.update {
            it.copy(
                standupGuideOpen = true,
                guideStep = initialStep.coerceIn(0, 2),
                guideCalTab = calTab
            )
        }
        _uiState.update {
            it.copy(
                launchOutcomeMessage = "",
                launchOutcomeIsError = false
            )
        }
        publishUiProjection(forceDisplay = true)
    }

    fun openStandupGuide() = openStandupGuide(initialStep = 1, calTab = GuideCalTab.VERTICAL_0X14)

    @Synchronized fun closeStandupGuide() {
        clearPreflightState()
        _navState.update { it.copy(standupGuideOpen = false) }
        _uiState.update { it.copy(standupGuide = StandupGuideState()) }
        publishUiProjection(forceDisplay = true)
    }

    @Synchronized fun setGuideConfirmation(supported: Boolean, peopleClear: Boolean, tipProtected: Boolean) {
        _navState.update {
            it.copy(
                guideSupported = supported,
                guidePeopleClear = peopleClear,
                guideTipProtected = tipProtected
            )
        }
    }

    /** Optional manual P2-only 0x17 advisory snapshot (never blocks P0..P5 or kicks out Step 3). */
    @Synchronized fun requestP2PreflightAdvisory() {
        val state = _uiState.value
        if (!state.linkConnected) return
        preflightRequests.cancel()
        val now = SystemClock.elapsedRealtime()
        val nonce = generatePreflightNonce()
        val request = preflightRequests.begin(
            cmdSeq.getAndIncrement(), nonce, now, connectionGeneration, now
        ) ?: return
        _uiState.update {
            it.copy(
                p2AdvisoryPassed = null,
                p2AdvisoryStatus = "正在请求 P2 只读 0x17 核验..."
            )
        }
        publishUiProjection(forceDisplay = true)
        transmit(request)
    }

    private fun generatePreflightNonce(): Long {
        var nonce: Long
        do {
            nonce = preflightRandom.nextInt().toLong() and 0xFFFFFFFFL
        } while (nonce == 0L)
        return nonce
    }

    private fun clearPreflightState() {
        preflightRequests.cancel()
    }

    @Synchronized fun calibrateImuStatic() {
        val state = _uiState.value
        if (!state.isDisarmedForFloorZero || state.imuCalPending) return
        val seq = cmdSeq.getAndIncrement() and 0xFF
        val gen = connectionGeneration
        pendingImuCalSeq = seq
        imuCalTimeout?.cancel()
        _uiState.update {
            it.copy(
                imuCalPending = true,
                imuCalSucceeded = false,
                imuCalMessage = "正在执行 0x03 BMI088 静置水平校准，请保持车身完全静止..."
            )
        }
        publishUiProjection(forceDisplay = true)
        dispatchRawCommand(BridgeProtocol.encodeCalibrateImu(seq))
        imuCalTimeout = viewModelScope.launch {
            delay(6000L)
            synchronized(this@BalanceViewModel) {
                if (pendingImuCalSeq == seq && connectionGeneration == gen) {
                    pendingImuCalSeq = null
                    _uiState.update {
                        it.copy(
                            imuCalPending = false,
                            imuCalSucceeded = false,
                            imuCalMessage = "0x03 IMU 校准应答超时，请检查连接后重试"
                        )
                    }
                    publishUiProjection(forceDisplay = true)
                }
            }
        }
    }

    @Synchronized fun queryAllHipComp() {
        val state = _uiState.value
        if (!state.linkConnected) return
        pendingHipCompSeq.clear()
        for (hipIdx in 0..3) {
            val seq = cmdSeq.getAndIncrement() and 0xFF
            pendingHipCompSeq[seq] = hipIdx
            dispatchRawCommand(BridgeProtocol.encodeQueryHipComp(seq, hipIdx))
        }
    }

    @Synchronized fun applyHipComp(
        hipIndex: Int,
        kpScalePct: Int,
        ffScalePct: Int,
        coulombCNm: Int,
        maxTauCNm: Int
    ) {
        if (hipIndex !in 0..3) return
        val safeKp = kpScalePct.coerceIn(BridgeProtocol.HIP_COMP_KP_MIN, BridgeProtocol.HIP_COMP_KP_MAX)
        val safeFf = ffScalePct.coerceIn(BridgeProtocol.HIP_COMP_FF_MIN, BridgeProtocol.HIP_COMP_FF_MAX)
        val safeCoul = coulombCNm.coerceIn(BridgeProtocol.HIP_COMP_COULOMB_MIN_CNM, BridgeProtocol.HIP_COMP_COULOMB_MAX_CNM)
        val safeMaxTau = maxTauCNm.coerceIn(0, BridgeProtocol.HIP_COMP_MAX_TAU_UI_CAP_CNM)
        val seq = cmdSeq.getAndIncrement() and 0xFF
        pendingHipCompSeq[seq] = hipIndex
        dispatchRawCommand(
            BridgeProtocol.encodeSetHipComp(
                seq = seq,
                hipIndex = hipIndex,
                kpScalePct = safeKp,
                ffScalePct = safeFf,
                coulombCNm = safeCoul,
                maxTauCNm = safeMaxTau
            )
        )
    }

    /**
     * Paced read-only firmware sync handshake on connect (45 ms spacing to protect Pico lwIP pbufs).
     * Automatically hydrates live 0x25, 0x18(0xFF), 0x1A, 0x1F(0..3), and 0x1B parameters so
     * firmware updates take effect in UI immediately without an App rebuild.
     */
    private fun startConnectSyncHandshake(expectedGen: Long) {
        connectSyncJob?.cancel()
        connectSyncJob = viewModelScope.launch {
            delay(180L)
            if (connectionGeneration != expectedGen || !_uiState.value.linkConnected) return@launch

            fun sendSilentProbe(trackHipIdx: Int? = null, buildFrame: (Int) -> ByteArray) {
                val seq = cmdSeq.getAndIncrement() and 0xFF
                synchronized(this@BalanceViewModel) {
                    silentProbeSeqs.add(seq)
                    if (trackHipIdx != null) pendingHipCompSeq[seq] = trackHipIdx
                }
                dispatchRawCommand(buildFrame(seq))
            }

            sendSilentProbe { BridgeProtocol.encodePicoGetVersion(it) }
            delay(45L)
            if (connectionGeneration != expectedGen || !_uiState.value.linkConnected) return@launch

            sendSilentProbe { BridgeProtocol.encodeQueryActiveSafeProfile(it) }
            delay(45L)
            if (connectionGeneration != expectedGen || !_uiState.value.linkConnected) return@launch

            sendSilentProbe { BridgeProtocol.encodePreCrouchCfg(it, BridgeProtocol.PRECROUCH_OP_QUERY) }
            delay(45L)
            if (connectionGeneration != expectedGen || !_uiState.value.linkConnected) return@launch

            for (hipIdx in 0..3) {
                if (connectionGeneration != expectedGen || !_uiState.value.linkConnected) return@launch
                sendSilentProbe(trackHipIdx = hipIdx) { BridgeProtocol.encodeQueryHipComp(it, hipIdx) }
                delay(45L)
            }
            if (connectionGeneration != expectedGen || !_uiState.value.linkConnected) return@launch

            sendSilentProbe { BridgeProtocol.encodeWheelTuneCfg(it, BridgeProtocol.WHEEL_TUNE_OP_QUERY) }
            delay(45L)
            if (connectionGeneration != expectedGen || !_uiState.value.linkConnected) return@launch

            sendSilentProbe { BridgeProtocol.encodePingSensors(it) }
        }
    }

    @Synchronized fun queryHipOffsetsPing() {
        val state = _uiState.value
        if (!state.linkConnected) return
        val seq = cmdSeq.getAndIncrement() and 0xFF
        dispatchRawCommand(BridgeProtocol.encodePingSensors(seq))
    }

    @Synchronized fun applyDetectedHipWrap(detection: HipWrapDetection) {
        val deltas = detection.fixes.associate { it.hipIdx to it.deltaOffsetMrad }
        val desc = detection.fixes.joinToString(" · ") { "${it.hipName} ${it.turnLabel}" }
        recoverHipWrap(deltas, desc)
    }

    @Synchronized fun adjustSingleHipByTurns(hipIdx: Int, deltaQTurns: Int) {
        if (hipIdx !in 0..3 || deltaQTurns == 0) return
        val deltaOff = BridgeProtocol.hipWrapDeltaOffsetMrad(hipIdx, removeTurnsM = -deltaQTurns)
        val hipShort = BridgeProtocol.HIP_NAMES[hipIdx].substringBefore(' ')
        val label = "$hipShort ${if (deltaQTurns > 0) "+$deltaQTurns" else "$deltaQTurns"} 圈 ($deltaOff mrad)"
        recoverHipWrap(mapOf(hipIdx to deltaOff), label)
    }

    /**
     * Safe 2-step 0x02 (read exact live offsets) -> 0x07 (write adjusted offsets + Sector 7 Flash) flow
     * for Xiaomi 9:1 single-turn (+/-2*pi/9 = +/-698 mrad) power-cycle wrap recovery.
     * Strictly disarmed-only and never energizes motors.
     */
    @Synchronized fun recoverHipWrap(deltaMradByHip: Map<Int, Int>, label: String) {
        val state = _uiState.value
        if (!state.isDisarmedForFloorZero || state.hipWrapRecoveryPending || deltaMradByHip.isEmpty()) return
        val pingSeq = cmdSeq.getAndIncrement() and 0xFF
        val gen = connectionGeneration
        pendingWrapTxn = PendingWrapTxn(
            pingSeq = pingSeq,
            writeSeq = null,
            deltaMradByHip = deltaMradByHip,
            label = label,
            generation = gen
        )
        wrapTxnTimeout?.cancel()
        wrapTxnTimeout = viewModelScope.launch {
            delay(5000L)
            synchronized(this@BalanceViewModel) {
                val txn = pendingWrapTxn
                if (txn != null && txn.generation == gen) {
                    pendingWrapTxn = null
                    _uiState.update {
                        it.copy(
                            hipWrapRecoveryPending = false,
                            hipWrapRecoverySucceeded = false,
                            hipWrapRecoveryMessage = "跳圈恢复应答超时（请重新读取 0x02 核对零偏后再试）"
                        )
                    }
                    publishUiProjection(forceDisplay = true)
                }
            }
        }
        _uiState.update {
            it.copy(
                hipWrapRecoveryPending = true,
                hipWrapRecoverySucceeded = false,
                hipWrapRecoveryMessage = "正在读取当前四髋零偏 [0x02] ($label)..."
            )
        }
        publishUiProjection(forceDisplay = true)
        dispatchRawCommand(BridgeProtocol.encodePingSensors(pingSeq))
    }

    /**
     * 1-tap unlimited DS5 teleop entry sequence:
     * 1) Clamp [maxVx, maxWz, maxDz] strictly to v4.1 verified safe caps (1.20 m/s, 2.50 rad/s, 0.05 m),
     * 2) Send 0x0B (ACT_SET_TELEOP_LIMITS) -> await ACK status==0,
     * 3) Immediately send 0x0C (ACT_ARM_TELEOP, arg_u8=1) -> await ACK status==0 & result_i16[0]==1.
     * Motors stay unenergized (hw_enabled=0) until operator single-taps DS5 L1.
     */
    @Synchronized fun enterTeleopModeOneTap(
        maxVx: Float = _uiState.value.teleopMaxVx,
        maxWz: Float = _uiState.value.teleopMaxWz,
        maxDz: Float = _uiState.value.teleopMaxDz
    ) {
        val state = _uiState.value
        if (!state.linkConnected || state.telemetry.isArmed || state.teleopEnterPending) return
        val safeVx = BridgeProtocol.clampTeleopVx(maxVx)
        val safeWz = BridgeProtocol.clampTeleopWz(maxWz)
        val safeDz = BridgeProtocol.clampTeleopDz(maxDz)
        val limitsSeq = cmdSeq.getAndIncrement() and 0xFF
        val gen = connectionGeneration
        pendingTeleopEnterTxn = TeleopEnterTxnState(
            limitsSeq = limitsSeq,
            armSeq = null,
            retryUsed = false,
            generation = gen
        )
        teleopRetryJob?.cancel()
        teleopRetryJob = null
        teleopEnterTimeout?.cancel()
        teleopEnterTimeout = viewModelScope.launch {
            delay(5000L)
            synchronized(this@BalanceViewModel) {
                val txn = pendingTeleopEnterTxn
                if (txn != null && txn.generation == gen) {
                    teleopRetryJob?.cancel()
                    teleopRetryJob = null
                    pendingTeleopEnterTxn = null
                    _uiState.update {
                        it.copy(
                            teleopEnterPending = false,
                            teleopEnterIsError = true,
                            teleopEnterMessage = "进入遥控模式应答超时，请检查链路状态后重试"
                        )
                    }
                    publishUiProjection(forceDisplay = true)
                }
            }
        }
        _uiState.update {
            val clearDrop = state.telemetry.isDs5Online || state.bridgeStatus.isBtConnected
            if (clearDrop) ds5DropDetector.dismissAlert()
            it.copy(
                teleopMaxVx = safeVx,
                teleopMaxWz = safeWz,
                teleopMaxDz = safeDz,
                ds5BtDroppedAlert = if (clearDrop) false else it.ds5BtDroppedAlert,
                teleopEnterPending = true,
                teleopEnterIsError = false,
                teleopEnterMessage = "步骤 1/2：正在同步安全限幅 [0x0B] (VX %.2f / WZ %.2f / DZ %.2f)...".format(
                    java.util.Locale.ROOT, safeVx, safeWz, safeDz
                )
            )
        }
        publishUiProjection(forceDisplay = true)
        dispatchRawCommand(
            BridgeProtocol.encodeAppCommand(
                seq = limitsSeq,
                cmdId = BridgeProtocol.ACT_SET_TELEOP_LIMITS,
                argU8 = 0,
                argI16 = IntArray(4),
                argF32 = floatArrayOf(safeVx, safeWz, safeDz)
            )
        )
    }

    @Synchronized fun exitTeleopMode() {
        teleopRetryJob?.cancel()
        teleopRetryJob = null
        teleopEnterTimeout?.cancel()
        pendingTeleopEnterTxn = null
        _uiState.update {
            it.copy(
                teleopEnterPending = false,
                teleopEnterIsError = false,
                teleopEnterMessage = "已下发退出遥控 / 解除急停指令 [0x0C=0]"
            )
        }
        publishUiProjection(forceDisplay = true)
        setArmTeleop(false)
    }

    /**
     * Explicit 0x0C(0) disarm & floor_estop_ latch clear after 0x01 Emergency Stop.
     * Keeps 0x01 safety intact while letting operators clear floor_estop_ in 1 tap so DS5 L1 works again.
     */
    @Synchronized fun clearEstopLatch() {
        if (!_uiState.value.linkConnected) return
        teleopRetryJob?.cancel()
        teleopRetryJob = null
        teleopEnterTimeout?.cancel()
        pendingTeleopEnterTxn = null
        _uiState.update {
            it.copy(
                teleopEnterPending = false,
                teleopEnterIsError = false,
                teleopEnterMessage = "正在发送解除急停锁存 [0x0C=0]..."
            )
        }
        publishUiProjection(forceDisplay = true)
        setArmTeleop(false)
    }

    @Synchronized fun verticalHipCalibration(apply: Boolean) {
        val state = _uiState.value
        if (!state.isDisarmedForFloorZero || state.measuredZeroPending) return
        val op = if (apply) 3 else 2
        val now = SystemClock.elapsedRealtime()
        var seq: Int? = null
        repeat(256) {
            if (seq == null) {
                val candidate = cmdSeq.getAndIncrement() and 255
                if (measuredZeroRequests.begin(candidate, BridgeProtocol.ACT_ZERO_HIPS_MEASURED, op, connectionGeneration, now)) seq = candidate
            }
        }
        val requestSeq = seq ?: return
        guideConfigRevision++
        _uiState.update { it.copy(measuredZeroPending = true, measuredZeroSucceeded = false, measuredZeroMessage = "等待垂直标定${if (apply) "写零偏" else "预览"}应答") }
        publishUiProjection(forceDisplay = true)
        dispatchRawCommand(BridgeProtocol.encodeAction(requestSeq, BridgeProtocol.ACT_ZERO_HIPS_MEASURED, op))
        viewModelScope.launch {
            delay(6000L)
            if (measuredZeroRequests.pending?.seq == requestSeq) {
                measuredZeroRequests.cancel()
                _uiState.update { it.copy(measuredZeroPending = false, measuredZeroSucceeded = false, measuredZeroMessage = "应答超时，写入结果未知，请重新读取零偏核对") }
                publishUiProjection(forceDisplay = true)
            }
        }
    }
    companion object {
        const val MAX_SCOPE_SAMPLES = 240
        private const val PREFS_NAME = "mc02_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
    }

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _themeMode = MutableStateFlow(loadSavedThemeMode())
    val themeMode: StateFlow<Mc02ThemeMode> = _themeMode.asStateFlow()

    private val _uiState = MutableStateFlow(BalanceUiState())
    val uiState: StateFlow<BalanceUiState> = _uiState.asStateFlow()

    val diagnostics = DiagnosticLog(application.noBackupFilesDir)
    val keymapRepository = KeymapRepository(application)
    val keymapProfiles: StateFlow<List<GamepadProfile>> = keymapRepository.profiles
    val activeKeymapProfile: StateFlow<GamepadProfile> = keymapRepository.activeProfile

    private val wifiTransport = WifiUdpTransport(application, this)
    private val bleTransport = BleGattTransport(application, this)
    private val simTransport = DemoSimulatorTransport(this)
    private val wpmTransport = WpmPowerTransport(application, this)

    val bleDevices: StateFlow<List<BleDiscoveredDevice>> = bleTransport.discoveredDevices
    val bleScanning: StateFlow<Boolean> = bleTransport.isScanning

    private val cmdSeq = AtomicInteger(1)
    private var pendingFloorZeroSeq: Int? = null
    private var floorZeroTimeout: Job? = null
    private var pendingHipDiagSeq: Int? = null
    private var pendingHipDiagCmdId: Int? = null
    private var pendingHipDiagGeneration: Long = -1L
    private var hipDiagTimeout: Job? = null
    private val rxWindowCount = AtomicInteger(0)
    private val scopeLock = Any()
    private val scopeRing = ArrayDeque<ScopeSample>(MAX_SCOPE_SAMPLES)
    private var scopeStartMs = System.currentTimeMillis()
    private var scopeDecimator = 0
    private var demoWpmDecimator = 0
    private var demoWpmLastMs = 0L
    private var demoWpmEnergyMwh = 0f
    private var demoWpmChargeMah = 0f
    private var demoWpmState = WpmPowerTelemetry()

    init {
        diagnostics.recorder.onSessionStateChanged = { sessionId ->
            if (sessionId != null) {
                RecordingForegroundService.start(application, sessionId)
            } else {
                RecordingForegroundService.stop(application)
            }
            _orbitHeaderStatus.value = deriveOrbitHeaderStatus(_topBarState.value, isRecording = sessionId != null)
        }
        viewModelScope.launch {
            diagnostics.cliStatus.collect { status ->
                _uiState.update { it.copy(mc02CliStatus = status) }
                publishUiProjection(forceDisplay = true)
            }
        }
        // Measure live incoming 0x82 telemetry Hz once per second & monitor 500 ms link staleness
        viewModelScope.launch(Dispatchers.Default) {
            var tick = 0
            while (isActive) {
                delay(250L)
                tick++
                updateTelemetryAge(updateHz = tick % 4 == 0)
            }
        }
    }

    @Synchronized private fun updateTelemetryAge(updateHz: Boolean) {
        val s = _uiState.value
        if (!s.linkConnected) {
            if (updateHz) rxWindowCount.set(0)
            return
        }
        val fresh = BusMonitor.fresh(true, s.lastTelemetryRxMs, android.os.SystemClock.elapsedRealtime())
        if (!fresh) diagnostics.feedback(BusMonitor.waitingFor(false, s.telemetry))
        val hz = if (updateHz) rxWindowCount.getAndSet(0) else s.telemetryHz
        val changed = (s.isTelemetryStale != !fresh) || (s.telemetryHz != hz)
        if (changed) {
            _uiState.update { it.copy(isTelemetryStale = !fresh, telemetryHz = hz) }
            publishUiProjection(forceDisplay = true)
        }
    }

    private fun loadSavedThemeMode(): Mc02ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, Mc02ThemeMode.VOID.name)
        return runCatching { Mc02ThemeMode.valueOf(raw ?: Mc02ThemeMode.VOID.name) }
            .getOrDefault(Mc02ThemeMode.VOID)
    }

    fun setThemeMode(mode: Mc02ThemeMode) {
        if (_themeMode.value == mode) return
        _themeMode.value = mode
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    override fun onScanError(message: String) {
        _uiState.update { it.copy(linkMessage = message) }
        publishUiProjection(forceDisplay = true)
    }

    @Synchronized override fun onFrameErrors(count: Long) {
        diagnostics.frameErrors(count)
        clearPreflightState()
    }

    @Synchronized override fun onConnectionChanged(connected: Boolean, message: String) {
        clearPreflightState()
        connectionGeneration++
        connectSyncJob?.cancel()
        silentProbeSeqs.clear()
        measuredZeroRequests.cancel()
        startRequests.cancel()
        pendingHipCompSeq.clear()
        pendingImuCalSeq = null
        imuCalTimeout?.cancel()
        teleopRetryJob?.cancel()
        teleopRetryJob = null
        teleopEnterTimeout?.cancel()
        pendingTeleopEnterTxn = null
        ds5DropDetector.reset()
        _uiState.update { it.copy(
            measuredZeroPending = false,
            measuredZeroSucceeded = if (it.measuredZeroPending) false else it.measuredZeroSucceeded,
            measuredZeroMessage = if (it.measuredZeroPending) "连接已变化，标定应答归属失效，写入结果未知" else it.measuredZeroMessage,
            imuCalPending = false,
            teleopEnterPending = false,
            estopLatchedHint = false,
            ds5BtDroppedAlert = false
        ) }
        if (!connected && _uiState.value.linkConnected) {
            setVirtualPadOpen(false)
            clearDispatchQueue()
            pendingFloorZeroSeq?.let { finishFloorZeroUnknown(it, "link closed") }
            clearPendingHipDiag("连接已断开，髋诊断请求已取消")
        }
        diagnostics.connection(_uiState.value.linkMode.name, connected)
        _uiState.update {
            it.copy(
                lastTelemetryRxMs = if (connected) it.lastTelemetryRxMs else null,
                linkConnected = connected,
                linkMessage = message,
                isTelemetryStale = if (!connected) false else it.isTelemetryStale,
                floorZero = if (!connected && it.floorZero.checkPassed) FloorZeroState() else it.floorZero
            )
        }
        publishUiProjection(forceDisplay = true)
        if (connected) {
            startConnectSyncHandshake(connectionGeneration)
        }
    }

    @Synchronized override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
        diagnostics.receive(frame)
        when (frame) {
            is TerminalChunk -> Unit
            is TelemetryFrame -> {
                if (_uiState.value.lastTelemetryRxMs != null && frame.uptimeMs < _uiState.value.telemetry.uptimeMs) {
                    connectionGeneration++
                    clearPreflightState()
                    measuredZeroRequests.cancel()
                    startRequests.cancel()
                }
                val rxMs = android.os.SystemClock.elapsedRealtime()
                rxWindowCount.incrementAndGet()
                val nowMs = System.currentTimeMillis()
                val leftPose = WheelLegKinematics.solveLeft(frame.qHipRad[0], frame.qHipRad[1])
                val rightPose = WheelLegKinematics.solveRight(frame.qHipRad[2], frame.qHipRad[3])
                diagnostics.updateKinematics(leftPose, rightPose)

                // Append to oscilloscope buffer at 25 Hz (every 2nd 50 Hz packet) -> ~10 s window
                var updatedScope: List<ScopeSample>? = null
                if (!_uiState.value.scopePaused) {
                    scopeDecimator++
                    if ((scopeDecimator and 1) == 0) {
                        val tSec = (nowMs - scopeStartMs) * 0.001f
                        val stateSnap = _uiState.value
                        val ext = stateSnap.telemetryExt
                        val wpm = stateSnap.wpmPower
                        val sample = ScopeSample(
                            timeSec = tSec,
                            rollDeg = frame.rollDeg,
                            pitchDeg = frame.pitchDeg,
                            yawDeg = frame.yawDeg,
                            gyroYRadS = frame.gyroRadS[1],
                            qHipLf = frame.qHipRad[0],
                            qHipLr = frame.qHipRad[1],
                            qHipRf = frame.qHipRad[2],
                            qHipRr = frame.qHipRad[3],
                            tauHipLf = frame.tauHipNm[0],
                            tauHipLr = frame.tauHipNm[1],
                            tauHipRf = frame.tauHipNm[2],
                            tauHipRr = frame.tauHipNm[3],
                            dqWheelL = frame.dqWheelRadS[0],
                            dqWheelR = frame.dqWheelRadS[1],
                            tauWheelL = frame.tauWheelNm[0],
                            tauWheelR = frame.tauWheelNm[1],
                            gimbalYawDeg = Math.toDegrees(ext.gimbalYawRad.toDouble()).toFloat(),
                            gimbalPitchDeg = Math.toDegrees(ext.gimbalPitchRad.toDouble()).toFloat(),
                            vEstMps = ext.vEstMps,
                            inferLastUs = frame.inferLastUs.toFloat(),
                            wpmVoltageV = if (wpm.online) wpm.voltageV else 0f,
                            wpmCurrentA = if (wpm.online) wpm.currentA else 0f,
                            wpmPowerW = if (wpm.online) wpm.powerW else 0f,
                            wpmSagPct = if (wpm.online) wpm.busSagPct else 0f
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

                val prevSnap = _uiState.value
                val dropped = ds5DropDetector.observe(
                    nowOnline = frame.isDs5Online,
                    batteryRaw = frame.ds5Battery,
                    isArmed = frame.isArmed,
                    rlMode = frame.rlMode
                )
                if (dropped) {
                    diagnostics.recordDs5BtDropped(
                        source = "0x82",
                        armed = frame.isArmed,
                        rlMode = frame.rlMode,
                        lastBatteryRaw = ds5DropDetector.lastBatteryRaw,
                        picoFlags = prevSnap.bridgeStatus.bridgeFlags
                    )
                }
                val discreteChange = !prevSnap.linkConnected ||
                    prevSnap.isTelemetryStale ||
                    prevSnap.telemetry.isArmed != frame.isArmed ||
                    prevSnap.telemetry.isHwEnabled != frame.isHwEnabled ||
                    prevSnap.telemetry.rlMode != frame.rlMode ||
                    prevSnap.telemetry.rlFault != frame.rlFault ||
                    prevSnap.telemetry.torqueScalePct != frame.torqueScalePct ||
                    prevSnap.telemetry.isDs5Online != frame.isDs5Online ||
                    prevSnap.telemetry.ds5Battery != frame.ds5Battery ||
                    dropped

                _uiState.update { prev ->
                    val nextEstopLatched = when {
                        frame.isHwEnabled -> false
                        !frame.isArmed && frame.rlFault == BridgeProtocol.RL_FAULT_EMERGENCY_STOP -> true
                        else -> prev.estopLatchedHint
                    }
                    prev.copy(
                        linkConnected = true,
                        rxTelemetryCount = prev.rxTelemetryCount + 1L,
                        lastTelemetryRxMs = rxMs,
                        lastTelemetryEpochMs = nowMs,
                        isTelemetryStale = false,
                        telemetry = frame,
                        estopLatchedHint = nextEstopLatched,
                        ds5BtDroppedAlert = prev.ds5BtDroppedAlert || dropped,
                        floorZero = if (prev.floorZero.checkPassed &&
                            (frame.isArmed || frame.isHwEnabled || frame.isDs5Deadman)
                        ) FloorZeroState() else prev.floorZero,
                        leftLegPose = leftPose,
                        rightLegPose = rightPose,
                        scopeSamples = updatedScope ?: prev.scopeSamples
                    )
                }
                publishUiProjection(forceDisplay = discreteChange)
            }

            is TelemetryExtFrame -> {
                var demoWpmToApply: WpmPowerTelemetry? = null
                if (_uiState.value.linkMode == LinkMode.DEMO_SIM && !_uiState.value.wpmPollingActive) {
                    demoWpmDecimator++
                    if (demoWpmDecimator % 10 == 0) {
                        val nowMs = System.currentTimeMillis()
                        val dtHours = if (demoWpmLastMs > 0L) {
                            ((nowMs - demoWpmLastMs).coerceIn(0L, 2000L) / 3_600_000f)
                        } else 0f
                        demoWpmLastMs = nowMs
                        val simCurrentA = frame.busCurrentA.coerceAtLeast(0f)
                        val simVoltageV = (25.2f - simCurrentA * 0.12f).coerceIn(21.0f, 25.5f)
                        val simPowerW = simVoltageV * simCurrentA
                        demoWpmEnergyMwh += simPowerW * dtHours * 1000f
                        demoWpmChargeMah += simCurrentA * dtHours * 1000f
                        val prevDemo = demoWpmState
                        val nextBaseline = if (prevDemo.baselineVoltageV > 1f) prevDemo.baselineVoltageV else 25.2f
                        val nextMinV = if (prevDemo.sampleCount == 0L || prevDemo.minVoltageV <= 0f) {
                            simVoltageV
                        } else {
                            minOf(prevDemo.minVoltageV, simVoltageV)
                        }
                        val nextPeakA = if (prevDemo.sampleCount == 0L) simCurrentA else maxOf(prevDemo.peakCurrentA, simCurrentA)
                        val nextPeakW = if (prevDemo.sampleCount == 0L) simPowerW else maxOf(prevDemo.peakPowerW, simPowerW)
                        val simWpm = WpmPowerTelemetry(
                            online = true,
                            host = "192.168.4.100",
                            voltageV = simVoltageV,
                            currentA = simCurrentA,
                            powerW = simPowerW,
                            boardTempC = 28.5f,
                            chipTempC = 36.2f,
                            energyMwh = demoWpmEnergyMwh,
                            chargeMah = demoWpmChargeMah,
                            meterTimeMs = frame.uptimeMs,
                            outputOn = frame.standupPhase != 0,
                            wifiMode = "demo_sim",
                            uptimeMs = frame.uptimeMs,
                            sampleCount = prevDemo.sampleCount + 1L,
                            baselineVoltageV = nextBaseline,
                            minVoltageV = nextMinV,
                            peakCurrentA = nextPeakA,
                            peakPowerW = nextPeakW,
                            lastUpdateMs = nowMs
                        )
                        demoWpmState = simWpm
                        diagnostics.receiveWpmPower(simWpm)
                        demoWpmToApply = simWpm
                    }
                }
                val prevPhase = _uiState.value.telemetryExt.standupPhase
                val prevMode = _uiState.value.telemetryExt.standupMode
                _uiState.update { prev ->
                    prev.copy(
                        linkConnected = true,
                        telemetryExt = frame,
                        hasTelemetryExt = true,
                        selectedStandupMode = StandupMode.fromId(frame.standupMode),
                        selectedChassisMode = ChassisMode.fromId(frame.chassisMode),
                        gimbalHoldEnabled = frame.isGimbalHoldActive,
                        lastPicoKeymapHash = frame.activeKeymapHash,
                        wpmPower = demoWpmToApply ?: prev.wpmPower,
                        wpmStatusMessage = if (demoWpmToApply != null) "离线仿真 WPM 5 Hz (仅演示)" else prev.wpmStatusMessage
                    )
                }
                publishUiProjection(
                    forceDisplay = demoWpmToApply != null || prevPhase != frame.standupPhase || prevMode != frame.standupMode
                )
            }

            is BridgeStatusFrame -> {
                val snap = _uiState.value
                val prevBt = snap.bridgeStatus.isBtConnected
                val prevBat = snap.bridgeStatus.ds5Battery
                val fresh = snap.hasFreshTelemetry
                val dropped = ds5DropDetector.observe(
                    nowOnline = frame.isBtConnected,
                    batteryRaw = frame.ds5Battery,
                    isArmed = fresh && snap.telemetry.isArmed,
                    rlMode = if (fresh) snap.telemetry.rlMode else 0
                )
                if (dropped) {
                    diagnostics.recordDs5BtDropped(
                        source = "0x84",
                        armed = snap.telemetry.isArmed,
                        rlMode = snap.telemetry.rlMode,
                        lastBatteryRaw = ds5DropDetector.lastBatteryRaw,
                        picoFlags = frame.bridgeFlags
                    )
                }
                _uiState.update { prev ->
                    prev.copy(
                        linkConnected = true,
                        bridgeStatus = frame,
                        ds5BtDroppedAlert = prev.ds5BtDroppedAlert || dropped
                    )
                }
                publishUiProjection(forceDisplay = prevBt != frame.isBtConnected || prevBat != frame.ds5Battery || dropped)
            }

            is KeymapWirePayload -> {
                val matched = keymapRepository.matchOrImportWireFrame(frame.payload64)
                val wireHash = (frame.payload64[54].toInt() and 0xFF) or
                    ((frame.payload64[55].toInt() and 0xFF) shl 8)
                val hashHex = wireHash.toString(16).uppercase().padStart(4, '0')
                _uiState.update { prev ->
                    if (matched != null) {
                        prev.copy(
                            keymapSyncStatus = "已同步: ${matched.name} (#$hashHex)",
                            lastPicoKeymapHash = wireHash,
                            lastAckBanner = "[键位同步] 已同步「${matched.name}」(#$hashHex)",
                            lastAckSuccess = true,
                            lastAckTimestamp = nowHms(),
                            ackBannerVisible = true
                        )
                    } else {
                        prev.copy(
                            keymapSyncStatus = "键位帧校验失败",
                            lastAckBanner = "[键位同步] 收到无效键位帧",
                            lastAckSuccess = false,
                            lastAckTimestamp = nowHms(),
                            ackBannerVisible = true
                        )
                    }
                }
                publishUiProjection(forceDisplay = true)
            }

            is AckFrame -> {
                handleAckFrame(frame)
                publishUiProjection(forceDisplay = true)
            }
        }
    }

    private fun handleAckFrame(ack: AckFrame) {
        val isSilentProbe = synchronized(this) { silentProbeSeqs.remove(ack.seq) }
        if (ack.cmdId == BridgeProtocol.ACT_PING_SENSORS) {
            val activeTxn = synchronized(this) {
                val txn = pendingWrapTxn
                if (txn != null && txn.pingSeq == ack.seq && txn.generation == connectionGeneration) txn else null
            }
            if (activeTxn != null) {
                if (!ack.isOk || ack.resultI16.size < 4) {
                    synchronized(this) {
                        wrapTxnTimeout?.cancel()
                        pendingWrapTxn = null
                    }
                    val errMsg = "0x02 读取当前零偏失败: ${BridgeProtocol.ackStatusMessage(ack.status, ack.detailU32)}"
                    _uiState.update {
                        it.copy(
                            hipWrapRecoveryPending = false,
                            hipWrapRecoverySucceeded = false,
                            hipWrapRecoveryMessage = errMsg,
                            lastAckBanner = "[单髋跳圈恢复] $errMsg",
                            lastAckSuccess = false,
                            lastAckTimestamp = nowHms(),
                            ackBannerVisible = true
                        )
                    }
                    return
                }
                if (!_uiState.value.isDisarmedForFloorZero) {
                    synchronized(this) {
                        wrapTxnTimeout?.cancel()
                        pendingWrapTxn = null
                    }
                    val errMsg = "底盘状态已变为非失能，已中止 0x07 零偏写入"
                    _uiState.update {
                        it.copy(
                            hipOffsetsMrad = ack.resultI16.toList(),
                            hipWrapRecoveryPending = false,
                            hipWrapRecoverySucceeded = false,
                            hipWrapRecoveryMessage = errMsg
                        )
                    }
                    return
                }
                val updated = IntArray(4) { i -> ack.resultI16[i] + (activeTxn.deltaMradByHip[i] ?: 0) }
                val outOfBoundsIdx = updated.indexOfFirst {
                    it !in BridgeProtocol.HIP_ZERO_OFFSET_MIN_MRAD..BridgeProtocol.HIP_ZERO_OFFSET_MAX_MRAD
                }
                if (outOfBoundsIdx >= 0) {
                    synchronized(this) {
                        wrapTxnTimeout?.cancel()
                        pendingWrapTxn = null
                    }
                    val errMsg = "目标零偏越界 (${updated[outOfBoundsIdx]} mrad 超出 ±12500 mrad)，已中止写入"
                    _uiState.update {
                        it.copy(
                            hipOffsetsMrad = ack.resultI16.toList(),
                            hipWrapRecoveryPending = false,
                            hipWrapRecoverySucceeded = false,
                            hipWrapRecoveryMessage = errMsg
                        )
                    }
                    return
                }
                val writeSeq = cmdSeq.getAndIncrement() and 0xFF
                synchronized(this) {
                    pendingWrapTxn = activeTxn.copy(pingSeq = null, writeSeq = writeSeq)
                }
                _uiState.update {
                    it.copy(
                        hipOffsetsMrad = ack.resultI16.toList(),
                        hipWrapRecoveryMessage = "已读零偏 ${ack.resultI16.joinToString()}，正在写入 ${updated.joinToString()} [0x07]..."
                    )
                }
                dispatchRawCommand(BridgeProtocol.encodeSetHipZeroCustom(writeSeq, updated))
                return
            }
            if (isSilentProbe && !ack.isOk) return
            if (ack.isOk && ack.resultI16.size >= 4) {
                val msg = ack.statusMessage
                _uiState.update { prev ->
                    prev.copy(
                        hipOffsetsMrad = ack.resultI16.toList(),
                        lastAckBanner = if (isSilentProbe) prev.lastAckBanner else "[0x02 零偏查询] $msg",
                        lastAckSuccess = if (isSilentProbe) prev.lastAckSuccess else true,
                        lastAckTimestamp = if (isSilentProbe) prev.lastAckTimestamp else nowHms(),
                        ackBannerVisible = if (isSilentProbe) prev.ackBannerVisible else true
                    )
                }
            } else if (!isSilentProbe) {
                val msg = "[0x02 零偏查询] 拒绝: ${ack.statusMessage}"
                _uiState.update {
                    it.copy(
                        lastAckBanner = msg,
                        lastAckSuccess = false,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_SET_HIP_ZERO_CUSTOM) {
            val activeTxn = synchronized(this) {
                val txn = pendingWrapTxn
                if (txn != null && txn.writeSeq == ack.seq && txn.generation == connectionGeneration) {
                    wrapTxnTimeout?.cancel()
                    pendingWrapTxn = null
                    txn
                } else null
            }
            val persistedOk = (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK) != 0L
            val persistErr = (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSIST_ERR) != 0L
            val labelPrefix = activeTxn?.label?.let { "($it) " }.orEmpty()
            val msg = when {
                ack.isOk && persistedOk ->
                    "跳圈恢复完成 ${labelPrefix}· 已持久化至 Sector 7 Flash · mrad [${ack.resultI16.joinToString()}]（若仍显示历史故障=超限，可直接起立）"
                ack.isOk && persistErr ->
                    "跳圈恢复已写入 RAM ${labelPrefix}，但 Sector 7 Flash 写入失败 · mrad [${ack.resultI16.joinToString()}]"
                ack.isOk ->
                    "跳圈恢复已写入 RAM ${labelPrefix}· mrad [${ack.resultI16.joinToString()}]"
                else ->
                    "0x07 写入零偏拒绝: ${ack.statusMessage}"
            }
            _uiState.update { prev ->
                prev.copy(
                    hipOffsetsMrad = if (ack.isOk && ack.resultI16.size >= 4) ack.resultI16.toList() else prev.hipOffsetsMrad,
                    hipWrapRecoveryPending = if (activeTxn != null) false else prev.hipWrapRecoveryPending,
                    hipWrapRecoverySucceeded = if (activeTxn != null) ack.isOk else prev.hipWrapRecoverySucceeded,
                    hipWrapRecoveryMessage = if (activeTxn != null) msg else prev.hipWrapRecoveryMessage,
                    lastAckBanner = "[0x07 零偏写入] $msg",
                    lastAckSuccess = ack.isOk,
                    lastAckTimestamp = nowHms(),
                    ackBannerVisible = true
                )
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_STAND_PREFLIGHT) {
            val pending = preflightRequests.pending
            val result = preflightRequests.take(
                ack, SystemClock.elapsedRealtime(), connectionGeneration,
                pending?.confirmationMs
            ) ?: return
            _uiState.update {
                it.copy(
                    p2AdvisoryPassed = result.passed,
                    p2AdvisoryStatus = if (result.passed) {
                        "P2 0x17 通过 (cfg=v${result.configVersion ?: "--"}) · ${result.detail}"
                    } else {
                        "P2 0x17 提示 · ${result.detail}"
                    },
                    lastAckBanner = "[P2 只读预检] ${result.detail}",
                    lastAckSuccess = result.passed,
                    lastAckTimestamp = nowHms(),
                    ackBannerVisible = true
                )
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_CALIBRATE_IMU) {
            if (pendingImuCalSeq == null || ack.seq == pendingImuCalSeq) {
                imuCalTimeout?.cancel()
                pendingImuCalSeq = null
                val msg = if (ack.isOk) {
                    "0x03 BMI088 陀螺零偏静置校准完成 · 请顺手核对下方静态符号"
                } else {
                    "0x03 IMU 校准拒绝 · ${BridgeProtocol.ackStatusMessage(ack.status, ack.detailU32)}"
                }
                _uiState.update {
                    it.copy(
                        imuCalPending = false,
                        imuCalSucceeded = ack.isOk,
                        imuCalMessage = msg,
                        lastAckBanner = "[$msg]",
                        lastAckSuccess = ack.isOk,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_SET_HIP_COMP) {
            val fromPending = pendingHipCompSeq.remove(ack.seq)
            val hipIdx = (ack.reservedU32.toInt().takeIf { it in 0..3 })
                ?: fromPending
                ?: ack.detailU32.toInt().takeIf { it in 0..3 }
            if (hipIdx != null && ack.isOk && ack.resultI16.size >= 4) {
                val entry = HipCompEntry(
                    hipIdx = hipIdx,
                    kpScalePct = ack.resultI16[0],
                    ffScalePct = ack.resultI16[1],
                    coulombCNm = ack.resultI16[2],
                    maxTauCNm = ack.resultI16[3],
                    configVersion = ack.detailU32,
                    syncedFromFirmware = true
                )
                val line = entry.formatSummary()
                _uiState.update { prev ->
                    prev.copy(
                        hipCompReadouts = prev.hipCompReadouts + (hipIdx to line),
                        hipCompEntries = prev.hipCompEntries + (hipIdx to entry),
                        lastAckBanner = if (isSilentProbe) prev.lastAckBanner else "[0x1F ${BridgeProtocol.HIP_NAMES[hipIdx].substringBefore(' ')}] $line",
                        lastAckSuccess = if (isSilentProbe) prev.lastAckSuccess else true,
                        lastAckTimestamp = if (isSilentProbe) prev.lastAckTimestamp else nowHms(),
                        ackBannerVisible = if (isSilentProbe) prev.ackBannerVisible else true
                    )
                }
            } else if (!ack.isOk && !isSilentProbe) {
                val msg = "[0x1F 四髋补偿] 拒绝: ${BridgeProtocol.ackStatusMessage(ack.status, ack.detailU32)}"
                _uiState.update {
                    it.copy(
                        lastAckBanner = msg,
                        lastAckSuccess = false,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_SET_WHEEL_TUNE_CFG) {
            if (ack.isOk && ack.resultI16.size >= 4) {
                val statusMsg = ack.statusMessage
                _uiState.update { prev ->
                    prev.copy(
                        wheelTuneCfg = WheelTuneConfigState(
                            supported = true,
                            wheelGainPct = ack.resultI16[0],
                            dqwObsScalePct = ack.resultI16[1],
                            firAlphaPct = ack.resultI16[2],
                            pitchBiasCdeg = ack.resultI16[3],
                            modifiedFromDefault = (ack.reservedU32 and 1L) != 0L,
                            configVersion = ack.detailU32,
                            statusMessage = statusMsg
                        ),
                        lastAckBanner = if (isSilentProbe) prev.lastAckBanner else "[0x1B 轮控] $statusMsg",
                        lastAckSuccess = if (isSilentProbe) prev.lastAckSuccess else true,
                        lastAckTimestamp = if (isSilentProbe) prev.lastAckTimestamp else nowHms(),
                        ackBannerVisible = if (isSilentProbe) prev.ackBannerVisible else true
                    )
                }
            } else if (ack.status == BridgeProtocol.ACK_ERR_UNSUPPORTED) {
                _uiState.update { prev ->
                    prev.copy(
                        wheelTuneCfg = prev.wheelTuneCfg.copy(
                            supported = false,
                            statusMessage = BridgeProtocol.WHEEL_TUNE_UNSUPPORTED_FALLBACK
                        ),
                        lastAckBanner = if (isSilentProbe) prev.lastAckBanner else "[0x1B 轮控] ${BridgeProtocol.WHEEL_TUNE_UNSUPPORTED_FALLBACK}",
                        lastAckSuccess = if (isSilentProbe) prev.lastAckSuccess else true,
                        lastAckTimestamp = if (isSilentProbe) prev.lastAckTimestamp else nowHms(),
                        ackBannerVisible = if (isSilentProbe) prev.ackBannerVisible else true
                    )
                }
            } else if (!isSilentProbe) {
                val msg = "[0x1B 轮控] 拒绝: ${ack.statusMessage}"
                _uiState.update { prev ->
                    prev.copy(
                        lastAckBanner = msg,
                        lastAckSuccess = false,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_SET_PRECROUCH_CFG) {
            if (ack.isOk && ack.resultI16.size >= 4) {
                val enabled = (ack.reservedU32 and 1L) != 0L
                val statusMsg = ack.statusMessage
                _uiState.update { prev ->
                    prev.copy(
                        preCrouchCfg = PreCrouchConfigState(
                            supported = true,
                            enabledOverride = enabled,
                            rampMs = ack.resultI16[0],
                            maxTauCNm = ack.resultI16[1],
                            ffScalePct = ack.resultI16[2],
                            timeoutMs = ack.resultI16[3],
                            configVersion = ack.detailU32,
                            statusMessage = statusMsg
                        ),
                        lastAckBanner = if (isSilentProbe) prev.lastAckBanner else "[0x1A Stage-0] $statusMsg",
                        lastAckSuccess = if (isSilentProbe) prev.lastAckSuccess else true,
                        lastAckTimestamp = if (isSilentProbe) prev.lastAckTimestamp else nowHms(),
                        ackBannerVisible = if (isSilentProbe) prev.ackBannerVisible else true
                    )
                }
            } else if (ack.status == BridgeProtocol.ACK_ERR_UNSUPPORTED) {
                // Graceful fallback on pre-0x1A firmware: never block launch or show red error
                _uiState.update { prev ->
                    prev.copy(
                        preCrouchCfg = prev.preCrouchCfg.copy(
                            supported = false,
                            enabledOverride = null,
                            statusMessage = BridgeProtocol.PRECROUCH_UNSUPPORTED_FALLBACK
                        ),
                        lastAckBanner = if (isSilentProbe) prev.lastAckBanner else "[0x1A Stage-0] ${BridgeProtocol.PRECROUCH_UNSUPPORTED_FALLBACK}",
                        lastAckSuccess = if (isSilentProbe) prev.lastAckSuccess else true,
                        lastAckTimestamp = if (isSilentProbe) prev.lastAckTimestamp else nowHms(),
                        ackBannerVisible = if (isSilentProbe) prev.ackBannerVisible else true
                    )
                }
            } else if (!isSilentProbe) {
                val msg = "[0x1A Stage-0] 拒绝: ${ack.statusMessage}"
                _uiState.update { prev ->
                    prev.copy(
                        lastAckBanner = msg,
                        lastAckSuccess = false,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_ZERO_HIPS_MEASURED) {
            val request = measuredZeroRequests.take(ack, connectionGeneration, SystemClock.elapsedRealtime()) ?: return
            val wrote = isGuideCalibrationWrite(request, ack)
            _uiState.update { it.copy(
                hipOffsetsMrad = if (wrote && ack.resultI16.size >= 4) ack.resultI16.toList() else it.hipOffsetsMrad,
                measuredZeroPending = false,
                measuredZeroSucceeded = wrote,
                measuredZeroMessage = when {
                    wrote && (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK) != 0L ->
                        "垂直标定已写入 RAM + Flash Sector 7 持久化（断电保留）· mrad ${ack.resultI16.joinToString()}。Wave 2 平地自动进蹲姿支持直接起立（|q|<1.30 rad，髋差 -1.28..+1.06，无需垫尾或手扶收腿）。"
                    wrote && (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSIST_ERR) != 0L ->
                        "垂直标定已写入 RAM，但 Sector 7 Flash 写入失败（重启后需重标）· mrad ${ack.resultI16.joinToString()}。"
                    wrote ->
                        "垂直标定已写入 RAM（旧固件未持久化）· mrad ${ack.resultI16.joinToString()}。"
                    ack.isOk && request.op == 2 -> "垂直标定预览 · 候选偏置 mrad ${ack.resultI16.joinToString()}"
                    ack.isOk -> "应答语义不符，写入状态未验证"
                    else -> "垂直标定拒绝 · ${BridgeProtocol.formatMeasuredZeroRejectReason(ack.status, ack.detailU32)}"
                }
            ) }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_READ_HIP_DIAG ||
            ack.cmdId == BridgeProtocol.ACT_CLEAR_HIP_ERROR ||
            ack.cmdId == BridgeProtocol.ACT_SET_IDLE_HIP_POLL
        ) {
            if (ack.seq == pendingHipDiagSeq &&
                ack.cmdId == pendingHipDiagCmdId &&
                connectionGeneration == pendingHipDiagGeneration
            ) {
                hipDiagTimeout?.cancel()
                pendingHipDiagSeq = null
                pendingHipDiagCmdId = null
                val cmdLabel = BridgeProtocol.actionLabel(ack.cmdId)
                val detailHex = "0x%08X".format(java.util.Locale.ROOT, ack.detailU32)
                val resultText = ack.resultI16.joinToString(",")
                val statusDesc = BridgeProtocol.formatCommandAckMessage(
                    cmdId = ack.cmdId,
                    status = ack.status,
                    resultI16 = ack.resultI16,
                    detailU32 = ack.detailU32
                )
                val msg = "[$cmdLabel] status=${ack.status} · $statusDesc · result=[$resultText] · detail=$detailHex"
                _uiState.update {
                    it.copy(
                        hipDiagPending = false,
                        hipDiagMessage = msg,
                        lastAckBanner = msg,
                        lastAckSuccess = ack.isOk,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_SET_TELEOP_LIMITS) {
            val activeTeleop = synchronized(this) {
                val txn = pendingTeleopEnterTxn
                if (txn != null && txn.limitsSeq == ack.seq && txn.generation == connectionGeneration) txn else null
            }
            if (activeTeleop != null) {
                if (!ack.isOk) {
                    synchronized(this) {
                        teleopEnterTimeout?.cancel()
                        pendingTeleopEnterTxn = null
                    }
                    val errMsg = "步骤 1/2 限幅下发失败 [0x0B]: ${ack.statusMessage}"
                    _uiState.update {
                        it.copy(
                            teleopEnterPending = false,
                            teleopEnterIsError = true,
                            teleopEnterMessage = errMsg,
                            lastAckBanner = "[一键进遥控] $errMsg",
                            lastAckSuccess = false,
                            lastAckTimestamp = nowHms(),
                            ackBannerVisible = true
                        )
                    }
                    return
                }
                val armSeq = cmdSeq.getAndIncrement() and 0xFF
                synchronized(this) {
                    pendingTeleopEnterTxn = activeTeleop.copy(limitsSeq = null, armSeq = armSeq)
                }
                _uiState.update {
                    it.copy(
                        teleopEnterMessage = "步骤 2/2：限幅已同步，正在解锁无限遥控待命 [0x0C=1]..."
                    )
                }
                dispatchRawCommand(
                    BridgeProtocol.encodeAppCommand(
                        seq = armSeq,
                        cmdId = BridgeProtocol.ACT_ARM_TELEOP,
                        argU8 = 1
                    )
                )
                return
            }
        }
        if (ack.cmdId == BridgeProtocol.ACT_ARM_TELEOP || ack.cmdId == BridgeProtocol.ACT_TIMED_RUN) {
            if (ack.cmdId == BridgeProtocol.ACT_ARM_TELEOP) {
                val retryAction = synchronized(this) {
                    val txn = pendingTeleopEnterTxn
                    if (txn != null) txn to txn.evaluateArmAck(ack, connectionGeneration) else null
                }
                if (retryAction != null && retryAction.second == TeleopArmAckAction.RETRY_AFTER_DELAY) {
                    val txn = retryAction.first
                    val gen = txn.generation
                    synchronized(this) {
                        pendingTeleopEnterTxn = txn.copy(armSeq = null, retryUsed = true)
                        teleopRetryJob?.cancel()
                        teleopRetryJob = viewModelScope.launch {
                            delay(BridgeProtocol.TELEOP_START_FEEDBACK_RETRY_DELAY_MS)
                            val retrySeq = synchronized(this@BalanceViewModel) {
                                val cur = pendingTeleopEnterTxn
                                if (cur == null ||
                                    cur.generation != gen ||
                                    connectionGeneration != gen ||
                                    !cur.retryUsed ||
                                    cur.armSeq != null ||
                                    !_uiState.value.linkConnected ||
                                    _uiState.value.telemetry.isArmed
                                ) {
                                    null
                                } else {
                                    val nextSeq = cmdSeq.getAndIncrement() and 0xFF
                                    pendingTeleopEnterTxn = cur.copy(armSeq = nextSeq)
                                    nextSeq
                                }
                            } ?: return@launch
                            _uiState.update {
                                it.copy(
                                    teleopEnterPending = true,
                                    teleopEnterIsError = false,
                                    teleopEnterMessage = "步骤 2/2：自动重试解锁无限遥控待命 [0x0C=1]..."
                                )
                            }
                            publishUiProjection(forceDisplay = true)
                            dispatchRawCommand(
                                BridgeProtocol.encodeAppCommand(
                                    seq = retrySeq,
                                    cmdId = BridgeProtocol.ACT_ARM_TELEOP,
                                    argU8 = 1
                                )
                            )
                        }
                    }
                    _uiState.update {
                        it.copy(
                            teleopEnterPending = true,
                            teleopEnterIsError = false,
                            teleopEnterMessage = "步骤 2/2：等待 StartWindow 三轮反馈填充 (${BridgeProtocol.TELEOP_START_FEEDBACK_RETRY_DELAY_MS} ms 后自动重试 0x0C=1)..."
                        )
                    }
                    publishUiProjection(forceDisplay = true)
                    return
                }
            }
            val activeTeleopArm = if (ack.cmdId == BridgeProtocol.ACT_ARM_TELEOP) {
                synchronized(this) {
                    val txn = pendingTeleopEnterTxn
                    val act = txn?.evaluateArmAck(ack, connectionGeneration)
                    if (txn != null && (act == TeleopArmAckAction.SUCCESS || act == TeleopArmAckAction.FAIL)) {
                        teleopRetryJob?.cancel()
                        teleopRetryJob = null
                        teleopEnterTimeout?.cancel()
                        pendingTeleopEnterTxn = null
                        txn
                    } else null
                }
            } else null
            val pending = startRequests.take(ack, connectionGeneration, SystemClock.elapsedRealtime())
            val outcome = startAckOutcome(ack)
            val armedConfirmed = ack.isOk && (ack.resultI16.isEmpty() || ack.resultI16[0] == 1)
            val isDisarmAckOk = ack.cmdId == BridgeProtocol.ACT_ARM_TELEOP &&
                ack.isOk && ack.resultI16.isNotEmpty() && ack.resultI16[0] == 0
            val rejectedByEstop = !ack.isOk &&
                ack.resultI16.getOrNull(0) == BridgeProtocol.RL_FAULT_EMERGENCY_STOP
            _uiState.update {
                val clearedHint = isDisarmAckOk && (it.estopLatchedHint || it.telemetry.rlFault == BridgeProtocol.RL_FAULT_EMERGENCY_STOP)
                it.copy(
                    launchOutcomeMessage = outcome,
                    launchOutcomeIsError = !ack.isOk,
                    estopLatchedHint = when {
                        isDisarmAckOk -> false
                        rejectedByEstop -> true
                        else -> it.estopLatchedHint
                    },
                    teleopEnterPending = if (activeTeleopArm != null) false else it.teleopEnterPending,
                    teleopEnterIsError = when {
                        activeTeleopArm != null -> !armedConfirmed
                        isDisarmAckOk -> false
                        else -> it.teleopEnterIsError
                    },
                    teleopEnterMessage = when {
                        activeTeleopArm != null -> if (armedConfirmed) BridgeProtocol.TELEOP_STANDBY_BANNER
                        else outcome.ifBlank { "进入遥控待命被拒绝 [0x0C]: ${ack.statusMessage}" }
                        clearedHint -> "急停锁存已清除 [0x0C=0] · 可重新进入遥控并轻点 DS5 L1 起身"
                        isDisarmAckOk -> "已锁定退出遥控 [0x0C=0]"
                        else -> it.teleopEnterMessage
                    },
                    standupGuide = it.standupGuide.copy(commandOutcome = outcome)
                )
            }
            // Only close the guide when MC02 accepts an actual launch (timed run or arm=1).
            // Never reset or close the dialog on firmware rejection so operator sees the exact fault.
            if (ack.isOk && (pending != null || activeTeleopArm != null) &&
                (ack.cmdId == BridgeProtocol.ACT_TIMED_RUN || activeTeleopArm != null || pending?.op != 0)
            ) {
                _navState.update { it.copy(standupGuideOpen = false) }
            }
        }
        val floorZero = if (ack.cmdId == BridgeProtocol.ACT_ZERO_HIPS_FLOOR) {
            // A late ACK must never finish a newer SHOW or replace a timeout banner.
            if (ack.seq != pendingFloorZeroSeq) return
            floorZeroTimeout?.cancel()
            pendingFloorZeroSeq = null
            _uiState.value.floorZero.copy(
                inFlight = false,
                lastStatus = ack.status,
                lastDetailU32 = ack.detailU32,
                canonicalMrad = ack.resultI16.toList(),
                reasons = BridgeProtocol.floorZeroDetailReasons(ack.detailU32),
                unknownOutcome = false,
                lastUpdatedMs = System.currentTimeMillis()
            )
        } else null
        val cmdLabel = BridgeProtocol.actionLabel(ack.cmdId)
        val statusMsg = ack.statusMessage
        val banner = if (ack.isOk) {
            when (ack.cmdId) {
                BridgeProtocol.ACT_ZERO_HIPS_FLOOR -> when (floorZero?.lastOp) {
                    BridgeProtocol.ZERO_FLOOR_OP_COMMIT -> "[$cmdLabel] 已保存。保持失能，先将双轮向前推回，再检查四髋遥测。"
                    BridgeProtocol.ZERO_FLOOR_OP_CHECK -> "[$cmdLabel] 校验通过，保持当前姿态后可提交。"
                    else -> "[$cmdLabel] 已读取记录"
                }
                BridgeProtocol.ACT_RUN_BENCHMARK ->
                    "[$cmdLabel] min=${ack.resultI16[0]}µs avg=${ack.resultI16[1]}µs max=${ack.resultI16[2]}µs (${ack.resultI16[3]}次)"
                else -> "[$cmdLabel] $statusMsg"
            }
        } else {
            startAckOutcome(ack).ifEmpty { "[$cmdLabel] 失败: $statusMsg" }
        }

        // Graceful silence when pre-Run19A firmware rejects connect-time 0x18(0xFF) read-only probe
        if (isSilentProbe && !ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
            return
        }
        if (isSilentProbe && ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.size >= 4) {
            val idx = ack.resultI16[0]
            if (idx in 0..5) {
                val prof = GroundSafeProfile.entries[idx]
                _navState.update { it.copy(launchDurationSec = (prof.durationMs / 1000).coerceIn(6, 10)) }
            }
        }

        _uiState.update { prev ->
            val newBench = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_RUN_BENCHMARK) {
                BenchmarkResultUi(
                    minUs = ack.resultI16[0],
                    avgUs = ack.resultI16[1],
                    maxUs = ack.resultI16[2],
                    iterations = ack.resultI16[3],
                    modelLabel = if (prev.telemetry.isFullModel) "v6_full (145D)" else "v6_headless (145D)"
                )
            } else {
                prev.benchmarkResult
            }
            val syncedStandup = if (ack.isOk) {
                when (ack.cmdId) {
                    BridgeProtocol.ACT_SET_STANDUP_MODE -> StandupMode.fromId(ack.resultI16[0])
                    BridgeProtocol.ACT_SET_MODEL_AND_MIT -> StandupMode.fromId(ack.resultI16[2])
                    BridgeProtocol.ACT_SET_SAFE_PROFILE -> StandupMode.fromId(ack.resultI16[1])
                    else -> prev.selectedStandupMode
                }
            } else {
                prev.selectedStandupMode
            }
            val syncedProfile = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.isNotEmpty() && ack.resultI16[0] in 0..5) {
                GroundSafeProfile.entries[ack.resultI16[0]]
            } else {
                prev.selectedGroundProfile
            }
            val confirmedIdx = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.size >= 4) {
                ack.resultI16[0]
            } else {
                prev.confirmedProfileIdx
            }
            val confirmedCfgVer = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                ack.detailU32
            } else {
                prev.confirmedProfileConfigVersion
            }
            val confirmedHipCap = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.size >= 4) {
                ack.resultI16[2]
            } else {
                prev.confirmedProfileHipCapCNm
            }
            val confirmedWheelCap = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.size >= 4) {
                ack.resultI16[3]
            } else {
                prev.confirmedProfileWheelCapCNm
            }
            val confirmedStartTilt = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                (ack.reservedU32 and 0xFFFFL).toInt()
            } else {
                prev.confirmedProfileStartTiltCdeg
            }
            val confirmedRunTilt = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                ((ack.reservedU32 ushr 16) and 0xFFFFL).toInt()
            } else {
                prev.confirmedProfileRunTiltCdeg
            }
            val nextLiveProfiles = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.size >= 4 && ack.resultI16[0] in 0..5) {
                val live = LiveProfileLimits.from0x18Ack(
                    profileIdx = ack.resultI16[0],
                    standupModeId = ack.resultI16[1],
                    hipCNm = ack.resultI16[2],
                    wheelCNm = ack.resultI16[3],
                    packedTiltReserved = ack.reservedU32,
                    configVersion = ack.detailU32
                )
                prev.liveProfileLimits + (live.profileIdx to live)
            } else {
                prev.liveProfileLimits
            }
            val nextProfileAck = if (ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                statusMsg
            } else {
                prev.activeSafeProfileAck
            }
            val nextBuzzerMuted = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_BUZZER_CFG && ack.resultI16.size >= 4) {
                ack.resultI16[0] != 0
            } else {
                prev.buzzerMuted
            }
            val nextBuzzerTier = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_BUZZER_CFG && ack.resultI16.size >= 4) {
                ack.resultI16[3]
            } else {
                prev.buzzerTier
            }
            val nextPicoVer = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_PICO_GET_VERSION && ack.resultI16.size >= 4) {
                val hashHex = ack.detailU32.toString(16).uppercase().padStart(8, '0')
                "v${ack.resultI16[0]}.${ack.resultI16[1]}.${ack.resultI16[2]} · p${ack.resultI16[3]} #$hashHex · ${BridgeProtocol.formatPicoCapabilities(ack.reservedU32)}"
            } else {
                prev.picoVersionLabel
            }
            val nextPicoCaps = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_PICO_GET_VERSION) {
                ack.reservedU32
            } else {
                prev.picoCapabilities
            }
            val nextPreCrouch = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && !isSilentProbe && prev.preCrouchCfg.supported == true) {
                prev.preCrouchCfg.copy(enabledOverride = syncedProfile.stage0Enabled)
            } else {
                prev.preCrouchCfg
            }
            prev.copy(
                lastAckBanner = if (isSilentProbe) prev.lastAckBanner else banner,
                lastAckSuccess = if (isSilentProbe) prev.lastAckSuccess else ack.isOk,
                lastAckTimestamp = if (isSilentProbe) prev.lastAckTimestamp else nowHms(),
                ackBannerVisible = if (isSilentProbe) prev.ackBannerVisible else true,
                benchmarkResult = newBench,
                floorZero = floorZero ?: prev.floorZero,
                selectedStandupMode = syncedStandup,
                selectedGroundProfile = syncedProfile,
                confirmedProfileIdx = confirmedIdx,
                confirmedProfileConfigVersion = confirmedCfgVer,
                confirmedProfileHipCapCNm = confirmedHipCap,
                confirmedProfileWheelCapCNm = confirmedWheelCap,
                confirmedProfileStartTiltCdeg = confirmedStartTilt,
                confirmedProfileRunTiltCdeg = confirmedRunTilt,
                liveProfileLimits = nextLiveProfiles,
                activeSafeProfileAck = nextProfileAck,
                buzzerMuted = nextBuzzerMuted,
                buzzerTier = nextBuzzerTier,
                picoVersionLabel = nextPicoVer,
                picoCapabilities = nextPicoCaps,
                preCrouchCfg = nextPreCrouch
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
        publishUiProjection(forceDisplay = true)
    }

    // ---- Link Lifecycle ----

    fun updateWifiHostInput(host: String) {
        _uiState.update { it.copy(wifiHostInput = host.trim()) }
        publishUiProjection(forceDisplay = true)
    }

    fun connectWifi() {
        val host = _uiState.value.wifiHostInput.ifBlank { BridgeProtocol.DEFAULT_WIFI_HOST }
        disconnectAllInternal()
        resetScope()
        _uiState.update {
            it.copy(
                linkMode = LinkMode.WIFI_UDP,
                linkConnected = false,
                lastTelemetryRxMs = null,
                isTelemetryStale = false
            )
        }
        publishUiProjection(forceDisplay = true)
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
        _uiState.update {
            it.copy(
                linkMode = LinkMode.BLE_GATT,
                linkConnected = false,
                lastTelemetryRxMs = null,
                isTelemetryStale = false
            )
        }
        publishUiProjection(forceDisplay = true)
        bleTransport.connect(address)
    }

    fun startDemoSimulator() {
        disconnectAllInternal()
        resetScope()
        demoWpmDecimator = 0
        demoWpmLastMs = 0L
        demoWpmEnergyMwh = 0f
        demoWpmChargeMah = 0f
        demoWpmState = WpmPowerTelemetry()
        _uiState.update {
            it.copy(
                linkMode = LinkMode.DEMO_SIM,
                lastTelemetryRxMs = null,
                isTelemetryStale = false
            )
        }
        publishUiProjection(forceDisplay = true)
        simTransport.start()
    }

    fun disconnectLink() {
        disconnectAllInternal()
        _uiState.update {
            it.copy(
                linkMode = LinkMode.DISCONNECTED,
                linkConnected = false,
                telemetryHz = 0,
                lastTelemetryRxMs = null,
                isTelemetryStale = false,
                linkMessage = "已断开连接"
            )
        }
        publishUiProjection(forceDisplay = true)
    }

    @Synchronized private fun disconnectAllInternal() {
        clearPreflightState()
        connectionGeneration++
        connectSyncJob?.cancel()
        silentProbeSeqs.clear()
        setVirtualPadOpen(false)
        clearDispatchQueue()
        pendingFloorZeroSeq?.let { finishFloorZeroUnknown(it, "link closed") }
        clearPendingHipDiag("连接已切换，髋诊断请求已取消")
        pendingHipCompSeq.clear()
        pendingImuCalSeq = null
        imuCalTimeout?.cancel()
        pendingWrapTxn = null
        wrapTxnTimeout?.cancel()
        pendingTeleopEnterTxn = null
        teleopEnterTimeout?.cancel()
        val wasDemoWpm = _uiState.value.linkMode == LinkMode.DEMO_SIM && !_uiState.value.wpmPollingActive
        _uiState.update {
            it.copy(
                linkConnected = false,
                hasTelemetryExt = false,
                floorZero = if (it.floorZero.unknownOutcome) it.floorZero else FloorZeroState(),
                selectedStandupMode = StandupMode.RL_UNIFIED_HEADLESS,
                confirmedProfileIdx = null,
                confirmedProfileConfigVersion = null,
                confirmedProfileHipCapCNm = null,
                confirmedProfileWheelCapCNm = null,
                confirmedProfileStartTiltCdeg = null,
                confirmedProfileRunTiltCdeg = null,
                liveProfileLimits = emptyMap(),
                lastTelemetryRxMs = null,
                picoVersionLabel = "",
                picoCapabilities = 0L,
                buzzerMuted = null,
                buzzerTier = 0,
                activeSafeProfileAck = "",
                imuCalPending = false,
                p2AdvisoryPassed = null,
                p2AdvisoryStatus = "",
                hipCompReadouts = emptyMap(),
                hipCompEntries = emptyMap(),
                preCrouchCfg = PreCrouchConfigState(),
                wheelTuneCfg = WheelTuneConfigState(),
                hipOffsetsMrad = null,
                hipWrapRecoveryPending = false,
                hipWrapRecoverySucceeded = false,
                hipWrapRecoveryMessage = "",
                teleopEnterPending = false,
                teleopEnterIsError = false,
                teleopEnterMessage = "",
                launchOutcomeMessage = "",
                launchOutcomeIsError = false,
                wpmPower = if (wasDemoWpm) WpmPowerTelemetry(host = it.wpmHostInput) else it.wpmPower,
                wpmStatusMessage = if (wasDemoWpm) "未连接（支持 WPM-PRO 只读 HTTP GET /api/state）" else it.wpmStatusMessage
            )
        }
        publishUiProjection(forceDisplay = true)
        if (wasDemoWpm) {
            if (demoWpmState.online) {
                diagnostics.receiveWpmPower(WpmPowerTelemetry(online = false, host = demoWpmState.host))
            }
            demoWpmState = WpmPowerTelemetry()
            demoWpmLastMs = 0L
            demoWpmEnergyMwh = 0f
            demoWpmChargeMah = 0f
        }
        diagnostics.connection(_uiState.value.linkMode.name, false)
        wifiTransport.stop()
        bleTransport.disconnect()
        simTransport.stop()
    }

    override fun onCleared() {
        RecordingForegroundService.stop(getApplication())
        wpmTransport.stop()
        disconnectAllInternal()
        diagnostics.close()
        super.onCleared()
    }

    // ---- WPM-PRO Read-Only HTTP Power Telemetry ----

    override fun onWpmTelemetry(telemetry: WpmPowerTelemetry) {
        diagnostics.receiveWpmPower(telemetry)
        _uiState.update { prev ->
            prev.copy(
                wpmPower = telemetry,
                wpmHostInput = if (telemetry.online && (!prev.wpmPower.online || prev.wpmPower.host != telemetry.host)) {
                    telemetry.host
                } else prev.wpmHostInput
            )
        }
        publishUiProjection(forceDisplay = true)
    }

    override fun onWpmStatusChanged(pollingActive: Boolean, message: String) {
        _uiState.update {
            it.copy(
                wpmPollingActive = pollingActive,
                wpmStatusMessage = message
            )
        }
        publishUiProjection(forceDisplay = true)
    }

    fun updateWpmHostInput(host: String) {
        _uiState.update { it.copy(wpmHostInput = host.trim()) }
        publishUiProjection(forceDisplay = true)
    }

    fun startWpmAutoDiscover() {
        _uiState.update { it.copy(wpmPower = it.wpmPower.copy(online = false)) }
        publishUiProjection(forceDisplay = true)
        wpmTransport.startAutoDiscover()
    }

    fun connectWpmHost(host: String = _uiState.value.wpmHostInput) {
        val target = host.trim().ifBlank { "192.168.4.100" }
        _uiState.update { it.copy(wpmHostInput = target, wpmPower = it.wpmPower.copy(online = false)) }
        publishUiProjection(forceDisplay = true)
        wpmTransport.startHost(target)
    }

    fun disconnectWpm() {
        wpmTransport.stop()
        _uiState.update {
            it.copy(
                wpmPollingActive = false,
                wpmPower = WpmPowerTelemetry(host = it.wpmHostInput),
                wpmStatusMessage = "WPM-PRO 已断开"
            )
        }
        publishUiProjection(forceDisplay = true)
    }

    fun resetWpmExtrema() {
        wpmTransport.resetExtrema()
        if (_uiState.value.linkMode == LinkMode.DEMO_SIM && !_uiState.value.wpmPollingActive) {
            val cur = demoWpmState
            if (cur.online) {
                val reset = cur.copy(
                    baselineVoltageV = if (cur.voltageV > 1f) cur.voltageV else 0f,
                    minVoltageV = cur.voltageV,
                    peakCurrentA = cur.currentA.coerceAtLeast(0f),
                    peakPowerW = cur.powerW.coerceAtLeast(0f)
                )
                demoWpmState = reset
                _uiState.update { it.copy(wpmPower = reset) }
                publishUiProjection(forceDisplay = true)
            }
        }
    }

    // ---- Virtual gamepad ----

    private data class PadInput(
        val lx: Float = 0f, val ly: Float = 0f, val rx: Float = 0f, val ry: Float = 0f,
        val buttons: Int = 0, val deadman: Boolean = false
    )
    private var padInput = PadInput()
    private var padSeq = 0
    private var padJob: Job? = null
    private var pendingTaps = 0

    @Synchronized fun setVirtualPadOpen(open: Boolean) {
        if (!open) setVirtualPadActive(false)
        _navState.update { it.copy(virtualPadOpen = open) }
        _uiState.update { it.copy(virtualPadOpen = open) }
        publishUiProjection(forceDisplay = true)
    }

    @Synchronized fun setVirtualPadActive(active: Boolean) {
        val state = _uiState.value
        if (active == state.virtualPadActive || (active && (!state.virtualPadOpen || !state.linkConnected))) return
        padJob?.cancel()
        padJob = null
        padInput = PadInput()
        pendingTaps = 0
        _uiState.update { it.copy(virtualPadActive = active) }
        if (!active) {
            sendPadFrame(connected = false)
            return
        }
        padJob = viewModelScope.launch {
            while (isActive) {
                synchronized(this@BalanceViewModel) {
                    if (isActive && _uiState.value.virtualPadActive) sendPadFrame(connected = true)
                }
                delay(20L)
            }
        }
    }

    @Synchronized fun updateVirtualPadInput(
        lx: Float, ly: Float, rx: Float, ry: Float, buttons: Int, deadman: Boolean
    ) {
        if (!_uiState.value.virtualPadActive) return
        val released = padInput.deadman && !deadman
        // Preserve short action taps for one tick, but never stretch a deadman press.
        pendingTaps = pendingTaps or (buttons and padInput.buttons.inv() and BridgeProtocol.BTN_L1.inv())
        padInput = PadInput(lx, ly, rx, ry, buttons, deadman)
        if (released) {
            pendingTaps = 0
            sendPadFrame(connected = true)
        }
    }

    private fun sendPadFrame(connected: Boolean) {
        val input = padInput
        val profile = activeKeymapProfile.value
        val frame = BridgeProtocol.encodeVirtualCmd(
            seq = padSeq++,
            lx = profile.virtualAxis(PhysicalAxisSource.LX).evaluate(input.lx),
            ly = profile.virtualAxis(PhysicalAxisSource.LY).evaluate(input.ly),
            rx = profile.virtualAxis(PhysicalAxisSource.RX).evaluate(input.rx),
            ry = profile.virtualAxis(PhysicalAxisSource.RY).evaluate(input.ry),
            l2 = 0f, r2 = 0f, buttons = input.buttons or pendingTaps,
            deadman = input.deadman, connected = connected
        )
        pendingTaps = 0
        // Streaming samples have no ACK and bypass the 35 ms app-command queue.
        when (_uiState.value.linkMode) {
            LinkMode.WIFI_UDP -> wifiTransport.sendCommand(frame)
            LinkMode.BLE_GATT -> bleTransport.sendCommand(frame)
            LinkMode.DEMO_SIM -> simTransport.sendCommand(frame)
            LinkMode.DISCONNECTED -> Unit
        }
    }

    // ---- Command Dispatch ----

    // One drain per link. Space actual dispatches even after a delayed main-loop tick.
    private val commandHandler = Handler(Looper.getMainLooper())
    private val pendingCommands = ArrayDeque<ByteArray>()
    private var nextDispatchMs = 0L
    private val drain = Runnable { drainCommands() }

    private fun clearDispatchQueue() {
        commandHandler.removeCallbacksAndMessages(null)
        pendingCommands.clear()
        nextDispatchMs = 0L
    }

    @Synchronized private fun dispatchRawCommand(bytes: ByteArray) {
        pendingCommands.addLast(bytes.copyOf())
        if (pendingCommands.size == 1) drainCommands()
    }

    @Synchronized private fun drainCommands() {
        if (pendingCommands.isEmpty()) return
        if (SystemClock.uptimeMillis() >= nextDispatchMs) {
            transmit(pendingCommands.removeFirst())
            nextDispatchMs = SystemClock.uptimeMillis() + 35L
        }
        if (pendingCommands.isNotEmpty()) commandHandler.postAtTime(drain, nextDispatchMs)
    }

    private fun transmit(
        bytes: ByteArray,
        emergency: Boolean = false
    ) {
        val isStartCmd = bytes.size == BridgeProtocol.SIZE_APP_CMD_UP &&
            (bytes[4].toInt() == BridgeProtocol.ACT_TIMED_RUN ||
                (bytes[4].toInt() == BridgeProtocol.ACT_ARM_TELEOP && bytes[5].toInt() != 0))
        if (isStartCmd) {
            startRequests.cancel()
            startRequests.begin(
                bytes[3].toInt() and 255,
                bytes[4].toInt() and 255,
                bytes[5].toInt() and 255,
                connectionGeneration,
                SystemClock.elapsedRealtime()
            )
        }
        diagnostics.request(bytes, _uiState.value.linkMode.name)
        when (_uiState.value.linkMode) {
            LinkMode.WIFI_UDP -> wifiTransport.sendCommand(bytes)
            LinkMode.BLE_GATT -> bleTransport.sendCommand(bytes, emergency)
            LinkMode.DEMO_SIM -> simTransport.sendCommand(bytes)
            LinkMode.DISCONNECTED -> {
                _uiState.update {
                    it.copy(
                        lastAckBanner = "尚未连接 Pico 2 W（可先开启 Wi-Fi / BLE 或离线仿真）",
                        lastAckSuccess = false,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true,
                        launchOutcomeMessage = if (isStartCmd) "尚未连接 Pico 2 W，无法下发启动指令" else it.launchOutcomeMessage,
                        launchOutcomeIsError = if (isStartCmd) true else it.launchOutcomeIsError
                    )
                }
                publishUiProjection(forceDisplay = true)
            }
        }
    }

    @Synchronized private fun sendAppCommand(
        cmdId: Int,
        argU8: Int = 0,
        argI16: IntArray = IntArray(4),
        argF32: FloatArray = FloatArray(3)
    ) {
        val start = cmdId == BridgeProtocol.ACT_TIMED_RUN || (cmdId == BridgeProtocol.ACT_ARM_TELEOP && argU8 != 0)
        if (!start) {
            guideConfigRevision++
        } else {
            _uiState.update { it.copy(launchOutcomeMessage = "已下发启动指令，等待 MC02 固件核验应答...", launchOutcomeIsError = false) }
            publishUiProjection(forceDisplay = true)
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
     * Submit three stop packets 15 ms apart, bypassing normal command pacing.
     */
    @Synchronized fun triggerEmergencyStop() {
        closeStandupGuide()
        startRequests.cancel()
        measuredZeroRequests.cancel()
        teleopRetryJob?.cancel()
        teleopRetryJob = null
        teleopEnterTimeout?.cancel()
        pendingTeleopEnterTxn = null
        _uiState.update {
            it.copy(
                teleopEnterPending = false,
                teleopEnterIsError = false,
                estopLatchedHint = true,
                teleopEnterMessage = BridgeProtocol.TELEOP_ESTOP_LATCH_HINT
            )
        }
        // Never replay a queued pre-stop command after the stop burst.
        clearDispatchQueue()
        clearPendingHipDiag("急停已触发，髋诊断请求已取消")
        fun sendStop() = transmit(
            BridgeProtocol.encodeAppCommand(
                seq = cmdSeq.getAndIncrement(),
                cmdId = BridgeProtocol.ACT_EMERGENCY_STOP
            ),
            emergency = true
        )
        sendStop()
        setVirtualPadOpen(false)
        commandHandler.postDelayed({ sendStop() }, 15L)
        commandHandler.postDelayed({ sendStop() }, 30L)
        nextDispatchMs = SystemClock.uptimeMillis() + 65L
    }

    // ---- RL v3 Controls ----

    @Synchronized fun calibrateHipsOnFloor(op: Int) {
        val state = _uiState.value
        if (op !in BridgeProtocol.ZERO_FLOOR_OP_CHECK..BridgeProtocol.ZERO_FLOOR_OP_SHOW ||
            pendingFloorZeroSeq != null || !state.linkConnected
        ) return
        if (op == BridgeProtocol.ZERO_FLOOR_OP_COMMIT &&
            (!state.canCommitFloorZero ||
                !BusMonitor.fresh(state.linkConnected, state.lastTelemetryRxMs, SystemClock.elapsedRealtime()))
        ) return

        val seq = cmdSeq.getAndIncrement() and 0xFF
        pendingFloorZeroSeq = seq
        val request = FloorZeroState(inFlight = true, lastOp = op, lastUpdatedMs = System.currentTimeMillis())
        _uiState.update { it.copy(floorZero = request) }
        diagnostics.addMarker("FLAT-FLOOR ZERO op=$op seq=$seq")
        floorZeroTimeout = viewModelScope.launch {
            delay(6000L)
            finishFloorZeroUnknown(seq, "timeout")
        }
        dispatchRawCommand(BridgeProtocol.encodeAction(seq, BridgeProtocol.ACT_ZERO_HIPS_FLOOR, argU8 = op))
    }

    @Synchronized private fun finishFloorZeroUnknown(seq: Int, cause: String) {
        if (pendingFloorZeroSeq != seq) return
        pendingFloorZeroSeq = null
        floorZeroTimeout?.cancel()
        // Do not let a queued commit leave the app after its deadline.
        pendingCommands.removeAll {
            it[2].toInt() == BridgeProtocol.MSG_APP_CMD_UP && it[3] == seq.toByte() &&
                it[4].toInt() == BridgeProtocol.ACT_ZERO_HIPS_FLOOR
        }
        val result = _uiState.value.floorZero.copy(
            inFlight = false, unknownOutcome = true, lastUpdatedMs = System.currentTimeMillis()
        )
        _uiState.update { it.copy(floorZero = result) }
        diagnostics.addMarker("FLAT-FLOOR ZERO op=${result.lastOp} seq=$seq $cause OUTCOME UNKNOWN")
    }

    // ---- Disarmed-only Hip/CAN Diagnostics (0x13 / 0x15 / 0x16) ----

    @Synchronized fun requestHipDiagnostic(subcode: Int) {
        val state = _uiState.value
        if (!state.isDisarmedForFloorZero || state.hipDiagPending) return
        val safeSub = subcode.coerceIn(0, 60)
        sendHipDiagCommand(
            cmdId = BridgeProtocol.ACT_READ_HIP_DIAG,
            argU8 = safeSub,
            argI16 = IntArray(4),
            label = "0x13 读髋/CAN诊断 (sub=$safeSub)"
        )
    }

    @Synchronized fun clearHipMotorError(hipIndex: Int) {
        val state = _uiState.value
        if (!state.isDisarmedForFloorZero || state.hipDiagPending || hipIndex !in 0..3) return
        val hipLabel = BridgeProtocol.HIP_NAMES[hipIndex].substringBefore(' ')
        sendHipDiagCommand(
            cmdId = BridgeProtocol.ACT_CLEAR_HIP_ERROR,
            argU8 = hipIndex,
            argI16 = IntArray(4),
            label = "0x15 清除单髋故障 ($hipLabel)"
        )
    }

    @Synchronized fun setIdleHipPollLease(mask: Int, durationMs: Int, intervalMs: Int) {
        val state = _uiState.value
        if (!state.isDisarmedForFloorZero || state.hipDiagPending) return
        val safeMask = mask.coerceIn(0, 15)
        val safeDuration = durationMs.coerceIn(1, 30000)
        val safeInterval = intervalMs.coerceIn(8, 1000)
        sendHipDiagCommand(
            cmdId = BridgeProtocol.ACT_SET_IDLE_HIP_POLL,
            argU8 = safeMask,
            argI16 = intArrayOf(safeDuration, safeInterval, 0, 0),
            label = "0x16 失能轮询租约 (mask=0x${safeMask.toString(16).uppercase(java.util.Locale.ROOT)}, ${safeDuration}ms/${safeInterval}ms)"
        )
    }

    private fun sendHipDiagCommand(cmdId: Int, argU8: Int, argI16: IntArray, label: String) {
        val seq = cmdSeq.getAndIncrement() and 0xFF
        val gen = connectionGeneration
        hipDiagTimeout?.cancel()
        pendingHipDiagSeq = seq
        pendingHipDiagCmdId = cmdId
        pendingHipDiagGeneration = gen
        _uiState.update { it.copy(hipDiagPending = true, hipDiagMessage = "等待应答 · $label") }
        publishUiProjection(forceDisplay = true)
        hipDiagTimeout = viewModelScope.launch {
            delay(6000L)
            synchronized(this@BalanceViewModel) {
                if (pendingHipDiagSeq == seq &&
                    pendingHipDiagCmdId == cmdId &&
                    connectionGeneration == gen
                ) {
                    pendingCommands.removeAll {
                        it.size == BridgeProtocol.SIZE_APP_CMD_UP &&
                            it[2].toInt() == BridgeProtocol.MSG_APP_CMD_UP &&
                            (it[3].toInt() and 0xFF) == seq &&
                            (it[4].toInt() and 0xFF) == cmdId
                    }
                    pendingHipDiagSeq = null
                    pendingHipDiagCmdId = null
                    _uiState.update {
                        it.copy(
                            hipDiagPending = false,
                            hipDiagMessage = "应答超时 · $label"
                        )
                    }
                    publishUiProjection(forceDisplay = true)
                }
            }
        }
        dispatchRawCommand(
            BridgeProtocol.encodeAppCommand(
                seq = seq,
                cmdId = cmdId,
                argU8 = argU8,
                argI16 = argI16
            )
        )
    }

    private fun clearPendingHipDiag(message: String? = null) {
        if (pendingHipDiagSeq == null && !_uiState.value.hipDiagPending) return
        hipDiagTimeout?.cancel()
        pendingHipDiagSeq = null
        pendingHipDiagCmdId = null
        _uiState.update {
            it.copy(
                hipDiagPending = false,
                hipDiagMessage = message ?: it.hipDiagMessage
            )
        }
        publishUiProjection(forceDisplay = true)
    }

    fun applyStandupMode(
        mode: StandupMode,
        gimbalHold: Boolean = _uiState.value.gimbalHoldEnabled
    ) {
        // handleAckFrame / 0x86 owns the active route. A rejected request must not change it.
        _uiState.update { it.copy(gimbalHoldEnabled = gimbalHold) }
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_SET_STANDUP_MODE,
            argU8 = mode.id.coerceIn(0, 4),
            argI16 = intArrayOf(if (gimbalHold) 1 else 0, 0, 0, 0)
        )
    }

    fun setGimbalHold(enabled: Boolean) = applyStandupMode(_uiState.value.activeStandupMode, enabled)

    fun triggerRecovery360(gasSpring250N: Boolean) = sendAppCommand(
        cmdId = BridgeProtocol.ACT_TRIGGER_RECOVERY,
        argU8 = if (gasSpring250N) 2 else 1
    )

    fun cancelRecovery360() = sendAppCommand(
        cmdId = BridgeProtocol.ACT_TRIGGER_RECOVERY,
        argU8 = 0
    )

    fun setChassisMode(mode: ChassisMode) {
        _uiState.update { it.copy(selectedChassisMode = mode) }
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_SET_CHASSIS_MODE,
            argU8 = mode.id.coerceIn(0, 3)
        )
    }

    @Synchronized fun applyGroundProfilePreset(profile: GroundSafeProfile) {
        val state = _uiState.value
        val changeMode = state.activeStandupMode != profile.standupMode
        // f3aeb4b also clears the profile name/default duration on a scale write.
        val changeScale = !state.hasFreshTelemetry || state.telemetry.torqueScalePct != profile.torqueScalePct
        val note = when {
            changeMode -> "切换路由会重置车端上限为 custom"
            changeScale -> "跳过 0x0F，调整比例可能清除车端档位名"
            else -> "路由与比例一致，未发送 0x0F / 0x0A"
        }
        _uiState.update {
            it.copy(
                selectedGroundProfile = profile,
                lastAckBanner = "[${profile.code}] $note · 目标比例 ${profile.torqueScalePct}% · 请用 rl profile 核实实际档位",
                lastAckSuccess = false,
                lastAckTimestamp = nowHms(),
                ackBannerVisible = true
            )
        }
        if (changeMode) applyStandupMode(profile.standupMode, state.gimbalHoldEnabled)
        if (changeScale) applyTorqueScale(profile.torqueScalePct)
    }

    // ---- Keymap Mapping & Sync ----

    fun selectKeymapProfile(id: String): GamepadProfile? = keymapRepository.selectProfile(id)

    fun cloneKeymapAsCustom(sourceId: String, newName: String): GamepadProfile =
        keymapRepository.cloneAsCustom(sourceId, newName).also {
            keymapRepository.selectProfile(it.id)
        }

    fun saveCustomKeymap(profile: GamepadProfile): GamepadProfile =
        keymapRepository.saveCustomProfile(profile)

    fun deleteCustomKeymap(id: String): Boolean = keymapRepository.deleteCustomProfile(id)

    fun resetCustomKeymapFromPreset(customId: String, presetId: Int): GamepadProfile? =
        keymapRepository.resetCustomFromPreset(customId, presetId)

    fun exportKeymapJson(id: String): String? = keymapRepository.exportProfileJson(id)

    fun importKeymapJson(json: String): Result<GamepadProfile> = keymapRepository.importProfileJson(json)

    fun pushActiveKeymapToPico(persistToFlash: Boolean = true) {
        val active = activeKeymapProfile.value
        val errors = active.detectConflicts().filter { it.severity == ConflictSeverity.ERROR }
        if (errors.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    keymapSyncStatus = "冲突拦截",
                    lastAckBanner = "[键位下发] 存在安全冲突，已阻止下发: ${errors.first().message}",
                    lastAckSuccess = false,
                    lastAckTimestamp = nowHms(),
                    ackBannerVisible = true
                )
            }
            return
        }
        val toSend = active.copy(persistToFlash = persistToFlash)
        val wire = toSend.toWireFrame(cmdSeq.getAndIncrement())
        val hashHex = toSend.computeHash().toString(16).uppercase().padStart(4, '0')
        _uiState.update { it.copy(keymapSyncStatus = "正在下发「${toSend.name}」(#$hashHex)...") }
        publishUiProjection(forceDisplay = true)
        dispatchRawCommand(wire)
    }

    fun requestPicoKeymap() = sendAppCommand(BridgeProtocol.ACT_PICO_GET_KEYMAP)

    // ---- Recording Convenience Controls ----

    fun startManualRecording() = diagnostics.startManualRecording(_uiState.value.linkMode.name)

    fun stopManualRecording() = diagnostics.stopManualRecording()

    fun addRecordingMarker(label: String) = diagnostics.addMarker(label)

    fun setAutoRecordEnabled(enabled: Boolean) = diagnostics.setAutoRecord(enabled)

    fun setRecordSimEnabled(enabled: Boolean) = diagnostics.setRecordSim(enabled)

    fun setSlimLogOnly(enabled: Boolean) = diagnostics.setSlimLogOnly(enabled)

    fun applyModelAndMitMode(fullVehicleModel: Boolean, pureTorqueMit: Boolean) {
        val current = _uiState.value.activeStandupMode
        val bits = (if (fullVehicleModel) 0x01 else 0x00) or
            (if (pureTorqueMit) 0x02 else 0x00) or
            (if (current.isLqrRoute) 0x04 else 0x00) or
            (if (current.isLegacyDirect) 0x08 else 0x00)
        sendAppCommand(BridgeProtocol.ACT_SET_MODEL_AND_MIT, argU8 = bits)
    }

    fun applyTorqueScale(scalePct: Int) {
        val s = (scalePct.coerceIn(0, 100) / 100f)
        sendAppCommand(BridgeProtocol.ACT_SET_TORQUE_SCALE, argF32 = floatArrayOf(s, 0f, 0f))
    }

    fun applyTeleopLimits(maxVx: Float, maxWz: Float, maxDz: Float) {
        val safeVx = BridgeProtocol.clampTeleopVx(maxVx)
        val safeWz = BridgeProtocol.clampTeleopWz(maxWz)
        val safeDz = BridgeProtocol.clampTeleopDz(maxDz)
        _uiState.update { it.copy(teleopMaxVx = safeVx, teleopMaxWz = safeWz, teleopMaxDz = safeDz) }
        publishUiProjection(forceDisplay = true)
        sendAppCommand(
            cmdId = BridgeProtocol.ACT_SET_TELEOP_LIMITS,
            argF32 = floatArrayOf(safeVx, safeWz, safeDz)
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

    fun selectLaunchDurationSec(sec: Int) {
        val clamped = sec.coerceIn(1, 15)
        _navState.update { it.copy(launchDurationSec = clamped) }
    }

    @Synchronized fun setSafeProfile(profileIdx: Int) {
        val profile = GroundSafeProfile.fromIndex(profileIdx) ?: return
        guideConfigRevision++
        _navState.update { it.copy(launchDurationSec = (profile.durationMs / 1000).coerceIn(6, 10)) }
        if (!_uiState.value.linkConnected) {
            _uiState.update {
                it.copy(
                    selectedGroundProfile = profile,
                    selectedStandupMode = profile.standupMode,
                    activeSafeProfileAck = "离线预览 ${profile.code.uppercase()} ${profile.shortLabel}（连车后下发 0x18 确认）"
                )
            }
            publishUiProjection(forceDisplay = true)
            return
        }
        _uiState.update {
            it.copy(
                selectedGroundProfile = profile,
                p2AdvisoryPassed = if (profileIdx != 2) null else it.p2AdvisoryPassed,
                p2AdvisoryStatus = if (profileIdx != 2) "" else it.p2AdvisoryStatus,
                launchOutcomeMessage = ""
            )
        }
        publishUiProjection(forceDisplay = true)
        val wire = BridgeProtocol.encodeSetSafeProfile(cmdSeq.getAndIncrement(), profileIdx)
        dispatchRawCommand(wire)
    }

    fun queryActiveSafeProfile() =
        dispatchRawCommand(BridgeProtocol.encodeQueryActiveSafeProfile(cmdSeq.getAndIncrement()))

    fun queryWheelTuneConfig() =
        dispatchRawCommand(
            BridgeProtocol.encodeWheelTuneCfg(
                seq = cmdSeq.getAndIncrement(),
                op = BridgeProtocol.WHEEL_TUNE_OP_QUERY
            )
        )

    fun resetWheelTuneConfig() =
        dispatchRawCommand(
            BridgeProtocol.encodeWheelTuneCfg(
                seq = cmdSeq.getAndIncrement(),
                op = BridgeProtocol.WHEEL_TUNE_OP_RESET
            )
        )

    fun applyWheelTuneConfig(
        wheelGainPct: Int = BridgeProtocol.WHEEL_TUNE_GAIN_UNCHANGED,
        dqwObsScalePct: Int = BridgeProtocol.WHEEL_TUNE_DQW_UNCHANGED,
        firAlphaPct: Int = BridgeProtocol.WHEEL_TUNE_FIR_UNCHANGED,
        pitchBiasCdeg: Int = BridgeProtocol.WHEEL_TUNE_PITCH_UNCHANGED
    ) {
        val safeGain = if (wheelGainPct == BridgeProtocol.WHEEL_TUNE_GAIN_UNCHANGED) {
            BridgeProtocol.WHEEL_TUNE_GAIN_UNCHANGED
        } else {
            wheelGainPct.coerceIn(BridgeProtocol.WHEEL_TUNE_GAIN_MIN, BridgeProtocol.WHEEL_TUNE_GAIN_MAX)
        }
        val safeDqw = if (dqwObsScalePct == BridgeProtocol.WHEEL_TUNE_DQW_UNCHANGED || dqwObsScalePct == 0) {
            BridgeProtocol.WHEEL_TUNE_DQW_UNCHANGED
        } else {
            dqwObsScalePct.coerceIn(BridgeProtocol.WHEEL_TUNE_DQW_MIN, BridgeProtocol.WHEEL_TUNE_DQW_MAX)
        }
        val safeFir = if (firAlphaPct == BridgeProtocol.WHEEL_TUNE_FIR_UNCHANGED) {
            BridgeProtocol.WHEEL_TUNE_FIR_UNCHANGED
        } else {
            firAlphaPct.coerceIn(BridgeProtocol.WHEEL_TUNE_FIR_MIN, BridgeProtocol.WHEEL_TUNE_FIR_MAX)
        }
        val safeBias = if (pitchBiasCdeg == BridgeProtocol.WHEEL_TUNE_PITCH_UNCHANGED) {
            BridgeProtocol.WHEEL_TUNE_PITCH_UNCHANGED
        } else {
            pitchBiasCdeg.coerceIn(BridgeProtocol.WHEEL_TUNE_PITCH_MIN_CDEG, BridgeProtocol.WHEEL_TUNE_PITCH_MAX_CDEG)
        }
        dispatchRawCommand(
            BridgeProtocol.encodeWheelTuneCfg(
                seq = cmdSeq.getAndIncrement(),
                op = BridgeProtocol.WHEEL_TUNE_OP_APPLY,
                wheelGainPct = safeGain,
                dqwObsScalePct = safeDqw,
                firAlphaPct = safeFir,
                pitchBiasCdeg = safeBias
            )
        )
    }

    fun queryPreCrouchConfig() =
        dispatchRawCommand(
            BridgeProtocol.encodePreCrouchCfg(
                seq = cmdSeq.getAndIncrement(),
                op = BridgeProtocol.PRECROUCH_OP_QUERY
            )
        )

    fun disablePreCrouch() =
        dispatchRawCommand(
            BridgeProtocol.encodePreCrouchCfg(
                seq = cmdSeq.getAndIncrement(),
                op = BridgeProtocol.PRECROUCH_OP_DISABLE
            )
        )

    fun enablePreCrouch(
        rampMs: Int = 0,
        maxTauCNm: Int = 0,
        ffScalePct: Int = 0,
        timeoutMs: Int = 0
    ) {
        val safeRamp = if (rampMs == 0) 0 else rampMs.coerceIn(BridgeProtocol.PRECROUCH_RAMP_MS_MIN, BridgeProtocol.PRECROUCH_RAMP_MS_MAX)
        val safeTau = if (maxTauCNm == 0) 0 else maxTauCNm.coerceIn(BridgeProtocol.PRECROUCH_MAX_TAU_CNM_MIN, BridgeProtocol.PRECROUCH_MAX_TAU_CNM_MAX)
        val safeFf = ffScalePct.coerceIn(BridgeProtocol.PRECROUCH_FF_PCT_MIN, BridgeProtocol.PRECROUCH_FF_PCT_MAX)
        val safeTimeout = if (timeoutMs == 0) 0 else timeoutMs.coerceIn(BridgeProtocol.PRECROUCH_TIMEOUT_MS_MIN, BridgeProtocol.PRECROUCH_TIMEOUT_MS_MAX)
        dispatchRawCommand(
            BridgeProtocol.encodePreCrouchCfg(
                seq = cmdSeq.getAndIncrement(),
                op = BridgeProtocol.PRECROUCH_OP_ENABLE,
                rampMs = safeRamp,
                maxTauCNm = safeTau,
                ffScalePct = safeFf,
                timeoutMs = safeTimeout
            )
        )
    }

    fun queryBuzzerConfig() =
        dispatchRawCommand(BridgeProtocol.encodeBuzzerCfg(cmdSeq.getAndIncrement(), BridgeProtocol.BUZZER_OP_QUERY))

    fun setBuzzerMuted(muted: Boolean) {
        val op = if (muted) BridgeProtocol.BUZZER_OP_MUTE else BridgeProtocol.BUZZER_OP_UNMUTE
        dispatchRawCommand(BridgeProtocol.encodeBuzzerCfg(cmdSeq.getAndIncrement(), op))
    }

    fun testBuzzerTone(toneId: Int = 0) {
        val safeTone = toneId.coerceIn(0, 15)
        dispatchRawCommand(BridgeProtocol.encodeBuzzerCfg(cmdSeq.getAndIncrement(), BridgeProtocol.BUZZER_OP_TEST, safeTone))
    }

    fun queryPicoVersion() =
        dispatchRawCommand(BridgeProtocol.encodePicoGetVersion(cmdSeq.getAndIncrement()))

    fun sendWirelessCliCommand(command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || !_uiState.value.linkConnected) return
        val frames = BridgeProtocol.encodeCliLineFrames(cmdSeq.get(), trimmed)
        cmdSeq.addAndGet(frames.size)
        diagnostics.addMarker("CLI TX [0x05]: $trimmed")
        for (frame in frames) {
            dispatchRawCommand(frame)
        }
    }

    // ---- Oscilloscope Controls ----

    fun toggleScopePaused() {
        _uiState.update { it.copy(scopePaused = !it.scopePaused) }
        publishUiProjection(forceDisplay = true)
    }

    fun resetScope() {
        synchronized(scopeLock) {
            scopeRing.clear()
            scopeStartMs = System.currentTimeMillis()
        }
        _uiState.update { it.copy(scopeSamples = emptyList()) }
        publishUiProjection(forceDisplay = true)
    }

    fun renameRecording(
        oldId: String,
        newName: String,
        onDone: (String?, String?) -> Unit = { _, _ -> }
    ) = diagnostics.recorder.rename(oldId, newName, onDone)

    fun shareRecordingCsv(id: String, onReady: (Uri?, String?) -> Unit) {
        val app = getApplication<Application>()
        val safeStem = com.mc02.balance.recording.SessionRecorder.sanitizeSessionName(id)
            .ifEmpty { "mc02_session" }
        val exportDir = File(app.cacheDir, "share_exports").apply { mkdirs() }
        val file = File(exportDir, "$safeStem.csv")
        diagnostics.recorder.export(id, csv = true, open = { file.outputStream() }) { error ->
            if (error != null) file.delete()
            viewModelScope.launch {
                val uri = if (error == null) FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file) else null
                onReady(uri, error)
            }
        }
    }
}
