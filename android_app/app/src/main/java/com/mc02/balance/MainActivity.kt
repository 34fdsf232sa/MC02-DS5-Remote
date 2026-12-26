package com.mc02.balance

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mc02.balance.ui.components.VirtualGamepadOverlay
import com.mc02.balance.ui.components.StandupGuideDialog
import com.mc02.balance.ui.screens.GamepadMappingScreen
import com.mc02.balance.ui.screens.LinkAndDs5Screen
import com.mc02.balance.ui.screens.RecordingsScreen
import com.mc02.balance.ui.screens.OscilloscopeScreen
import com.mc02.balance.ui.screens.Pose3dAndLegsScreen
import com.mc02.balance.ui.screens.RlConsoleScreen
import com.mc02.balance.ui.shell.Mc02AdaptiveScaffold
import com.mc02.balance.ui.shell.NAV_TABS
import com.mc02.balance.ui.theme.Mc02BalanceTheme
import com.mc02.balance.ui.theme.Mc02ThemeMode
import com.mc02.balance.viewmodel.BalanceViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: BalanceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0xFF0A0C10.toInt()),
            navigationBarStyle = SystemBarStyle.dark(0xFF0A0C10.toInt())
        )
        setContent {
            val themeMode by viewModel.themeMode.collectAsState()
            val state by viewModel.uiState.collectAsState()

            LaunchedEffect(themeMode) {
                if (themeMode == Mc02ThemeMode.VOID) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(0xFF0A0C10.toInt()),
                        navigationBarStyle = SystemBarStyle.dark(0xFF0A0C10.toInt())
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(
                            0xFFFFFFFF.toInt(),
                            0xFFEAECEF.toInt()
                        ),
                        navigationBarStyle = SystemBarStyle.light(
                            0xFFFFFFFF.toInt(),
                            0xFFEAECEF.toInt()
                        )
                    )
                }
            }

            KeepScreenOnEffect(keepOn = state.linkConnected)

            Mc02BalanceTheme(mode = themeMode) {
                Mc02CompanionApp(viewModel = viewModel, themeMode = themeMode)
            }
        }
    }
}

@Composable
private fun KeepScreenOnEffect(keepOn: Boolean) {
    val activity = LocalContext.current as? Activity
    DisposableEffect(keepOn, activity) {
        val window = activity?.window
        if (keepOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

@Composable
private fun Mc02CompanionApp(viewModel: BalanceViewModel, themeMode: Mc02ThemeMode) {
    val state by viewModel.uiState.collectAsState()
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    val safeTab = currentTab.coerceIn(0, NAV_TABS.lastIndex)

    if (state.virtualPadOpen) {
        VirtualGamepadOverlay(state, viewModel, themeMode = themeMode)
    }
    StandupGuideDialog(state, viewModel)

    Mc02AdaptiveScaffold(
        state = state,
        currentTab = safeTab,
        onSelectTab = { currentTab = it.coerceIn(0, NAV_TABS.lastIndex) },
        onEmergencyStop = viewModel::triggerEmergencyStop,
        onOpenVirtualPad = { viewModel.setVirtualPadOpen(true) },
        onDismissAck = viewModel::dismissAckBanner
    ) {
        when (safeTab) {
            0 -> LinkAndDs5Screen(state = state, viewModel = viewModel)
            1 -> GamepadMappingScreen(state = state, viewModel = viewModel)
            2 -> Pose3dAndLegsScreen(state = state)
            // Scope gets only its 25 Hz slice: unchanged list instance => skipped on 50 Hz telemetry-only frames
            3 -> OscilloscopeScreen(
                scopeSamples = state.scopeSamples,
                scopePaused = state.scopePaused,
                viewModel = viewModel
            )
            4 -> RlConsoleScreen(state = state, viewModel = viewModel)
            5 -> RecordingsScreen(log = viewModel.diagnostics, state = state, viewModel = viewModel)
        }
    }
}
