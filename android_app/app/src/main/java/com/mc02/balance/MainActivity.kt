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
            statusBarStyle = SystemBarStyle.dark(0xFF121316.toInt()),
            navigationBarStyle = SystemBarStyle.dark(0xFF050505.toInt())
        )
        setContent {
            val themeMode by viewModel.themeMode.collectAsState()
            val linkConnected by viewModel.linkConnectedFlow.collectAsState()

            LaunchedEffect(themeMode) {
                if (themeMode == Mc02ThemeMode.VOID) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(0xFF121316.toInt()),
                        navigationBarStyle = SystemBarStyle.dark(0xFF050505.toInt())
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(
                            0xFFFFFFFF.toInt(),
                            0xFFEFF1F5.toInt()
                        ),
                        navigationBarStyle = SystemBarStyle.light(
                            0xFFFFFFFF.toInt(),
                            0xFFEFF1F5.toInt()
                        )
                    )
                }
            }

            KeepScreenOnEffect(keepOn = linkConnected)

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

/**
 * Root navigation shell collects ONLY 0-Hz [NavUiState] so 50 Hz 0x82 telemetry
 * never recomposes navigation tabs, modal visibility, or menu taps.
 */
@Composable
private fun Mc02CompanionApp(viewModel: BalanceViewModel, themeMode: Mc02ThemeMode) {
    val nav by viewModel.navState.collectAsState()
    val safeTab = nav.currentTab.coerceIn(0, NAV_TABS.lastIndex)

    if (nav.virtualPadOpen) {
        VirtualPadLeafHost(viewModel = viewModel, themeMode = themeMode)
    }
    if (nav.standupGuideOpen) {
        StandupGuideLeafHost(viewModel = viewModel)
    }

    Mc02AdaptiveScaffold(
        topBarStateFlow = viewModel.topBarState,
        orbitHeaderStatusFlow = viewModel.orbitHeaderStatus,
        currentTab = safeTab,
        onSelectTab = viewModel::selectTab,
        onEmergencyStop = viewModel::triggerEmergencyStop,
        onOpenVirtualPad = { viewModel.setVirtualPadOpen(true) },
        onDismissAck = viewModel::dismissAckBanner,
        onDismissDs5DropAlert = viewModel::dismissDs5BtDropAlert
    ) {
        when (safeTab) {
            0 -> {
                val state by viewModel.displayState.collectAsState()
                LinkAndDs5Screen(state = state, viewModel = viewModel)
            }
            1 -> {
                val state by viewModel.displayState.collectAsState()
                GamepadMappingScreen(state = state, viewModel = viewModel)
            }
            2 -> {
                val state by viewModel.uiState.collectAsState()
                Pose3dAndLegsScreen(state = state)
            }
            3 -> {
                val state by viewModel.uiState.collectAsState()
                OscilloscopeScreen(
                    scopeSamples = state.scopeSamples,
                    scopePaused = state.scopePaused,
                    viewModel = viewModel
                )
            }
            4 -> {
                val state by viewModel.displayState.collectAsState()
                RlConsoleScreen(state = state, nav = nav, viewModel = viewModel)
            }
            5 -> {
                val state by viewModel.displayState.collectAsState()
                RecordingsScreen(log = viewModel.diagnostics, state = state, viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun VirtualPadLeafHost(viewModel: BalanceViewModel, themeMode: Mc02ThemeMode) {
    val state by viewModel.uiState.collectAsState()
    VirtualGamepadOverlay(state, viewModel, themeMode = themeMode)
}

@Composable
private fun StandupGuideLeafHost(viewModel: BalanceViewModel) {
    val nav by viewModel.navState.collectAsState()
    val state by viewModel.displayState.collectAsState()
    StandupGuideDialog(state = state, nav = nav, viewModel = viewModel)
}
