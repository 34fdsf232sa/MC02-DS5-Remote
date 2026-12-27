package com.mc02.balance.ui.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/**
 * Swiss/Braun minimalist 3-step guided standup flow:
 * - Step 01 (摆腿): open hero 3D stage + single play/scrub row + primary CTA; options in Level-2 sheet.
 * - Step 02 (预检): calm hairline safety checks + concise 0x17 summary; 13 checks & 2D plots in Level-2 sheet.
 * - Step 03 (启动): high-gravity launch stage with only the 2 hold-to-confirm actions + TTL hairline.
 *
 * Preserves 100% of StandupGuideFlow, StandPreflightRequests, 500 ms TTL, and single-GLSurfaceView guarantees.
 */
@Composable
fun StandupGuideDialog(state: BalanceUiState, viewModel: BalanceViewModel) {
    val guide = state.standupGuide
    if (guide.stage == GuideStage.CLOSED) return

    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val context = LocalContext.current
    val animation = remember(context) {
        runCatching {
            GuideAnimation(
                context.assets.open("chassis/p2_guide.json").bufferedReader().use { it.readText() }
            )
        }.getOrNull()
    }

    var viewStep by remember { mutableIntStateOf(0) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showDetailSheet by remember { mutableStateOf(false) }

    var stageMode by remember { mutableStateOf(GuideStageMode.ANIMATION) }
    var clip by remember { mutableStateOf("manual") }
    var timeMs by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    var looping by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var camAz by remember { mutableFloatStateOf(90f) }
    var camEl by remember { mutableFloatStateOf(8f) }
    var camZoom by remember { mutableFloatStateOf(0.96f) }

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

    val durationMs = remember(animation, clip) {
        animation?.let { runCatching { it.duration(clip) }.getOrDefault(0f) } ?: 0f
    }
    val safeTimeMs = timeMs.coerceIn(0f, durationMs.coerceAtLeast(0f))
    val activePhase = remember(animation, clip, safeTimeMs) {
        animation?.let { runCatching { it.phaseAt(clip, safeTimeMs) }.getOrNull() }
    }

    // Sync viewStep cleanly with firmware-gated guide.stage transitions
    LaunchedEffect(guide.stage, guide.notice) {
        when (guide.stage) {
            GuideStage.MENU -> {
                playing = false
                showOptionsSheet = false
                viewStep = 2
            }
            GuideStage.VERIFY -> {
                if (viewStep == 2) viewStep = 1
            }
            GuideStage.PLACEMENT -> {
                if (viewStep == 2 && guide.notice.isNotBlank()) viewStep = 1
            }
            GuideStage.CLOSED -> Unit
        }
    }

    // Monotonic playback loop (runs only on Step 1)
    LaunchedEffect(viewStep, playing, clip, playbackSpeed, looping, animation) {
        if (viewStep != 0) return@LaunchedEffect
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
                .background(p.surface)
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        ) {
            GuideHeaderBar(
                stage = guide.stage,
                viewStep = viewStep,
                onSelectStep = { nextStep ->
                    if (nextStep == 0) {
                        viewStep = 0
                    } else if (nextStep == 1) {
                        playing = false
                        viewStep = 1
                    } else if (nextStep == 2 && guide.stage == GuideStage.MENU) {
                        playing = false
                        viewStep = 2
                    }
                },
                linkKind = linkKind,
                linkHz = state.telemetryHz,
                linkStale = state.isTelemetryStale,
                allVerified = guide.allVerified,
                showOptionsAction = viewStep == 0,
                onOpenOptions = { showOptionsSheet = true }
            )

            when (viewStep) {
                0 -> {
                    GuidePlacementHero(
                        state = state,
                        liveValid = liveValid,
                        animation = animation,
                        stageMode = stageMode,
                        onStageModeChange = { next ->
                            if (next == GuideStageMode.LIVE_ALIGN) playing = false
                            stageMode = next
                            camZoom = if (next == GuideStageMode.LIVE_ALIGN) 0.98f else 0.96f
                        },
                        clip = clip,
                        activePhase = activePhase,
                        safeTimeMs = safeTimeMs,
                        durationMs = durationMs,
                        playing = playing,
                        onPlayingChange = { playing = it },
                        onTimeChange = { timeMs = it },
                        camAz = camAz,
                        camEl = camEl,
                        camZoom = camZoom,
                        onCamChange = { az, el, zoom ->
                            camAz = az
                            camEl = el
                            camZoom = zoom
                        },
                        onOpenOptions = { showOptionsSheet = true },
                        onOpenDetail = { showDetailSheet = true },
                        onProceedToVerify = {
                            playing = false
                            viewStep = 1
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                1 -> {
                    val passCount = guide.checks.count { it.passed == true }
                    val totalCount = guide.checks.size
                    val failingChecks = if (guide.confirmedAtMs != null) {
                        guide.checks.filter { it.passed == false }
                    } else {
                        emptyList()
                    }
                    val hasAlert = guide.notice.isNotBlank() || failingChecks.isNotEmpty()
                    val isErrorNotice = guide.notice.contains("拒绝") ||
                        guide.notice.contains("不支持") ||
                        guide.notice.contains("过期") ||
                        guide.notice.contains("变化") ||
                        failingChecks.isNotEmpty()
                    val menuReady = guide.confirmedAtMs != null && guide.allVerified

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(p.surface)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        PreflightSummaryHeader(guide = guide)

                        if (hasAlert) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (guide.notice.isNotBlank()) {
                                    GuideAlertLine(
                                        message = guide.notice,
                                        isError = isErrorNotice
                                    )
                                }
                                if (failingChecks.isNotEmpty()) {
                                    val uniqueFailures = failingChecks.filterNot { check ->
                                        guide.notice.isNotBlank() && check.detail.contains(guide.notice)
                                    }
                                    if (uniqueFailures.isNotEmpty()) {
                                        val summary = uniqueFailures.joinToString("\n") { "${it.label}：${it.detail}" }
                                        GuideAlertLine(
                                            message = summary,
                                            isError = true
                                        )
                                    }
                                }
                            }
                        }

                        // 3 quiet hairline safety check rows (no enclosing boxes)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            GuideSafetyCheckRow(
                                text = "已可靠支撑、完全失能，并按模型摆好双腿",
                                checked = guide.supported,
                                onCheckedChange = {
                                    viewModel.setGuideConfirmation(it, guide.peopleClear, guide.tipProtected)
                                }
                            )
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            GuideSafetyCheckRow(
                                text = "人员已撤离运动范围",
                                checked = guide.peopleClear,
                                onCheckedChange = {
                                    viewModel.setGuideConfirmation(guide.supported, it, guide.tipProtected)
                                }
                            )
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                            GuideSafetyCheckRow(
                                text = "防翻措施与物理停机手段已就绪",
                                checked = guide.tipProtected,
                                onCheckedChange = {
                                    viewModel.setGuideConfirmation(guide.supported, guide.peopleClear, it)
                                }
                            )
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        }

                        // Quiet Level-2 disclosure row for 13-item preflight & 2D sagittal views
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable(role = Role.Button) { showDetailSheet = true }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (totalCount > 0) {
                                    "预检明细 ($passCount/$totalCount) 与 2D 实车偏差"
                                } else {
                                    "2D 实车偏差与参考角度"
                                },
                                color = p.ink2,
                                style = Mc02TextStyles.bodyUi,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "查看 ›",
                                color = p.ink,
                                style = Mc02TextStyles.labelUi,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        // Single dominant CTA depending on readiness
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (menuReady) {
                                PrimaryKey(
                                    text = "进入下一步菜单",
                                    onClick = viewModel::enterGuideMenu,
                                    enabled = true,
                                    ledColor = p.mint,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                SecondaryKey(
                                    text = "确认摆好，验证新数据",
                                    onClick = viewModel::confirmGuidePlacement,
                                    enabled = guide.confirmed,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                PrimaryKey(
                                    text = "确认摆好，验证新数据",
                                    onClick = viewModel::confirmGuidePlacement,
                                    enabled = guide.confirmed,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                SecondaryKey(
                                    text = "进入下一步菜单",
                                    onClick = viewModel::enterGuideMenu,
                                    enabled = false,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        if (guide.commandOutcome.isNotEmpty()) {
                            GuideAlertLine(
                                message = guide.commandOutcome,
                                isError = guide.commandOutcome.contains("拒绝")
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(p.surface)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        GuideLaunchTtlHeader(guide = guide)

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "下一步 · 独立启动操作",
                                color = p.ink,
                                style = Mc02TextStyles.titleModule.copy(
                                    fontSize = 21.sp,
                                    lineHeight = 27.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Text(
                                text = "进入菜单不等于上电。长按 1.2 秒触发，固件将再次执行 0x17 检查。",
                                color = p.ink2,
                                style = Mc02TextStyles.bodyUi
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HoldToConfirmKey(
                                text = "起身运行 6 秒",
                                sublabel = "长按 1.2s · 固件最终检查后执行",
                                durationMs = 1200,
                                fillColor = p.amber,
                                fillInkColor = Color.Black,
                                enabled = guide.allVerified,
                                onConfirm = { viewModel.startTetheredTimedRun(6000) },
                                modifier = Modifier.fillMaxWidth()
                            )

                            HoldToConfirmKey(
                                text = "遥控解锁",
                                sublabel = "长按 1.2s · 独立操作",
                                durationMs = 1200,
                                fillColor = p.knockout,
                                fillInkColor = p.onKnockout,
                                enabled = guide.allVerified,
                                onConfirm = { viewModel.setArmTeleop(true) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (guide.commandOutcome.isNotEmpty()) {
                            GuideAlertLine(
                                message = guide.commandOutcome,
                                isError = guide.commandOutcome.contains("拒绝")
                            )
                        }

                        Text(
                            text = "站稳需固件持续验证倾角、策略名义角和低速。",
                            color = p.ink3,
                            style = Mc02TextStyles.bodyUi
                        )
                    }
                }
            }

            GuideBottomSafetyBar(
                onCancel = viewModel::closeStandupGuide,
                onDisarm = { viewModel.setArmTeleop(false) },
                onEmergencyStop = viewModel::triggerEmergencyStop
            )
        }
    }

    if (showOptionsSheet) {
        GuideOptionsSheet(
            animation = animation,
            stageMode = stageMode,
            clip = clip,
            camAz = camAz,
            camEl = camEl,
            camZoom = camZoom,
            playing = playing,
            looping = looping,
            playbackSpeed = playbackSpeed,
            onSelectClip = { nextClip ->
                playing = false
                stageMode = GuideStageMode.ANIMATION
                clip = nextClip
                timeMs = 0f
                showOptionsSheet = false
            },
            onCamChange = { az, el, zoom ->
                camAz = az
                camEl = el
                camZoom = zoom
            },
            onResetCamera = {
                camAz = 90f
                camEl = 8f
                camZoom = if (stageMode == GuideStageMode.LIVE_ALIGN) 0.98f else 0.96f
            },
            onReplay = {
                playing = false
                timeMs = 0f
                showOptionsSheet = false
            },
            onToggleSpeed = {
                playbackSpeed = if (playbackSpeed < 0.75f) 1.0f else 0.5f
            },
            onLoopingChange = { looping = it },
            onOpenDetail = {
                showOptionsSheet = false
                showDetailSheet = true
            },
            onDismiss = { showOptionsSheet = false }
        )
    }

    if (showDetailSheet) {
        GuideDetailSheet(
            state = state,
            guide = guide,
            liveValid = liveValid,
            onShow3dGhost = {
                showDetailSheet = false
                playing = false
                stageMode = GuideStageMode.LIVE_ALIGN
                camAz = 90f
                camEl = 8f
                camZoom = 0.98f
                viewStep = 0
            },
            onDismiss = { showDetailSheet = false }
        )
    }
}
