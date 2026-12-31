package com.mc02.balance

import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.TelemetryExtFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.recording.SensorColumns
import com.mc02.balance.recording.SessionRecorder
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
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SessionRecorderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun export(log: DiagnosticLog, csv: Boolean, id: String? = null): File {
        val target = tmp.newFile()
        val done = CountDownLatch(1)
        var failure: String? = null
        log.recorder.export(id, csv, { target.outputStream() }) {
            failure = it
            done.countDown()
        }
        assertTrue(done.await(20, TimeUnit.SECONDS))
        assertNull(failure)
        return target
    }

    @Test fun identicalPacketsSurviveBeyondDisplayHistory() {
        val log = DiagnosticLog(tmp.root)
        try {
            log.connection("BLE_GATT", true)
            val frame = TelemetryFrame(seq = 7, uptimeMs = 123L)
            repeat(600) { log.receive(frame) }
            log.connection("BLE_GATT", false)
            val lines = export(log, true).readLines()
            val columns = lines.first().split(',')
            val seq = columns.indexOf("seq")
            val uptime = columns.indexOf("mc02_uptime_ms")
            assertEquals(601, lines.size)
            lines.drop(1).forEach {
                val fields = it.split(',')
                assertEquals("7", fields[seq])
                assertEquals("123", fields[uptime])
            }
            assertEquals(600, export(log, false).useLines { rows -> rows.count { " TLM " in it } })
        } finally {
            log.close()
        }
    }

    @Test fun failedExportCanRetryWithoutInterruptingSession() {
        val log = DiagnosticLog(tmp.root)
        try {
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 1))
            val done = CountDownLatch(1)
            var failure: String? = null
            log.recorder.export(null, true, { null }) {
                failure = it
                done.countDown()
            }
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertNotNull(failure)
            assertFalse(log.recorder.state.value.exporting)
            val id = requireNotNull(log.recorder.state.value.active)
            log.receive(TelemetryFrame(seq = 2))
            val lines = export(log, true, id).readLines()
            val seq = lines.first().split(',').indexOf("seq")
            assertEquals(listOf("1", "2"), lines.drop(1).map { it.split(',')[seq] })
            assertEquals(id, log.recorder.state.value.active)
        } finally {
            log.close()
        }
    }

    @Test fun autoStartKeepsEveryPacketAcrossOldLimitsAndSequenceWrap() {
        val log = DiagnosticLog(tmp.root)
        try {
            log.connection("BLE_GATT", true)
            log.request(BridgeProtocol.encodeAppCommand(119, 13), "BLE_GATT")
            log.receive(AckFrame(119, 13, 0, intArrayOf(2000, 0, 0, 0), 0))
            repeat(12000) { n ->
                if (n == 300) log.connection("BLE_GATT", true)
                if (n % 10 == 1) log.receive(BridgeStatusFrame(
                    seq = (n / 10) and 255, picoUptimeMs = n * 20L, lx = 0.125f, buttons = 9
                ))
                log.receive(TelemetryFrame(
                    seq = n and 255, uptimeMs = n * 20L, statusFlags = 159,
                    gyroRadS = floatArrayOf(1.5f, 2.5f, 3.5f), accMps2 = floatArrayOf(4f, 5f, 6f),
                    motorOnlineMask = 63, maxMotorTempC = 41, inferLastUs = 1181
                ))
            }
            log.connection("BLE_GATT", false)
            val csv = export(log, true)
            assertEquals(1, log.recorder.state.value.sessions.size)
            csv.bufferedReader().use { input ->
                val columns = input.readLine().split(',')
                assertEquals(columns.size, columns.distinct().size)
                repeat(12000) { n ->
                    val fields = input.readLine().split(',')
                    assertEquals(columns.size, fields.size)
                    assertEquals((n * 20).toString(), fields[columns.indexOf("mc02_uptime_ms")])
                    if (n <= 1) {
                        val row = columns.zip(fields).toMap()
                        assertEquals(if (n == 0) "" else "0.125", row["ds5_lx"])
                        assertEquals("119", row["last_ack_seq"])
                        assertEquals("13", row["last_request_cmd"])
                        assertEquals("3.5", row["gyro_z_rads"])
                        assertEquals("5.0", row["acc_y_mps2"])
                        assertEquals("1", row["hw_enabled"])
                        assertEquals("41", row["max_motor_temp_c"])
                    }
                }
                assertNull(input.readLine())
            }
            val raw = export(log, false)
            assertTrue(raw.length() > 8L * 1024 * 1024)
            assertEquals(12000, raw.useLines { lines -> lines.count { " TLM " in it && "acc_z_mps2=6.0" in it } })
            assertEquals(1200, raw.useLines { lines -> lines.count { " PICO " in it && "ds5_buttons=9" in it } })
            assertFalse(raw.useLines { lines -> lines.any { "序号跳变" in it } })
        } finally {
            log.close()
        }
    }

    @Test fun exportingLiveSnapshotDoesNotBlockRecordingOrMixSessions() = runBlocking {
        val log = DiagnosticLog(tmp.root)
        val output = ByteArrayOutputStream()
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        val done = CountDownLatch(1)
        try {
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 1))
            log.recorder.export(null, true, {
                started.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                output
            }) { done.countDown() }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val id = requireNotNull(log.recorder.state.value.active)
            log.receive(TelemetryFrame(seq = 2))
            log.connection("WIFI_UDP", false)
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 3))
            withTimeout(5000) { log.recorder.state.first { it.sessions.size == 2 && it.samples == 1L } }
            release.countDown()
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(2, output.toString("UTF-8").lineSequence().count { it.isNotBlank() })
            assertEquals(3, export(log, true, id).readLines().size)
            assertEquals(2, export(log, true).readLines().size)
            log.connection("BLE_GATT", false) // unrelated scan failure
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 4))
            assertEquals(3, export(log, true).readLines().size)
            assertEquals(2, log.recorder.state.value.sessions.size)
        } finally {
            release.countDown()
            log.close()
        }
    }

    @Test fun reopenedRecorderRetainsHistoryAndCanExportOldLog() {
        File(tmp.root, "diagnostics.log").writeText("previous recording")
        val log = DiagnosticLog(tmp.root)
        log.connection("DEMO_SIM", true)
        log.receive(TelemetryFrame())
        log.connection("DEMO_SIM", false)
        log.connection("BLE_GATT", true)
        log.receive(TelemetryFrame(seq = 101))
        log.connection("BLE_GATT", false)
        val saved = export(log, true)
        log.close()
        val reopened = DiagnosticLog(tmp.root)
        try {
            assertEquals(saved.readText(), export(reopened, true).readText())
            assertEquals(2, reopened.recorder.state.value.sessions.size)
            assertEquals("previous recording", export(reopened, false, "diagnostics").readText())
        } finally {
            reopened.close()
        }
    }

    @Test fun fullSensorExtAndMarkersStreamToCsvWithZeroCap() {
        assertEquals("\"坡道, \"\"test\"\"\"", SensorColumns.escapeCsv("坡道, \"test\""))
        assertEquals(153, SensorColumns.columns.size)
        assertEquals(47, SensorColumns.extValues(null).size)
        assertTrue(SensorColumns.extValues(null).all { it == null })
        assertEquals(19, SensorColumns.wpmValues(null, 0L).size)
        assertTrue(SensorColumns.wpmValues(null, 0L).all { it == null })

        val log = DiagnosticLog(tmp.root)
        try {
            log.connection("WIFI_UDP", true)
            val leftPose = WheelLegKinematics.solveLeft(0.50f, -0.20f)
            val rightPose = WheelLegKinematics.solveRight(0.45f, -0.25f)
            log.updateKinematics(leftPose, rightPose)
            log.receiveWpmPower(
                WpmPowerTelemetry(
                    online = true,
                    host = "192.168.4.100",
                    voltageV = 24.0f,
                    currentA = 6.5f,
                    powerW = 156.0f,
                    boardTempC = 31.5f,
                    chipTempC = 42.0f,
                    energyMwh = 123.4f,
                    chargeMah = 5.1f,
                    meterTimeMs = 98765L,
                    outputOn = true,
                    protectBypassed = false,
                    protectOtp = true,
                    protectOvp = false,
                    protectUvp = false,
                    protectOcp = false,
                    wifiMode = "sta",
                    uptimeMs = 98765L,
                    sampleCount = 12L,
                    baselineVoltageV = 25.0f,
                    minVoltageV = 23.8f,
                    peakCurrentA = 8.2f,
                    peakPowerW = 198.0f,
                    lastUpdateMs = 1000L
                )
            )

            val extFrame = TelemetryExtFrame(
                seq = 9,
                uptimeMs = 4567L,
                dqHipRadS = floatArrayOf(1.25f, -0.5f, 0.75f, -1.0f),
                qHipTargetRad = floatArrayOf(0.42f, -0.22f, 0.43f, -0.23f),
                hipTempC = intArrayOf(38, 39, 40, 41),
                wheelTempC = intArrayOf(35, 36),
                hipFaultState = intArrayOf(0, 1, 0, 2),
                gimbalYawRad = 0.35f,
                gimbalPitchRad = -0.12f,
                gimbalDyawRadS = 0.8f,
                gimbalDpitchRadS = -0.4f,
                gimbalTauNm = floatArrayOf(0.15f, -0.05f),
                headImuRpyDeg = floatArrayOf(1.5f, -2.5f, 90.0f),
                rlAction = floatArrayOf(0.125f, -0.25f, 0.5f, -0.75f, 1.0f, -1.0f),
                l0M = floatArrayOf(0.245f, 0.248f),
                vEstMps = 1.375f,
                staggerMm = 12.5f,
                batteryV = 25.4f,
                busCurrentA = 8.25f,
                handoffDwellMs = 300,
                standupMode = 4,
                standupPhase = 5,
                chassisMode = 2,
                blendWeightPct = 85,
                guardFlags = 0x3F,
                activeKeymapId = 3,
                activeKeymapHash = 0xABCD
            )
            log.receive(extFrame)
            log.receive(BridgeStatusFrame(seq = 4, picoUptimeMs = 4560L, lx = 0.5f, buttons = 3))
            log.addMarker("台阶起步")

            val tFrame1 = TelemetryFrame(
                seq = 10,
                uptimeMs = 4580L,
                qHipRad = floatArrayOf(0.50f, -0.20f, 0.45f, -0.25f),
                accMps2 = floatArrayOf(0f, 3f, 4f)
            )
            log.receive(tFrame1)
            log.receive(tFrame1.copy(seq = 11, uptimeMs = 4600L))
            log.connection("WIFI_UDP", false)

            val lines = export(log, true).readLines()
            assertEquals(3, lines.size)
            val columns = lines.first().split(',')
            assertEquals(153, columns.size)
            assertEquals(columns.size, columns.distinct().size)
            assertTrue(log.recorder.state.value.wpmSamples >= 1L)

            val row1Fields = lines[1].split(',')
            val row2Fields = lines[2].split(',')
            assertEquals(153, row1Fields.size)
            assertEquals(153, row2Fields.size)

            val row1 = columns.zip(row1Fields).toMap()
            val row2 = columns.zip(row2Fields).toMap()
            assertEquals("1.25", row1["dq_lf_rads"])
            assertEquals("0.35", row1["gimbal_yaw_rad"])
            assertEquals("0.125", row1["rl_act_0"])
            assertEquals("1.375", row1["v_est_mps"])
            assertEquals("12.5", row1["stagger_mm"])
            assertEquals("25.4", row1["battery_v"])
            assertEquals("4", row1["standup_mode"])
            assertTrue(row1["wpm_epoch_ms"].orEmpty().isNotEmpty())
            assertEquals("24.0", row1["wpm_voltage_v"])
            assertEquals("6.5", row1["wpm_current_a"])
            assertEquals("156.0", row1["wpm_power_w"])
            assertEquals("31.5", row1["wpm_board_temp_c"])
            assertEquals("42.0", row1["wpm_chip_temp_c"])
            assertEquals("123.4", row1["wpm_energy_mwh"])
            assertEquals("5.1", row1["wpm_charge_mah"])
            assertEquals("98765", row1["wpm_meter_time_ms"])
            assertEquals("1", row1["wpm_output_on"])
            assertEquals("0", row1["wpm_protect_bypassed"])
            assertEquals("1", row1["wpm_protect_otp"])
            assertEquals("0", row1["wpm_protect_ovp"])
            assertEquals("0", row1["wpm_protect_uvp"])
            assertEquals("0", row1["wpm_protect_ocp"])
            assertEquals("23.8", row1["wpm_min_voltage_v"])
            assertEquals("8.2", row1["wpm_peak_current_a"])
            assertEquals("198.0", row1["wpm_peak_power_w"])
            assertEquals("4.0", row1["wpm_bus_sag_pct"])
            assertEquals("台阶起步", row1["event_marker"])
            assertEquals(leftPose.virtualLengthM.toString(), row1["l0_left_m"])
            assertEquals("5.0", row1["acc_norm_mps2"])

            // Pending marker must be cleared immediately after the next telemetry CSV row.
            assertEquals("", row2["event_marker"])
        } finally {
            log.close()
        }
    }

    @Test fun slimLogModeSkipsTelemetryRowsWhileKeepingFullCsvAndEvents() {
        val log = DiagnosticLog(tmp.root)
        try {
            log.setSlimLogOnly(true)
            log.connection("WIFI_UDP", true)
            log.addMarker("开始耐力")
            log.receive(AckFrame(5, BridgeProtocol.ACT_ARM_TELEOP, 0, IntArray(4), 0L))
            repeat(2000) { n ->
                if (n % 10 == 0) {
                    log.receive(TelemetryExtFrame(seq = n and 255, batteryV = 24.8f))
                    log.receive(BridgeStatusFrame(seq = (n / 10) and 255, lx = 0.25f))
                }
                log.receive(TelemetryFrame(seq = n and 255, uptimeMs = n * 20L))
            }
            log.connection("WIFI_UDP", false)

            val csv = export(log, true)
            assertEquals(2001, csv.useLines { it.count() })

            val rawLog = export(log, false)
            assertTrue("Expected slim .log < 5 KB, was ${rawLog.length()} bytes", rawLog.length() < 5L * 1024L)
            val logText = rawLog.readText()
            assertTrue("MARKER 开始耐力" in logText)
            assertTrue("APP ACK" in logText)
            assertFalse(" TLM " in logText)
            assertFalse(" PICO " in logText)
            assertFalse(" EXT " in logText)
        } finally {
            log.close()
        }
    }

    @Test fun sessionNameSanitizationAndValidationCoversChineseSpacesIllegalCharsAndCollisions() {
        assertEquals("操场测试 P4_12-31", SessionRecorder.sanitizeSessionName("  操场测试  P4_12-31.csv  "))
        assertEquals("Run_1_左前_", SessionRecorder.sanitizeSessionName("Run/1\\左前:*?\"<>|.LOG"))
        assertEquals("MC02 平地-起身_v4", SessionRecorder.sanitizeSessionName("MC02\u0000 平地-起身_v4..."))
        assertEquals("", SessionRecorder.sanitizeSessionName("///\\:*?\"<>|"))
        assertEquals("", SessionRecorder.sanitizeSessionName("   ...   "))

        assertTrue(SessionRecorder.validateSessionName("操场 P4_1", listOf("old-1"), "old-1").ok)
        assertFalse(SessionRecorder.validateSessionName("   ", listOf("old-1"), "old-1").ok)
        assertFalse(SessionRecorder.validateSessionName("///", listOf("old-1"), "old-1").ok)
        assertFalse(SessionRecorder.validateSessionName("CON", listOf("old-1"), "old-1").ok)
        assertFalse(SessionRecorder.validateSessionName("aux.log", listOf("old-1"), "old-1").ok)
        assertFalse(SessionRecorder.validateSessionName("diagnostics", listOf("old-1"), "old-1").ok)
        assertFalse(SessionRecorder.validateSessionName("a".repeat(81), listOf("old-1"), "old-1").ok)
        assertFalse(SessionRecorder.validateSessionName("Session_A", listOf("session_a", "old-1"), "old-1").ok)
        assertTrue(SessionRecorder.validateSessionName("old-1", listOf("old-1"), "old-1").ok)
    }

    @Test fun renameSessionAtomicallyRenamesPairedCsvAndLogAndPreservesRowsOrderAndReopen() = runBlocking {
        val log = DiagnosticLog(tmp.root)
        try {
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 1, uptimeMs = 20L))
            log.receive(TelemetryFrame(seq = 2, uptimeMs = 40L))
            log.connection("WIFI_UDP", false)
            withTimeout(5000) { log.recorder.state.first { it.active == null && it.sessions.size == 1 } }
            val oldId = log.recorder.state.value.sessions.first().id

            // Rename with Chinese, space, illegal chars, and trailing .csv
            val done = CountDownLatch(1)
            var renamedId: String? = null
            var renameErr: String? = null
            log.recorder.rename(oldId, "操场测试 P4/2:好.csv") { newId, err ->
                renamedId = newId
                renameErr = err
                done.countDown()
            }
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertNull(renameErr)
            assertEquals("操场测试 P4_2_好", renamedId)

            val recDir = File(tmp.root, "recordings")
            assertFalse(File(recDir, "$oldId.csv").exists())
            assertFalse(File(recDir, "$oldId.log").exists())
            assertTrue(File(recDir, "$renamedId.csv").isFile)
            assertTrue(File(recDir, "$renamedId.log").isFile)

            val updated = log.recorder.state.value.sessions.first()
            assertEquals(renamedId, updated.id)
            assertEquals(2L, updated.sampleCount)
            assertEquals(3, export(log, true, renamedId).readLines().size)
            assertEquals(2, export(log, false, renamedId).useLines { rows -> rows.count { " TLM " in it } })
        } finally {
            log.close()
        }

        val reopened = DiagnosticLog(tmp.root)
        try {
            withTimeout(5000) { reopened.recorder.state.first { it.sessions.isNotEmpty() } }
            val entry = reopened.recorder.state.value.sessions.first()
            assertEquals("操场测试 P4_2_好", entry.id)
            assertEquals(2L, entry.sampleCount)
        } finally {
            reopened.close()
        }
    }

    @Test fun renameSessionRejectsActiveLegacyEmptyAndDuplicateCollisionsWithoutCorruptingFiles() = runBlocking {
        File(tmp.root, "diagnostics.log").writeText("legacy")
        val log = DiagnosticLog(tmp.root)
        try {
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 1))
            withTimeout(5000) { log.recorder.state.first { it.active != null } }
            val activeId = requireNotNull(log.recorder.state.value.active)

            fun tryRename(oldId: String, newName: String): Pair<String?, String?> {
                val done = CountDownLatch(1)
                var res: Pair<String?, String?> = null to null
                log.recorder.rename(oldId, newName) { nid, err ->
                    res = nid to err
                    done.countDown()
                }
                assertTrue(done.await(5, TimeUnit.SECONDS))
                return res
            }

            assertNotNull(tryRename(activeId, "录制中改名").second)
            assertNotNull(tryRename("diagnostics", "旧日志改名").second)

            log.connection("WIFI_UDP", false)
            withTimeout(5000) { log.recorder.state.first { it.active == null && it.sessions.any { s -> s.id == activeId } } }
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 2))
            log.connection("WIFI_UDP", false)
            withTimeout(5000) { log.recorder.state.first { it.active == null && it.sessions.count { s -> s.id != "diagnostics" } == 2 } }

            val savedIds = log.recorder.state.value.sessions.filter { it.id != "diagnostics" }.map { it.id }
            assertNotNull(tryRename(savedIds[0], "///").second)
            assertNotNull(tryRename(savedIds[0], savedIds[1]).second)
            assertTrue(File(File(tmp.root, "recordings"), "${savedIds[0]}.csv").isFile)
            assertTrue(File(File(tmp.root, "recordings"), "${savedIds[1]}.csv").isFile)
        } finally {
            log.close()
        }
    }

    @Test fun ds5BtDroppedWritesExplicitLogLineAndCsvEventMarker() {
        val log = DiagnosticLog(tmp.root)
        try {
            log.connection("WIFI_UDP", true)
            log.receive(TelemetryFrame(seq = 1, uptimeMs = 20L, statusFlags = BridgeProtocol.TLM_STATUS_ARMED or BridgeProtocol.TLM_STATUS_DS5_ONLINE, rlMode = 2, ds5Battery = 1))
            log.recordDs5BtDropped(source = "0x84", armed = true, rlMode = 2, lastBatteryRaw = 1, picoFlags = 0x34)
            log.receive(TelemetryFrame(seq = 2, uptimeMs = 40L, statusFlags = BridgeProtocol.TLM_STATUS_ARMED, rlMode = 2, ds5Battery = 0))
            log.connection("WIFI_UDP", false)

            val csvLines = export(log, true).readLines()
            val cols = csvLines.first().split(',')
            val markerIdx = cols.indexOf("event_marker")
            assertTrue(markerIdx >= 0)
            assertEquals("DS5_BT_DROPPED", csvLines[2].split(',')[markerIdx])

            val rawLog = export(log, false).readText()
            assertTrue(rawLog.contains("DS5_BT_DROPPED source=0x84 armed=1 rl_mode=2 last_bat=1 pico_flags=0x34"))
            assertTrue(rawLog.contains("MARKER DS5_BT_DROPPED"))
        } finally {
            log.close()
        }
    }
}
