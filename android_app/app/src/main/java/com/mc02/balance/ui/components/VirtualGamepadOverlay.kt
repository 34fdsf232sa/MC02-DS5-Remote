package com.mc02.balance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mc02.balance.keymap.GamepadProfile
import com.mc02.balance.keymap.PhysicalAxisSource
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.StandupPhase
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.theme.Mc02BalanceTheme
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.ui.theme.Mc02ThemeMode
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.virtualAxis
import java.util.Locale

// Pointer handlers share one live state so simultaneous changes never overwrite another finger.
private class PadTouches(private val viewModel: BalanceViewModel) {
    var left by mutableStateOf(Offset.Zero)
    var right by mutableStateOf(Offset.Zero)
    var buttons by mutableIntStateOf(0)
    var holding by mutableStateOf(false)
    var latched by mutableStateOf(false)

    fun publish() {
        val enabled = holding || latched
        val mask = if (enabled) buttons or BridgeProtocol.BTN_L1 else buttons
        viewModel.updateVirtualPadInput(left.x, left.y, right.x, right.y, mask, enabled)
    }
}

@Composable
fun VirtualGamepadOverlay(
    state: BalanceUiState,
    viewModel: BalanceViewModel,
    themeMode: Mc02ThemeMode = Mc02ThemeMode.VOID
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val physical = state.linkMode != LinkMode.DEMO_SIM && state.bridgeStatus.isBtConnected
    val available = state.linkConnected && !physical
    val profile by viewModel.activeKeymapProfile.collectAsState()
    val touches = remember(available) { PadTouches(viewModel) }
    val close = { viewModel.setVirtualPadOpen(false) }

    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) close()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.setVirtualPadActive(false)
        }
    }
    LaunchedEffect(available) { viewModel.setVirtualPadActive(available) }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Mc02BalanceTheme(mode = themeMode) {
            val p = Mc02Theme.palette
            BoxWithConstraints(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().padding(6.dp)) {
                val wide = maxWidth >= 560.dp && maxWidth > maxHeight
                val active = state.virtualPadActive && available
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (wide) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PadReadout(state, Modifier.weight(1f))
                            PadHeaderKeys(state, viewModel, Modifier.width(310.dp))
                        }
                    } else {
                        PadReadout(state, Modifier.fillMaxWidth())
                        PadHeaderKeys(state, viewModel, Modifier.fillMaxWidth())
                    }
                    val warning = when {
                        !state.linkConnected -> "链路离线  ·  请先连接 Pico 或开启离线仿真"
                        physical -> "实体 DS5 优先  ·  虚拟输入已暂停"
                        touches.latched -> "⚠ 已锁定使能  ·  松手仍使能，再按 LATCH 解除"
                        touches.holding -> "L1 使能中  ·  松开即取消使能"
                        else -> "按住 L1 使能  ·  LATCH 锁定后松手仍使能"
                    }
                    Text(
                        warning, Modifier.fillMaxWidth(),
                        color = if (!available || touches.latched) p.amber else if (touches.holding) p.mint else p.ink2,
                        fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center
                    )
                    if (wide) {
                        Row(
                            Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StickWell(true, touches, profile, active, Modifier.weight(1f))
                            Column(Modifier.width(208.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                EnableKeys(touches, active, stacked = true)
                                ActionKeys(touches, active)
                            }
                            StickWell(false, touches, profile, active, Modifier.weight(1f))
                        }
                    } else {
                        Spacer(Modifier.weight(0.65f))
                        EnableKeys(touches, active, stacked = false)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StickWell(true, touches, profile, active, Modifier.weight(1f))
                            StickWell(false, touches, profile, active, Modifier.weight(1f))
                        }
                        ActionKeys(touches, active)
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PadReadout(state: BalanceUiState, modifier: Modifier) {
    val p = Mc02Theme.palette
    val t = state.telemetry
    val hasFault = t.rlMode == 3 || t.rlFault != 0
    val linkKind = when {
        !state.linkConnected -> LinkKind.OFFLINE
        state.linkMode == LinkMode.WIFI_UDP -> LinkKind.UDP
        state.linkMode == LinkMode.BLE_GATT -> LinkKind.BLE
        state.linkMode == LinkMode.DEMO_SIM -> LinkKind.SIM
        else -> LinkKind.OFFLINE
    }
    val stateKind = when {
        hasFault -> StateKind.FAULT
        state.activeStandupPhase == StandupPhase.RECOVERY -> StateKind.RECOVERY
        t.isArmed && t.rlMode == 2 -> StateKind.ACTIVE
        t.isArmed && t.rlMode == 1 -> StateKind.SOFT
        t.isArmed -> StateKind.ARMED
        else -> StateKind.LOCKED
    }
    Row(
        modifier = modifier
            .background(p.surfaceRaised)
            .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MatrixCell(
            label = "V",
            value = String.format(Locale.ROOT, "%.2f", t.cmdVxMps),
            unit = "m/s",
            valueStyle = Mc02TextStyles.metricValue,
            modifier = Modifier.weight(1f)
        )
        MatrixCell(
            label = "WZ",
            value = String.format(Locale.ROOT, "%.2f", t.cmdWzRadS),
            unit = "rad/s",
            valueStyle = Mc02TextStyles.metricValue,
            modifier = Modifier.weight(1f)
        )
        MatrixCell(
            label = "PITCH",
            value = String.format(Locale.ROOT, "%+.1f", t.pitchDeg),
            unit = "°",
            valueStyle = Mc02TextStyles.metricValue,
            modifier = Modifier.weight(1f)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LinkStatusBlock(
                kind = linkKind,
                hz = state.telemetryHz,
                stale = state.isTelemetryStale
            )
            MachineStateBlock(kind = stateKind)
        }
    }
}

@Composable
private fun PadHeaderKeys(state: BalanceUiState, viewModel: BalanceViewModel, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.telemetry.isArmed) {
            SecondaryKey("DISARM", { viewModel.setArmTeleop(false) }, Modifier.weight(1f), accent = Mc02Theme.palette.amber)
        } else {
            HoldToConfirmKey(
                "ARM", { viewModel.setArmTeleop(true) }, Modifier.weight(1f),
                holdLabel = "ARM", enabled = state.linkConnected, minHeight = 48.dp
            )
        }
        // DangerKey supplies Mc02Haptics.danger.
        DangerKey("E-STOP 急停", viewModel::triggerEmergencyStop, Modifier.weight(1.35f), minHeight = 48.dp)
        SecondaryKey("关闭 CLOSE", { viewModel.setVirtualPadOpen(false) }, Modifier.weight(1.1f))
    }
}

@Composable
private fun EnableKeys(touches: PadTouches, active: Boolean, stacked: Boolean) {
    @Composable fun hold(modifier: Modifier) {
        HoldPad("L1 使能 DEADMAN", touches.holding, active, modifier, deadman = true) {
            touches.holding = it
            touches.publish()
        }
    }
    @Composable fun latch(modifier: Modifier) {
        ToggleKey(
            "LATCH 锁定使能", touches.latched,
            {
                touches.latched = it
                touches.publish()
            },
            modifier, checkedFill = Mc02Theme.palette.amber, checkedInk = Color.Black, enabled = active
        )
    }
    if (stacked) {
        hold(Modifier.fillMaxWidth())
        latch(Modifier.fillMaxWidth())
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            hold(Modifier.weight(1f))
            latch(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ActionKeys(touches: PadTouches, active: Boolean) {
    @Composable fun RowScope.action(label: String, bit: Int) {
        HoldPad(label, touches.buttons and bit != 0, active, Modifier.weight(1f)) { down ->
            touches.buttons = if (down) touches.buttons or bit else touches.buttons and bit.inv()
            touches.publish()
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        action("× STANDUP", BridgeProtocol.BTN_CROSS)
        action("○ CROUCH", BridgeProtocol.BTN_CIRCLE)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        action("△ SPIN", BridgeProtocol.BTN_TRIANGLE)
        action("R1 MARKER", BridgeProtocol.BTN_R1)
    }
}

@Composable
private fun HoldPad(
    label: String, down: Boolean, active: Boolean, modifier: Modifier,
    deadman: Boolean = false, onChange: (Boolean) -> Unit
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(onChange)
    val accent = if (deadman) p.mint else p.cobaltInk
    Box(
        modifier.height(48.dp)
            .background(if (down) accent else p.surfaceRaised)
            .border(1.dp, if (active) accent else p.matrixLine)
            .trackFinger(active, onMove = { _, first ->
                if (first) {
                    latest(true)
                    if (deadman) Mc02Haptics.holdConfirm(context, view, haptics)
                    else Mc02Haptics.tap(context, view, haptics)
                }
            }, onRelease = { latest(false) }),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = if (!active) p.ink3 else if (down) Color.Black else p.ink,
            fontSize = 12.sp, fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun StickWell(
    left: Boolean, touches: PadTouches, profile: GamepadProfile, active: Boolean, modifier: Modifier
) {
    val p = Mc02Theme.palette
    val x = profile.virtualAxis(if (left) PhysicalAxisSource.LX else PhysicalAxisSource.RX)
    val y = profile.virtualAxis(if (left) PhysicalAxisSource.LY else PhysicalAxisSource.RY)
    val value = if (left) touches.left else touches.right
    val accent = if (!active) p.ink3 else if (left) p.mint else p.cobaltInk
    val fidColor = if (active) accent else p.matrixStrong
    fun setStick(position: Offset) {
        if (left) touches.left = position else touches.right = position
        touches.publish()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.aspectRatio(1f).clipToBounds().background(p.surfaceRaised).border(1.dp, accent)
                .trackFinger(active, { position, _ -> setStick(position) }, { setStick(Offset.Zero) })
        ) {
            val axes = if (left) "LX / LY" else "RX / RY"
            Canvas(Modifier.matchParentSize()) {
                // 8.dp faint matrix grid
                val gridStep = 8.dp.toPx().coerceAtLeast(4f)
                var gx = gridStep
                while (gx < size.width) {
                    drawLine(p.matrixFaint, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                    gx += gridStep
                }
                var gy = gridStep
                while (gy < size.height) {
                    drawLine(p.matrixFaint, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                    gy += gridStep
                }

                // Crosshair datum lines
                val c = center
                val dz = Offset(c.x * x.deadzonePct / 100f, c.y * y.deadzonePct / 100f)
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
                drawLine(p.matrixStrong, Offset(0f, c.y), Offset(size.width, c.y), 1.dp.toPx())
                drawLine(p.matrixStrong, Offset(c.x, 0f), Offset(c.x, size.height), 1.dp.toPx())

                // Dashed amber deadzone rectangle
                drawRect(
                    p.amber, c - dz, Size(dz.x * 2, dz.y * 2),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = dash)
                )

                // Vector & rectangular cursor cap
                val tip = c + Offset(value.x * c.x, -value.y * c.y)
                drawLine(accent, c, tip, 2.dp.toPx())
                val half = 6.dp.toPx()
                drawRect(accent, tip - Offset(half, half), Size(half * 2, half * 2))

                // 4x4.dp corner fiducial squares
                val sq = Mc02Dimens.Fiducial.toPx()
                val inset = 2.dp.toPx()
                val fsz = Size(sq, sq)
                drawRect(fidColor, Offset(inset, inset), fsz)
                drawRect(fidColor, Offset(size.width - inset - sq, inset), fsz)
                drawRect(fidColor, Offset(inset, size.height - inset - sq), fsz)
                drawRect(fidColor, Offset(size.width - inset - sq, size.height - inset - sq), fsz)
            }
            Text(
                "$axes   DZ ${x.deadzonePct}/${y.deadzonePct}%",
                Modifier.align(Alignment.TopStart).padding(8.dp),
                color = p.ink2,
                style = Mc02TextStyles.microLabel,
                maxLines = 1
            )
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    String.format(Locale.ROOT, "X %+.2f", value.x),
                    color = if (active) p.ink else p.ink3,
                    style = Mc02TextStyles.metricCompact,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    String.format(Locale.ROOT, "Y %+.2f", value.y),
                    color = if (active) p.ink else p.ink3,
                    style = Mc02TextStyles.metricCompact,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

// One owner per control. A second finger cannot take over a well or delay its release.
private fun Modifier.trackFinger(
    active: Boolean, onMove: (Offset, Boolean) -> Unit, onRelease: () -> Unit
) = pointerInput(active) {
    if (!active) return@pointerInput
    awaitPointerEventScope {
        while (true) {
            val down = awaitPointerEvent().changes.firstOrNull { it.changedToDown() } ?: continue
            val owner: PointerId = down.id
            try {
                var change = down
                while (change.pressed) {
                    change.consume()
                    val x = change.position.x * 2f / size.width.coerceAtLeast(1) - 1f
                    val y = 1f - change.position.y * 2f / size.height.coerceAtLeast(1)
                    onMove(Offset(x.coerceIn(-1f, 1f), y.coerceIn(-1f, 1f)), change === down)
                    change = awaitPointerEvent().changes.firstOrNull { it.id == owner } ?: break
                }
            } finally {
                onRelease()
            }
        }
    }
}
