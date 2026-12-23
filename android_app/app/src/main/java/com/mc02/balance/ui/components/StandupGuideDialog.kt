package com.mc02.balance.ui.components

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mc02.balance.kinematics.GuideAnimation
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.canvas.CadViewport
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.*
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun StandupGuideDialog(state: BalanceUiState, viewModel: BalanceViewModel) {
    val guide = state.standupGuide
    if (guide.stage == GuideStage.CLOSED) return
    val p = Mc02Theme.palette
    Dialog(onDismissRequest = viewModel::closeStandupGuide,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(p.bg).safeDrawingPadding().padding(12.dp)) {
            Text("起身准备 · P2 Headless 0 N", color = p.ink, style = Mc02TextStyles.labelUi)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("可靠支撑车身并保持失能。将两侧轮心相对机身向车头移动约 15 cm，机身可适当抬高。" +
                    "车头上仰时，以机身模型参考摆腿。", color = p.ink, style = Mc02TextStyles.bodyUi)
                GuideAnimationPlayer()
                Text("目标参考 LF −0.370 / LR +0.559 / RF −0.370 / RR +0.560 rad", color = p.ink2, style = Mc02TextStyles.metricCompact)
                Text("摆角=(前髋+后髋)/2−0.100；折叠量=0.325−(前髋−后髋)/2。允许范围见下方逐项检查。", color = p.ink2, style = Mc02TextStyles.bodyUi)
                val live = (state.linkMode == LinkMode.WIFI_UDP || state.linkMode == LinkMode.BLE_GATT) &&
                    state.hasFreshTelemetry && state.telemetry.attitudeValid && state.telemetry.areHipsOnline
                Text("实车姿态", color = p.ink, style = Mc02TextStyles.labelUi)
                if (live && state.leftLegPose.valid && state.rightLegPose.valid) {
                    AndroidView(factory = { CadViewport(it) }, modifier = Modifier.fillMaxWidth().height(170.dp),
                        update = { it.submit(state.telemetry.copy(dqWheelRadS = FloatArray(2)), state.leftLegPose, state.rightLegPose,
                            0L, 90f, 0f, 1.25f, chassisOnly = true) },
                        onRelease = { it.onPause() })
                    for (side in 0..1) {
                        val i = side*2
                        val q = state.telemetry.qHipRad
                        val df = StandupGuideChecks.referenceHips[i]-q[i]
                        val dr = StandupGuideChecks.referenceHips[i+1]-q[i+1]
                        Text(String.format(Locale.ROOT,
                            "%s腿 · 前髋 %+.3f / 后髋 %+.3f rad\n向参考调整 · 前髋%s %.3f / 后髋%s %.3f rad",
                            if (side == 0) "左" else "右", q[i], q[i+1],
                            if (df >= 0f) "增加" else "减小", kotlin.math.abs(df),
                            if (dr >= 0f) "增加" else "减小", kotlin.math.abs(dr)),
                            color = p.ink, style = Mc02TextStyles.metricCompact)
                    }
                    Text("调整方向使用模型关节角，手动缓慢移动轮心并观察反馈。", color = p.ink2, style = Mc02TextStyles.bodyUi)
                } else Text("等待实车新鲜四髋反馈，姿态未验证", color = p.amberInk, style = Mc02TextStyles.bodyUi)
                HorizontalDivider()
                Text("现场确认", color = p.ink, style = Mc02TextStyles.labelUi)
                GuideConfirm("已可靠支撑、完全失能，并按模型摆好双腿", guide.supported) {
                    viewModel.setGuideConfirmation(it, guide.peopleClear, guide.tipProtected)
                }
                GuideConfirm("人员已撤离运动范围", guide.peopleClear) {
                    viewModel.setGuideConfirmation(guide.supported, it, guide.tipProtected)
                }
                GuideConfirm("防翻措施与物理停机手段已就绪", guide.tipProtected) {
                    viewModel.setGuideConfirmation(guide.supported, guide.peopleClear, it)
                }
                PrimaryKey("确认摆好，验证新数据", viewModel::confirmGuidePlacement,
                    enabled = guide.confirmed, modifier = Modifier.fillMaxWidth())
                if (guide.notice.isNotEmpty()) Text(guide.notice, color = p.amberInk, style = Mc02TextStyles.bodyUi)
                guide.checks.forEach { check ->
                    Text("${when (check.passed) { true -> "通过"; false -> "待调整"; null -> "未验证" }} · ${check.label}\n${check.detail}",
                        color = if (check.passed == true) p.mintInk else p.amberInk, style = Mc02TextStyles.bodyUi)
                }
                Text("App 核对遥测，0x17 核对 P2 配置、低速与三轮 MIT。预检从请求发出起有效 500 ms，启动时固件会再次检查。", color = p.ink2, style = Mc02TextStyles.bodyUi)
                PrimaryKey("进入下一步菜单", viewModel::enterGuideMenu,
                    enabled = guide.confirmedAtMs != null && guide.allVerified, modifier = Modifier.fillMaxWidth())
                if (guide.stage == GuideStage.MENU) {
                    Text("下一步 · 独立启动操作", color = p.ink, style = Mc02TextStyles.labelUi)
                    HoldToConfirmKey(text = "起身运行 6 秒", sublabel = "固件最终检查后执行", durationMs = 1200,
                        enabled = guide.allVerified, onConfirm = { viewModel.startTetheredTimedRun(6000) })
                    HoldToConfirmKey(text = "遥控解锁", sublabel = "独立操作", durationMs = 1200,
                        enabled = guide.allVerified, onConfirm = { viewModel.setArmTeleop(true) })
                }
                if (guide.commandOutcome.isNotEmpty()) Text(guide.commandOutcome, color = p.amberInk, style = Mc02TextStyles.bodyUi)
                Text("站稳需固件持续验证倾角、策略名义角和低速。动画计时仅用于播放。", color = p.ink2, style = Mc02TextStyles.bodyUi)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryKey("取消 / 返回", viewModel::closeStandupGuide, Modifier.weight(1f))
                SecondaryKey("失能", { viewModel.setArmTeleop(false) }, Modifier.weight(1f))
                DangerKey(text = "急停", onClick = viewModel::triggerEmergencyStop, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun GuideConfirm(text: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Checkbox(checked, change)
        Text(text, color = Mc02Theme.palette.ink, style = Mc02TextStyles.bodyUi, modifier = Modifier.weight(1f).padding(top = 12.dp))
    }
}

@Composable
private fun GuideAnimationPlayer() {
    val context = LocalContext.current
    val animation = remember { runCatching { GuideAnimation(context.assets.open("chassis/p2_guide.json").bufferedReader().use { it.readText() }) } }
    var clip by remember { mutableStateOf("manual") }
    var time by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(playing, clip) {
        val start = SystemClock.elapsedRealtime() - time.toLong()
        while (playing) {
            val end = animation.getOrNull()?.duration(clip) ?: 0f
            time = (SystemClock.elapsedRealtime()-start).toFloat().coerceAtMost(end)
            if (time >= end) playing = false
            delay(33)
        }
    }
    Text(if (clip == "manual") "失能手动摆放 · 几何示意" else "仿真起身示例 · 离线训练动作",
        color = Mc02Theme.palette.amberInk, style = Mc02TextStyles.labelUi)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryKey("手动摆放", { playing = false; clip = "manual"; time = 0f }, Modifier.weight(1f))
        SecondaryKey("仿真起身", { playing = false; clip = "stand"; time = 0f }, Modifier.weight(1f))
    }
    val data = animation.getOrNull()
    if (data == null) {
        Text("动画资源不可用，按文字与实车反馈检查", color = Mc02Theme.palette.amberInk)
    } else {
        val row = data.sample(clip, time)
        AndroidView(factory = { CadViewport(it) }, modifier = Modifier.fillMaxWidth().height(190.dp),
            update = { it.submitPreview(row) }, onRelease = { it.onPause() })
        Slider(time, { playing = false; time = it }, valueRange = 0f..data.duration(clip))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryKey(if (playing) "暂停" else "播放", {
                if (time >= data.duration(clip)) time = 0f
                playing = !playing
            }, Modifier.weight(1f))
            SecondaryKey("重播", { playing = false; time = 0f }, Modifier.weight(1f))
        }
    }
    Text("示例独立回放。两段之间停止，现场流程由操作员确认。仿真展示不提供实车站稳结论。",
        color = Mc02Theme.palette.ink2, style = Mc02TextStyles.bodyUi)
}
