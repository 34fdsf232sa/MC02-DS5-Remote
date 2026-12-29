package com.mc02.balance.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mc02.balance.keymap.AxisBinding
import com.mc02.balance.keymap.ConflictSeverity
import com.mc02.balance.keymap.Ds5Button
import com.mc02.balance.keymap.GamepadProfile
import com.mc02.balance.keymap.PhysicalAxisSource
import com.mc02.balance.keymap.RobotAction
import com.mc02.balance.keymap.RobotAxis
import com.mc02.balance.keymap.TeamKeymapPresets
import com.mc02.balance.keymap.formatButtonMask
import com.mc02.balance.protocol.BridgeProtocol
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.ui.components.BidirectionalGauge
import com.mc02.balance.ui.components.DangerKey
import com.mc02.balance.ui.components.FaderCapHalfWidth
import com.mc02.balance.ui.components.HairlineFader
import com.mc02.balance.ui.components.InstrumentViewport
import com.mc02.balance.ui.components.InterlockStrip
import com.mc02.balance.ui.components.MatrixCell
import com.mc02.balance.ui.components.Mc02Haptics
import com.mc02.balance.ui.components.MicroAccentKind
import com.mc02.balance.ui.components.ModuleIndexBand
import com.mc02.balance.ui.components.Panel
import com.mc02.balance.ui.components.PressInvertIndication
import com.mc02.balance.ui.components.PrimaryKey
import com.mc02.balance.ui.components.ScaleTickLabels
import com.mc02.balance.ui.components.SecondaryKey
import com.mc02.balance.ui.components.SegmentedKeyChip
import com.mc02.balance.ui.components.StatusBlock
import com.mc02.balance.ui.components.ToggleKey
import com.mc02.balance.ui.components.exposedMatrix
import com.mc02.balance.ui.shell.LocalMc02WidthClass
import com.mc02.balance.ui.shell.Mc02WidthClass
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme
import com.mc02.balance.viewmodel.BalanceUiState
import com.mc02.balance.viewmodel.BalanceViewModel
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun GamepadMappingScreen(
    state: BalanceUiState,
    viewModel: BalanceViewModel
) {
    val p = Mc02Theme.palette
    val widthClass = LocalMc02WidthClass.current
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver

    val profiles by viewModel.keymapProfiles.collectAsState()
    val active by viewModel.activeKeymapProfile.collectAsState()
    val activeHash = remember(active) { active.computeHash() }
    val conflicts = remember(active) { active.detectConflicts() }
    val hasErrorConflict = conflicts.any { it.severity == ConflictSeverity.ERROR }

    var persistToFlash by remember(active.id) { mutableStateOf(active.persistToFlash) }
    LaunchedEffect(active.persistToFlash) {
        persistToFlash = active.persistToFlash
    }

    var localSyncNotice by remember { mutableStateOf<String?>(null) }

    // Seamless auto-clone when editing a built-in preset so presets are never mutated directly
    fun applyProfileMutation(mutate: (GamepadProfile) -> GamepadProfile) {
        val current = viewModel.activeKeymapProfile.value
        val base = if (current.isBuiltIn) {
            viewModel.cloneKeymapAsCustom(current.id, "${current.name} (自定义)")
        } else {
            current
        }
        val saved = viewModel.saveCustomKeymap(mutate(base))
        if (viewModel.activeKeymapProfile.value.id != saved.id) {
            viewModel.selectKeymapProfile(saved.id)
        }
    }

    // Dialog states
    var cloneDialogSource by remember { mutableStateOf<GamepadProfile?>(null) }
    var renameTarget by remember { mutableStateOf<GamepadProfile?>(null) }
    var resetTarget by remember { mutableStateOf<GamepadProfile?>(null) }
    var pasteImportDialogVisible by remember { mutableStateOf(false) }

    // SAF JSON export/import launchers
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val current = viewModel.activeKeymapProfile.value
        val json = viewModel.exportKeymapJson(current.id).orEmpty().ifBlank {
            GamepadProfile.toJson(current)
        }
        val result = runCatching {
            resolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("无法打开输出流")
        }
        localSyncNotice = result.fold(
            onSuccess = { "已导出「${current.name}」JSON 配置" },
            onFailure = { "导出 JSON 失败: ${it.message ?: "未知错误"}" }
        )
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val readResult = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("无法读取所选文件")
        }
        readResult.fold(
            onSuccess = { raw ->
                val parseCheck = runCatching { GamepadProfile.fromJson(raw) }
                parseCheck.fold(
                    onSuccess = { parsed ->
                        viewModel.importKeymapJson(raw)
                        localSyncNotice = "已导入 JSON 映射「${parsed.name}」"
                    },
                    onFailure = { err ->
                        localSyncNotice = "JSON 格式校验失败: ${err.message ?: "格式非法"}"
                    }
                )
            },
            onFailure = { err ->
                localSyncNotice = "读取 JSON 文件失败: ${err.message ?: "未知错误"}"
            }
        )
    }

    // Clone Dialog (0px)
    cloneDialogSource?.let { source ->
        NamePromptDialog(
            title = "克隆为自定义方案",
            subtitle = "源预设: ${source.name} (0x%04X)".format(source.computeHash()),
            initialValue = "${source.name} (自定义)",
            confirmLabel = "创建并启用",
            onDismiss = { cloneDialogSource = null },
            onConfirm = { newName ->
                viewModel.cloneKeymapAsCustom(source.id, newName.trim().ifEmpty { "${source.name} 副本" })
                cloneDialogSource = null
            }
        )
    }

    // Rename Dialog (0px)
    renameTarget?.let { target ->
        NamePromptDialog(
            title = "重命名自定义方案",
            subtitle = "ID: ${target.id}",
            initialValue = target.name,
            confirmLabel = "保存名称",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                val trimmed = newName.trim()
                if (trimmed.isNotEmpty()) {
                    viewModel.saveCustomKeymap(target.copy(name = trimmed))
                }
                renameTarget = null
            }
        )
    }

    // Reset-to-preset Dialog (0px)
    resetTarget?.let { target ->
        ResetPresetDialog(
            target = target,
            onDismiss = { resetTarget = null },
            onSelectPreset = { preset ->
                viewModel.resetCustomKeymapFromPreset(target.id, preset.presetId)
                resetTarget = null
            }
        )
    }

    // Paste JSON Import Fallback Dialog (0px)
    if (pasteImportDialogVisible) {
        PasteJsonImportDialog(
            onDismiss = { pasteImportDialogVisible = false },
            onOpenFilePicker = {
                pasteImportDialogVisible = false
                importJsonLauncher.launch(arrayOf("application/json", "text/*"))
            },
            onImportJson = { raw ->
                viewModel.importKeymapJson(raw)
                localSyncNotice = "已从粘贴文本导入键位配置"
                pasteImportDialogVisible = false
            }
        )
    }

    val onLatchModeChange: (Boolean) -> Unit = { latch ->
        applyProfileMutation { it.copy(deadmanLatchMode = latch) }
    }
    val onSetStickDeadzone: (Boolean, Int) -> Unit = { isRightStick, deadzonePct ->
        val clamped = deadzonePct.coerceIn(0, 40)
        val targets = if (isRightStick) {
            setOf(PhysicalAxisSource.RX, PhysicalAxisSource.RY)
        } else {
            setOf(PhysicalAxisSource.LX, PhysicalAxisSource.LY)
        }
        applyProfileMutation { prof ->
            val updated = prof.axes.map { axis ->
                if (axis.source in targets) axis.copy(deadzonePct = clamped) else axis
            }
            prof.copy(axes = updated)
        }
    }
    val onCommitAxis: (Int, AxisBinding) -> Unit = { axisIdx, updated ->
        applyProfileMutation { prof ->
            val nextAxes = prof.axes.toMutableList()
            while (nextAxes.size < RobotAxis.COUNT) {
                nextAxes += AxisBinding(PhysicalAxisSource.NONE, false, 0, 0, 0)
            }
            nextAxes[axisIdx] = updated
            prof.copy(axes = nextAxes)
        }
    }
    val onCommitActionMask: (Int, Int) -> Unit = { actionIdx, newMask ->
        applyProfileMutation { prof ->
            val nextMasks = prof.actionMasks.toMutableList()
            while (nextMasks.size < RobotAction.COUNT) {
                nextMasks += 0
            }
            nextMasks[actionIdx] = newMask and 0xFFFF
            prof.copy(actionMasks = nextMasks)
        }
    }
    val onPersistToFlashChange: (Boolean) -> Unit = { checked ->
        persistToFlash = checked
        if (!active.isBuiltIn) {
            viewModel.saveCustomKeymap(active.copy(persistToFlash = checked))
        }
    }
    val onExportJsonClick: () -> Unit = {
        exportJsonLauncher.launch("${active.id}_%04x.json".format(activeHash))
    }
    val onImportFileClick: () -> Unit = {
        importJsonLauncher.launch(arrayOf("application/json", "text/*"))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
    ) {
        ModuleIndexBand(
            index = "02",
            title = "手柄映射与预设",
            tag = "DS5 KEYMAP // 6-AXIS // 12-ACTION // 0x04",
            microAccent = MicroAccentKind.DOT_ARRAY
        )

        if (widthClass == Mc02WidthClass.COMPACT) {
            Column(verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)) {
                ProfileAndPresetsPanel(
                    state = state,
                    profiles = profiles,
                    active = active,
                    activeHash = activeHash,
                    onSelectProfile = { viewModel.selectKeymapProfile(it) },
                    onCloneClick = { cloneDialogSource = active },
                    onRenameClick = { renameTarget = it },
                    onResetClick = { resetTarget = it },
                    onDeleteConfirm = { viewModel.deleteCustomKeymap(it.id) },
                    onLatchModeChange = onLatchModeChange
                )
                DualSenseSchematicPanel(
                    bs = state.bridgeStatus,
                    active = active,
                    onSetStickDeadzone = onSetStickDeadzone
                )
                AxisCurvesPanel(
                    active = active,
                    bs = state.bridgeStatus,
                    onCommitAxis = onCommitAxis
                )
                ActionBindingsPanel(
                    active = active,
                    bs = state.bridgeStatus,
                    conflicts = conflicts,
                    onCommitActionMask = onCommitActionMask
                )
                PicoSyncAndJsonPanel(
                    state = state,
                    active = active,
                    activeHash = activeHash,
                    hasErrorConflict = hasErrorConflict,
                    persistToFlash = persistToFlash,
                    localSyncNotice = localSyncNotice,
                    onPersistToFlashChange = onPersistToFlashChange,
                    onPushToPico = { viewModel.pushActiveKeymapToPico(persistToFlash) },
                    onRequestFromPico = { viewModel.requestPicoKeymap() },
                    onExportJson = onExportJsonClick,
                    onImportFile = onImportFileClick,
                    onOpenPasteImport = { pasteImportDialogVisible = true }
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Mc02Dimens.ContentInset),
                horizontalArrangement = Arrangement.spacedBy(Mc02Dimens.ContentInset),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(0.42f),
                    verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                ) {
                    ProfileAndPresetsPanel(
                        state = state,
                        profiles = profiles,
                        active = active,
                        activeHash = activeHash,
                        onSelectProfile = { viewModel.selectKeymapProfile(it) },
                        onCloneClick = { cloneDialogSource = active },
                        onRenameClick = { renameTarget = it },
                        onResetClick = { resetTarget = it },
                        onDeleteConfirm = { viewModel.deleteCustomKeymap(it.id) },
                        onLatchModeChange = onLatchModeChange
                    )
                    DualSenseSchematicPanel(
                    bs = state.bridgeStatus,
                    active = active,
                    onSetStickDeadzone = onSetStickDeadzone
                )
                    PicoSyncAndJsonPanel(
                        state = state,
                        active = active,
                        activeHash = activeHash,
                        hasErrorConflict = hasErrorConflict,
                        persistToFlash = persistToFlash,
                        localSyncNotice = localSyncNotice,
                        onPersistToFlashChange = onPersistToFlashChange,
                        onPushToPico = { viewModel.pushActiveKeymapToPico(persistToFlash) },
                        onRequestFromPico = { viewModel.requestPicoKeymap() },
                        onExportJson = onExportJsonClick,
                        onImportFile = onImportFileClick,
                        onOpenPasteImport = { pasteImportDialogVisible = true }
                    )
                }
                Column(
                    modifier = Modifier.weight(0.58f),
                    verticalArrangement = Arrangement.spacedBy(Mc02Dimens.PanelGap)
                ) {
                    AxisCurvesPanel(
                        active = active,
                        bs = state.bridgeStatus,
                        onCommitAxis = onCommitAxis
                    )
                    ActionBindingsPanel(
                        active = active,
                        bs = state.bridgeStatus,
                        conflicts = conflicts,
                        onCommitActionMask = onCommitActionMask
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(Mc02Dimens.PanelGap))
    }
}

// =============================================================================
// Panel 01: 方案管理与战队预设
// =============================================================================

@Composable
private fun ProfileAndPresetsPanel(
    state: BalanceUiState,
    profiles: List<GamepadProfile>,
    active: GamepadProfile,
    activeHash: Int,
    onSelectProfile: (String) -> Unit,
    onCloneClick: () -> Unit,
    onRenameClick: (GamepadProfile) -> Unit,
    onResetClick: (GamepadProfile) -> Unit,
    onDeleteConfirm: (GamepadProfile) -> Unit,
    onLatchModeChange: (Boolean) -> Unit
) {
    val p = Mc02Theme.palette
    val customProfiles = remember(profiles) { profiles.filter { !it.isBuiltIn } }
    var confirmDeleteId by rememberSaveable { mutableStateOf<String?>(null) }

    Panel(
        index = 1,
        title = "方案管理与战队预设",
        tag = "PRESET 0..4 // CUSTOM",
        subtitle = "内置 5 套 RM 强队只读基线；编辑任意轴曲线或动作按键将自动克隆为自定义方案。"
    ) {
        // Active Profile Banner
        val picoHash = state.lastPicoKeymapHash
        val picoMatches = picoHash != null && picoHash == activeHash
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.cobalt)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBlock(
                    text = active.teamTag,
                    fillColor = if (active.isBuiltIn) p.cobalt else p.violet,
                    textColor = Color.White
                )
                StatusBlock(
                    text = "0x%04X".format(activeHash),
                    fillColor = p.knockout,
                    textColor = p.onKnockout
                )
                if (picoHash != null) {
                    StatusBlock(
                        text = if (picoMatches) "PICO SYNC" else "PICO 0x%04X".format(picoHash),
                        fillColor = if (picoMatches) p.mint else p.amber,
                        textColor = Color.Black
                    )
                }
            }
            Text(
                text = active.name,
                color = p.ink,
                style = Mc02TextStyles.titlePanel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = active.description,
                color = p.ink2,
                style = Mc02TextStyles.bodyUi
            )
            Text(
                text = state.keymapSyncStatus,
                color = if (picoMatches) p.mintInk else p.ink3,
                style = Mc02TextStyles.codeTag
            )
        }

        Text(
            text = "ROBOMASTER TEAM PRESETS // 内置战队预设",
            color = p.ink3,
            style = Mc02TextStyles.microLabel
        )

        // 2-column grid of all 5 built-in presets (Pin-2 asymmetric 2-zone cards, empty final slot)
        val rows = remember { TeamKeymapPresets.ALL.chunked(2) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { preset ->
                        PresetPin2Card(
                            preset = preset,
                            selected = active.id == preset.id,
                            onClick = { onSelectProfile(preset.id) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        if (customProfiles.isNotEmpty()) {
            Text(
                text = "CUSTOM PROFILES // 自定义方案 (${customProfiles.size})",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                customProfiles.forEach { custom ->
                    key(custom.id) {
                        val isSelected = active.id == custom.id
                        val isDeleting = confirmDeleteId == custom.id
                        val interactionSource = remember { MutableInteractionSource() }
                        val context = LocalContext.current
                        val view = LocalView.current
                        val haptics = LocalHapticFeedback.current
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) p.surface else p.surfaceRaised)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) p.violet else p.matrixLine
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = Mc02Dimens.MinTouch)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = PressInvertIndication(p.violet),
                                    onClick = {
                                        Mc02Haptics.toggle(context, view, haptics)
                                        onSelectProfile(custom.id)
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(Mc02Dimens.ActiveBar)
                                    .height(28.dp)
                                    .background(if (isSelected) p.lime else p.matrixLine)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = custom.name,
                                    color = p.ink,
                                    style = Mc02TextStyles.labelUi.copy(fontSize = 13.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = custom.description,
                                    color = p.ink2,
                                    style = Mc02TextStyles.codeTag,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusBlock(
                                text = "0x%04X".format(custom.computeHash()),
                                fillColor = if (isSelected) p.violet else p.surface,
                                textColor = if (isSelected) Color.White else p.ink2,
                                borderColor = if (isSelected) null else p.matrixStrong
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isDeleting) {
                                DangerKey(
                                    text = "确认删除",
                                    minHeight = Mc02Dimens.MinTouch,
                                    onClick = {
                                        confirmDeleteId = null
                                        onDeleteConfirm(custom)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                SecondaryKey(
                                    text = "取消",
                                    onClick = { confirmDeleteId = null },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                SecondaryKey(
                                    text = "重命名",
                                    onClick = { onRenameClick(custom) },
                                    modifier = Modifier.weight(1f)
                                )
                                SecondaryKey(
                                    text = "重置预设",
                                    onClick = { onResetClick(custom) },
                                    modifier = Modifier.weight(1f)
                                )
                                SecondaryKey(
                                    text = "删除",
                                    accent = p.danger,
                                    onClick = { confirmDeleteId = custom.id },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    }
                }
            }
        }

        PrimaryKey(
            text = "克隆当前方案为自定义",
            sublabel = "FROM ${active.teamTag}",
            onClick = onCloneClick,
            modifier = Modifier.fillMaxWidth()
        )

        ToggleKey(
            text = "死区锁存模式 (Latch)",
            sublabel = if (active.deadmanLatchMode) "点按切换使能 · LATCH ON" else "持续按住使能 · MOMENTARY",
            checked = active.deadmanLatchMode,
            onCheckedChange = onLatchModeChange,
            checkedFill = p.amber,
            checkedInk = Color.Black,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PresetPin2Card(
    preset: GamepadProfile,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val hashStr = remember(preset) { "0x%04X".format(preset.computeHash()) }

    Column(
        modifier = modifier
            .heightIn(min = 104.dp)
            .background(if (selected) p.surface else p.surfaceRaised)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) p.cobalt else p.matrixLine
            )
            .clickable(
                interactionSource = interactionSource,
                indication = PressInvertIndication(p.cobalt),
                role = Role.RadioButton,
                onClick = {
                    Mc02Haptics.toggle(context, view, haptics)
                    onClick()
                }
            )
    ) {
        // Top 62%: Name + description
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.62f)
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = preset.name,
                color = p.ink,
                style = Mc02TextStyles.labelUi.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = preset.description,
                color = p.ink2,
                style = Mc02TextStyles.bodyUi.copy(fontSize = 11.sp, lineHeight = 14.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        // Bottom 38%: Solid accent strip with teamTag + hash
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.38f)
                .background(if (selected) p.cobalt else p.matrixLine)
                .padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = preset.teamTag,
                color = if (selected) Color.White else p.ink2,
                style = Mc02TextStyles.microLabel.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = hashStr,
                color = if (selected) p.lime else p.ink,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

// =============================================================================
// Panel 02: DualSense 实时输入图谱
// =============================================================================

private fun readPhysicalAxis(bs: BridgeStatusFrame, source: PhysicalAxisSource): Float = when (source) {
    PhysicalAxisSource.NONE -> 0f
    PhysicalAxisSource.LX -> bs.lx
    PhysicalAxisSource.LY -> bs.ly
    PhysicalAxisSource.RX -> bs.rx
    PhysicalAxisSource.RY -> bs.ry
    PhysicalAxisSource.L2 -> bs.l2
    PhysicalAxisSource.R2 -> bs.r2
    PhysicalAxisSource.R2_MINUS_L2 -> (bs.r2 - bs.l2).coerceIn(-1f, 1f)
    PhysicalAxisSource.DPAD_Y -> {
        val up = if ((bs.buttons and BridgeProtocol.BTN_UP) != 0) 1f else 0f
        val down = if ((bs.buttons and BridgeProtocol.BTN_DOWN) != 0) 1f else 0f
        up - down
    }
    PhysicalAxisSource.DPAD_X -> {
        val right = if ((bs.buttons and BridgeProtocol.BTN_RIGHT) != 0) 1f else 0f
        val left = if ((bs.buttons and BridgeProtocol.BTN_LEFT) != 0) 1f else 0f
        right - left
    }
    PhysicalAxisSource.R1_MINUS_L1 -> {
        val r1 = if ((bs.buttons and BridgeProtocol.BTN_R1) != 0) 1f else 0f
        val l1 = if ((bs.buttons and BridgeProtocol.BTN_L1) != 0) 1f else 0f
        r1 - l1
    }
}

@Composable
private fun DualSenseSchematicPanel(
    bs: BridgeStatusFrame,
    active: GamepadProfile,
    onSetStickDeadzone: (isRightStick: Boolean, deadzonePct: Int) -> Unit
) {
    val p = Mc02Theme.palette
    val density = LocalDensity.current.density
    val dashEffect = remember(density) {
        PathEffect.dashPathEffect(floatArrayOf(3f * density, 3f * density))
    }

    val leftStickBindingDz = remember(active) {
        active.axes.firstOrNull {
            it.source == PhysicalAxisSource.LX || it.source == PhysicalAxisSource.LY
        }?.deadzonePct ?: 5
    }
    val rightStickBindingDz = remember(active) {
        active.axes.firstOrNull {
            it.source == PhysicalAxisSource.RX || it.source == PhysicalAxisSource.RY
        }?.deadzonePct ?: 5
    }
    var draftLeftDz by remember(active.id, leftStickBindingDz) {
        mutableFloatStateOf(leftStickBindingDz.toFloat())
    }
    var draftRightDz by remember(active.id, rightStickBindingDz) {
        mutableFloatStateOf(rightStickBindingDz.toFloat())
    }
    val leftDzPct = draftLeftDz.roundToInt().coerceIn(0, 40)
    val rightDzPct = draftRightDz.roundToInt().coerceIn(0, 40)

    Panel(
        index = 2,
        title = "DualSense 实时输入图谱",
        tag = "STICK WELLS // 4x4 MATRIX",
        subtitle = "左/右摇杆方形轨迹井（含实时死区框）、L2/R2 模拟扳机行程条及 16 路数字按键实时高亮。"
    ) {
        InstrumentViewport(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp),
            showGrid = true
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val u = 1.dp.toPx()
                val pad = 10.dp.toPx()
                val trigW = 14.dp.toPx()
                val gap = 10.dp.toPx()

                val innerW = (size.width - 2f * pad).coerceAtLeast(60f)
                val innerH = (size.height - 2f * pad).coerceAtLeast(40f)
                val wellSize = ((innerW - 2f * trigW - 3f * gap) * 0.5f)
                    .coerceAtMost(innerH)
                    .coerceAtLeast(36f)

                val totalW = trigW * 2f + wellSize * 2f + gap * 3f
                val startX = (size.width - totalW) * 0.5f
                val wellTop = (size.height - wellSize) * 0.5f

                // Helper to draw a square stick well + crosshair + dashed deadzone box + square reticle
                fun drawStickWell(left: Float, xVal: Float, yVal: Float, accent: Color, deadzonePct: Int) {
                    val half = wellSize * 0.5f
                    val cx = left + half
                    val cy = wellTop + half

                    drawRect(
                        color = p.surfaceRaised,
                        topLeft = Offset(left, wellTop),
                        size = Size(wellSize, wellSize)
                    )
                    drawRect(
                        color = p.matrixStrong,
                        topLeft = Offset(left, wellTop),
                        size = Size(wellSize, wellSize),
                        style = Stroke(width = 1.dp.toPx())
                    )

                    // Center crosshairs
                    drawLine(
                        color = p.matrixStrong,
                        start = Offset(left, cy),
                        end = Offset(left + wellSize, cy),
                        strokeWidth = 1f
                    )
                    drawLine(
                        color = p.matrixStrong,
                        start = Offset(cx, wellTop),
                        end = Offset(cx, wellTop + wellSize),
                        strokeWidth = 1f
                    )

                    // Live deadzone dashed square box (zero circles)
                    val dzHalf = half * (deadzonePct.coerceIn(0, 40) / 100f)
                    drawRect(
                        color = accent.copy(alpha = 0.72f),
                        topLeft = Offset(cx - dzHalf, cy - dzHalf),
                        size = Size(dzHalf * 2f, dzHalf * 2f),
                        style = Stroke(width = 1f, pathEffect = dashEffect)
                    )

                    val sx = xVal.coerceIn(-1f, 1f)
                    val sy = yVal.coerceIn(-1f, 1f)
                    val rx = cx + sx * (half - 4f * u)
                    val ry = cy - sy * (half - 4f * u)
                    val active = abs(sx) > 0.06f || abs(sy) > 0.06f
                    val dotColor = if (active) accent else p.ink2

                    if (active) {
                        drawLine(
                            color = accent.copy(alpha = 0.72f),
                            start = Offset(cx, cy),
                            end = Offset(rx, ry),
                            strokeWidth = 1.8f * u
                        )
                    }
                    // Square reticle (0px)
                    val sq = 4.dp.toPx()
                    drawRect(
                        color = dotColor,
                        topLeft = Offset(rx - sq, ry - sq),
                        size = Size(sq * 2f, sq * 2f)
                    )
                    drawRect(
                        color = p.surface,
                        topLeft = Offset(rx - 1.5f * u, ry - 1.5f * u),
                        size = Size(3f * u, 3f * u)
                    )
                }

                // Helper to draw L2 / R2 vertical trigger fill bar (0..1)
                fun drawTriggerBar(left: Float, value: Float, accent: Color) {
                    val v = value.coerceIn(0f, 1f)
                    drawRect(
                        color = p.surfaceRaised,
                        topLeft = Offset(left, wellTop),
                        size = Size(trigW, wellSize)
                    )
                    drawRect(
                        color = p.matrixStrong,
                        topLeft = Offset(left, wellTop),
                        size = Size(trigW, wellSize),
                        style = Stroke(width = 1f)
                    )
                    val fillH = (wellSize - 2f * u) * v
                    if (fillH > 1f) {
                        drawRect(
                            color = accent,
                            topLeft = Offset(left + u, wellTop + wellSize - u - fillH),
                            size = Size(trigW - 2f * u, fillH)
                        )
                    }
                }

                val l2X = startX
                val lStickX = l2X + trigW + gap
                val rStickX = lStickX + wellSize + gap
                val r2X = rStickX + wellSize + gap

                drawTriggerBar(l2X, bs.l2, p.cobaltInk)
                drawStickWell(lStickX, bs.lx, bs.ly, p.cobaltInk, leftDzPct)
                drawStickWell(rStickX, bs.rx, bs.ry, p.mintInk, rightDzPct)
                drawTriggerBar(r2X, bs.r2, p.mintInk)
            }
        }

        // Live tabular analog readouts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 6, rows = 1, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            MatrixCell("LX", "%+.2f".format(bs.lx), valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
            MatrixCell("LY", "%+.2f".format(bs.ly), valueColor = p.cobaltInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
            MatrixCell("RX", "%+.2f".format(bs.rx), valueColor = p.mintInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
            MatrixCell("RY", "%+.2f".format(bs.ry), valueColor = p.mintInk, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
            MatrixCell("L2", "%02d%%".format((bs.l2 * 100f).roundToInt()), valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
            MatrixCell("R2", "%02d%%".format((bs.r2 * 100f).roundToInt()), valueColor = p.ink, valueStyle = Mc02TextStyles.metricCompact, modifier = Modifier.weight(1f))
        }

        // Separate Left / Right stick deadzone faders (0..40%, synced to LX/LY & RX/RY bindings)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "STICK DEADZONE // 左右摇杆独立死区调节 (LX/LY · RX/RY)",
                color = p.ink3,
                style = Mc02TextStyles.microLabel
            )
            AxisParamFader(
                label = "左摇杆死区 LEFT STICK (LX/LY)",
                valueText = "${leftDzPct}%",
                value = draftLeftDz,
                referenceValue = leftStickBindingDz.toFloat(),
                range = 0f..40f,
                tickLabels = listOf("0%", "10", "20", "30", "40%"),
                accent = p.cobaltInk,
                onChange = { draftLeftDz = it },
                onFinished = {
                    val committed = draftLeftDz.roundToInt().coerceIn(0, 40)
                    if (committed != leftStickBindingDz) {
                        onSetStickDeadzone(false, committed)
                    }
                }
            )
            AxisParamFader(
                label = "右摇杆死区 RIGHT STICK (RX/RY)",
                valueText = "${rightDzPct}%",
                value = draftRightDz,
                referenceValue = rightStickBindingDz.toFloat(),
                range = 0f..40f,
                tickLabels = listOf("0%", "10", "20", "30", "40%"),
                accent = p.mintInk,
                onChange = { draftRightDz = it },
                onFinished = {
                    val committed = draftRightDz.roundToInt().coerceIn(0, 40)
                    if (committed != rightStickBindingDz) {
                        onSetStickDeadzone(true, committed)
                    }
                }
            )
        }

        // 4x4 rectangular exposedMatrix for all 16 Ds5Button.entries
        val buttonRows = remember { Ds5Button.entries.chunked(4) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .exposedMatrix(cols = 4, rows = 4, lineColor = p.matrixLine, drawOuterBorder = true)
        ) {
            buttonRows.forEach { rowBtns ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    rowBtns.forEach { btn ->
                        val pressed = (bs.buttons and btn.mask) != 0
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .background(if (pressed) p.mint else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = btn.shortLabel,
                                color = if (pressed) Color.Black else p.ink2,
                                style = Mc02TextStyles.metricCompact.copy(
                                    fontWeight = if (pressed) FontWeight.Bold else FontWeight.Normal
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// Panel 03: 6 轴连续曲线与死区/指数/缩放
// =============================================================================

@Composable
private fun AxisCurvesPanel(
    active: GamepadProfile,
    bs: BridgeStatusFrame,
    onCommitAxis: (axisIdx: Int, AxisBinding) -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    var expandedAxisIdx by rememberSaveable { mutableIntStateOf(0) }

    Panel(
        index = 3,
        title = "6 轴连续曲线与死区/指数/缩放",
        tag = "CURVE // DZ // EXPO // SCALE",
        subtitle = "展开控制轴以选择物理输入源，微调死区 (0–40%)、三次指数曲线 (0–100%)、缩放 (0–200%) 与反转。"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, p.matrixLine)
        ) {
            RobotAxis.entries.forEachIndexed { idx, axis ->
                if (idx > 0) {
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                }
                val binding = active.axes.getOrNull(axis.index)
                    ?: AxisBinding(PhysicalAxisSource.NONE, false, 0, 0, 0)
                val expanded = expandedAxisIdx == axis.index
                AxisCurveAccordionRow(
                    profileId = active.id,
                    axis = axis,
                    binding = binding,
                    bs = bs,
                    expanded = expanded,
                    onToggleExpand = {
                        expandedAxisIdx = if (expanded) -1 else axis.index
                    },
                    onCommit = { updated -> onCommitAxis(axis.index, updated) }
                )
            }
        }
    }
}

@Composable
private fun AxisCurveAccordionRow(
    profileId: String,
    axis: RobotAxis,
    binding: AxisBinding,
    bs: BridgeStatusFrame,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCommit: (AxisBinding) -> Unit
) {
    val p = Mc02Theme.palette
    val density = LocalDensity.current.density
    val dashEffect = remember(density) {
        PathEffect.dashPathEffect(floatArrayOf(3f * density, 3f * density))
    }

    var draftDz by remember(profileId, axis.index, binding.deadzonePct) {
        mutableFloatStateOf(binding.deadzonePct.toFloat())
    }
    var draftExpo by remember(profileId, axis.index, binding.expoPct) {
        mutableFloatStateOf(binding.expoPct.toFloat())
    }
    var draftScale by remember(profileId, axis.index, binding.scalePct) {
        mutableFloatStateOf(binding.scalePct.toFloat())
    }

    val latestBinding by rememberUpdatedState(binding)
    fun buildPreviewBinding(): AxisBinding = latestBinding.copy(
        deadzonePct = draftDz.roundToInt().coerceIn(0, 40),
        expoPct = draftExpo.roundToInt().coerceIn(0, 100),
        scalePct = draftScale.roundToInt().coerceIn(0, 200)
    )
    val previewBinding = buildPreviewBinding()
    val rawIn = readPhysicalAxis(bs, previewBinding.source)
    val shapedOut = previewBinding.evaluate(rawIn)
    val maxOutAbs = (previewBinding.scalePct / 100f).coerceAtLeast(1f)
    val interactionSource = remember { MutableInteractionSource() }
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (expanded) p.surface else p.surfaceRaised)
    ) {
        // Header row (>= 48.dp touch target)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Mc02Dimens.MinTouch)
                .clickable(
                    interactionSource = interactionSource,
                    indication = PressInvertIndication(p.cobalt),
                    onClick = {
                        Mc02Haptics.tap(context, view, haptics)
                        onToggleExpand()
                    }
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(Mc02Dimens.ActiveBar)
                    .height(24.dp)
                    .background(
                        when {
                            expanded -> p.lime
                            previewBinding.source == PhysicalAxisSource.NONE -> p.matrixLine
                            else -> p.cobalt
                        }
                    )
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = axis.code,
                        color = p.cobaltInk,
                        style = Mc02TextStyles.metricCompact
                    )
                    Text(
                        text = axis.label,
                        color = p.ink,
                        style = Mc02TextStyles.labelUi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "SRC ${previewBinding.source.shortCode} · DZ ${previewBinding.deadzonePct}% · EXPO ${previewBinding.expoPct}% · ${previewBinding.scalePct}%${if (previewBinding.invert) " · INV" else ""}",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusBlock(
                text = previewBinding.source.shortCode,
                fillColor = if (previewBinding.source == PhysicalAxisSource.NONE) p.surface else p.cobalt,
                textColor = if (previewBinding.source == PhysicalAxisSource.NONE) p.ink3 else Color.White,
                borderColor = if (previewBinding.source == PhysicalAxisSource.NONE) p.matrixLine else null
            )
            Text(
                text = "%+.2f".format(shapedOut),
                color = if (abs(shapedOut) > 0.02f) p.mintInk else p.ink2,
                style = Mc02TextStyles.metricCompact,
                maxLines = 1,
                softWrap = false
            )
        }

        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Horizontal scrollable SegmentedKeyChip row for PhysicalAxisSource.entries
                Text(
                    text = "PHYSICAL SOURCE // 物理输入源",
                    color = p.ink3,
                    style = Mc02TextStyles.microLabel
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    PhysicalAxisSource.entries.forEach { src ->
                        SegmentedKeyChip(
                            label = src.shortCode,
                            selected = previewBinding.source == src,
                            onClick = { onCommit(buildPreviewBinding().copy(source = src)) },
                            accent = p.cobalt,
                            modifier = Modifier.width(72.dp)
                        )
                    }
                }

                // 88.dp InstrumentViewport plotting response curve + deadzone + live square cursor
                val samples = remember(
                    previewBinding.source,
                    previewBinding.invert,
                    previewBinding.deadzonePct,
                    previewBinding.expoPct,
                    previewBinding.scalePct
                ) {
                    previewBinding.sampleCurve(41)
                }
                val curvePath = remember { Path() }

                InstrumentViewport(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(88.dp),
                    showGrid = true
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val midX = w * 0.5f
                        val midY = h * 0.5f
                        val padY = 6.dp.toPx()
                        val halfY = (h * 0.5f - padY).coerceAtLeast(4f)
                        val padX = 8.dp.toPx()
                        val halfX = (w * 0.5f - padX).coerceAtLeast(4f)

                        fun mapX(x: Float): Float = midX + x.coerceIn(-1f, 1f) * halfX
                        fun mapY(y: Float): Float = midY - (y / maxOutAbs).coerceIn(-1f, 1f) * halfY

                        // Deadzone reference band
                        val dz = previewBinding.deadzonePct / 100f
                        if (dz > 0f) {
                            val dzLeft = mapX(-dz)
                            val dzRight = mapX(dz)
                            drawRect(
                                color = p.amber.copy(alpha = 0.14f),
                                topLeft = Offset(dzLeft, 0f),
                                size = Size(dzRight - dzLeft, h)
                            )
                            drawLine(p.amber, Offset(dzLeft, 0f), Offset(dzLeft, h), strokeWidth = 1f, pathEffect = dashEffect)
                            drawLine(p.amber, Offset(dzRight, 0f), Offset(dzRight, h), strokeWidth = 1f, pathEffect = dashEffect)
                        }

                        // Zero datum axes
                        drawLine(p.matrixStrong, Offset(0f, midY), Offset(w, midY), strokeWidth = 1f)
                        drawLine(p.matrixStrong, Offset(midX, 0f), Offset(midX, h), strokeWidth = 1f)

                        // Curve polyline
                        curvePath.reset()
                        samples.forEachIndexed { idx, (sx, sy) ->
                            val px = mapX(sx)
                            val py = mapY(sy)
                            if (idx == 0) curvePath.moveTo(px, py) else curvePath.lineTo(px, py)
                        }
                        drawPath(
                            path = curvePath,
                            color = p.cobaltInk,
                            style = Stroke(width = 2.dp.toPx())
                        )

                        // Live square cursor (zero circles)
                        if (previewBinding.source != PhysicalAxisSource.NONE) {
                            val cx = mapX(rawIn)
                            val cy = mapY(shapedOut)
                            val sq = 4.dp.toPx()
                            drawRect(
                                color = if (abs(shapedOut) > 0.01f) p.mint else p.amber,
                                topLeft = Offset(cx - sq, cy - sq),
                                size = Size(sq * 2f, sq * 2f)
                            )
                            drawRect(
                                color = p.surface,
                                topLeft = Offset(cx - 1.5.dp.toPx(), cy - 1.5.dp.toPx()),
                                size = Size(3.dp.toPx(), 3.dp.toPx())
                            )
                        }
                    }
                }

                // Dual BidirectionalGauge: RAW INPUT and SHAPED OUTPUT
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("RAW INPUT", color = p.ink3, style = Mc02TextStyles.microLabel)
                        Text(
                            text = "%+.3f".format(rawIn),
                            color = p.ink2,
                            style = Mc02TextStyles.metricCompact
                        )
                    }
                    BidirectionalGauge(
                        value = rawIn,
                        maxAbs = 1f,
                        positiveColor = p.cobaltInk,
                        negativeColor = p.amberInk
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SHAPED OUTPUT", color = p.ink3, style = Mc02TextStyles.microLabel)
                        Text(
                            text = "%+.3f %s".format(shapedOut, axis.unit),
                            color = p.mintInk,
                            style = Mc02TextStyles.metricCompact
                        )
                    }
                    BidirectionalGauge(
                        value = shapedOut,
                        maxAbs = maxOutAbs,
                        positiveColor = p.mint,
                        negativeColor = p.danger
                    )
                }

                // HairlineFader controls: Deadzone (0..40), Expo (0..100), Scale (0..200)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.surfaceRaised)
                        .border(1.dp, p.matrixLine)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AxisParamFader(
                        label = "死区 Deadzone",
                        valueText = "${previewBinding.deadzonePct}%",
                        value = draftDz,
                        referenceValue = binding.deadzonePct.toFloat(),
                        range = 0f..40f,
                        tickLabels = listOf("0%", "10", "20", "30", "40%"),
                        accent = p.amber,
                        onChange = { draftDz = it },
                        onFinished = { onCommit(buildPreviewBinding()) }
                    )
                    AxisParamFader(
                        label = "指数曲线 Expo",
                        valueText = "${previewBinding.expoPct}%",
                        value = draftExpo,
                        referenceValue = binding.expoPct.toFloat(),
                        range = 0f..100f,
                        tickLabels = listOf("0%", "25", "50", "75", "100%"),
                        accent = p.cobalt,
                        onChange = { draftExpo = it },
                        onFinished = { onCommit(buildPreviewBinding()) }
                    )
                    AxisParamFader(
                        label = "输出缩放 Scale",
                        valueText = "${previewBinding.scalePct}%",
                        value = draftScale,
                        referenceValue = binding.scalePct.toFloat(),
                        range = 0f..200f,
                        tickLabels = listOf("0%", "50", "100", "150", "200%"),
                        accent = p.mint,
                        onChange = { draftScale = it },
                        onFinished = { onCommit(buildPreviewBinding()) }
                    )
                }

                ToggleKey(
                    text = "轴向反转 Invert",
                    sublabel = if (previewBinding.invert) "POLARITY -1" else "POLARITY +1",
                    checked = previewBinding.invert,
                    onCheckedChange = { inv -> onCommit(buildPreviewBinding().copy(invert = inv)) },
                    checkedFill = p.amber,
                    checkedInk = Color.Black,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun AxisParamFader(
    label: String,
    valueText: String,
    value: Float,
    referenceValue: Float,
    range: ClosedFloatingPointRange<Float>,
    tickLabels: List<String>,
    accent: Color,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val p = Mc02Theme.palette
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, color = p.ink2, style = Mc02TextStyles.labelUi)
            Text(text = valueText, color = p.ink, style = Mc02TextStyles.metricCompact)
        }
        HairlineFader(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            accent = accent,
            majorDivisions = (tickLabels.size - 1).coerceAtLeast(1),
            referenceValue = referenceValue,
            contentDescription = "$label $valueText",
            onValueChangeFinished = onFinished
        )
        ScaleTickLabels(labels = tickLabels, edgeInset = FaderCapHalfWidth)
    }
}

// =============================================================================
// Panel 04: 12 路数字动作映射与按键捕获
// =============================================================================

@Composable
private fun ActionBindingsPanel(
    active: GamepadProfile,
    bs: BridgeStatusFrame,
    conflicts: List<com.mc02.balance.keymap.KeymapConflict>,
    onCommitActionMask: (actionIdx: Int, newMask: Int) -> Unit
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val latestOnCommitActionMask by rememberUpdatedState(onCommitActionMask)

    var capturingActionIndex by remember { mutableStateOf<Int?>(null) }
    var captureSecondsLeft by remember { mutableIntStateOf(0) }
    var captureBaselineMask by remember { mutableIntStateOf(0) }
    var captureComboMask by remember { mutableIntStateOf(0) }
    var manualPickerActionIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    // 5-second countdown timer for live DS5 button capture
    LaunchedEffect(capturingActionIndex) {
        val targetIdx = capturingActionIndex ?: run {
            captureSecondsLeft = 0
            return@LaunchedEffect
        }
        for (sec in 5 downTo 1) {
            captureSecondsLeft = sec
            delay(1000L)
            if (capturingActionIndex != targetIdx) return@LaunchedEffect
        }
        val captured = captureComboMask
        capturingActionIndex = null
        captureComboMask = 0
        captureSecondsLeft = 0
        if (captured != 0) {
            latestOnCommitActionMask(targetIdx, captured)
        }
    }

    // Rising-edge & multi-button combo detector
    LaunchedEffect(capturingActionIndex, bs.buttons) {
        val targetIdx = capturingActionIndex ?: return@LaunchedEffect
        val currentBits = bs.buttons and 0xFFFF
        captureBaselineMask = captureBaselineMask and currentBits
        val risingBits = currentBits and captureBaselineMask.inv()
        if (risingBits != 0) {
            captureComboMask = captureComboMask or risingBits
        }
        if (captureComboMask != 0 && (currentBits and captureComboMask) == 0) {
            val captured = captureComboMask
            capturingActionIndex = null
            captureComboMask = 0
            captureSecondsLeft = 0
            latestOnCommitActionMask(targetIdx, captured)
        }
    }

    Panel(
        index = 4,
        title = "12 路数字动作映射与按键捕获",
        tag = "ACTIONS // CAPTURE // CONFLICT",
        subtitle = "支持直接按 DS5 手柄物理按键捕获（5 秒窗口支持组合键）或展开手动多选掩码。"
    ) {
        // Conflict summary
        val errors = conflicts.filter { it.severity == ConflictSeverity.ERROR }
        val warnings = conflicts.filter { it.severity == ConflictSeverity.WARN }

        if (errors.isEmpty() && warnings.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.passSurface)
                    .border(1.dp, p.mint)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBlock(text = "PASS", fillColor = p.mint, textColor = Color.Black)
                Text(
                    text = "0 冲突 · 安全约束通过，可下发至 Pico 2 W",
                    color = p.ink,
                    style = Mc02TextStyles.bodyUi
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                errors.forEach { err ->
                    InterlockStrip(
                        title = "安全约束冲突（禁止下发）",
                        detail = err.message
                    )
                }
                warnings.forEach { warn ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(p.cautionSurface)
                            .border(1.dp, p.amber)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusBlock(text = "WARN", fillColor = p.amber, textColor = Color.Black)
                        Text(
                            text = warn.message,
                            color = p.ink,
                            style = Mc02TextStyles.bodyUi,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 12 RobotAction rows
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, p.matrixLine)
        ) {
            RobotAction.entries.forEachIndexed { idx, action ->
                if (idx > 0) {
                    HorizontalDivider(thickness = hairline, color = p.matrixLine)
                }
                val mask = (active.actionMasks.getOrNull(action.index) ?: 0) and 0xFFFF
                val isActivelyPressed = mask != 0 && (bs.buttons and mask) == mask
                val isCapturing = capturingActionIndex == action.index
                val isManualOpen = manualPickerActionIndex == action.index

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isCapturing || isManualOpen) p.surface else p.surfaceRaised)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = action.label,
                                    color = p.ink,
                                    style = Mc02TextStyles.labelUi,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (action.critical) {
                                    StatusBlock(
                                        text = "CRITICAL",
                                        fillColor = p.danger,
                                        textColor = Color.Black
                                    )
                                }
                            }
                            Text(
                                text = action.code,
                                color = p.ink3,
                                style = Mc02TextStyles.microLabel
                            )
                        }

                        // Live mask pill (highlights p.mint with Black text when actively pressed)
                        val pillFill = when {
                            isActivelyPressed -> p.mint
                            mask == 0 && action.critical -> p.danger
                            mask == 0 -> p.surface
                            else -> p.cobalt
                        }
                        val pillText = when {
                            isActivelyPressed -> Color.Black
                            mask == 0 && action.critical -> Color.Black
                            mask == 0 -> p.ink3
                            else -> Color.White
                        }
                        StatusBlock(
                            text = formatButtonMask(mask),
                            fillColor = pillFill,
                            textColor = pillText,
                            borderColor = if (mask == 0 && !action.critical && !isActivelyPressed) p.matrixStrong else null
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ToggleKey(
                            text = if (isCapturing) "按键捕获 ${captureSecondsLeft}s" else "按键捕获",
                            sublabel = if (isCapturing) {
                                if (captureComboMask != 0) "已感测: ${formatButtonMask(captureComboMask)}" else "请按下手柄按键…"
                            } else {
                                "5S LIVE CAPTURE"
                            },
                            checked = isCapturing,
                            onCheckedChange = { want ->
                                if (want) {
                                    capturingActionIndex = action.index
                                    captureBaselineMask = bs.buttons and 0xFFFF
                                    captureComboMask = 0
                                } else {
                                    capturingActionIndex = null
                                    captureComboMask = 0
                                }
                            },
                            checkedFill = p.amber,
                            checkedInk = Color.Black,
                            modifier = Modifier.weight(1f)
                        )
                        ToggleKey(
                            text = "手动选键",
                            sublabel = if (isManualOpen) "收起面板" else "16-KEY PICKER",
                            checked = isManualOpen,
                            onCheckedChange = { open ->
                                manualPickerActionIndex = if (open) action.index else null
                            },
                            checkedFill = p.cobalt,
                            checkedInk = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (isManualOpen) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(p.surface)
                                .border(1.dp, p.matrixLine)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val btnRows = remember { Ds5Button.entries.chunked(4) }
                            btnRows.forEach { rowBtns ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    rowBtns.forEach { btn ->
                                        val bitOn = (mask and btn.mask) != 0
                                        SegmentedKeyChip(
                                            label = btn.shortLabel,
                                            selected = bitOn,
                                            onClick = {
                                                val toggled = mask xor btn.mask
                                                onCommitActionMask(action.index, toggled)
                                            },
                                            accent = p.cobalt,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            SecondaryKey(
                                text = "清空",
                                sublabel = "CLEAR MASK (0x0000)",
                                accent = p.danger,
                                onClick = { onCommitActionMask(action.index, 0) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// Panel 05: Pico 2 W 下发同步与 JSON 分享
// =============================================================================

@Composable
private fun PicoSyncAndJsonPanel(
    state: BalanceUiState,
    active: GamepadProfile,
    activeHash: Int,
    hasErrorConflict: Boolean,
    persistToFlash: Boolean,
    localSyncNotice: String?,
    onPersistToFlashChange: (Boolean) -> Unit,
    onPushToPico: () -> Unit,
    onRequestFromPico: () -> Unit,
    onExportJson: () -> Unit,
    onImportFile: () -> Unit,
    onOpenPasteImport: () -> Unit
) {
    val p = Mc02Theme.palette

    Panel(
        index = 5,
        title = "Pico 2 W 下发同步与 JSON 分享",
        tag = "0x04 UP // 0x24 GET // 0x87 DOWN // SAF JSON",
        subtitle = "将 64B 键位帧下发至 Pico 2 W 实时生效并可选写入 Flash，或导出/导入 JSON 与战队分享。"
    ) {
        // Sync status readout bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceRaised)
                .border(1.dp, p.matrixLine)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = state.keymapSyncStatus,
                    color = p.ink,
                    style = Mc02TextStyles.bodyUi
                )
                if (!localSyncNotice.isNullOrBlank()) {
                    Text(
                        text = localSyncNotice,
                        color = p.cobaltInk,
                        style = Mc02TextStyles.codeTag
                    )
                }
            }
            StatusBlock(
                text = "0x%04X".format(activeHash),
                fillColor = p.knockout,
                textColor = p.onKnockout
            )
        }

        ToggleKey(
            text = "写入 Pico Flash 掉电保存",
            sublabel = if (persistToFlash) "FLAG_PERSIST_FLASH = 1" else "仅本次上电 RAM 生效",
            checked = persistToFlash,
            onCheckedChange = onPersistToFlashChange,
            checkedFill = p.mint,
            checkedInk = Color.Black,
            modifier = Modifier.fillMaxWidth()
        )

        PrimaryKey(
            text = "下发当前键位至 Pico [0x04]",
            sublabel = if (hasErrorConflict) {
                "存在安全 ERROR 冲突 · 请先修复再下发"
            } else {
                "${active.name} · 0x%04X".format(activeHash)
            },
            enabled = !hasErrorConflict,
            ledColor = if (hasErrorConflict) p.danger else p.mint,
            onClick = onPushToPico,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SecondaryKey(
                text = "从 Pico 回读 [0x24]",
                onClick = onRequestFromPico,
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "导出 JSON",
                onClick = onExportJson,
                modifier = Modifier.weight(1f)
            )
            SecondaryKey(
                text = "导入 JSON",
                onClick = onImportFile,
                modifier = Modifier.weight(1f)
            )
        }

        SecondaryKey(
            text = "粘贴 JSON 文本导入",
            sublabel = "PASTE JSON FALLBACK",
            onClick = onOpenPasteImport,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// =============================================================================
// 0px Dialogs (Rename / Clone / Reset / Paste JSON)
// =============================================================================

@Composable
private fun NamePromptDialog(
    title: String,
    subtitle: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val p = Mc02Theme.palette
    var textValue by remember(initialValue) { mutableStateOf(initialValue) }
    var focused by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .border(1.dp, p.matrixStrong)
                .padding(Mc02Dimens.ContentInset),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = title, color = p.ink, style = Mc02TextStyles.titlePanel)
            Text(text = subtitle, color = p.ink2, style = Mc02TextStyles.codeTag)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Mc02Dimens.MinTouch)
                    .background(p.surfaceRaised)
                    .border(1.dp, if (focused) p.cobalt else p.matrixStrong)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(text = "PROFILE NAME", color = p.ink3, style = Mc02TextStyles.microLabel)
                BasicTextField(
                    value = textValue,
                    onValueChange = { textValue = it },
                    singleLine = true,
                    textStyle = Mc02TextStyles.bodyUi.copy(color = p.ink),
                    cursorBrush = SolidColor(p.cobaltInk),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SecondaryKey(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                PrimaryKey(
                    text = confirmLabel,
                    enabled = textValue.isNotBlank(),
                    minHeight = Mc02Dimens.MinTouch,
                    onClick = { onConfirm(textValue) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ResetPresetDialog(
    target: GamepadProfile,
    onDismiss: () -> Unit,
    onSelectPreset: (GamepadProfile) -> Unit
) {
    val p = Mc02Theme.palette
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .border(1.dp, p.matrixStrong)
                .padding(Mc02Dimens.ContentInset),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = "从战队预设重置「${target.name}」", color = p.ink, style = Mc02TextStyles.titlePanel)
            Text(
                text = "将覆盖该自定义方案的 6 轴与 12 动作键位（保留当前方案名称）。",
                color = p.ink2,
                style = Mc02TextStyles.bodyUi
            )
            TeamKeymapPresets.ALL.forEach { preset ->
                SecondaryKey(
                    text = preset.name,
                    sublabel = "${preset.teamTag} · 0x%04X".format(preset.computeHash()),
                    onClick = { onSelectPreset(preset) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            SecondaryKey(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PasteJsonImportDialog(
    onDismiss: () -> Unit,
    onOpenFilePicker: () -> Unit,
    onImportJson: (String) -> Unit
) {
    val p = Mc02Theme.palette
    var rawJson by remember { mutableStateOf("") }
    var parseError by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surface)
                .border(1.dp, p.matrixStrong)
                .padding(Mc02Dimens.ContentInset),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(text = "导入键位 JSON 配置", color = p.ink, style = Mc02TextStyles.titlePanel)
            Text(
                text = "可直接从文件选择，或在此粘贴他人分享的 JSON 文本。",
                color = p.ink2,
                style = Mc02TextStyles.bodyUi
            )

            SecondaryKey(
                text = "选择本地 .json 文件 (SAF)",
                accent = p.cobaltInk,
                onClick = onOpenFilePicker,
                modifier = Modifier.fillMaxWidth()
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(p.surfaceRaised)
                    .border(1.dp, p.matrixStrong)
                    .padding(10.dp)
            ) {
                if (rawJson.isEmpty()) {
                    Text(
                        text = "{ \"id\": ..., \"axes\": [...], \"actionMasks\": [...] }",
                        color = p.ink3,
                        style = Mc02TextStyles.codeTag
                    )
                }
                BasicTextField(
                    value = rawJson,
                    onValueChange = {
                        rawJson = it
                        parseError = null
                    },
                    textStyle = Mc02TextStyles.codeTag.copy(color = p.ink),
                    cursorBrush = SolidColor(p.cobaltInk),
                    modifier = Modifier.fillMaxSize()
                )
            }

            parseError?.let { err ->
                Text(
                    text = err,
                    color = p.danger,
                    style = Mc02TextStyles.codeTag
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SecondaryKey(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                PrimaryKey(
                    text = "解析并导入",
                    enabled = rawJson.isNotBlank(),
                    minHeight = Mc02Dimens.MinTouch,
                    onClick = {
                        val check = runCatching { GamepadProfile.fromJson(rawJson) }
                        check.fold(
                            onSuccess = { onImportJson(rawJson) },
                            onFailure = { parseError = "JSON 无效: ${it.message ?: "格式错误"}" }
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
