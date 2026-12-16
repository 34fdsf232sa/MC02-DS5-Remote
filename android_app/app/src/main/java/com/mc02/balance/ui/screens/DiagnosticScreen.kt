package com.mc02.balance.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.components.*
import com.mc02.balance.ui.theme.*
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.DiagnosticLog
import kotlinx.coroutines.delay

private fun warning(line: String) = listOf("失败", "跳变", "不连续", "BO=1", "EP=1", "EW=1", "LEC=3 ", "ACK 错误", "断开", "BUS WAIT", " WAIT：")
    .any { it in line }

@Composable
fun DiagnosticScreen(log: DiagnosticLog, state: BalanceUiState, onRecordings: () -> Unit) {
    val p = Mc02Theme.palette
    val rec by log.recorder.state.collectAsState()
    var snapshot by remember(log) { mutableStateOf(log.snapshot()) }
    var paused by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val scroll = rememberLazyListState()
    LaunchedEffect(log, paused) {
        while (!paused) { snapshot = log.snapshot(); delay(250) }
    }
    LaunchedEffect(filter, paused) { if (!paused) scroll.scrollToItem(0) }
    val rows = remember(snapshot.lines, filter) {
        snapshot.lines.filter { line -> when (filter) {
            1 -> " CLI " in line
            2 -> " APP ACK " in line || " 请求 " in line
            3 -> warning(line)
            else -> true
        } }
    }
    Column(Modifier.fillMaxSize().background(p.bg)) {
        ModuleIndexBand(index = "06", title = "诊断终端", tag = "EVENT LOG // RX")
        Row(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusBlock(when {
                rec.error.isNotEmpty() -> "写入中断"
                rec.active != null -> "录制中"
                else -> "未录制"
            }, fillColor = when {
                rec.error.isNotEmpty() -> p.amber
                rec.active != null -> p.mint
                else -> p.surfaceRaised
            }, textColor = if (rec.active == null && rec.error.isEmpty()) p.ink else androidx.compose.ui.graphics.Color.Black, showDot = true)
            Column(Modifier.weight(1f)) {
                Text("${state.linkMode.label}  ·  ${state.telemetryHz} Hz", style = Mc02TextStyles.labelUi, color = p.ink)
                Text("CSV ${rec.samples}  /  PICO ${rec.picoFrames}", style = Mc02TextStyles.codeTag, color = p.ink2)
            }
        }
        if (rec.error.isNotEmpty()) {
            Text(rec.error, style = Mc02TextStyles.bodyUi, color = p.danger,
                modifier = Modifier.padding(horizontal = Mc02Dimens.ContentInset))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            SecondaryKey(if (paused) "恢复实时" else "暂停显示", onClick = { paused = !paused },
                modifier = Modifier.weight(1f), sublabel = if (paused) "仅冻结视图" else "HOLD VIEW")
            PrimaryKey("记录与导出", onClick = onRecordings, modifier = Modifier.weight(1f), sublabel = "CSV + LOG")
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("全部", "终端", "收发", "异常").forEachIndexed { i, title ->
                SegmentedKeyChip(title, filter == i, { filter = i }, modifier = Modifier.weight(1f))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Panel(index = 1, title = if (paused) "快照已冻结" else "最近快照", tag = "CAN // ACK") {
                    Column(Modifier.padding(Mc02Dimens.ContentInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MatrixCell("无线帧解析失败", snapshot.invalid.toString(), "次",
                            valueColor = if (snapshot.invalid > 0) p.amberInk else p.ink)
                        Text("APP ACK", style = Mc02TextStyles.codeTag, color = p.cobaltInk)
                        Text(snapshot.ack.ifEmpty { "等待应答" }, style = Mc02TextStyles.bodyUi, color = p.ink)
                        if (snapshot.buses.isEmpty()) {
                            Text("尚未收到 CAN 快照。当前 Pico 固件下可通过 USB 查看。",
                                style = Mc02TextStyles.bodyUi, color = p.ink2)
                        }
                        snapshot.buses.forEach {
                            Text(it, style = Mc02TextStyles.codeTag, color = if (warning(it)) p.amberInk else p.ink)
                        }
                    }
                }
                Panel(index = 2, title = "最近事件", tag = "EVENTS // ${rows.size}", subtitle = "由新到旧") {}
            }
            if (rows.isEmpty()) item { Text("暂无匹配事件", color = p.ink3, modifier = Modifier.padding(horizontal = 12.dp)) }
            items(rows) { line ->
                // DiagnosticLog prefixes each event with yyyy-MM-dd HH:mm:ss.SSS.
                Row(Modifier.fillMaxWidth().padding(horizontal = Mc02Dimens.ContentInset, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(line.take(23).substringAfter(' '), style = Mc02TextStyles.codeTag, color = p.ink3)
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(line.drop(24), style = Mc02TextStyles.metricCompact, color = when {
                            warning(line) -> p.amberInk
                            " APP ACK " in line || " LINK " in line || " REC " in line -> p.cobaltInk
                            else -> p.ink
                        })
                    }
                }
                HorizontalDivider(color = p.matrixLine, thickness = Mc02Dimens.hairlineDp())
            }
        }
    }
}
