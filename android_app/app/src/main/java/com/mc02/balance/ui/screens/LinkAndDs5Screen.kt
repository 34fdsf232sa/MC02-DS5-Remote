package com.mc02.balance.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.transport.BleDiscoveredDevice
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.components.SectionCard
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.theme.AmberWarn
import com.mc02.balance.ui.theme.BgCardElevated
import com.mc02.balance.ui.theme.BorderSubtle
import com.mc02.balance.ui.theme.CrimsonDanger
import com.mc02.balance.ui.theme.CyanAccent
import com.mc02.balance.ui.theme.EmeraldOk
import com.mc02.balance.ui.theme.OrangeAccent
import com.mc02.balance.ui.theme.TextPrimary
import com.mc02.balance.ui.theme.TextSecondary
import com.mc02.balance.ui.theme.VioletAccent
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkAndDs5Screen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val context = LocalContext.current
    val bleDevices by viewModel.bleDevices.collectAsState()
    val bleScanning by viewModel.bleScanning.collectAsState()

    val requiredBlePerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            viewModel.startBleScan()
        }
    }

    fun ensurePermsAndScan() {
        val allGranted = requiredBlePerms.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            viewModel.startBleScan()
        } else {
            permLauncher.launch(requiredBlePerms)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1) Wi-Fi SoftAP & Demo Link Card
        SectionCard(
            title = "1. Pico 2 W 无线链路连接 (Wi-Fi SoftAP / 离线仿真)",
            subtitle = "连接车载热点 MC02-RL-XXXX（密码 mc02balance）可获 50 Hz 零丢包全量姿态与示波器流；即使手机开着 5G 流量也会自动绑定 Wi-Fi 网卡。"
        ) {
            Text(
                text = state.linkMessage,
                color = if (state.linkConnected) EmeraldOk else TextSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )

            OutlinedTextField(
                value = state.wifiHostInput,
                onValueChange = viewModel::updateWifiHostInput,
                label = { Text("Pico 2 W SoftAP 地址 (UDP 端口 14550)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = viewModel::connectWifi,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = CyanAccent, contentColor = Color.Black)
                ) {
                    Text("连接 Wi-Fi UDP", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = viewModel::startDemoSimulator,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("启动离线仿真", color = AmberWarn)
                }
            }

            if (state.linkMode != LinkMode.DISCONNECTED) {
                OutlinedButton(
                    onClick = viewModel::disconnectLink,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("断开当前链路 (已收遥测 ${state.rxTelemetryCount} 帧)", color = CrimsonDanger)
                }
            }
        }

        // 2) BLE GATT NUS Scanner Card
        SectionCard(
            title = "2. BLE 低功耗蓝牙直连 (Nordic UART Service)",
            subtitle = "无需切换手机 Wi-Fi 热点，直连车载广播 MC02-RL-XXXX（自动协商 MTU 247）。",
            accent = VioletAccent
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { if (bleScanning) viewModel.stopBleScan() else ensurePermsAndScan() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (bleScanning) AmberWarn else VioletAccent,
                        contentColor = Color.Black
                    )
                ) {
                    Text(if (bleScanning) "停止扫描 BLE" else "扫描车载 Pico 2 W BLE", fontWeight = FontWeight.Bold)
                }
            }

            if (bleDevices.isEmpty()) {
                Text(
                    text = if (bleScanning) "正在搜索广播 MC02-RL-* ..." else "点击上方按钮搜索附近车辆 BLE 广播",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    bleDevices.forEach { dev ->
                        BleDeviceRow(dev = dev, onConnect = { viewModel.connectBle(dev.address) })
                    }
                }
            }
        }

        // 3) DualSense Live Monitor & MAC Lock Card
        val bs = state.bridgeStatus
        SectionCard(
            title = "3. DualSense (PS5) 手柄实时监视与防串控 MAC 绑定",
            subtitle = "一车一柄白名单持久化在 Pico 2 W Flash NVS 中，掉电不丢失。",
            accent = EmeraldOk
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    text = if (bs.isBtConnected) "DS5 蓝牙在线 (${bs.batteryPercent}%)" else "DS5 未连接",
                    color = if (bs.isBtConnected) EmeraldOk else AmberWarn
                )
                StatusPill(
                    text = if (bs.isDeadmanPressed) "L1 死区使能：按住" else "L1 死区使能：松开",
                    color = if (bs.isDeadmanPressed) EmeraldOk else TextSecondary
                )
                StatusPill(
                    text = if (bs.isMacLocked) "白名单已锁 (${bs.ds5Mac})" else "白名单未锁 (${bs.ds5Mac})",
                    color = if (bs.isMacLocked) CyanAccent else AmberWarn
                )
                StatusPill(
                    text = if (bs.isMc02Alive) "MC02 UART 921600 正常" else "MC02 UART 等待回传",
                    color = if (bs.isMc02Alive) EmeraldOk else CrimsonDanger
                )
            }

            // Dual analog stick radar scopes
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StickRadarBox(label = "左摇杆 (LY 前进 vx)", x = bs.lx, y = bs.ly)
                StickRadarBox(label = "右摇杆 (RX 转向 wz)", x = bs.rx, y = bs.ry)
            }

            // L2 / R2 trigger bars
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("L2 蹲姿 (${(bs.l2 * 100).toInt()}%)", color = TextSecondary, fontSize = 11.sp)
                    LinearProgressIndicator(
                        progress = { bs.l2 },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = CyanAccent
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("R2 站高 (${(bs.r2 * 100).toInt()}%)", color = TextSecondary, fontSize = 11.sp)
                    LinearProgressIndicator(
                        progress = { bs.r2 },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = EmeraldOk
                    )
                }
            }

            // Active DS5 buttons readout
            Text(
                text = "按键状态: ${formatDs5Buttons(bs.buttons)}",
                color = TextPrimary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )

            // Three-robot vehicle color & rumble quick test
            Text("车号灯条识别色与双马达震动测试:", color = TextSecondary, fontSize = 12.sp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.testPicoDs5RumbleAndLed(0, 180, 255, 170) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("轮腿青+震", color = CyanAccent, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { viewModel.testPicoDs5RumbleAndLed(255, 110, 0, 170) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("折叠橙+震", color = OrangeAccent, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { viewModel.testPicoDs5RumbleAndLed(180, 80, 255, 170) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("重装紫+震", color = VioletAccent, fontSize = 12.sp)
                }
            }

            // One-tap MAC allowlist lock / unlock / clear keys
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { viewModel.setPicoDs5MacLock(!bs.isMacLocked) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (bs.isMacLocked) AmberWarn else EmeraldOk,
                        contentColor = Color.Black
                    )
                ) {
                    Text(
                        text = if (bs.isMacLocked) "解除 DS5 MAC 白名单" else "一键锁定当前 DS5 MAC",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                OutlinedButton(
                    onClick = viewModel::forgetPicoBtKeys
                ) {
                    Text("清除配对重扫", color = CrimsonDanger, fontSize = 12.sp)
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun BleDeviceRow(dev: BleDiscoveredDevice, onConnect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCardElevated, RoundedCornerShape(10.dp))
            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
            .clickable(onClick = onConnect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(text = dev.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                text = "${dev.address} · RSSI ${dev.rssi} dBm" + if (dev.hasNusUuid) " · NUS" else "",
                color = TextSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        StatusPill(text = "点击直连", color = VioletAccent)
    }
}

@Composable
private fun StickRadarBox(label: String, x: Float, y: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(104.dp)
                .background(BgCardElevated, RoundedCornerShape(12.dp))
                .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.minDimension * 0.40f
                drawCircle(color = BorderSubtle, radius = r, center = c, style = Stroke(width = 2f))
                drawLine(BorderSubtle, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = 1.5f)
                drawLine(BorderSubtle, Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = 1.5f)

                val dot = Offset(c.x + x.coerceIn(-1f, 1f) * r, c.y - y.coerceIn(-1f, 1f) * r)
                drawLine(CyanAccent.copy(alpha = 0.6f), c, dot, strokeWidth = 3f)
                drawCircle(color = CyanAccent, radius = 7f, center = dot)
            }
        }
        Text(
            text = "$label (%.2f, %.2f)".format(x, y),
            color = TextSecondary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun formatDs5Buttons(mask: Int): String {
    if (mask == 0) return "无按键按下"
    val names = mutableListOf<String>()
    if ((mask and BridgeProtocol.BTN_L1) != 0) names.add("L1(使能)")
    if ((mask and BridgeProtocol.BTN_R1) != 0) names.add("R1")
    if ((mask and BridgeProtocol.BTN_CROSS) != 0) names.add("×")
    if ((mask and BridgeProtocol.BTN_CIRCLE) != 0) names.add("○")
    if ((mask and BridgeProtocol.BTN_SQUARE) != 0) names.add("□")
    if ((mask and BridgeProtocol.BTN_TRIANGLE) != 0) names.add("△")
    if ((mask and BridgeProtocol.BTN_UP) != 0) names.add("↑")
    if ((mask and BridgeProtocol.BTN_DOWN) != 0) names.add("↓")
    if ((mask and BridgeProtocol.BTN_LEFT) != 0) names.add("←")
    if ((mask and BridgeProtocol.BTN_RIGHT) != 0) names.add("→")
    if ((mask and BridgeProtocol.BTN_L3) != 0) names.add("L3")
    if ((mask and BridgeProtocol.BTN_R3) != 0) names.add("R3")
    if ((mask and BridgeProtocol.BTN_CREATE) != 0) names.add("Create")
    if ((mask and BridgeProtocol.BTN_OPTIONS) != 0) names.add("Options")
    return names.joinToString(" + ")
}
