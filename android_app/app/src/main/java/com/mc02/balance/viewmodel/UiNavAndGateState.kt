package com.mc02.balance.viewmodel

import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.GroundSafeProfile
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.LinkMode
import kotlin.math.abs
import kotlin.math.acos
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
    val guideTipProtected: Boolean = false
) {
    val guideChecklistConfirmed: Boolean
        get() = guideSupported && guidePeopleClear && guideTipProtected
}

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
    val activeProfileCode: String = "P2",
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
    val tiltDeg: Float?
)

/**
 * Wave 2 profile-aware live launch readiness evaluator:
 * - Stage-0 profiles (P0/P2/P3/P4/P5): entry up_z >= 0.819 (<= 35 deg), hard hip limits only.
 *   Manual leg-folding [0.45, 0.86], |swing| <= 0.12, |asym| <= 0.08, and rear propping are NOT required.
 * - P1 probe6 (Stage-0 disabled): entry up_z >= 0.966 (<= 15 deg).
 * - Never blocks P0/P1/P3/P4/P5 on P2-only 0x17; MC02 remains the authoritative start gate.
 */
fun evaluateProfileLaunchReadiness(
    profile: GroundSafeProfile,
    linkConnected: Boolean,
    fresh: Boolean,
    t: TelemetryFrame
): ProfileLaunchReadiness {
    val online = linkConnected && fresh
    val upZ = t.upInBody.getOrElse(2) { Float.NaN }
    val tiltDeg = if (online && t.attitudeValid && upZ.isFinite()) {
        Math.toDegrees(acos(upZ.coerceIn(-1f, 1f).toDouble())).toFloat()
    } else {
        null
    }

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
        else "Disabled · ARMED=0 · fault=0"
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

    val hipsFinite = t.qHipRad.size == 4 && t.qHipRad.all { it.isFinite() }
    val hardAngleOk = hipsFinite && t.qHipRad.all { abs(it) < 0.80f }
    val diffL = if (hipsFinite) t.qHipRad[0] - t.qHipRad[1] else Float.NaN
    val diffR = if (hipsFinite) t.qHipRad[2] - t.qHipRad[3] else Float.NaN
    val pairDiffOk = hipsFinite && diffL > -1.16f && diffL < 1.06f && diffR > -1.16f && diffR < 1.06f
    val maxAbsHip = if (hipsFinite) t.qHipRad.maxOf { abs(it) } else Float.NaN
    val hardLimitItem = LaunchReadinessItem(
        label = "四髋硬限位",
        passed = if (!online || !t.areHipsOnline) null else (hardAngleOk && pairDiffOk),
        detail = if (!online || !t.areHipsOnline) {
            "等待四髋反馈（|q|<0.80 rad，前后差 -1.16..+1.06）"
        } else if (hardAngleOk && pairDiffOk) {
            "最大 |q|=%.2f rad · 髋差 L%+.2f/R%+.2f（免手扶收腿）".format(java.util.Locale.ROOT, maxAbsHip, diffL, diffR)
        } else {
            "超限：最大 |q|=%.2f rad · 髋差 L%+.2f/R%+.2f（须 |q|<0.80 且差角在 -1.16..+1.06）".format(
                java.util.Locale.ROOT, maxAbsHip, diffL, diffR
            )
        }
    )

    val minUpZ = profile.launchEntryMinUpZ
    val maxTilt = profile.launchEntryMaxTiltDeg
    val tiltOk = online && t.attitudeValid && upZ.isFinite() && upZ >= minUpZ
    val tiltDetail = if (!online || !t.attitudeValid || tiltDeg == null) {
        if (profile.stage0Enabled) {
            "等待 IMU（Stage-0 入口 ≤%.0f° / up_z≥%.3f，交接目标 ≤%.0f°）".format(
                java.util.Locale.ROOT, maxTilt, minUpZ, profile.startTiltDeg
            )
        } else {
            "等待 IMU（P1 无 Stage-0，须 ≤%.0f° / up_z≥%.3f）".format(java.util.Locale.ROOT, maxTilt, minUpZ)
        }
    } else if (profile.stage0Enabled) {
        "当前 %.1f° (up_z=%.3f) · Stage-0 入口 ≤%.0f° · 交接目标 ≤%.0f°".format(
            java.util.Locale.ROOT, tiltDeg, upZ, maxTilt, profile.startTiltDeg
        )
    } else {
        "当前 %.1f° (up_z=%.3f) · P1 入口 ≤%.0f°".format(java.util.Locale.ROOT, tiltDeg, upZ, maxTilt)
    }
    val tiltItem = LaunchReadinessItem(
        label = if (profile.stage0Enabled) "Stage-0 入口倾角" else "P1 启动倾角",
        passed = if (!online || !t.attitudeValid) null else tiltOk,
        detail = tiltDetail
    )

    val items = listOf(linkItem, disarmedItem, nodesItem, hardLimitItem, tiltItem)
    val blocking = items.filter { it.passed != true }
    val canLaunch = blocking.isEmpty()
    val summary = if (canLaunch) {
        "${profile.code.uppercase()} ${profile.shortLabel} 就绪 · ${if (profile.stage0Enabled) "平地自动预蹲" else "直接探针"} · 长按 1.2s 启动"
    } else {
        "待满足：${blocking.joinToString("、") { it.label }}"
    }

    return ProfileLaunchReadiness(
        profile = profile,
        items = items,
        canAttemptLaunch = canLaunch,
        summary = summary,
        tiltDeg = tiltDeg
    )
}
