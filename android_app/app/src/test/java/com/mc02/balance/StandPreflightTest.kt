package com.mc02.balance

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.viewmodel.*
import org.junit.Assert.*
import org.junit.Test

class StandPreflightTest {
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun ack(value: String) = checkNotNull(BridgeProtocol.decodeAck(hex(value)))
    private val passHex = "a55a832a1700000002510700000078563412000000009475"
    private fun pending() = StandPreflightRequests().also { it.begin(42, 0x12345678L, 1100, 1, 1000) }
    private fun live() = TelemetryFrame(attitudeValid = true,
        qHipRad = StandupGuideChecks.referenceHips.copyOf(),
        statusFlags = BridgeProtocol.TLM_STATUS_IMU_ONLINE or BridgeProtocol.TLM_STATUS_HIPS_ONLINE)
    private fun confirmed(t: TelemetryFrame = live()) = StandupGuideFlow.confirm(
        StandupGuideState(stage = GuideStage.PLACEMENT, supported = true, peopleClear = true, tipProtected = true),
        20, 1, "p2", 1000, t)
    private fun observe(g: StandupGuideState, now: Long, t: TelemetryFrame = live(),
        generation: Long = 1, real: Boolean = true, fresh: Boolean = true, config: String = "p2") =
        StandupGuideFlow.observe(g, real, fresh, 21, generation, config, t, now)
    private fun verified(): StandupGuideState {
        val evidence = checkNotNull(pending().take(ack(passHex), 1120, 1, 1000))
        return observe(StandupGuideFlow.acceptPreflight(confirmed(), evidence), 1120)
    }

    @Test fun cppRequestVectorsIncludeSignedNonceHalvesAndZeroRemainingBytes() {
        assertArrayEquals(hex("a55a022a17017856341200000000000000000000000000000000a4fe"),
            pending().let { StandPreflightRequests().begin(42, 0x12345678L, 1100, 1, 1000) })
        val tracker = StandPreflightRequests()
        assertArrayEquals(hex("a55a022b1701fffffeff00000000000000000000000000000000c7b8"),
            tracker.begin(43, 0xfffeffffL, 1100, 1, 1000))
        assertTrue(checkNotNull(tracker.take(ack("a55a832b17000000025107000000fffffeff00000000955d"),1120,1,1000)).passed)
        assertNull(StandPreflightRequests().begin(1, 0, 1100, 1, 1000))
    }

    @Test fun cppSuccessCanEnterMenuButOnlyIndependentActionCanStart() {
        val verified = verified()
        assertTrue(verified.allVerified)
        assertEquals(7L, verified.preflightConfigVersion)
        assertEquals(GuideStage.VERIFY, verified.stage)
        assertFalse(StandupGuideFlow.canStart(verified,1120))
        val menu = StandupGuideFlow.enterMenu(verified,1120)
        assertEquals(GuideStage.MENU,menu.stage)
        assertTrue(StandupGuideFlow.canStart(menu,1120))
        assertTrue(StandupGuideFlow.canStart(observe(menu,1300),1300))
        assertFalse(StandupGuideFlow.canStart(menu,1600))
        assertEquals(GuideStage.VERIFY,StandupGuideFlow.enterMenu(verified,1600).stage)
        assertEquals(GuideStage.VERIFY,observe(menu,1600).stage)
        assertTrue(observe(menu,1600).notice.contains("过期"))
        assertFalse(StandupGuideFlow.canStart(StandupGuideState(),1120))
    }

    @Test fun cppRejectionsOverrideRoundedLocalGeometryAndNeedNewSuccess() {
        val vectors = listOf(
            "a55a832a17040a000251070000007856341200000000f067" to "START_FOLD",
            "a55a832a17040d0002510700000078563412000000006f0f" to "MIT",
            "a55a832a1701000002510700000078563412000000007665" to "忙",
            "a55a832a170500000251070000007856341200000000fe26" to "不支持")
        for ((wire,reason) in vectors) {
            val result = checkNotNull(pending().take(ack(wire),1120,1,1000))
            assertFalse(result.passed)
            assertTrue(result.detail.contains(reason))
            val rounded = live().copy(qHipRad = floatArrayOf(-.435f,.635f,-.435f,.635f))
            assertTrue(StandupGuideChecks.geometry(rounded.qHipRad,.998f).all { it.passed == true })
            val rejected = observe(StandupGuideFlow.acceptPreflight(confirmed(rounded),result),1120,rounded)
            assertFalse(rejected.allVerified)
            assertEquals(GuideStage.VERIFY,StandupGuideFlow.enterMenu(rejected,1120).stage)
        }
        assertTrue(verified().allVerified)
    }

    @Test fun requestOwnershipRejectsReplayWrongContextMalformedAndExpiredReplies() {
        val pass = ack(passHex)
        val tracker = pending()
        assertNull(tracker.take(pass.copy(seq = 41),1120,1,1000))
        assertNull(tracker.take(pass.copy(cmdId = 0x14),1120,1,1000))
        assertFalse(checkNotNull(pending().take(pass.copy(detailU32 = 1),1120,1,1000)).passed)
        assertNull(tracker.take(pass,1120,2,1000))
        assertNull(tracker.take(pass,1120,1,1001))
        assertTrue(checkNotNull(tracker.take(pass,1120,1,1000)).passed)
        assertNull(tracker.take(pass,1121,1,1000))
        assertFalse(checkNotNull(pending().take(pass,1600,1,1000)).passed)
        assertFalse(checkNotNull(pending().take(pass,1099,1,1000)).passed)
        assertFalse(checkNotNull(pending().take(pass.copy(reservedU32=1),1120,1,1000)).passed)
        assertFalse(checkNotNull(pending().take(pass.copy(resultI16=intArrayOf(0,0,7,0)),1120,1,1000)).passed)
        assertFalse(checkNotNull(pending().take(pass.copy(resultI16=intArrayOf(10,0x5102,7,0)),1120,1,1000)).passed)
        assertFalse(checkNotNull(pending().take(pass.copy(status=5,detailU32=0,resultI16=IntArray(4)),1120,1,1000)).passed)
        val corrupt = hex(passHex).also { it[10]=(it[10].toInt() xor 1).toByte() }
        assertNull(BridgeProtocol.decodeAck(corrupt))
    }

    @Test fun onePendingQueryPacingNewNoncesAndUnsignedConfiguration() {
        val tracker = pending()
        assertNull(tracker.begin(43,22,1200,1,1000))
        tracker.take(ack(passHex),1120,1,1000)
        assertNull(tracker.begin(43,22,1299,1,1000))
        assertNull(tracker.begin(43,0x12345678L,1300,1,1000))
        assertNotNull(tracker.begin(43,22,1300,1,1000))
        tracker.cancel()
        assertNull(tracker.take(ack(passHex),1310,1,1000))
        val high = ack(passHex).copy(resultI16=intArrayOf(0,0x5102,-1,-2))
        assertEquals(0xfffeffffL,pending().take(high,1120,1,1000)?.configVersion)
    }

    @Test fun successRevokedOnConfigFaultPoseConnectionOrReplayAndOldFirmwareCannotPass() {
        val menu = StandupGuideFlow.enterMenu(verified(),1120)
        val invalid = listOf(
            observe(menu,1121,generation=2), observe(menu,1121,real=false),observe(menu,1121,fresh=false),
            observe(menu,1121,config="p3"),observe(menu,1121,t=live().copy(rlFault=4)),
            observe(menu,1121,t=live().copy(rlMode=3)),
            observe(menu,1121,t=live().copy(qHipRad=floatArrayOf(-.3f,.55f,-.37f,.56f))))
        for (g in invalid) { assertNull(g.confirmedAtMs); assertFalse(StandupGuideFlow.canStart(g,1121)) }
        val changed = menu.preflight!!.copy(configVersion=8,sentMs=1300)
        assertNull(StandupGuideFlow.acceptPreflight(menu,changed).confirmedAtMs)
        val old = observe(confirmed(),1120)
        assertFalse(old.allVerified)
        assertEquals(GuideStage.VERIFY,StandupGuideFlow.enterMenu(old,1120).stage)
        val cached = StandupGuideFlow.observe(confirmed(),true,true,20,1,"p2",live(),1120)
        assertFalse(cached.appPassed)
    }

    @Test fun malformedOrBusyReplacesPriorPassAndOnlyFreshSuccessRestoresMenu() {
        val menu = StandupGuideFlow.enterMenu(verified(),1120)
        for (reply in listOf(ack(passHex).copy(status=1), ack(passHex).copy(reservedU32=1),
            ack(passHex).copy(detailU32=99))) {
            val rejectedEvidence = checkNotNull(pending().take(reply,1121,1,1000))
            val rejected = observe(StandupGuideFlow.acceptPreflight(menu,rejectedEvidence),1121)
            assertFalse(StandupGuideFlow.canStart(rejected,1121))
            assertFalse(rejected.allVerified)
            val recovered = observe(StandupGuideFlow.acceptPreflight(rejected,
                checkNotNull(pending().take(ack(passHex),1130,1,1000))),1130)
            assertEquals(GuideStage.VERIFY,recovered.stage)
            assertTrue(StandupGuideFlow.canStart(StandupGuideFlow.enterMenu(recovered,1130),1130))
        }
    }
}
