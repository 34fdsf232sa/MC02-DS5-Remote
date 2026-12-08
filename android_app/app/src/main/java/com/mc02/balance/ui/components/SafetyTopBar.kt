package com.mc02.balance.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.transport.LinkMode
import com.mc02.balance.ui.theme.AmberWarn
import com.mc02.balance.ui.theme.BgCard
import com.mc02.balance.ui.theme.BgCardElevated
import com.mc02.balance.ui.theme.BorderSubtle
import com.mc02.balance.ui.theme.CrimsonDanger
import com.mc02.balance.ui.theme.CyanAccent
import com.mc02.balance.ui.theme.EmeraldOk
import com.mc02.balance.ui.theme.TextPrimary
import com.mc02.balance.ui.theme.TextSecondary
import com.mc02.balance.viewmodel.BalanceUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SafetyTopBar(
    state: BalanceUiState,
    onEmergencyStop: () -> Unit
) {
    val t = state.telemetry
    val linkColor = when {
        !state.linkConnected -> TextSecondary
        state.linkMode == LinkMode.DEMO_SIM -> AmberWarn
        else -> EmeraldOk
    }
    val modeColor = when {
        t.rlMode == 3 || t.rlFault != 0 -> CrimsonDanger
        t.isArmed && (t.rlMode == 1 || t.rlMode == 2) -> EmeraldOk
        t.isArmed -> AmberWarn
        else -> CyanAccent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCard)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "MC02 轮腿调参台",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    StatusPill(
                        text = if (state.linkConnected) "${state.linkMode.label} ${state.telemetryHz}Hz" else "未连接",
                        color = linkColor
                    )
                }

                FlowRow(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusPill(
                        text = if (t.isArmed) "ARMED: ${BridgeProtocol.rlModeName(t.rlMode).substringBefore(' ')}" else "LOCKED 安全态",
                        color = modeColor
                    )
                    StatusPill(
                        text = "内环 ${t.loopHz}Hz · AI ${t.inferLastUs}µs",
                        color = if (t.loopHz >= 450) CyanAccent else TextSecondary
                    )
                    StatusPill(
                        text = "增益 ${t.torqueScalePct}% · ${t.maxMotorTempC}°C",
                        color = if (t.maxMotorTempC >= 70) CrimsonDanger else TextSecondary
                    )
                    if (t.rlFault != 0) {
                        StatusPill(
                            text = "故障: ${BridgeProtocol.rlFaultName(t.rlFault)}",
                            color = CrimsonDanger
                        )
                    }
                }
            }

            Button(
                onClick = onEmergencyStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CrimsonDanger,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "急停",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "E-STOP",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (state.lastAckBanner.isNotBlank()) {
            val bannerColor = if (state.lastAckSuccess) EmeraldOk else AmberWarn
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgCardElevated, RoundedCornerShape(8.dp))
                    .border(1.dp, bannerColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = state.lastAckBanner,
                    color = bannerColor,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun SectionCard(
    title: String,
    subtitle: String? = null,
    accent: Color = CyanAccent,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCard, RoundedCornerShape(14.dp))
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
        content()
    }
}
