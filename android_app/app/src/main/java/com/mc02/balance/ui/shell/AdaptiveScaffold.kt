package com.mc02.balance.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.mc02.balance.ui.components.LocalOrbitHeaderStatus
import com.mc02.balance.ui.components.OrbitHeaderStatus
import com.mc02.balance.ui.components.SafetyTopBar
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.SafetyTopBarUiState
import kotlinx.coroutines.flow.StateFlow

enum class Mc02WidthClass {
    COMPACT,  // < 600.dp (portrait phone)
    MEDIUM,   // 600..839.dp (landscape phone / foldable)
    EXPANDED  // >= 840.dp (tablet / wide display)
}

val LocalMc02WidthClass = staticCompositionLocalOf { Mc02WidthClass.COMPACT }

/**
 * Responsive MATRIX // VOID shell using [BoxWithConstraints] (zero extra window-size-class deps):
 * - COMPACT: 1-row [SafetyTopBar] + bottom [IndexedDock] (hidden when IME visible).
 * - MEDIUM / EXPANDED: compact [SafetyTopBar] + left [IndexedNavRail] (hidden when IME visible).
 * Top bar collects [topBarStateFlow] at leaf scope so [IndexedDock] never recomposes on telemetry.
 */
@Composable
fun Mc02AdaptiveScaffold(
    topBarStateFlow: StateFlow<SafetyTopBarUiState>,
    orbitHeaderStatusFlow: StateFlow<OrbitHeaderStatus>,
    currentTab: Int,
    onSelectTab: (Int) -> Unit,
    onEmergencyStop: () -> Unit,
    onOpenVirtualPad: () -> Unit,
    onDismissAck: () -> Unit,
    onDismissDs5DropAlert: () -> Unit = {},
    content: @Composable (Mc02WidthClass) -> Unit
) {
    val p = Mc02Theme.palette
    // Discrete 0-Hz header status (never emits on 50 Hz float telemetry)
    val orbitStatus by orbitHeaderStatusFlow.collectAsState()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
    ) {
        val widthClass = when {
            maxWidth >= 840.dp -> Mc02WidthClass.EXPANDED
            maxWidth >= 600.dp -> Mc02WidthClass.MEDIUM
            else -> Mc02WidthClass.COMPACT
        }

        CompositionLocalProvider(
            LocalMc02WidthClass provides widthClass,
            LocalOrbitHeaderStatus provides orbitStatus
        ) {
            if (widthClass == Mc02WidthClass.COMPACT) {
                Scaffold(
                    modifier = Modifier.imePadding(),
                    containerColor = p.bg,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        val topBarState by topBarStateFlow.collectAsState()
                        SafetyTopBar(
                            state = topBarState,
                            onEmergencyStop = onEmergencyStop,
                            onDismissAck = onDismissAck,
                            onDismissDs5DropAlert = onDismissDs5DropAlert,
                            onOpenVirtualPad = onOpenVirtualPad,
                            compact = false
                        )
                    },
                    bottomBar = {
                        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                        if (!imeVisible) {
                            IndexedDock(
                                tabs = NAV_TABS,
                                currentTab = currentTab,
                                onSelect = onSelectTab
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        content(widthClass)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(p.bg)
                        .imePadding()
                ) {
                    val topBarState by topBarStateFlow.collectAsState()
                    SafetyTopBar(
                        state = topBarState,
                        onEmergencyStop = onEmergencyStop,
                        onDismissAck = onDismissAck,
                        onDismissDs5DropAlert = onDismissDs5DropAlert,
                        onOpenVirtualPad = onOpenVirtualPad,
                        compact = true
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                        if (!imeVisible) {
                            IndexedNavRail(
                                tabs = NAV_TABS,
                                currentTab = currentTab,
                                onSelect = onSelectTab,
                                showEnLabel = widthClass == Mc02WidthClass.EXPANDED
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            content(widthClass)
                        }
                    }
                }
            }
        }
    }
}
