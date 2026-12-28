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
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.mc02.balance.ui.components.CalibrationWizardDialog
import com.mc02.balance.ui.components.StandupGuideDialog
import com.mc02.balance.ui.components.VirtualGamepadOverlay
import com.mc02.balance.ui.screens.GamepadMappingScreen
import com.mc02.balance.ui.screens.LinkAndDs5Screen
import com.mc02.balance.ui.screens.OscilloscopeScreen
import com.mc02.balance.ui.screens.Pose3dAndLegsScreen
import com.mc02.balance.ui.screens.RecordingsScreen
import com.mc02.balance.ui.screens.RlConsoleScreen
import com.mc02.balance.ui.shell.Mc02AdaptiveScaffold
import com.mc02.balance.ui.theme.Mc02BalanceTheme
import com.mc02.balance.ui.theme.Mc02ThemeMode
import com.mc02.balance.viewmodel.BalanceViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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
            val linkConnected by remember(viewModel) {
                viewModel.safetyGateState.map { it.linkConnected }.distinctUntilChanged()
            }.collectAsState(initial = false)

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

@Composable
private fun Mc02CompanionApp(viewModel: BalanceViewModel, themeMode: Mc02ThemeMode) {
    // Strictly collect ONLY pure navigation state here — 50 Hz telemetry never recomposes the nav tree or closes modals.
    val nav by viewModel.navState.collectAsState()

    if (nav.virtualPadOpen) {
        val padState by viewModel.uiState.collectAsState()
        VirtualGamepadOverlay(padState, viewModel, themeMode = themeMode)
    }
    if (nav.standupGuideOpen) {
        val guideState by viewModel.uiState.collectAsState()
        StandupGuideDialog(guideState, viewModel)
    }
    if (nav.calibrationWizardOpen) {
        CalibrationWizardDialog(viewModel = viewModel)
    }

    Mc02AdaptiveScaffold(
        safetyGateFlow = viewModel.safetyGateState,
        currentTab = nav.currentTab,
        onSelectTab = viewModel::selectTab,
        onEmergencyStop = viewModel::triggerEmergencyStop,
        onOpenVirtualPad = { viewModel.setVirtualPadOpen(true) },
        onDismissAck = viewModel::dismissAckBanner
    ) {
        when (nav.currentTab) {
            0 -> {
                val linkState by viewModel.uiState.collectAsState()
                LinkAndDs5Screen(state = linkState, viewModel = viewModel)
            }
            1 -> {
                val mapState by viewModel.uiState.collectAsState()
                GamepadMappingScreen(state = mapState, viewModel = viewModel)
            }
            2 -> {
                val baseState by viewModel.uiState.collectAsState()
                val pose by viewModel.livePoseState.collectAsState()
                Pose3dAndLegsScreen(
                    state = baseState.copy(
                        linkConnected = pose.linkConnected,
                        linkMode = pose.linkMode,
                        lastTelemetryEpochMs = pose.lastTelemetryEpochMs,
                        isTelemetryStale = pose.isTelemetryStale,
                        telemetry = pose.telemetry,
                        telemetryExt = pose.telemetryExt,
                        hasTelemetryExt = pose.hasTelemetryExt,
                        leftLegPose = pose.leftLegPose,
                        rightLegPose = pose.rightLegPose
                    )
                )
            }
            3 -> {
                val scope by viewModel.scopeState.collectAsState()
                OscilloscopeScreen(
                    scopeSamples = scope.scopeSamples,
                    scopePaused = scope.scopePaused,
                    viewModel = viewModel
                )
            }
            4 -> RlConsoleScreen(viewModel = viewModel)
            5 -> {
                val recState by viewModel.uiState.collectAsState()
                RecordingsScreen(log = viewModel.diagnostics, state = recState, viewModel = viewModel)
            }
        }
    }
}
