package com.mc02.balance.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.SectionCard
import com.mc02.balance.ui.components.StatusPill
import com.mc02.balance.ui.theme.AmberWarn
import com.mc02.balance.ui.theme.BgCardElevated
import com.mc02.balance.ui.theme.BgDeep
import com.mc02.balance.ui.theme.BorderSubtle
import com.mc02.balance.ui.theme.CrimsonDanger
import com.mc02.balance.ui.theme.CyanAccent
import com.mc02.balance.ui.theme.EmeraldOk
import com.mc02.balance.ui.theme.TextPrimary
import com.mc02.balance.ui.theme.TextSecondary
import com.mc02.balance.ui.theme.VioletAccent
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import com.mc02.balance.viewmodel.ScopeSample
import kotlin.math.abs
import kotlin.math.max

private data class TraceSpec(
    val label: String,
    val unit: String,
    val color: Color,
    val selector: (ScopeSample) -> Float
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OscilloscopeScreen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val context = LocalContext.current
    var groupIdx by remember { mutableIntStateOf(0) }
    val groupNames = listOf(
        "姿态 Roll/Pitch",
        "左腿髋角与力矩",
        "右腿髋角与力矩",
        "双轮转速与力矩"
    )

    val traces: List<TraceSpec> = when (groupIdx) {
        0 -> listOf(
            TraceSpec("Roll", "deg", CyanAccent) { it.rollDeg },
            TraceSpec("Pitch", "deg", EmeraldOk) { it.pitchDeg },
            TraceSpec("GyroY×10", "0.1r/s", AmberWarn) { it.gyroYRadS * 10f }
        )
        1 -> listOf(
            TraceSpec("q_LF", "rad", CyanAccent) { it.qHipLf },
            TraceSpec("q_LR", "rad", EmeraldOk) { it.qHipLr },
            TraceSpec("τ_LF/10", "10Nm", AmberWarn) { it.tauHipLf * 0.1f },
            TraceSpec("τ_LR/10", "10Nm", VioletAccent) { it.tauHipLr * 0.1f }
        )
        2 -> listOf(
            TraceSpec("q_RF", "rad", CyanAccent) { it.qHipRf },
            TraceSpec("q_RR", "rad", EmeraldOk) { it.qHipRr }
        )
        else -> listOf(
            TraceSpec("dq_L", "rad/s", CyanAccent) { it.dqWheelL },
            TraceSpec("dq_R", "rad/s", EmeraldOk) { it.dqWheelR },
            TraceSpec("τ_WL×5", "0.2Nm", AmberWarn) { it.tauWheelL * 5f },
            TraceSpec("τ_WR×5", "0.2Nm", CrimsonDanger) { it.tauWheelR * 5f }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionCard(
            title = "实时多通道数字示波器 (最近 ~10 秒滚动窗口)",
            subtitle = "支持冻结波形查看瞬态过坎响应，或一键导出全量 14 通道 CSV 供 Python / PlotJuggler 离线复盘。"
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                groupNames.forEachIndexed { idx, name ->
                    val selected = idx == groupIdx
                    Box(
                        modifier = Modifier
                            .background(if (selected) CyanAccent else BgCardElevated, RoundedCornerShape(8.dp))
                            .border(1.dp, if (selected) CyanAccent else BorderSubtle, RoundedCornerShape(8.dp))
                            .clickable { groupIdx = idx }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = name,
                            color = if (selected) Color.Black else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Legend + latest values
            val latest = state.scopeSamples.lastOrNull()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                traces.forEach { tr ->
                    val v = latest?.let(tr.selector) ?: 0f
                    StatusPill(
                        text = "${tr.label}: %+.2f %s".format(v, tr.unit),
                        color = tr.color
                    )
                }
            }

            // Waveform Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .background(BgDeep, RoundedCornerShape(12.dp))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
            ) {
                val samples = state.scopeSamples
                Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                    val w = size.width
                    val h = size.height
                    val midY = h * 0.5f

                    // Grid lines
                    for (r in 0..4) {
                        val y = h * (r / 4f)
                        drawLine(
                            color = if (r == 2) BorderSubtle else BorderSubtle.copy(alpha = 0.45f),
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = if (r == 2) 2f else 1f
                        )
                    }
                    for (c in 0..5) {
                        val x = w * (c / 5f)
                        drawLine(
                            color = BorderSubtle.copy(alpha = 0.40f),
                            start = Offset(x, 0f),
                            end = Offset(x, h),
                            strokeWidth = 1f
                        )
                    }

                    if (samples.size >= 2) {
                        var maxAbs = 0.5f
                        for (s in samples) {
                            for (tr in traces) {
                                maxAbs = max(maxAbs, abs(tr.selector(s)))
                            }
                        }
                        maxAbs *= 1.15f

                        val stepX = w / (BalanceViewModel.MAX_SCOPE_SAMPLES - 1).coerceAtLeast(1)
                        val startIdxOffset = BalanceViewModel.MAX_SCOPE_SAMPLES - samples.size

                        for (tr in traces) {
                            val path = Path()
                            samples.forEachIndexed { idx, sample ->
                                val x = (startIdxOffset + idx) * stepX
                                val norm = (tr.selector(sample) / maxAbs).coerceIn(-1f, 1f)
                                val y = midY - norm * (h * 0.46f)
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = tr.color,
                                style = Stroke(width = 2.6f)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = viewModel::toggleScopePaused,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.scopePaused) EmeraldOk else AmberWarn,
                        contentColor = Color.Black
                    )
                ) {
                    Text(if (state.scopePaused) "继续采样" else "暂停冻结波形", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = viewModel::resetScope,
                    modifier = Modifier.weight(0.8f)
                ) {
                    Text("清屏")
                }

                OutlinedButton(
                    onClick = {
                        val csv = viewModel.exportScopeCsv()
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "MC02_RL_Scope_${System.currentTimeMillis()}.csv")
                            putExtra(Intent.EXTRA_TEXT, csv)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "导出示波器 CSV 数据"))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("导出 CSV", color = CyanAccent)
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
