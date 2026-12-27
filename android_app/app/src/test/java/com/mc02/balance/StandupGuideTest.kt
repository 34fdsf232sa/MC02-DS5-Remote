package com.mc02.balance

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.viewmodel.*
import org.junit.Assert.*
import org.junit.Test

class StandupGuideTest {
    private fun geometry(q: FloatArray = StandupGuideChecks.referenceHips.copyOf(), up: Float = .998f) =
        StandupGuideChecks.geometry(q, up)
    private fun live() = TelemetryFrame(attitudeValid = true,
        qHipRad = StandupGuideChecks.referenceHips.copyOf(),
        statusFlags = BridgeProtocol.TLM_STATUS_IMU_ONLINE or BridgeProtocol.TLM_STATUS_HIPS_ONLINE)
    private fun confirmed() = StandupGuideFlow.confirm(
        StandupGuideState(stage = GuideStage.PLACEMENT, supported = true, peopleClear = true, tipProtected = true),
        20, 1, "p2", 1000, live())

    @Test fun verticalCalibrationRejectedAndAnimationJoinMeetsStaticBounds() {
        assertTrue(geometry().all { it.passed == true })
        assertFalse(geometry(floatArrayOf(.72389f,1.18761f,.72391f,1.18871f)).all { it.passed == true })
    }

    @Test fun tiltFoldAndStrictJointBoundaries() {
        assertFalse(geometry(up = .935f).last().passed!!)
        assertTrue(geometry(up = .94f).last().passed!!)
        assertFalse(geometry(floatArrayOf(-.44035f,.63120f,-.44034f,.63231f)).first { it.label == "折叠窗口" }.passed!!)
        assertTrue(geometry(floatArrayOf(-.435f,.635f,-.435f,.635f)).first { it.label == "折叠窗口" }.passed!!)
        assertFalse(geometry(floatArrayOf(.80f,.2f,.80f,.2f)).first().passed!!)
        assertFalse(geometry(floatArrayOf(-.48f,.68f,-.48f,.68f)).first { it.label == "左右髋差" }.passed!!)
        assertFalse(geometry(floatArrayOf(Float.NaN,0f,0f,0f)).first().passed!!)
    }

    @Test fun standingAndFoldedLegsCannotBeMixed() {
        assertFalse(geometry(floatArrayOf(.425f,-.225f,-.35f,.55f)).first { it.label == "折叠窗口" }.passed!!)
    }

    @Test fun subsequentFrameRequiredAndMissingFirmwareProofNeverPasses() {
        val g = confirmed()
        val cached = StandupGuideFlow.observe(g,true,true,20,1,"p2",live())
        assertFalse(cached.checks.first { it.label == "确认后新数据" }.passed!!)
        val next = StandupGuideFlow.observe(g,true,true,21,1,"p2",live())
        assertTrue(next.appPassed)
        assertFalse(next.allVerified)
        assertEquals(1, next.checks.count { it.passed == null })
    }

    @Test fun lossFaultDeviceConfigurationAndPoseChangesRevokeConfirmation() {
        val g = confirmed()
        val changes = listOf(
            StandupGuideFlow.observe(g,false,true,21,1,"p2",live()),
            StandupGuideFlow.observe(g,true,false,21,1,"p2",live()),
            StandupGuideFlow.observe(g,true,true,21,2,"p2",live()),
            StandupGuideFlow.observe(g,true,true,21,1,"p3",live()),
            StandupGuideFlow.observe(g,true,true,21,1,"p2",live().copy(rlFault = 7)),
            StandupGuideFlow.observe(g,true,true,21,1,"p2",live().copy(qHipRad = floatArrayOf(-.32f,.55f,-.35f,.55f))),
            StandupGuideFlow.observe(g,true,true,21,1,"p2",live().copy(attitudeValid = false)),
            StandupGuideFlow.observe(g,true,true,21,1,"p2",live().copy(rlMode = 3)),
            StandupGuideFlow.observe(g,true,true,21,1,"p2",live().copy(statusFlags = 0)),
            StandupGuideFlow.observe(g,true,true,21,1,"p2",live().copy(qHipRad = floatArrayOf(Float.NaN,.55f,-.35f,.55f)))
        )
        for (change in changes) {
            assertNull(change.confirmedAtMs)
            assertFalse(change.confirmed)
            assertEquals(GuideStage.PLACEMENT,change.stage)
        }
        assertEquals(GuideStage.CLOSED, StandupGuideFlow.observe(StandupGuideState(),true,true,21,1,"p2",live()).stage)
    }

    @Test fun ackOwnershipRejectsOldDuplicateReconnectedAndPreviewResponses() {
        val tracker = GuideRequestTracker()
        val ack = AckFrame(42,0x14,0,intArrayOf(1,2,3,4),0)
        assertNull(tracker.take(ack,1,0))
        assertTrue(tracker.begin(42,0x14,2,1,0))
        assertNull(tracker.take(ack.copy(seq = 41),1,10))
        assertNull(tracker.take(ack,2,10))
        assertEquals(2,tracker.take(ack,1,10)!!.op)
        assertNull(tracker.take(ack,1,11))
        assertFalse(tracker.begin(42,0x14,3,1,12))
        assertTrue(tracker.begin(43,0x14,3,1,100))
        assertNull(tracker.take(ack.copy(seq = 43),1,6100))
        assertTrue(tracker.begin(44,0x14,3,1,6200))
        tracker.cancel()
        assertNull(tracker.take(ack.copy(seq = 44),1,6201))
    }

    @Test fun startRejectReasonNeverAppliesToCalibrationAck() {
        val ack = AckFrame(1,BridgeProtocol.ACT_ARM_TELEOP,4,intArrayOf(10,0,0,0),0)
        assertTrue(startAckOutcome(ack).contains("START_FOLD"))
        assertTrue(startAckOutcome(ack.copy(resultI16 = intArrayOf(4,0,0,0))).contains("TILT_EXCEEDED"))
        assertEquals("",startAckOutcome(ack.copy(cmdId = 0x14)))
        assertEquals("",startAckOutcome(ack.copy(cmdId = 0x12)))
    }

    @Test fun onlyOwnedSuccessfulRamWritesOpenCalibrationGuide() {
        val ack = AckFrame(42, 0x14, 0, intArrayOf(10, 20, 30, 40), 0)
        val request = GuideRequestTracker.Pending(42, 0x14, 3, 1, 0)
        assertTrue(isGuideCalibrationWrite(request, ack))
        assertTrue(isGuideCalibrationWrite(request.copy(op = 1), ack))
        assertFalse(isGuideCalibrationWrite(null, ack))
        for (op in listOf(0, 2)) assertFalse(isGuideCalibrationWrite(request.copy(op = op), ack))
        for (status in 1..5) assertFalse(isGuideCalibrationWrite(request, ack.copy(status = status)))
        assertFalse(isGuideCalibrationWrite(request, ack.copy(seq = 41)))
        assertFalse(isGuideCalibrationWrite(request, ack.copy(cmdId = 0x12)))
        assertFalse(isGuideCalibrationWrite(request, ack.copy(detailU32 = 1)))
        assertTrue(isGuideCalibrationWrite(request, ack.copy(reservedU32 = 1L)))
        assertTrue(isGuideCalibrationWrite(request, ack.copy(reservedU32 = 2L)))
        assertFalse(isGuideCalibrationWrite(request, ack.copy(reservedU32 = 3L)))
        assertFalse(isGuideCalibrationWrite(request, ack.copy(reservedU32 = 4L)))
    }

    @Test fun offlineDefaultsCannotPassPhysicalChecks() {
        val checks = StandupGuideChecks.evaluate(false, false, false, TelemetryFrame())
        assertFalse(checks.any { it.passed == true })
        assertTrue(checks.drop(2).all { it.passed == null })
    }

    @Test fun milliRadianRoundingSamplesPreserveLocalEstimateAndFirmwareRejection() {
        val rows = checkNotNull(javaClass.classLoader?.getResourceAsStream("telemetry_rounding.csv"))
            .bufferedReader().use { it.readLines().drop(1) }
        for (line in rows) {
            val cells = line.split(',')
            val hips = FloatArray(4) { cells[it + 1].toFloat() * .001f }
            val localPass = geometry(hips, cells[5].toFloat()).all { it.passed == true }
            assertEquals(cells[0], cells[8] == "True", localPass)
            if (cells[0] == "edge_0.8604") {
                assertTrue(localPass)
                assertEquals("False", cells[9])
                val rejection = AckFrame(42, BridgeProtocol.ACT_ARM_TELEOP, 4, intArrayOf(10, 0, 0, 0), 0)
                assertTrue(startAckOutcome(rejection).contains("START_FOLD"))
            }
        }
    }

    @Test fun expiredAckLeavesTimeoutOwnerIntactUntilCleanup() {
        val tracker = GuideRequestTracker()
        val ack = AckFrame(43, 0x14, 0, intArrayOf(0, 0, 0, 0), 0)
        assertTrue(tracker.begin(43, 0x14, 3, 1, 100))
        assertNull(tracker.take(ack, 1, 6100))
        assertEquals(43, tracker.pending?.seq)
        tracker.cancel()
        assertNull(tracker.pending)
    }
}
