package com.mc02.balance.ui.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mc02.balance.kinematics.GuideAnimation
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.GuideStage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun StandupGuideDialog(state: BalanceUiState, viewModel: BalanceViewModel) {
    val guide = state.standupGuide
    if (guide.stage == GuideStage.CLOSED) return

    // Inherit active VOID / PAPER palette directly from MainActivity's Mc02BalanceTheme
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val animation = remember(context) {
        runCatching {
            GuideAnimation(
                context.assets.open("chassis/p2_guide.json").bufferedReader().use { it.readText() }
            )
        }.getOrNull()
    }

    var stageMode by remember { mutableStateOf(GuideStageMode.ANIMATION) }
    var clip by remember { mutableStateOf("manual") }
    var timeMs by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    var looping by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var camAz by remember { mutableFloatStateOf(90f) }
    var camEl by remember { mutableFloatStateOf(8f) }
    var camZoom by remember { mutableFloatStateOf(0.96f) }

    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    val realLink = state.linkMode == LinkMode.WIFI_UDP || state.linkMode == LinkMode.BLE_GATT
    val linkKind = when {
        !state.linkConnected -> LinkKind.OFFLINE
        state.linkMode == LinkMode.WIFI_UDP -> LinkKind.UDP
        state.linkMode == LinkMode.BLE_GATT -> LinkKind.BLE
        state.linkMode == LinkMode.DEMO_SIM -> LinkKind.SIM
        else -> LinkKind.OFFLINE
    }
    val liveValid = realLink &&
        state.hasFreshTelemetry &&
        state.telemetry.attitudeValid &&
        state.telemetry.areHipsOnline &&
        state.telemetry.qHipRad.size == 4 &&
        state.telemetry.qHipRad.all { it.isFinite() } &&
        state.leftLegPose.valid &&
        state.rightLegPose.valid

    LaunchedEffect(guide.stage) {
        if (guide.stage == GuideStage.MENU) {
            // Smoothly reveal the newly unlocked independent launch panel.
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    // Monotonic playback loop supporting 0.5x / 1.0x speed and loop toggle
    LaunchedEffect(playing, clip, playbackSpeed, looping, animation) {
        val data = animation ?: return@LaunchedEffect
        val end = runCatching { data.duration(clip) }.getOrDefault(0f)
        if (!playing || end <= 0f) return@LaunchedEffect
        var anchorRealMs = SystemClock.elapsedRealtime()
        var anchorAnimMs = timeMs.coerceIn(0f, end)
        while (playing) {
            val next = anchorAnimMs + (SystemClock.elapsedRealtime() - anchorRealMs) * playbackSpeed
            if (next >= end) {
                if (looping) {
                    anchorRealMs = SystemClock.elapsedRealtime()
                    anchorAnimMs = 0f
                    timeMs = 0f
                } else {
                    timeMs = end
                    playing = false
                }
            } else {
                timeMs = next
            }
            delay(33L)
        }
    }

    Dialog(
        onDismissRequest = viewModel::closeStandupGuide,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(p.bg)
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        ) {
            GuideHeaderBar(
                stage = guide.stage,
                linkKind = linkKind,
                linkHz = state.telemetryHz,
                linkStale = state.isTelemetryStale,
                allVerified = guide.allVerified
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
            ) {
                Spacer(modifier = Modifier.height(0.dp))

                // Panel 01: Unified 3D stage (animation playback + live target ghost)
                GuideAnimationStage(
                    state = state,
                    liveValid = liveValid,
                    animation = animation,
                    stageMode = stageMode,
                    onStageModeChange = { next ->
                        stageMode = next
                        camZoom = if (next == GuideStageMode.LIVE_ALIGN) 0.98f else 0.96f
                    },
                    clip = clip,
                    onClipChange = { nextClip ->
                        clip = nextClip
                        timeMs = 0f
                    },
                    timeMs = timeMs,
                    onTimeChange = { timeMs = it },
                    playing = playing,
                    onPlayingChange = { playing = it },
                    looping = looping,
                    onLoopingChange = { looping = it },
                    playbackSpeed = playbackSpeed,
                    onPlaybackSpeedChange = { playbackSpeed = it },
                    camAz = camAz,
                    camEl = camEl,
                    camZoom = camZoom,
                    onCamChange = { az, el, zoom ->
                        camAz = az
                        camEl = el
                        camZoom = zoom
                    },
                    onResetCamera = {
                        camAz = 90f
                        camEl = 8f
                        camZoom = if (stageMode == GuideStageMode.LIVE_ALIGN) 0.98f else 0.96f
                    }
                )

                // Panel 02: Pure Compose 2D dual sagittal alignment overlay + live hip adjustment vectors
                Panel(
                    index = 2,
                    title = "实车姿态与目标虚影对齐",
                    tag = if (liveValid) "LIVE // SAGITTAL 2D" else "WAIT FEED",
                    badgeColor = if (liveValid) p.cobalt else p.amber
                ) {
                    DualSagittalOverlayCard(
                        state = state,
                        liveValid = liveValid,
                        onShow3dGhost = {
                            playing = false
                            stageMode = GuideStageMode.LIVE_ALIGN
                            camAz = 90f
                            camEl = 8f
                            camZoom = 0.98f
                            scope.launch { scrollState.animateScrollTo(0) }
                        }
                    )

                    LiveHipAdjustmentPanel(
                        state = state,
                        liveValid = liveValid
                    )
                }

                // Panel 03: Operator confirmation rows & 0x17 firmware preflight checks
                Panel(
                    index = 3,
                    title = "现场确认与 0x17 固件预检",
                    tag = "CHECKLIST // 500MS TTL",
                    badgeColor = if (guide.allVerified) p.mint else p.cobalt
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GuideSafetyCheckRow(
                            text = "已可靠支撑、完全失能，并按模型摆好双腿",
                            checked = guide.supported,
                            onCheckedChange = {
                                viewModel.setGuideConfirmation(it, guide.peopleClear, guide.tipProtected)
                            }
                        )
                        GuideSafetyCheckRow(
                            text = "人员已撤离运动范围",
                            checked = guide.peopleClear,
                            onCheckedChange = {
                                viewModel.setGuideConfirmation(guide.supported, it, guide.tipProtected)
                            }
                        )
                        GuideSafetyCheckRow(
                            text = "防翻措施与物理停机手段已就绪",
                            checked = guide.tipProtected,
                            onCheckedChange = {
                                viewModel.setGuideConfirmation(guide.supported, guide.peopleClear, it)
                            }
                        )
                    }

                    PrimaryKey(
                        text = "确认摆好，验证新数据",
                        onClick = viewModel::confirmGuidePlacement,
                        enabled = guide.confirmed,
                        ledColor = if (guide.confirmed) p.mint else null,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (guide.notice.isNotEmpty()) {
                        val isErrorNotice = guide.notice.contains("拒绝") ||
                            guide.notice.contains("不支持") ||
                            guide.notice.contains("过期") ||
                            guide.notice.contains("变化")
                        GuideAlertWell(
                            badge = if (isErrorNotice) "ALERT" else "NOTICE",
                            message = guide.notice,
                            fillColor = if (isErrorNotice) p.danger else p.amber,
                            striped = guide.notice.contains("过期")
                        )
                    }

                    PreflightSummaryStrip(guide = guide)

                    if (guide.checks.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            guide.checks.forEach { check ->
                                ChecklistRow(
                                    name = check.label,
                                    detail = check.detail,
                                    ok = check.passed == true,
                                    fail = check.passed == false
                                )
                            }
                        }
                    }

                    Text(
                        text = "App 核对遥测，0x17 核对 P2 配置、低速与三轮 MIT。预检从请求发出起有效 500 ms，启动时固件会再次检查。",
                        color = p.ink2,
                        style = Mc02TextStyles.bodyUi
                    )

                    PrimaryKey(
                        text = "进入下一步菜单",
                        onClick = viewModel::enterGuideMenu,
                        enabled = guide.confirmedAtMs != null && guide.allVerified,
                        ledColor = if (guide.confirmedAtMs != null && guide.allVerified) p.mint else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Panel 04: Independent launch operations (MENU stage only)
                if (guide.stage == GuideStage.MENU) {
                    Panel(
                        index = 4,
                        title = "下一步 · 独立启动操作",
                        tag = "INTERLOCK // HOLD 1.2S",
                        badgeColor = p.amber,
                        accentShardColor = p.amber
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .hazardStripes(
                                    stripeColor = Color.Black.copy(alpha = 0.20f),
                                    backgroundColor = p.amber,
                                    stripeWidth = 4.dp
                                )
                                .border(1.5.dp, p.amber)
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(p.surface)
                                    .border(1.dp, Color.Black)
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "进入启动菜单不等于已上电。长按 1.2 秒触发时，App 会再次校验并由固件执行最终 0x17 检查。",
                                    color = p.ink,
                                    style = Mc02TextStyles.bodyUi
                                )
                            }

                            HoldToConfirmKey(
                                text = "起身运行 6 秒",
                                sublabel = "固件最终检查后执行",
                                durationMs = 1200,
                                fillColor = p.amber,
                                fillInkColor = Color.Black,
                                enabled = guide.allVerified,
                                onConfirm = { viewModel.startTetheredTimedRun(6000) },
                                modifier = Modifier.fillMaxWidth()
                            )

                            HoldToConfirmKey(
                                text = "遥控解锁",
                                sublabel = "独立操作",
                                durationMs = 1200,
                                fillColor = p.cobalt,
                                fillInkColor = Color.White,
                                enabled = guide.allVerified,
                                onConfirm = { viewModel.setArmTeleop(true) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (guide.commandOutcome.isNotEmpty()) {
                            GuideAlertWell(
                                badge = if (guide.commandOutcome.contains("拒绝")) "REJECT" else "ACK",
                                message = guide.commandOutcome,
                                fillColor = if (guide.commandOutcome.contains("拒绝")) p.danger else p.amber
                            )
                        }
                    }
                } else if (guide.commandOutcome.isNotEmpty()) {
                    Column(modifier = Modifier.padding(horizontal = Mc02Dimens.ContentInset)) {
                        GuideAlertWell(
                            badge = if (guide.commandOutcome.contains("拒绝")) "REJECT" else "ACK",
                            message = guide.commandOutcome,
                            fillColor = if (guide.commandOutcome.contains("拒绝")) p.danger else p.amber
                        )
                    }
                }

                // Bottom protocol disclaimer well
                Text(
                    text = "站稳需固件持续验证倾角、策略名义角和低速。动画计时仅用于播放。",
                    color = p.ink3,
                    style = Mc02TextStyles.bodyUi,
                    modifier = Modifier.padding(horizontal = Mc02Dimens.ContentInset)
                )

                Spacer(modifier = Modifier.height(12.dp))
            }

            GuideBottomSafetyBar(
                onCancel = viewModel::closeStandupGuide,
                onDisarm = { viewModel.setArmTeleop(false) },
                onEmergencyStop = viewModel::triggerEmergencyStop
            )
        }
    }
}
