package com.mc02.balance.viewmodel

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.LinkMode
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class RlSubSheet {
    NONE,
    TUNING,
    DIAGNOSTICS
}

enum class GuideCalTab {
    VERTICAL_0X14,
    IMU_0X03,
    PREVIEW_3D
}

/**
 * Pure 0-Hz navigation & modal visibility state.
 * Completely decoupled from 50 Hz 0x82 telemetry so incoming telemetry can NEVER drop clicks,
 * recompose navigation chrome, or reset open sub-sheets/guide tabs.
 */
data class NavUiState(
    val currentTab: Int = 0,
    val rlSubSheet: RlSubSheet = RlSubSheet.NONE,
    val virtualPadOpen: Boolean = false,
    val standupGuideOpen: Boolean = false,
    val guideStep: Int = 0, // 0=标定, 1=核验, 2=启动
    val guideCalTab: GuideCalTab = GuideCalTab.VERTICAL_0X14,
    val guideSupported: Boolean = false,
    val guidePeopleClear: Boolean = false,
    val guideTipProtected: Boolean = false,
    val launchDurationSec: Int = 8
) {
    val guideChecklistConfirmed: Boolean
        get() = guideSupported && guidePeopleClear && guideTipProtected
}

/**
 * Live torque & tilt limits decoded directly from MC02 0x18 ACK (switch or 0xFF read-only query).
 * Overrides compiled fallback constants automatically so firmware tuning never drifts out of sync.
 */
data class LiveProfileLimits(
    val profileIdx: Int,
    val standupModeId: Int,
    val hipCapNm: Float,
    val wheelCapNm: Float,
    val startTiltDeg: Float,
    val runTiltDeg: Float,
    val startMinUpZ: Float,
    val runMinUpZ: Float,
    val configVersion: Long
) {
    companion object {
        fun from0x18Ack(
            profileIdx: Int,
            standupModeId: Int,
            hipCNm: Int,
            wheelCNm: Int,
            packedTiltReserved: Long,
            configVersion: Long
        ): LiveProfileLimits {
            val startDeg = ((packedTiltReserved and 0xFFFFL) / 100.0).toFloat().coerceIn(0f, 90f)
            val runDeg = (((packedTiltReserved ushr 16) and 0xFFFFL) / 100.0).toFloat().coerceIn(0f, 90f)
            val startUpZ = cos(startDeg * PI / 180.0).toFloat().coerceIn(0f, 1f)
            val runUpZ = cos(runDeg * PI / 180.0).toFloat().coerceIn(0f, 1f)
            return LiveProfileLimits(
                profileIdx = profileIdx,
                standupModeId = standupModeId,
                hipCapNm = hipCNm / 100f,
                wheelCapNm = wheelCNm / 100f,
                startTiltDeg = startDeg,
                runTiltDeg = runDeg,
                startMinUpZ = startUpZ,
                runMinUpZ = runUpZ,
                configVersion = configVersion
            )
        }
    }
}

data class EffectiveProfileLimits(
    val hipCapNm: Float,
    val wheelCapNm: Float,
    val startTiltDeg: Float,
    val runTiltDeg: Float,
    val startMinUpZ: Float,
    val runMinUpZ: Float,
    val syncedFromFirmware: Boolean,
    val configVersion: Long?
)

fun resolveEffectiveProfileLimits(
    profile: GroundSafeProfile,
    live: LiveProfileLimits?
): EffectiveProfileLimits = if (live != null && live.profileIdx == profile.index) {
    EffectiveProfileLimits(
        hipCapNm = live.hipCapNm,
        wheelCapNm = live.wheelCapNm,
        startTiltDeg = live.startTiltDeg,
        runTiltDeg = live.runTiltDeg,
        startMinUpZ = live.startMinUpZ,
        runMinUpZ = live.runMinUpZ,
        syncedFromFirmware = true,
        configVersion = live.configVersion
    )
} else {
    EffectiveProfileLimits(
        hipCapNm = profile.hipCapNm,
        wheelCapNm = profile.wheelCapNm,
        startTiltDeg = profile.startTiltDeg,
        runTiltDeg = profile.runTiltDeg,
        startMinUpZ = profile.startMinUpZ,
        runMinUpZ = profile.runMinUpZ,
        syncedFromFirmware = false,
        configVersion = null
    )
}

/**
 * Live 0x1F per-hip compensation entry (query & disarmed edit with hard UI cap <= 3000 cNm).
 */
data class HipCompEntry(
    val hipIdx: Int,
    val kpScalePct: Int,
    val ffScalePct: Int,
    val coulombCNm: Int,
    val maxTauCNm: Int,
    val configVersion: Long? = null,
    val syncedFromFirmware: Boolean = false
) {
    fun formatSummary(): String =
        "kp=%d%% · ff=%d%% · coul=%.2fNm · max=%.2fNm".format(
            Locale.ROOT, kpScalePct, ffScalePct, coulombCNm / 100f, maxTauCNm / 100f
        )

    companion object {
        fun defaultFor(hipIdx: Int): HipCompEntry {
            val d = if (hipIdx == 2) BridgeProtocol.HIP_COMP_DEFAULT_RF else BridgeProtocol.HIP_COMP_DEFAULT_OTHER
            return HipCompEntry(
                hipIdx = hipIdx,
                kpScalePct = d[0],
                ffScalePct = d[1],
                coulombCNm = d[2],
                maxTauCNm = d[3],
                syncedFromFirmware = false
            )
        }
    }
}

/**
 * Runtime 0x1B Wheel / Rock-Damping tuning state synced with MC02.
 * Gracefully falls back when connected firmware returns DS5_ACK_ERR_UNSUPPORTED (5).
 */
data class WheelTuneConfigState(
    val supported: Boolean? = null,
    val wheelGainPct: Int = BridgeProtocol.WHEEL_TUNE_GAIN_DEFAULT,
    val dqwObsScalePct: Int = BridgeProtocol.WHEEL_TUNE_DQW_DEFAULT,
    val firAlphaPct: Int = BridgeProtocol.WHEEL_TUNE_FIR_DEFAULT,
    val pitchBiasCdeg: Int = BridgeProtocol.WHEEL_TUNE_PITCH_DEFAULT_CDEG,
    val modifiedFromDefault: Boolean = false,
    val configVersion: Long? = null,
    val statusMessage: String = "待同步 0x1B 轮控参数（v4.1 默认 gain=0% dqw=100% fir=100% bias=0.00°）"
)

/**
 * Runtime Stage-0 Auto-PreCrouch configuration state synced with MC02 [0x1A].
 * Gracefully falls back when older firmware returns DS5_ACK_ERR_UNSUPPORTED (5).
 */
data class PreCrouchConfigState(
    val supported: Boolean? = null,
    val enabledOverride: Boolean? = null,
    val rampMs: Int = BridgeProtocol.PRECROUCH_RAMP_MS_DEFAULT,
    val maxTauCNm: Int = BridgeProtocol.PRECROUCH_MAX_TAU_CNM_DEFAULT,
    val ffScalePct: Int = BridgeProtocol.PRECROUCH_FF_PCT_DEFAULT,
    val timeoutMs: Int = BridgeProtocol.PRECROUCH_TIMEOUT_MS_DEFAULT,
    val configVersion: Long? = null,
    val statusMessage: String = BridgeProtocol.PRECROUCH_UNSUPPORTED_FALLBACK
) {
    fun isEffectiveEnabled(profile: GroundSafeProfile): Boolean = when {
        !profile.stage0Enabled -> false
        supported == true && enabledOverride != null -> enabledOverride
        else -> true
    }
}

/**
 * 3-state Stage-0 live pose classification aligned with MC02 Run 1 / Run 18+ flat-floor limits:
 * - CROUCH_DIRECT_RL: fold [0.45, 0.84], swing [-0.12, +0.05], asym <= 0.08, within RL limits -> skips Stage-0.
 * - FLAT_STAGE0_READY: Stage-0 active and |q| < 1.30, pair_diff in (-1.28, +1.06), up_z >= 0.819 -> Stage-0 -> RL.
 * - OUT_OF_BOUNDS: violates hip, pair_diff, or tilt limits (exact axis reported).
 */
enum class Stage0PoseClass {
    WAITING,
    CROUCH_DIRECT_RL,
    FLAT_STAGE0_READY,
    OUT_OF_BOUNDS
}

data class Stage0PoseEvaluation(
    val poseClass: Stage0PoseClass,
    val stage0Active: Boolean,
    val badgeShort: String,
    val headline: String,
    val detail: String,
    val violations: List<String> = emptyList(),
    val maxAbsHipRad: Float? = null,
    val leftDiffRad: Float? = null,
    val rightDiffRad: Float? = null,
    val tiltDeg: Float? = null
)

/**
 * Coarse top-bar snapshot projected with distinctUntilChanged so SafetyTopBar
 * never recomposes at 50 Hz on routine attitude/joint deltas.
 */
data class SafetyTopBarUiState(
    val linkMode: LinkMode = LinkMode.DISCONNECTED,
    val linkConnected: Boolean = false,
    val isTelemetryStale: Boolean = false,
    val telemetryHz: Int = 0,
    val rlMode: Int = 0,
    val rlFault: Int = 0,
    val isArmed: Boolean = false,
    val activeStandupPhase: StandupPhase = StandupPhase.IDLE,
    val activeProfileCode: String = "P4",
    val ackBannerVisible: Boolean = false,
    val lastAckSuccess: Boolean = true,
    val lastAckTimestamp: String = "",
    val lastAckBanner: String = "",
    val heartbeatPulseTick: Int = 0,
    val ds5LowBattery: Boolean = false,
    val ds5BatteryRaw: Int = 0,
    val ds5BtDroppedAlert: Boolean = false
)

fun BalanceUiState.toTopBarUiState(heartbeatPulseTick: Int): SafetyTopBarUiState {
    val ds5Online = hasFreshTelemetry && (telemetry.isDs5Online || bridgeStatus.isBtConnected)
    val batRaw = if (hasFreshTelemetry) {
        BridgeProtocol.resolveEffectiveDs5BatteryRaw(telemetry, bridgeStatus)
    } else {
        0
    }
    return SafetyTopBarUiState(
        linkMode = linkMode,
        linkConnected = linkConnected,
        isTelemetryStale = isTelemetryStale,
        telemetryHz = telemetryHz,
        rlMode = telemetry.rlMode,
        rlFault = telemetry.rlFault,
        isArmed = telemetry.isArmed,
        activeStandupPhase = activeStandupPhase,
        activeProfileCode = selectedGroundProfile.code.uppercase(),
        ackBannerVisible = ackBannerVisible,
        lastAckSuccess = lastAckSuccess,
        lastAckTimestamp = lastAckTimestamp,
        lastAckBanner = lastAckBanner,
        heartbeatPulseTick = heartbeatPulseTick,
        ds5LowBattery = BridgeProtocol.isDs5LowBattery(ds5Online, batRaw),
        ds5BatteryRaw = batRaw,
        ds5BtDroppedAlert = ds5BtDroppedAlert
    )
}

/**
 * Pure, deduplicated mid-drive DS5 Bluetooth disconnect detector shared across 0x82 and 0x84 streams.
 * Fires once per 1 -> 0 transition while armed == true or rlMode == 2.
 */
class Ds5LinkDropDetector {
    var lastOnline: Boolean = false
        private set
    var alertActive: Boolean = false
        private set
    var lastBatteryRaw: Int = 0
        private set

    fun reset() {
        lastOnline = false
        alertActive = false
        lastBatteryRaw = 0
    }

    fun dismissAlert() {
        alertActive = false
    }

    fun observe(nowOnline: Boolean, batteryRaw: Int, isArmed: Boolean, rlMode: Int): Boolean {
        if (nowOnline) {
            lastOnline = true
            if (batteryRaw > 0) lastBatteryRaw = batteryRaw
            return false
        }
        if (lastOnline) {
            lastOnline = false
            if ((isArmed || rlMode == 2) && !alertActive) {
                alertActive = true
                return true
            }
        }
        return false
    }
}

/**
 * Deterministic ~8 Hz display throttle for broad UI screens.
 * Discrete safety/command/profile/ACK changes bypass throttling immediately.
 */
class DisplayThrottleGate(private val minIntervalMs: Long = 125L) {
    private var lastEmitMs: Long = Long.MIN_VALUE

    fun shouldEmit(nowMs: Long, force: Boolean): Boolean {
        if (force || lastEmitMs == Long.MIN_VALUE || nowMs < lastEmitMs || (nowMs - lastEmitMs) >= minIntervalMs) {
            lastEmitMs = nowMs
            return true
        }
        return false
    }

    fun reset() {
        lastEmitMs = Long.MIN_VALUE
    }
}

data class LaunchReadinessItem(
    val label: String,
    val passed: Boolean?,
    val detail: String
)

data class ProfileLaunchReadiness(
    val profile: GroundSafeProfile,
    val items: List<LaunchReadinessItem>,
    val canAttemptLaunch: Boolean,
    val summary: String,
    val tiltDeg: Float?,
    val poseEval: Stage0PoseEvaluation,
    val effectiveLimits: EffectiveProfileLimits,
    val historicalHipLimitCleared: Boolean = false,
    val historicalFaultClearedCode: Int? = null,
    val historicalFaultHint: String? = null
)

enum class TeleopArmAckAction {
    IGNORE,
    SUCCESS,
    RETRY_AFTER_DELAY,
    FAIL
}

/**
 * Pure state machine for the 1-tap 0x0B -> 0x0C(1) unlimited DS5 teleop entry sequence.
 * Retries 0x0C(1) ONCE after 350 ms if and only if the first 0x0C(1) fails with kStartFeedback (13)
 * caused by 0x0B invalidating StartWindow on pre-fix MC02 firmware (0 ms added latency otherwise).
 */
data class TeleopEnterTxnState(
    val limitsSeq: Int?,
    val armSeq: Int?,
    val retryUsed: Boolean = false,
    val generation: Long
) {
    fun evaluateArmAck(ack: AckFrame, currentGeneration: Long): TeleopArmAckAction {
        if (ack.cmdId != BridgeProtocol.ACT_ARM_TELEOP) return TeleopArmAckAction.IGNORE
        if (armSeq == null || ack.seq != armSeq || generation != currentGeneration) return TeleopArmAckAction.IGNORE
        if (ack.isOk && (ack.resultI16.isEmpty() || ack.resultI16[0] == 1)) {
            return TeleopArmAckAction.SUCCESS
        }
        if (!retryUsed && BridgeProtocol.isTeleopStartFeedbackRetryable(ack)) {
            return TeleopArmAckAction.RETRY_AFTER_DELAY
        }
        return TeleopArmAckAction.FAIL
    }
}

data class TeleopOneTapReadiness(
    val canEnterTeleop: Boolean,
    val isArmed: Boolean,
    val isHwEnabled: Boolean,
    val rlMode: Int,
    val ds5Online: Boolean,
    val liveBanner: String?,
    val ds5Prompt: String?,
    val historicalFaultHint: String?,
    val blockingReason: String?,
    val launchReadiness: ProfileLaunchReadiness,
    val ds5LowBatteryPrompt: String? = null
)

/**
 * Evaluates 1-tap entry into unlimited DS5 teleop mode [0x0B -> 0x0C(1)]:
 * - Requires connected & fresh 0x82, motor_online_mask == 0x3F, up_z >= start_min_up_z,
 *   valid hip pose (no unrecovered 9:1 jump-turn wrap), stationary gyro (||gyro|| <= 0.40 rad/s),
 *   and disarmed mode==0 with rl_fault in {0, 5 (JointLimit), 7 (StandupTimeout)}.
 * - Non-blocking warning "请打开 DS5 手柄" whenever ds5_online == 0 while disarmed.
 * - Live Single-Tap L1 Toggle + Circle E-Stop banner whenever armed == 1.
 */
fun evaluateTeleopOneTapReadiness(
    profile: GroundSafeProfile,
    linkConnected: Boolean,
    fresh: Boolean,
    t: TelemetryFrame,
    bridgeBtConnected: Boolean = false,
    stage0EnabledOverride: Boolean? = null,
    liveLimits: LiveProfileLimits? = null,
    wrapDetection: HipWrapDetection? = null,
    bridgeBatteryRaw: Int = 0
): TeleopOneTapReadiness {
    val launch = evaluateProfileLaunchReadiness(
        profile = profile,
        linkConnected = linkConnected,
        fresh = fresh,
        t = t,
        stage0EnabledOverride = stage0EnabledOverride,
        liveLimits = liveLimits
    )
    val online = linkConnected && fresh
    val armed = online && t.isArmed
    val hwEnabled = online && t.isHwEnabled
    val ds5Online = online && (t.isDs5Online || bridgeBtConnected)
    val effBatRaw = when {
        bridgeBtConnected && bridgeBatteryRaw > 0 -> bridgeBatteryRaw
        t.isDs5Online && t.ds5Battery > 0 -> t.ds5Battery
        else -> 0
    }
    val ds5LowBatteryPrompt = if (online && BridgeProtocol.isDs5LowBattery(ds5Online, effBatRaw)) {
        BridgeProtocol.formatDs5LowBatteryArmHint(effBatRaw)
    } else {
        null
    }
    val liveBanner = when {
        !armed -> null
        hwEnabled -> BridgeProtocol.TELEOP_ACTIVE_BANNER
        else -> BridgeProtocol.TELEOP_STANDBY_BANNER
    }
    val ds5Prompt = if (online && !armed && !ds5Online) BridgeProtocol.TELEOP_DS5_OFFLINE_HINT else null
    val hasWrap = wrapDetection != null
    val canEnter = launch.canAttemptLaunch && !hasWrap
    val blockingReason = when {
        armed -> null
        !online -> "等待 Pico 2 W 无线连接与新鲜 0x82 遥测"
        hasWrap -> "检测到上电单髋跳圈，请先点击下方「一键修正跳圈 [0x02→0x07]」"
        !launch.canAttemptLaunch -> launch.summary
        else -> null
    }
    return TeleopOneTapReadiness(
        canEnterTeleop = canEnter,
        isArmed = armed,
        isHwEnabled = hwEnabled,
        rlMode = if (online) t.rlMode else 0,
        ds5Online = ds5Online,
        liveBanner = liveBanner,
        ds5Prompt = ds5Prompt,
        historicalFaultHint = launch.historicalFaultHint,
        blockingReason = blockingReason,
        launchReadiness = launch,
        ds5LowBatteryPrompt = ds5LowBatteryPrompt
    )
}

/**
 * Single hip adjustment computed by [detectHipPowerCycleWrap] for Xiaomi 9:1 single-turn (+/-2*pi/9)
 * power-cycle wrap recovery via 0x02 (read offsets) -> 0x07 (write offsets + Sector 7 Flash).
 */
data class HipWrapFix(
    val hipIdx: Int,
    val hipName: String,
    val removeTurnsM: Int,
    val deltaQTurns: Int,
    val currentQRad: Float,
    val correctedQRad: Float,
    val mirrorHipName: String,
    val mirrorQRad: Float,
    val deltaOffsetMrad: Int,
    val estimatedOldOffsetMrad: Int,
    val estimatedNewOffsetMrad: Int
) {
    val turnLabel: String
        get() = "%+d 圈".format(Locale.ROOT, deltaQTurns)
}

data class HipWrapDetection(
    val fixes: List<HipWrapFix>,
    val correctedQ: List<Float>,
    val correctedDiffL: Float,
    val correctedDiffR: Float,
    val summaryText: String,
    val detailText: String
)

data class ManualHipTurnPreview(
    val hipIdx: Int,
    val hipName: String,
    val deltaQTurns: Int,
    val removeTurnsM: Int,
    val currentQRad: Float,
    val correctedQRad: Float,
    val currentDiffRad: Float,
    val correctedDiffRad: Float,
    val deltaOffsetMrad: Int,
    val estimatedOldOffsetMrad: Int,
    val estimatedNewOffsetMrad: Int,
    val offsetInBounds: Boolean,
    val withinFlatLimits: Boolean
)

private val HIP_SHORT_NAMES = arrayOf("LF", "LR", "RF", "RR")

/**
 * Estimates current 4 hip zero offsets in mrad from known 0x02/0x07/0x14 offsets or live 0x82
 * q[k] = HIP_SIGNS[k] * (p_raw[k] - offset[k]) => offset[k] = p_raw[k] - HIP_SIGNS[k] * q[k].
 */
fun estimateHipOffsetsMrad(
    qHipRad: FloatArray,
    pHipRawRad: FloatArray,
    knownOffsetsMrad: List<Int>? = null
): IntArray {
    if (knownOffsetsMrad != null && knownOffsetsMrad.size == 4) {
        return IntArray(4) { knownOffsetsMrad[it] }
    }
    return IntArray(4) { i ->
        val q = qHipRad.getOrElse(i) { 0f }
        val raw = pHipRawRad.getOrElse(i) { 0f }
        if (q.isFinite() && raw.isFinite()) {
            ((raw.toDouble() - BridgeProtocol.HIP_SIGNS[i].toDouble() * q.toDouble()) * 1000.0).roundToInt()
        } else {
            0
        }
    }
}

/**
 * Automatic Xiaomi 9:1 single-turn (+/-2*pi/9 = +/-0.698132 rad = +/-40.0 deg) power-cycle wrap detector.
 *
 * Preconditions (strict):
 * - Connected & fresh 0x82 telemetry, disarmed (armed=0, hw=0, deadman=0, rlMode=0)
 * - All 6 motors online ((motorOnlineMask & 0x3F) == 0x3F, hips & wheels online)
 * - Stationary (||gyro|| < 0.15 rad/s), finite q_hip / p_raw / gyro
 *
 * Trigger:
 * - At least 1 hip violates flat-floor Stage-0 limits (|q| >= 1.30 or pair_diff outside (-1.28, +1.06))
 *   OR large L/R single-hip asymmetry (|q_L - q_R| > 0.50 rad) while mirror hip is valid.
 *
 * Search (prefers single-hip first; falls back to 2-hip on distinct mirror pairs only if no single-hip fits):
 * - Integer turns m in {-1, +1, -2, +2} so q'[k] = q[k] - m * (2*pi/9):
 *   1) All 4 hips strictly inside |q'| < 1.25 rad and pair_diff' in (-1.24, +1.02) rad;
 *   2) Each corrected hip matches its opposite-leg mirror within |q'[k] - q'[mirror(k)]| <= 0.25 rad;
 *   3) Resulting zero_offset stays within [-12500, +12500] mrad.
 */
fun detectHipPowerCycleWrap(
    linkConnected: Boolean,
    fresh: Boolean,
    t: TelemetryFrame,
    knownOffsetsMrad: List<Int>? = null
): HipWrapDetection? {
    if (!linkConnected || !fresh) return null
    if (t.isArmed || t.isHwEnabled || t.isDs5Deadman || t.rlMode != 0) return null
    if ((t.motorOnlineMask and 0x3F) != 0x3F || !t.areHipsOnline || !t.areWheelsOnline) return null
    if (t.qHipRad.size != 4 || t.pHipRawRad.size != 4 || t.gyroRadS.size != 3) return null
    if (!t.qHipRad.all { it.isFinite() } || !t.pHipRawRad.all { it.isFinite() } || !t.gyroRadS.all { it.isFinite() }) {
        return null
    }

    val gyroNorm = sqrt(
        t.gyroRadS[0].toDouble() * t.gyroRadS[0].toDouble() +
            t.gyroRadS[1].toDouble() * t.gyroRadS[1].toDouble() +
            t.gyroRadS[2].toDouble() * t.gyroRadS[2].toDouble()
    )
    if (gyroNorm >= 0.15) return null

    val q = t.qHipRad
    val diffL = q[0] - q[1]
    val diffR = q[2] - q[3]
    val leftDiffBad = diffL <= BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MIN_RAD ||
        diffL >= BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MAX_RAD
    val rightDiffBad = diffR <= BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MIN_RAD ||
        diffR >= BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MAX_RAD
    val anyLimitBad = q.any { abs(it) >= BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD } || leftDiffBad || rightDiffBad
    val frontAsym = abs(q[0] - q[2]) > 0.50f
    val rearAsym = abs(q[1] - q[3]) > 0.50f
    if (!anyLimitBad && !frontAsym && !rearAsym) return null

    val baseOffsets = estimateHipOffsetsMrad(q, t.pHipRawRad, knownOffsetsMrad)
    val turnStep = BridgeProtocol.ONE_ROTOR_TURN_RAD
    val turnsToTry = intArrayOf(-1, 1, -2, 2)

    fun isHipOffending(k: Int): Boolean {
        val mirror = k xor 2
        val legDiffBad = if (k < 2) leftDiffBad else rightDiffBad
        return abs(q[k]) >= BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD ||
            legDiffBad ||
            abs(q[k] - q[mirror]) > 0.50f
    }

    fun buildDetection(fixes: List<HipWrapFix>, qPrime: FloatArray): HipWrapDetection {
        val dL = qPrime[0] - qPrime[1]
        val dR = qPrime[2] - qPrime[3]
        val fixDesc = fixes.joinToString(" · ") { f ->
            "%s %+.3f -> %+.3f rad (%s)".format(
                Locale.ROOT, f.hipName, f.currentQRad, f.correctedQRad, f.turnLabel
            )
        }
        val titlePrefix = if (fixes.size == 1) {
            "检测到上电单髋跳圈（未动车 9:1 编码器 ±40° 边界跳变）"
        } else {
            "检测到上电多髋跳圈（未动车 9:1 编码器 ±40° 边界跳变）"
        }
        val offsetDesc = fixes.joinToString(" · ") { f ->
            "%s 零偏 %+d mrad (%d -> %d)".format(
                Locale.ROOT, f.hipName, f.deltaOffsetMrad, f.estimatedOldOffsetMrad, f.estimatedNewOffsetMrad
            )
        }
        return HipWrapDetection(
            fixes = fixes,
            correctedQ = qPrime.toList(),
            correctedDiffL = dL,
            correctedDiffR = dR,
            summaryText = "$titlePrefix: $fixDesc",
            detailText = "$offsetDesc · 修正后髋差 L%+.2f / R%+.2f rad".format(Locale.ROOT, dL, dR)
        )
    }

    // Pass 1 (strictly preferred): single-hip wrap with valid opposite-leg mirror
    var bestSingle: Pair<Pair<Int, Float>, HipWrapDetection>? = null
    for (k in 0..3) {
        if (!isHipOffending(k)) continue
        val mirror = k xor 2
        if (abs(q[mirror]) >= BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD) continue
        for (m in turnsToTry) {
            val deltaOff = BridgeProtocol.hipWrapDeltaOffsetMrad(k, m)
            val newOff = baseOffsets[k] + deltaOff
            if (newOff !in BridgeProtocol.HIP_ZERO_OFFSET_MIN_MRAD..BridgeProtocol.HIP_ZERO_OFFSET_MAX_MRAD) continue

            val qPrime = q.copyOf()
            qPrime[k] = q[k] - m * turnStep
            if (!qPrime.all { abs(it) < 1.25f }) continue
            val dL = qPrime[0] - qPrime[1]
            val dR = qPrime[2] - qPrime[3]
            if (dL <= -1.24f || dL >= 1.02f || dR <= -1.24f || dR >= 1.02f) continue

            val mirrorErr = abs(qPrime[k] - qPrime[mirror])
            if (mirrorErr > 0.25f) continue

            val fix = HipWrapFix(
                hipIdx = k,
                hipName = HIP_SHORT_NAMES[k],
                removeTurnsM = m,
                deltaQTurns = -m,
                currentQRad = q[k],
                correctedQRad = qPrime[k],
                mirrorHipName = HIP_SHORT_NAMES[mirror],
                mirrorQRad = qPrime[mirror],
                deltaOffsetMrad = deltaOff,
                estimatedOldOffsetMrad = baseOffsets[k],
                estimatedNewOffsetMrad = newOff
            )
            val score = abs(m) to mirrorErr
            val prev = bestSingle
            if (prev == null || score.first < prev.first.first ||
                (score.first == prev.first.first && score.second < prev.first.second)
            ) {
                bestSingle = score to buildDetection(listOf(fix), qPrime)
            }
        }
    }
    if (bestSingle != null) return bestSingle.second

    // Pass 2 (only if single-hip cannot resolve): 2-hip wrap on distinct mirror pairs ({0|2} and {1|3})
    var bestDouble: Pair<Pair<Int, Float>, HipWrapDetection>? = null
    val frontCandidates = intArrayOf(0, 2)
    val rearCandidates = intArrayOf(1, 3)
    for (k1 in frontCandidates) {
        val m1Mirror = k1 xor 2
        if (abs(q[m1Mirror]) >= BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD) continue
        for (k2 in rearCandidates) {
            val m2Mirror = k2 xor 2
            if (abs(q[m2Mirror]) >= BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD) continue
            if (!isHipOffending(k1) && !isHipOffending(k2)) continue
            for (m1 in turnsToTry) {
                val dOff1 = BridgeProtocol.hipWrapDeltaOffsetMrad(k1, m1)
                val newOff1 = baseOffsets[k1] + dOff1
                if (newOff1 !in BridgeProtocol.HIP_ZERO_OFFSET_MIN_MRAD..BridgeProtocol.HIP_ZERO_OFFSET_MAX_MRAD) continue
                for (m2 in turnsToTry) {
                    val dOff2 = BridgeProtocol.hipWrapDeltaOffsetMrad(k2, m2)
                    val newOff2 = baseOffsets[k2] + dOff2
                    if (newOff2 !in BridgeProtocol.HIP_ZERO_OFFSET_MIN_MRAD..BridgeProtocol.HIP_ZERO_OFFSET_MAX_MRAD) continue

                    val qPrime = q.copyOf()
                    qPrime[k1] = q[k1] - m1 * turnStep
                    qPrime[k2] = q[k2] - m2 * turnStep
                    if (!qPrime.all { abs(it) < 1.25f }) continue
                    val dL = qPrime[0] - qPrime[1]
                    val dR = qPrime[2] - qPrime[3]
                    if (dL <= -1.24f || dL >= 1.02f || dR <= -1.24f || dR >= 1.02f) continue

                    val err1 = abs(qPrime[k1] - qPrime[m1Mirror])
                    val err2 = abs(qPrime[k2] - qPrime[m2Mirror])
                    if (err1 > 0.25f || err2 > 0.25f) continue

                    val fixes = listOf(
                        HipWrapFix(
                            hipIdx = k1, hipName = HIP_SHORT_NAMES[k1],
                            removeTurnsM = m1, deltaQTurns = -m1,
                            currentQRad = q[k1], correctedQRad = qPrime[k1],
                            mirrorHipName = HIP_SHORT_NAMES[m1Mirror], mirrorQRad = qPrime[m1Mirror],
                            deltaOffsetMrad = dOff1, estimatedOldOffsetMrad = baseOffsets[k1],
                            estimatedNewOffsetMrad = newOff1
                        ),
                        HipWrapFix(
                            hipIdx = k2, hipName = HIP_SHORT_NAMES[k2],
                            removeTurnsM = m2, deltaQTurns = -m2,
                            currentQRad = q[k2], correctedQRad = qPrime[k2],
                            mirrorHipName = HIP_SHORT_NAMES[m2Mirror], mirrorQRad = qPrime[m2Mirror],
                            deltaOffsetMrad = dOff2, estimatedOldOffsetMrad = baseOffsets[k2],
                            estimatedNewOffsetMrad = newOff2
                        )
                    )
                    val score = (abs(m1) + abs(m2)) to (err1 + err2)
                    val prev = bestDouble
                    if (prev == null || score.first < prev.first.first ||
                        (score.first == prev.first.first && score.second < prev.first.second)
                    ) {
                        bestDouble = score to buildDetection(fixes, qPrime)
                    }
                }
            }
        }
    }
    return bestDouble?.second
}

/**
 * Live preview helper for the disarmed manual "-1 圈 (-40°)" / "+1 圈 (+40°)" single-hip tool.
 * [deltaQTurns] = -1 shifts q[hipIdx] by -2*pi/9 (-0.698 rad); +1 shifts q[hipIdx] by +2*pi/9 (+0.698 rad).
 */
fun previewManualHipTurnAdjust(
    qHipRad: FloatArray,
    pHipRawRad: FloatArray,
    knownOffsetsMrad: List<Int>?,
    hipIdx: Int,
    deltaQTurns: Int
): ManualHipTurnPreview {
    require(hipIdx in 0..3) { "Hip index must be 0..3" }
    val removeTurnsM = -deltaQTurns
    val baseOffsets = estimateHipOffsetsMrad(qHipRad, pHipRawRad, knownOffsetsMrad)
    val deltaOff = BridgeProtocol.hipWrapDeltaOffsetMrad(hipIdx, removeTurnsM)
    val oldOff = baseOffsets[hipIdx]
    val newOff = oldOff + deltaOff
    val qCur = qHipRad.getOrElse(hipIdx) { 0f }
    val qPrime = FloatArray(4) { i ->
        val base = qHipRad.getOrElse(i) { 0f }
        if (i == hipIdx) base + deltaQTurns * BridgeProtocol.ONE_ROTOR_TURN_RAD else base
    }
    val curDiff = if (hipIdx < 2) qHipRad.getOrElse(0) { 0f } - qHipRad.getOrElse(1) { 0f }
    else qHipRad.getOrElse(2) { 0f } - qHipRad.getOrElse(3) { 0f }
    val nextDiff = if (hipIdx < 2) qPrime[0] - qPrime[1] else qPrime[2] - qPrime[3]
    val dL = qPrime[0] - qPrime[1]
    val dR = qPrime[2] - qPrime[3]
    val flatOk = qPrime.all { it.isFinite() && abs(it) < BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD } &&
        dL > BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MIN_RAD &&
        dL < BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MAX_RAD &&
        dR > BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MIN_RAD &&
        dR < BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MAX_RAD
    return ManualHipTurnPreview(
        hipIdx = hipIdx,
        hipName = HIP_SHORT_NAMES[hipIdx],
        deltaQTurns = deltaQTurns,
        removeTurnsM = removeTurnsM,
        currentQRad = qCur,
        correctedQRad = qPrime[hipIdx],
        currentDiffRad = curDiff,
        correctedDiffRad = nextDiff,
        deltaOffsetMrad = deltaOff,
        estimatedOldOffsetMrad = oldOff,
        estimatedNewOffsetMrad = newOff,
        offsetInBounds = newOff in BridgeProtocol.HIP_ZERO_OFFSET_MIN_MRAD..BridgeProtocol.HIP_ZERO_OFFSET_MAX_MRAD,
        withinFlatLimits = flatOk
    )
}

fun classifyStage0Pose(
    profile: GroundSafeProfile,
    linkConnected: Boolean,
    fresh: Boolean,
    t: TelemetryFrame,
    stage0EnabledOverride: Boolean? = null,
    liveLimits: LiveProfileLimits? = null
): Stage0PoseEvaluation {
    val eff = resolveEffectiveProfileLimits(profile, liveLimits)
    val stage0Active = profile.stage0Enabled && (stage0EnabledOverride != false)
    val online = linkConnected && fresh
    val hipsFinite = t.qHipRad.size == 4 && t.qHipRad.all { it.isFinite() }
    val upZ = t.upInBody.getOrElse(2) { Float.NaN }
    val tiltValid = t.attitudeValid && t.isImuOnline && upZ.isFinite()
    val tiltDeg = if (online && tiltValid) {
        Math.toDegrees(acos(upZ.coerceIn(-1f, 1f).toDouble())).toFloat()
    } else {
        null
    }

    if (!online || !t.areHipsOnline || !hipsFinite || !tiltValid || tiltDeg == null) {
        return Stage0PoseEvaluation(
            poseClass = Stage0PoseClass.WAITING,
            stage0Active = stage0Active,
            badgeShort = if (stage0Active) "Stage-0待连" else "直起待连",
            headline = "等待实车四髋与 IMU 遥测",
            detail = if (stage0Active) {
                "平地自动进蹲门限：|q|<1.30 rad · 髋差 (-1.28,+1.06) · 倾角 ≤35°"
            } else {
                "严格蹲姿门限：|q|<0.80 rad · 髋差 (-1.16,+1.06) · 倾角 ≤%.0f°".format(
                    Locale.ROOT, eff.startTiltDeg
                )
            }
        )
    }

    val q = t.qHipRad
    val diffL = q[0] - q[1]
    val diffR = q[2] - q[3]
    val maxAbsHip = q.maxOf { abs(it) }
    val swingL = (q[0] + q[1]) * 0.5f - 0.100f
    val swingR = (q[2] + q[3]) * 0.5f - 0.100f
    val foldL = 0.325f - diffL * 0.5f
    val foldR = 0.325f - diffR * 0.5f
    val asym = max(abs(q[0] - q[2]), abs(q[1] - q[3]))

    val strictHipOk = q.all { abs(it) < BridgeProtocol.RL_STRICT_MAX_ABS_HIP_RAD }
    val strictDiffOk = diffL > BridgeProtocol.RL_STRICT_PAIR_DIFF_MIN_RAD &&
        diffL < BridgeProtocol.RL_STRICT_PAIR_DIFF_MAX_RAD &&
        diffR > BridgeProtocol.RL_STRICT_PAIR_DIFF_MIN_RAD &&
        diffR < BridgeProtocol.RL_STRICT_PAIR_DIFF_MAX_RAD
    val crouchFoldOk = foldL in 0.45f..0.84f && foldR in 0.45f..0.84f
    val crouchSwingOk = swingL in -0.12f..0.05f && swingR in -0.12f..0.05f
    val crouchAsymOk = asym <= 0.08f
    val crouchTiltOk = upZ >= eff.startMinUpZ

    // State 1: Already at symmetric launch crouch -> skips Stage-0 directly into RL
    if (strictHipOk && strictDiffOk && crouchFoldOk && crouchSwingOk && crouchAsymOk && crouchTiltOk) {
        return Stage0PoseEvaluation(
            poseClass = Stage0PoseClass.CROUCH_DIRECT_RL,
            stage0Active = stage0Active,
            badgeShort = "已蹲姿直起",
            headline = "已满足蹲姿（将跳过 Stage-0 直起）",
            detail = "fold L%.2f/R%.2f · swing %+.2f/%+.2f · asym %.3f · 倾角 %.1f°".format(
                Locale.ROOT, foldL, foldR, swingL, swingR, asym, tiltDeg
            ),
            maxAbsHipRad = maxAbsHip,
            leftDiffRad = diffL,
            rightDiffRad = diffR,
            tiltDeg = tiltDeg
        )
    }

    // Active entry limits depend on whether Stage-0 Auto-PreCrouch is active
    val hipLimit = if (stage0Active) {
        BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD
    } else {
        BridgeProtocol.RL_STRICT_MAX_ABS_HIP_RAD
    }
    val diffMin = if (stage0Active) {
        BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MIN_RAD
    } else {
        BridgeProtocol.RL_STRICT_PAIR_DIFF_MIN_RAD
    }
    val diffMax = if (stage0Active) {
        BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MAX_RAD
    } else {
        BridgeProtocol.RL_STRICT_PAIR_DIFF_MAX_RAD
    }
    val minUpZ = if (stage0Active) BridgeProtocol.STAGE0_ENTRY_MIN_UP_Z else eff.startMinUpZ
    val maxTiltDeg = if (stage0Active) BridgeProtocol.STAGE0_ENTRY_MAX_TILT_DEG else eff.startTiltDeg

    val violations = buildList {
        val axisNames = arrayOf("LF", "LR", "RF", "RR")
        for (i in 0..3) {
            if (abs(q[i]) >= hipLimit) {
                add("%s %+.2f (≥%.2f)".format(Locale.ROOT, axisNames[i], q[i], hipLimit))
            }
        }
        if (diffL <= diffMin || diffL >= diffMax) {
            add("左髋差 %+.2f (须%.2f..%+.2f)".format(Locale.ROOT, diffL, diffMin, diffMax))
        }
        if (diffR <= diffMin || diffR >= diffMax) {
            add("右髋差 %+.2f (须%.2f..%+.2f)".format(Locale.ROOT, diffR, diffMin, diffMax))
        }
        if (upZ < minUpZ) {
            add("倾角 %.1f° (>%.0f° / up_z=%.3f)".format(Locale.ROOT, tiltDeg, maxTiltDeg, upZ))
        }
    }

    // State 2: Flat-floor Stage-0 auto-precrouch ready (no manual fold or rear prop required)
    if (stage0Active && violations.isEmpty()) {
        return Stage0PoseEvaluation(
            poseClass = Stage0PoseClass.FLAT_STAGE0_READY,
            stage0Active = true,
            badgeShort = "平地Stage-0",
            headline = "平地自动进蹲姿就绪（Stage-0 -> RL）",
            detail = "免垫尾直起 · 最大 |q|=%.2f (<1.30) · 髋差 L%+.2f/R%+.2f · 倾角 %.1f°".format(
                Locale.ROOT, maxAbsHip, diffL, diffR, tiltDeg
            ),
            maxAbsHipRad = maxAbsHip,
            leftDiffRad = diffL,
            rightDiffRad = diffR,
            tiltDeg = tiltDeg
        )
    }

    // P1 or Stage-0 OFF: if within strict limits (even outside Stage-0 crouch window), P1 probe is allowed
    if (!stage0Active && violations.isEmpty()) {
        return Stage0PoseEvaluation(
            poseClass = Stage0PoseClass.CROUCH_DIRECT_RL,
            stage0Active = false,
            badgeShort = "${profile.code.uppercase()}就绪",
            headline = if (profile == GroundSafeProfile.P1_PROBE6) {
                "P1 弱力通信探测就绪（无 Stage-0）"
            } else {
                "Stage-0 已关闭 · 满足严格限位（手动蹲姿直起）"
            },
            detail = "最大 |q|=%.2f (<0.80) · 髋差 L%+.2f/R%+.2f · 倾角 %.1f° (≤%.0f°)".format(
                Locale.ROOT, maxAbsHip, diffL, diffR, tiltDeg, maxTiltDeg
            ),
            maxAbsHipRad = maxAbsHip,
            leftDiffRad = diffL,
            rightDiffRad = diffR,
            tiltDeg = tiltDeg
        )
    }

    // State 3: Out of bounds — report exact violating axes / tilt margin
    return Stage0PoseEvaluation(
        poseClass = Stage0PoseClass.OUT_OF_BOUNDS,
        stage0Active = stage0Active,
        badgeShort = "超限拦截",
        headline = "超限拦截",
        detail = violations.joinToString(" · "),
        violations = violations,
        maxAbsHipRad = maxAbsHip,
        leftDiffRad = diffL,
        rightDiffRad = diffR,
        tiltDeg = tiltDeg
    )
}

/**
 * Wave 2 / Run 18+ profile-aware live launch readiness evaluator:
 * - Consumes live 0x18 ACK tilt/torque caps whenever synced from MC02 (zero-rebuild firmware adaptation).
 * - Stage-0 active (P0/P2/P3/P4/P5, unless disabled via 0x1A):
 *   |q_hip| < 1.30 rad, pair_diff in (-1.28, +1.06) rad, up_z >= 0.819 (<= 35 deg).
 * - P1 probe6 or Stage-0 disabled via 0x1A:
 *   Strict |q_hip| < 0.80 rad, pair_diff in (-1.16, +1.06) rad, up_z >= effectiveLimits.startMinUpZ.
 */
fun evaluateProfileLaunchReadiness(
    profile: GroundSafeProfile,
    linkConnected: Boolean,
    fresh: Boolean,
    t: TelemetryFrame,
    stage0EnabledOverride: Boolean? = null,
    liveLimits: LiveProfileLimits? = null
): ProfileLaunchReadiness {
    val eff = resolveEffectiveProfileLimits(profile, liveLimits)
    val stage0Active = profile.stage0Enabled && (stage0EnabledOverride != false)
    val online = linkConnected && fresh
    val upZ = t.upInBody.getOrElse(2) { Float.NaN }
    val tiltDeg = if (online && t.attitudeValid && upZ.isFinite()) {
        Math.toDegrees(acos(upZ.coerceIn(-1f, 1f).toDouble())).toFloat()
    } else {
        null
    }
    val poseEval = classifyStage0Pose(
        profile = profile,
        linkConnected = linkConnected,
        fresh = fresh,
        t = t,
        stage0EnabledOverride = stage0EnabledOverride,
        liveLimits = liveLimits
    )

    val linkItem = LaunchReadinessItem(
        label = "链路与 0x82 遥测",
        passed = online,
        detail = if (online) "实时连接正常" else "等待 Pico 2 W Wi-Fi / BLE 连接与新鲜 0x82"
    )
    val nodesOk = t.attitudeValid && t.isImuOnline && t.areHipsOnline && t.areWheelsOnline
    val allSixMotorsOnline = (t.motorOnlineMask and 0x3F) == 0x3F
    val gyroFinite = t.gyroRadS.size == 3 && t.gyroRadS.all { it.isFinite() }
    val gyroNorm = if (gyroFinite) {
        sqrt(
            t.gyroRadS[0].toDouble() * t.gyroRadS[0].toDouble() +
                t.gyroRadS[1].toDouble() * t.gyroRadS[1].toDouble() +
                t.gyroRadS[2].toDouble() * t.gyroRadS[2].toDouble()
        )
    } else {
        Double.NaN
    }
    val gyroStationary = gyroFinite && gyroNorm <= 0.40
    val nodesItem = LaunchReadinessItem(
        label = "核心节点在线",
        passed = if (!online) null else (nodesOk && allSixMotorsOnline),
        detail = if (!online) "等待遥测" else buildList {
            if (!t.isImuOnline || !t.attitudeValid) add("IMU 离线")
            if (!t.areHipsOnline || (t.motorOnlineMask and 0x0F) != 0x0F) add("四髋未全在线")
            if (!t.areWheelsOnline || (t.motorOnlineMask and 0x30) != 0x30) add("双轮未全在线")
        }.ifEmpty { listOf("IMU + 四髋 + 双轮 7/7 在线 (mask=0x3F)") }.joinToString(" · ")
    )

    val hipLimit = if (stage0Active) {
        BridgeProtocol.STAGE0_ENTRY_MAX_ABS_HIP_RAD
    } else {
        BridgeProtocol.RL_STRICT_MAX_ABS_HIP_RAD
    }
    val diffMin = if (stage0Active) {
        BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MIN_RAD
    } else {
        BridgeProtocol.RL_STRICT_PAIR_DIFF_MIN_RAD
    }
    val diffMax = if (stage0Active) {
        BridgeProtocol.STAGE0_ENTRY_PAIR_DIFF_MAX_RAD
    } else {
        BridgeProtocol.RL_STRICT_PAIR_DIFF_MAX_RAD
    }

    val hipsFinite = t.qHipRad.size == 4 && t.qHipRad.all { it.isFinite() }
    val hardAngleOk = hipsFinite && t.qHipRad.all { abs(it) < hipLimit }
    val diffL = if (hipsFinite) t.qHipRad[0] - t.qHipRad[1] else Float.NaN
    val diffR = if (hipsFinite) t.qHipRad[2] - t.qHipRad[3] else Float.NaN
    val pairDiffOk = hipsFinite && diffL > diffMin && diffL < diffMax && diffR > diffMin && diffR < diffMax
    val maxAbsHip = if (hipsFinite) t.qHipRad.maxOf { abs(it) } else Float.NaN
    val hardLimitItem = LaunchReadinessItem(
        label = if (stage0Active) "Stage-0 平地髋角入口" else "四髋严格硬限位",
        passed = if (!online || !t.areHipsOnline) null else (hardAngleOk && pairDiffOk),
        detail = if (!online || !t.areHipsOnline) {
            "等待四髋反馈（|q|<%.2f rad，前后差 %.2f..%+.2f）".format(Locale.ROOT, hipLimit, diffMin, diffMax)
        } else if (hardAngleOk && pairDiffOk) {
            if (stage0Active) {
                "最大 |q|=%.2f (<1.30) · 髋差 L%+.2f/R%+.2f（平地/垂直姿免垫尾直起）".format(
                    Locale.ROOT, maxAbsHip, diffL, diffR
                )
            } else {
                "最大 |q|=%.2f (<0.80) · 髋差 L%+.2f/R%+.2f（严格限位通过）".format(
                    Locale.ROOT, maxAbsHip, diffL, diffR
                )
            }
        } else {
            val badAxes = buildList {
                val names = arrayOf("LF", "LR", "RF", "RR")
                for (i in 0..3) {
                    if (abs(t.qHipRad[i]) >= hipLimit) add("%s %+.2f".format(Locale.ROOT, names[i], t.qHipRad[i]))
                }
                if (diffL <= diffMin || diffL >= diffMax) add("左差 %+.2f".format(Locale.ROOT, diffL))
                if (diffR <= diffMin || diffR >= diffMax) add("右差 %+.2f".format(Locale.ROOT, diffR))
            }
            "超限：%s（须 |q|<%.2f 且差角 %.2f..%+.2f）".format(
                Locale.ROOT, badAxes.joinToString(" · "), hipLimit, diffMin, diffMax
            )
        }
    )

    val minUpZ = if (stage0Active) BridgeProtocol.STAGE0_ENTRY_MIN_UP_Z else eff.startMinUpZ
    val maxTilt = if (stage0Active) BridgeProtocol.STAGE0_ENTRY_MAX_TILT_DEG else eff.startTiltDeg
    val syncSuffix = if (eff.syncedFromFirmware) " [车端实时]" else ""
    val tiltOk = online && t.attitudeValid && upZ.isFinite() && upZ >= minUpZ
    val tiltDetail = if (!online || !t.attitudeValid || tiltDeg == null) {
        if (stage0Active) {
            "等待 IMU（Stage-0 入口 ≤%.0f° / up_z≥%.3f，交接/运行 ≤%.0f°/%.0f°%s）".format(
                Locale.ROOT, maxTilt, minUpZ, eff.startTiltDeg, eff.runTiltDeg, syncSuffix
            )
        } else {
            "等待 IMU（无 Stage-0，须 ≤%.0f° / up_z≥%.3f%s）".format(Locale.ROOT, maxTilt, minUpZ, syncSuffix)
        }
    } else if (!gyroStationary) {
        "机体晃动中 (||gyro||=%.2f > 0.40 rad/s) · 请静置 ≥2s 再进入遥控/起立".format(Locale.ROOT, gyroNorm)
    } else if (stage0Active) {
        "当前 %.1f° (up_z=%.3f) · 入口 ≤%.0f° · 交接/运行 ≤%.0f°/%.0f°%s".format(
            Locale.ROOT, tiltDeg, upZ, maxTilt, eff.startTiltDeg, eff.runTiltDeg, syncSuffix
        )
    } else {
        "当前 %.1f° (up_z=%.3f) · 严格入口 ≤%.0f°%s".format(Locale.ROOT, tiltDeg, upZ, maxTilt, syncSuffix)
    }
    val tiltItem = LaunchReadinessItem(
        label = if (stage0Active) "Stage-0 入口倾角与静止" else "严格启动倾角与静止",
        passed = if (!online || !t.attitudeValid) null else (tiltOk && gyroStationary),
        detail = tiltDetail
    )

    // MC02 clears latched historical last_fault_ on next clean arming (0x0C/0x0D).
    // Do NOT hard-block launch/teleop solely on historical fault in {5 (JointLimit),
    // 7 (StandupTimeout), 13 (StartFeedback)} while disarmed & mode==0 once live
    // q_hip, pair_diff, up_z, gyro, and motorOnlineMask==0x3F are all green.
    val liveSensorsAllGreen = nodesOk && allSixMotorsOnline && hardAngleOk && pairDiffOk && tiltOk && gyroStationary
    val disarmedIdle = online && !t.isArmed && !t.isHwEnabled && !t.isDs5Deadman && t.rlMode == 0
    val historicalHipLimitCleared = disarmedIdle && t.rlFault == BridgeProtocol.RL_FAULT_HIP_LIMIT && liveSensorsAllGreen
    val historicalFaultClearedCode = if (disarmedIdle && liveSensorsAllGreen && t.rlFault in BridgeProtocol.NONBLOCKING_HISTORICAL_FAULTS) {
        t.rlFault
    } else {
        null
    }
    val historicalFaultHint = when (historicalFaultClearedCode) {
        BridgeProtocol.RL_FAULT_HIP_LIMIT -> "上次锁存故障: 超限 (已修正，可直接起立/进遥控)"
        BridgeProtocol.RL_FAULT_STANDUP_TIMEOUT -> "上次锁存故障: 起身超时 (已就绪，可直接进遥控)"
        BridgeProtocol.RL_FAULT_START_FEEDBACK -> "上次锁存故障: 启动反馈缺失 (已就绪，可直接进遥控)"
        else -> null
    }

    val disarmedItem = LaunchReadinessItem(
        label = "失能与无故障",
        passed = if (!online) null else (
            !t.isArmed && !t.isHwEnabled && !t.isDs5Deadman && t.rlMode == 0 &&
                (t.rlFault == 0 || historicalFaultClearedCode != null)
            ),
        detail = when {
            !online -> "等待遥测"
            historicalFaultHint != null -> historicalFaultHint
            t.rlFault == BridgeProtocol.RL_FAULT_EMERGENCY_STOP -> "急停锁存未清除 (fault=16)，请先点击「解除急停 [0x0C=0]」"
            t.rlFault != 0 -> "存在故障 ${BridgeProtocol.rlFaultName(t.rlFault)}，请先急停复位"
            t.isArmed || t.isHwEnabled || t.rlMode != 0 -> "请先锁定失能后再启动"
            t.isDs5Deadman -> "请先松开手柄 L1"
            else -> "Disabled · ARMED=0 · fault=0（建议静置 ≥2s 再上力）"
        }
    )

    val items = listOf(linkItem, disarmedItem, nodesItem, hardLimitItem, tiltItem)
    val blocking = items.filter { it.passed != true }
    val canLaunch = blocking.isEmpty()
    val summary = if (canLaunch) {
        val modeDesc = when (poseEval.poseClass) {
            Stage0PoseClass.CROUCH_DIRECT_RL -> if (stage0Active) "已满足蹲姿（跳过 Stage-0 直起）" else "严格限位直起"
            Stage0PoseClass.FLAT_STAGE0_READY -> "平地自动进蹲姿就绪（Stage-0 -> RL）"
            else -> if (stage0Active) "平地自动进蹲姿" else "直接启动"
        }
        val histNote = when (historicalFaultClearedCode) {
            BridgeProtocol.RL_FAULT_HIP_LIMIT -> " · 上次超限已修正"
            BridgeProtocol.RL_FAULT_STANDUP_TIMEOUT -> " · 上次超时已就绪"
            BridgeProtocol.RL_FAULT_START_FEEDBACK -> " · 上次启动反馈缺失已就绪"
            else -> ""
        }
        "${profile.fullTitle} 就绪 · $modeDesc$histNote · 可一键进遥控或测试起立"
    } else {
        "待满足：${blocking.joinToString("、") { it.label }}"
    }

    return ProfileLaunchReadiness(
        profile = profile,
        items = items,
        canAttemptLaunch = canLaunch,
        summary = summary,
        tiltDeg = tiltDeg,
        poseEval = poseEval,
        effectiveLimits = eff,
        historicalHipLimitCleared = historicalHipLimitCleared,
        historicalFaultClearedCode = historicalFaultClearedCode,
        historicalFaultHint = historicalFaultHint
    )
}
