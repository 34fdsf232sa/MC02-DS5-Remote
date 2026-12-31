package com.mc02.balance.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mc02.balance.keymap.GamepadProfile
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.recording.RecorderState
import com.mc02.balance.transport.BleDiscoveredDevice
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.transport.WpmPowerTelemetry
import com.mc02.balance.ui.canvas.StickRadarViewport
import com.mc02.balance.ui.components.ChamferStageContainer
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.HardwareOledCard
import com.mc02.balance.ui.components.HoldToConfirmKey
import com.mc02.balance.ui.components.LinkKind
import com.mc02.balance.ui.components.LinkStatusBlock
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.Mc02Haptics
import com.mc02.balance.ui.components.MicroAccentKind
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.OrbitCircleAnchor
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PixelSpinner
import com.mc02.balance.ui.components.PressInvertIndication
import com.mc02.balance.ui.components.PrimaryKey
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.SegmentedMatrixBar
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.ToggleKey
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.ui.theme.Mc02ThemeMode
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.GuideCalTab
import com.mc02.balance.viewmodel.Stage0PoseClass
import com.mc02.balance.viewmodel.classifyStage0Pose
import com.mc02.balance.viewmodel.detectHipPowerCycleWrap
import kotlinx.coroutines.delay

@Composable
fun LinkAndDs5Screen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val widthClass = LocalMc02WidthClass.current
    val context = LocalContext.current
    val bleDevices by viewModel.bleDevices.collectAsState()
    val bleScanning by viewModel.bleScanning.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val activeProfile by viewModel.activeKeymapProfile.collectAsState()
    val recorderState by viewModel.diagnostics.recorder.state.collectAsState()

    var blePermDenied by remember { mutableStateOf(false) }
    var scanSecondsLeft by remember { mutableIntStateOf(0) }

    val requiredBlePerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants.values.all { it }
        blePermDenied = !ok
        if (ok) {
            viewModel.startBleScan()
        }
    }

    fun ensurePermsAndScan() {
        val allGranted = requiredBlePerms.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            blePermDenied = false
            viewModel.startBleScan()
        } else {
            permLauncher.launch(requiredBlePerms)
        }
    }

    // 15-second automatic BLE scan timeout countdown
    LaunchedEffect(bleScanning) {
        if (!bleScanning) {
            scanSecondsLeft = 0
            return@LaunchedEffect
        }
        scanSecondsLeft = 15
        while (scanSecondsLeft > 0) {
            delay(1000L)
            scanSecondsLeft--
        }
        viewModel.stopBleScan()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
    ) {
        ModuleIndexBand(
            index = "01",
            title = "链路与手柄",
            tag = "LINK // DS5 HUD // UDP 14550",
            microAccent = MicroAccentKind.DOT_ARRAY
        )

        if (!state.bridgeStatus.isBtConnected) {
            PrimaryKey(
                text = "虚拟手柄 PAD",
                onClick = { viewModel.setVirtualPadOpen(true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                ledColor = p.spot
            )
        }

        if (widthClass == Mc02WidthClass.COMPACT) {
            Column(verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)) {
                WifiAndSimPanel(state = state, viewModel = viewModel)
                CompactCalibrationShortcutRow(
                    state = state,
                    onOpenCalibration = {
                        viewModel.openStandupGuide(initialStep = 0, calTab = GuideCalTab.VERTICAL_0X14)
                    }
                )
                BlePanel(
                    bleDevices = bleDevices,
                    bleScanning = bleScanning,
                    scanSecondsLeft = scanSecondsLeft,
                    blePermDenied = blePermDenied,
                    onToggleScan = { if (bleScanning) viewModel.stopBleScan() else ensurePermsAndScan() },
                    onOpenSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)
                        )
                        context.startActivity(intent)
                    },
                    onConnectBle = viewModel::connectBle
                )
                Ds5HudPanel(state = state, activeProfile = activeProfile, viewModel = viewModel)
                DisplayThemePanel(themeMode = themeMode, onSelectTheme = viewModel::setThemeMode)
                LiveOverviewPanel(
                    state = state,
                    activeProfile = activeProfile,
                    recorderState = recorderState,
                    compactCols = true
                )
                WpmPowerPanel(
                    state = state,
                    viewModel = viewModel,
                    compactCols = true
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Mc02Dimens.ContentInset),
                horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.ContentInset),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                ) {
                    WifiAndSimPanel(state = state, viewModel = viewModel)
                    CompactCalibrationShortcutRow(
                        state = state,
                        onOpenCalibration = {
                            viewModel.openStandupGuide(initialStep = 0, calTab = GuideCalTab.VERTICAL_0X14)
                        }
                    )
                    BlePanel(
                        bleDevices = bleDevices,
                        bleScanning = bleScanning,
                        scanSecondsLeft = scanSecondsLeft,
                        blePermDenied = blePermDenied,
                        onToggleScan = { if (bleScanning) viewModel.stopBleScan() else ensurePermsAndScan() },
                        onOpenSettings = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            context.startActivity(intent)
                        },
                        onConnectBle = viewModel::connectBle
                    )
                    DisplayThemePanel(themeMode = themeMode, onSelectTheme = viewModel::setThemeMode)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                ) {
                    Ds5HudPanel(state = state, activeProfile = activeProfile, viewModel = viewModel)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Mc02Dimens.ContentInset)
            ) {
                LiveOverviewPanel(
                    state = state,
                    activeProfile = activeProfile,
                    recorderState = recorderState,
                    compactCols = false
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Mc02Dimens.ContentInset)
            ) {
                WpmPowerPanel(
                    state = state,
                    viewModel = viewModel,
                    compactCols = false
                )
            }
        }

        Spacer(modifier = Modifier.height(Mc02Dimens.PanelGap))
    }
}

@Composable
private fun WifiAndSimPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val bs = state.bridgeStatus
    val linkKind = when {
        !state.linkConnected -> LinkKind.OFFLINE
        state.linkMode == LinkMode.WIFI_UDP -> LinkKind.UDP
        state.linkMode == LinkMode.BLE_GATT -> LinkKind.BLE
        state.linkMode == LinkMode.DEMO_SIM -> LinkKind.SIM
        else -> LinkKind.OFFLINE
    }

    Panel(
        index = 1,
        title = "Pico 2 W 无线链路",
        tag = "UDP 14550 // SIM",
        subtitle = "连接车载热点 MC02-RL-XXXX（密码 mc02balance）可获 50 Hz 全量姿态与示波器流；自动绑定 Wi-Fi 网卡，无需关闭 5G 流量。"
    ) {
        // Pin 2 LOSEVA.PRO Dithered OLED Link Telemetry Card
        val hostPort = "${state.wifiHostInput.ifBlank { BridgeProtocol.DEFAULT_WIFI_HOST }}:${BridgeProtocol.DEFAULT_UDP_PORT}"
        val hzFrac = if (state.linkConnected && !state.isTelemetryStale) {
            (state.telemetryHz / 50f).coerceIn(0f, 1f)
        } else 0f
        HardwareOledCard(
            dotTitle = "LINK",
            leftMeta = hostPort,
            rightMeta = "RX %06d".format(state.rxTelemetryCount.coerceAtMost(999999L)),
            accentColor = when {
                !state.linkConnected -> Color(0xFF626C7E)
                state.isTelemetryStale -> p.amber
                else -> p.spot
            },
            badgeText = when {
                !state.linkConnected -> "OFFLINE"
                state.isTelemetryStale -> "STALE"
                else -> "${state.telemetryHz} HZ"
            },
            badgeColor = when {
                !state.linkConnected -> Color(0xFF3A404D)
                state.isTelemetryStale -> p.amber
                else -> p.spot
            },
            showDitherBackdrop = true
        ) {
            SegmentedMatrixBar(
                fraction = hzFrac,
                columns = 28,
                rows = 3,
                activeColor = if (state.isTelemetryStale) p.amber else p.spot,
                warnFraction = 1.05f,
                dangerFraction = 1.1f,
                onOledSurface = true,
                barHeight = 16.dp
            )
            Text(
                text = state.linkMessage,
                color = if (state.linkConnected) p.spot else Color(0xFF9CA6B8),
                style = Mc02TextStyles.bodyUi
            )
            Text(
                text = state.feedbackSummary,
                color = if (state.hasFreshTelemetry && state.telemetry.areHipsOnline) Color(0xFF9CA6B8) else p.amber,
                style = Mc02TextStyles.bodyUi
            )
            if (state.picoVersionLabel.isNotBlank()) {
                Text(
                    text = "PICO FW: ${state.picoVersionLabel}",
                    color = Color(0xFF7DA2FF),
                    style = Mc02TextStyles.codeTag
                )
            }
        }

        // 5-cell Bridge Diagnostics Matrix (previously decoded in 0x84 but unrendered)
        val picoUpSec = (bs.picoUptimeMs / 1000L).coerceAtLeast(0L)
        val picoUpStr = "%02d:%02d".format((picoUpSec / 60L).coerceAtMost(99L), picoUpSec % 60L)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 5, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            MatrixCell(
                label = "AP",
                value = if (bs.isWifiApUp) "UP" else "OFF",
                valueColor = if (bs.isWifiApUp) p.mintInk else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "BLE",
                value = if (bs.isBleConnected) "ON" else "OFF",
                valueColor = if (bs.isBleConnected) p.magenta else p.ink3,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "PICO UP",
                value = picoUpStr,
                valueColor = p.ink,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "MC02 RX",
                value = "%05d".format(bs.mc02RxFramesLo),
                valueColor = p.ink2,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "UART TX",
                value = "%05d".format(bs.uartTxFramesLo),
                valueColor = p.ink2,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
        }

        // MatrixTextField (0px, 48.dp+, cobalt 2.dp focus bar)
        MatrixTextField(
            label = "SoftAP 网关 IP (UDP 14550)",
            value = state.wifiHostInput,
            onValueChange = viewModel::updateWifiHostInput
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrimaryKey(
                text = "连接 Wi-Fi UDP",
                sublabel = "SOFTAP 50HZ",
                onClick = viewModel::connectWifi,
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "离线物理仿真",
                sublabel = "DEMO 50HZ",
                accent = p.amberInk,
                ledColor = p.amber,
                minHeight = Mc02Dimens.PrimaryKey,
                onClick = viewModel::startDemoSimulator,
                modifier = Modifier.weight(1f)
            )
        }

        SecondaryKey(
            text = "查询 Pico 版本 [0x25]",
            sublabel = if (state.picoVersionLabel.isBlank()) "VERSION & CAPABILITIES" else state.picoVersionLabel,
            enabled = state.linkConnected,
            onClick = viewModel::queryPicoVersion,
            minHeight = Mc02Dimens.MinTouch,
            modifier = Modifier.fillMaxWidth()
        )

        if (state.linkMode != LinkMode.DISCONNECTED) {
            DangerKey(
                text = "断开当前链路",
                sublabel = "已收遥测 ${state.rxTelemetryCount} 帧",
                onClick = viewModel::disconnectLink,
                minHeight = Mc02Dimens.MinTouch,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun MatrixTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    val p = Mc02Theme.palette
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Mc02Dimens.MinTouch)
            .background(p.surfaceRaised)
            .border(1.dp, if (focused) p.cobalt else p.matrixStrong)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                color = if (focused) p.cobaltInk else p.ink3,
                style = Mc02TextStyles.microLabel
            )
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = Mc02TextStyles.metricValue.copy(color = p.ink),
                cursorBrush = SolidColor(p.cobaltInk),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (focused) p.cobalt else Color.Transparent)
        )
    }
}

@Composable
private fun BlePanel(
    bleDevices: List<BleDiscoveredDevice>,
    bleScanning: Boolean,
    scanSecondsLeft: Int,
    blePermDenied: Boolean,
    onToggleScan: () -> Unit,
    onOpenSettings: () -> Unit,
    onConnectBle: (String) -> Unit
) {
    val p = Mc02Theme.palette
    Panel(
        index = 2,
        title = "BLE 低功耗蓝牙直连",
        tag = "GATT NUS // MTU 247",
        subtitle = "免切换手机 Wi-Fi 热点，直接扫描连接车载广播 MC02-RL-XXXX（扫描 15 秒自动停止）。"
    ) {
        if (blePermDenied) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(1.dp, p.amber)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusBlock(text = "WARN", fillColor = p.amber, textColor = Color.Black)
                Text(
                    text = "蓝牙权限被拒绝，无法扫描设备",
                    color = p.ink,
                    style = Mc02TextStyles.bodyUi,
                    modifier = Modifier.weight(1f)
                )
                SecondaryKey(
                    text = "打开设置",
                    onClick = onOpenSettings,
                    accent = p.amberInk
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PrimaryKey(
                text = if (bleScanning) "停止扫描 BLE 广播" else "扫描车载 Pico 2 W BLE",
                sublabel = if (bleScanning) "SCAN ${scanSecondsLeft}S // MC02-RL-*" else "NORDIC UART SERVICE",
                ledColor = if (bleScanning) p.magenta else p.cobalt,
                onClick = onToggleScan,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(Mc02Dimens.PrimaryKey)
                    .background(p.surfaceRaised)
                    .border(1.dp, if (bleScanning) p.magenta else p.matrixLine),
                contentAlignment = Alignment.Center
            ) {
                PixelSpinner(
                    active = bleScanning,
                    size = 24.dp,
                    color = p.magenta,
                    trackColor = p.matrixLine
                )
            }
        }

        if (bleDevices.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 12.dp)
            ) {
                Text(
                    text = if (bleScanning) {
                        "> 正在搜索附近 MC02-RL-* 广播_ (${scanSecondsLeft}s)"
                    } else {
                        "> 未发现设备_ 点击扫描，并让 Pico 靠近手机"
                    },
                    color = if (bleScanning) p.magenta else p.ink3,
                    style = Mc02TextStyles.codeTag
                )
            }
        } else {
            val nowMs = System.currentTimeMillis()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                bleDevices.forEach { dev ->
                    BleDeviceRow(
                        dev = dev,
                        stale = (nowMs - dev.lastSeenMs) > 10_000L,
                        onConnect = { onConnectBle(dev.address) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BleDeviceRow(
    dev: BleDiscoveredDevice,
    stale: Boolean,
    onConnect: () -> Unit
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val bars = when {
        dev.rssi >= -55 -> 4
        dev.rssi >= -70 -> 3
        dev.rssi >= -85 -> 2
        else -> 1
    }
    val interactionSource = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(1.dp, if (stale) p.matrixLine else p.matrixStrong)
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.magenta),
                onClick = {
                    Mc02Haptics.tap(context, view, haptics)
                    onConnect()
                }
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            // 4-bar pixel RSSI indicator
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
                            .background(
                                when {
                                    b > bars -> p.matrixLine
                                    stale -> p.ink3
                                    else -> p.magenta
                                }
                            )
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = dev.name,
                    color = if (stale) p.ink3 else p.ink,
                    style = Mc02TextStyles.labelUi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${dev.address} · ${dev.rssi} dBm" +
                        (if (dev.hasNusUuid) " · NUS" else "") +
                        (if (stale) " · STALE" else ""),
                    color = if (stale) p.ink3 else p.ink2,
                    style = Mc02TextStyles.codeTag,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        SecondaryKey(
            text = "直连",
            accent = p.magenta,
            onClick = onConnect,
            minHeight = Mc02Dimens.MinTouch
        )
    }
}

@Composable
private fun Ds5HudPanel(
    state: BalanceUiState,
    activeProfile: GamepadProfile,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val bs = state.bridgeStatus
    val t = state.telemetry
    val l2Digital = (bs.buttons and BridgeProtocol.BTN_L2_DIG) != 0
    val r2Digital = (bs.buttons and BridgeProtocol.BTN_R2_DIG) != 0
    val activeHash = remember(activeProfile) { activeProfile.computeHash() }

    Panel(
        index = 3,
        title = "DualSense 手柄 HUD 与防串控绑定",
        tag = "BT HID // NVS MAC",
        subtitle = "一车一柄白名单持久化在 Pico 2 W Flash NVS 中，掉电不丢失。"
    ) {
        // 2x2 DS5 Hardware Status Grid (exposed matrix)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 2, rows = 2, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("CON // DS5 BT", color = p.ink3, style = Mc02TextStyles.microLabel)
                        PixelBatteryBlocks(
                            percent = if (bs.isBtConnected) bs.batteryPercent else 0,
                            active = bs.isBtConnected
                        )
                    }
                    val ds5LowBat = BridgeProtocol.isDs5LowBattery(bs.isBtConnected, bs.ds5Battery)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusBlock(
                            text = when {
                                !bs.isBtConnected -> "OFFLINE"
                                ds5LowBat -> "LOW ${BridgeProtocol.formatDs5BatteryLabel(bs.ds5Battery)}"
                                else -> "BAT ${bs.batteryPercent}%"
                            },
                            fillColor = when {
                                !bs.isBtConnected -> p.amber
                                ds5LowBat -> p.danger
                                else -> p.mint
                            },
                            textColor = if (ds5LowBat) Color.White else Color.Black
                        )
                        Text(
                            text = when {
                                !bs.isBtConnected -> "未配对"
                                ds5LowBat -> "电量极低 · 请充电"
                                else -> "BT 在线"
                            },
                            color = if (ds5LowBat) p.danger else p.ink2,
                            style = Mc02TextStyles.metricCompact
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("DEADMAN // L1", color = p.ink3, style = Mc02TextStyles.microLabel)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusBlock(
                            text = if (bs.isDeadmanPressed) "ACTIVE" else "LOCK",
                            fillColor = if (bs.isDeadmanPressed) p.mint else p.surface,
                            textColor = if (bs.isDeadmanPressed) Color.Black else p.ink3,
                            borderColor = if (bs.isDeadmanPressed) null else p.matrixStrong
                        )
                        Text(
                            text = if (bs.isDeadmanPressed) "按住使能" else "松开锁定",
                            color = p.ink2,
                            style = Mc02TextStyles.metricCompact
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("MAC ALLOWLIST", color = p.ink3, style = Mc02TextStyles.microLabel)
                        StatusBlock(
                            text = if (bs.isMacLocked) "LOCKED" else "OPEN",
                            fillColor = if (bs.isMacLocked) p.cobalt else p.amber,
                            textColor = if (bs.isMacLocked) Color.White else Color.Black
                        )
                    }
                    Text(
                        text = bs.ds5Mac,
                        color = p.ink,
                        style = Mc02TextStyles.metricCompact,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("MC02 UART · L2D/R2D", color = p.ink3, style = Mc02TextStyles.microLabel)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusBlock(
                            text = if (bs.isMc02Alive) "921.6K" else "WAIT",
                            fillColor = if (bs.isMc02Alive) p.mint else p.danger,
                            textColor = Color.Black
                        )
                        Text(
                            text = "L2D:${if (l2Digital) 1 else 0} R2D:${if (r2Digital) 1 else 0}",
                            color = p.ink2,
                            style = Mc02TextStyles.microLabel
                        )
                    }
                }
            }
        }

        // Dual Stick Radar Viewports
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StickRadarViewport(
                title = "左摇杆 · VX",
                axisTag = "L-STICK",
                x = bs.lx,
                y = bs.ly,
                accent = p.cobaltInk,
                modifier = Modifier.weight(1f)
            )
            StickRadarViewport(
                title = "右摇杆 · WZ",
                axisTag = "R-STICK",
                x = bs.rx,
                y = bs.ry,
                accent = p.mintInk,
                modifier = Modifier.weight(1f)
            )
        }

        // L2 / R2 16-segment Analog Trigger Meters
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnalogTriggerMeter(
                label = "L2 蹲姿",
                code = "L2",
                value = bs.l2,
                accent = p.cobaltInk,
                modifier = Modifier.weight(1f)
            )
            AnalogTriggerMeter(
                label = "R2 站高",
                code = "R2",
                value = bs.r2,
                accent = p.mintInk,
                modifier = Modifier.weight(1f)
            )
        }

        // CmdOutStrip: decoded cmdVx / cmdWz / cmdDz from 0x82 telemetry
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 3, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            MatrixCell(
                label = "CMD VX",
                value = "%+06.2f".format(t.cmdVxMps),
                unit = "m/s",
                valueColor = p.cobaltInk,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "CMD WZ",
                value = "%+06.2f".format(t.cmdWzRadS),
                unit = "rad/s",
                valueColor = p.mintInk,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "CMD DZ",
                value = "%+06.3f".format(t.cmdDzM),
                unit = "m",
                valueColor = p.ink,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
        }

        // 16-Key Tactile DS5 Button Matrix (2x8 including L2D and R2D)
        Ds5ButtonMatrix(buttonsMask = bs.buttons)

        // Quick Keymap Sync Strip linking active keymap hash (0x%04X) & Pico readback [0x24]
        val picoHash = state.lastPicoKeymapHash
        val picoSynced = picoHash != null && picoHash == activeHash
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "ACTIVE KEYMAP // 生效键位哈希",
                        color = p.ink3,
                        style = Mc02TextStyles.microLabel
                    )
                    Text(
                        text = activeProfile.name,
                        color = p.ink,
                        style = Mc02TextStyles.labelUi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.keymapSyncStatus,
                        color = if (picoSynced) p.mintInk else p.ink2,
                        style = Mc02TextStyles.codeTag,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBlock(
                        text = "0x%04X".format(activeHash),
                        fillColor = p.cobalt,
                        textColor = Color.White
                    )
                    if (picoHash != null) {
                        StatusBlock(
                            text = if (picoSynced) "SYNC" else "PICO 0x%04X".format(picoHash),
                            fillColor = if (picoSynced) p.mint else p.amber,
                            textColor = Color.Black
                        )
                    }
                }
            }
            SecondaryKey(
                text = "回读 Pico 当前键位 [0x24]",
                sublabel = "APP HASH 0x%04X".format(activeHash),
                accent = p.cobaltInk,
                ledColor = p.cobalt,
                onClick = { viewModel.requestPicoKeymap() },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Three-vehicle LED & dual rumble test keys
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "VEHICLE ID // 车号灯条识别色与双马达震动测试",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SecondaryKey(
                    text = "轮腿青",
                    sublabel = "LED+震动",
                    ledColor = p.cobaltInk,
                    onClick = { viewModel.testPicoDs5RumbleAndLed(0, 180, 255, 170) },
                    modifier = Modifier.weight(1f)
                )
                SecondaryKey(
                    text = "折叠橙",
                    sublabel = "LED+震动",
                    ledColor = p.amber,
                    onClick = { viewModel.testPicoDs5RumbleAndLed(255, 110, 0, 170) },
                    modifier = Modifier.weight(1f)
                )
                SecondaryKey(
                    text = "重装紫",
                    sublabel = "LED+震动",
                    ledColor = p.violet,
                    onClick = { viewModel.testPicoDs5RumbleAndLed(180, 80, 255, 170) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // MAC Allowlist Toggle + HoldToConfirmKey (1.2s) for forgetting BT keys
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.DeadZone)
        ) {
            ToggleKey(
                text = if (bs.isMacLocked) "已锁定 DS5 MAC" else "锁定当前 DS5 MAC",
                sublabel = if (bs.isMacLocked) "TAP TO UNLOCK" else "NVS ALLOWLIST",
                checked = bs.isMacLocked,
                onCheckedChange = { viewModel.setPicoDs5MacLock(it) },
                checkedFill = p.mint,
                checkedInk = Color.Black,
                minHeight = Mc02Dimens.PrimaryKey,
                modifier = Modifier.weight(1.1f)
            )
            HoldToConfirmKey(
                text = "清除配对重扫",
                sublabel = "HOLD 1.2S CLEAR",
                durationMs = 1200,
                fillColor = p.danger,
                fillInkColor = Color.Black,
                onConfirm = viewModel::forgetPicoBtKeys,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DisplayThemePanel(
    themeMode: Mc02ThemeMode,
    onSelectTheme: (Mc02ThemeMode) -> Unit
) {
    val p = Mc02Theme.palette
    Panel(
        index = 4,
        title = "显示模式",
        tag = "THEME // VOID / PAPER",
        subtitle = "VOID 採 Pin 2 OLED 暗黑與 1-Bit 抖動卡（實驗室預設）；PAPER 採 Pin 1 紙白切角建築模式（戶外直射日光）。"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SegmentedKeyChip(
                label = "01 VOID OLED",
                selected = themeMode == Mc02ThemeMode.VOID,
                onClick = { onSelectTheme(Mc02ThemeMode.VOID) },
                accent = p.spot,
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "02 PAPER ORBIT",
                selected = themeMode == Mc02ThemeMode.PAPER,
                onClick = { onSelectTheme(Mc02ThemeMode.PAPER) },
                accent = p.spot,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun LiveOverviewPanel(
    state: BalanceUiState,
    activeProfile: GamepadProfile,
    recorderState: RecorderState,
    compactCols: Boolean
) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val ext = state.telemetryExt
    val wpm = state.wpmPower
    val activeHash = remember(activeProfile) { activeProfile.computeHash() }
    val hasPowerSource = wpm.online || state.hasTelemetryExt

    Panel(
        index = 5,
        title = "整车实时运行概览",
        tag = if (wpm.online) "LIVE OVERVIEW // WPM-PRO + 50HZ" else "LIVE OVERVIEW // 50HZ",
        subtitle = "汇总电源功率（优先 WPM-PRO，离线回退 0x86）、热约束、起身状态机、DWT 推理、当前键位与 CSV 录制流。"
    ) {
        if (!state.linkConnected && !wpm.online) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 10.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "> 链路未连接 — 建立 Wi-Fi / BLE / WPM-PRO / 仿真连接后显示实时整车概览_",
                    color = p.ink3,
                    style = Mc02TextStyles.codeTag
                )
            }
            return@Panel
        }

        val liveVolt = if (wpm.online) wpm.voltageV else ext.batteryV
        val liveCurr = if (wpm.online) wpm.currentA else ext.busCurrentA
        val voltStr = if (hasPowerSource) "%.2f V".format(liveVolt) else "--"
        val voltColor = when {
            !hasPowerSource -> p.ink3
            liveVolt < 21.5f -> p.danger
            liveVolt < 22.5f -> p.amberInk
            else -> p.mintInk
        }
        val currStr = if (hasPowerSource) "%.2f A".format(liveCurr) else "--"
        val powerStr = if (hasPowerSource) "%.1f W".format(state.busPowerW) else "--"
        val voltLabel = if (wpm.online) "WPM 母线电压" else "电池电压 (0x86)"
        val currLabel = if (wpm.online) "WPM 电流" else "母线电流"
        val powerLabel = if (wpm.online) "WPM 功率" else "实时功率"

        val tempStr = if (state.linkConnected) "${t.maxMotorTempC} °C" else "--"
        val tempColor = when {
            !state.linkConnected -> p.ink3
            t.maxMotorTempC >= 65 -> p.danger
            t.maxMotorTempC >= 50 -> p.amberInk
            else -> p.mintInk
        }
        val phase = state.activeStandupPhase
        val phaseColor = when {
            !state.linkConnected -> p.ink3
            phase == StandupPhase.FAULT -> p.danger
            phase == StandupPhase.RL_ACTIVE -> p.mintInk
            phase == StandupPhase.IDLE -> p.ink2
            else -> p.amberInk
        }
        val dwtStr = if (state.linkConnected) "${t.inferLastUs} µs" else "--"
        val dwtColor = when {
            !state.linkConnected -> p.ink3
            t.inferLastUs >= 1200 -> p.danger
            t.inferLastUs >= 500 -> p.amberInk
            else -> p.mintInk
        }
        val keymapStr = "${activeProfile.name} (0x%04X)".format(activeHash)
        val recStr = if (recorderState.active != null) "REC ${recorderState.samples}行" else "待机"
        val recColor = if (recorderState.active != null) p.mintInk else p.ink2

        // Pin 2 OLED Battery & Bus Power 3-row SegmentedMatrixBar
        val socFrac = if (hasPowerSource) ((liveVolt - 21.0f) / 4.2f).coerceIn(0f, 1f) else 0f
        HardwareOledCard(
            dotTitle = "BATTERY",
            leftMeta = "$voltLabel: $voltStr",
            rightMeta = "PWR: $powerStr",
            accentColor = when {
                !hasPowerSource -> Color(0xFF626C7E)
                liveVolt < 21.5f -> p.danger
                liveVolt < 22.5f -> p.amber
                else -> p.spot
            },
            badgeText = if (hasPowerSource) "${(socFrac * 100).toInt()}%" else "--%"
        ) {
            SegmentedMatrixBar(
                fraction = socFrac,
                columns = 28,
                rows = 3,
                activeColor = when {
                    liveVolt < 21.5f -> p.danger
                    liveVolt < 22.5f -> p.amber
                    else -> Color.White
                },
                warnFraction = 1.05f,
                dangerFraction = 1.1f,
                onOledSurface = true,
                barHeight = 16.dp
            )
        }

        if (compactCols) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .exposedMatrix(cols = 2, rows = 4, lineColor = p.matrixLine, drawOuterBorder = true)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell(voltLabel, voltStr, valueColor = voltColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell(currLabel, currStr, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell(powerLabel, powerStr, valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("最高电机温", tempStr, valueColor = tempColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("起身相位", if (state.linkConnected) phase.label else "--", valueColor = phaseColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("DWT 推理", dwtStr, valueColor = dwtColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("生效键位", keymapStr, valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("CSV 录制", recStr, valueColor = recColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .exposedMatrix(cols = 4, rows = 2, lineColor = p.matrixLine, drawOuterBorder = true)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell(voltLabel, voltStr, valueColor = voltColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell(currLabel, currStr, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell(powerLabel, powerStr, valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("最高电机温", tempStr, valueColor = tempColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("起身相位", if (state.linkConnected) phase.label else "--", valueColor = phaseColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("DWT 推理", dwtStr, valueColor = dwtColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("生效键位", keymapStr, valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("CSV 录制", recStr, valueColor = recColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WpmPowerPanel(
    state: BalanceUiState,
    viewModel: BalanceViewModel,
    compactCols: Boolean
) {
    val p = Mc02Theme.palette
    val wpm = state.wpmPower
    val hasWpm = wpm.online || wpm.sampleCount > 0L

    Panel(
        index = 6,
        title = "WPM-PRO 无线功率计 (HTTP READ-ONLY)",
        tag = "GET /api/state // READ-ONLY",
        subtitle = "仅 GET /api/state。BLE 只连接底盘。支持 MC02-RL-XXXX SoftAP（.100–.107）、WPM AP 模式（192.168.4.1）以及同网段实验室路由器 Wi-Fi（BLE + 内网并发）；提示无互联网时选择保持连接。",
        accentShardColor = when {
            wpm.hasAnyProtectTrip -> p.danger
            wpm.online -> p.mint
            else -> null
        }
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            StatusBlock(
                text = when {
                    wpm.online -> "ONLINE"
                    state.wpmPollingActive -> "POLLING"
                    else -> "OFFLINE"
                },
                fillColor = when {
                    wpm.online -> p.mint
                    state.wpmPollingActive -> p.amber
                    else -> p.surfaceRaised
                },
                textColor = if (wpm.online || state.wpmPollingActive) Color.Black else p.ink3,
                borderColor = if (wpm.online || state.wpmPollingActive) null else p.matrixLine,
                showDot = wpm.online || state.wpmPollingActive
            )
            StatusBlock(
                text = if (!wpm.online) "OUTPUT ?" else if (wpm.outputOn) "OUTPUT ON" else "OUTPUT OFF",
                fillColor = if (wpm.online && wpm.outputOn) p.cobalt else p.surfaceRaised,
                textColor = if (wpm.online && wpm.outputOn) Color.White else p.ink3,
                borderColor = if (wpm.online && wpm.outputOn) null else p.matrixLine
            )
            if (wpm.protectBypassed) {
                StatusBlock(
                    text = "BYPASS",
                    fillColor = p.amber,
                    textColor = Color.Black
                )
            }
            listOf(
                "OTP" to wpm.protectOtp,
                "OVP" to wpm.protectOvp,
                "UVP" to wpm.protectUvp,
                "OCP" to wpm.protectOcp
            ).forEach { (label, tripped) ->
                StatusBlock(
                    text = label,
                    fillColor = if (tripped) p.danger else p.surfaceRaised,
                    textColor = if (tripped) Color.Black else p.ink3,
                    borderColor = if (tripped) null else p.matrixLine,
                    showDot = tripped
                )
            }
        }

        Text(
            text = state.wpmStatusMessage,
            color = if (wpm.online) p.mintInk else p.ink2,
            style = Mc02TextStyles.bodyUi
        )
        MatrixTextField(
            label = "WPM-PRO 主机 IP 或域名 (仅 HTTP GET /api/state)",
            value = state.wpmHostInput,
            onValueChange = viewModel::updateWpmHostInput
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrimaryKey(
                text = "自动扫描 WPM",
                sublabel = "AUTO DISCOVER",
                onClick = viewModel::startWpmAutoDiscover,
                modifier = Modifier.weight(1f)
            )
            if (state.wpmPollingActive) {
                DangerKey(
                    text = "断开",
                    sublabel = "STOP WPM",
                    onClick = viewModel::disconnectWpm,
                    modifier = Modifier.weight(0.65f)
                )
            } else {
                SecondaryKey(
                    text = "连接",
                    sublabel = "CONNECT IP",
                    accent = p.cobaltInk,
                    ledColor = p.cobalt,
                    minHeight = Mc02Dimens.PrimaryKey,
                    onClick = { viewModel.connectWpmHost() },
                    modifier = Modifier.weight(0.65f)
                )
            }
            SecondaryKey(
                text = "清零极值",
                sublabel = "RESET PEAKS",
                accent = p.amberInk,
                minHeight = Mc02Dimens.PrimaryKey,
                enabled = hasWpm,
                onClick = viewModel::resetWpmExtrema,
                modifier = Modifier.weight(0.65f)
            )
        }

        val voltColor = when {
            !hasWpm -> p.ink3
            wpm.voltageV < 21.5f -> p.danger
            wpm.voltageV < 22.5f -> p.amberInk
            else -> p.mintInk
        }
        val sagColor = when {
            !hasWpm -> p.ink3
            wpm.busSagPct >= 10f -> p.danger
            wpm.busSagPct >= 8f -> p.amberInk
            else -> p.mintInk
        }
        val voltCell = if (hasWpm) "%.3f V".format(wpm.voltageV) else "--"
        val minVCell = if (hasWpm) "%.3f V".format(wpm.minVoltageV) else "--"
        val currCell = if (hasWpm) "%.2f A".format(wpm.currentA) else "--"
        val peakACell = if (hasWpm) "%.2f A".format(wpm.peakCurrentA) else "--"
        val powerCell = if (hasWpm) "%.1f W".format(wpm.powerW) else "--"
        val peakWCell = if (hasWpm) "%.1f W".format(wpm.peakPowerW) else "--"
        val sagCell = if (hasWpm) "%.2f %%".format(wpm.busSagPct) else "--"
        val energyCell = if (hasWpm) "%.0f mWh / %.0f mAh".format(wpm.energyMwh, wpm.chargeMah) else "--"
        val tempCell = if (hasWpm) "%.1f / %.1f °C".format(wpm.boardTempC, wpm.chipTempC) else "--"
        val wifiCell = if (hasWpm) "${wpm.wifiMode.ifBlank { "--" }} · #${wpm.sampleCount}" else "--"

        // Pin 2 OLED WPM Power 3-row SegmentedMatrixBar (0..300W scale with peak hold)
        val pwrFrac = if (hasWpm) (wpm.powerW / 300f).coerceIn(0f, 1f) else 0f
        val peakPwrFrac = if (hasWpm) (wpm.peakPowerW / 300f).coerceIn(0f, 1f) else 0f
        HardwareOledCard(
            dotTitle = "WPM PWR",
            leftMeta = "POWER: $powerCell  ·  $currCell",
            rightMeta = "PEAK: $peakWCell",
            accentColor = if (wpm.hasAnyProtectTrip) p.danger else if (wpm.online) p.spot else Color(0xFF626C7E),
            badgeText = if (hasWpm) voltCell else "OFFLINE",
            badgeColor = if (wpm.hasAnyProtectTrip) p.danger else if (wpm.online) p.spot else Color(0xFF3A404D)
        ) {
            SegmentedMatrixBar(
                fraction = pwrFrac,
                columns = 30,
                rows = 3,
                activeColor = Color.White,
                warnFraction = 0.65f,
                dangerFraction = 0.85f,
                peakFraction = peakPwrFrac,
                showQuarterNotches = true,
                onOledSurface = true,
                barHeight = 18.dp
            )
        }

        if (compactCols) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .exposedMatrix(cols = 2, rows = 5, lineColor = p.matrixLine, drawOuterBorder = true)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("母线电压", voltCell, valueColor = voltColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("最低跌落 MinV", minVCell, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("实时电流", currCell, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("峰值电流 PeakA", peakACell, valueColor = p.amberInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("实时功率", powerCell, valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("峰值功率 PeakW", peakWCell, valueColor = p.amberInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("压降 Sag", sagCell, valueColor = sagColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("累积能耗 / 电荷", energyCell, valueColor = p.ink2, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("功率计温度", tempCell, valueColor = p.ink2, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("Wi-Fi / 采样数", wifiCell, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .exposedMatrix(cols = 4, rows = 3, lineColor = p.matrixLine, drawOuterBorder = true)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("母线电压", voltCell, valueColor = voltColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("最低跌落 MinV", minVCell, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("实时电流", currCell, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("峰值电流 PeakA", peakACell, valueColor = p.amberInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("实时功率", powerCell, valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("峰值功率 PeakW", peakWCell, valueColor = p.amberInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("压降 Sag", sagCell, valueColor = sagColor, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("累积能耗 / 电荷", energyCell, valueColor = p.ink2, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MatrixCell("功率计温度", tempCell, valueColor = p.ink2, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    MatrixCell("Wi-Fi / 采样数", wifiCell, valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PixelBatteryBlocks(percent: Int, active: Boolean) {
    val p = Mc02Theme.palette
    val lit = if (active) ((percent.coerceIn(0, 100) + 19) / 20).coerceIn(0, 5) else 0
    val col = when {
        !active -> p.ink3
        percent <= 20 -> p.danger
        else -> p.mint
    }
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 1..5) {
            Box(
                modifier = Modifier
                    .size(width = 4.dp, height = 7.dp)
                    .background(if (i <= lit) col else p.matrixLine)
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
    val p = Mc02Theme.palette
    val clamped = value.coerceIn(0f, 1f)
    val pct = (clamped * 100f).toInt()
    val segs = 16

    Column(
        modifier = modifier
            .background(p.surfaceRaised)
            .border(1.dp, p.matrixLine)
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
                color = p.ink2,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 11.sp),
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "%s %3d%%".format(code, pct),
                color = if (pct > 3) accent else p.ink3,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                softWrap = false
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .background(p.surface)
                .border(1.dp, p.matrixLine)
                .padding(1.5.dp)
        ) {
            val gap = 1.5.dp.toPx()
            val segW = (size.width - gap * (segs - 1)) / segs
            val lit = (clamped * segs).toInt().coerceIn(0, segs)
            for (i in 0 until segs) {
                val x = i * (segW + gap)
                drawRect(
                    color = if (i < lit) accent else p.surfaceRaised,
                    topLeft = Offset(x, 0f),
                    size = Size(segW, size.height)
                )
            }
        }
    }
}

private class Ds5Key(val label: String, val bit: Int, val isDeadman: Boolean = false)

private val DS5_ROW1 = listOf(
    Ds5Key("L1", BridgeProtocol.BTN_L1, isDeadman = true),
    Ds5Key("R1", BridgeProtocol.BTN_R1),
    Ds5Key("L2D", BridgeProtocol.BTN_L2_DIG),
    Ds5Key("R2D", BridgeProtocol.BTN_R2_DIG),
    Ds5Key("×", BridgeProtocol.BTN_CROSS),
    Ds5Key("○", BridgeProtocol.BTN_CIRCLE),
    Ds5Key("□", BridgeProtocol.BTN_SQUARE),
    Ds5Key("△", BridgeProtocol.BTN_TRIANGLE)
)
private val DS5_ROW2 = listOf(
    Ds5Key("↑", BridgeProtocol.BTN_UP),
    Ds5Key("↓", BridgeProtocol.BTN_DOWN),
    Ds5Key("←", BridgeProtocol.BTN_LEFT),
    Ds5Key("→", BridgeProtocol.BTN_RIGHT),
    Ds5Key("L3", BridgeProtocol.BTN_L3),
    Ds5Key("R3", BridgeProtocol.BTN_R3),
    Ds5Key("CR", BridgeProtocol.BTN_CREATE),
    Ds5Key("OP", BridgeProtocol.BTN_OPTIONS)
)
private val DS5_ROWS = listOf(DS5_ROW1, DS5_ROW2)

@Composable
private fun Ds5ButtonMatrix(buttonsMask: Int) {
    val p = Mc02Theme.palette
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DIGITAL INPUT // 16 键实时矩阵",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            Text(
                text = if (buttonsMask == 0) "IDLE" else "0x%04X".format(buttonsMask),
                color = if (buttonsMask == 0) p.ink3 else p.cobaltInk,
                style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold)
            )
        }
        DS5_ROWS.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                rowItems.forEach { key ->
                    val pressed = (buttonsMask and key.bit) != 0
                    val bg = when {
                        pressed && key.isDeadman -> p.mint
                        pressed -> p.cobalt
                        else -> p.surfaceRaised
                    }
                    val fg = when {
                        pressed && key.isDeadman -> Color.Black
                        pressed -> p.lime
                        else -> p.ink3
                    }
                    val bd = when {
                        pressed && key.isDeadman -> p.mint
                        pressed -> p.cobalt
                        else -> p.matrixLine
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .background(bg)
                            .border(1.dp, bd),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = key.label,
                            color = fg,
                            style = Mc02TextStyles.metricCompact.copy(fontSize = 10.sp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

/**
 * Quiet single-row calibration & standup entry placed BELOW the Pico Wi-Fi link card so Page 1
 * stays focused on wireless connection while keeping 0x14 / 0x03 calibration 1 tap away.
 */
@Composable
private fun CompactCalibrationShortcutRow(
    state: BalanceUiState,
    onOpenCalibration: () -> Unit
) {
    val p = Mc02Theme.palette
    val profile = state.selectedGroundProfile
    val poseEval = remember(
        profile, state.linkConnected, state.hasFreshTelemetry, state.telemetry,
        state.preCrouchCfg.enabledOverride, state.liveProfileLimits[profile.index]
    ) {
        classifyStage0Pose(
            profile = profile,
            linkConnected = state.linkConnected,
            fresh = state.hasFreshTelemetry,
            t = state.telemetry,
            stage0EnabledOverride = state.preCrouchCfg.enabledOverride,
            liveLimits = state.liveProfileLimits[profile.index]
        )
    }
    val wrapDetection = remember(
        state.linkConnected, state.hasFreshTelemetry, state.telemetry, state.hipOffsetsMrad
    ) {
        detectHipPowerCycleWrap(
            linkConnected = state.linkConnected,
            fresh = state.hasFreshTelemetry,
            t = state.telemetry,
            knownOffsetsMrad = state.hipOffsetsMrad
        )
    }
    val (chipFill, chipInk) = when {
        wrapDetection != null -> p.amber to Color.Black
        poseEval.poseClass == Stage0PoseClass.CROUCH_DIRECT_RL -> p.spot to p.spotInk
        poseEval.poseClass == Stage0PoseClass.FLAT_STAGE0_READY -> p.spot to p.spotInk
        poseEval.poseClass == Stage0PoseClass.OUT_OF_BOUNDS -> p.danger to Color.White
        else -> p.surfaceRaised to p.ink3
    }
    val badgeLabel = if (wrapDetection != null) "单髋跳圈" else poseEval.badgeShort
    ChamferStageContainer(
        watermarkText = "CALIB",
        contentPadding = 12.dp,
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .clickable(onClick = onOpenCalibration)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OrbitCircleAnchor(
                size = 8.dp,
                color = if (wrapDetection != null) p.amber
                else if (poseEval.poseClass == Stage0PoseClass.OUT_OF_BOUNDS) p.danger
                else if (state.hasFreshTelemetry) p.spot else p.cobalt
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "标定与自动进蹲引导 · ${profile.code.uppercase()} ${profile.shortLabel}",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (wrapDetection != null) {
                        wrapDetection.summaryText
                    } else {
                        "0x14 垂直标定 · 0x03 IMU · Stage-0 / P0..P5"
                    },
                    color = if (wrapDetection != null) p.amberInk else p.ink3,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusBlock(
                text = badgeLabel,
                fillColor = chipFill,
                textColor = chipInk,
                borderColor = if (wrapDetection == null && poseEval.poseClass == Stage0PoseClass.WAITING) p.matrixLine else null,
                showDot = false
            )
            Text(
                text = "›",
                color = p.spotText,
                style = Mc02TextStyles.titlePanel,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
