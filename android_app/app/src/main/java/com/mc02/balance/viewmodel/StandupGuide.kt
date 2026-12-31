package com.mc02.balance.viewmodel

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.TelemetryFrame
import kotlin.math.abs

enum class GuideStage { CLOSED, PLACEMENT, VERIFY, MENU }

data class GuideCheck(val label: String, val passed: Boolean?, val detail: String, val firmware: Boolean = false)

data class StandupGuideState(
    val stage: GuideStage = GuideStage.CLOSED,
    val supported: Boolean = false,
    val peopleClear: Boolean = false,
    val tipProtected: Boolean = false,
    val confirmedAtMs: Long? = null,
    val telemetryBaseline: Long = 0,
    val connectionGeneration: Long = 0,
    val checks: List<GuideCheck> = emptyList(),
    val notice: String = "",
    val commandOutcome: String = "",
    val confirmedHips: List<Float> = emptyList(),
    val confirmedUp: List<Float> = emptyList(),
    val configSignature: String = "",
    val preflight: StandPreflightEvidence? = null,
    val preflightConfigVersion: Long? = null
) {
    val confirmed get() = supported && peopleClear && tipProtected
    val appPassed get() = checks.isNotEmpty() && checks.filter { !it.firmware }.all { it.passed == true }
    val allVerified get() = checks.isNotEmpty() && checks.all { it.passed == true }
}

object StandupGuideFlow {
    fun observe(
        guide: StandupGuideState, realLink: Boolean, fresh: Boolean,
        count: Long, generation: Long, config: String, t: TelemetryFrame, nowMs: Long = 0L
    ): StandupGuideState {
        if (guide.stage == GuideStage.CLOSED) return guide
        val changed = guide.confirmedAtMs != null && (
            generation != guide.connectionGeneration || config != guide.configSignature ||
                t.qHipRad.size != guide.confirmedHips.size ||
                t.qHipRad.indices.any { !t.qHipRad[it].isFinite() || abs(t.qHipRad[it]-guide.confirmedHips[it]) > 0.02f } ||
                t.upInBody.size != guide.confirmedUp.size ||
                t.upInBody.indices.any { !t.upInBody[it].isFinite() || abs(t.upInBody[it]-guide.confirmedUp[it]) > 0.01f })
        val physicalChecks = StandupGuideChecks.evaluate(realLink, fresh, true, t)
        val physicalInvalid = physicalChecks.any { it.passed == false }
        val invalid = physicalInvalid || !realLink || !fresh || changed || !t.attitudeValid || !t.isImuOnline ||
            !t.areHipsOnline || t.rlMode != 0 || t.rlFault != 0 || t.isArmed || t.isHwEnabled || t.isDs5Deadman
        val next = if (invalid && guide.confirmedAtMs != null) guide.copy(
            stage = GuideStage.PLACEMENT, supported = false, peopleClear = false, tipProtected = false,
            confirmedAtMs = null, preflight = null, preflightConfigVersion = null,
            notice = "连接、数据、姿态或配置已变化，请重新确认"
        ) else guide
        val post = next.confirmedAtMs != null && count > next.telemetryBaseline
        val valid = next.preflight?.valid(nowMs, generation, next.confirmedAtMs) == true
        val firmware = GuideCheck("固件只读预检 V1 P2",
            if (valid) true else next.preflight?.takeIf { !it.passed }?.let { false },
            if (valid) next.preflight!!.detail + "，配置版本 " + next.preflightConfigVersion
            else next.preflight?.takeIf { !it.passed }?.detail ?: "等待确认后的 0x17 预检，有效期从请求发出起 500 ms",
            firmware = true)
        val checks = StandupGuideChecks.evaluate(realLink, fresh, post, t) + firmware
        return next.copy(
            stage = if (next.stage == GuideStage.MENU && !checks.all { it.passed == true }) GuideStage.VERIFY else next.stage,
            checks = checks,
            notice = if (next.preflight?.passed == true && !valid)
                "只读预检已过期，等待新的固件预检结果" else next.notice,
            preflight = next.preflight?.takeUnless { it.passed && !valid })
    }

    fun confirm(guide: StandupGuideState, count: Long, generation: Long, config: String, nowMs: Long, t: TelemetryFrame): StandupGuideState {
        if (!guide.confirmed) return guide
        return guide.copy(stage = GuideStage.VERIFY, confirmedAtMs = nowMs, telemetryBaseline = count,
            connectionGeneration = generation, configSignature = config,
            confirmedHips = t.qHipRad.toList(), confirmedUp = t.upInBody.toList(),
            notice = "等待确认后新实车数据", checks = emptyList(), preflight = null, preflightConfigVersion = null)
    }

    fun acceptPreflight(guide: StandupGuideState, evidence: StandPreflightEvidence): StandupGuideState {
        if (guide.confirmedAtMs != evidence.confirmationMs || guide.connectionGeneration != evidence.generation ||
            guide.stage == GuideStage.CLOSED) return guide
        if (evidence.configVersion != null && guide.preflightConfigVersion != null &&
            evidence.configVersion != guide.preflightConfigVersion) {
            return guide.copy(stage = GuideStage.PLACEMENT, supported = false, peopleClear = false,
                tipProtected = false, confirmedAtMs = null, preflight = null, preflightConfigVersion = null,
                checks = emptyList(), notice = "固件配置版本已变化，请重新确认摆放")
        }
        return guide.copy(preflight = evidence,
            preflightConfigVersion = evidence.configVersion ?: guide.preflightConfigVersion,
            stage = if (!evidence.passed) GuideStage.VERIFY else guide.stage,
            notice = if (evidence.passed) "只读预检通过，启动仍需独立操作与固件最终检查" else evidence.detail)
    }

    fun enterMenu(guide: StandupGuideState, nowMs: Long): StandupGuideState =
        if (guide.confirmedAtMs != null && guide.allVerified &&
            guide.preflight?.valid(nowMs, guide.connectionGeneration, guide.confirmedAtMs) == true) guide.copy(stage = GuideStage.MENU) else guide

    fun canStart(guide: StandupGuideState, nowMs: Long): Boolean =
        guide.stage == GuideStage.MENU && guide.confirmedAtMs != null && guide.allVerified &&
            guide.preflight?.valid(nowMs, guide.connectionGeneration, guide.confirmedAtMs) == true

}

/** P2 Headless 0 N static limits. Unknown firmware evidence stays unknown. */
object StandupGuideChecks {
    val referenceHips = floatArrayOf(-0.36950f, 0.55903f, -0.36951f, 0.56029f)

    fun geometry(q: FloatArray, upZ: Float): List<GuideCheck> {
        if (q.size != 4 || q.any { !it.isFinite() } || !upZ.isFinite()) {
            return listOf(GuideCheck("关节与姿态数值", false, "数据缺失或非有限值"))
        }
        val swing = FloatArray(2) { (q[it * 2] + q[it * 2 + 1]) / 2f - 0.100f }
        val fold = FloatArray(2) { 0.325f - (q[it * 2] - q[it * 2 + 1]) / 2f }
        val crouched = fold.all { it in 0.45f..0.86f }
        val standing = fold.all { it in -0.08f..0.10f }
        return listOf(
            GuideCheck("每髋角", q.all { abs(it) < 0.80f }, "四髋绝对值 < 0.80 rad"),
            GuideCheck("左右髋差", (0..1).all { q[it*2] - q[it*2+1] > -1.16f && q[it*2] - q[it*2+1] < 1.06f }, "各侧 −1.16 < 前髋−后髋 < +1.06 rad"),
            GuideCheck("双侧摆角", swing.all { abs(it) <= 0.12f }, "摆角绝对值 ≤ 0.12 rad"),
            GuideCheck("左右对称", abs(q[0]-q[2]) <= 0.08f && abs(q[1]-q[3]) <= 0.08f, "前、后对应髋角差各 ≤ 0.08 rad"),
            GuideCheck("折叠窗口", crouched || standing, "两侧同时收腿 [0.45,0.86] 或同时近站立 [−0.08,0.10]"),
            GuideCheck("启动倾角", upZ >= 0.94f, "up_z ≥ 0.94")
        )
    }

    fun evaluate(
        realLink: Boolean, fresh: Boolean, postConfirmFrame: Boolean, t: TelemetryFrame
    ): List<GuideCheck> {
        val observed = listOf(
        GuideCheck("实车连接", realLink, "仅实时 Wi-Fi / BLE 实车数据"),
        GuideCheck("确认后新数据", fresh && postConfirmFrame, "操作员确认后收到的新鲜 0x82"),
        GuideCheck("完全失能", !t.isArmed && !t.isHwEnabled && !t.isDs5Deadman && t.rlMode == 0, "Disabled、ARMED=0、HW=0、L1 松开"),
        GuideCheck("故障状态", t.rlFault == 0, "RL fault=0"),
        GuideCheck("IMU 与四髋", t.attitudeValid && t.isImuOnline && t.areHipsOnline, "实时有效四元数、IMU 与关节反馈"),
        GuideCheck("遥测低速", t.gyroRadS.size == 3 && t.gyroRadS.all { it.isFinite() } &&
            t.gyroRadS.sumOf { it.toDouble()*it } <= 0.40*0.40 &&
            t.dqWheelRadS.size == 2 && t.dqWheelRadS.all { it.isFinite() && abs(it) <= 3.00f },
            "陀螺范数 ≤ 0.40 rad/s、轮速绝对值 ≤ 3.00 rad/s；髋速与采样连续性见下方固件预检")
    ) + geometry(t.qHipRad, t.upInBody.getOrElse(2) { Float.NaN })

        if (realLink && fresh && t.attitudeValid && t.isImuOnline && t.areHipsOnline) return observed
        return observed.mapIndexed { index, check ->
            if (index < 2 || check.passed == null) check
            else check.copy(passed = null, detail = "等待新鲜有效实车反馈")
        }
    }
}

/** Request ownership is local to a connection generation, one outstanding operation per command. */
class GuideRequestTracker {
    data class Pending(val seq: Int, val cmd: Int, val op: Int, val generation: Long, val sentMs: Long)
    var pending: Pending? = null
        private set
    private val lastUse = mutableMapOf<Pair<Int, Int>, Long>()

    fun begin(seq: Int, cmd: Int, op: Int, generation: Long, nowMs: Long): Boolean {
        expire(nowMs)
        if (pending != null || lastUse[seq to cmd]?.let { nowMs - it < 120_000L } == true) return false
        lastUse[seq to cmd] = nowMs
        pending = Pending(seq, cmd, op, generation, nowMs)
        return true
    }

    fun take(ack: AckFrame, generation: Long, nowMs: Long): Pending? {
        val p = pending ?: return null
        if (nowMs < p.sentMs || nowMs - p.sentMs >= 6000L) return null
        if (p.seq != ack.seq || p.cmd != ack.cmdId || p.generation != generation) return null
        pending = null
        return p
    }

    fun expire(nowMs: Long) { if (pending?.let { nowMs - it.sentMs >= 6000L } == true) pending = null }
    fun cancel() { pending = null }
}

fun startAckOutcome(ack: AckFrame): String {
    if (ack.cmdId != BridgeProtocol.ACT_ARM_TELEOP && ack.cmdId != BridgeProtocol.ACT_TIMED_RUN) return ""
    if (ack.isOk) return "命令已应答，站稳状态仍待固件实时验证"
    if (ack.status == BridgeProtocol.ACK_ERR_NOT_STATIONARY ||
        (ack.status == BridgeProtocol.ACK_ERR_INVALID_ARG &&
            ack.resultI16.getOrNull(0) == BridgeProtocol.RL_FAULT_START_FEEDBACK)
    ) {
        val code = ack.resultI16.getOrNull(0) ?: 0
        return when (code) {
            4 -> "启动拒绝 · TILT_EXCEEDED，调整机身倾角"
            5 -> "启动拒绝 · 髋角超限 (Stage-0 须 |q|<1.30 且差角 -1.28..+1.06；RL/P1 须 |q|<0.80 且差角 -1.16..+1.06)"
            7 -> "启动拒绝 · 起身超时 (StandupTimeout)"
            9 -> "启动拒绝 · 摆角超限 (StartSwing)"
            10 -> "启动拒绝 · START_FOLD，调整双侧折叠量"
            11 -> "启动拒绝 · 左右腿不对称 (StartAsymmetry)"
            12 -> "启动拒绝 · 车身未静止 (StartMotion)"
            13 -> "启动拒绝 · 缺少三轮新鲜有效 MIT 反馈 (StartFeedback)"
            14 -> "启动拒绝 · 髋关节帧被拒收 (HipFrameRejected)"
            15 -> "启动拒绝 · 控制采样间隙超限 (ControlGap)"
            16 -> "启动拒绝 · 急停锁存未清除 (EmergencyStop)"
            else -> "启动拒绝 · 原因码 $code"
        }
    }
    return "启动拒绝 · ${BridgeProtocol.ackStatusMessage(ack.status, ack.detailU32)} (status=${ack.status})"
}

/** Only an owned RAM-write acknowledgement can open post-calibration guidance. */
fun isGuideCalibrationWrite(request: GuideRequestTracker.Pending?, ack: AckFrame): Boolean =
    request != null && request.cmd == BridgeProtocol.ACT_ZERO_HIPS_MEASURED &&
        request.seq == ack.seq && request.cmd == ack.cmdId && request.op in listOf(1, 3) &&
        ack.isOk && ack.resultI16.size == 4 && ack.detailU32 == 0L &&
        (ack.reservedU32 == 0L ||
            ack.reservedU32 == BridgeProtocol.ZERO_MEASURED_RES_PERSISTED_OK ||
            ack.reservedU32 == BridgeProtocol.ZERO_MEASURED_RES_PERSIST_ERR)
