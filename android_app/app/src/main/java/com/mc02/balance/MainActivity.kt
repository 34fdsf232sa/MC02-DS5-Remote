package com.mc02.balance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.SafetyTopBar
import com.mc02.balance.ui.screens.CalibrationWizardScreen
import com.mc02.balance.ui.screens.LinkAndDs5Screen
import com.mc02.balance.ui.screens.OscilloscopeScreen
import com.mc02.balance.ui.screens.Pose3dAndLegsScreen
import com.mc02.balance.ui.screens.RlConsoleScreen
import com.mc02.balance.ui.theme.BgCard
import com.mc02.balance.ui.theme.BgDeep
import com.mc02.balance.ui.theme.Mc02BalanceTheme
import com.mc02.balance.viewmodel.BalanceViewModel

private data class NavTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private val viewModel: BalanceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

    val tabs = listOf(
        NavTab("链路手柄", Icons.Filled.SportsEsports),
        NavTab("首次校准", Icons.Filled.Build),
        NavTab("3D姿态", Icons.Filled.Explore),
        NavTab("示波器", Icons.Filled.Timeline),
        NavTab("RL控制台", Icons.Filled.Tune)
    )

    Scaffold(
        containerColor = BgDeep,
        topBar = {
            SafetyTopBar(
                state = state,
                onEmergencyStop = viewModel::triggerEmergencyStop
            )
        },
        bottomBar = {
            NavigationBar(containerColor = BgCard) {
                tabs.forEachIndexed { idx, tab ->
                    NavigationBarItem(
                        selected = currentTab == idx,
                        onClick = { currentTab = idx },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                        label = { Text(text = tab.label, fontSize = 11.sp, maxLines = 1) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                when (currentTab) {
                    0 -> LinkAndDs5Screen(state = state, viewModel = viewModel)
                    1 -> CalibrationWizardScreen(state = state, viewModel = viewModel)
                    2 -> Pose3dAndLegsScreen(state = state)
                    3 -> OscilloscopeScreen(state = state, viewModel = viewModel)
                    4 -> RlConsoleScreen(state = state, viewModel = viewModel)
                }
            }
        }
    }
}
