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
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.GuideAnimation
import com.mc02.balance.kinematics.GuideClipMeta
import com.mc02.balance.kinematics.GuidePhaseMark
import com.mc02.balance.kinematics.Vec2M
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.ui.canvas.CadViewport
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02ShapeTokens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.GuideStage
import com.mc02.balance.viewmodel.StandupGuideChecks
import com.mc02.balance.viewmodel.StandupGuideState
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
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
    GuideClipMeta(id = "manual", label = "蹲姿示意", badge = "POSE", durationMs = 0f),
    GuideClipMeta(id = "stand", label = "RL 起身示意", badge = "RL", durationMs = 0f),
    GuideClipMeta(id = "stand_p5", label = "P5 交接示意", badge = "P5", durationMs = 0f)
)

private fun clipDisplayLabel(clip: String): String = when (clip) {
    "calibrate" -> "垂直标定"
    "manual" -> "蹲姿示意"
    "stand_p5" -> "P5 交接示意"
    else -> "RL 起身示意"
}

/**
 * Minimal Swiss header bar: title + quiet link status + optional "选项" action,
 * paired with a clean 3-tab hairline step bar (01 摆腿 · 02 预检 · 03 启动).
 */
@Composable
internal fun GuideHeaderBar(
    profileTitle: String,
    viewStep: Int,
    onSelectStep: (Int) -> Unit,
    linkKind: LinkKind,
    linkHz: Int,
    linkStale: Boolean,
    step0Done: Boolean,
    step1Done: Boolean,
    showOptionsAction: Boolean,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val dotColor = when {
        linkKind == LinkKind.OFFLINE -> p.ink3
        linkStale -> p.amber
        linkKind == LinkKind.UDP -> p.mint
        linkKind == LinkKind.BLE -> p.magenta
        else -> p.amber
    }
    val linkText = when {
        linkKind == LinkKind.OFFLINE -> "离线"
        linkStale -> "中断"
        else -> "${linkHz}Hz"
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
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = profileTitle,
                color = p.ink,
                style = Mc02TextStyles.titleModule.copy(fontSize = 15.5.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(dotColor)
                )
                Text(
                    text = linkText,
                    color = p.ink2,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (showOptionsAction) {
                Text(
                    text = "选项",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onOpenOptions)
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                )
            }
        }

        val steps = listOf(
            "01" to "标定",
            "02" to "核验",
            "03" to "启动"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .padding(horizontal = 12.dp)
        ) {
            steps.forEachIndexed { idx, (code, label) ->
                val isCurrent = idx == viewStep
                val isDone = (idx == 0 && step0Done) || (idx == 1 && step1Done)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(role = Role.Tab) { onSelectStep(idx) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isDone && !isCurrent) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .background(p.mint)
                            )
                        }
                        Text(
                            text = code,
                            color = if (isCurrent) p.ink else p.ink3,
                            style = Mc02TextStyles.microLabel.copy(
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = label,
                            color = if (isCurrent) p.ink else p.ink2,
                            style = Mc02TextStyles.labelUi.copy(
                                fontSize = 12.5.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(2.5.dp)
                            .background(if (isCurrent) p.spot else Color.Transparent)
                    )
                }
            }
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)
    }
}

/**
 * Step 01 Hero 3D Stage: seamless CadViewport floating in quiet space,
 * whisper-quiet corner overlays, 1 concise instruction line, 1 slim play/scrub bar, and 1 primary CTA.
 */
@Composable
internal fun GuidePlacementHero(
    state: BalanceUiState,
    liveValid: Boolean,
    animation: GuideAnimation?,
    stageMode: GuideStageMode,
    onStageModeChange: (GuideStageMode) -> Unit,
    clip: String,
    activePhase: GuidePhaseMark?,
    safeTimeMs: Float,
    durationMs: Float,
    playing: Boolean,
    onPlayingChange: (Boolean) -> Unit,
    onTimeChange: (Float) -> Unit,
    camAz: Float,
    camEl: Float,
    camZoom: Float,
    onCamChange: (Float, Float, Float) -> Unit,
    onOpenOptions: () -> Unit,
    onOpenDetail: () -> Unit,
    onProceedToVerify: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val daylight = !p.isDark
    val canvasBg = if (daylight) p.bg else p.surface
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

    Column(modifier = modifier.fillMaxWidth()) {
        // Seamless full-bleed hero 3D viewport (no outer box, no corner fiducials, no grid)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(canvasBg)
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
                }
        ) {
            AndroidView(
                factory = { ctx -> CadViewport(ctx).also { viewportRef = it } },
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

            // Calm fallback overlays
            if (stageMode == GuideStageMode.ANIMATION && animation == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(canvasBg.copy(alpha = 0.94f))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "动画资源不可用，请参考实车反馈检查",
                        color = p.ink2,
                        style = Mc02TextStyles.bodyUi,
                        textAlign = TextAlign.Center
                    )
                }
            }
            if (stageMode == GuideStageMode.LIVE_ALIGN && !liveValid) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(canvasBg.copy(alpha = 0.96f))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PixelSpinner(
                            active = true,
                            size = 16.dp,
                            color = p.ink2,
                            trackColor = p.matrixLine
                        )
                        Text(
                            text = "等待实车新鲜四髋反馈",
                            color = p.ink2,
                            style = Mc02TextStyles.bodyUi,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Overlay 1 (Top-right): minimal 2-way toggle 示意 | 实车
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .background(p.surface.copy(alpha = 0.92f))
                    .border(hairline, p.matrixLine)
            ) {
                listOf(
                    GuideStageMode.ANIMATION to "示意",
                    GuideStageMode.LIVE_ALIGN to "实车"
                ).forEach { (mode, label) ->
                    val active = stageMode == mode
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .background(if (active) p.knockout else Color.Transparent)
                            .clickable(role = Role.Tab) { onStageModeChange(mode) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (active) p.onKnockout else p.ink2,
                            style = Mc02TextStyles.labelUi.copy(
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Overlay 2 (Bottom-left): quiet clickable clip name or live alignment cue
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 18.dp, vertical = 12.dp)
                    .clickable(role = Role.Button) {
                        if (stageMode == GuideStageMode.ANIMATION) onOpenOptions() else onOpenDetail()
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (stageMode == GuideStageMode.LIVE_ALIGN) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                when {
                                    !liveValid -> p.ink3
                                    withinTolerance -> p.mint
                                    else -> p.amber
                                }
                            )
                    )
                    Text(
                        text = when {
                            !liveValid -> "未就绪"
                            withinTolerance -> "已达标"
                            else -> "待调整"
                        },
                        color = p.ink,
                        style = Mc02TextStyles.labelUi.copy(fontSize = 12.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                } else {
                    Text(
                        text = "${clipDisplayLabel(clip)} ▾",
                        color = p.ink,
                        style = Mc02TextStyles.labelUi.copy(fontSize = 12.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Overlay 3 (Bottom-right): quiet tabular timecode or camera angle
            Text(
                text = if (stageMode == GuideStageMode.ANIMATION) {
                    String.format(Locale.ROOT, "%04.1f / %04.1fs", safeTimeMs / 1000f, durationMs / 1000f)
                } else {
                    String.format(Locale.ROOT, "%+03.0f°", camAz)
                },
                color = p.ink2,
                style = Mc02TextStyles.codeTag,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            )
        }

        HorizontalDivider(thickness = hairline, color = p.matrixLine)

        // Serene bottom control area (no scrolling, generous whitespace, 1 primary CTA)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1 concise instruction line (plain prose, no enclosing box)
            val instruction = if (stageMode == GuideStageMode.ANIMATION) {
                activePhase?.detail?.takeIf { it.isNotBlank() }
                    ?: "保持失能并可靠支撑，将双轮向车头前推约 15 cm"
            } else {
                when {
                    !liveValid -> "连接实时 Wi-Fi / BLE 并保持四髋在线后显示偏差"
                    withinTolerance -> "双轮姿态在容差内，可前往预检"
                    else -> "手动微调轮心位置，点击查看 2D 偏差 ›"
                }
            }
            Text(
                text = instruction,
                color = p.ink,
                style = Mc02TextStyles.bodyUi,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (stageMode == GuideStageMode.LIVE_ALIGN) {
                            Modifier.clickable(role = Role.Button, onClick = onOpenDetail)
                        } else {
                            Modifier
                        }
                    )
            )

            // Single slim transport row (ANIMATION mode only)
            if (stageMode == GuideStageMode.ANIMATION && animation != null && durationMs > 0f) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(if (playing) p.knockout else p.surfaceRaised)
                            .border(hairline, if (playing) p.knockout else p.matrixLine)
                            .semantics { contentDescription = if (playing) "暂停" else "播放" }
                            .clickable(role = Role.Button) {
                                if (!playing && safeTimeMs >= durationMs) onTimeChange(0f)
                                onPlayingChange(!playing)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val iconColor = if (playing) p.onKnockout else p.ink
                        Canvas(modifier = Modifier.size(14.dp)) {
                            if (playing) {
                                val barW = size.width * 0.28f
                                drawRect(iconColor, Offset(size.width * 0.14f, 1f), Size(barW, size.height - 2f))
                                drawRect(iconColor, Offset(size.width * 0.58f, 1f), Size(barW, size.height - 2f))
                            } else {
                                val tri = Path().apply {
                                    moveTo(size.width * 0.18f, size.height * 0.10f)
                                    lineTo(size.width * 0.88f, size.height * 0.50f)
                                    lineTo(size.width * 0.18f, size.height * 0.90f)
                                    close()
                                }
                                drawPath(tri, iconColor)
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
                        accent = p.ink,
                        majorDivisions = 4,
                        contentDescription = "动画时间轴",
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        modifier = Modifier
                            .height(42.dp)
                            .background(p.surface)
                            .border(hairline, p.matrixLine)
                            .clickable(role = Role.Button, onClick = onOpenOptions)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "···",
                            color = p.ink,
                            style = Mc02TextStyles.labelUi,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            PrimaryKey(
                text = "已摆好，前往预检",
                onClick = onProceedToVerify,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Level-2 bottom sheet for clip variants, camera presets, playback options, and 2D reference view.
 * Rendered as a child Dialog so it composites cleanly above GLSurfaceView.
 */
@Composable
internal fun GuideOptionsSheet(
    animation: GuideAnimation?,
    stageMode: GuideStageMode,
    clip: String,
    camAz: Float,
    camEl: Float,
    camZoom: Float,
    playing: Boolean,
    looping: Boolean,
    playbackSpeed: Float,
    onSelectClip: (String) -> Unit,
    onCamChange: (Float, Float, Float) -> Unit,
    onResetCamera: () -> Unit,
    onReplay: () -> Unit,
    onToggleSpeed: () -> Unit,
    onLoopingChange: (Boolean) -> Unit,
    onOpenDetail: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val clips = remember(animation) { animation?.availableClips ?: FALLBACK_CLIP_METAS }
    val isSide = abs(camAz - 90f) < 2f && abs(camEl) < 2f
    val isIso = abs(camAz - (-58f)) < 2f && abs(camEl - 15f) < 2f
    val isFront = abs(camAz) < 2f && abs(camEl) < 2f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(thickness = hairline, color = p.matrixStrong)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("舞台选项", color = p.ink, style = Mc02TextStyles.titlePanel)
                    Text(
                        text = "关闭",
                        color = p.ink2,
                        style = Mc02TextStyles.labelUi,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onDismiss)
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
                HorizontalDivider(thickness = hairline, color = p.matrixLine)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("演示片段", color = p.ink3, style = Mc02TextStyles.microLabel)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            clips.forEach { meta ->
                                SegmentedKeyChip(
                                    label = meta.label,
                                    selected = stageMode == GuideStageMode.ANIMATION && clip == meta.id,
                                    onClick = { onSelectClip(meta.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("视角预设", color = p.ink3, style = Mc02TextStyles.microLabel)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("播放设置", color = p.ink3, style = Mc02TextStyles.microLabel)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SecondaryKey(
                                text = "重播",
                                onClick = onReplay,
                                modifier = Modifier.weight(1f)
                            )
                            SecondaryKey(
                                text = if (playbackSpeed < 0.75f) "速度 0.5×" else "速度 1.0×",
                                onClick = onToggleSpeed,
                                modifier = Modifier.weight(1f)
                            )
                            ToggleKey(
                                text = "循环",
                                checked = looping,
                                onCheckedChange = onLoopingChange,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    HorizontalDivider(thickness = hairline, color = p.matrixLine)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = onOpenDetail),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "查看实车 2D 对齐与参考角",
                            color = p.ink,
                            style = Mc02TextStyles.bodyUi
                        )
                        Text("›", color = p.ink2, style = Mc02TextStyles.titlePanel)
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

/**
 * Level-2 full-height sheet presenting all 13 preflight checks, 2D dual sagittal alignment,
 * live hip adjustment vectors, and reference formulas.
 */
@Composable
internal fun GuideDetailSheet(
    state: BalanceUiState,
    guide: StandupGuideState,
    liveValid: Boolean,
    onShow3dGhost: () -> Unit,
    onDismiss: () -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val ref = StandupGuideChecks.referenceHips
    val passCount = guide.checks.count { it.passed == true }
    val totalCount = guide.checks.size

    Dialog(
        onDismissRequest = onDismiss,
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
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "实车偏差与预检明细",
                    color = p.ink,
                    style = Mc02TextStyles.titleModule
                )
                Text(
                    text = "关闭",
                    color = p.ink,
                    style = Mc02TextStyles.labelUi,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                )
            }
            HorizontalDivider(thickness = hairline, color = p.matrixLine)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                // 1) 0x17 checklist details
                if (guide.checks.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "0x17 预检明细 ($passCount / $totalCount)",
                                color = p.ink3,
                                style = Mc02TextStyles.microLabel
                            )
                            Text(
                                text = guide.preflightConfigVersion?.let { "CFG V$it" } ?: "CFG --",
                                color = p.ink3,
                                style = Mc02TextStyles.microLabel
                            )
                        }
                        HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        guide.checks.forEach { check ->
                            val (statusText, statusColor) = when (check.passed) {
                                true -> "通过" to p.mintInk
                                false -> "未过" to p.danger
                                null -> "待验" to p.ink3
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(check.label, color = p.ink, style = Mc02TextStyles.labelUi)
                                    Text(check.detail, color = p.ink2, style = Mc02TextStyles.codeTag)
                                }
                                Text(
                                    text = statusText,
                                    color = statusColor,
                                    style = Mc02TextStyles.labelUi,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            HorizontalDivider(thickness = hairline, color = p.matrixLine)
                        }
                        Text(
                            text = "App 核对遥测，0x17 核对 P2 配置、低速与三轮 MIT。预检从请求发出起有效 500 ms，启动时固件会再次检查。",
                            color = p.ink3,
                            style = Mc02TextStyles.bodyUi,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }

                // 2) Dual sagittal 2D comparison
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2D 矢状对齐", color = p.ink3, style = Mc02TextStyles.microLabel)
                    DualSagittalOverlayCard(
                        state = state,
                        liveValid = liveValid,
                        onShow3dGhost = onShow3dGhost
                    )
                }

                // 3) Live 4-hip adjustment panel
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("四髋偏差向量", color = p.ink3, style = Mc02TextStyles.microLabel)
                    LiveHipAdjustmentPanel(
                        state = state,
                        liveValid = liveValid
                    )
                }

                // 4) Reference target hip angles & formulas
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("目标参考角与窗口", color = p.ink3, style = Mc02TextStyles.microLabel)
                    val hairlinePx = with(LocalDensity.current) { hairline.toPx() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surfaceRaised)
                            .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true, strokePx = hairlinePx)
                    ) {
                        val labels = arrayOf("LF", "LR", "RF", "RR")
                        for (i in 0..3) {
                            MatrixCell(
                                label = labels[i],
                                value = String.format(Locale.ROOT, "%+.3f", ref[i]),
                                unit = "rad",
                                valueColor = p.ink,
                                valueStyle = Mc02TextStyles.metricCompact,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        text = "摆角=(前髋+后髋)/2−0.100（≤±0.12） · 折叠量=0.325−(前髋−后髋)/2（收腿 [0.45,0.86] / 近站立 [−0.08,0.10]） · 容差 ±0.08 rad",
                        color = p.ink2,
                        style = Mc02TextStyles.codeTag
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

/**
 * Clean 2D dual sagittal alignment overlay comparing live closed-chain leg pose against target reference.
 */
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

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SagittalCompareViewport(
                sideLabel = "左腿",
                refPose = leftRef,
                livePose = if (liveValid) state.leftLegPose else null,
                liveAccent = p.cad5,
                modifier = Modifier.weight(1f)
            )
            SagittalCompareViewport(
                sideLabel = "右腿",
                refPose = rightRef,
                livePose = if (liveValid) state.rightLegPose else null,
                liveAccent = p.cad2,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendSwatch(label = "虚线 参考目标", color = p.amberInk, dashed = true)
            LegendSwatch(label = "实线 实车反馈", color = p.cad2, dashed = false)
        }

        SecondaryKey(
            text = "在 3D 舞台查看虚影对齐",
            onClick = onShow3dGhost,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun LegendSwatch(label: String, color: Color, dashed: Boolean) {
    val p = Mc02Theme.palette
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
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
            style = Mc02TextStyles.microLabel,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SagittalCompareViewport(
    sideLabel: String,
    refPose: ClosedChainLegPose,
    livePose: ClosedChainLegPose?,
    liveAccent: Color,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f)) }
    val fineDash = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f)) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = sideLabel, color = p.ink, style = Mc02TextStyles.labelUi)
            if (livePose != null) {
                val dxMm = ((refPose.wheelAxleW.fwdM - livePose.wheelAxleW.fwdM) * 1000f).roundToInt()
                Text(
                    text = String.format(Locale.ROOT, "Δx %+dmm", dxMm),
                    color = if (abs(dxMm) <= 25) p.mintInk else p.amberInk,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                Text("仅参考", color = p.ink3, style = Mc02TextStyles.microLabel)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.06f)
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .clipToBounds()
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val u = 1.dp.toPx()
                val scale = size.width * 1.48f
                val ox = size.width * 0.50f
                val oy = size.height * 0.28f

                fun pt(fwd: Float, up: Float) = Offset(ox + fwd * scale, oy - up * scale)

                val hipO = pt(0f, 0f)
                val wheelR = WheelLegKinematics.WHEEL_RADIUS_M * scale
                val refW = pt(refPose.wheelAxleW.fwdM, refPose.wheelAxleW.upM)
                val liveW = livePose?.let { pt(it.wheelAxleW.fwdM, it.wheelAxleW.upM) }
                val groundY = (maxOf(refW.y, liveW?.y ?: refW.y) + wheelR).coerceAtMost(size.height - 6f * u)

                drawLine(p.matrixStrong, Offset(6f * u, groundY), Offset(size.width - 6f * u, groundY), 1.2f * u)
                drawLine(p.ink3.copy(alpha = 0.55f), hipO, Offset(hipO.x, groundY), u, pathEffect = fineDash)

                val barHalf = 0.13f * scale
                drawLine(p.ink.copy(alpha = 0.8f), Offset(hipO.x - barHalf, hipO.y), Offset(hipO.x + barHalf, hipO.y), 2.5f * u, StrokeCap.Square)
                drawRect(p.danger, Offset(hipO.x + barHalf - 2.5f * u, hipO.y - 2.5f * u), Size(5f * u, 5f * u))

                drawLegSkeleton(refPose, ox, oy, scale, wheelR, p.amberInk, 1.6f * u, dash, filled = false)

                if (livePose != null) {
                    drawLegSkeleton(livePose, ox, oy, scale, wheelR, liveAccent, 2.5f * u, null, filled = true)
                    if (liveW != null) {
                        val deltaVec = refW - liveW
                        val len = hypot(deltaVec.x.toDouble(), deltaVec.y.toDouble()).toFloat()
                        if (len > 4f * u) {
                            drawLine(p.ink, liveW, refW, 1.8f * u, StrokeCap.Square)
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

                val hSq = 5.5f * u
                drawRect(p.surface, Offset(hipO.x - hSq * 0.5f, hipO.y - hSq * 0.5f), Size(hSq, hSq))
                drawRect(p.ink, Offset(hipO.x - hSq * 0.5f, hipO.y - hSq * 0.5f), Size(hSq, hSq), style = Stroke(1.4f * u))
            }
        }
    }
}

private fun DrawScope.drawLegSkeleton(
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
    fun pt(v: Vec2M) = Offset(ox + v.fwdM * scale, oy - v.upM * scale)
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
        val hub = 4.5f
        drawRect(color, Offset(pW.x - hub, pW.y - hub), Size(hub * 2f, hub * 2f))
    } else {
        drawCircle(color, radius = wheelR, center = pW, style = Stroke(width = strokeW * 0.8f, pathEffect = effect))
        drawLine(color, Offset(pW.x - 4.5f, pW.y), Offset(pW.x + 4.5f, pW.y), thinW)
        drawLine(color, Offset(pW.x, pW.y - 4.5f), Offset(pW.x, pW.y + 4.5f), thinW)
    }
}

/**
 * Clean live 4-hip adjustment vectors & gauges (shown inside Level-2 detail sheet).
 */
@Composable
internal fun LiveHipAdjustmentPanel(
    state: BalanceUiState,
    liveValid: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val hairlinePx = with(LocalDensity.current) { hairline.toPx() }

    if (!liveValid) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(hairline, p.matrixLine)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PixelSpinner(active = true, size = 16.dp, color = p.ink2, trackColor = p.matrixLine)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("等待实车新鲜四髋反馈，姿态未验证", color = p.ink, style = Mc02TextStyles.bodyUi)
                Text("需要实时 Wi-Fi / BLE 链路、IMU 与四髋同时在线。", color = p.ink3, style = Mc02TextStyles.codeTag)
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
    val foldOk = (foldL in 0.45f..0.86f && foldR in 0.45f..0.86f) ||
        (foldL in -0.08f..0.10f && foldR in -0.08f..0.10f)
    val upZOk = upZ.isFinite() && upZ >= 0.94f

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val jointNames = arrayOf("LF 前髋", "LR 后髋", "RF 前髋", "RR 后髋")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in 0..3) {
                val d = deltas[i]
                val ok = abs(d) <= GUIDE_HIP_TOL_RAD
                val dirText = when {
                    ok -> "已达标"
                    d >= 0f -> String.format(Locale.ROOT, "增加 %.3f", abs(d))
                    else -> String.format(Locale.ROOT, "减小 %.3f", abs(d))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(jointNames[i], color = p.ink, style = Mc02TextStyles.labelUi)
                        Text(
                            text = String.format(Locale.ROOT, "%+.3f rad · %s", q[i], dirText),
                            color = if (ok) p.mintInk else p.amberInk,
                            style = Mc02TextStyles.codeTag,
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 4, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true, strokePx = hairlinePx)
        ) {
            MatrixCell("左摆角", String.format(Locale.ROOT, "%+.3f", swingL), valueColor = if (abs(swingL) <= 0.12f) p.mintInk else p.amberInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
            MatrixCell("右摆角", String.format(Locale.ROOT, "%+.3f", swingR), valueColor = if (abs(swingR) <= 0.12f) p.mintInk else p.amberInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
            MatrixCell("折叠 L/R", String.format(Locale.ROOT, "%.2f/%.2f", foldL, foldR), valueColor = if (foldOk) p.mintInk else p.amberInk, valueStyle = Mc02TextStyles.metricCompact.copy(fontSize = 11.sp), modifier = Modifier.weight(1f))
            MatrixCell("UP_Z", if (upZ.isFinite()) String.format(Locale.ROOT, "%.3f", upZ) else "--", valueColor = if (upZOk) p.mintInk else p.danger, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Calm borderless hairline safety confirmation row with crisp 22x22.dp square checkbox
 * positioned cleanly in the left safe zone (~20..42.dp => x≈95px on 1080p screens).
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

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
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
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(if (checked) p.knockout else Color.Transparent)
                .border(1.5.dp, if (checked) p.knockout else p.matrixStrong),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Canvas(modifier = Modifier.size(12.dp)) {
                    val mark = Path().apply {
                        moveTo(size.width * 0.12f, size.height * 0.52f)
                        lineTo(size.width * 0.40f, size.height * 0.80f)
                        lineTo(size.width * 0.88f, size.height * 0.22f)
                    }
                    drawPath(
                        path = mark,
                        color = p.onKnockout,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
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
    }
}

/**
 * Calm Step 02 hero summary: shows clear instruction before confirmation, or large tabular
 * "X / N 通过" count + ultra-thin 3.dp 500 ms TTL hairline once confirmed.
 */
@Composable
internal fun PreflightSummaryHeader(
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

    if (guide.confirmedAtMs == null) {
        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "现场安全确认",
                color = p.ink,
                style = Mc02TextStyles.titleModule.copy(fontSize = 20.sp, lineHeight = 26.sp)
            )
            Text(
                text = "勾选以下三项后，向车端请求最新遥测与 0x17 预检",
                color = p.ink2,
                style = Mc02TextStyles.bodyUi
            )
        }
        return
    }

    val remainingMs = if (preflight?.passed == true) {
        (GUIDE_PREFLIGHT_TTL_MS - (nowElapsedMs - preflight.sentMs)).coerceIn(0L, GUIDE_PREFLIGHT_TTL_MS)
    } else {
        0L
    }
    val ttlExpired = (preflight?.passed == true && remainingMs <= 0L) ||
        (preflight == null && guide.notice.contains("过期"))
    val ttlFraction = remainingMs.toFloat() / GUIDE_PREFLIGHT_TTL_MS.toFloat()

    val (statusLabel, statusColor) = when {
        preflight?.passed == true && !ttlExpired ->
            String.format(Locale.ROOT, "TTL %3dms", remainingMs) to if (remainingMs >= 200L) p.mintInk else p.amberInk
        ttlExpired -> "已过期" to p.danger
        preflight?.passed == false -> "未通过" to p.danger
        else -> "等待车端" to p.amberInk
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (totalCount > 0) "$passCount / $totalCount 通过" else "等待新数据",
                color = p.ink,
                style = Mc02TextStyles.titleModule.copy(fontSize = 22.sp, lineHeight = 28.sp)
            )
            Text(
                text = statusLabel,
                color = statusColor,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                softWrap = false
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(p.matrixLine)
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
    }
}

/**
 * Quiet eyebrow + 2.dp TTL hairline for Step 03 launch stage.
 */
@Composable
internal fun GuideLaunchTtlHeader(
    guide: StandupGuideState,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val preflight = guide.preflight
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
    val ttlFraction = remainingMs.toFloat() / GUIDE_PREFLIGHT_TTL_MS.toFloat()
    val cfgText = guide.preflightConfigVersion?.let { "CFG V$it" } ?: "CFG --"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "0x17 V1 · $cfgText · TTL ${remainingMs}ms",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(p.matrixLine)
        ) {
            if (preflight?.passed == true && ttlFraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(ttlFraction)
                        .background(if (remainingMs >= 200L) p.mint else p.amber)
                )
            }
        }
    }
}

/**
 * Quiet left-accented alert line (no heavy borders or loud filled badges).
 */
@Composable
internal fun GuideAlertLine(
    message: String,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val accent = if (isError) p.danger else p.amber
    val bg = if (isError) p.faultSurface else p.cautionSurface

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(bg)
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accent)
        )
        Text(
            text = message,
            color = p.ink,
            style = Mc02TextStyles.bodyUi,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

/**
 * Unified 2-zone Swiss/Braun bottom safety dock lifted cleanly above the gesture bar:
 * - Left paired cluster (`取消 / 返回` | amber dot `失能`) inside a single subtle raised container.
 * - `10.dp` Gestalt safety gap preventing mistaps.
 * - Right standalone solid vermilion `急停` block with immediate 1-tap dispatch.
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
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val cancelInteraction = remember { MutableInteractionSource() }
    val disarmInteraction = remember { MutableInteractionSource() }
    val stopInteraction = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surface)
            .padding(top = 10.dp, start = 20.dp, end = 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left paired utility cluster: 取消 / 返回 | 失能
            Row(
                modifier = Modifier
                    .weight(1.85f)
                    .fillMaxHeight()
                    .background(p.surfaceRaised)
                    .border(hairline, p.matrixLine),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = cancelInteraction,
                            indication = PressInvertIndication(p.ink),
                            role = Role.Button,
                            onClick = {
                                Mc02Haptics.tap(context, view, haptics)
                                onCancel()
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "取消 / 返回",
                        color = p.ink2,
                        style = Mc02TextStyles.labelUi.copy(fontSize = 13.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Box(
                    modifier = Modifier
                        .width(hairline)
                        .fillMaxHeight()
                        .padding(vertical = 10.dp)
                        .background(p.matrixLine)
                )

                Row(
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = disarmInteraction,
                            indication = PressInvertIndication(p.ink),
                            role = Role.Button,
                            onClick = {
                                Mc02Haptics.tap(context, view, haptics)
                                onDisarm()
                            }
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(p.amber)
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = "失能",
                        color = p.ink,
                        style = Mc02TextStyles.labelUi.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Right standalone emergency stop actuator
            Box(
                modifier = Modifier
                    .weight(1.15f)
                    .fillMaxHeight()
                    .background(p.danger)
                    .clickable(
                        interactionSource = stopInteraction,
                        indication = PressInvertIndication(Color.Black),
                        role = Role.Button,
                        onClick = {
                            onEmergencyStop()
                            Mc02Haptics.danger(context, view, haptics)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "急停",
                    color = Color.White,
                    style = Mc02TextStyles.keyLabel.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(54.dp)
        )
    }
}

/**
 * Calm Swiss/Braun bottom operating notices ("使用须知") synchronized with MC02-Infantry Wave 2.
 */
@Composable
fun Wave2OperatingNoticesBlock(
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    ChamferStageContainer(
        watermarkText = "WAVE 2",
        contentPadding = 16.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    OrbitCircleAnchor(size = 8.dp, color = p.spot)
                    Text("使用须知", color = p.ink, style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold))
                }
                Text("WAVE 2 // STAGE-0", color = p.spotText, style = Mc02TextStyles.microLabel)
            }
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            com.mc02.balance.protocol.BridgeProtocol.WAVE2_OPERATING_NOTICES.forEachIndexed { idx, (title, detail) ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = title,
                        color = p.ink,
                        style = Mc02TextStyles.labelUi.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = detail,
                        color = p.ink2,
                        style = Mc02TextStyles.bodyUi.copy(fontSize = 12.sp, lineHeight = 17.sp)
                    )
                }
                if (idx < com.mc02.balance.protocol.BridgeProtocol.WAVE2_OPERATING_NOTICES.lastIndex) {
                    HorizontalDivider(thickness = hairline, color = p.matrixLine.copy(alpha = 0.6f))
                }
            }
        }
    }
}
