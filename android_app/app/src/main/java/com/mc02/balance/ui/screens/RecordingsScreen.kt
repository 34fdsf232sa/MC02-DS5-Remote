package com.mc02.balance.ui.screens

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.DiagnosticLog

@Composable
fun RecordingsScreen(log: DiagnosticLog, connected: Boolean) {
    val recorder = log.recorder
    val state by recorder.state.collectAsState()
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver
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
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除这次记录？") },
            text = { Text(id) },
            confirmButton = {
                TextButton(onClick = { recorder.delete(id); deleting = null }) { Text("删除", color = p.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }
        )
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            ModuleIndexBand(index = "07", title = "传感器记录", tag = "本机存储")
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(when {
                        state.active != null -> "正在录制"
                        connected -> "等待实机遥测连接"
                        else -> "等待连接"
                    }, color = if (state.active != null) p.mintInk else p.ink)
                    if (connected && state.error.isNotEmpty()) {
                        TextButton(onClick = log::retryRecording) { Text("重试录制") }
                    }
                }
                if (state.active != null) {
                    Text("遥测 ${state.samples} 帧  ·  Pico ${state.picoFrames} 帧", color = p.ink)
                }
                Text("连上 Pico 自动录制，断开后分段保存。暂停示波或清屏期间继续记录。",
                    fontSize = 13.sp, color = p.ink2)
                Text("CSV 按遥测帧保存，附最近一次 Pico 状态。日志包含逐帧数据和事件。",
                    fontSize = 13.sp, color = p.ink2)
                if (state.error.isNotEmpty()) Text(state.error, color = p.danger)
                if (state.exporting) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.notice.isNotEmpty()) Text(state.notice, color = p.cobaltInk)
                Spacer(Modifier.height(12.dp))
                Text("本地会话 · ${state.sessions.size}", color = p.ink)
            }
        }
        items(state.sessions, key = { it.id }) { entry ->
            val active = entry.id == state.active
            HorizontalDivider(color = p.matrixLine)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(if (entry.id == "diagnostics") "旧版诊断日志" else entry.id, fontSize = 13.sp, color = p.ink)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (active) "录制中" else Formatter.formatFileSize(context, entry.bytes),
                        color = if (active) p.mintInk else p.ink2, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    if (entry.hasCsv) {
                        TextButton(enabled = !state.exporting, onClick = {
                            selected = entry.id
                            saveCsv.launch("${entry.id}.csv")
                        }) { Text("存 CSV") }
                    }
                    TextButton(enabled = !state.exporting, onClick = {
                        selected = entry.id
                        saveLog.launch("${entry.id}.log")
                    }) { Text("存日志") }
                    TextButton(enabled = !active && !state.exporting, onClick = { deleting = entry.id }) {
                        Text("删除", color = if (active || state.exporting) p.ink3 else p.danger)
                    }
                }
            }
        }
    }
}
