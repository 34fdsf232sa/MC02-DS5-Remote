package com.mc02.balance.ui.components

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.GuideAnimation
import com.mc02.balance.kinematics.GuideClipMeta
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.ui.canvas.CadViewport
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.GuideStage
import com.mc02.balance.viewmodel.StandupGuideChecks
import com.mc02.balance.viewmodel.StandupGuideState
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class GuideStageMode {
    ANIMATION,
    LIVE_ALIGN
}

private const val GUIDE_PREFLIGHT_TTL_MS = 500L
private const val GUIDE_HIP_TOL_RAD = 0.08f
private const val GUIDE_HIP_GAUGE_MAX_RAD = 0.60f

private val FALLBACK_CLIP_METAS = listOf(
    GuideClipMeta(id = "calibrate", label = "垂直标定", badge = "CAL", durationMs = 0f),
    GuideClipMeta(id = "manual", label = "手动摆放", badge = "MAN", durationMs = 0f),
    GuideClipMeta(id = "stand", label = "仿真起身", badge = "SIM", durationMs = 0f),
    GuideClipMeta(id = "stand_p5", label = "P5 交接", badge = "P5", durationMs = 0f)
)

/**
 * Fixed top instrument header for the standup guide dialog:
 * P2 cobalt pixel badge + exact dialog title + live link status + 0x17 V1 badge + 3-step progress bar.
 */
@Composable
internal fun GuideHeaderBar(
    stage: GuideStage,
    linkKind: LinkKind,
    linkHz: Int,
    linkStale: Boolean,
    allVerified: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val currentStep = when (stage) {
        GuideStage.MENU -> 2
        GuideStage.VERIFY -> 1
        else -> 0
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = Mc02Dimens.ContentInset, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 0px cobalt P2 badge
            Box(
                modifier = Modifier
                    .size(width = 34.dp, height = 28.dp)
                    .background(p.cobalt),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "P2",
                    color = Color.White,
                    style = Mc02TextStyles.metricValue.copy(fontSize = 14.sp, letterSpacing = 0.5.sp),
                    maxLines = 1,
                    softWrap = false
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "起身准备 · P2 Headless 0 N",
                    color = p.ink,
                    style = Mc02TextStyles.titlePanel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "HEADLESS 0N // INTERLOCK // 0x17 V1",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                LinkStatusBlock(kind = linkKind, hz = linkHz, stale = linkStale)
                StatusBlock(
                    text = "0x17 V1",
                    fillColor = if (allVerified) p.mint else p.surfaceRaised,
                    textColor = if (allVerified) Color.Black else p.ink2,
                    borderColor = if (allVerified) p.mint else p.matrixStrong
                )
            }
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // 3-step rectangular progress strip
        val steps = listOf(
            "01" to "摆腿示意",
            "02" to "实车预检",
            "03" to "独立启动"
        )
        val hairlinePx = with(LocalDensity.current) { hairline.toPx() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .exposedMatrix(cols = 3, rows = 1, lineColor = p.matrixLine, strokePx = hairlinePx)
        ) {
            steps.forEachIndexed { idx, (code, label) ->
                val isCurrent = idx == currentStep
                val isDone = idx < currentStep || (idx == 1 && allVerified)
                val barColor = if (isCurrent) p.lime else Color.Transparent
                val bg = if (isCurrent) p.surfaceRaised else p.surface
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(bg)
                        .drawBehind {
                            if (barColor != Color.Transparent) {
                                drawRect(
                                    color = barColor,
                                    topLeft = Offset.Zero,
                                    size = Size(size.width, Mc02Dimens.ActiveBar.toPx())
                                )
                            }
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                when {
                                    isDone -> p.mint
                                    isCurrent -> p.cobalt
                                    else -> p.matrixStrong
                                }
                            )
                    )
                    Text(
                        text = code,
                        color = if (isCurrent) p.ink else p.ink3,
                        style = Mc02TextStyles.metricCompact.copy(fontSize = 10.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = label,
                        color = if (isCurrent) p.ink else p.ink2,
                        style = Mc02TextStyles.labelUi.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        HorizontalDivider(thickness = hairline, color = p.matrixStrong)
    }
}

/**
 * Panel 01 unified 3D stage hosting the single CadViewport GLSurfaceView for both offline
 * animation playback and live target-ghost alignment.
 */
@Composable
internal fun GuideAnimationStage(
    state: BalanceUiState,
    liveValid: Boolean,
    animation: GuideAnimation?,
    stageMode: GuideStageMode,
    onStageModeChange: (GuideStageMode) -> Unit,
    clip: String,
    onClipChange: (String) -> Unit,
    timeMs: Float,
    onTimeChange: (Float) -> Unit,
    playing: Boolean,
    onPlayingChange: (Boolean) -> Unit,
    looping: Boolean,
    onLoopingChange: (Boolean) -> Unit,
    playbackSpeed: Float,
    onPlaybackSpeedChange: (Float) -> Unit,
    camAz: Float,
    camEl: Float,
    camZoom: Float,
    onCamChange: (Float, Float, Float) -> Unit,
    onResetCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val daylight = !p.isDark
    val clips = remember(animation) { animation?.availableClips ?: FALLBACK_CLIP_METAS }
    val durationMs = remember(animation, clip) {
        animation?.let { runCatching { it.duration(clip) }.getOrDefault(0f) } ?: 0f
    }
    val safeTimeMs = timeMs.coerceIn(0f, durationMs.coerceAtLeast(0f))
    val activePhase = remember(animation, clip, safeTimeMs) {
        animation?.let { runCatching { it.phaseAt(clip, safeTimeMs) }.getOrNull() }
    }
    val phases = remember(animation, clip) {
        animation?.let { runCatching { it.phases(clip) }.getOrDefault(emptyList()) } ?: emptyList()
    }
    val targetRow = remember(animation) {
        animation?.let { runCatching { it.targetReferenceRow() }.getOrNull() }
    }
    val withinTolerance = liveValid && state.telemetry.qHipRad.size == 4 &&
        (0..3).all { i ->
            state.telemetry.qHipRad[i].isFinite() &&
                abs(state.telemetry.qHipRad[i] - StandupGuideChecks.referenceHips[i]) <= GUIDE_HIP_TOL_RAD
        }

    val latestAz by rememberUpdatedState(camAz)
    val latestEl by rememberUpdatedState(camEl)
    val latestZoom by rememberUpdatedState(camZoom)
    val latestOnCam by rememberUpdatedState(onCamChange)

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var viewportRef by remember { mutableStateOf<CadViewport?>(null) }
    DisposableEffect(lifecycle, viewportRef) {
        val vp = viewportRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> vp?.onResume()
                Lifecycle.Event.ON_PAUSE -> vp?.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            vp?.onPause()
        }
    }

    Panel(
        index = 1,
        title = "3D 摆放与起立动画",
        tag = if (stageMode == GuideStageMode.ANIMATION) "VISUAL ONLY // 3D" else "LIVE + GHOST // 3D",
        subtitle = "可靠支撑车身并保持失能。将两侧轮心相对机身向车头移动约 15 cm，机身可适当抬高。车头上仰时，以机身模型参考摆腿。",
        modifier = modifier
    ) {
        // Primary stage mode switcher (single GLSurfaceView shared between modes)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SegmentedKeyChip(
                label = "动画示意",
                selected = stageMode == GuideStageMode.ANIMATION,
                onClick = { onStageModeChange(GuideStageMode.ANIMATION) },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "实车对齐",
                selected = stageMode == GuideStageMode.LIVE_ALIGN,
                onClick = {
                    onPlayingChange(false)
                    onStageModeChange(GuideStageMode.LIVE_ALIGN)
                },
                modifier = Modifier.weight(1f)
            )
        }

        // 4-clip selector strip (always visible so preflight tests & operators see exact clip buttons)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            clips.forEach { meta ->
                GuideClipChip(
                    meta = meta,
                    selected = stageMode == GuideStageMode.ANIMATION && clip == meta.id,
                    onClick = {
                        onPlayingChange(false)
                        onStageModeChange(GuideStageMode.ANIMATION)
                        onClipChange(meta.id)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Bounded 240.dp InstrumentViewport wrapping the SINGLE CadViewport GLSurfaceView
        InstrumentViewport(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clipToBounds()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var curAz = latestAz
                        var curEl = latestEl
                        var curZoom = latestZoom
                        var wasPinching = false

                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.isConsumed }) break
                            val pointerCount = event.changes.count { it.pressed }
                            if (pointerCount >= 2) {
                                wasPinching = true
                                val zoomFactor = event.calculateZoom()
                                if (abs(zoomFactor - 1f) > 0.002f) {
                                    curZoom = (curZoom * zoomFactor).coerceIn(0.65f, 1.85f)
                                    latestOnCam(curAz, curEl, curZoom)
                                }
                            } else if (!wasPinching) {
                                val pan = event.calculatePan()
                                if (pan != Offset.Zero) {
                                    curAz = (curAz + pan.x * 0.40f) % 360f
                                    curEl = (curEl + pan.y * 0.30f).coerceIn(-60f, 75f)
                                    latestOnCam(curAz, curEl, curZoom)
                                }
                            }
                            event.changes.forEach {
                                if (it.position != it.previousPosition) it.consume()
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            borderColor = when {
                stageMode == GuideStageMode.LIVE_ALIGN && liveValid && withinTolerance -> p.mint
                stageMode == GuideStageMode.LIVE_ALIGN && liveValid -> p.amber
                else -> p.matrixLine
            },
            showGrid = true
        ) {
            AndroidView(
                factory = { ctx ->
                    CadViewport(ctx).also { viewportRef = it }
                },
                modifier = Modifier.fillMaxSize(),
                update = { vp ->
                    when (stageMode) {
                        GuideStageMode.ANIMATION -> {
                            val row = animation?.let { runCatching { it.sample(clip, safeTimeMs) }.getOrNull() }
                            if (row != null) {
                                vp.submitPreview(
                                    row = row,
                                    az = camAz,
                                    el = camEl,
                                    zoom = camZoom,
                                    showGround = true,
                                    showPlumb = clip == "calibrate",
                                    showTargetZone = clip == "manual",
                                    daylight = daylight
                                )
                            }
                        }
                        GuideStageMode.LIVE_ALIGN -> {
                            vp.submitLiveWithTarget(
                                t = state.telemetry.copy(dqWheelRadS = FloatArray(2)),
                                l = state.leftLegPose,
                                r = state.rightLegPose,
                                targetRow = if (liveValid) targetRow else null,
                                ms = 0L,
                                az = camAz,
                                el = camEl,
                                zoom = camZoom,
                                chassisOnly = true,
                                withinTolerance = withinTolerance,
                                daylight = daylight
                            )
                        }
                    }
                },
                onRelease = { vp ->
                    vp.onPause()
                    if (viewportRef === vp) viewportRef = null
                }
            )

            // Fallback overlay if animation JSON failed to load in ANIMATION mode
            if (stageMode == GuideStageMode.ANIMATION && animation == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(p.surface.copy(alpha = 0.94f))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusBlock(text = "ASSET MISS", fillColor = p.amber, textColor = Color.Black)
                        Text(
                            text = "动画资源不可用，按文字与实车反馈检查",
                            color = p.ink,
                            style = Mc02TextStyles.bodyUi,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Waiting overlay when operator switches to LIVE_ALIGN while offline/stale
            if (stageMode == GuideStageMode.LIVE_ALIGN && !liveValid) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(p.surface.copy(alpha = 0.92f))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PixelSpinner(
                            active = true,
                            size = 18.dp,
                            color = p.amber,
                            trackColor = p.matrixLine
                        )
                        StatusBlock(text = "WAIT FEED", fillColor = p.amber, textColor = Color.Black)
                        Text(
                            text = "等待实车新鲜四髋反馈，姿态未验证",
                            color = p.ink,
                            style = Mc02TextStyles.bodyUi,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Top-left knockout HUD badge
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (stageMode == GuideStageMode.ANIMATION) {
                    StatusBlock(
                        text = activePhase?.label ?: when (clip) {
                            "calibrate" -> "垂直标定"
                            "manual" -> "手动摆放"
                            "stand_p5" -> "P5 交接"
                            else -> "仿真起身"
                        },
                        fillColor = p.cobalt,
                        textColor = Color.White,
                        showDot = playing
                    )
                } else {
                    StatusBlock(
                        text = "LIVE + GHOST",
                        fillColor = if (liveValid) p.cobalt else p.surfaceRaised,
                        textColor = if (liveValid) Color.White else p.ink3,
                        borderColor = if (liveValid) null else p.matrixStrong,
                        showDot = liveValid
                    )
                }
            }

            // Top-right concise geometric aid / tolerance cue
            val rightCue = when {
                stageMode == GuideStageMode.LIVE_ALIGN && liveValid && withinTolerance ->
                    Triple("TOL OK", p.mint, Color.Black)
                stageMode == GuideStageMode.LIVE_ALIGN && liveValid ->
                    Triple("OFFSET", p.amber, Color.Black)
                stageMode == GuideStageMode.ANIMATION && clip == "calibrate" ->
                    Triple("PLUMB", p.amber, Color.Black)
                stageMode == GuideStageMode.ANIMATION && clip == "manual" ->
                    Triple("TARGET", p.mint, Color.Black)
                else -> null
            }
            if (rightCue != null) {
                StatusBlock(
                    text = rightCue.first,
                    fillColor = rightCue.second,
                    textColor = rightCue.third,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                )
            }

            // Bottom-left knockout source tag
            Text(
                text = if (stageMode == GuideStageMode.ANIMATION) {
                    "VISUAL ONLY · 离线示意"
                } else {
                    "LIVE + TARGET GHOST"
                },
                color = p.ink2,
                style = Mc02TextStyles.microLabel,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .background(p.surface)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )

            // Bottom-right knockout tabular timecode / camera angle
            Text(
                text = if (stageMode == GuideStageMode.ANIMATION) {
                    String.format(Locale.ROOT, "%05.2f / %05.2fs", safeTimeMs / 1000f, durationMs / 1000f)
                } else {
                    String.format(Locale.ROOT, "AZ %+04.0f° EL %+03.0f°", camAz, camEl)
                },
                color = p.ink,
                style = Mc02TextStyles.metricCompact.copy(fontSize = 11.sp),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .background(p.surface)
                    .border(1.dp, p.matrixLine)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        // Camera preset bar outside the viewport
        val isSide = abs(camAz - 90f) < 2f && abs(camEl) < 2f
        val isIso = abs(camAz - (-58f)) < 2f && abs(camEl - 15f) < 2f
        val isFront = abs(camAz) < 2f && abs(camEl) < 2f
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SegmentedKeyChip(
                label = "侧视",
                selected = isSide,
                onClick = { onCamChange(90f, 0f, camZoom) },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "ISO",
                selected = isIso,
                onClick = { onCamChange(-58f, 15f, camZoom) },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "正视",
                selected = isFront,
                onClick = { onCamChange(0f, 0f, camZoom) },
                modifier = Modifier.weight(1f)
            )
            SegmentedKeyChip(
                label = "复位",
                selected = false,
                onClick = onResetCamera,
                modifier = Modifier.weight(1f)
            )
        }

        if (stageMode == GuideStageMode.ANIMATION && animation != null && durationMs > 0f) {
            // Active phase detail strip (never overlaid over the 3D robot)
            if (activePhase != null && activePhase.detail.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.surfaceRaised)
                        .border(1.dp, p.matrixLine)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 16.dp)
                            .background(p.lime)
                    )
                    Text(
                        text = activePhase.detail,
                        color = p.ink2,
                        style = Mc02TextStyles.bodyUi,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Hairline timeline scrubber + phase notches + scale tick labels
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (phases.isNotEmpty()) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .padding(horizontal = FaderCapHalfWidth)
                    ) {
                        val safeDur = durationMs.coerceAtLeast(1f)
                        phases.forEach { mark ->
                            val frac = (mark.timeMs / safeDur).coerceIn(0f, 1f)
                            val x = size.width * frac
                            val isActiveMark = activePhase == mark
                            drawRect(
                                color = if (isActiveMark) p.cobaltInk else p.matrixStrong,
                                topLeft = Offset((x - 1.dp.toPx()).coerceAtLeast(0f), 0f),
                                size = Size(2.dp.toPx(), size.height)
                            )
                        }
                    }
                }
                HairlineFader(
                    value = safeTimeMs,
                    onValueChange = {
                        onPlayingChange(false)
                        onTimeChange(it.coerceIn(0f, durationMs))
                    },
                    valueRange = 0f..durationMs,
                    majorDivisions = 4,
                    contentDescription = "动画时间轴"
                )
                val tickLabels = remember(durationMs) {
                    val durSec = durationMs / 1000f
                    List(5) { idx ->
                        String.format(Locale.ROOT, "%.2fs", durSec * (idx / 4f))
                    }
                }
                ScaleTickLabels(labels = tickLabels, edgeInset = FaderCapHalfWidth)
            }

            // Transport key row (all >= 48.dp height)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SecondaryKey(
                    text = if (playing) "暂停" else "播放",
                    onClick = {
                        if (!playing && safeTimeMs >= durationMs) onTimeChange(0f)
                        onPlayingChange(!playing)
                    },
                    accent = if (playing) p.cobaltInk else null,
                    modifier = Modifier.weight(1.15f)
                )
                SecondaryKey(
                    text = "重播",
                    onClick = {
                        onPlayingChange(false)
                        onTimeChange(0f)
                    },
                    modifier = Modifier.weight(0.95f)
                )
                SecondaryKey(
                    text = if (playbackSpeed < 0.75f) "0.5×" else "1.0×",
                    onClick = { onPlaybackSpeedChange(if (playbackSpeed < 0.75f) 1.0f else 0.5f) },
                    accent = if (playbackSpeed < 0.75f) p.amberInk else null,
                    modifier = Modifier.weight(0.85f)
                )
                ToggleKey(
                    text = "循环",
                    checked = looping,
                    onCheckedChange = onLoopingChange,
                    modifier = Modifier.weight(0.95f)
                )
            }
        }

        // 4-column exposed matrix for target reference hip angles
        val hairlinePx = with(LocalDensity.current) { Mc02Dimens.hairlineDp().toPx() }
        val ref = StandupGuideChecks.referenceHips
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceRaised)
                    .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true, strokePx = hairlinePx)
            ) {
                val labels = arrayOf("LF 目标", "LR 目标", "RF 目标", "RR 目标")
                for (i in 0..3) {
                    MatrixCell(
                        label = labels[i],
                        value = String.format(Locale.ROOT, "%+.3f", ref[i]),
                        unit = "rad",
                        valueColor = p.ink,
                        valueStyle = Mc02TextStyles.metricCompact.copy(fontSize = 12.5.sp),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Text(
                text = "摆角=(前髋+后髋)/2−0.100（≤±0.12） · 折叠量=0.325−(前髋−后髋)/2（收腿 [0.45,0.86] / 近站立 [−0.08,0.10]） · 容差 ±0.08 rad",
                color = p.ink2,
                style = Mc02TextStyles.codeTag
            )
            Text(
                text = "示例独立回放。各段之间停止，现场流程由操作员确认。仿真展示不提供实车站稳结论。",
                color = p.ink3,
                style = Mc02TextStyles.bodyUi
            )
        }
    }
}

@Composable
private fun GuideClipChip(
    meta: GuideClipMeta,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val bg = if (selected) p.cobalt else p.surfaceRaised
    val border = if (selected) p.cobalt else p.matrixLine
    val fg = if (selected) Color.White else p.ink2
    val badgeFg = if (selected) Color.White.copy(alpha = 0.85f) else p.ink3

    Column(
        modifier = modifier
            .heightIn(min = Mc02Dimens.MinTouch)
            .background(bg)
            .border(1.dp, border)
            .drawBehind {
                if (selected) {
                    drawRect(
                        color = p.lime,
                        topLeft = Offset.Zero,
                        size = Size(size.width, Mc02Dimens.ActiveBar.toPx())
                    )
                }
            }
            .clickable(role = Role.Button) {
                Mc02Haptics.toggle(context, view, haptics)
                onClick()
            }
            .padding(top = Mc02Dimens.ActiveBar + 2.dp, bottom = 5.dp, start = 4.dp, end = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = meta.badge,
            color = badgeFg,
            style = Mc02TextStyles.microLabel.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = meta.label,
            color = fg,
            style = Mc02TextStyles.labelUi.copy(fontSize = 11.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Pure Compose 2D dual sagittal alignment overlay comparing live closed-chain wheel-leg pose
 * (solid) against the P2 target reference pose (dashed amber), with wheel-center shift arrows.
 * Zero GLSurfaceView usage => 60fps scrolling with zero Z-order conflict.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DualSagittalOverlayCard(
    state: BalanceUiState,
    liveValid: Boolean,
    onShow3dGhost: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val ref = StandupGuideChecks.referenceHips
    val leftRef = remember { WheelLegKinematics.solveLeft(ref[0], ref[1]) }
    val rightRef = remember { WheelLegKinematics.solveRight(ref[2], ref[3]) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Side-by-side L / R 2D sagittal viewports
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SagittalCompareViewport(
                sideCode = "L",
                title = "左腿矢状对齐",
                refPose = leftRef,
                livePose = if (liveValid) state.leftLegPose else null,
                liveAccent = p.cad5,
                modifier = Modifier.weight(1f)
            )
            SagittalCompareViewport(
                sideCode = "R",
                title = "右腿矢状对齐",
                refPose = rightRef,
                livePose = if (liveValid) state.rightLegPose else null,
                liveAccent = p.cad2,
                modifier = Modifier.weight(1f)
            )
        }

        // Concise monochrome-safe legend + shortcut to top 3D stage
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LegendSwatch(label = "虚线 参考目标", color = p.amberInk, dashed = true)
            LegendSwatch(label = "实线 实车反馈", color = p.cad2, dashed = false)
            LegendSwatch(label = "箭头 轮心前移", color = p.ink, dashed = false)
        }

        SecondaryKey(
            text = "在顶部 3D 舞台查看虚影对齐",
            onClick = onShow3dGhost,
            accent = p.cobaltInk,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun LegendSwatch(label: String, color: Color, dashed: Boolean) {
    val p = Mc02Theme.palette
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(modifier = Modifier.size(width = 16.dp, height = 6.dp)) {
            drawLine(
                color = color,
                start = Offset(0f, size.height * 0.5f),
                end = Offset(size.width, size.height * 0.5f),
                strokeWidth = 2.dp.toPx(),
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4f, 3f)) else null
            )
        }
        Text(
            text = label,
            color = p.ink2,
            style = Mc02TextStyles.microLabel.copy(letterSpacing = 0.2.sp),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SagittalCompareViewport(
    sideCode: String,
    title: String,
    refPose: ClosedChainLegPose,
    livePose: ClosedChainLegPose?,
    liveAccent: Color,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f)) }
    val fineDash = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f)) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusBlock(text = sideCode, fillColor = p.cobalt, textColor = Color.White)
            Text(
                text = title,
                color = p.ink,
                style = Mc02TextStyles.labelUi,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (livePose != null) {
                val dxMm = ((refPose.wheelAxleW.fwdM - livePose.wheelAxleW.fwdM) * 1000f).roundToInt()
                Text(
                    text = String.format(Locale.ROOT, "Δx %+dmm", dxMm),
                    color = if (abs(dxMm) <= 25) p.mintInk else p.amberInk,
                    style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        InstrumentViewport(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.06f)
                .clipToBounds(),
            borderColor = if (livePose != null) p.matrixLine else p.amber,
            showGrid = true
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val u = 1.dp.toPx()
                val scale = size.width * 1.48f
                val ox = size.width * 0.50f
                val oy = size.height * 0.28f

                fun pt(fwd: Float, up: Float) = Offset(ox + fwd * scale, oy - up * scale)

                val hipO = pt(0f, 0f)
                val wheelR = WheelLegKinematics.WHEEL_RADIUS_M * scale

                // Ground datum below lower of live/ref wheels
                val refW = pt(refPose.wheelAxleW.fwdM, refPose.wheelAxleW.upM)
                val liveW = livePose?.let { pt(it.wheelAxleW.fwdM, it.wheelAxleW.upM) }
                val groundY = (maxOf(refW.y, liveW?.y ?: refW.y) + wheelR).coerceAtMost(size.height - 6f * u)

                drawLine(p.matrixStrong, Offset(6f * u, groundY), Offset(size.width - 6f * u, groundY), 1.2f * u)
                // Plumb line through hip O
                drawLine(p.ink3.copy(alpha = 0.65f), hipO, Offset(hipO.x, groundY), u, pathEffect = fineDash)

                // Chassis reference bar with +X forward square
                val barHalf = 0.13f * scale
                drawLine(p.ink.copy(alpha = 0.8f), Offset(hipO.x - barHalf, hipO.y), Offset(hipO.x + barHalf, hipO.y), 3f * u, StrokeCap.Square)
                drawRect(p.danger, Offset(hipO.x + barHalf - 2.5f * u, hipO.y - 2.5f * u), Size(5f * u, 5f * u))

                // 1) Reference target ghost (dashed amber, hollow tire)
                drawLegSkeleton(refPose, ox, oy, scale, wheelR, p.amberInk, 1.8f * u, dash, filled = false)

                // 2) Live closed-chain pose (solid accent, thick lines)
                if (livePose != null) {
                    drawLegSkeleton(livePose, ox, oy, scale, wheelR, liveAccent, 2.8f * u, null, filled = true)

                    // 3) Wheel-center adjustment arrow liveW -> refW
                    if (liveW != null) {
                        val deltaVec = refW - liveW
                        val len = kotlin.math.hypot(deltaVec.x.toDouble(), deltaVec.y.toDouble()).toFloat()
                        if (len > 4f * u) {
                            drawLine(p.ink, liveW, refW, 2f * u, StrokeCap.Square)
                            val ux = deltaVec.x / len
                            val uy = deltaVec.y / len
                            val head = 6f * u
                            val wing = 3.5f * u
                            val arrow = Path().apply {
                                moveTo(refW.x, refW.y)
                                lineTo(refW.x - ux * head - uy * wing, refW.y - uy * head + ux * wing)
                                lineTo(refW.x - ux * head + uy * wing, refW.y - uy * head - ux * wing)
                                close()
                            }
                            drawPath(arrow, p.ink)
                        }
                    }
                }

                // Coaxial hip pin square
                val hSq = 6f * u
                drawRect(p.surface, Offset(hipO.x - hSq * 0.5f, hipO.y - hSq * 0.5f), Size(hSq, hSq))
                drawRect(p.ink, Offset(hipO.x - hSq * 0.5f, hipO.y - hSq * 0.5f), Size(hSq, hSq), style = Stroke(1.5f * u))
            }

            if (livePose == null) {
                StatusBlock(
                    text = "REF ONLY",
                    fillColor = p.amber,
                    textColor = Color.Black,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLegSkeleton(
    pose: ClosedChainLegPose,
    ox: Float,
    oy: Float,
    scale: Float,
    wheelR: Float,
    color: Color,
    strokeW: Float,
    effect: PathEffect?,
    filled: Boolean
) {
    fun pt(v: com.mc02.balance.kinematics.Vec2M) = Offset(ox + v.fwdM * scale, oy - v.upM * scale)
    val pO = pt(pose.hipO)
    val pA = pt(pose.frontPinA)
    val pC = pt(pose.rockerPinC)
    val pE = pt(pose.thighPinE)
    val pK = pt(pose.kneeBearingK)
    val pF = pt(pose.rockerTiePinF)
    val pQ = pt(pose.shinTiePinQ)
    val pW = pt(pose.wheelAxleW)

    val thinW = (strokeW * 0.65f).coerceAtLeast(1f)
    drawLine(color, pO, pA, strokeW, StrokeCap.Square, effect)
    drawLine(color, pA, pC, thinW, StrokeCap.Square, effect)
    drawLine(color, pC, pE, thinW, StrokeCap.Square, effect)
    drawLine(color, pE, pF, thinW, StrokeCap.Square, effect)
    drawLine(color, pF, pQ, thinW, StrokeCap.Square, effect)
    drawLine(color, pO, pK, strokeW, StrokeCap.Square, effect)
    drawLine(color, pK, pW, strokeW, StrokeCap.Square, effect)

    if (filled) {
        drawCircle(color.copy(alpha = 0.14f), radius = wheelR, center = pW)
        drawCircle(color, radius = wheelR, center = pW, style = Stroke(width = strokeW * 0.8f))
        val hub = 5f
        drawRect(color, Offset(pW.x - hub, pW.y - hub), Size(hub * 2f, hub * 2f))
    } else {
        drawCircle(color, radius = wheelR, center = pW, style = Stroke(width = strokeW * 0.8f, pathEffect = effect))
        drawLine(color, Offset(pW.x - 5f, pW.y), Offset(pW.x + 5f, pW.y), thinW)
        drawLine(color, Offset(pW.x, pW.y - 5f), Offset(pW.x, pW.y + 5f), thinW)
    }
}

/**
 * Live 4-hip adjustment vector matrices, BidirectionalGauges with ±0.08 rad mint band,
 * and derived swing / fold / up_z readout — or structured wait well when offline.
 */
@Composable
internal fun LiveHipAdjustmentPanel(
    state: BalanceUiState,
    liveValid: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairlinePx = with(LocalDensity.current) { Mc02Dimens.hairlineDp().toPx() }

    if (!liveValid) {
        InstrumentViewport(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp),
            borderColor = p.amber,
            fiducialColor = p.amber,
            showGrid = true
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PixelSpinner(
                    active = true,
                    size = 20.dp,
                    color = p.amber,
                    trackColor = p.matrixLine
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusBlock(text = "WAIT", fillColor = p.amber, textColor = Color.Black)
                        Text(
                            text = "实车反馈未就绪",
                            color = p.ink,
                            style = Mc02TextStyles.titlePanel
                        )
                    }
                    Text(
                        text = "等待实车新鲜四髋反馈，姿态未验证",
                        color = p.amberInk,
                        style = Mc02TextStyles.bodyUi
                    )
                    Text(
                        text = "需要实时 Wi-Fi / BLE 链路、attitudeValid、IMU 与四髋同时在线。",
                        color = p.ink3,
                        style = Mc02TextStyles.codeTag
                    )
                }
            }
        }
        return
    }

    val q = state.telemetry.qHipRad
    val ref = StandupGuideChecks.referenceHips
    val deltas = FloatArray(4) { i -> ref[i] - q[i] }
    val swingL = (q[0] + q[1]) / 2f - 0.100f
    val swingR = (q[2] + q[3]) / 2f - 0.100f
    val foldL = 0.325f - (q[0] - q[1]) / 2f
    val foldR = 0.325f - (q[2] - q[3]) / 2f
    val upZ = state.telemetry.upInBody.getOrElse(2) { Float.NaN }
    val swingOk = abs(swingL) <= 0.12f && abs(swingR) <= 0.12f
    val foldOk = (foldL in 0.45f..0.86f && foldR in 0.45f..0.86f) ||
        (foldL in -0.08f..0.10f && foldR in -0.08f..0.10f)
    val upZOk = upZ.isFinite() && upZ >= 0.94f

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Left & Right leg adjustment matrices
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LegVectorMatrix(
                title = "左腿",
                frontLabel = "LF 当前",
                rearLabel = "LR 当前",
                qFront = q[0],
                qRear = q[1],
                dFront = deltas[0],
                dRear = deltas[1],
                hairlinePx = hairlinePx,
                modifier = Modifier.weight(1f)
            )
            LegVectorMatrix(
                title = "右腿",
                frontLabel = "RF 当前",
                rearLabel = "RR 当前",
                qFront = q[2],
                qRear = q[3],
                dFront = deltas[2],
                dRear = deltas[3],
                hairlinePx = hairlinePx,
                modifier = Modifier.weight(1f)
            )
        }

        // 4 BidirectionalGauges with ±0.08 rad mint tolerance band
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "调整向量（左 ← 减小 · 容差 ±0.08 · 增加 → 右）",
                    color = p.ink2,
                    style = Mc02TextStyles.microLabel
                )
            }
            val jointNames = arrayOf("LF 前髋", "LR 后髋", "RF 前髋", "RR 后髋")
            for (i in 0..3) {
                val d = deltas[i]
                val ok = abs(d) <= GUIDE_HIP_TOL_RAD
                val dirText = when {
                    ok -> "已达标"
                    d >= 0f -> String.format(Locale.ROOT, "增加 %.3f", abs(d))
                    else -> String.format(Locale.ROOT, "减小 %.3f", abs(d))
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = jointNames[i],
                            color = p.ink,
                            style = Mc02TextStyles.labelUi,
                            modifier = Modifier.width(60.dp)
                        )
                        Text(
                            text = String.format(Locale.ROOT, "当前 %+.3f rad", q[i]),
                            color = p.ink2,
                            style = Mc02TextStyles.codeTag,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = dirText,
                            color = if (ok) p.mintInk else p.amberInk,
                            style = Mc02TextStyles.metricCompact,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    BidirectionalGauge(
                        value = d,
                        maxAbs = GUIDE_HIP_GAUGE_MAX_RAD,
                        toleranceBandAbs = GUIDE_HIP_TOL_RAD
                    )
                }
            }
        }

        // Derived geometry summary matrix: swing L/R, fold L/R, up_z
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true, strokePx = hairlinePx)
        ) {
            MatrixCell(
                label = "左摆角",
                value = String.format(Locale.ROOT, "%+.3f", swingL),
                valueColor = if (abs(swingL) <= 0.12f) p.mintInk else p.amberInk,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "右摆角",
                value = String.format(Locale.ROOT, "%+.3f", swingR),
                valueColor = if (abs(swingR) <= 0.12f) p.mintInk else p.amberInk,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "折叠 L/R",
                value = String.format(Locale.ROOT, "%.2f/%.2f", foldL, foldR),
                valueColor = if (foldOk) p.mintInk else p.amberInk,
                valueStyle = Mc02TextStyles.metricCompact.copy(fontSize = 11.sp),
                modifier = Modifier.weight(1f)
            )
            MatrixCell(
                label = "UP_Z",
                value = if (upZ.isFinite()) String.format(Locale.ROOT, "%.3f", upZ) else "--",
                valueColor = if (upZOk) p.mintInk else p.danger,
                valueStyle = Mc02TextStyles.metricCompact,
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = if (swingOk && foldOk && upZOk) {
                "几何窗口满足，仍需现场确认并完成 0x17 固件预检。调整方向使用模型关节角。"
            } else {
                "调整方向使用模型关节角，手动缓慢移动轮心并观察反馈。"
            },
            color = p.ink2,
            style = Mc02TextStyles.bodyUi
        )
    }
}

@Composable
private fun LegVectorMatrix(
    title: String,
    frontLabel: String,
    rearLabel: String,
    qFront: Float,
    qRear: Float,
    dFront: Float,
    dRear: Float,
    hairlinePx: Float,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, color = p.ink, style = Mc02TextStyles.labelUi, maxLines = 1)
            Text(text = "rad", color = p.ink3, style = Mc02TextStyles.microLabel, maxLines = 1)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .exposedMatrix(cols = 2, rows = 2, lineColor = p.matrixLine, drawOuterBorder = true, strokePx = hairlinePx)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = frontLabel,
                    value = String.format(Locale.ROOT, "%+.3f", qFront),
                    valueColor = p.ink,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = rearLabel,
                    value = String.format(Locale.ROOT, "%+.3f", qRear),
                    valueColor = p.ink,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MatrixCell(
                    label = if (dFront >= 0f) "前增" else "前减",
                    value = String.format(Locale.ROOT, "%.3f", abs(dFront)),
                    valueColor = if (abs(dFront) <= GUIDE_HIP_TOL_RAD) p.mintInk else p.amberInk,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
                MatrixCell(
                    label = if (dRear >= 0f) "后增" else "后减",
                    value = String.format(Locale.ROOT, "%.3f", abs(dRear)),
                    valueColor = if (abs(dRear) <= GUIDE_HIP_TOL_RAD) p.mintInk else p.amberInk,
                    valueStyle = Mc02TextStyles.metricCompact,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Custom 0px safety confirmation row replacing Material 3 Checkbox.
 * Places the 24x24.dp square indicator on the left safe tap zone (x≈95px on 1080p full-bleed panels)
 * and makes the entire >=52.dp row tappable.
 */
@Composable
internal fun GuideSafetyCheckRow(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val borderColor = if (checked) p.mintInk else p.matrixStrong

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(p.surfaceRaised)
            .border(1.dp, if (checked) p.mintInk else p.matrixLine)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.ink),
                role = Role.Checkbox,
                onValueChange = {
                    Mc02Haptics.toggle(context, view, haptics)
                    onCheckedChange(it)
                }
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 24x24.dp sharp 0px square indicator (left safe zone at 14 + 10 = 24.dp .. 48.dp)
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(if (checked) p.mint else p.surface)
                .border(1.5.dp, borderColor),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Canvas(modifier = Modifier.size(14.dp)) {
                    val mark = Path().apply {
                        moveTo(size.width * 0.12f, size.height * 0.52f)
                        lineTo(size.width * 0.40f, size.height * 0.80f)
                        lineTo(size.width * 0.88f, size.height * 0.22f)
                    }
                    drawPath(
                        path = mark,
                        color = Color.Black,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
                    )
                }
            }
        }

        Text(
            text = text,
            color = p.ink,
            style = Mc02TextStyles.bodyUi,
            modifier = Modifier.weight(1f)
        )

        StatusBlock(
            text = if (checked) "OK" else "WAIT",
            fillColor = if (checked) p.mint else p.surface,
            textColor = if (checked) Color.Black else p.ink3,
            borderColor = if (checked) null else p.matrixStrong
        )
    }
}

/**
 * Preflight checklist summary header with PASS X/N count, CFG VER badge, and live
 * 0x17 500 ms TTL monotonic countdown bar.
 */
@Composable
internal fun PreflightSummaryStrip(
    guide: StandupGuideState,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val preflight = guide.preflight
    val passCount = guide.checks.count { it.passed == true }
    val totalCount = guide.checks.size
    var nowElapsedMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(preflight?.sentMs, preflight?.passed) {
        if (preflight?.passed == true) {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                nowElapsedMs = now
                if (now - preflight.sentMs >= GUIDE_PREFLIGHT_TTL_MS + 100L) break
                delay(33L)
            }
        } else {
            nowElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    val remainingMs = if (preflight?.passed == true) {
        (GUIDE_PREFLIGHT_TTL_MS - (nowElapsedMs - preflight.sentMs)).coerceIn(0L, GUIDE_PREFLIGHT_TTL_MS)
    } else {
        0L
    }
    val ttlExpired = (preflight?.passed == true && remainingMs <= 0L) ||
        (preflight == null && guide.notice.contains("过期"))
    val ttlFraction = remainingMs.toFloat() / GUIDE_PREFLIGHT_TTL_MS.toFloat()

    val statusTriple = when {
        preflight?.passed == true && !ttlExpired -> Triple(
            String.format(Locale.ROOT, "TTL %3dms", remainingMs),
            if (remainingMs >= 200L) p.mint else p.amber,
            false
        )
        ttlExpired -> Triple("EXPIRED", p.danger, true)
        preflight?.passed == false -> Triple("FAIL", p.danger, false)
        else -> Triple("WAIT", p.amber, false)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(1.dp, if (ttlExpired) p.danger else p.matrixLine)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatusBlock(
                text = if (totalCount > 0) "PASS $passCount / $totalCount" else "PASS --",
                fillColor = if (totalCount > 0 && passCount == totalCount) p.mint else p.knockout,
                textColor = if (totalCount > 0 && passCount == totalCount) Color.Black else p.onKnockout
            )
            StatusBlock(
                text = guide.preflightConfigVersion?.let { "CFG V$it" } ?: "CFG --",
                fillColor = p.surface,
                textColor = p.ink2,
                borderColor = p.matrixStrong
            )
            Spacer(modifier = Modifier.weight(1f))
            StatusBlock(
                text = statusTriple.first,
                fillColor = statusTriple.second,
                textColor = Color.Black,
                striped = statusTriple.third
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(p.surface)
                    .border(1.dp, p.matrixLine)
            ) {
                if (preflight?.passed == true && !ttlExpired && ttlFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(ttlFraction)
                            .background(if (remainingMs >= 200L) p.mint else p.amber)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("0x17 TTL", color = p.ink3, style = Mc02TextStyles.microLabel)
                Text("250ms", color = p.ink3, style = Mc02TextStyles.microLabel)
                Text("500ms", color = p.ink3, style = Mc02TextStyles.microLabel)
            }
        }
    }
}

/**
 * Fixed bottom safety action bar pinned outside the scroll container.
 */
@Composable
internal fun GuideBottomSafetyBar(
    onCancel: () -> Unit,
    onDisarm: () -> Unit,
    onEmergencyStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surface)
    ) {
        HorizontalDivider(thickness = hairline, color = p.matrixStrong)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Mc02Dimens.ContentInset, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SecondaryKey(
                text = "取消 / 返回",
                onClick = onCancel,
                minHeight = Mc02Dimens.PrimaryKey,
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "失能",
                onClick = onDisarm,
                accent = p.amberInk,
                minHeight = Mc02Dimens.PrimaryKey,
                modifier = Modifier.weight(1f)
            )
            DangerKey(
                text = "急停",
                onClick = onEmergencyStop,
                minHeight = Mc02Dimens.PrimaryKey,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(22.dp)
        )
    }
}

@Composable
internal fun GuideAlertWell(
    badge: String,
    message: String,
    fillColor: Color,
    striped: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surfaceRaised)
            .border(1.dp, fillColor)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusBlock(
            text = badge,
            fillColor = fillColor,
            textColor = Color.Black,
            striped = striped
        )
        Text(
            text = message,
            color = p.ink,
            style = Mc02TextStyles.bodyUi,
            modifier = Modifier.weight(1f)
        )
    }
}
