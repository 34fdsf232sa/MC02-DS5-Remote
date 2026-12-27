package com.mc02.balance.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PanelHeader
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.ToggleKey
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.DiagnosticLog
import kotlinx.coroutines.delay

private val DIAGNOSTIC_FILTERS = listOf("全部", "终端", "收发", "异常")

private fun isWarningLine(line: String): Boolean =
    listOf(
        "失败", "跳变", "不连续", "BO=1", "EP=1", "EW=1",
        "LEC=3 ", "ACK 错误", "断开", "BUS WAIT", " WAIT："
    ).any { it in line }

private fun formatEventTime(line: String): String =
    if (line.length >= 23 && line[10] == ' ') line.substring(11, 23) else line.take(12)

private fun formatEventBody(line: String): String =
    if (line.length > 24 && line[10] == ' ') line.drop(24) else line

@Composable
fun DiagnosticLogPanel(
    log: DiagnosticLog,
    state: BalanceUiState,
    modifier: Modifier = Modifier,
    onSendCli: ((String) -> Unit)? = null
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val rec by log.recorder.state.collectAsState()
    var snapshot by remember(log) { mutableStateOf(log.snapshot()) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var cliInput by rememberSaveable { mutableStateOf("") }
    val scroll = rememberLazyListState()

    LaunchedEffect(log, paused) {
        while (!paused) {
            snapshot = log.snapshot()
            delay(250)
        }
    }

    LaunchedEffect(filter, paused) {
        if (!paused) {
            scroll.scrollToItem(0)
        }
    }

    val rows = remember(snapshot.lines, filter) {
        snapshot.lines.filter { line ->
            when (filter) {
                1 -> " CLI " in line
                2 -> " APP ACK " in line || " 请求 " in line
                3 -> isWarningLine(line)
                else -> true
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .padding(horizontal = Mc02Dimens.ContentInset, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusBlock(
                text = when {
                    rec.error.isNotEmpty() -> "写入中断"
                    rec.active != null -> "录制中"
                    else -> "只读待机"
                },
                fillColor = when {
                    rec.error.isNotEmpty() -> p.amber
                    rec.active != null -> p.mint
                    else -> p.surfaceRaised
                },
                textColor = if (rec.active == null && rec.error.isEmpty()) p.ink else Color.Black,
                borderColor = if (rec.active == null && rec.error.isEmpty()) p.matrixStrong else null,
                showDot = rec.active != null || rec.error.isNotEmpty()
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${state.linkMode.label}  ·  ${state.telemetryHz} Hz",
                    style = Mc02TextStyles.labelUi,
                    color = p.ink
                )
                Text(
                    text = "CSV ${rec.samples} · EXT ${rec.extFrames} · PICO ${rec.picoFrames}",
                    style = Mc02TextStyles.codeTag,
                    color = p.ink2
                )
            }
        }

        if (rec.error.isNotEmpty()) {
            Text(
                text = rec.error,
                style = Mc02TextStyles.bodyUi,
                color = p.danger,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .padding(horizontal = Mc02Dimens.ContentInset, vertical = 4.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface),
            horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            ToggleKey(
                text = "暂停滚动",
                checked = paused,
                onCheckedChange = { paused = it },
                sublabel = if (paused) "HOLD VIEW" else "LIVE 250MS",
                checkedFill = p.magenta,
                checkedInk = Color.Black,
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "恢复实时",
                onClick = { paused = false },
                sublabel = if (paused) "RESUME LIVE" else "LIVE ACTIVE",
                enabled = paused,
                modifier = Modifier.weight(1f)
            )
        }

        if (onSendCli != null) {
            HorizontalDivider(thickness = hairline, color = p.matrixLine)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .padding(horizontal = Mc02Dimens.ContentInset, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val submitCli = {
                    val cmd = cliInput.trim()
                    if (cmd.isNotEmpty() && state.linkConnected) {
                        onSendCli(cmd)
                        cliInput = ""
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .background(p.surfaceRaised)
                            .border(hairline, p.matrixStrong)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (cliInput.isEmpty()) {
                            Text(
                                text = "无线 CLI [0x05]，例如 rl dump",
                                style = Mc02TextStyles.codeTag,
                                color = p.ink3
                            )
                        }
                        BasicTextField(
                            value = cliInput,
                            onValueChange = { cliInput = it },
                            singleLine = true,
                            enabled = state.linkConnected,
                            textStyle = Mc02TextStyles.codeTag.copy(color = p.ink),
                            cursorBrush = SolidColor(p.cobalt),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { submitCli() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    SecondaryKey(
                        text = "发送",
                        enabled = state.linkConnected && cliInput.isNotBlank(),
                        onClick = submitCli,
                        minHeight = 42.dp
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("rl dump", "can stat", "ds5").forEach { quickCmd ->
                        SegmentedKeyChip(
                            label = quickCmd,
                            selected = false,
                            onClick = { if (state.linkConnected) onSendCli(quickCmd) },
                            minHeight = 36.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            DIAGNOSTIC_FILTERS.forEachIndexed { index, title ->
                SegmentedKeyChip(
                    label = title,
                    selected = filter == index,
                    onClick = { filter = index },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            state = scroll,
            contentPadding = PaddingValues(bottom = Mc02Dimens.PanelGap)
        ) {
            item {
                Panel(
                    index = 1,
                    title = if (paused) "CAN & 0x83 ACK 快照（已冻结）" else "CAN & 0x83 ACK 快照",
                    tag = "CAN // 0x83 ACK"
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .exposedMatrix(
                                cols = 2,
                                rows = 1,
                                lineColor = p.matrixLine,
                                drawOuterBorder = true
                            )
                    ) {
                        MatrixCell(
                            label = "无线帧解析失败",
                            value = snapshot.invalid.toString(),
                            unit = "次",
                            valueColor = if (snapshot.invalid > 0) p.amberInk else p.ink,
                            modifier = Modifier.weight(1f)
                        )
                        MatrixCell(
                            label = "遥测状态",
                            value = if (state.linkConnected) "${state.telemetryHz} Hz" else "离线",
                            unit = state.linkMode.label,
                            valueColor = if (state.linkConnected) p.mintInk else p.ink2,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surfaceRaised)
                            .border(hairline, p.matrixLine)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("0x83 APP ACK", style = Mc02TextStyles.codeTag, color = p.cobaltInk)
                        Text(
                            text = snapshot.ack.ifEmpty { "等待控制器应答" },
                            style = Mc02TextStyles.bodyUi,
                            color = p.ink
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surfaceRaised)
                            .border(hairline, p.matrixLine)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("CAN BUS SNAPSHOT (0x85)", style = Mc02TextStyles.codeTag, color = p.ink3)
                        if (snapshot.buses.isEmpty()) {
                            Text(
                                text = "尚未收到 CAN 快照。仅被动监听 MC02 经 0x85 终端流上报的总线状态。",
                                style = Mc02TextStyles.bodyUi,
                                color = p.ink2
                            )
                        } else {
                            snapshot.buses.forEach { busLine ->
                                Text(
                                    text = busLine,
                                    style = Mc02TextStyles.codeTag,
                                    color = if (isWarningLine(busLine)) p.amberInk else p.ink
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Mc02Dimens.PanelGap)
                        .background(p.surface)
                ) {
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                    PanelHeader(
                        index = "02",
                        title = "只读事件流",
                        tag = "EVENTS // ${rows.size}"
                    )
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                    Text(
                        text = "HH:mm:ss.SSS · 由新到旧 · 被动遥测日志（仅本地保留最近 300 条显示缓冲）",
                        style = Mc02TextStyles.codeTag,
                        color = p.ink3,
                        modifier = Modifier.padding(horizontal = Mc02Dimens.ContentInset, vertical = 8.dp)
                    )
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                }
            }

            if (rows.isEmpty()) {
                item {
                    Text(
                        text = "暂无匹配事件",
                        style = Mc02TextStyles.bodyUi,
                        color = p.ink3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.surface)
                            .padding(Mc02Dimens.ContentInset)
                    )
                    HorizontalDivider(color = p.matrixLine, thickness = hairline)
                }
            }

            items(rows) { line ->
                val timestamp = formatEventTime(line)
                val body = formatEventBody(line)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.surface)
                        .padding(horizontal = Mc02Dimens.ContentInset, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = timestamp,
                        style = Mc02TextStyles.codeTag,
                        color = p.ink3,
                        softWrap = false
                    )
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(
                            text = body,
                            style = Mc02TextStyles.codeTag,
                            color = when {
                                isWarningLine(line) -> p.amberInk
                                " APP ACK " in line || " LINK " in line || " REC " in line || " MARKER " in line -> p.cobaltInk
                                else -> p.ink
                            }
                        )
                    }
                }
                HorizontalDivider(color = p.matrixLine, thickness = hairline)
            }
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun DiagnosticScreen(
    log: DiagnosticLog,
    state: BalanceUiState,
    onRecordings: () -> Unit = {}
) {
    val p = Mc02Theme.palette
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
    ) {
        ModuleIndexBand(
            index = "06",
            title = "全量记录与诊断",
            tag = "DIAGNOSTIC LOG // PASSIVE RX"
        )
        DiagnosticLogPanel(
            log = log,
            state = state,
            modifier = Modifier.weight(1f)
        )
    }
}
