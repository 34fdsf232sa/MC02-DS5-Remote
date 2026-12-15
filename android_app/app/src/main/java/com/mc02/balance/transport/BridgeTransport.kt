package com.mc02.balance.transport

import com.mc02.balance.protocol.ParsedDownlinkFrame

enum class LinkMode(val label: String) {
    DISCONNECTED("未连接"),
    WIFI_UDP("Wi-Fi UDP"),
    BLE_GATT("BLE 蓝牙"),
    DEMO_SIM("离线仿真")
}

data class BleDiscoveredDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val hasNusUuid: Boolean,
    val lastSeenMs: Long
)

interface TransportListener {
    fun onScanError(message: String) {}
    fun onFrameErrors(count: Long) {}
    fun onDownlinkFrame(frame: ParsedDownlinkFrame)
    fun onConnectionChanged(connected: Boolean, message: String)
}
