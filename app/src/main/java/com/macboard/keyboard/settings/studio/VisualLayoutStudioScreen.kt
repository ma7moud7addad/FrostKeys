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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsSubtype
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutUtils
import com.macboard.keyboard.latin.utils.LayoutUtilsCustom
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.getStringResourceOrName
import com.macboard.keyboard.latin.utils.mainLayoutName
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.settings.SettingsActivity
import java.util.Locale
import kotlin.math.roundToInt

private enum class InspectorMode {
    MAIN_KEY,
    POPUPS,
}

/**
 * Full-screen Keys Cafe-style Visual Layout Studio dialog (Phases 1, 2, and 3 Final).
 *
 * - Top App Bar: Close, Layout Name (tap to rename), live `Test`, `</>` Code Editor escape hatch, `Save`.
 * - Page Switcher: `Main` | `Shift` (auto-shown for ShiftStateSelector layouts) | `Symbols` | `More`.
 * - Top Palette: 3-tab picker (`Tools`, `Emojis`, `Unicodes` + Custom Phrase) using pure VectorDrawables.
 * - Middle Inspector:
 *   - For Main/Shift/Symbols/More keys: `Main Key` (Width slider) | `Popups` (4-source editor).
 *   - For Bottom Functional Row keys: `Normal` | `URL` | `Email` context switcher + `Main Key` (Width / Auto Fill) | `Popups`.
 * - Bottom Canvas: Taller (`54dp`/row) WYSIWYG drag-and-drop canvas + interactive Bottom Functional Row.
 */
@Composable
fun VisualLayoutStudioDialog(
    initialLayoutName: String,
    startContent: String,
    locale: Locale,
    subtype: SettingsSubtype? = null,
    initialPage: StudioPage = StudioPage.MAIN,
    initialSelectBottomRow: Boolean = false,
    isNameValid: ((String) -> Boolean)?,
    onDismissRequest: () -> Unit,
    onOpenCodeEditor: (layoutType: LayoutType, layoutName: String, currentJson: String, currentDisplayName: String) -> Unit,
    onSavedLayouts: (savedByType: Map<LayoutType, String>) -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()

    val mainLayoutName = remember(initialLayoutName, initialPage, subtype) {
        if (initialPage == StudioPage.MAIN && !initialSelectBottomRow) initialLayoutName
        else subtype?.mainLayoutName() ?: SubtypeLocaleUtils.QWERTY
    }
    val functionalLayoutName = remember(initialLayoutName, initialSelectBottomRow, subtype) {
        if (initialSelectBottomRow) initialLayoutName
        else subtype?.layoutName(LayoutType.FUNCTIONAL) ?: Settings.readDefaultLayoutName(LayoutType.FUNCTIONAL, prefs)
    }
    val symbolsLayoutName = remember(initialLayoutName, initialPage, subtype) {
        if (initialPage == StudioPage.SYMBOLS) initialLayoutName
        else subtype?.layoutName(LayoutType.SYMBOLS) ?: Settings.readDefaultLayoutName(LayoutType.SYMBOLS, prefs)
    }
    val moreSymbolsLayoutName = remember(initialLayoutName, initialPage, subtype) {
        if (initialPage == StudioPage.MORE_SYMBOLS) initialLayoutName
        else subtype?.layoutName(LayoutType.MORE_SYMBOLS) ?: Settings.readDefaultLayoutName(LayoutType.MORE_SYMBOLS, prefs)
    }

    val primaryLayoutType = when {
        initialSelectBottomRow -> LayoutType.FUNCTIONAL
        initialPage == StudioPage.SYMBOLS -> LayoutType.SYMBOLS
        initialPage == StudioPage.MORE_SYMBOLS -> LayoutType.MORE_SYMBOLS
        else -> LayoutType.MAIN
    }
    val startIsCustom = LayoutUtilsCustom.isCustomLayout(initialLayoutName)
    val initialDisplayName = remember(initialLayoutName) {
        if (startIsCustom) LayoutUtilsCustom.getDisplayName(initialLayoutName)
        else initialLayoutName.getStringResourceOrName("layout_", ctx)
    }

    var layoutDisplayName by remember { mutableStateOf(initialDisplayName) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showTestDialog by remember { mutableStateOf(false) }
    var activePage by remember { mutableStateOf(initialPage) }
    var inspectorMode by remember { mutableStateOf(InspectorMode.MAIN_KEY) }
    var activePopupSource by remember { mutableStateOf(VisualPopupSource.LAYOUT) }

    val popupResolver = remember(locale, subtype) {
        runCatching { PopupSourceResolver.create(ctx, locale, subtype) }.getOrNull()
    }

    val rawMainContent = remember(startContent, mainLayoutName, primaryLayoutType) {
        if (primaryLayoutType == LayoutType.MAIN) startContent
        else runCatching {
            if (LayoutUtilsCustom.isCustomLayout(mainLayoutName)) {
                LayoutUtilsCustom.getLayoutFile(mainLayoutName, LayoutType.MAIN, ctx).readText()
            } else {
                LayoutUtils.getContentWithPlus(mainLayoutName, locale, ctx)
            }
        }.getOrDefault(startContent)
    }
    val rawFunctionalContent = remember(startContent, functionalLayoutName, primaryLayoutType) {
        if (primaryLayoutType == LayoutType.FUNCTIONAL) startContent
        else runCatching {
            LayoutUtils.getContent(LayoutType.FUNCTIONAL, functionalLayoutName, ctx)
        }.getOrDefault("")
    }
    val rawSymbolsContent = remember(startContent, symbolsLayoutName, primaryLayoutType) {
        if (primaryLayoutType == LayoutType.SYMBOLS) startContent
        else runCatching {
            LayoutUtils.getContent(LayoutType.SYMBOLS, symbolsLayoutName, ctx)
        }.getOrDefault("")
    }
    val rawMoreSymbolsContent = remember(startContent, moreSymbolsLayoutName, primaryLayoutType) {
        if (primaryLayoutType == LayoutType.MORE_SYMBOLS) startContent
        else runCatching {
            LayoutUtils.getContent(LayoutType.MORE_SYMBOLS, moreSymbolsLayoutName, ctx)
        }.getOrDefault("")
    }

    val mainController = remember(rawMainContent, rawFunctionalContent, popupResolver) {
        val bottomKeys = FunctionalLayoutSerializer.loadBottomRow(rawFunctionalContent, popupResolver)
        val initial = VisualLayoutSerializer.loadFromLayout(rawMainContent, locale, popupResolver, bottomKeys)
        val adjusted = if (initialSelectBottomRow && bottomKeys.isNotEmpty()) {
            val preferred = bottomKeys.firstOrNull { it.role == BottomKeyRole.COMMA } ?: bottomKeys.first()
            initial.copy(selectedKeyId = null, selectedBottomKeyId = preferred.id)
        } else initial
        VisualLayoutStudioController(initialState = adjusted, popupResolver = popupResolver)
    }
    val symbolsController = remember(rawSymbolsContent) {
        VisualLayoutStudioController(
            initialState = VisualLayoutSerializer.loadFromLayout(rawSymbolsContent, locale, popupResolver = null),
            popupResolver = null,
        )
    }
    val moreSymbolsController = remember(rawMoreSymbolsContent) {
        VisualLayoutStudioController(
            initialState = VisualLayoutSerializer.loadFromLayout(rawMoreSymbolsContent, locale, popupResolver = null),
            popupResolver = null,
        )
    }

    var revision by remember { mutableIntStateOf(0) }
    val activeController = when (activePage) {
        StudioPage.MAIN, StudioPage.SHIFT -> mainController
        StudioPage.SYMBOLS -> symbolsController
        StudioPage.MORE_SYMBOLS -> moreSymbolsController
    }
    val studioState = remember(revision, activePage) { activeController.state }
    val selectedKey = studioState.selectedKey()
    val selectedBottomKey = if (activePage == StudioPage.MAIN) studioState.selectedBottomKey() else null
    val hasShiftLayer = remember(revision) { mainController.state.hasShiftLayer() }
    val isAnyDirty = remember(revision) {
        mainController.isDirty || symbolsController.isDirty || moreSymbolsController.isDirty
    }

    fun applyChange(action: () -> Unit) {
        action()
        revision++
    }

    val nameValid = layoutDisplayName.isNotBlank() && (
        (startIsCustom && LayoutUtilsCustom.getLayoutName(layoutDisplayName, primaryLayoutType, locale) == initialLayoutName)
            || isNameValid?.let { it(LayoutUtilsCustom.getLayoutName(layoutDisplayName, primaryLayoutType, locale)) } != false
    )

    fun saveSingleLayout(
        type: LayoutType,
        compiledJson: String,
        originalName: String,
        preferredDisplayName: String,
    ): String? {
        if (!LayoutUtilsCustom.checkLayout(compiledJson, ctx)) {
            Toast.makeText(ctx, ctx.getString(R.string.layout_error, "Invalid ${type.name.lowercase(Locale.US)} layout"), Toast.LENGTH_LONG).show()
            return null
        }
        val origIsCustom = LayoutUtilsCustom.isCustomLayout(originalName)
        val existingNames = LayoutUtilsCustom.getLayoutFiles(type, ctx, if (type == LayoutType.MAIN) locale else null).map { it.name }.toSet()
        var candidateDisplay = preferredDisplayName.trim().ifEmpty { "custom" }
        var newName = LayoutUtilsCustom.getLayoutName(candidateDisplay, type, if (type == LayoutType.MAIN) locale else null)
        if (!origIsCustom && newName in existingNames) {
            var suffix = 2
            while (newName in existingNames && suffix < 50) {
                candidateDisplay = "${preferredDisplayName.trim()}_$suffix"
                newName = LayoutUtilsCustom.getLayoutName(candidateDisplay, type, if (type == LayoutType.MAIN) locale else null)
                suffix++
            }
        }
        if (origIsCustom && originalName != newName && type == primaryLayoutType) {
            LayoutUtilsCustom.getLayoutFile(originalName, type, ctx).delete()
            SubtypeSettings.onRenameLayout(type, originalName, newName, ctx)
        }
        LayoutUtilsCustom.getLayoutFile(newName, type, ctx).writeText(compiledJson)
        return newName
    }

    fun saveAllLayouts(dismissAfter: Boolean): Boolean {
        val saved = LinkedHashMap<LayoutType, String>()
        val baseLabel = layoutDisplayName.trim().ifEmpty { initialDisplayName }

        // 1. Main layout
        if (mainController.isMainDirty || (primaryLayoutType == LayoutType.MAIN && !mainController.isBottomRowDirty && !symbolsController.isDirty && !moreSymbolsController.isDirty)) {
            val compiledMain = VisualLayoutSerializer.compileToHeliBoardJson(mainController.state)
            val savedMain = saveSingleLayout(LayoutType.MAIN, compiledMain, mainLayoutName, baseLabel) ?: return false
            saved[LayoutType.MAIN] = savedMain
        }

        // 2. Functional layout (ONLY when user actually edited bottom-row keys!)
        if (mainController.state.hasBottomRowEdits()) {
            val compiledFunc = FunctionalLayoutSerializer.compileFunctionalJson(rawFunctionalContent, mainController.state.bottomKeys)
            val funcDisplay = if (primaryLayoutType == LayoutType.FUNCTIONAL) baseLabel else "${baseLabel}_bottom"
            val savedFunc = saveSingleLayout(LayoutType.FUNCTIONAL, compiledFunc, functionalLayoutName, funcDisplay) ?: return false
            saved[LayoutType.FUNCTIONAL] = savedFunc
        }

        // 3. Symbols layout
        if (symbolsController.isDirty || (primaryLayoutType == LayoutType.SYMBOLS && saved.isEmpty())) {
            val compiledSym = VisualLayoutSerializer.compileToHeliBoardJson(symbolsController.state)
            val symDisplay = if (primaryLayoutType == LayoutType.SYMBOLS) baseLabel else "${baseLabel}_symbols"
            val savedSym = saveSingleLayout(LayoutType.SYMBOLS, compiledSym, symbolsLayoutName, symDisplay) ?: return false
            saved[LayoutType.SYMBOLS] = savedSym
        }

        // 4. More Symbols layout
        if (moreSymbolsController.isDirty || (primaryLayoutType == LayoutType.MORE_SYMBOLS && saved.isEmpty())) {
            val compiledMore = VisualLayoutSerializer.compileToHeliBoardJson(moreSymbolsController.state)
            val moreDisplay = if (primaryLayoutType == LayoutType.MORE_SYMBOLS) baseLabel else "${baseLabel}_more"
            val savedMore = saveSingleLayout(LayoutType.MORE_SYMBOLS, compiledMore, moreSymbolsLayoutName, moreDisplay) ?: return false
            saved[LayoutType.MORE_SYMBOLS] = savedMore
        }

        if (saved.isNotEmpty()) {
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
            onSavedLayouts(saved)
            (ctx.getActivity() as? SettingsActivity)?.prefChanged()
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
        if (dismissAfter) onDismissRequest()
        return true
    }

    fun requestClose() {
        if (isAnyDirty) showDiscardDialog = true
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
                    onTestClick = { showTestDialog = true },
                    onCodeEditorClick = {
                        val (codeType, codeName, compiled) = when {
                            activePage == StudioPage.MAIN && selectedBottomKey != null -> Triple(
                                LayoutType.FUNCTIONAL,
                                functionalLayoutName,
                                FunctionalLayoutSerializer.compileFunctionalJson(rawFunctionalContent, mainController.state.bottomKeys)
                            )
                            activePage == StudioPage.SYMBOLS -> Triple(
                                LayoutType.SYMBOLS,
                                symbolsLayoutName,
                                VisualLayoutSerializer.compileToHeliBoardJson(symbolsController.state)
                            )
                            activePage == StudioPage.MORE_SYMBOLS -> Triple(
                                LayoutType.MORE_SYMBOLS,
                                moreSymbolsLayoutName,
                                VisualLayoutSerializer.compileToHeliBoardJson(moreSymbolsController.state)
                            )
                            else -> Triple(
                                LayoutType.MAIN,
                                mainLayoutName,
                                VisualLayoutSerializer.compileToHeliBoardJson(mainController.state)
                            )
                        }
                        onOpenCodeEditor(codeType, codeName, compiled, layoutDisplayName)
                    },
                    onSaveClick = { saveAllLayouts(dismissAfter = true) },
                )

                // ── Compact Studio Page Switcher (Main | Shift | Symbols | More) ──
                StudioPageSwitcherRow(
                    activePage = activePage,
                    showShiftPage = hasShiftLayer,
                    onSelectPage = { page ->
                        activePage = page
                        if (page == StudioPage.SHIFT && mainController.state.selectedBottomKeyId != null) {
                            mainController.state.rows.firstOrNull()?.keys?.firstOrNull()?.id?.let {
                                applyChange { mainController.selectKey(it) }
                            }
                        }
                    },
                )
                HorizontalDivider()

                // ── Top Section: 3-Tab Categorized Picker Palette ───────────
                val isShiftPage = activePage == StudioPage.SHIFT
                StudioPickerPalette(
                    locale = locale,
                    isPopupsMode = inspectorMode == InspectorMode.POPUPS,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onPickTool = { preset ->
                        applyChange {
                            when {
                                selectedBottomKey != null && inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addPopupToSelectedBottomKey(preset.jsonLabel, VisualKeyType.ACTION)
                                selectedBottomKey != null ->
                                    activeController.assignTool(preset)
                                inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addToolPopupToSelected(preset)
                                else ->
                                    activeController.assignTool(preset, shiftLayer = isShiftPage)
                            }
                        }
                    },
                    onPickEmoji = { emoji ->
                        applyChange {
                            when {
                                selectedBottomKey != null && inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addPopupToSelectedBottomKey(emoji, VisualKeyType.EMOJI)
                                selectedBottomKey != null ->
                                    activeController.assignEmoji(emoji)
                                inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addPopupToSelected(emoji, VisualKeyType.EMOJI, activePopupSource)
                                else ->
                                    activeController.assignEmoji(emoji, shiftLayer = isShiftPage)
                            }
                        }
                    },
                    onPickChar = { ch ->
                        applyChange {
                            when {
                                selectedBottomKey != null && inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addPopupToSelectedBottomKey(ch, VisualKeyType.CHARACTER)
                                selectedBottomKey != null ->
                                    activeController.assignCharacter(ch)
                                inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addPopupToSelected(ch, VisualKeyType.CHARACTER, activePopupSource)
                                else ->
                                    activeController.assignCharacter(ch, shiftLayer = isShiftPage)
                            }
                        }
                    },
                    onApplyPhrase = { phrase ->
                        applyChange {
                            when {
                                selectedBottomKey != null && inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addPopupToSelectedBottomKey(phrase, VisualKeyType.PHRASE)
                                selectedBottomKey != null ->
                                    activeController.assignPhrase(phrase)
                                inspectorMode == InspectorMode.POPUPS ->
                                    activeController.addPopupToSelected(phrase, VisualKeyType.PHRASE, activePopupSource)
                                else ->
                                    activeController.assignPhrase(phrase, shiftLayer = isShiftPage)
                            }
                        }
                    },
                )

                HorizontalDivider()

                // ── Middle Section: Key / Bottom-Row Inspector ──────────────
                if (selectedBottomKey != null) {
                    BottomKeyInspectorPanel(
                        mode = inspectorMode,
                        selectedBottomKey = selectedBottomKey,
                        activeContext = studioState.activeBottomContext,
                        onModeChange = { inspectorMode = it },
                        onContextChange = { c -> applyChange { activeController.setBottomContext(c) } },
                        onWidthChange = { w -> applyChange { activeController.setSelectedBottomKeyWidth(w) } },
                        onSetAutoWidth = { applyChange { activeController.setSelectedBottomKeyAutoWidth() } },
                        onResetWidth = { applyChange { activeController.resetSelectedBottomKeyWidth() } },
                        onRemovePopup = { id -> applyChange { activeController.removePopupFromSelectedBottomKey(id) } },
                        onReorderPopup = { id, delta -> applyChange { activeController.reorderPopupInSelectedBottomKey(id, delta) } },
                        onResetContext = { applyChange { activeController.resetSelectedBottomContext() } },
                        onResetKey = { applyChange { activeController.resetSelectedBottomKey() } },
                    )
                } else {
                    StudioInspectorPanel(
                        mode = inspectorMode,
                        selectedKey = selectedKey,
                        isShiftLayer = isShiftPage,
                        activePopupSource = activePopupSource,
                        onModeChange = { inspectorMode = it },
                        onActivePopupSourceChange = { activePopupSource = it },
                        onWidthChange = { w -> applyChange { activeController.setSelectedKeyWidth(w) } },
                        onResetWidth = { applyChange { activeController.resetSelectedKeyWidth() } },
                        onRemovePopup = { src, id -> applyChange { activeController.removePopupFromSelected(src, id) } },
                        onReorderPopup = { src, id, delta -> applyChange { activeController.reorderPopupInSelected(src, id, delta) } },
                        onSetPrimaryHint = { id -> applyChange { activeController.setPrimaryHintPopupOnSelected(id) } },
                        onResetPopups = { applyChange { activeController.resetSelectedKeyPopups() } },
                    )
                }

                // ── Compact Editor Action Bar ───────────────────────────────
                val isPrimaryKeySelected = selectedBottomKey == null
                StudioActionBar(
                    canUndo = activeController.canUndo,
                    canRedo = activeController.canRedo,
                    canAddKey = isPrimaryKeySelected,
                    canDeleteKey = isPrimaryKeySelected && studioState.totalKeyCount() > 1,
                    canAddRow = isPrimaryKeySelected && studioState.rows.size < VisualLayoutStudioController.MAX_ROWS,
                    canDeleteRow = isPrimaryKeySelected && studioState.rows.size > 1,
                    canMove = isPrimaryKeySelected,
                    onUndo = { applyChange { activeController.undo() } },
                    onRedo = { applyChange { activeController.redo() } },
                    onAddKey = { applyChange { activeController.addKeyAfterSelected() } },
                    onDeleteKey = { applyChange { activeController.deleteSelectedKey() } },
                    onAddRow = { applyChange { activeController.addRow() } },
                    onDeleteRow = { applyChange { activeController.deleteSelectedRow() } },
                    onReset = { applyChange { activeController.reset() } },
                    onMoveLeft = { applyChange { activeController.moveSelectedKey(-1, 0) } },
                    onMoveRight = { applyChange { activeController.moveSelectedKey(1, 0) } },
                    onMoveUp = { applyChange { activeController.moveSelectedKey(0, -1) } },
                    onMoveDown = { applyChange { activeController.moveSelectedKey(0, 1) } },
                )

                // ── Bottom Section: Taller Interactive WYSIWYG Keyboard Canvas ──
                StudioKeyboardCanvas(
                    state = studioState,
                    isShiftLayer = isShiftPage,
                    showInteractiveBottomRow = activePage == StudioPage.MAIN && studioState.bottomKeys.isNotEmpty(),
                    onSelectKey = { id -> applyChange { activeController.selectKey(id) } },
                    onSelectBottomKey = { id -> applyChange { activeController.selectBottomKey(id) } },
                    onMoveKeyTo = { srcId, dstRow, dstIdx ->
                        applyChange { activeController.moveKeyTo(srcId, dstRow, dstIdx) }
                    },
                )
            }
        }
    }

    if (showTestDialog) {
        StudioLiveTestDialog(
            hasUnsavedChanges = isAnyDirty,
            onSaveAndApply = { saveAllLayouts(dismissAfter = false) },
            onDismissRequest = { showTestDialog = false },
        )
    }

    if (showRenameDialog) {
        var draftName by remember(layoutDisplayName) { mutableStateOf(layoutDisplayName) }
        val draftValid = draftName.isNotBlank() && (
            (startIsCustom && LayoutUtilsCustom.getLayoutName(draftName, primaryLayoutType, locale) == initialLayoutName)
                || isNameValid?.let { it(LayoutUtilsCustom.getLayoutName(draftName, primaryLayoutType, locale)) } != false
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
    onTestClick: () -> Unit,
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
                .padding(horizontal = 6.dp, vertical = 4.dp)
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
        FilledTonalButton(
            onClick = onTestClick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.height(34.dp),
        ) {
            Text(stringResource(R.string.visual_studio_test), fontSize = 12.sp)
        }
        Spacer(Modifier.width(4.dp))
        OutlinedButton(
            onClick = onCodeEditorClick,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.height(34.dp),
        ) {
            Text("</>", fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Spacer(Modifier.width(4.dp))
        Button(
            onClick = onSaveClick,
            enabled = nameValid,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier.height(34.dp),
        ) {
            Text(stringResource(R.string.save), fontSize = 12.sp)
        }
    }
}

@Composable
private fun StudioPageSwitcherRow(
    activePage: StudioPage,
    showShiftPage: Boolean,
    onSelectPage: (StudioPage) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val pages = buildList {
            add(StudioPage.MAIN to R.string.visual_studio_page_main)
            if (showShiftPage) add(StudioPage.SHIFT to R.string.visual_studio_page_shift)
            add(StudioPage.SYMBOLS to R.string.visual_studio_page_symbols)
            add(StudioPage.MORE_SYMBOLS to R.string.visual_studio_page_more_symbols)
        }
        pages.forEach { (page, labelRes) ->
            FilterChip(
                selected = activePage == page,
                onClick = { onSelectPage(page) },
                label = { Text(stringResource(labelRes), fontSize = 12.sp, maxLines = 1) },
                modifier = Modifier.height(30.dp),
            )
        }
    }
}

@Composable
private fun StudioLiveTestDialog(
    hasUnsavedChanges: Boolean,
    onSaveAndApply: () -> Boolean,
    onDismissRequest: () -> Unit,
) {
    var testText by remember { mutableStateOf("") }
    var testContext by remember { mutableStateOf(BottomRowContext.NORMAL) }
    var savedInDialog by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(R.string.visual_studio_test_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasUnsavedChanges && !savedInDialog) {
                    Text(
                        text = stringResource(R.string.visual_studio_test_save_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        BottomRowContext.NORMAL to R.string.visual_studio_ctx_normal,
                        BottomRowContext.URL to R.string.visual_studio_ctx_url,
                        BottomRowContext.EMAIL to R.string.visual_studio_ctx_email,
                    ).forEach { (ctxMode, labelRes) ->
                        FilterChip(
                            selected = testContext == ctxMode,
                            onClick = { testContext = ctxMode },
                            label = { Text(stringResource(labelRes), fontSize = 11.sp) },
                            modifier = Modifier.height(28.dp),
                        )
                    }
                }
                val kbType = when (testContext) {
                    BottomRowContext.NORMAL -> KeyboardType.Text
                    BottomRowContext.URL -> KeyboardType.Uri
                    BottomRowContext.EMAIL -> KeyboardType.Email
                }
                OutlinedTextField(
                    value = testText,
                    onValueChange = { testText = it },
                    placeholder = { Text(stringResource(R.string.visual_studio_test_placeholder), fontSize = 13.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = kbType),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
        },
        confirmButton = {
            if (hasUnsavedChanges && !savedInDialog) {
                Button(onClick = {
                    if (onSaveAndApply()) savedInDialog = true
                }) {
                    Text(stringResource(R.string.visual_studio_save_and_test))
                }
            } else {
                TextButton(onClick = onDismissRequest) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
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
private fun BottomKeyInspectorPanel(
    mode: InspectorMode,
    selectedBottomKey: VisualBottomKey,
    activeContext: BottomRowContext,
    onModeChange: (InspectorMode) -> Unit,
    onContextChange: (BottomRowContext) -> Unit,
    onWidthChange: (Float) -> Unit,
    onSetAutoWidth: () -> Unit,
    onResetWidth: () -> Unit,
    onRemovePopup: (String) -> Unit,
    onReorderPopup: (String, Int) -> Unit,
    onResetContext: () -> Unit,
    onResetKey: () -> Unit,
) {
    val effectiveContext = if (selectedBottomKey.supportsContexts) activeContext else BottomRowContext.NORMAL
    val cfg = selectedBottomKey.configFor(effectiveContext)
    val isAutoWidth = selectedBottomKey.width < 0f
    val currentWidth = if (isAutoWidth) 1.5f else selectedBottomKey.width
    var sliderValue by remember(selectedBottomKey.id, currentWidth) { mutableFloatStateOf(currentWidth) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Context pills (Normal | URL | Email) when supported
        if (selectedBottomKey.supportsContexts) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    BottomRowContext.NORMAL to R.string.visual_studio_ctx_normal,
                    BottomRowContext.URL to R.string.visual_studio_ctx_url,
                    BottomRowContext.EMAIL to R.string.visual_studio_ctx_email,
                ).forEach { (ctxMode, labelRes) ->
                    FilterChip(
                        selected = activeContext == ctxMode,
                        onClick = { onContextChange(ctxMode) },
                        label = { Text(stringResource(labelRes), fontSize = 11.sp) },
                        modifier = Modifier.height(28.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = onResetContext,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(stringResource(R.string.visual_studio_reset_context), fontSize = 11.sp)
                }
            }
        }

        // Mode switcher: [Main Key] [Popups (N)] + [Reset key]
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
                label = { Text("${stringResource(R.string.visual_studio_mode_popups)} (${cfg.popups.size})", fontSize = 12.sp) },
                modifier = Modifier.height(30.dp),
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onResetKey,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp),
            ) {
                Text(stringResource(R.string.visual_studio_reset_key), fontSize = 11.sp)
            }
        }

        if (mode == InspectorMode.MAIN_KEY) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Bottom key preview card
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .widthIn(min = 52.dp, max = 88.dp)
                        .height(44.dp),
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                        val iconRes = selectedBottomKey.displayIconResId(effectiveContext)
                        if (iconRes != null) {
                            Icon(
                                painter = painterResource(iconRes),
                                contentDescription = cfg.label,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .size(20.dp)
                                    .rotate(selectedBottomKey.displayIconRotationDegrees(effectiveContext))
                                    .align(Alignment.Center),
                            )
                        } else {
                            Text(
                                text = selectedBottomKey.displayCapLabel(effectiveContext),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                    }
                }

                // Width slider + Auto (Fill) toggle for Space / bottom keys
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (selectedBottomKey.role == BottomKeyRole.SPACE) {
                                FilterChip(
                                    selected = isAutoWidth,
                                    onClick = {
                                        if (isAutoWidth) onWidthChange(sliderValue) else onSetAutoWidth()
                                    },
                                    label = { Text(stringResource(R.string.visual_studio_width_auto), fontSize = 10.sp) },
                                    modifier = Modifier.height(24.dp),
                                )
                            }
                            Text(
                                text = if (isAutoWidth) "Auto" else String.format(Locale.US, "%.1f×", sliderValue),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onResetWidth() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "−",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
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
                                .clickable {
                                    val next = ((sliderValue + 0.1f) * 10f).roundToInt() / 10f
                                    sliderValue = next.coerceIn(VisualLayoutSerializer.MIN_RELATIVE_WIDTH, VisualLayoutSerializer.MAX_RELATIVE_WIDTH)
                                    onWidthChange(sliderValue)
                                }
                                .padding(horizontal = 6.dp),
                        )
                    }
                }
            }
        } else {
            // Per-context popups row
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.visual_studio_popup_tap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (cfg.popups.isEmpty()) {
                        Text(
                            text = stringResource(R.string.visual_studio_popup_none),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    } else {
                        cfg.popups.forEachIndexed { idx, item ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (idx == 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = if (idx == 0) 1.5.dp else 0.75.dp,
                                    color = if (idx == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                ) {
                                    if (idx > 0) {
                                        Text(
                                            "‹",
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .clickable { onReorderPopup(item.id, -1) }
                                                .padding(horizontal = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = item.displayLabel(),
                                        fontSize = 13.sp,
                                        fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium,
                                        color = if (idx == 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 3.dp),
                                    )
                                    if (idx < cfg.popups.lastIndex) {
                                        Text(
                                            "›",
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .clickable { onReorderPopup(item.id, 1) }
                                                .padding(horizontal = 2.dp),
                                        )
                                    }
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable { onRemovePopup(item.id) }
                                            .padding(start = 2.dp),
                                    )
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
    isShiftLayer: Boolean,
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
            if (!isShiftLayer) {
                FilterChip(
                    selected = mode == InspectorMode.POPUPS,
                    onClick = { onModeChange(InspectorMode.POPUPS) },
                    label = { Text("${stringResource(R.string.visual_studio_mode_popups)} ($popupCount)", fontSize = 12.sp) },
                    modifier = Modifier.height(30.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.visual_studio_shift_layer_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.weight(1f))
            if (!isShiftLayer && mode == InspectorMode.POPUPS && selectedKey != null) {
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

        if (isShiftLayer || mode == InspectorMode.MAIN_KEY) {
            MainKeyWidthInspector(
                selectedKey = selectedKey,
                isShiftLayer = isShiftLayer,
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
    isShiftLayer: Boolean,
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
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .widthIn(min = 52.dp, max = 88.dp)
                .height(44.dp),
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                val hint = if (isShiftLayer) selectedKey?.label else selectedKey?.popups?.primaryHintLabel()
                if (hint != null) {
                    Text(
                        text = hint,
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp),
                    )
                }
                val iconRes = selectedKey?.displayIconResId(isShiftLayer)
                if (iconRes != null) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = selectedKey.label,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(selectedKey.displayIconRotationDegrees(isShiftLayer))
                            .align(Alignment.Center),
                    )
                } else {
                    Text(
                        text = selectedKey?.displayCapLabel(isShiftLayer) ?: "—",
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
    canAddKey: Boolean,
    canDeleteKey: Boolean,
    canAddRow: Boolean,
    canDeleteRow: Boolean,
    canMove: Boolean,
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
        ActionChipButton("+Key", enabled = canAddKey, onClick = onAddKey)
        ActionIconButton(R.drawable.ic_bin_rounded, stringResource(R.string.visual_studio_delete_key), enabled = canDeleteKey, onClick = onDeleteKey)
        ActionChipButton("+Row", enabled = canAddRow, onClick = onAddRow)
        ActionChipButton("−Row", enabled = canDeleteRow, onClick = onDeleteRow)
        ActionChipButton("↻", enabled = true, onClick = onReset)
        Spacer(Modifier.width(4.dp))
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Left", enabled = canMove, rotationDegrees = 0f, onClick = onMoveLeft)
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Up", enabled = canMove, rotationDegrees = 90f, onClick = onMoveUp)
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Down", enabled = canMove, rotationDegrees = 270f, onClick = onMoveDown)
        ActionIconButton(R.drawable.ic_dpad_left_rounded, "Right", enabled = canMove, rotationDegrees = 180f, onClick = onMoveRight)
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
    isShiftLayer: Boolean,
    showInteractiveBottomRow: Boolean,
    onSelectKey: (String) -> Unit,
    onSelectBottomKey: (String) -> Unit,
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
                        val cornerHint = if (isShiftLayer) key.label else key.popups.primaryHintLabel()
                        val iconRes = key.displayIconResId(isShiftLayer)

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
                                            .rotate(key.displayIconRotationDegrees(isShiftLayer))
                                            .align(Alignment.Center),
                                    )
                                } else {
                                    val cap = key.displayCapLabel(isShiftLayer)
                                    Text(
                                        text = cap,
                                        fontSize = if (cap.length > 3) 11.sp else 19.sp,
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

            // Phase 3: Interactive Bottom Functional Row (selectable with per-context Normal/URL/Email editing)
            if (showInteractiveBottomRow) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.bottomKeys.forEach { bk ->
                        val isSelected = bk.id == state.selectedBottomKeyId
                        val weight = when {
                            bk.width < 0f -> 3.6f // Auto/Fill spacebar visual proportion
                            else -> bk.width.coerceIn(0.5f, 3.0f)
                        }
                        val cfg = bk.configFor(state.activeBottomContext)
                        val hint = cfg.primaryHintLabel()
                        val iconRes = bk.displayIconResId(state.activeBottomContext)

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                isSelected -> MaterialTheme.colorScheme.primaryContainer
                                bk.role == BottomKeyRole.ACTION -> MaterialTheme.colorScheme.tertiaryContainer
                                bk.role == BottomKeyRole.SPACE -> MaterialTheme.colorScheme.surfaceContainerHighest
                                else -> MaterialTheme.colorScheme.secondaryContainer
                            },
                            border = when {
                                isSelected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                bk.isEdited() -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                                else -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                            },
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxSize()
                                .clickable { onSelectBottomKey(bk.id) },
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp)) {
                                if (hint != null) {
                                    Text(
                                        text = hint,
                                        fontSize = 9.sp,
                                        lineHeight = 10.sp,
                                        color = (if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.75f),
                                        maxLines = 1,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 2.dp, end = 2.dp),
                                    )
                                }
                                if (iconRes != null) {
                                    Icon(
                                        painter = painterResource(iconRes),
                                        contentDescription = cfg.label,
                                        tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .size(19.dp)
                                            .rotate(bk.displayIconRotationDegrees(state.activeBottomContext))
                                            .align(Alignment.Center),
                                    )
                                } else {
                                    val cap = bk.displayCapLabel(state.activeBottomContext)
                                    Text(
                                        text = cap,
                                        fontSize = if (cap.length > 3) 11.sp else 16.sp,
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
                    val dragIcon = draggedKey.displayIconResId(isShiftLayer)
                    if (dragIcon != null) {
                        Icon(
                            painter = painterResource(dragIcon),
                            contentDescription = draggedKey.label,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(draggedKey.displayIconRotationDegrees(isShiftLayer)),
                        )
                    } else {
                        Text(
                            text = draggedKey.displayCapLabel(isShiftLayer),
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
