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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.transport.BleDiscoveredDevice
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.components.InstrumentModuleCard
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.components.TactileKeyButton
import com.mc02.balance.ui.components.ViewportFrame
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.BorderStrong
import com.mc02.balance.ui.theme.CanvasDeep
import com.mc02.balance.ui.theme.GridSubtle
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.SignalAmber
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.ui.theme.SignalDanger
import com.mc02.balance.ui.theme.SignalMint
import com.mc02.balance.ui.theme.SignalOrange
import com.mc02.balance.ui.theme.SignalViolet
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel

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
            .padding(Mc02Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.ModuleSpacing)
    ) {
        // 01) Pico 2 W Wi-Fi SoftAP UDP & 50 Hz Demo Simulator
        InstrumentModuleCard(
            indexTag = "01",
            title = "Pico 2 W 无线链路",
            microTag = "UDP 14550 // SIM",
            subtitle = "连接车载热点 MC02-RL-XXXX（密码 mc02balance）可获 50 Hz 全量姿态与示波器流；自动绑定 Wi-Fi 网卡，无需关闭 5G 流量。",
            accent = SignalCyan,
            showLeftStripe = state.linkConnected
        ) {
            // Link status terminal readout
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CanvasDeep, RoundedCornerShape(Mc02Dimens.RadiusKey))
                    .border(1.dp, if (state.linkConnected) SignalMint.copy(alpha = 0.4f) else BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.linkMessage,
                    color = if (state.linkConnected) SignalMint else InkSecondary,
                    style = Mc02TextStyles.bodyUi.copy(fontSize = 12.sp),
                    modifier = Modifier.weight(1f)
                )
                if (state.rxTelemetryCount > 0L) {
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPill(
                        text = "RX ${state.rxTelemetryCount}",
                        color = SignalCyan
                    )
                }
            }

            OutlinedTextField(
                value = state.wifiHostInput,
                onValueChange = viewModel::updateWifiHostInput,
                label = {
                    Text(
                        text = "SoftAP 网关 IP (UDP 14550)",
                        style = Mc02TextStyles.bodyUi.copy(fontSize = 12.sp),
                        maxLines = 1
                    )
                },
                textStyle = Mc02TextStyles.metricCompact.copy(color = InkPrimary, fontSize = 13.sp),
                singleLine = true,
                shape = RoundedCornerShape(Mc02Dimens.RadiusKey),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SignalCyan,
                    unfocusedBorderColor = BorderStrong,
                    focusedContainerColor = CanvasDeep,
                    unfocusedContainerColor = CanvasDeep,
                    focusedLabelColor = SignalCyan,
                    unfocusedLabelColor = InkMuted,
                    cursorColor = SignalCyan
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TactileKeyButton(
                    text = "连接 Wi-Fi UDP",
                    sublabel = "SOFTAP 50HZ",
                    onClick = viewModel::connectWifi,
                    accent = SignalCyan,
                    filled = true,
                    modifier = Modifier.weight(1f)
                )
                TactileKeyButton(
                    text = "离线物理仿真",
                    sublabel = "DEMO 50HZ",
                    onClick = viewModel::startDemoSimulator,
                    accent = SignalAmber,
                    filled = false,
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.linkMode != LinkMode.DISCONNECTED) {
                TactileKeyButton(
                    text = "断开当前链路 (已收遥测 ${state.rxTelemetryCount} 帧)",
                    onClick = viewModel::disconnectLink,
                    accent = SignalDanger,
                    filled = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 02) BLE GATT NUS Scanner
        InstrumentModuleCard(
            indexTag = "02",
            title = "BLE 低功耗蓝牙直连",
            microTag = "GATT NUS // MTU 247",
            subtitle = "免切换手机 Wi-Fi 热点，直接扫描连接车载广播 MC02-RL-XXXX。",
            accent = SignalViolet,
            showLeftStripe = state.linkMode == LinkMode.BLE_GATT
        ) {
            TactileKeyButton(
                text = if (bleScanning) "停止扫描 BLE 广播" else "扫描车载 Pico 2 W BLE",
                sublabel = if (bleScanning) "SCANNING MC02-RL-*" else "NORDIC UART SERVICE",
                onClick = { if (bleScanning) viewModel.stopBleScan() else ensurePermsAndScan() },
                accent = if (bleScanning) SignalAmber else SignalViolet,
                filled = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (bleDevices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CanvasDeep, RoundedCornerShape(Mc02Dimens.RadiusKey))
                        .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = if (bleScanning) "正在搜索附近 MC02-RL-* 广播..." else "点击上方按键扫描附近车辆 BLE 设备",
                        color = InkMuted,
                        style = Mc02TextStyles.bodyUi.copy(fontSize = 12.sp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    bleDevices.forEach { dev ->
                        BleDeviceRow(dev = dev, onConnect = { viewModel.connectBle(dev.address) })
                    }
                }
            }
        }

        // 03) DualSense (PS5) Live HUD & Anti-Hijack MAC Allowlist
        val bs = state.bridgeStatus
        InstrumentModuleCard(
            indexTag = "03",
            title = "DualSense 手柄 HUD 与防串控绑定",
            microTag = "BT HID // NVS MAC",
            subtitle = "一车一柄白名单持久化在 Pico 2 W Flash NVS 中，掉电不丢失。",
            accent = SignalMint,
            showLeftStripe = bs.isBtConnected
        ) {
            // 2x2 Hardware status rail
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Ds5StatusTile(
                        micro = "DS5 BT",
                        value = if (bs.isBtConnected) "在线 ${bs.batteryPercent}%" else "未连接",
                        accent = if (bs.isBtConnected) SignalMint else SignalAmber,
                        modifier = Modifier.weight(1f)
                    )
                    Ds5StatusTile(
                        micro = "DEADMAN L1",
                        value = if (bs.isDeadmanPressed) "已按住使能" else "松开锁定",
                        accent = if (bs.isDeadmanPressed) SignalMint else InkMuted,
                        highlightFill = bs.isDeadmanPressed,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Ds5StatusTile(
                        micro = if (bs.isMacLocked) "MAC LOCKED" else "MAC OPEN",
                        value = bs.ds5Mac,
                        accent = if (bs.isMacLocked) SignalCyan else SignalAmber,
                        modifier = Modifier.weight(1f)
                    )
                    Ds5StatusTile(
                        micro = "MC02 UART",
                        value = if (bs.isMc02Alive) "921.6K 正常" else "等待回传",
                        accent = if (bs.isMc02Alive) SignalMint else SignalDanger,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Dual recessed stick radar viewports
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StickRadarViewport(
                    title = "左摇杆 · VX",
                    axisTag = "L-STICK",
                    x = bs.lx,
                    y = bs.ly,
                    accent = SignalCyan,
                    modifier = Modifier.weight(1f)
                )
                StickRadarViewport(
                    title = "右摇杆 · WZ",
                    axisTag = "R-STICK",
                    x = bs.rx,
                    y = bs.ry,
                    accent = SignalMint,
                    modifier = Modifier.weight(1f)
                )
            }

            // L2 / R2 Analog Trigger Bars
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnalogTriggerMeter(
                    label = "L2 蹲姿",
                    code = "L2",
                    value = bs.l2,
                    accent = SignalCyan,
                    modifier = Modifier.weight(1f)
                )
                AnalogTriggerMeter(
                    label = "R2 站高",
                    code = "R2",
                    value = bs.r2,
                    accent = SignalMint,
                    modifier = Modifier.weight(1f)
                )
            }

            // Live 14-Key Tactile DS5 Button Matrix
            Ds5ButtonMatrix(buttonsMask = bs.buttons)

            // Three-vehicle LED & dual rumble test keycaps
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "VEHICLE ID // 车号灯条识别色与双马达震动测试",
                    color = InkMuted,
                    style = Mc02TextStyles.microLabel
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TactileKeyButton(
                        text = "轮腿青",
                        sublabel = "LED+震动",
                        onClick = { viewModel.testPicoDs5RumbleAndLed(0, 180, 255, 170) },
                        accent = SignalCyan,
                        filled = false,
                        ledColor = SignalCyan,
                        contentColorOverride = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TactileKeyButton(
                        text = "折叠橙",
                        sublabel = "LED+震动",
                        onClick = { viewModel.testPicoDs5RumbleAndLed(255, 110, 0, 170) },
                        accent = SignalOrange,
                        filled = false,
                        ledColor = SignalOrange,
                        contentColorOverride = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TactileKeyButton(
                        text = "重装紫",
                        sublabel = "LED+震动",
                        onClick = { viewModel.testPicoDs5RumbleAndLed(180, 80, 255, 170) },
                        accent = SignalViolet,
                        filled = false,
                        ledColor = SignalViolet,
                        contentColorOverride = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // MAC Allowlist Lock / Unlock & Forget BT Keys
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TactileKeyButton(
                    text = if (bs.isMacLocked) "解除 MAC 白名单" else "锁定当前 DS5 MAC",
                    onClick = { viewModel.setPicoDs5MacLock(!bs.isMacLocked) },
                    accent = if (bs.isMacLocked) SignalAmber else SignalMint,
                    filled = true,
                    modifier = Modifier.weight(1.3f)
                )
                TactileKeyButton(
                    text = "清除配对重扫",
                    onClick = viewModel::forgetPicoBtKeys,
                    accent = SignalDanger,
                    filled = false,
                    modifier = Modifier.weight(0.9f)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun BleDeviceRow(dev: BleDiscoveredDevice, onConnect: () -> Unit) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    val bars = when {
        dev.rssi >= -55 -> 4
        dev.rssi >= -70 -> 3
        dev.rssi >= -85 -> 2
        else -> 1
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(BgCell, shape)
            .border(1.dp, BorderHairline, shape)
            .clickable(onClick = onConnect)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            // 4-bar RSSI indicator
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.height(16.dp)
            ) {
                for (b in 1..4) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height((4 * b).dp)
                            .background(if (b <= bars) SignalViolet else BorderHairline)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = dev.name,
                    color = InkPrimary,
                    style = Mc02TextStyles.labelUi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${dev.address} · ${dev.rssi} dBm" + if (dev.hasNusUuid) " · NUS" else "",
                    color = InkSecondary,
                    style = Mc02TextStyles.captionMono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        StatusPill(text = "直连", color = SignalViolet)
    }
}

@Composable
private fun Ds5StatusTile(
    micro: String,
    value: String,
    accent: Color,
    highlightFill: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(Mc02Dimens.RadiusKey)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (highlightFill) accent.copy(alpha = 0.18f) else BgCell, shape)
            .drawBehind { drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
            .border(1.dp, if (highlightFill) accent else BorderHairline, shape)
            .padding(start = 3.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = micro,
                color = InkMuted,
                style = Mc02TextStyles.microLabel,
                maxLines = 1
            )
            Text(
                text = value,
                color = if (highlightFill) accent else InkPrimary,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StickRadarViewport(
    title: String,
    axisTag: String,
    x: Float,
    y: Float,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val d = LocalDensity.current.density
    val radarDash = remember(d) { PathEffect.dashPathEffect(floatArrayOf(3f * d, 3f * d)) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title, color = InkPrimary, style = Mc02TextStyles.labelUi)
            Text(text = axisTag, color = InkMuted, style = Mc02TextStyles.microLabel)
        }

        ViewportFrame(
            modifier = Modifier
                .fillMaxWidth()
                .height(124.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val u = 1.dp.toPx()
                val c = Offset(size.width * 0.5f, size.height * 0.5f)
                val r = size.minDimension * 0.38f

                val clampedX = x.coerceIn(-1f, 1f)
                val clampedY = y.coerceIn(-1f, 1f)
                val mag = kotlin.math.sqrt(clampedX * clampedX + clampedY * clampedY)
                val saturated = mag >= 0.98f
                val outOfDeadzone = mag > 0.10f

                // 10% deadzone: faint filled disc + dashed rim
                drawCircle(color = InkMuted.copy(alpha = 0.10f), radius = r * 0.10f, center = c)
                drawCircle(
                    color = InkMuted.copy(alpha = 0.7f),
                    radius = r * 0.10f,
                    center = c,
                    style = Stroke(width = u, pathEffect = radarDash)
                )
                // 50% concentric ring
                drawCircle(color = BorderStrong.copy(alpha = 0.55f), radius = r * 0.5f, center = c, style = Stroke(width = u))
                // Outer boundary circle (lights up at full deflection)
                drawCircle(
                    color = if (saturated) accent else BorderStrong,
                    radius = r,
                    center = c,
                    style = Stroke(width = 1.4f * u)
                )
                // Crosshair axes with 50% / 100% graduations
                drawLine(BorderHairline, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = u)
                drawLine(BorderHairline, Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = u)
                val tk = 3f * u
                for (k in -2..2) {
                    if (k == 0) continue
                    val d = k * r * 0.5f
                    drawLine(BorderStrong, Offset(c.x + d, c.y - tk), Offset(c.x + d, c.y + tk), u)
                    drawLine(BorderStrong, Offset(c.x - tk, c.y + d), Offset(c.x + tk, c.y + d), u)
                }

                val dot = Offset(c.x + clampedX * r, c.y - clampedY * r)
                val puck = if (outOfDeadzone) accent else InkSecondary

                // Vector ray + puck halo + crisp puck with dark core
                if (outOfDeadzone) {
                    drawLine(accent.copy(alpha = 0.65f), c, dot, strokeWidth = 2.2f * u, cap = StrokeCap.Round)
                }
                drawCircle(color = puck.copy(alpha = 0.22f), radius = 8f * u, center = dot)
                drawCircle(color = puck, radius = 4f * u, center = dot)
                drawCircle(color = CanvasDeep, radius = 1.4f * u, center = dot)
            }

            // Compact in-viewport coordinate readouts
            Text(
                text = "X%+05.2f".format(x.coerceIn(-1f, 1f)),
                color = InkSecondary,
                style = Mc02TextStyles.microLabel,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
            Text(
                text = "Y%+05.2f".format(y.coerceIn(-1f, 1f)),
                color = accent,
                style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun AnalogTriggerMeter(
    label: String,
    code: String,
    value: Float,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val pct = (value.coerceIn(0f, 1f) * 100f).toInt()
    Column(
        modifier = modifier
            .background(BgCell, RoundedCornerShape(Mc02Dimens.RadiusKey))
            .border(1.dp, BorderHairline, RoundedCornerShape(Mc02Dimens.RadiusKey))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = InkSecondary,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 11.sp),
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "%s %3d%%".format(code, pct),
                color = if (pct > 3) accent else InkMuted,
                style = Mc02TextStyles.metricCompact.copy(fontSize = 11.sp),
                maxLines = 1,
                softWrap = false
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(CanvasDeep)
                .border(1.dp, BorderHairline, RoundedCornerShape(2.dp))
        ) {
            val fillW = size.width * value.coerceIn(0f, 1f)
            if (fillW > 0.5f) {
                drawRect(color = accent, topLeft = Offset.Zero, size = Size(fillW, size.height))
            }
            for (t in 1..3) {
                val tx = size.width * (t / 4f)
                drawLine(CanvasDeep.copy(alpha = 0.85f), Offset(tx, 0f), Offset(tx, size.height), strokeWidth = 1.5.dp.toPx())
            }
        }
    }
}

private class Ds5Key(val label: String, val bit: Int, val color: Color)

private val DS5_ROW1 = listOf(
    Ds5Key("L1", BridgeProtocol.BTN_L1, SignalMint),
    Ds5Key("R1", BridgeProtocol.BTN_R1, SignalCyan),
    Ds5Key("×", BridgeProtocol.BTN_CROSS, SignalCyan),
    Ds5Key("○", BridgeProtocol.BTN_CIRCLE, SignalCyan),
    Ds5Key("□", BridgeProtocol.BTN_SQUARE, SignalCyan),
    Ds5Key("△", BridgeProtocol.BTN_TRIANGLE, SignalCyan),
    Ds5Key("L3", BridgeProtocol.BTN_L3, SignalCyan)
)
private val DS5_ROW2 = listOf(
    Ds5Key("↑", BridgeProtocol.BTN_UP, SignalCyan),
    Ds5Key("↓", BridgeProtocol.BTN_DOWN, SignalCyan),
    Ds5Key("←", BridgeProtocol.BTN_LEFT, SignalCyan),
    Ds5Key("→", BridgeProtocol.BTN_RIGHT, SignalCyan),
    Ds5Key("CR", BridgeProtocol.BTN_CREATE, SignalCyan),
    Ds5Key("OP", BridgeProtocol.BTN_OPTIONS, SignalCyan),
    Ds5Key("R3", BridgeProtocol.BTN_R3, SignalCyan)
)
private val DS5_ROWS = listOf(DS5_ROW1, DS5_ROW2)

@Composable
private fun Ds5ButtonMatrix(buttonsMask: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DIGITAL INPUT // 按键实时矩阵",
                color = InkMuted,
                style = Mc02TextStyles.microLabel
            )
            Text(
                text = if (buttonsMask == 0) "IDLE" else "0x%04X".format(buttonsMask),
                color = if (buttonsMask == 0) InkMuted else SignalCyan,
                style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
            )
        }
        DS5_ROWS.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                rowItems.forEach { key ->
                    val label = key.label
                    val activeColor = key.color
                    val pressed = (buttonsMask and key.bit) != 0
                    val shape = RoundedCornerShape(Mc02Dimens.RadiusTag)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .background(if (pressed) activeColor else BgCell, shape)
                            .border(1.dp, if (pressed) activeColor else BorderHairline, shape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (pressed) Color(0xFF06090D) else InkMuted,
                            style = Mc02TextStyles.indexTag.copy(fontSize = 10.sp)
                        )
                    }
                }
            }
        }
    }
}
