package com.mc02.balance.viewmodel

import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.TelemetryFrame

/** A read-only view of feedback already received by MC02. Sends no bus traffic. */
object BusMonitor {
    const val FRESHNESS_MS = 500L

    fun fresh(connected: Boolean, lastRxMs: Long?, nowMs: Long) =
        connected && lastRxMs != null && nowMs - lastRxMs in 0L..FRESHNESS_MS

    fun waitingFor(fresh: Boolean, t: TelemetryFrame): List<String> {
        if (!fresh) return listOf("MC02 遥测")
        return buildList {
            if (!t.isImuOnline) add("BMI088")
            for (i in 0..3) if (!t.isHipMotorOnline(i)) add(BridgeProtocol.HIP_NAMES[i])
            if (!t.areHipsOnline) add("四髋主动 MIT 反馈")
            if (!t.areWheelsOnline) add("轮电机反馈")
            if (!t.isWheelMotorOnline(0)) add("左轮")
            if (!t.isWheelMotorOnline(1)) add("右轮")
        }
    }

    fun feedbackSummary(fresh: Boolean, t: TelemetryFrame): String {
        if (!fresh) return "等待 MC02 遥测 · 心跳与主动反馈未知"
        val mask = t.motorOnlineMask and 0x3F
        val active = if (t.areHipsOnline) "在线" else "未就绪"
        return "电机心跳/在线掩码 0x%02X · %d/6（含待机） · 四髋主动 MIT ≤120 ms %s"
            .format(mask, mask.countOneBits(), active)
    }

    /**
     * Passive-only telemetry policy: Android never blocks command transmission locally.
     * MC02 firmware owns all arming/safety/interlock enforcement.
     */
    @Suppress("UNUSED_PARAMETER")
    fun requiresFeedback(cmd: Int, arg: Int): Boolean = false
}
