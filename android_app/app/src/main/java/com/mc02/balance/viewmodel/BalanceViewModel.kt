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
    val measuredZeroPersistState: Int? = null,
    val measuredZeroMessage: String = "",
    val imuCalPending: Boolean = false,
    val imuCalMessage: String = "",
    val hipCompStatus: List<String> = List(4) { "" },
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
    val teleopMaxVx: Float = 1.2f,
    val teleopMaxWz: Float = 2.5f,
    val teleopMaxDz: Float = 0.04f,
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
    val selectedGroundProfile: GroundSafeProfile = GroundSafeProfile.P2_STAND6_SAFE,
    val confirmedProfileIdx: Int? = null,
    val confirmedConfigVersion: Long? = null,
    val confirmedHipCapNm: Float? = null,
    val confirmedWheelCapNm: Float? = null,
    val confirmedStartTiltDeg: Float? = null,
    val confirmedRunTiltDeg: Float? = null,
    val picoVersionLabel: String = "",
    val picoCapabilities: Long = 0L,
    val buzzerMuted: Boolean? = null,
    val buzzerTier: Int = 0,
    val activeSafeProfileAck: String = ""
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
}

class BalanceViewModel(application: Application) : AndroidViewModel(application), TransportListener, WpmListener {
    private var connectionGeneration = 0L
    private var guideConfigRevision = 0L
    private val measuredZeroRequests = GuideRequestTracker()
    private val startRequests = GuideRequestTracker()
    private val preflightRequests = StandPreflightRequests()
    private val preflightRandom = java.security.SecureRandom()
    private enum class PreflightPurpose { NONE, GUIDE, MENU, START }
    private var preflightPurpose = PreflightPurpose.NONE
    private var pendingStartCommand: ByteArray? = null

    private fun guideConfig(state: BalanceUiState): String =
        "$guideConfigRevision/${state.telemetry.configFlags}/${state.telemetry.torqueScalePct}/" +
            "${state.activeStandupMode}/${state.selectedGroundProfile}/${state.telemetry.imuAxisCode}"

    @Synchronized private fun refreshStandupGuide() {
        val currentStage = _uiState.value.standupGuide.stage
        if (currentStage == GuideStage.CLOSED) return
        _uiState.update { state -> state.copy(standupGuide = StandupGuideFlow.observe(
            state.standupGuide,
            state.linkMode == LinkMode.WIFI_UDP || state.linkMode == LinkMode.BLE_GATT,
            BusMonitor.fresh(state.linkConnected, latestRxMs ?: state.lastTelemetryRxMs, SystemClock.elapsedRealtime()),
            latestRxCount.coerceAtLeast(state.rxTelemetryCount), connectionGeneration, guideConfig(state),
            latestRawTelemetry ?: state.telemetry, SystemClock.elapsedRealtime()
        )) }
        val state = _uiState.value
        val guide = state.standupGuide
        if (guide.stage == GuideStage.VERIFY && guide.confirmedAtMs != null &&
            guide.preflight == null && state.rxTelemetryCount > guide.telemetryBaseline &&
            guide.appPassed && preflightPurpose == PreflightPurpose.NONE
        ) {
            requestStandPreflight(PreflightPurpose.GUIDE)
        }
    }

    @Synchronized private fun requestStandPreflight(purpose: PreflightPurpose): Boolean {
        val state = _uiState.value
        val guide = state.standupGuide
        if (guide.confirmedAtMs == null || guide.stage == GuideStage.CLOSED ||
            !guide.appPassed || state.rxTelemetryCount <= guide.telemetryBaseline) {
            return false
        }
        preflightRequests.cancel()
        val now = SystemClock.elapsedRealtime()
        val nonce = generatePreflightNonce()
        val request = preflightRequests.begin(
            cmdSeq.getAndIncrement(), nonce, now, connectionGeneration, guide.confirmedAtMs
        ) ?: return false
        preflightPurpose = purpose
        transmit(request)
        return true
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
        preflightPurpose = PreflightPurpose.NONE
        pendingStartCommand = null
    }

    @Synchronized fun openStandupGuide() {
        setVirtualPadOpen(false)
        navController.setStandupGuideOpen(true)
        _uiState.update { it.copy(standupGuide = StandupGuideState(stage = GuideStage.PLACEMENT)) }
        refreshStandupGuide()
    }

    @Synchronized fun closeStandupGuide() {
        clearPreflightState()
        navController.setStandupGuideOpen(false)
        _uiState.update { it.copy(standupGuide = StandupGuideState()) }
    }

    fun selectTab(tab: Int) = navController.selectTab(tab)

    fun openRlSubSheet(sheet: RlSubSheet) = navController.openRlSubSheet(sheet)

    fun closeRlSubSheet() = navController.closeRlSubSheet()

    fun openCalibrationWizard(step: CalibrationStep = CalibrationStep.VERTICAL_SHIN_0X14) {
        setVirtualPadOpen(false)
        navController.openCalibrationWizard(step)
    }

    fun selectCalibrationStep(step: CalibrationStep) = navController.selectCalibrationStep(step)

    fun closeCalibrationWizard() = navController.closeCalibrationWizard()

    @Synchronized fun setGuideConfirmation(supported: Boolean, peopleClear: Boolean, tipProtected: Boolean) {
        _uiState.update { it.copy(standupGuide = it.standupGuide.copy(
            stage = GuideStage.PLACEMENT, supported = supported, peopleClear = peopleClear,
            tipProtected = tipProtected, confirmedAtMs = null, preflight = null, preflightConfigVersion = null
        )) }
        refreshStandupGuide()
    }

    @Synchronized fun confirmGuidePlacement() {
        clearPreflightState()
        _uiState.update { it.copy(standupGuide = StandupGuideFlow.confirm(
            it.standupGuide, it.rxTelemetryCount, connectionGeneration, guideConfig(it),
            SystemClock.elapsedRealtime(), it.telemetry
        )) }
        refreshStandupGuide()
        requestStandPreflight(PreflightPurpose.GUIDE)
    }

    @Synchronized fun enterGuideMenu() {
        refreshStandupGuide()
        val state = _uiState.value
        if (state.standupGuide.confirmedAtMs == null || !state.standupGuide.appPassed) return
        _uiState.update { it.copy(standupGuide = it.standupGuide.copy(preflight = null)) }
        requestStandPreflight(PreflightPurpose.MENU)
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
        closeStandupGuide()
        _uiState.update { it.copy(measuredZeroPending = true, measuredZeroSucceeded = false, measuredZeroMessage = "等待垂直标定${if (apply) "写零偏" else "预览"}应答") }
        dispatchRawCommand(BridgeProtocol.encodeAction(requestSeq, BridgeProtocol.ACT_ZERO_HIPS_MEASURED, op))
        viewModelScope.launch {
            delay(6000L)
            if (measuredZeroRequests.pending?.seq == requestSeq) {
                measuredZeroRequests.cancel()
                _uiState.update { it.copy(measuredZeroPending = false, measuredZeroSucceeded = false, measuredZeroMessage = "应答超时，写入结果未知，请重新读取零偏核对") }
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

    private val navController = NavigationController(maxTabIndex = 5)
    val navState: StateFlow<NavUiState> = navController.state

    private val _safetyGateState = MutableStateFlow(SafetyGateUiState())
    val safetyGateState: StateFlow<SafetyGateUiState> = _safetyGateState.asStateFlow()

    private val _livePoseState = MutableStateFlow(LivePoseState())
    val livePoseState: StateFlow<LivePoseState> = _livePoseState.asStateFlow()

    private val _scopeState = MutableStateFlow(ScopeUiState())
    val scopeState: StateFlow<ScopeUiState> = _scopeState.asStateFlow()

    private val displayThrottler = TelemetryDisplayThrottler(minDisplayIntervalMs = 125L, minPulseIntervalMs = 250L)
    private var latestRawTelemetry: TelemetryFrame? = null
    private var latestRawExt: TelemetryExtFrame? = null
    private var latestRxMs: Long? = null
    private var latestRxCount: Long = 0L
    private var latestEpochMs: Long = 0L
    private var latestLeftPose: ClosedChainLegPose = WheelLegKinematics.solveLeft(0.425f, -0.225f)
    private var latestRightPose: ClosedChainLegPose = WheelLegKinematics.solveRight(0.425f, -0.225f)
    private var rxPulseBucket: Long = 0L

    private fun publishSafetyGate(state: BalanceUiState = _uiState.value) {
        _safetyGateState.value = SafetyGateUiState.fromUiState(state, rxPulseBucket)
    }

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
    private var pendingImuCalSeq: Int? = null
    private var imuCalTimeout: Job? = null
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
        }
        viewModelScope.launch {
            diagnostics.cliStatus.collect { status ->
                _uiState.update { it.copy(mc02CliStatus = status) }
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
            refreshStandupGuide()
            return
        }
        val fresh = BusMonitor.fresh(true, latestRxMs ?: s.lastTelemetryRxMs, android.os.SystemClock.elapsedRealtime())
        if (!fresh) diagnostics.feedback(BusMonitor.waitingFor(false, latestRawTelemetry ?: s.telemetry))
        val hz = if (updateHz) rxWindowCount.getAndSet(0) else s.telemetryHz
        val nextStale = !fresh
        if (s.isTelemetryStale != nextStale || s.telemetryHz != hz) {
            _uiState.update { it.copy(isTelemetryStale = nextStale, telemetryHz = hz) }
            _livePoseState.update { it.copy(isTelemetryStale = nextStale) }
            publishSafetyGate()
        }
        if (s.standupGuide.stage != GuideStage.CLOSED) {
            refreshStandupGuide()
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
    }

    @Synchronized override fun onFrameErrors(count: Long) {
        diagnostics.frameErrors(count)
        clearPreflightState()
        _uiState.update { state ->
            if (state.standupGuide.stage == GuideStage.CLOSED) state else state.copy(
                standupGuide = state.standupGuide.copy(stage = GuideStage.PLACEMENT,
                    supported = false, peopleClear = false, tipProtected = false,
                    confirmedAtMs = null, preflight = null, checks = emptyList(),
                    notice = "收到校验错误帧，请重新确认与预检"))
        }
        refreshStandupGuide()
    }

    @Synchronized override fun onConnectionChanged(connected: Boolean, message: String) {
        clearPreflightState()
        connectionGeneration++
        measuredZeroRequests.cancel()
        startRequests.cancel()
        _uiState.update { it.copy(measuredZeroPending = false, measuredZeroSucceeded = if (it.measuredZeroPending) false else it.measuredZeroSucceeded, measuredZeroMessage =
            if (it.measuredZeroPending) "连接已变化，标定应答归属失效，写入结果未知" else it.measuredZeroMessage) }
        if (!connected && _uiState.value.linkConnected) {
            setVirtualPadOpen(false)
            clearDispatchQueue()
            pendingFloorZeroSeq?.let { finishFloorZeroUnknown(it, "link closed") }
            clearPendingHipDiag("连接已断开，髋诊断请求已取消")
            imuCalTimeout?.cancel()
            pendingImuCalSeq = null
            displayThrottler.reset()
            latestRawTelemetry = null
            latestRawExt = null
            latestRxMs = null
        }
        diagnostics.connection(_uiState.value.linkMode.name, connected)
        _uiState.update {
            it.copy(
                lastTelemetryRxMs = if (connected) it.lastTelemetryRxMs else null,
                linkConnected = connected,
                linkMessage = message,
                isTelemetryStale = if (!connected) false else it.isTelemetryStale,
                imuCalPending = if (!connected) false else it.imuCalPending,
                floorZero = if (!connected && it.floorZero.checkPassed) FloorZeroState() else it.floorZero
            )
        }
        _livePoseState.update {
            it.copy(
                linkConnected = connected,
                linkMode = _uiState.value.linkMode,
                isTelemetryStale = if (!connected) false else it.isTelemetryStale
            )
        }
        publishSafetyGate()
        if (_uiState.value.standupGuide.stage != GuideStage.CLOSED) {
            refreshStandupGuide()
        }
    }

    @Synchronized override fun onDownlinkFrame(frame: ParsedDownlinkFrame) {
        diagnostics.receive(frame)
        var shouldRefreshGuide = _uiState.value.standupGuide.stage != GuideStage.CLOSED
        when (frame) {
            is TerminalChunk -> shouldRefreshGuide = false
            is TelemetryFrame -> {
                val prevRaw = latestRawTelemetry
                if (latestRxMs != null && prevRaw != null && frame.uptimeMs < prevRaw.uptimeMs) {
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

                latestRawTelemetry = frame
                latestRxMs = rxMs
                latestRxCount += 1L
                latestEpochMs = nowMs
                latestLeftPose = leftPose
                latestRightPose = rightPose

                // Update 50 Hz pose leaf stream directly (never triggers Nav/Dock/Strategy recomposition)
                _livePoseState.value = LivePoseState(
                    linkConnected = true,
                    linkMode = _uiState.value.linkMode,
                    lastTelemetryEpochMs = nowMs,
                    isTelemetryStale = false,
                    telemetry = frame,
                    telemetryExt = latestRawExt ?: _uiState.value.telemetryExt,
                    hasTelemetryExt = _uiState.value.hasTelemetryExt || latestRawExt != null,
                    leftLegPose = leftPose,
                    rightLegPose = rightPose
                )

                // Append to oscilloscope buffer at 25 Hz (every 2nd 50 Hz packet) -> ~10 s window
                var updatedScope: List<ScopeSample>? = null
                if (!_uiState.value.scopePaused) {
                    scopeDecimator++
                    if ((scopeDecimator and 1) == 0) {
                        val tSec = (nowMs - scopeStartMs) * 0.001f
                        val stateSnap = _uiState.value
                        val ext = latestRawExt ?: stateSnap.telemetryExt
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
                        _scopeState.value = ScopeUiState(
                            scopeSamples = updatedScope!!,
                            scopePaused = stateSnap.scopePaused
                        )
                    }
                }

                // Throttle broad uiState emissions to ~8 Hz steady-state while forwarding safety transitions at 0 ms
                val coarseChanged = displayThrottler.hasCoarseGateTransition(prevRaw, frame) ||
                    !_uiState.value.linkConnected ||
                    _uiState.value.isTelemetryStale
                val emitDisplay = displayThrottler.shouldEmitDisplay(rxMs, force = coarseChanged)
                val emitPulse = displayThrottler.shouldEmitPulse(rxMs, force = coarseChanged)
                if (emitPulse) {
                    rxPulseBucket++
                }
                if (emitDisplay) {
                    _uiState.update { prev ->
                        prev.copy(
                            linkConnected = true,
                            rxTelemetryCount = latestRxCount,
                            lastTelemetryRxMs = rxMs,
                            lastTelemetryEpochMs = nowMs,
                            isTelemetryStale = false,
                            telemetry = frame,
                            floorZero = if (prev.floorZero.checkPassed &&
                                (frame.isArmed || frame.isHwEnabled || frame.isDs5Deadman)
                            ) FloorZeroState() else prev.floorZero,
                            leftLegPose = leftPose,
                            rightLegPose = rightPose,
                            scopeSamples = updatedScope ?: prev.scopeSamples
                        )
                    }
                }
                if (coarseChanged || emitPulse) {
                    publishSafetyGate()
                }
                shouldRefreshGuide = shouldRefreshGuide && emitDisplay
            }

            is TelemetryExtFrame -> {
                val prevExt = latestRawExt
                latestRawExt = frame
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
                val extDiscreteChanged = prevExt == null ||
                    !_uiState.value.hasTelemetryExt ||
                    prevExt.standupMode != frame.standupMode ||
                    prevExt.standupPhase != frame.standupPhase ||
                    prevExt.chassisMode != frame.chassisMode ||
                    prevExt.activeKeymapHash != frame.activeKeymapHash ||
                    prevExt.isGimbalHoldActive != frame.isGimbalHoldActive ||
                    demoWpmToApply != null
                _livePoseState.update { it.copy(telemetryExt = frame, hasTelemetryExt = true) }
                if (extDiscreteChanged) {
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
                    publishSafetyGate()
                }
                shouldRefreshGuide = shouldRefreshGuide && extDiscreteChanged
            }

            is BridgeStatusFrame -> {
                _uiState.update { prev ->
                    prev.copy(
                        linkConnected = true,
                        bridgeStatus = frame
                    )
                }
                shouldRefreshGuide = false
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
                publishSafetyGate()
                shouldRefreshGuide = false
            }

            is AckFrame -> handleAckFrame(frame)
        }
        if (shouldRefreshGuide) {
            refreshStandupGuide()
        }
    }

    private fun handleAckFrame(ack: AckFrame) {
        if (ack.cmdId == BridgeProtocol.ACT_STAND_PREFLIGHT) {
            val state = _uiState.value
            val purpose = preflightPurpose
            val result = preflightRequests.take(
                ack, SystemClock.elapsedRealtime(), connectionGeneration,
                state.standupGuide.confirmedAtMs
            ) ?: return
            _uiState.update {
                it.copy(standupGuide = StandupGuideFlow.acceptPreflight(it.standupGuide, result))
            }
            preflightPurpose = PreflightPurpose.NONE
            when {
                purpose == PreflightPurpose.MENU && result.passed -> {
                    refreshStandupGuide()
                    _uiState.update {
                        it.copy(standupGuide = StandupGuideFlow.enterMenu(
                            it.standupGuide, SystemClock.elapsedRealtime()
                        ))
                    }
                }
                purpose == PreflightPurpose.START && result.passed -> {
                    val command = pendingStartCommand
                    pendingStartCommand = null
                    refreshStandupGuide()
                    if (command != null &&
                        StandupGuideFlow.canStart(_uiState.value.standupGuide, SystemClock.elapsedRealtime())
                    ) {
                        transmit(command, preflightBypass = true)
                    }
                }
                else -> pendingStartCommand = null
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_CALIBRATE_IMU) {
            if (pendingImuCalSeq == null || ack.seq == pendingImuCalSeq) {
                imuCalTimeout?.cancel()
                pendingImuCalSeq = null
                val msg = ack.statusMessage
                _uiState.update {
                    it.copy(
                        imuCalPending = false,
                        imuCalMessage = msg,
                        lastAckBanner = "[0x03 IMU 校准] $msg",
                        lastAckSuccess = ack.isOk,
                        lastAckTimestamp = nowHms(),
                        ackBannerVisible = true
                    )
                }
                publishSafetyGate()
            }
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_SET_HIP_COMP) {
            val statusMsg = ack.statusMessage
            _uiState.update { prev ->
                val updatedList = prev.hipCompStatus.toMutableList()
                if (ack.isOk && ack.resultI16.size >= 4) {
                    val hipIdx = ack.reservedU32.toInt().coerceIn(0, 3)
                    updatedList[hipIdx] = "kp=%d%% ff=%d%% c=%.2fNm max=%.2fNm".format(
                        java.util.Locale.ROOT,
                        ack.resultI16[0],
                        ack.resultI16[1],
                        ack.resultI16[2] / 100f,
                        ack.resultI16[3] / 100f
                    )
                }
                prev.copy(
                    hipCompStatus = updatedList,
                    lastAckBanner = "[0x1F 髋补偿] $statusMsg",
                    lastAckSuccess = ack.isOk,
                    lastAckTimestamp = nowHms(),
                    ackBannerVisible = true
                )
            }
            publishSafetyGate()
            return
        }
        if (ack.cmdId == BridgeProtocol.ACT_ZERO_HIPS_MEASURED) {
            val request = measuredZeroRequests.take(ack, connectionGeneration, SystemClock.elapsedRealtime()) ?: return
            val wrote = isGuideCalibrationWrite(request, ack)
            val persistState = if (wrote) when {
                (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK) != 0L -> 1
                (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSIST_ERR) != 0L -> 2
                else -> 0
            } else null
            _uiState.update { it.copy(
                measuredZeroPending = false,
                measuredZeroSucceeded = wrote,
                measuredZeroPersistState = persistState ?: it.measuredZeroPersistState,
                measuredZeroMessage = when {
                    wrote && (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK) != 0L ->
                        "垂直标定已写入 RAM + Flash Sector 7 持久化（断电保留）· mrad ${ack.resultI16.joinToString()}。请推回双轮收腿至折叠窗口 [0.45, 0.86] 后再进入起身预检。"
                    wrote && (ack.reservedU32 and BridgeProtocol.ZERO_MEASURED_RES_PERSIST_ERR) != 0L ->
                        "垂直标定已写入 RAM，但 Sector 7 Flash 写入失败（重启后需重新标定）· mrad ${ack.resultI16.joinToString()}。请推回双轮收腿至 [0.45, 0.86] 后再进入起身预检。"
                    wrote ->
                        "垂直标定已写入 RAM（旧固件未持久化）· mrad ${ack.resultI16.joinToString()}。请推回双轮收腿至 [0.45, 0.86] 后再进入起身预检。"
                    ack.isOk && request.op == 2 -> "垂直标定预览 · 候选偏置 mrad ${ack.resultI16.joinToString()}"
                    ack.isOk -> "应答语义不符，写入状态未验证"
                    else -> "垂直标定拒绝 · ${BridgeProtocol.formatMeasuredZeroRejectReason(ack.status, ack.detailU32)}"
                }
            ) }
            // Keep operator on calibration panel so they can fold legs into [0.45, 0.86]
            // before opening StandupGuide (avoids immediate vertical-pose red errors).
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
        if (ack.cmdId == BridgeProtocol.ACT_ARM_TELEOP || ack.cmdId == BridgeProtocol.ACT_TIMED_RUN) {
            startRequests.take(ack, connectionGeneration, SystemClock.elapsedRealtime()) ?: return
            _uiState.update { it.copy(standupGuide = it.standupGuide.copy(commandOutcome = startAckOutcome(ack))) }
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
            val syncedProfile = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                GroundSafeProfile.entries.getOrNull(ack.resultI16[0]) ?: prev.selectedGroundProfile
            } else {
                prev.selectedGroundProfile
            }
            val nextConfirmedIdx = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                ack.resultI16[0]
            } else prev.confirmedProfileIdx
            val nextConfirmedVer = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                ack.detailU32
            } else prev.confirmedConfigVersion
            val nextConfirmedHip = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.size >= 4) {
                ack.resultI16[2] / 100f
            } else prev.confirmedHipCapNm
            val nextConfirmedWheel = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE && ack.resultI16.size >= 4) {
                ack.resultI16[3] / 100f
            } else prev.confirmedWheelCapNm
            val nextConfirmedStartDeg = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                (ack.reservedU32 and 0xFFFFL) / 100f
            } else prev.confirmedStartTiltDeg
            val nextConfirmedRunDeg = if (ack.isOk && ack.cmdId == BridgeProtocol.ACT_SET_SAFE_PROFILE) {
                ((ack.reservedU32 ushr 16) and 0xFFFFL) / 100f
            } else prev.confirmedRunTiltDeg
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
            prev.copy(
                lastAckBanner = banner,
                lastAckSuccess = ack.isOk,
                lastAckTimestamp = nowHms(),
                ackBannerVisible = true,
                benchmarkResult = newBench,
                floorZero = floorZero ?: prev.floorZero,
                selectedStandupMode = syncedStandup,
                selectedGroundProfile = syncedProfile,
                confirmedProfileIdx = nextConfirmedIdx,
                confirmedConfigVersion = nextConfirmedVer,
                confirmedHipCapNm = nextConfirmedHip,
                confirmedWheelCapNm = nextConfirmedWheel,
                confirmedStartTiltDeg = nextConfirmedStartDeg,
                confirmedRunTiltDeg = nextConfirmedRunDeg,
                activeSafeProfileAck = nextProfileAck,
                buzzerMuted = nextBuzzerMuted,
                buzzerTier = nextBuzzerTier,
                picoVersionLabel = nextPicoVer,
                picoCapabilities = nextPicoCaps
            )
        }
        publishSafetyGate()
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
        publishSafetyGate()
    }

    // ---- Link Lifecycle ----

    fun updateWifiHostInput(host: String) {
        _uiState.update { it.copy(wifiHostInput = host.trim()) }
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
    }

    @Synchronized private fun disconnectAllInternal() {
        clearPreflightState()
        connectionGeneration++
        setVirtualPadOpen(false)
        clearDispatchQueue()
        pendingFloorZeroSeq?.let { finishFloorZeroUnknown(it, "link closed") }
        clearPendingHipDiag("连接已切换，髋诊断请求已取消")
        imuCalTimeout?.cancel()
        pendingImuCalSeq = null
        displayThrottler.reset()
        latestRawTelemetry = null
        latestRawExt = null
        latestRxMs = null
        val wasDemoWpm = _uiState.value.linkMode == LinkMode.DEMO_SIM && !_uiState.value.wpmPollingActive
        _uiState.update {
            it.copy(
                linkConnected = false,
                hasTelemetryExt = false,
                floorZero = if (it.floorZero.unknownOutcome) it.floorZero else FloorZeroState(),
                selectedStandupMode = StandupMode.RL_UNIFIED_HEADLESS,
                lastTelemetryRxMs = null,
                confirmedProfileIdx = null,
                confirmedConfigVersion = null,
                confirmedHipCapNm = null,
                confirmedWheelCapNm = null,
                confirmedStartTiltDeg = null,
                confirmedRunTiltDeg = null,
                imuCalPending = false,
                picoVersionLabel = "",
                picoCapabilities = 0L,
                buzzerMuted = null,
                buzzerTier = 0,
                activeSafeProfileAck = "",
                wpmPower = if (wasDemoWpm) WpmPowerTelemetry(host = it.wpmHostInput) else it.wpmPower,
                wpmStatusMessage = if (wasDemoWpm) "未连接（支持 WPM-PRO 只读 HTTP GET /api/state）" else it.wpmStatusMessage
            )
        }
        _livePoseState.value = LivePoseState()
        publishSafetyGate()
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
    }

    override fun onWpmStatusChanged(pollingActive: Boolean, message: String) {
        _uiState.update {
            it.copy(
                wpmPollingActive = pollingActive,
                wpmStatusMessage = message
            )
        }
    }

    fun updateWpmHostInput(host: String) {
        _uiState.update { it.copy(wpmHostInput = host.trim()) }
    }

    fun startWpmAutoDiscover() {
        _uiState.update { it.copy(wpmPower = it.wpmPower.copy(online = false)) }
        wpmTransport.startAutoDiscover()
    }

    fun connectWpmHost(host: String = _uiState.value.wpmHostInput) {
        val target = host.trim().ifBlank { "192.168.4.100" }
        _uiState.update { it.copy(wpmHostInput = target, wpmPower = it.wpmPower.copy(online = false)) }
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
        navController.setVirtualPadOpen(open)
        _uiState.update { it.copy(virtualPadOpen = open) }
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
        emergency: Boolean = false,
        preflightBypass: Boolean = false
    ) {
        val start = bytes.size == BridgeProtocol.SIZE_APP_CMD_UP &&
            (bytes[4].toInt() == BridgeProtocol.ACT_TIMED_RUN ||
                bytes[4].toInt() == BridgeProtocol.ACT_ARM_TELEOP && bytes[5].toInt() != 0)
        if (start && !preflightBypass) {
            val state = _uiState.value
            if (state.standupGuide.stage == GuideStage.CLOSED || state.standupGuide.confirmedAtMs == null) {
                openStandupGuide()
                return
            }
            pendingStartCommand = bytes.copyOf()
            _uiState.update { it.copy(standupGuide = it.standupGuide.copy(preflight = null)) }
            if (!requestStandPreflight(PreflightPurpose.START)) {
                pendingStartCommand = null
                refreshStandupGuide()
            }
            return
        }
        if (start) {
            if (!startRequests.begin(bytes[3].toInt() and 255, bytes[4].toInt() and 255,
                    bytes[5].toInt(), connectionGeneration, SystemClock.elapsedRealtime())) return
            closeStandupGuide()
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
                        ackBannerVisible = true
                    )
                }
            }
        }
    }

    @Synchronized private fun sendAppCommand(
        cmdId: Int,
        argU8: Int = 0,
        argI16: IntArray = IntArray(4),
        argF32: FloatArray = FloatArray(3)
    ) {
        val start = cmdId == BridgeProtocol.ACT_TIMED_RUN || cmdId == BridgeProtocol.ACT_ARM_TELEOP && argU8 != 0
        if (start) refreshStandupGuide()
        if (start && _uiState.value.standupGuide.stage == GuideStage.CLOSED) {
            openStandupGuide()
            return
        }
        if (!start) {
            guideConfigRevision++
            refreshStandupGuide()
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
        navController.onEmergencyStop()
        startRequests.cancel()
        measuredZeroRequests.cancel()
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

    @Synchronized fun setSafeProfile(profileIdx: Int) {
        if (profileIdx !in 0..5) return
        guideConfigRevision++
        closeStandupGuide()
        val chosen = GroundSafeProfile.entries[profileIdx]
        _uiState.update { it.copy(selectedGroundProfile = chosen) }
        publishSafetyGate()
        val wire = BridgeProtocol.encodeSetSafeProfile(cmdSeq.getAndIncrement(), profileIdx)
        dispatchRawCommand(wire)
    }

    @Synchronized fun launchTimedRunDirect(durationMs: Int, vx: Float = 0f, wz: Float = 0f, dz: Float = 0f) {
        val raw = BridgeProtocol.encodeAppCommand(
            seq = cmdSeq.getAndIncrement(),
            cmdId = BridgeProtocol.ACT_TIMED_RUN,
            argI16 = intArrayOf(durationMs.coerceIn(500, 15000), 0, 0, 0),
            argF32 = floatArrayOf(vx, wz, dz)
        )
        startRequests.begin(
            raw[3].toInt() and 0xFF,
            BridgeProtocol.ACT_TIMED_RUN,
            0,
            connectionGeneration,
            SystemClock.elapsedRealtime()
        )
        diagnostics.request(raw, _uiState.value.linkMode.name)
        transmit(raw, preflightBypass = true)
    }

    @Synchronized fun armTeleopDirect(arm: Boolean) {
        val raw = BridgeProtocol.encodeAppCommand(
            seq = cmdSeq.getAndIncrement(),
            cmdId = BridgeProtocol.ACT_ARM_TELEOP,
            argU8 = if (arm) 1 else 0
        )
        if (arm) {
            startRequests.begin(
                raw[3].toInt() and 0xFF,
                BridgeProtocol.ACT_ARM_TELEOP,
                1,
                connectionGeneration,
                SystemClock.elapsedRealtime()
            )
            diagnostics.request(raw, _uiState.value.linkMode.name)
            transmit(raw, preflightBypass = true)
        } else {
            dispatchRawCommand(raw)
        }
    }

    @Synchronized fun calibrateImuStatic() {
        val state = _uiState.value
        if (!state.isDisarmedForFloorZero || state.imuCalPending) return
        val seq = cmdSeq.getAndIncrement() and 0xFF
        imuCalTimeout?.cancel()
        pendingImuCalSeq = seq
        _uiState.update { it.copy(imuCalPending = true, imuCalMessage = "等待 IMU 静止水平校准应答 [0x03]...") }
        dispatchRawCommand(BridgeProtocol.encodeCalibrateImu(seq))
        imuCalTimeout = viewModelScope.launch {
            delay(8000L)
            synchronized(this@BalanceViewModel) {
                if (pendingImuCalSeq == seq) {
                    pendingImuCalSeq = null
                    _uiState.update { it.copy(imuCalPending = false, imuCalMessage = "IMU 校准应答超时，请保持静止后重试") }
                }
            }
        }
    }

    @Synchronized fun queryAllHipComp() {
        if (!_uiState.value.isDisarmedForFloorZero) return
        for (hipIdx in 0..3) {
            dispatchRawCommand(BridgeProtocol.encodeQueryHipComp(cmdSeq.getAndIncrement(), hipIdx))
        }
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
        _uiState.update {
            val next = !it.scopePaused
            _scopeState.update { s -> s.copy(scopePaused = next) }
            it.copy(scopePaused = next)
        }
    }

    fun resetScope() {
        synchronized(scopeLock) {
            scopeRing.clear()
            scopeStartMs = System.currentTimeMillis()
        }
        _scopeState.update { it.copy(scopeSamples = emptyList()) }
        _uiState.update { it.copy(scopeSamples = emptyList()) }
    }

    fun shareRecordingCsv(id: String, onReady: (Uri?, String?) -> Unit) {
        val app = getApplication<Application>()
        val file = File(app.cacheDir, "mc02_scope_${System.currentTimeMillis()}.csv")
        diagnostics.recorder.export(id, csv = true, open = { file.outputStream() }) { error ->
            if (error != null) file.delete()
            viewModelScope.launch {
                val uri = if (error == null) FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file) else null
                onReady(uri, error)
            }
        }
    }
}
