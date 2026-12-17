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
            if (!t.isWheelMotorOnline(0)) add("左轮")
            if (!t.isWheelMotorOnline(1)) add("右轮")
        }
    }

    /**
     * Passive-only telemetry policy: Android never blocks command transmission locally.
     * MC02 firmware owns all arming/safety/interlock enforcement.
     */
    @Suppress("UNUSED_PARAMETER")
    fun requiresFeedback(cmd: Int, arg: Int): Boolean = false
}
