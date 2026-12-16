package com.mc02.balance.ui.screens

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.DiagnosticLog

@Composable
fun RecordingsScreen(log: DiagnosticLog, connected: Boolean) {
    val recorder = log.recorder
    val state by recorder.state.collectAsState()
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver
    val hairline = Mc02Dimens.hairlineDp()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val id = selected
        if (uri != null && id != null) recorder.export(id, true, { resolver.openOutputStream(uri, "wt") })
        selected = null
    }
    val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val id = selected
        if (uri != null && id != null) recorder.export(id, false, { resolver.openOutputStream(uri, "wt") })
        selected = null
    }

    deleting?.let { id ->
        Dialog(onDismissRequest = { deleting = null }) {
            Column(
                Modifier.fillMaxWidth().background(p.surface).border(hairline, p.matrixStrong)
                    .padding(Mc02Dimens.ContentInset),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("删除这次记录？", style = Mc02TextStyles.titlePanel, color = p.ink)
                Text(id, style = Mc02TextStyles.codeTag, color = p.ink2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryKey("取消", onClick = { deleting = null }, modifier = Modifier.weight(1f))
                    DangerKey("删除", onClick = {
                        recorder.delete(id)
                        deleting = null
                    }, modifier = Modifier.weight(1f), enabled = state.active != id && !state.exporting)
                }
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().background(p.bg),
        contentPadding = PaddingValues(bottom = Mc02Dimens.PanelGap)
    ) {
        item {
            ModuleIndexBand(index = "07", title = "传感器记录", tag = "REC // LOCAL")
            Panel(index = 1, title = "录制状态", tag = "TELEMETRY // PICO") {
                Column(Modifier.padding(Mc02Dimens.ContentInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val status = when {
                        state.error.isNotEmpty() -> "写入中断"
                        state.active != null -> "正在录制"
                        connected -> "等待实机遥测"
                        else -> "等待连接"
                    }
                    val statusColor = when {
                        state.error.isNotEmpty() -> p.amberInk
                        state.active != null -> p.mintInk
                        else -> p.ink
                    }
                    Text(status, style = Mc02TextStyles.labelUi, color = statusColor)
                    if (connected && state.error.isNotEmpty()) {
                        SecondaryKey("重试录制", onClick = log::retryRecording)
                    }
                    if (state.active != null) {
                        Row(Modifier.fillMaxWidth()) {
                            MatrixCell("遥测", state.samples.toString(), "帧", modifier = Modifier.weight(1f))
                            MatrixCell("PICO", state.picoFrames.toString(), "帧", modifier = Modifier.weight(1f))
                        }
                    }
                    Text("连接后自动录制，断开后分段保存。暂停示波或清屏期间继续记录。",
                        style = Mc02TextStyles.bodyUi, color = p.ink2)
                    Text("CSV 保存遥测和最近一次 Pico 状态。日志包含逐帧数据和事件。",
                        style = Mc02TextStyles.bodyUi, color = p.ink2)
                    if (state.error.isNotEmpty()) Text(state.error, style = Mc02TextStyles.bodyUi, color = p.danger)
                    if (state.exporting) Text("正在导出…", style = Mc02TextStyles.labelUi, color = p.cobaltInk)
                    if (state.notice.isNotEmpty()) Text(state.notice, style = Mc02TextStyles.bodyUi, color = p.cobaltInk)
                }
            }
        }
        item {
            Spacer(Modifier.height(Mc02Dimens.PanelGap))
            Panel(index = 2, title = "本地会话", tag = "SESSIONS // ${state.sessions.size}") {
                if (state.sessions.isEmpty()) {
                    Text("暂无本地会话", style = Mc02TextStyles.bodyUi, color = p.ink2,
                        modifier = Modifier.padding(Mc02Dimens.ContentInset))
                }
            }
        }
        items(state.sessions, key = { it.id }) { entry ->
            val active = entry.id == state.active
            Column(
                Modifier.fillMaxWidth().background(p.surface).padding(Mc02Dimens.ContentInset),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (entry.id == "diagnostics") "旧版诊断日志" else entry.id,
                        style = if (entry.id == "diagnostics") Mc02TextStyles.labelUi else Mc02TextStyles.codeTag,
                        color = p.ink, modifier = Modifier.weight(1f))
                    Text(if (active) "录制中" else Formatter.formatFileSize(context, entry.bytes),
                        style = if (active) Mc02TextStyles.labelUi else Mc02TextStyles.metricCompact,
                        color = if (active) p.mintInk else p.ink2)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entry.hasCsv) {
                        SecondaryKey("存 CSV", onClick = {
                            selected = entry.id
                            saveCsv.launch("${entry.id}.csv")
                        }, modifier = Modifier.weight(1f), enabled = !state.exporting)
                    }
                    SecondaryKey("存日志", onClick = {
                        selected = entry.id
                        saveLog.launch("${entry.id}.log")
                    }, modifier = Modifier.weight(1f), enabled = !state.exporting)
                    SecondaryKey("删除", onClick = { deleting = entry.id }, modifier = Modifier.weight(1f),
                        accent = p.danger, enabled = !active && !state.exporting)
                }
            }
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
        }
    }
}
