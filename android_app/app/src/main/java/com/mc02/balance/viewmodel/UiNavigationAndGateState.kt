package com.mc02.balance.viewmodel

import androidx.compose.runtime.Immutable
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.StandupMode
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.protocol.TelemetryExtFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.LinkMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class RlSubSheet {
    NONE,
    TUNING,
    DIAGNOSTICS
}

enum class CalibrationStep {
    VERTICAL_SHIN_0X14,
    IMU_SIGN_0X03,
    POSTURE_READINESS
}

/**
 * Pure navigation & modal visibility state.
 * Completely decoupled from 50 Hz telemetry streams so live packets never close, reset, or block taps.
 */
@Immutable
data class NavUiState(
    val currentTab: Int = 0,
    val rlSubSheet: RlSubSheet = RlSubSheet.NONE,
    val calibrationWizardOpen: Boolean = false,
    val calibrationStep: CalibrationStep = CalibrationStep.VERTICAL_SHIN_0X14,
    val virtualPadOpen: Boolean = false,
    val standupGuideOpen: Boolean = false
)

/**
 * Coarse, Compose-stable safety-gate snapshot (primitives, enums, Strings only — zero FloatArrays).
 * Updated immediately on discrete state/fault/arm transitions, and pulsed at <= 4 Hz for heartbeat display.
 */
@Immutable
data class SafetyGateUiState(
    val linkMode: LinkMode = LinkMode.DISCONNECTED,
    val linkConnected: Boolean = false,
    val isTelemetryStale: Boolean = false,
    val telemetryHz: Int = 0,
    val rxPulseBucket: Long = 0L,
    val isArmed: Boolean = false,
    val isHwEnabled: Boolean = false,
    val isDs5Deadman: Boolean = false,
    val rlMode: Int = 0,
    val rlFault: Int = 0,
    val activeStandupPhase: StandupPhase = StandupPhase.IDLE,
    val activeStandupMode: StandupMode = StandupMode.RL_UNIFIED_HEADLESS,
    val torqueScalePct: Int = 100,
    val isDisarmedForCalibration: Boolean = false,
    val selectedGroundProfile: GroundSafeProfile = GroundSafeProfile.P2_STAND6_SAFE,
    val confirmedProfileIdx: Int? = null,
    val confirmedConfigVersion: Long? = null,
    val confirmedHipCapNm: Float? = null,
    val confirmedWheelCapNm: Float? = null,
    val confirmedStartTiltDeg: Float? = null,
    val confirmedRunTiltDeg: Float? = null,
    val activeSafeProfileAck: String = "",
    val ackBannerVisible: Boolean = false,
    val lastAckSuccess: Boolean = true,
    val lastAckTimestamp: String = "",
    val lastAckBanner: String = "",
    val feedbackWaitSummary: String = ""
) {
    val activeProfile: GroundSafeProfile
        get() = confirmedProfileIdx?.let { GroundSafeProfile.entries.getOrNull(it) } ?: selectedGroundProfile

    val effectiveHipCapNm: Float
        get() = confirmedHipCapNm ?: selectedGroundProfile.hipCapNm

    val effectiveWheelCapNm: Float
        get() = confirmedWheelCapNm ?: selectedGroundProfile.wheelCapNm

    val effectiveStartTiltDeg: Float
        get() = confirmedStartTiltDeg ?: selectedGroundProfile.startTiltDeg

    val effectiveRunTiltDeg: Float
        get() = confirmedRunTiltDeg ?: selectedGroundProfile.runTiltDeg

    val effectiveStartMinUpZ: Float
        get() = kotlin.math.cos(Math.toRadians(effectiveStartTiltDeg.toDouble())).toFloat()

    companion object {
        fun fromUiState(state: BalanceUiState, rxPulseBucket: Long): SafetyGateUiState {
            val t = state.telemetry
            return SafetyGateUiState(
                linkMode = state.linkMode,
                linkConnected = state.linkConnected,
                isTelemetryStale = state.isTelemetryStale,
                telemetryHz = state.telemetryHz,
                rxPulseBucket = rxPulseBucket,
                isArmed = t.isArmed,
                isHwEnabled = t.isHwEnabled,
                isDs5Deadman = t.isDs5Deadman,
                rlMode = t.rlMode,
                rlFault = t.rlFault,
                activeStandupPhase = state.activeStandupPhase,
                activeStandupMode = state.activeStandupMode,
                torqueScalePct = t.torqueScalePct,
                isDisarmedForCalibration = state.isDisarmedForFloorZero,
                selectedGroundProfile = state.selectedGroundProfile,
                confirmedProfileIdx = state.confirmedProfileIdx,
                confirmedConfigVersion = state.confirmedConfigVersion,
                confirmedHipCapNm = state.confirmedHipCapNm,
                confirmedWheelCapNm = state.confirmedWheelCapNm,
                confirmedStartTiltDeg = state.confirmedStartTiltDeg,
                confirmedRunTiltDeg = state.confirmedRunTiltDeg,
                activeSafeProfileAck = state.activeSafeProfileAck,
                ackBannerVisible = state.ackBannerVisible,
                lastAckSuccess = state.lastAckSuccess,
                lastAckTimestamp = state.lastAckTimestamp,
                lastAckBanner = state.lastAckBanner,
                feedbackWaitSummary = state.feedbackWait.joinToString("、")
            )
        }
    }
}

/**
 * Full-rate 50 Hz pose payload consumed strictly by Tab 03 (3D Pose & Legs) leaf composables.
 */
data class LivePoseState(
    val linkConnected: Boolean = false,
    val linkMode: LinkMode = LinkMode.DISCONNECTED,
    val lastTelemetryEpochMs: Long = 0L,
    val isTelemetryStale: Boolean = false,
    val telemetry: TelemetryFrame = TelemetryFrame(),
    val telemetryExt: TelemetryExtFrame = TelemetryExtFrame(),
    val hasTelemetryExt: Boolean = false,
    val leftLegPose: ClosedChainLegPose = WheelLegKinematics.solveLeft(0.425f, -0.225f),
    val rightLegPose: ClosedChainLegPose = WheelLegKinematics.solveRight(0.425f, -0.225f)
)

/**
 * 25 Hz oscilloscope sample slice consumed strictly by Tab 04 leaf composables.
 */
data class ScopeUiState(
    val scopeSamples: List<ScopeSample> = emptyList(),
    val scopePaused: Boolean = false
)

/**
 * Pure JVM navigation owner. Telemetry frames never call into this controller.
 */
class NavigationController(private val maxTabIndex: Int = 5) {
    private val _state = MutableStateFlow(NavUiState())
    val state: StateFlow<NavUiState> = _state.asStateFlow()

    fun selectTab(tab: Int) {
        val clamped = tab.coerceIn(0, maxTabIndex)
        _state.update { if (it.currentTab == clamped) it else it.copy(currentTab = clamped) }
    }

    fun openRlSubSheet(sheet: RlSubSheet) {
        _state.update { it.copy(rlSubSheet = sheet) }
    }

    fun closeRlSubSheet() {
        _state.update { if (it.rlSubSheet == RlSubSheet.NONE) it else it.copy(rlSubSheet = RlSubSheet.NONE) }
    }

    fun openCalibrationWizard(step: CalibrationStep = CalibrationStep.VERTICAL_SHIN_0X14) {
        _state.update {
            it.copy(
                calibrationWizardOpen = true,
                calibrationStep = step,
                virtualPadOpen = false,
                standupGuideOpen = false
            )
        }
    }

    fun selectCalibrationStep(step: CalibrationStep) {
        _state.update { if (it.calibrationStep == step) it else it.copy(calibrationStep = step) }
    }

    fun closeCalibrationWizard() {
        _state.update { if (!it.calibrationWizardOpen) it else it.copy(calibrationWizardOpen = false) }
    }

    fun setVirtualPadOpen(open: Boolean) {
        _state.update { if (it.virtualPadOpen == open) it else it.copy(virtualPadOpen = open) }
    }

    fun setStandupGuideOpen(open: Boolean) {
        _state.update {
            if (it.standupGuideOpen == open) it else it.copy(
                standupGuideOpen = open,
                virtualPadOpen = if (open) false else it.virtualPadOpen
            )
        }
    }

    fun onEmergencyStop() {
        _state.update {
            it.copy(
                virtualPadOpen = false,
                standupGuideOpen = false
            )
        }
    }
}

/**
 * Throttles continuous 50 Hz telemetry into calm 8 Hz display updates and 4 Hz heartbeat pulses,
 * while immediately forwarding any discrete arm/fault/mode/online safety transition.
 */
class TelemetryDisplayThrottler(
    private val minDisplayIntervalMs: Long = 125L,
    private val minPulseIntervalMs: Long = 250L
) {
    private var lastDisplayEmitMs: Long? = null
    private var lastPulseEmitMs: Long? = null

    fun hasCoarseGateTransition(prev: TelemetryFrame?, next: TelemetryFrame): Boolean {
        if (prev == null) return true
        return prev.statusFlags != next.statusFlags ||
            prev.configFlags != next.configFlags ||
            prev.rlMode != next.rlMode ||
            prev.rlFault != next.rlFault ||
            prev.torqueScalePct != next.torqueScalePct ||
            prev.motorOnlineMask != next.motorOnlineMask ||
            prev.attitudeValid != next.attitudeValid ||
            prev.imuAxisCode != next.imuAxisCode
    }

    fun shouldEmitDisplay(nowMs: Long, force: Boolean = false): Boolean {
        val last = lastDisplayEmitMs
        if (force || last == null || nowMs < last || (nowMs - last) >= minDisplayIntervalMs) {
            lastDisplayEmitMs = nowMs
            return true
        }
        return false
    }

    fun shouldEmitPulse(nowMs: Long, force: Boolean = false): Boolean {
        val last = lastPulseEmitMs
        if (force || last == null || nowMs < last || (nowMs - last) >= minPulseIntervalMs) {
            lastPulseEmitMs = nowMs
            return true
        }
        return false
    }

    fun reset() {
        lastDisplayEmitMs = null
        lastPulseEmitMs = null
    }
}
