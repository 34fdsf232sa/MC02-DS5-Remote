package com.mc02.balance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.SafetyTopBar
import com.mc02.balance.ui.screens.CalibrationWizardScreen
import com.mc02.balance.ui.screens.LinkAndDs5Screen
import com.mc02.balance.ui.screens.OscilloscopeScreen
import com.mc02.balance.ui.screens.Pose3dAndLegsScreen
import com.mc02.balance.ui.screens.RlConsoleScreen
import com.mc02.balance.ui.theme.BgCell
import com.mc02.balance.ui.theme.BgPanel
import com.mc02.balance.ui.theme.BgVoid
import com.mc02.balance.ui.theme.BorderHairline
import com.mc02.balance.ui.theme.InkMuted
import com.mc02.balance.ui.theme.InkPrimary
import com.mc02.balance.ui.theme.InkSecondary
import com.mc02.balance.ui.theme.Mc02BalanceTheme
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.SignalCyan
import com.mc02.balance.viewmodel.BalanceViewModel

private data class NavTab(
    val index: String,
    val label: String,
    val icon: ImageVector
)

// Hoisted: a stable instance keeps the bottom dock skippable during 50 Hz telemetry recompositions.
private val NAV_TABS = listOf(
    NavTab("01", "链路", Icons.Filled.SportsEsports),
    NavTab("02", "校准", Icons.Filled.Build),
    NavTab("03", "姿态", Icons.Filled.Explore),
    NavTab("04", "示波", Icons.Filled.Timeline),
    NavTab("05", "RL", Icons.Filled.Tune)
)

class MainActivity : ComponentActivity() {
    private val viewModel: BalanceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0xFF090C10.toInt()),
            navigationBarStyle = SystemBarStyle.dark(0xFF11151C.toInt())
        )
        setContent {
            Mc02BalanceTheme {
                Mc02CompanionApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun Mc02CompanionApp(viewModel: BalanceViewModel) {
    val state by viewModel.uiState.collectAsState()
    var currentTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        // imePadding: targetSdk 35 edge-to-edge no longer auto-resizes for the Wi-Fi host keyboard
        modifier = Modifier.imePadding(),
        containerColor = BgVoid,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SafetyTopBar(
                state = state,
                onEmergencyStop = viewModel::triggerEmergencyStop,
                onDismissAck = viewModel::dismissAckBanner
            )
        },
        bottomBar = {
            // IME visibility is read inside this slot only, so keyboard animation frames never recompose the screens.
            val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            if (!imeVisible) {
                IndexedBottomDock(
                    tabs = NAV_TABS,
                    currentTab = currentTab,
                    onSelect = { currentTab = it }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                0 -> LinkAndDs5Screen(state = state, viewModel = viewModel)
                1 -> CalibrationWizardScreen(state = state, viewModel = viewModel)
                2 -> Pose3dAndLegsScreen(state = state)
                // Scope gets only its 25 Hz slice: unchanged list instance => skipped on 50 Hz telemetry-only frames
                3 -> OscilloscopeScreen(
                    scopeSamples = state.scopeSamples,
                    scopePaused = state.scopePaused,
                    viewModel = viewModel
                )
                4 -> RlConsoleScreen(state = state, viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun IndexedBottomDock(
    tabs: List<NavTab>,
    currentTab: Int,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgPanel)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 1.dp, color = BorderHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val selected = currentTab == idx
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .background(if (selected) BgCell else Color.Transparent)
                        .semantics { role = Role.Tab; this.selected = selected }
                        .clickable { onSelect(idx) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 2.dp Swiss top active indicator bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (selected) SignalCyan else Color.Transparent)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = if (selected) SignalCyan else InkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = tab.index,
                                color = if (selected) SignalCyan else InkMuted,
                                style = Mc02TextStyles.indexTag.copy(fontSize = 10.sp)
                            )
                        }
                        Text(
                            text = tab.label,
                            color = if (selected) InkPrimary else InkSecondary,
                            style = Mc02TextStyles.labelUi.copy(fontSize = 11.sp),
                            maxLines = 1,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }
            }
        }
    }
}
