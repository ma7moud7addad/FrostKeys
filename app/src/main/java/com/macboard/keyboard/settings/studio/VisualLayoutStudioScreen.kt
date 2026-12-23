// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.SettingsSubtype
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutUtilsCustom
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.getStringResourceOrName
import com.macboard.keyboard.settings.SettingsActivity
import java.util.Locale
import kotlin.math.roundToInt

private enum class InspectorMode {
    MAIN_KEY,
    POPUPS,
}

/**
 * Full-screen Keys Cafe-style Visual Main Layout Studio dialog (Phases 1 + 2).
 *
 * - Top: 3-tab picker (`Tools`, `Emojis`, `Unicodes` + Custom Phrase) using crisp Material icons.
 * - Middle: `Main Key` | `Popups` inspector (Width-only slider in Main Key mode; multi-source
 *   `Layout` / `Language` / `Number Row` / `Symbols` popup & corner-hint editor in Popups mode)
 *   + compact Undo/Redo/Row/Key/Move action bar.
 * - Bottom: Taller (`54dp`/row) interactive WYSIWYG keyboard canvas with top-right corner hints,
 *   drag-and-drop across/within rows, and non-interactive Bottom Functional Row preview (Phase 3).
 */
@Composable
fun VisualLayoutStudioDialog(
    initialLayoutName: String,
    startContent: String,
    locale: Locale,
    subtype: SettingsSubtype? = null,
    isNameValid: ((String) -> Boolean)?,
    onDismissRequest: () -> Unit,
    onOpenCodeEditor: (currentJson: String, currentDisplayName: String) -> Unit,
    onSaved: (newLayoutName: String) -> Unit,
) {
    val ctx = LocalContext.current
    val startIsCustom = LayoutUtilsCustom.isCustomLayout(initialLayoutName)
    val initialDisplayName = remember(initialLayoutName) {
        if (startIsCustom) LayoutUtilsCustom.getDisplayName(initialLayoutName)
        else initialLayoutName.getStringResourceOrName("layout_", ctx)
    }

    var layoutDisplayName by remember { mutableStateOf(initialDisplayName) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var inspectorMode by remember { mutableStateOf(InspectorMode.MAIN_KEY) }
    var activePopupSource by remember { mutableStateOf(VisualPopupSource.LAYOUT) }

    val popupResolver = remember(locale, subtype) {
        runCatching { PopupSourceResolver.create(ctx, locale, subtype) }.getOrNull()
    }
    val controller = remember(startContent, popupResolver) {
        VisualLayoutStudioController(
            initialState = VisualLayoutSerializer.loadFromLayout(startContent, locale, popupResolver),
            popupResolver = popupResolver,
        )
    }
    var revision by remember { mutableIntStateOf(0) }
    val studioState = remember(revision) { controller.state }
    val selectedKey = studioState.selectedKey()

    fun applyChange(action: () -> Unit) {
        action()
        revision++
    }

    val nameValid = layoutDisplayName.isNotBlank() && (
        (startIsCustom && LayoutUtilsCustom.getLayoutName(layoutDisplayName, LayoutType.MAIN, locale) == initialLayoutName)
            || isNameValid?.let { it(LayoutUtilsCustom.getLayoutName(layoutDisplayName, LayoutType.MAIN, locale)) } != false
    )

    fun saveLayout() {
        val compiledJson = VisualLayoutSerializer.compileToHeliBoardJson(controller.state)
        if (!LayoutUtilsCustom.checkLayout(compiledJson, ctx)) {
            Toast.makeText(ctx, ctx.getString(R.string.layout_error, "Invalid layout"), Toast.LENGTH_LONG).show()
            return
        }
        val effectiveName = if (nameValid) layoutDisplayName else "${layoutDisplayName}_custom"
        val newLayoutName = LayoutUtilsCustom.getLayoutName(effectiveName, LayoutType.MAIN, locale)
        if (startIsCustom && initialLayoutName != newLayoutName) {
            LayoutUtilsCustom.getLayoutFile(initialLayoutName, LayoutType.MAIN, ctx).delete()
            SubtypeSettings.onRenameLayout(LayoutType.MAIN, initialLayoutName, newLayoutName, ctx)
        }
        LayoutUtilsCustom.getLayoutFile(newLayoutName, LayoutType.MAIN, ctx).writeText(compiledJson)
        LayoutUtilsCustom.onLayoutFileChanged()
        onSaved(newLayoutName)
        (ctx.getActivity() as? SettingsActivity)?.prefChanged()
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        onDismissRequest()
    }

    fun requestClose() {
        if (controller.isDirty) showDiscardDialog = true
        else onDismissRequest()
    }

    Dialog(
        onDismissRequest = { requestClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // ── Top App Bar ─────────────────────────────────────────────
                StudioTopBar(
                    layoutName = layoutDisplayName,
                    nameValid = nameValid,
                    onClose = { requestClose() },
                    onRenameClick = { showRenameDialog = true },
                    onCodeEditorClick = {
                        val compiled = VisualLayoutSerializer.compileToHeliBoardJson(controller.state)
                        onOpenCodeEditor(compiled, layoutDisplayName)
                    },
                    onSaveClick = { saveLayout() },
                )
                HorizontalDivider()

                // ── Top Section: 3-Tab Categorized Picker Palette ───────────
                StudioPickerPalette(
                    locale = locale,
                    isPopupsMode = inspectorMode == InspectorMode.POPUPS,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onPickTool = { preset ->
                        applyChange {
                            if (inspectorMode == InspectorMode.POPUPS) controller.addToolPopupToSelected(preset)
                            else controller.assignTool(preset)
                        }
                    },
                    onPickEmoji = { emoji ->
                        applyChange {
                            if (inspectorMode == InspectorMode.POPUPS) controller.addPopupToSelected(emoji, VisualKeyType.EMOJI, activePopupSource)
                            else controller.assignEmoji(emoji)
                        }
                    },
                    onPickChar = { ch ->
                        applyChange {
                            if (inspectorMode == InspectorMode.POPUPS) controller.addPopupToSelected(ch, VisualKeyType.CHARACTER, activePopupSource)
                            else controller.assignCharacter(ch)
                        }
                    },
                    onApplyPhrase = { phrase ->
                        applyChange {
                            if (inspectorMode == InspectorMode.POPUPS) controller.addPopupToSelected(phrase, VisualKeyType.PHRASE, activePopupSource)
                            else controller.assignPhrase(phrase)
                        }
                    },
                )

                HorizontalDivider()

                // ── Middle Section: Mode Switcher + Selected-Key / Popups Inspector ──
                StudioInspectorPanel(
                    mode = inspectorMode,
                    selectedKey = selectedKey,
                    activePopupSource = activePopupSource,
                    onModeChange = { inspectorMode = it },
                    onActivePopupSourceChange = { activePopupSource = it },
                    onWidthChange = { w -> applyChange { controller.setSelectedKeyWidth(w) } },
                    onResetWidth = { applyChange { controller.resetSelectedKeyWidth() } },
                    onRemovePopup = { src, id -> applyChange { controller.removePopupFromSelected(src, id) } },
                    onReorderPopup = { src, id, delta -> applyChange { controller.reorderPopupInSelected(src, id, delta) } },
                    onSetPrimaryHint = { id -> applyChange { controller.setPrimaryHintPopupOnSelected(id) } },
                    onResetPopups = { applyChange { controller.resetSelectedKeyPopups() } },
                )

                // ── Compact Editor Action Bar ───────────────────────────────
                StudioActionBar(
                    canUndo = controller.canUndo,
                    canRedo = controller.canRedo,
                    canDeleteKey = studioState.totalKeyCount() > 1,
                    canAddRow = studioState.rows.size < VisualLayoutStudioController.MAX_ROWS,
                    canDeleteRow = studioState.rows.size > 1,
                    onUndo = { applyChange { controller.undo() } },
                    onRedo = { applyChange { controller.redo() } },
                    onAddKey = { applyChange { controller.addKeyAfterSelected() } },
                    onDeleteKey = { applyChange { controller.deleteSelectedKey() } },
                    onAddRow = { applyChange { controller.addRow() } },
                    onDeleteRow = { applyChange { controller.deleteSelectedRow() } },
                    onReset = { applyChange { controller.reset() } },
                    onMoveLeft = { applyChange { controller.moveSelectedKey(-1, 0) } },
                    onMoveRight = { applyChange { controller.moveSelectedKey(1, 0) } },
                    onMoveUp = { applyChange { controller.moveSelectedKey(0, -1) } },
                    onMoveDown = { applyChange { controller.moveSelectedKey(0, 1) } },
                )

                // ── Bottom Section: Taller Interactive WYSIWYG Keyboard Canvas ──
                StudioKeyboardCanvas(
                    state = studioState,
                    onSelectKey = { id -> applyChange { controller.selectKey(id) } },
                    onMoveKeyTo = { srcId, dstRow, dstIdx ->
                        applyChange { controller.moveKeyTo(srcId, dstRow, dstIdx) }
                    },
                )
            }
        }
    }

    if (showRenameDialog) {
        var draftName by remember(layoutDisplayName) { mutableStateOf(layoutDisplayName) }
        val draftValid = draftName.isNotBlank() && (
            (startIsCustom && LayoutUtilsCustom.getLayoutName(draftName, LayoutType.MAIN, locale) == initialLayoutName)
                || isNameValid?.let { it(LayoutUtilsCustom.getLayoutName(draftName, LayoutType.MAIN, locale)) } != false
        )
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.visual_studio_title)) },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    singleLine = true,
                    isError = !draftValid,
                    supportingText = if (!draftValid) {
                        { Text(stringResource(R.string.name_invalid)) }
                    } else null,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        layoutDisplayName = draftName.trim()
                        showRenameDialog = false
                    },
                    enabled = draftValid,
                ) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.visual_studio_discard_title)) },
            text = { Text(stringResource(R.string.visual_studio_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    onDismissRequest()
                }) { Text(stringResource(R.string.visual_studio_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.visual_studio_keep_editing))
                }
            },
        )
    }
}

@Composable
private fun StudioTopBar(
    layoutName: String,
    nameValid: Boolean,
    onClose: () -> Unit,
    onRenameClick: () -> Unit,
    onCodeEditorClick: () -> Unit,
    onSaveClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(android.R.string.cancel))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onRenameClick() }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = layoutName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (nameValid) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
            Text(
                text = stringResource(R.string.visual_studio_title),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(
            onClick = onCodeEditorClick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.height(34.dp),
        ) {
            Text("</>", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(6.dp))
        Button(
            onClick = onSaveClick,
            enabled = nameValid,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            modifier = Modifier.height(34.dp),
        ) {
            Text(stringResource(R.string.save), fontSize = 13.sp)
        }
    }
}

@Composable
private fun StudioPickerPalette(
    locale: Locale,
    isPopupsMode: Boolean,
    modifier: Modifier = Modifier,
    onPickTool: (ToolKeyPreset) -> Unit,
    onPickEmoji: (String) -> Unit,
    onPickChar: (String) -> Unit,
    onApplyPhrase: (String) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedEmojiCatIdx by remember { mutableIntStateOf(0) }
    var customPhrase by remember { mutableStateOf("") }
    val unicodeSections = remember(locale) { ScriptUnicodePalettes.sectionsForLocale(locale) }
    val maxPhraseLen = if (isPopupsMode) VisualLayoutStudioController.MAX_POPUP_LABEL_LENGTH
    else VisualLayoutStudioController.MAX_LABEL_LENGTH

    Column(modifier = modifier) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(stringResource(R.string.visual_studio_tab_tools), maxLines = 1, fontSize = 13.sp) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(stringResource(R.string.visual_studio_tab_emojis), maxLines = 1, fontSize = 13.sp) }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text(stringResource(R.string.visual_studio_tab_unicodes), maxLines = 1, fontSize = 13.sp) }
            )
        }

        when (selectedTab) {
            0 -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 86.dp),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(StudioToolPresets.all, key = { it.jsonLabel }) { preset ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .height(56.dp)
                                .clickable { onPickTool(preset) },
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            ) {
                                if (preset.iconResId != null) {
                                    Icon(
                                        painter = painterResource(preset.iconResId),
                                        contentDescription = preset.title,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .rotate(preset.iconRotationDegrees),
                                    )
                                } else {
                                    Text(
                                        preset.shortCapLabel,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = preset.title,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            1 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StudioEmojiCategories.all.forEachIndexed { idx, cat ->
                            FilterChip(
                                selected = selectedEmojiCatIdx == idx,
                                onClick = { selectedEmojiCatIdx = idx },
                                label = { Text(cat.title, fontSize = 12.sp) },
                            )
                        }
                    }
                    val activeCat = StudioEmojiCategories.all[selectedEmojiCatIdx]
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(activeCat.emojis) { emoji ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .height(40.dp)
                                    .clickable { onPickEmoji(emoji) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(emoji, fontSize = 20.sp)
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = customPhrase,
                            onValueChange = { if (it.length <= maxPhraseLen) customPhrase = it },
                            placeholder = { Text(stringResource(R.string.visual_studio_custom_phrase_hint), fontSize = 13.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = {
                                if (customPhrase.isNotBlank()) {
                                    onApplyPhrase(customPhrase)
                                    customPhrase = ""
                                }
                            },
                            enabled = customPhrase.isNotBlank(),
                        ) {
                            Text(stringResource(R.string.visual_studio_apply), fontSize = 12.sp)
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 42.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        unicodeSections.forEach { section ->
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                                )
                            }
                            items(section.chars) { ch ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .height(38.dp)
                                        .clickable { onPickChar(ch) },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(ch, fontSize = 17.sp, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioInspectorPanel(
    mode: InspectorMode,
    selectedKey: VisualKey?,
    activePopupSource: VisualPopupSource,
    onModeChange: (InspectorMode) -> Unit,
    onActivePopupSourceChange: (VisualPopupSource) -> Unit,
    onWidthChange: (Float) -> Unit,
    onResetWidth: () -> Unit,
    onRemovePopup: (VisualPopupSource, String) -> Unit,
    onReorderPopup: (VisualPopupSource, String, Int) -> Unit,
    onSetPrimaryHint: (String?) -> Unit,
    onResetPopups: () -> Unit,
) {
    val popupCount = selectedKey?.popups?.totalCount() ?: 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        // Mode switcher row: [Main Key] [Popups (N)]  +  [Reset popups]
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = mode == InspectorMode.MAIN_KEY,
                onClick = { onModeChange(InspectorMode.MAIN_KEY) },
                label = { Text(stringResource(R.string.visual_studio_mode_main), fontSize = 12.sp) },
                modifier = Modifier.height(30.dp),
            )
            FilterChip(
                selected = mode == InspectorMode.POPUPS,
                onClick = { onModeChange(InspectorMode.POPUPS) },
                label = { Text("${stringResource(R.string.visual_studio_mode_popups)} ($popupCount)", fontSize = 12.sp) },
                modifier = Modifier.height(30.dp),
            )
            Spacer(Modifier.weight(1f))
            if (mode == InspectorMode.POPUPS && selectedKey != null) {
                TextButton(
                    onClick = onResetPopups,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp),
                ) {
                    Text(stringResource(R.string.visual_studio_popup_reset), fontSize = 11.sp)
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        if (mode == InspectorMode.MAIN_KEY) {
            MainKeyWidthInspector(
                selectedKey = selectedKey,
                onWidthChange = onWidthChange,
                onResetWidth = onResetWidth,
            )
        } else {
            MultiSourcePopupInspector(
                selectedKey = selectedKey,
                activePopupSource = activePopupSource,
                onActivePopupSourceChange = onActivePopupSourceChange,
                onRemovePopup = onRemovePopup,
                onReorderPopup = onReorderPopup,
                onSetPrimaryHint = onSetPrimaryHint,
            )
        }
    }
}

@Composable
private fun MainKeyWidthInspector(
    selectedKey: VisualKey?,
    onWidthChange: (Float) -> Unit,
    onResetWidth: () -> Unit,
) {
    val currentWidth = (selectedKey?.width ?: 1.0f).let { if (it < 0f) 1.0f else it }
    var sliderValue by remember(selectedKey?.id, currentWidth) { mutableFloatStateOf(currentWidth) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Selected key preview cap with corner hint
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .widthIn(min = 52.dp, max = 88.dp)
                .height(44.dp),
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                val hint = selectedKey?.popups?.primaryHintLabel()
                if (hint != null) {
                    Text(
                        text = hint,
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp),
                    )
                }
                val iconRes = selectedKey?.displayIconResId()
                if (iconRes != null) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = selectedKey.label,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(selectedKey.displayIconRotationDegrees())
                            .align(Alignment.Center),
                    )
                } else {
                    Text(
                        text = selectedKey?.displayCapLabel() ?: "—",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }

        // Width-only slider control (NO Height slider)
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.visual_studio_width),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = String.format(Locale.US, "%.1f×", sliderValue),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            sliderValue = 1.0f
                            onResetWidth()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "−",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = selectedKey != null) {
                            val next = ((sliderValue - 0.1f) * 10f).roundToInt() / 10f
                            sliderValue = next.coerceIn(VisualLayoutSerializer.MIN_RELATIVE_WIDTH, VisualLayoutSerializer.MAX_RELATIVE_WIDTH)
                            onWidthChange(sliderValue)
                        }
                        .padding(horizontal = 6.dp),
                )
                Slider(
                    value = sliderValue,
                    onValueChange = { raw ->
                        val snapped = (raw * 10f).roundToInt() / 10f
                        sliderValue = snapped
                        onWidthChange(snapped)
                    },
                    valueRange = VisualLayoutSerializer.MIN_RELATIVE_WIDTH..VisualLayoutSerializer.MAX_RELATIVE_WIDTH,
                    steps = 24,
                    enabled = selectedKey != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp),
                )
                Text(
                    "+",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = selectedKey != null) {
                            val next = ((sliderValue + 0.1f) * 10f).roundToInt() / 10f
                            sliderValue = next.coerceIn(VisualLayoutSerializer.MIN_RELATIVE_WIDTH, VisualLayoutSerializer.MAX_RELATIVE_WIDTH)
                            onWidthChange(sliderValue)
                        }
                        .padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun MultiSourcePopupInspector(
    selectedKey: VisualKey?,
    activePopupSource: VisualPopupSource,
    onActivePopupSourceChange: (VisualPopupSource) -> Unit,
    onRemovePopup: (VisualPopupSource, String) -> Unit,
    onReorderPopup: (VisualPopupSource, String, Int) -> Unit,
    onSetPrimaryHint: (String?) -> Unit,
) {
    val popups = selectedKey?.popups ?: VisualKeyPopups()
    val primaryId = popups.allItemsInOrder().firstOrNull()?.id

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 156.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.visual_studio_popup_tap_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_layout),
            source = VisualPopupSource.LAYOUT,
            items = popups.layoutPopups,
            primaryHintId = primaryId,
            isActiveTarget = activePopupSource == VisualPopupSource.LAYOUT,
            canReorder = true,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.LAYOUT) },
            onTapItem = { onSetPrimaryHint(it.id) },
            onRemoveItem = { onRemovePopup(VisualPopupSource.LAYOUT, it.id) },
            onMoveLeft = { onReorderPopup(VisualPopupSource.LAYOUT, it.id, -1) },
            onMoveRight = { onReorderPopup(VisualPopupSource.LAYOUT, it.id, 1) },
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_language),
            source = VisualPopupSource.LANGUAGE,
            items = popups.languagePopups,
            primaryHintId = primaryId,
            isActiveTarget = activePopupSource == VisualPopupSource.LANGUAGE,
            canReorder = true,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.LANGUAGE) },
            onTapItem = { onSetPrimaryHint(it.id) },
            onRemoveItem = { onRemovePopup(VisualPopupSource.LANGUAGE, it.id) },
            onMoveLeft = { onReorderPopup(VisualPopupSource.LANGUAGE, it.id, -1) },
            onMoveRight = { onReorderPopup(VisualPopupSource.LANGUAGE, it.id, 1) },
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_number),
            source = VisualPopupSource.NUMBER_ROW,
            items = listOfNotNull(popups.numberPopup),
            primaryHintId = primaryId,
            isActiveTarget = activePopupSource == VisualPopupSource.NUMBER_ROW,
            canReorder = false,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.NUMBER_ROW) },
            onTapItem = { onSetPrimaryHint(it.id) },
            onRemoveItem = { onRemovePopup(VisualPopupSource.NUMBER_ROW, it.id) },
            onMoveLeft = {},
            onMoveRight = {},
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_symbols),
            source = VisualPopupSource.SYMBOLS,
            items = listOfNotNull(popups.symbolPopup),
            primaryHintId = primaryId,
            isActiveTarget = activePopupSource == VisualPopupSource.SYMBOLS,
            canReorder = false,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.SYMBOLS) },
            onTapItem = { onSetPrimaryHint(it.id) },
            onRemoveItem = { onRemovePopup(VisualPopupSource.SYMBOLS, it.id) },
            onMoveLeft = {},
            onMoveRight = {},
        )
    }
}

@Composable
private fun PopupSourceRow(
    title: String,
    @Suppress("UNUSED_PARAMETER") source: VisualPopupSource,
    items: List<VisualPopupItem>,
    primaryHintId: String?,
    isActiveTarget: Boolean,
    canReorder: Boolean,
    onSelectTarget: () -> Unit,
    onTapItem: (VisualPopupItem) -> Unit,
    onRemoveItem: (VisualPopupItem) -> Unit,
    onMoveLeft: (VisualPopupItem) -> Unit,
    onMoveRight: (VisualPopupItem) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = if (isActiveTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .clickable { onSelectTarget() }
                .padding(end = 2.dp),
        ) {
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isActiveTarget) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            )
        }

        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.visual_studio_popup_none),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else {
            items.forEachIndexed { idx, item ->
                val isPrimary = item.id == primaryHintId
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isPrimary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (isPrimary) 1.5.dp else 0.75.dp,
                        color = if (isPrimary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        if (canReorder && idx > 0) {
                            Text(
                                "‹",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clickable { onMoveLeft(item) }
                                    .padding(horizontal = 2.dp),
                            )
                        }
                        Text(
                            text = if (isPrimary) "★ ${item.displayLabel()}" else item.displayLabel(),
                            fontSize = 13.sp,
                            fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.Medium,
                            color = if (isPrimary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .clickable { onTapItem(item) }
                                .padding(horizontal = 3.dp),
                        )
                        if (canReorder && idx < items.lastIndex) {
                            Text(
                                "›",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clickable { onMoveRight(item) }
                                    .padding(horizontal = 2.dp),
                            )
                        }
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onRemoveItem(item) }
                                .padding(start = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioActionBar(
    canUndo: Boolean,
    canRedo: Boolean,
    canDeleteKey: Boolean,
    canAddRow: Boolean,
    canDeleteRow: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onAddKey: () -> Unit,
    onDeleteKey: () -> Unit,
    onAddRow: () -> Unit,
    onDeleteRow: () -> Unit,
    onReset: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ActionIconButton(R.drawable.ic_undo_rounded, "Undo", enabled = canUndo, onClick = onUndo)
        ActionIconButton(R.drawable.ic_redo_rounded, "Redo", enabled = canRedo, onClick = onRedo)
        ActionChipButton("+Key", enabled = true, onClick = onAddKey)
        ActionIconButton(R.drawable.ic_bin_rounded, stringResource(R.string.visual_studio_delete_key), enabled = canDeleteKey, onClick = onDeleteKey)
        ActionChipButton("+Row", enabled = canAddRow, onClick = onAddRow)
        ActionChipButton("−Row", enabled = canDeleteRow, onClick = onDeleteRow)
        ActionChipButton("↻", enabled = true, onClick = onReset)
        Spacer(Modifier.width(4.dp))
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Left", enabled = true, rotationDegrees = 0f, onClick = onMoveLeft)
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Up", enabled = true, rotationDegrees = 90f, onClick = onMoveUp)
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Down", enabled = true, rotationDegrees = 270f, onClick = onMoveDown)
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Right", enabled = true, rotationDegrees = 180f, onClick = onMoveRight)
    }
}

@Composable
private fun ActionIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    enabled: Boolean,
    rotationDegrees: Float = 0f,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
        modifier = Modifier.height(30.dp),
        colors = ButtonDefaults.filledTonalButtonColors(),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            modifier = Modifier
                .size(16.dp)
                .rotate(rotationDegrees),
        )
    }
}

@Composable
private fun ActionChipButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
        modifier = Modifier.height(30.dp),
        colors = ButtonDefaults.filledTonalButtonColors(),
    ) {
        Text(text, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun StudioKeyboardCanvas(
    state: VisualLayoutState,
    onSelectKey: (String) -> Unit,
    onMoveKeyTo: (sourceKeyId: String, targetRowIndex: Int, targetKeyIndex: Int) -> Unit,
) {
    val rowBounds = remember { mutableStateMapOf<Int, Rect>() }
    val keyBounds = remember { mutableStateMapOf<String, Rect>() }
    var canvasOrigin by remember { mutableStateOf(Offset.Zero) }

    var draggingKeyId by remember { mutableStateOf<String?>(null) }
    var dragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    var dropTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    fun resolveDropTarget(fingerRoot: Offset): Pair<Int, Int>? {
        val targetRow = rowBounds.entries.minByOrNull { (_, rect) ->
            when {
                fingerRoot.y < rect.top -> rect.top - fingerRoot.y
                fingerRoot.y > rect.bottom -> fingerRoot.y - rect.bottom
                else -> 0f
            }
        }?.key ?: return null

        val rowKeys = state.rows.getOrNull(targetRow)?.keys ?: return null
        var insertIdx = rowKeys.size
        for (i in rowKeys.indices) {
            val rect = keyBounds[rowKeys[i].id] ?: continue
            if (fingerRoot.x < rect.center.x) {
                insertIdx = i
                break
            }
        }
        return targetRow to insertIdx
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .onGloballyPositioned { canvasOrigin = it.boundsInRoot().topLeft }
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            state.rows.forEachIndexed { rowIdx, row ->
                val isDropRow = dropTarget?.first == rowIdx
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (isDropRow) Modifier.border(
                                1.5.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                RoundedCornerShape(8.dp)
                            ) else Modifier
                        )
                        .onGloballyPositioned { coords -> rowBounds[rowIdx] = coords.boundsInRoot() },
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    row.keys.forEachIndexed { keyIdx, key ->
                        val isSelected = key.id == state.selectedKeyId
                        val isDragging = key.id == draggingKeyId
                        val weight = key.width.let { if (it <= 0f) 1.0f else it }.coerceIn(0.5f, 3.0f)
                        val isDropSlot = dropTarget?.first == rowIdx && dropTarget?.second == keyIdx
                        val cornerHint = key.popups.primaryHintLabel()
                        val iconRes = key.displayIconResId()

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                isSelected -> MaterialTheme.colorScheme.primaryContainer
                                key.keyType == VisualKeyType.ACTION -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            border = when {
                                isDropSlot -> BorderStroke(2.dp, MaterialTheme.colorScheme.tertiary)
                                isSelected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                else -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                            },
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxSize()
                                .alpha(if (isDragging) 0.35f else 1f)
                                .onGloballyPositioned { coords -> keyBounds[key.id] = coords.boundsInRoot() }
                                .clickable { onSelectKey(key.id) }
                                .pointerInput(key.id, state.rows.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { localOffset ->
                                            val rect = keyBounds[key.id]
                                            draggingKeyId = key.id
                                            onSelectKey(key.id)
                                            dragFingerRoot = (rect?.topLeft ?: Offset.Zero) + localOffset
                                            dropTarget = resolveDropTarget(dragFingerRoot)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragFingerRoot += dragAmount
                                            dropTarget = resolveDropTarget(dragFingerRoot)
                                        },
                                        onDragEnd = {
                                            val srcId = draggingKeyId
                                            val target = dropTarget
                                            draggingKeyId = null
                                            dropTarget = null
                                            if (srcId != null && target != null) {
                                                onMoveKeyTo(srcId, target.first, target.second)
                                            }
                                        },
                                        onDragCancel = {
                                            draggingKeyId = null
                                            dropTarget = null
                                        },
                                    )
                                },
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp)) {
                                if (cornerHint != null) {
                                    Text(
                                        text = cornerHint,
                                        fontSize = 10.sp,
                                        lineHeight = 11.sp,
                                        color = (if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.78f),
                                        maxLines = 1,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 2.dp, end = 2.dp),
                                    )
                                }
                                if (iconRes != null) {
                                    Icon(
                                        painter = painterResource(iconRes),
                                        contentDescription = key.label,
                                        tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .rotate(key.displayIconRotationDegrees())
                                            .align(Alignment.Center),
                                    )
                                } else {
                                    Text(
                                        text = key.displayCapLabel(),
                                        fontSize = if (key.displayCapLabel().length > 3) 11.sp else 19.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.align(Alignment.Center),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Non-interactive preview of Bottom Functional Row (editable in Phase 3)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .alpha(0.55f),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                PreviewBottomKey("?123", Modifier.weight(1.5f))
                PreviewBottomKey(",", Modifier.weight(1f))
                PreviewBottomKey(stringResource(R.string.visual_studio_bottom_row_preview), Modifier.weight(4.5f))
                PreviewBottomKey(".", Modifier.weight(1f))
                PreviewBottomKey("↵", Modifier.weight(1.5f))
            }
        }

        // Floating drag ghost preview
        val draggedKey = draggingKeyId?.let { id -> state.rows.asSequence().flatMap { it.keys }.firstOrNull { it.id == id } }
        if (draggedKey != null) {
            val localPos = dragFingerRoot - canvasOrigin
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset((localPos.x - 40f).roundToInt(), (localPos.y - 60f).roundToInt()) }
                    .size(width = 58.dp, height = 46.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val dragIcon = draggedKey.displayIconResId()
                    if (dragIcon != null) {
                        Icon(
                            painter = painterResource(dragIcon),
                            contentDescription = draggedKey.label,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(draggedKey.displayIconRotationDegrees()),
                        )
                    } else {
                        Text(
                            text = draggedKey.displayCapLabel(),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewBottomKey(label: String, modifier: Modifier) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                text = label,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
