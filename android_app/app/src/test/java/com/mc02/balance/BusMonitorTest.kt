package com.mc02.balance

import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.viewmodel.BusMonitor
import org.junit.Assert.*
import org.junit.Test

class BusMonitorTest {
    private val good = TelemetryFrame(
        statusFlags = BridgeProtocol.TLM_STATUS_IMU_ONLINE or
            BridgeProtocol.TLM_STATUS_HIPS_ONLINE or BridgeProtocol.TLM_STATUS_WHEELS_ONLINE,
        motorOnlineMask = 63
    )

    @Test fun standbyHeartbeatDoesNotImplyActiveFeedback() {
        val standby = good.copy(statusFlags = good.statusFlags and BridgeProtocol.TLM_STATUS_HIPS_ONLINE.inv())
        assertEquals(listOf("四髋主动 MIT 反馈"), BusMonitor.waitingFor(true, standby))
        assertTrue(BusMonitor.feedbackSummary(true, standby).contains("未就绪"))
        assertTrue(BusMonitor.feedbackSummary(false, good).contains("未知"))
        val missing = BusMonitor.waitingFor(true, standby.copy(motorOnlineMask = 0x3A))
        assertEquals(listOf(BridgeProtocol.HIP_NAMES[0], BridgeProtocol.HIP_NAMES[2], "四髋主动 MIT 反馈"), missing)
    }

    @Test fun startupTimeoutAndReconnectCannotReusePreviousFeedback() {
        assertFalse(BusMonitor.fresh(true, null, 1000))
        assertFalse(BusMonitor.fresh(false, 900, 1000))
        assertTrue(BusMonitor.fresh(true, 500, 1000))
        assertFalse(BusMonitor.fresh(true, 499, 1000))
        assertEquals(listOf("MC02 遥测"), BusMonitor.waitingFor(false, good))
    }

    @Test fun goodLockedFeedbackNeedsNoProbeAndLossImmediatelyReturnsWait() {
        assertTrue(BusMonitor.waitingFor(true, good).isEmpty())
        assertEquals(listOf("右轮"), BusMonitor.waitingFor(true, good.copy(motorOnlineMask = 31)))
        assertEquals(listOf("BMI088"), BusMonitor.waitingFor(true, good.copy(statusFlags = good.statusFlags and BridgeProtocol.TLM_STATUS_IMU_ONLINE.inv())))
        assertTrue(BusMonitor.waitingFor(true, good).isEmpty())
    }

    @Test fun passiveMonitorNeverBlocksCommands() {
        assertFalse(BusMonitor.requiresFeedback(BridgeProtocol.ACT_ARM_TELEOP, 1))
        assertFalse(BusMonitor.requiresFeedback(BridgeProtocol.ACT_ARM_TELEOP, 0))
        assertFalse(BusMonitor.requiresFeedback(BridgeProtocol.ACT_TIMED_RUN, 0))
        assertFalse(BusMonitor.requiresFeedback(BridgeProtocol.ACT_TRIGGER_RECOVERY, 1))
        assertFalse(BusMonitor.requiresFeedback(BridgeProtocol.ACT_EMERGENCY_STOP, 0))
        assertFalse(BusMonitor.requiresFeedback(BridgeProtocol.ACT_SET_STANDUP_MODE, 0))
    }
}
