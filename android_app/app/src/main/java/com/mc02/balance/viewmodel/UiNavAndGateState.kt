package com.mc02.balance.viewmodel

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
    val statusMessage: String = "待同步 0x1B 轮控参数（Run 18 默认 gain=15% dqw=100% fir=65% bias=+0.50°）"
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
    val heartbeatPulseTick: Int = 0
)

fun BalanceUiState.toTopBarUiState(heartbeatPulseTick: Int): SafetyTopBarUiState = SafetyTopBarUiState(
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
    heartbeatPulseTick = heartbeatPulseTick
)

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
    val effectiveLimits: EffectiveProfileLimits
)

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
    val disarmedItem = LaunchReadinessItem(
        label = "失能与无故障",
        passed = if (!online) null else (!t.isArmed && !t.isHwEnabled && !t.isDs5Deadman && t.rlMode == 0 && t.rlFault == 0),
        detail = if (!online) "等待遥测" else if (t.rlFault != 0) "存在故障 ${BridgeProtocol.rlFaultName(t.rlFault)}，请先急停复位"
        else if (t.isArmed || t.isHwEnabled || t.rlMode != 0) "请先锁定失能后再启动"
        else if (t.isDs5Deadman) "请先松开手柄 L1"
        else "Disabled · ARMED=0 · fault=0（建议静置 ≥2s 再上力）"
    )
    val nodesOk = t.attitudeValid && t.isImuOnline && t.areHipsOnline && t.areWheelsOnline
    val nodesItem = LaunchReadinessItem(
        label = "核心节点在线",
        passed = if (!online) null else nodesOk,
        detail = if (!online) "等待遥测" else buildList {
            if (!t.isImuOnline || !t.attitudeValid) add("IMU 离线")
            if (!t.areHipsOnline) add("四髋未全在线")
            if (!t.areWheelsOnline) add("双轮未全在线")
        }.ifEmpty { listOf("IMU + 四髋 + 双轮 7/7 在线") }.joinToString(" · ")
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
    } else if (stage0Active) {
        "当前 %.1f° (up_z=%.3f) · 入口 ≤%.0f° · 交接/运行 ≤%.0f°/%.0f°%s".format(
            Locale.ROOT, tiltDeg, upZ, maxTilt, eff.startTiltDeg, eff.runTiltDeg, syncSuffix
        )
    } else {
        "当前 %.1f° (up_z=%.3f) · 严格入口 ≤%.0f°%s".format(Locale.ROOT, tiltDeg, upZ, maxTilt, syncSuffix)
    }
    val tiltItem = LaunchReadinessItem(
        label = if (stage0Active) "Stage-0 入口倾角" else "严格启动倾角",
        passed = if (!online || !t.attitudeValid) null else tiltOk,
        detail = tiltDetail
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
        "${profile.fullTitle} 就绪 · $modeDesc · 静置 ≥2s 后长按 1.2s 启动"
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
        effectiveLimits = eff
    )
}
