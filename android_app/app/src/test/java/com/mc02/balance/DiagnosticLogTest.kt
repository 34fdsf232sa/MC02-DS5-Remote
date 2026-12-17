package com.mc02.balance

import com.mc02.balance.protocol.*
import com.mc02.balance.transport.WpmPowerTelemetry
import com.mc02.balance.viewmodel.DiagnosticLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DiagnosticLogTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun packet(seq: Int, bytes: ByteArray) = ByteArray(64).apply {
        this[0] = BridgeProtocol.SOF0; this[1] = BridgeProtocol.SOF1
        this[2] = 0x85.toByte(); this[3] = seq.toByte(); this[4] = bytes.size.toByte()
        bytes.copyInto(this, 5, 0, minOf(57, bytes.size))
        val crc = BridgeProtocol.crc16Ccitt(this, 0, 62)
        this[62] = crc.toByte(); this[63] = (crc shr 8).toByte()
    }
    @Test fun fragmentedUtf8AndSeparateAcks() {
        val log = DiagnosticLog(tmp.root)
        val p = StreamFrameParser()
        val line = "FDCAN1: 共 8 帧 | TEC=3 REC=1 LEC=3 BO=0 EP=0 EW=0 TxFree=2\r\n".toByteArray()
        val data = packet(255, line.copyOfRange(0, 9)) + packet(0, line.copyOfRange(9, line.size))
        data.asList().chunked(17).forEach { p.feed(it.toByteArray()).forEach(log::receive) }
        log.receive(AckFrame(7, 2, 0, IntArray(4), 0L))
        assertTrue(log.snapshot().buses.single().contains("ACK 错误"))
        assertTrue(log.snapshot().ack.contains("status=0"))
        assertTrue(log.snapshot().lines.any { "共 8 帧" in it })
        log.close()
    }
    @Test fun ackTimingRequiresBothCommandAndSequence() {
        val log = DiagnosticLog(tmp.root)
        log.request(byteArrayOf(0, 0, 2, 9, 1), "BLE_GATT")
        log.receive(AckFrame(9, 2, 0, IntArray(4), 0L))
        assertFalse(log.snapshot().ack.contains("往返"))
        log.receive(AckFrame(9, 1, 0, IntArray(4), 0L))
        assertTrue(log.snapshot().ack.contains("往返"))
        log.frameErrors(2)
        assertEquals(2L, log.snapshot().invalid)
        assertTrue(log.snapshot().buses.isEmpty())
        log.close()
    }
    @Test fun corruptAndOversizeRejected() {
        val p = StreamFrameParser()
        val bad = packet(0, byteArrayOf(1)); bad[7] = 3
        assertEquals(1, p.feed(bad + packet(1, ByteArray(58)) + packet(2, ByteArray(57))).size)
        assertTrue(p.crcErrors >= 2)
    }
    @Test fun noSplicingAcrossGapOrStaleBusAfterDisconnect() {
        val log = DiagnosticLog(tmp.root)
        log.receive(TerminalChunk(4, "FDCAN1: TEC=2 ".toByteArray()))
        log.receive(TerminalChunk(6, "REC=3 LEC=3\n".toByteArray()))
        assertTrue(log.snapshot().buses.isEmpty())
        log.receive(TerminalChunk(7, "FDCAN2: TEC=1 REC=0 LEC=7\n".toByteArray()))
        assertTrue(log.snapshot().buses.single().contains("无新变化"))
        log.connection("BLE", false)
        assertTrue(log.snapshot().buses.isEmpty()); log.close()
    }
    @Test fun exportAfterStopKeepsTransitions() {
        val log = DiagnosticLog(tmp.root)
        log.connection("BLE_GATT", true)
        listOf(0, 5, 0).forEachIndexed { i, m -> log.receive(TelemetryFrame(seq=i, motorOnlineMask=m)) }
        log.connection("BLE_GATT", false)
        val done = CountDownLatch(1)
        val out = object : ByteArrayOutputStream() { override fun close() { done.countDown() } }
        log.export { out }
        assertTrue(done.await(3, TimeUnit.SECONDS))
        assertEquals(3, out.toString("UTF-8").lines().count { "mask=" in it })
        log.close()
    }

    @Test fun handlesExtTelemetryKeymapAndAutoManualRecordingControls() = runBlocking {
        val log = DiagnosticLog(tmp.root)
        suspend fun awaitRecording(expected: Boolean) {
            withTimeout(5_000) { log.recorder.state.first { (it.active != null) == expected } }
        }
        try {
            log.setAutoRecord(false)
            log.connection("WIFI_UDP", true)
            assertNull(log.recorder.state.value.active)

            log.startManualRecording()
            awaitRecording(true)
            log.receive(TelemetryExtFrame(seq = 12, batteryV = 24.5f, standupMode = 1, standupPhase = 4))
            log.receive(KeymapWirePayload(seq = 33, payload64 = ByteArray(64)))
            assertTrue(log.snapshot().lines.any { "KEYMAP seq=33 bytes=64" in it })
            assertFalse(log.snapshot().lines.any { "EXT seq=12" in it })

            // Manual recording stays active across transient disconnect
            log.connection("WIFI_UDP", false)
            awaitRecording(true)
            assertTrue(log.snapshot().recording)
            log.stopManualRecording()
            awaitRecording(false)
            assertFalse(log.snapshot().recording)

            // Enabling recordSim allows DEMO_SIM auto-recording when autoRecordEnabled is true
            log.setAutoRecord(true)
            log.setRecordSim(true)
            log.connection("DEMO_SIM", true)
            log.receive(TelemetryFrame(seq = 1))
            awaitRecording(true)
            assertTrue(log.snapshot().recording)
            log.connection("DEMO_SIM", false)
            awaitRecording(false)
            assertFalse(log.snapshot().recording)
        } finally {
            log.close()
        }
    }

    @Test fun parsesMc02CliRlDumpJsonAndResetsOnDisconnect() {
        val log = DiagnosticLog(tmp.root)
        val parser = StreamFrameParser()
        try {
            log.connection("WIFI_UDP", true)
            val rlDumpJson =
                """{"uptime_ms":123456,"standup_mode":"rl_unified_headless","profile":"p2_stand6_safe","profile_default_s":6,"rl_mode_id":0,"rl_mode":"Disabled","rl_fault_id":0,"rl_fault":"None","last_fault":"None","armed":0,"hw_enabled":0,"imu_online":1,"hips_online":1,"wheels_online":1,"full_model":0,"mit_pure_torque":1,"stop_incomplete":0,"disable_tx_fails":0}""" + "\r\n"
            val bytes = rlDumpJson.toByteArray()
            val frames = bytes.toList().chunked(50).flatMapIndexed { idx, chunk ->
                parser.feed(packet(idx and 0xFF, chunk.toByteArray()))
            }
            frames.forEach(log::receive)

            val parsed = requireNotNull(log.cliStatus.value)
            assertEquals("p2_stand6_safe", parsed.profile)
            assertEquals(6, parsed.profileDefaultS)
            assertEquals("rl_unified_headless", parsed.standupMode)
            assertEquals("Disabled", parsed.rlMode)
            assertEquals("None", parsed.rlFault)
            assertEquals("None", parsed.lastFault)
            assertFalse(parsed.stopIncomplete)
            assertEquals(0L, parsed.disableTxFails)
            assertTrue(parsed.updatedTime.isNotBlank())
            assertEquals(parsed, log.snapshot().cliStatus)

            val intModeLine =
                """{"profile":"p5_lqr8_safe","profile_default_s":8,"standup_mode":1,"rl_mode":"Active","rl_fault":"None","last_fault":"CanTxFailed","stop_incomplete":1,"disable_tx_fails":3}""" + "\n"
            val nextSeq = (bytes.toList().chunked(50).size) and 0xFF
            intModeLine.toByteArray().toList().chunked(50).forEachIndexed { offset, chunk ->
                parser.feed(packet((nextSeq + offset) and 0xFF, chunk.toByteArray())).forEach(log::receive)
            }
            val updated = requireNotNull(log.cliStatus.value)
            assertEquals("p5_lqr8_safe", updated.profile)
            assertEquals(8, updated.profileDefaultS)
            assertEquals("lqr_headless", updated.standupMode)
            assertEquals("CanTxFailed", updated.lastFault)
            assertTrue(updated.stopIncomplete)
            assertEquals(3L, updated.disableTxFails)

            log.connection("WIFI_UDP", false)
            assertNull(log.cliStatus.value)
            assertNull(log.snapshot().cliStatus)
        } finally {
            log.close()
        }
    }

    @Test fun receiveWpmPowerLogsTransitionsAndPowerTelemetry() {
        val log = DiagnosticLog(tmp.root)
        try {
            log.receiveWpmPower(
                WpmPowerTelemetry(
                    online = true,
                    host = "192.168.4.100",
                    voltageV = 25.0f,
                    currentA = 2.0f,
                    powerW = 50.0f,
                    boardTempC = 28.0f,
                    outputOn = true,
                    wifiMode = "sta",
                    baselineVoltageV = 25.0f
                )
            )
            log.receiveWpmPower(
                WpmPowerTelemetry(
                    online = true,
                    host = "192.168.4.100",
                    voltageV = 22.0f,
                    currentA = 12.0f,
                    powerW = 264.0f,
                    boardTempC = 45.0f,
                    outputOn = true,
                    protectOcp = true,
                    wifiMode = "sta",
                    baselineVoltageV = 25.0f
                )
            )
            log.receiveWpmPower(WpmPowerTelemetry(online = false, host = "192.168.4.100"))

            val lines = log.snapshot().lines
            assertTrue(lines.any { "WPM ONLINE" in it && "192.168.4.100" in it })
            assertTrue(lines.any { "WPM 25.00V" in it })
            assertTrue(lines.any { "WPM PROTECT TRIP" in it && "OCP" in it })
            assertTrue(lines.any { "WPM BUS SAG >= 10%" in it })
            assertTrue(lines.any { "WPM OFFLINE" in it })
        } finally {
            log.close()
        }
    }
}
