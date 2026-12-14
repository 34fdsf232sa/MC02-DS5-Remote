package com.mc02.balance.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.theme.*
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.DiagnosticLog
import kotlinx.coroutines.delay

@Composable
fun DiagnosticScreen(log: DiagnosticLog, state: BalanceUiState) {
    val palette = LocalMc02Palette.current
    var live by remember(log) { mutableStateOf(log.snapshot()) }
    var frozen by remember { mutableStateOf<List<String>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val resolver = LocalContext.current.applicationContext.contentResolver
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) log.export { resolver.openOutputStream(uri, "wt") }
    }
    LaunchedEffect(log) {
        while (true) { live = log.snapshot(); delay(250) }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("删除全部本地录制？") }, text = { Text("已导出的文件不受影响。") },
        confirmButton = { TextButton(onClick = { log.clearFile(); confirm = false }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { log.record(!live.recording); live = log.snapshot() }) {
                Text(if (live.recording) "停止录制" else "开始录制", color = if (live.recording) palette.amberInk else palette.cobaltInk)
            }
            TextButton(onClick = { frozen = if (frozen == null) live.lines else null }) { Text(if (frozen == null) "暂停显示" else "恢复显示") }
            TextButton(enabled = !live.recording, onClick = { export.launch("MC02-${System.currentTimeMillis()}.log") }) { Text("导出") }
            TextButton(enabled = !live.recording, onClick = { confirm = true }) { Text("清空") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item {
                Text("${state.linkMode.label} · 遥测 ${state.telemetryHz} Hz · ${if (live.recording) "录制中" else "未录制"}", color = palette.cobaltInk)
                Text("录制追加到本机文件，8 MiB 自动停止。暂停显示不影响录制。", color = palette.ink2, fontSize = 12.sp)
                if (live.notice.isNotEmpty()) Text(live.notice, color = palette.amberInk)
                Text("无线帧解析失败 ${live.invalid} 次（非 CAN 错误）", fontSize = 12.sp)
                Text("最近的 App ACK", color = palette.ink2)
                Text(live.ack.ifEmpty { "未收到" }, fontSize = 13.sp)
                Text("CAN 控制器 · 最近的终端快照", color = palette.ink2)
                if (live.buses.isEmpty()) Text("未上报 · 等待 0x85 终端数据", color = palette.amberInk)
                live.buses.forEach { Text(it, color = if ("ACK 错误" in it || "BO=1" in it) palette.amberInk else palette.ink, fontSize = 13.sp) }
                Text("LEC=3 表示最近错误为 CAN ACK 错误，不是 App 应答。BO 总线关闭 · EP 错误被动 · EW 警告", fontSize = 12.sp, color = palette.ink2)
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("只读终端 · 最新在前 · ${if (frozen == null) "实时" else "已暂停"}", color = palette.cobaltInk)
            }
            items(frozen ?: live.lines) { line ->
                Text(line, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp,
                    color = when {
                        "LEC=3 " in line || "跳变" in line || "不连续" in line -> palette.amberInk
                        "APP ACK" in line -> palette.violet
                        "CLI " in line -> palette.ink
                        else -> palette.ink2
                    })
            }
        }
    }
}
