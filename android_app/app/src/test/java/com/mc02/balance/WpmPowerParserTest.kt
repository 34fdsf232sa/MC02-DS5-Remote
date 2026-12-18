package com.mc02.balance

import com.mc02.balance.transport.WpmNetworkDiagnostics
import com.mc02.balance.transport.WpmPowerParser
import com.mc02.balance.transport.WpmPowerTelemetry
import org.junit.Assert.*
import org.junit.Test

class WpmPowerParserTest {
    @Test fun discoveryRequiresSoftApSubnetButManualHostsAllowOtherWifi() {
        assertTrue(WpmNetworkDiagnostics.onDiscoverySubnet("192.168.4.102"))
        assertFalse(WpmNetworkDiagnostics.onDiscoverySubnet("192.168.40.1"))
        assertFalse(WpmNetworkDiagnostics.onDiscoverySubnet("192.168.4.255"))
        assertTrue(WpmNetworkDiagnostics.validHost("10.0.0.2:8080"))
        assertTrue(WpmNetworkDiagnostics.validHost("wpm.local"))
        for (bad in listOf("", "user@host", ":80", "bad host", "1.2.3.999", "wpm:0", "wpm:65536")) {
            assertFalse(bad, WpmNetworkDiagnostics.validHost(bad))
        }
    }

    @Test fun separatesTimeoutRefusalRoutingAndPermissions() {
        assertEquals("连接或读取超时", WpmNetworkDiagnostics.error(java.net.SocketTimeoutException()))
        assertEquals("连接被拒绝", WpmNetworkDiagnostics.error(java.net.ConnectException("ECONNREFUSED")))
        assertEquals("地址不可达", WpmNetworkDiagnostics.error(java.net.NoRouteToHostException()))
        assertEquals("无网络访问权限", WpmNetworkDiagnostics.error(SecurityException()))
    }

    @Test fun newMeterDoesNotInheritOldPeaks() {
        val prev = WpmPowerTelemetry(host = "192.168.4.100", sampleCount = 10, peakPowerW = 500f)
        val next = WpmPowerParser.parseStateJson(
            "192.168.4.101", """{"voltage_v":25,"output_on":true,"power_w":7}""", prev
        )!!
        assertEquals(1L, next.sampleCount)
        assertEquals(7f, next.peakPowerW, 0f)
    }

    @Test
    fun parsesExactF3aeb4bWpmLatestJson() {
        val rawJson = """
            {"host_ts_utc":"2026-12-17T11:53:08.370Z","host_monotonic_s":169134.062503,"wpm_host":"192.168.4.100","voltage_v":25.397,"current_a":0.0,"power_w":0.0,"board_temp_c":26.09,"chip_temp_c":34.3,"energy_mwh":0.0,"charge_mah":0.0,"meter_time_ms":1973910,"output_on":false,"protect_bypassed":false,"protect":{"otp":0,"ovp":0,"uvp":0,"ocp":0},"wifi_mode":"sta","uptime_ms":1973910,"sample_count":607,"min_voltage_v":25.396,"peak_current_a":0.0,"peak_power_w":0.0}
        """.trimIndent()

        val parsed = WpmPowerParser.parseStateJson(
            host = "192.168.4.100",
            rawJson = rawJson,
            prev = WpmPowerTelemetry(),
            nowMs = 1700000000000L
        )
        assertNotNull(parsed)
        val t = parsed!!
        assertTrue(t.online)
        assertEquals("192.168.4.100", t.host)
        assertEquals(25.397f, t.voltageV, 1e-4f)
        assertEquals(0.0f, t.currentA, 1e-4f)
        assertEquals(0.0f, t.powerW, 1e-4f)
        assertEquals(26.09f, t.boardTempC, 1e-3f)
        assertEquals(34.3f, t.chipTempC, 1e-3f)
        assertEquals(0.0f, t.energyMwh, 1e-4f)
        assertEquals(0.0f, t.chargeMah, 1e-4f)
        assertEquals(1973910L, t.meterTimeMs)
        assertEquals(1973910L, t.uptimeMs)
        assertFalse(t.outputOn)
        assertFalse(t.protectBypassed)
        assertFalse(t.protectOtp)
        assertFalse(t.protectOvp)
        assertFalse(t.protectUvp)
        assertFalse(t.protectOcp)
        assertFalse(t.hasAnyProtectTrip)
        assertEquals("sta", t.wifiMode)
        assertEquals(1L, t.sampleCount)
        assertEquals(25.397f, t.baselineVoltageV, 1e-4f)
        assertEquals(25.397f, t.minVoltageV, 1e-4f)
        assertEquals(0.0f, t.busSagPct, 1e-4f)
        assertEquals(1700000000000L, t.lastUpdateMs)
    }

    @Test
    fun rejectsMalformedOrIncompleteStateJson() {
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", ""))
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", "{bad"))
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", "[]"))
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", """{"output_on":true}"""))
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", """{"voltage_v":"24.0","output_on":true}"""))
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", """{"voltage_v":24.0}"""))
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", """{"voltage_v":24.0,"output_on":1}"""))
    }

    @Test
    fun tracksRunningBaselineMinPeakAndBusSag() {
        val s1 = WpmPowerParser.parseStateJson(
            "192.168.4.100",
            """{"voltage_v":25.0,"current_a":1.5,"power_w":37.5,"output_on":true}""",
            WpmPowerTelemetry()
        )!!
        assertEquals(1L, s1.sampleCount)
        assertEquals(25.0f, s1.baselineVoltageV, 1e-4f)
        assertEquals(25.0f, s1.minVoltageV, 1e-4f)
        assertEquals(1.5f, s1.peakCurrentA, 1e-4f)
        assertEquals(37.5f, s1.peakPowerW, 1e-4f)
        assertEquals(0.0f, s1.busSagPct, 1e-4f)

        val s2 = WpmPowerParser.parseStateJson(
            "192.168.4.100",
            """{"voltage_v":22.5,"current_a":10.0,"power_w":225.0,"output_on":true}""",
            s1
        )!!
        assertEquals(2L, s2.sampleCount)
        assertEquals(25.0f, s2.baselineVoltageV, 1e-4f)
        assertEquals(22.5f, s2.minVoltageV, 1e-4f)
        assertEquals(10.0f, s2.peakCurrentA, 1e-4f)
        assertEquals(225.0f, s2.peakPowerW, 1e-4f)
        assertEquals(10.0f, s2.busSagPct, 1e-3f)

        val s3 = WpmPowerParser.parseStateJson(
            "192.168.4.100",
            """{"voltage_v":24.0,"current_a":4.0,"power_w":96.0,"output_on":true}""",
            s2
        )!!
        assertEquals(3L, s3.sampleCount)
        assertEquals(25.0f, s3.baselineVoltageV, 1e-4f)
        assertEquals(22.5f, s3.minVoltageV, 1e-4f)
        assertEquals(10.0f, s3.peakCurrentA, 1e-4f)
        assertEquals(225.0f, s3.peakPowerW, 1e-4f)
        assertEquals(4.0f, s3.busSagPct, 1e-3f)
    }

    @Test
    fun parsesNestedAndTopLevelProtectFlags() {
        val nested = WpmPowerParser.parseStateJson(
            "192.168.4.100",
            """{"voltage_v":24.1,"output_on":false,"protect_bypassed":1,"protect":{"otp":1,"ovp":true,"uvp":0,"ocp":1}}"""
        )!!
        assertTrue(nested.protectBypassed)
        assertTrue(nested.protectOtp)
        assertTrue(nested.protectOvp)
        assertFalse(nested.protectUvp)
        assertTrue(nested.protectOcp)
        assertTrue(nested.hasAnyProtectTrip)

        val topLevel = WpmPowerParser.parseStateJson(
            "192.168.4.100",
            """{"voltage_v":21.5,"output_on":false,"protect_uvp":true}"""
        )!!
        assertFalse(topLevel.protectOtp)
        assertFalse(topLevel.protectOvp)
        assertTrue(topLevel.protectUvp)
        assertFalse(topLevel.protectOcp)
        assertTrue(topLevel.hasAnyProtectTrip)
    }

    @Test
    fun normalizesHostUrls() {
        assertEquals("192.168.4.100", WpmPowerParser.normalizeHost(" http://192.168.4.100/api/state?raw=1 "))
        assertEquals("192.168.4.100", WpmPowerParser.normalizeHost("HTTP://192.168.4.100/api/state"))
        assertEquals("192.168.4.1", WpmPowerParser.normalizeHost("https://192.168.4.1/"))
        assertEquals("192.168.4.1", WpmPowerParser.normalizeHost("HtTpS://192.168.4.1/"))
        assertEquals("", WpmPowerParser.normalizeHost("   "))
    }
}
