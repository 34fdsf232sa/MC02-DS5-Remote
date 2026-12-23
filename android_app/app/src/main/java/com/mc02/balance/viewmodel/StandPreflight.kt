package com.mc02.balance.viewmodel

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol

/** A current read-only P2 snapshot, scoped to one operator confirmation and connection. */
data class StandPreflightEvidence(
    val passed: Boolean,
    val detail: String,
    val sentMs: Long,
    val generation: Long,
    val confirmationMs: Long,
    val configVersion: Long? = null
) {
    fun valid(nowMs: Long, generation: Long, confirmationMs: Long?): Boolean =
        passed && nowMs >= sentMs && nowMs - sentMs < 500L &&
            this.generation == generation && this.confirmationMs == confirmationMs
}

class StandPreflightRequests {
    data class Pending(val seq: Int, val nonce: Long, val sentMs: Long,
        val generation: Long, val confirmationMs: Long)
    var pending: Pending? = null
        private set
    private var lastSentMs: Long? = null
    private val usedNonces = mutableSetOf<Long>()

    fun begin(seq: Int, nonce: Long, nowMs: Long, generation: Long, confirmationMs: Long): ByteArray? {
        if (pending?.let { nowMs - it.sentMs >= 500L } == true) pending = null
        if (pending != null || lastSentMs?.let { nowMs - it < 200L } == true ||
            nonce !in 1L..0xFFFFFFFFL || nonce in usedNonces) return null
        usedNonces.add(nonce)
        lastSentMs = nowMs
        pending = Pending(seq and 255, nonce, nowMs, generation, confirmationMs)
        return BridgeProtocol.encodeAppCommand(seq, BridgeProtocol.ACT_STAND_PREFLIGHT, 1,
            intArrayOf((nonce and 65535).toShort().toInt(), (nonce ushr 16).toShort().toInt(), 0, 0))
    }

    fun take(ack: AckFrame, nowMs: Long, generation: Long, confirmationMs: Long?): StandPreflightEvidence? {
        val request = pending ?: return null
        if (ack.cmdId != BridgeProtocol.ACT_STAND_PREFLIGHT || ack.seq != request.seq ||
            generation != request.generation || confirmationMs != request.confirmationMs) return null
        // A matching command/sequence with malformed ownership can revoke, never grant, evidence.
        pending = null
        val schema = ack.resultI16.size == 4 && ack.resultI16[1] == BridgeProtocol.STAND_PREFLIGHT_V1_P2 &&
            ack.detailU32 == request.nonce && ack.reservedU32 == 0L
        val timely = nowMs >= request.sentMs && nowMs - request.sentMs < 500L
        val passed = schema && timely && ack.status == 0 && ack.resultI16[0] == 0
        val version = if (schema) (ack.resultI16[2].toLong() and 65535L) or
            ((ack.resultI16[3].toLong() and 65535L) shl 16) else null
        val detail = when {
            !timely -> "只读预检已过期，请重新验证"
            ack.status == 5 -> "固件不支持 0x17 V1 P2，或当前配置不符合 P2"
            !schema -> "只读预检协议、随机数或保留字段不匹配"
            passed -> "P2 Headless 纯力矩、保护参数、低速及三轮有效 MIT 已由固件瞬时核验"
            ack.status == 1 -> "固件忙或尚未完全失能"
            ack.status == 3 -> "只读预检请求参数非法"
            ack.status == 4 -> preflightFault(ack.resultI16[0])
            else -> "只读预检拒绝 status=" + ack.status + " fault=" + ack.resultI16.getOrNull(0)
        }
        return StandPreflightEvidence(passed, detail, request.sentMs, generation, request.confirmationMs, version)
    }

    fun cancel() { pending = null }
}

fun preflightFault(fault: Int): String = when (fault) {
    4 -> "TILT_EXCEEDED · 启动倾角超限"
    5 -> "关节角或髋差超限"
    9 -> "摆角超限"
    10 -> "START_FOLD · 折叠量超限，手机毫弧度取整可能掩盖临界差异，以固件拒绝为准"
    11 -> "左右腿不对称"
    12 -> "运动速度超限"
    13 -> "缺少三轮新鲜有效 MIT 反馈"
    14 -> "反馈帧异常"
    15 -> "控制采样间隙超限"
    16 -> "急停状态"
    else -> "固件拒绝 fault=" + fault
}
