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
        assertNull(WpmPowerParser.parseStateJson("192.168.4.100", """{"voltage_v":24.0,"output_on":"maybe"}"""))
    }

    @Test
    fun parsesApProvisionModeFallbackIntegerAndStringOutputOnAndEnvelopes() {
        val apMode = WpmPowerParser.parseStateJson(
            "192.168.4.1",
            """{"voltage_v":24.8,"current_a":2.0,"output_on":1,"mode":"ap_provision"}"""
        )!!
        assertEquals("ap_provision", apMode.wifiMode)
        assertTrue(apMode.outputOn)
        assertEquals(49.6f, apMode.powerW, 1e-3f)

        val offInt = WpmPowerParser.parseStateJson(
            "192.168.4.1",
            """{"voltage_v":24.5,"output_on":0,"wifi_mode":"sta","mode":"ap_provision"}"""
        )!!
        assertFalse(offInt.outputOn)
        assertEquals("sta", offInt.wifiMode)

        val onStr = WpmPowerParser.parseStateJson(
            "192.168.4.100",
            """{"state":{"voltage_v":25.0,"current_a":3.0,"output_on":"true","mode":"sta"},"uptime_ms":5000}"""
        )!!
        assertTrue(onStr.outputOn)
        assertEquals(75.0f, onStr.powerW, 1e-3f)
        assertEquals("sta", onStr.wifiMode)
        assertEquals(5000L, onStr.uptimeMs)

        val dataWrapped = WpmPowerParser.parseStateJson(
            "192.168.4.100",
            """{"data":{"voltage_v":24.0,"current_a":1.5,"output_on":"off","mode":"ap_provision"}}"""
        )!!
        assertFalse(dataWrapped.outputOn)
        assertEquals(36.0f, dataWrapped.powerW, 1e-3f)
        assertEquals("ap_provision", dataWrapped.wifiMode)
    }

    @Test
    fun buildsPrivateLanDiscoveryCandidatesWithoutSelfIp() {
        assertTrue(WpmNetworkDiagnostics.isPrivateLanIpv4("192.168.4.102"))
        assertTrue(WpmNetworkDiagnostics.isPrivateLanIpv4("10.10.0.5"))
        assertTrue(WpmNetworkDiagnostics.isPrivateLanIpv4("172.16.1.20"))
        assertTrue(WpmNetworkDiagnostics.isPrivateLanIpv4("172.31.255.254"))
        assertFalse(WpmNetworkDiagnostics.isPrivateLanIpv4("172.32.0.1"))
        assertFalse(WpmNetworkDiagnostics.isPrivateLanIpv4("8.8.8.8"))
        assertFalse(WpmNetworkDiagnostics.isPrivateLanIpv4("192.168.4.255"))

        val softAp = WpmNetworkDiagnostics.buildDiscoveryCandidates("192.168.4.102", "192.168.4.105")
        assertFalse(softAp.contains("192.168.4.102"))
        assertEquals("192.168.4.105", softAp[0])
        assertEquals("192.168.4.1", softAp[1])
        assertTrue(softAp.contains("192.168.4.100"))
        assertTrue(softAp.contains("192.168.4.107"))
        assertEquals(softAp.size, softAp.distinct().size)

        val labLan = WpmNetworkDiagnostics.buildDiscoveryCandidates("192.168.1.55", "192.168.1.88")
        assertFalse(labLan.contains("192.168.1.55"))
        assertEquals("192.168.1.88", labLan[0])
        assertTrue(labLan.contains("wpm-pro.local"))
        assertTrue(labLan.contains("wpm.local"))
        assertTrue(labLan.contains("192.168.1.1"))
        assertTrue(labLan.contains("192.168.1.100"))
        assertTrue(labLan.contains("192.168.1.107"))
    }

    @Test
    fun parsesExactLiveWpmProV2E73df5ApJsonAndTracksAbsPeakCurrent() {
        val rawLive = """{"voltage_v":24.643,"current_a":-0.272,"power_w":6.704,"board_temp_c":22.49,"chip_temp_c":31.30,"energy_mwh":-773.070,"charge_mah":-31.289,"meter_time_ms":1218735,"output_on":true,"protect_bypassed":false,"uptime_ms":1218735,"protect":{"otp":0,"ovp":0,"uvp":0,"ocp":0},"wifi":{"mode":"ap_provision","state":0,"ip":"192.168.4.1","ap_ssid":"WPM-PRO-V2-E73DF5","boot_enabled":true,"last_error":"none"}}"""
        val s1 = WpmPowerParser.parseStateJson("192.168.4.1", rawLive)!!
        assertEquals(24.643f, s1.voltageV, 1e-3f)
        assertEquals(-0.272f, s1.currentA, 1e-3f)
        assertEquals(0.272f, s1.peakCurrentA, 1e-3f)
        assertEquals(6.704f, s1.powerW, 1e-3f)
        assertEquals(-773.070f, s1.energyMwh, 1e-2f)
        assertEquals(-31.289f, s1.chargeMah, 1e-2f)
        assertTrue(s1.outputOn)
        assertEquals("ap_provision", s1.wifiMode)
        assertEquals(0, s1.wifiState)
        assertEquals("192.168.4.1", s1.wifiIp)
        assertEquals("WPM-PRO-V2-E73DF5", s1.wifiApSsid)
        assertEquals("none", s1.wifiLastError)

        val s2 = WpmPowerParser.parseStateJson(
            "192.168.4.1",
            """{"voltage_v":24.4,"current_a":-1.85,"output_on":true}""",
            s1
        )!!
        assertEquals(-1.85f, s2.currentA, 1e-3f)
        assertEquals(1.85f, s2.peakCurrentA, 1e-3f)

        val s3 = WpmPowerParser.parseStateJson(
            "192.168.4.1",
            """{"voltage_v":24.5,"current_a":0.90,"output_on":true}""",
            s2
        )!!
        assertEquals(1.85f, s3.peakCurrentA, 1e-3f)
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
