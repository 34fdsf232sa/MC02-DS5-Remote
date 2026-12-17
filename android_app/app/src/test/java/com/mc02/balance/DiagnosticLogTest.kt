package com.mc02.balance

import com.mc02.balance.protocol.*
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
}
