// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import android.content.Context
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
import androidx.core.content.edit
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsSubtype
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutType.Companion.displayNameId
import com.macboard.keyboard.latin.utils.LayoutUtils
import com.macboard.keyboard.latin.utils.LayoutUtilsCustom
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.getActivity
import com.macboard.keyboard.latin.utils.getStringResourceOrName
import com.macboard.keyboard.latin.utils.mainLayoutName
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.settings.SettingsActivity
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private enum class InspectorMode {
    MAIN_KEY,
    POPUPS,
}

private sealed interface PaletteDropTarget {
    data class ContentRow(val rowIndex: Int, val insertIndex: Int) : PaletteDropTarget
    data class BottomRow(val insertIndex: Int) : PaletteDropTarget
}

private val STUDIO_SECONDARY_TYPES: List<LayoutType> = listOf(
    LayoutType.SYMBOLS,
    LayoutType.MORE_SYMBOLS,
    LayoutType.NUMBER_ROW,
    LayoutType.NUMBER,
    LayoutType.NUMPAD,
    LayoutType.NUMPAD_LANDSCAPE,
    LayoutType.PHONE,
    LayoutType.PHONE_SYMBOLS,
    LayoutType.DPAD,
    LayoutType.EMOJI_BOTTOM,
    LayoutType.CLIPBOARD_BOTTOM,
)

/**
 * Full-screen Keys Cafe-style Visual Layout Studio dialog with true 1:1 real-keyboard preview:
 *
 * - Horizontally scrollable `LazyRow` page switcher covering all keyboard pages:
 *   `Main`, `Shift` (auto-shown for ShiftStateSelector layouts), `Symbols`, `More`,
 *   `Number Row`, `Number`, `Numpad`, `Phone`, `Phone Symbols`, and `D-Pad`.
 * - 1:1 Functional Row 0 (`Shift`/`=\<`/`?123` + `Delete`) and Row 1 (Bottom Functional Row)
 *   rendered inline on `Main`, `Symbols`, `More Symbols`, and `D-Pad` (respecting `NoShiftKey`).
 * - Native `Placeholder` dashed-outline spacer key (`0.2×..3.0×`), multi-source popup editor,
 *   per-context `Normal`/`URL`/`Email` bottom-row editor, live `Test` dialog, and `</>` escape hatch.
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

    val primaryLayoutType = if (initialSelectBottomRow) LayoutType.FUNCTIONAL else initialPage.toLayoutType()

    val mainLayoutName = remember(initialLayoutName, primaryLayoutType, subtype) {
        if (primaryLayoutType == LayoutType.MAIN) initialLayoutName
        else subtype?.mainLayoutName() ?: SubtypeLocaleUtils.QWERTY
    }
    val functionalLayoutName = remember(initialLayoutName, primaryLayoutType, subtype) {
        if (primaryLayoutType == LayoutType.FUNCTIONAL) initialLayoutName
        else subtype?.layoutName(LayoutType.FUNCTIONAL) ?: Settings.readDefaultLayoutName(LayoutType.FUNCTIONAL, prefs)
    }
    val secondaryNames = remember(initialLayoutName, primaryLayoutType, subtype) {
        STUDIO_SECONDARY_TYPES.associateWith { type ->
            if (primaryLayoutType == type) initialLayoutName
            else subtype?.layoutName(type) ?: Settings.readDefaultLayoutName(type, prefs)
        }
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
    var showInStudioCodeEditor by remember { mutableStateOf(false) }
    var activePage by remember { mutableStateOf(initialPage) }
    var inspectorMode by remember { mutableStateOf(InspectorMode.MAIN_KEY) }
    var activePopupSource by remember { mutableStateOf(VisualPopupSource.LAYOUT) }
    var selectedPopupSelection by remember { mutableStateOf<Pair<VisualPopupSource?, String>?>(null) }

    // Root-level drag-and-drop state for dragging directly from Top Palette onto Keyboard Canvas
    var studioRootOrigin by remember { mutableStateOf(Offset.Zero) }
    var paletteDraggingItem by remember { mutableStateOf<PaletteDragItem?>(null) }
    var paletteDragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    val sharedRowBounds = remember { mutableStateMapOf<Int, Rect>() }
    val sharedKeyBounds = remember { mutableStateMapOf<String, Rect>() }
    var sharedBottomRowRect by remember { mutableStateOf<Rect?>(null) }
    val sharedBottomKeyBounds = remember { mutableStateMapOf<String, Rect>() }

    val popupResolver = remember(locale, subtype) {
        runCatching { PopupSourceResolver.create(ctx, locale, subtype) }.getOrNull()
    }
    val currencySymbol = popupResolver?.currencySymbol ?: "$"
    val hasNoShiftKey = popupResolver?.hasNoShiftKey == true

    val rawMainContent = remember(startContent, mainLayoutName, primaryLayoutType) {
        if (primaryLayoutType == LayoutType.MAIN) startContent
        else runCatching {
            readStudioLayoutContent(LayoutType.MAIN, mainLayoutName, locale, ctx)
        }.getOrDefault(startContent)
    }
    val rawFunctionalContent = remember(startContent, functionalLayoutName, primaryLayoutType) {
        if (primaryLayoutType == LayoutType.FUNCTIONAL) startContent
        else runCatching {
            readStudioLayoutContent(LayoutType.FUNCTIONAL, functionalLayoutName, locale, ctx)
        }.getOrDefault("")
    }

    val initialShowEmojiKey = remember(prefs) {
        prefs.getBoolean(Settings.PREF_SHOW_EMOJI_KEY, Defaults.PREF_SHOW_EMOJI_KEY)
    }
    val initialShowLanguageSwitchKey = remember(prefs) {
        prefs.getBoolean(Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, Defaults.PREF_SHOW_LANGUAGE_SWITCH_KEY)
    }

    val mainController = remember(rawMainContent, rawFunctionalContent, popupResolver, initialShowEmojiKey, initialShowLanguageSwitchKey) {
        val parsedFunc = FunctionalLayoutSerializer.loadFunctionalLayout(
            functionalContent = rawFunctionalContent,
            popupResolver = popupResolver,
            showEmojiKey = initialShowEmojiKey,
            showLanguageSwitchKey = initialShowLanguageSwitchKey,
        )
        val alphaRow0 = parsedFunc.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty()
        val alphaRow1 = parsedFunc.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty()
        val combinedAlpha = alphaRow0 + alphaRow1
        val initial = VisualLayoutSerializer.loadFromLayout(
            rawMainContent,
            locale,
            popupResolver,
            bottomKeys = combinedAlpha,
            baseLayoutName = mainLayoutName,
            bottomKeysByMode = parsedFunc.bottomKeysByMode,
            sideKeysByMode = parsedFunc.sideKeysByMode,
            hasRow0PlaceholderByMode = parsedFunc.hasRow0PlaceholderByMode,
            showEmojiKey = initialShowEmojiKey,
            showLanguageSwitchKey = initialShowLanguageSwitchKey,
        ).copy(activeFunctionalMode = initialPage.functionalRowMode())
        val visibleAlphaRow1 = alphaRow1.filter { !it.hiddenByPreference }
        val adjusted = if (initialSelectBottomRow && visibleAlphaRow1.isNotEmpty()) {
            val preferred = visibleAlphaRow1.firstOrNull { it.role == BottomKeyRole.COMMA } ?: visibleAlphaRow1.first()
            initial.copy(selectedKeyId = null, selectedBottomKeyId = preferred.id)
        } else initial
        VisualLayoutStudioController(initialState = adjusted, popupResolver = popupResolver)
    }

    val secondaryControllers = remember(secondaryNames, startContent, primaryLayoutType) {
        STUDIO_SECONDARY_TYPES.associateWith { type ->
            val secName = secondaryNames[type]!!
            val raw = if (primaryLayoutType == type) startContent
            else runCatching {
                readStudioLayoutContent(type, secName, locale, ctx)
            }.getOrDefault("")
            VisualLayoutStudioController(
                initialState = VisualLayoutSerializer.loadFromLayout(
                    raw,
                    locale,
                    popupResolver = null,
                    baseLayoutName = secName,
                ),
                popupResolver = null,
            )
        }
    }

    val fallbackSurface = MaterialTheme.colorScheme.surfaceContainerLow
    val fallbackKeyBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val fallbackFuncBg = MaterialTheme.colorScheme.secondaryContainer
    val fallbackActionBg = MaterialTheme.colorScheme.tertiaryContainer
    val fallbackText = MaterialTheme.colorScheme.onSurface
    val fallbackHint = MaterialTheme.colorScheme.onSurfaceVariant
    val fallbackActionIcon = MaterialTheme.colorScheme.onTertiaryContainer
    val studioTheme = remember(ctx, locale) {
        StudioKeyboardTheme.resolve(
            context = ctx,
            locale = locale,
            fallbackSurface = fallbackSurface,
            fallbackKeyBg = fallbackKeyBg,
            fallbackFuncBg = fallbackFuncBg,
            fallbackActionBg = fallbackActionBg,
            fallbackText = fallbackText,
            fallbackHint = fallbackHint,
            fallbackActionIcon = fallbackActionIcon,
        )
    }

    var revision by remember { mutableIntStateOf(0) }
    val pageController = when (activePage) {
        StudioPage.MAIN, StudioPage.SHIFT -> mainController
        else -> secondaryControllers[activePage.toLayoutType()] ?: mainController
    }
    val pageState = remember(revision, activePage) { pageController.state }
    val functionalState = remember(revision) { mainController.state }
    val activeModeFunctionalKeys = functionalState.bottomKeysForMode(activePage.functionalRowMode())
    val selectedFunctionalKey = if (activePage.takesBottomFunctionalRow()) functionalState.selectedBottomKey() else null
    val selectedKey = if (selectedFunctionalKey == null) pageState.selectedKey() else null
    val effectiveController = if (selectedFunctionalKey != null) mainController else pageController

    val hasShiftLayer = remember(revision) { mainController.state.hasShiftLayer() }
    val dirtyTypes = remember(revision) {
        StudioDirtyTracker.dirtyLayoutTypes(mainController, secondaryControllers)
    }
    val isAnyDirty = dirtyTypes.isNotEmpty() || mainController.hasPreferenceToggleChanges

    fun applyChange(action: () -> Unit) {
        action()
        revision++
    }

    fun resolvePaletteDropTarget(fingerRoot: Offset): PaletteDropTarget? {
        // Check Bottom Functional Row first if visible on current page
        val bRect = sharedBottomRowRect
        if (activePage.takesBottomFunctionalRow() && bRect != null &&
            fingerRoot.y >= bRect.top - 10f && fingerRoot.y <= bRect.bottom + 24f &&
            fingerRoot.x >= bRect.left - 16f && fingerRoot.x <= bRect.right + 16f
        ) {
            val row1 = mainController.state.row1FunctionalKeys(activePage.functionalRowMode())
            var insertIdx = row1.size
            for (i in row1.indices) {
                val rect = sharedBottomKeyBounds[row1[i].id] ?: continue
                if (fingerRoot.x < rect.center.x) {
                    insertIdx = i
                    break
                }
            }
            return PaletteDropTarget.BottomRow(insertIdx)
        }
        // Check content rows
        val hitRow = sharedRowBounds.entries.firstOrNull { (_, rect) ->
            fingerRoot.y >= rect.top - 8f && fingerRoot.y <= rect.bottom + 8f &&
                fingerRoot.x >= rect.left - 16f && fingerRoot.x <= rect.right + 16f
        }?.key ?: return null

        val rowKeys = pageController.state.rows.getOrNull(hitRow)?.keys ?: return null
        var insertIdx = rowKeys.size
        for (i in rowKeys.indices) {
            val rect = sharedKeyBounds[rowKeys[i].id] ?: continue
            if (fingerRoot.x < rect.center.x) {
                insertIdx = i
                break
            }
        }
        return PaletteDropTarget.ContentRow(hitRow, insertIdx)
    }

    val activePaletteDropTarget = if (paletteDraggingItem != null) {
        resolvePaletteDropTarget(paletteDragFingerRoot)
    } else null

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
        if (origIsCustom && type != primaryLayoutType) {
            // Update the already-active custom functional/secondary layout in-place
            LayoutUtilsCustom.getLayoutFile(originalName, type, ctx).writeText(compiledJson)
            return originalName
        }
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
        val toSave = StudioDirtyTracker.dirtyLayoutTypes(mainController, secondaryControllers)
        val hasPrefToggleChanges = mainController.hasPreferenceToggleChanges
        val hasRootOverrideEdits = StudioRootOverrideHelper.hasPendingRootOverrides(mainController.state)
        if (toSave.isEmpty() && !hasPrefToggleChanges && !hasRootOverrideEdits) {
            if (dismissAfter) onDismissRequest()
            return true
        }

        val saved = LinkedHashMap<LayoutType, String>()
        val baseLabel = layoutDisplayName.trim().ifEmpty { initialDisplayName }

        // 0. Persist per-locale active root overrides (locale_key_texts/<lang>.txt) & global smart comma popups
        val wroteRootOverrides = if (hasRootOverrideEdits) {
            StudioRootOverrideHelper.persistRootOverrides(
                context = ctx,
                locale = locale,
                state = mainController.state,
                activeLocaleComma = popupResolver?.labelComma,
            )
        } else false

        // 1. Main layout: bind switched preset directly if unmodified, or save raw override / compiled JSON if edited
        if (LayoutType.MAIN in toSave) {
            if (!mainController.hasContentEdits && mainController.hasSwitchedBaseLayout) {
                saved[LayoutType.MAIN] = mainController.selectedBaseLayoutName
            } else {
                val compiledMain = mainController.state.rawJsonOverride
                    ?: VisualLayoutSerializer.compileToHeliBoardJson(mainController.state)
                val savedMain = saveSingleLayout(LayoutType.MAIN, compiledMain, mainController.selectedBaseLayoutName, baseLabel) ?: return false
                saved[LayoutType.MAIN] = savedMain
            }
        }

        // 2. Functional layout (ONLY if Row 0/Row 1 functional keys or raw functional JSON changed!)
        if (LayoutType.FUNCTIONAL in toSave) {
            val compiledFunc = mainController.state.rawFunctionalJsonOverride
                ?: FunctionalLayoutSerializer.compileFunctionalJsonByMode(
                    originalFunctionalContent = rawFunctionalContent,
                    row0Keys = mainController.state.row0FunctionalKeys(),
                    bottomKeysByMode = mainController.state.effectiveBottomKeysByMode(),
                    sideKeysByMode = mainController.state.effectiveSideKeysByMode(),
                    hasRow0PlaceholderByMode = mainController.state.effectiveHasRow0PlaceholderByMode(),
                )
            val funcDisplay = if (primaryLayoutType == LayoutType.FUNCTIONAL) baseLabel else "${baseLabel}_functional"
            val savedFunc = saveSingleLayout(LayoutType.FUNCTIONAL, compiledFunc, functionalLayoutName, funcDisplay) ?: return false
            saved[LayoutType.FUNCTIONAL] = savedFunc
        }

        // 3. Secondary layouts: bind switched preset directly if unmodified, or save raw override / compiled JSON if edited
        for (type in STUDIO_SECONDARY_TYPES) {
            if (type !in toSave) continue
            val ctrl = secondaryControllers[type] ?: continue
            if (!ctrl.hasContentEdits && ctrl.hasSwitchedBaseLayout) {
                saved[type] = ctrl.selectedBaseLayoutName
            } else {
                val compiled = ctrl.state.rawJsonOverride
                    ?: VisualLayoutSerializer.compileToHeliBoardJson(ctrl.state)
                val suffix = type.name.lowercase(Locale.US)
                val display = if (primaryLayoutType == type) baseLabel else "${baseLabel}_$suffix"
                val origName = ctrl.selectedBaseLayoutName.ifEmpty { secondaryNames[type] ?: "" }
                val savedName = saveSingleLayout(type, compiled, origName, display) ?: return false
                saved[type] = savedName
            }
        }

        // 4. Two-way Preferences sync for Main Bottom Functional Row Emoji / Language switch keys
        if (hasPrefToggleChanges) {
            prefs.edit {
                if (mainController.isEmojiToggleDirty) {
                    putBoolean(Settings.PREF_SHOW_EMOJI_KEY, mainController.state.showEmojiKey)
                }
                if (mainController.isLanguageToggleDirty) {
                    putBoolean(Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, mainController.state.showLanguageSwitchKey)
                }
            }
        }

        if (saved.isNotEmpty() || hasPrefToggleChanges || wroteRootOverrides) {
            if (saved.isNotEmpty() || wroteRootOverrides) {
                LayoutUtilsCustom.onLayoutFileChanged()
                LayoutParser.clearCache()
                com.macboard.keyboard.keyboard.internal.keyboard_parser.clearCache()
                if (saved.isNotEmpty()) onSavedLayouts(saved)
            }
            (ctx.getActivity() as? SettingsActivity)?.prefChanged()
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
            val savedLabels = if (saved.isNotEmpty()) {
                saved.keys.joinToString(", ") { ctx.getString(it.displayNameId) }
            } else {
                ctx.getString(LayoutType.FUNCTIONAL.displayNameId)
            }
            Toast.makeText(ctx, ctx.getString(R.string.visual_studio_saved_layouts, savedLabels), Toast.LENGTH_SHORT).show()
        }
        if (dismissAfter) onDismissRequest()
        return true
    }

    fun switchPagePreset(page: StudioPage, chosenLayoutName: String) {
        val type = page.toLayoutType()
        val raw = runCatching {
            readStudioLayoutContent(type, chosenLayoutName, locale, ctx)
        }.getOrNull() ?: return

        val resolverForPage = if (type == LayoutType.MAIN) popupResolver else null
        val parsed = VisualLayoutSerializer.loadFromLayout(raw, locale, resolverForPage, baseLayoutName = chosenLayoutName)
        val ctrl = if (type == LayoutType.MAIN) mainController else secondaryControllers[type] ?: return
        applyChange {
            ctrl.switchBaseLayout(chosenLayoutName, parsed.rows)
        }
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { studioRootOrigin = it.boundsInRoot().topLeft }
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // ── Top App Bar ─────────────────────────────────────────────
                    StudioTopBar(
                        layoutName = layoutDisplayName,
                        nameValid = nameValid,
                        onClose = { requestClose() },
                        onRenameClick = { showRenameDialog = true },
                        onTestClick = { showTestDialog = true },
                        onCodeEditorClick = { showInStudioCodeEditor = true },
                        onSaveClick = { saveAllLayouts(dismissAfter = true) },
                    )

                    // ── Horizontally Scrollable All-Pages Switcher (LazyRow + Active Dropdown) ────
                    StudioPageSwitcherRow(
                        activePage = activePage,
                        showShiftPage = hasShiftLayer,
                        dirtyTypes = dirtyTypes,
                        locale = locale,
                        currentBaseLayoutForPage = { page ->
                            when (page) {
                                StudioPage.MAIN, StudioPage.SHIFT -> mainController.selectedBaseLayoutName
                                else -> secondaryControllers[page.toLayoutType()]?.selectedBaseLayoutName.orEmpty()
                            }
                        },
                        onSelectPage = { page ->
                            activePage = page
                            applyChange {
                                mainController.setActiveFunctionalMode(page.functionalRowMode())
                                if (!page.takesBottomFunctionalRow() || page == StudioPage.SHIFT) {
                                    mainController.clearBottomKeySelection()
                                }
                            }
                        },
                        onSwitchPageLayout = { page, chosenLayoutName ->
                            switchPagePreset(page, chosenLayoutName)
                        },
                    )
                    HorizontalDivider()

                    // ── Top Section: Flexible 3-Tab Picker Palette (fills remaining upper space with zero dead gap) ──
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
                                    selectedFunctionalKey != null && inspectorMode == InspectorMode.POPUPS ->
                                        mainController.addPopupToSelectedBottomKey(preset.jsonLabel, VisualKeyType.ACTION)
                                    selectedFunctionalKey != null ->
                                        mainController.assignTool(preset)
                                    inspectorMode == InspectorMode.POPUPS ->
                                        pageController.addToolPopupToSelected(preset)
                                    else ->
                                        pageController.assignTool(preset, shiftLayer = isShiftPage)
                                }
                            }
                        },
                        onPickEmoji = { emoji ->
                            applyChange {
                                when {
                                    selectedFunctionalKey != null && inspectorMode == InspectorMode.POPUPS ->
                                        mainController.addPopupToSelectedBottomKey(emoji, VisualKeyType.EMOJI)
                                    selectedFunctionalKey != null ->
                                        mainController.assignEmoji(emoji)
                                    inspectorMode == InspectorMode.POPUPS ->
                                        pageController.addPopupToSelected(emoji, VisualKeyType.EMOJI, activePopupSource)
                                    else ->
                                        pageController.assignEmoji(emoji, shiftLayer = isShiftPage)
                                }
                            }
                        },
                        onPickChar = { ch ->
                            applyChange {
                                when {
                                    selectedFunctionalKey != null && inspectorMode == InspectorMode.POPUPS ->
                                        mainController.addPopupToSelectedBottomKey(ch, VisualKeyType.CHARACTER)
                                    selectedFunctionalKey != null ->
                                        mainController.assignCharacter(ch)
                                    inspectorMode == InspectorMode.POPUPS ->
                                        pageController.addPopupToSelected(ch, VisualKeyType.CHARACTER, activePopupSource)
                                    else ->
                                        pageController.assignCharacter(ch, shiftLayer = isShiftPage)
                                }
                            }
                        },
                        onApplyPhrase = { phrase ->
                            applyChange {
                                when {
                                    selectedFunctionalKey != null && inspectorMode == InspectorMode.POPUPS ->
                                        mainController.addPopupToSelectedBottomKey(phrase, VisualKeyType.PHRASE)
                                    selectedFunctionalKey != null ->
                                        mainController.assignPhrase(phrase)
                                    inspectorMode == InspectorMode.POPUPS ->
                                        pageController.addPopupToSelected(phrase, VisualKeyType.PHRASE, activePopupSource)
                                    else ->
                                        pageController.assignPhrase(phrase, shiftLayer = isShiftPage)
                                }
                            }
                        },
                        onPaletteDragStart = { item, rootOffset ->
                            paletteDraggingItem = item
                            paletteDragFingerRoot = rootOffset
                        },
                        onPaletteDragMove = { delta ->
                            paletteDragFingerRoot += delta
                        },
                        onPaletteDragEnd = {
                            val dragged = paletteDraggingItem
                            val target = dragged?.let { resolvePaletteDropTarget(paletteDragFingerRoot) }
                            paletteDraggingItem = null
                            if (dragged != null && target != null) {
                                applyChange {
                                    when (target) {
                                        is PaletteDropTarget.ContentRow -> {
                                            mainController.clearBottomKeySelection()
                                            pageController.insertFromPalette(target.rowIndex, target.insertIndex, dragged)
                                        }
                                        is PaletteDropTarget.BottomRow -> {
                                            mainController.setActiveFunctionalMode(activePage.functionalRowMode())
                                            mainController.insertBottomFromPalette(target.insertIndex, dragged)
                                        }
                                    }
                                }
                            }
                        },
                        onPaletteDragCancel = {
                            paletteDraggingItem = null
                        },
                    )

                    HorizontalDivider()

                    // Clear popup selection cleanly when switching keys, modes, pages, or bottom contexts
                    LaunchedEffect(
                        selectedKey?.id,
                        selectedFunctionalKey?.id,
                        inspectorMode,
                        activePage,
                        functionalState.activeBottomContext,
                    ) {
                        selectedPopupSelection = null
                    }

                    // ── Middle Section: Key / Functional-Key Inspector ──────────
                    if (selectedFunctionalKey != null) {
                        BottomKeyInspectorPanel(
                            mode = inspectorMode,
                            selectedBottomKey = selectedFunctionalKey,
                            activeContext = functionalState.activeBottomContext,
                            activePage = activePage,
                            popupResolver = popupResolver,
                            selectedPopupId = selectedPopupSelection?.takeIf { it.first == null }?.second,
                            onModeChange = { inspectorMode = it },
                            onContextChange = { c -> applyChange { mainController.setBottomContext(c) } },
                            onPreviewWidthChange = { w -> applyChange { mainController.previewSelectedBottomKeyWidth(w) } },
                            onWidthGestureEnd = { applyChange { mainController.endWidthGesture() } },
                            onSetAutoWidth = { applyChange { mainController.setSelectedBottomKeyAutoWidth() } },
                            onResetWidth = { applyChange { mainController.resetSelectedBottomKeyWidth() } },
                            onSelectPopup = { id -> selectedPopupSelection = null to id },
                            onMovePopupToGap = { id, gap ->
                                applyChange { mainController.movePopupInSelectedBottomKeyToGap(id, gap) }
                            },
                            onResetContext = { applyChange { mainController.resetSelectedBottomContext() } },
                            onResetKey = { applyChange { mainController.resetSelectedBottomKey() } },
                        )
                    } else {
                        StudioInspectorPanel(
                            mode = inspectorMode,
                            selectedKey = selectedKey,
                            isShiftLayer = isShiftPage,
                            currencySymbol = currencySymbol,
                            popupResolver = popupResolver,
                            activePopupSource = activePopupSource,
                            selectedPopup = selectedPopupSelection?.let { (src, id) -> if (src != null) src to id else null },
                            onModeChange = { inspectorMode = it },
                            onActivePopupSourceChange = { activePopupSource = it },
                            onPreviewWidthChange = { w -> applyChange { pageController.previewSelectedKeyWidth(w) } },
                            onWidthGestureEnd = { applyChange { pageController.endWidthGesture() } },
                            onResetWidth = { applyChange { pageController.resetSelectedKeyWidth() } },
                            onSelectPopup = { src, id ->
                                activePopupSource = src
                                selectedPopupSelection = src to id
                            },
                            onMovePopupToGap = { src, id, gap ->
                                applyChange { pageController.movePopupInSelectedToGap(src, id, gap) }
                            },
                            onResetPopups = {
                                selectedPopupSelection = null
                                applyChange { pageController.resetSelectedKeyPopups() }
                            },
                        )
                    }

                    // ── Tall Rounded-Square Editor Action Bar ───────────────────
                    val isPrimaryKeySelected = selectedFunctionalKey == null
                    val isRow1BottomSelected = selectedFunctionalKey?.functionalRow == 1
                    val isRow0SideSelected = selectedFunctionalKey?.functionalRow == 0
                    val row1BottomCount = functionalState.visibleRow1FunctionalKeys(activePage.functionalRowMode()).size
                    val isEditingPopups = inspectorMode == InspectorMode.POPUPS && (
                        selectedFunctionalKey != null || (!isShiftPage && selectedKey?.keyType != VisualKeyType.PLACEHOLDER)
                    )
                    val validSelectedPopup: Pair<VisualPopupSource?, String>? = if (isEditingPopups) {
                        val sel = selectedPopupSelection
                        if (sel == null) null
                        else if (selectedFunctionalKey != null && sel.first == null) {
                            val effCtx = if (selectedFunctionalKey.supportsContexts) functionalState.activeBottomContext else BottomRowContext.NORMAL
                            sel.takeIf { selectedFunctionalKey.configFor(effCtx).popups.any { p -> p.id == sel.second } }
                        } else if (selectedKey != null && sel.first != null) {
                            val p = selectedKey.popups
                            val exists = when (sel.first) {
                                VisualPopupSource.LAYOUT -> p.layoutPopups.any { it.id == sel.second }
                                VisualPopupSource.LANGUAGE_PRIORITY -> p.languagePriorityPopups.any { it.id == sel.second }
                                VisualPopupSource.LANGUAGE -> p.languagePopups.any { it.id == sel.second }
                                VisualPopupSource.NUMBER_ROW -> p.numberPopup?.id == sel.second
                                VisualPopupSource.SYMBOLS -> p.symbolPopup?.id == sel.second
                                null -> false
                            }
                            sel.takeIf { exists }
                        } else null
                    } else null

                    val canCycleStyleType = when {
                        selectedFunctionalKey != null -> {
                            val effCtx = if (selectedFunctionalKey.supportsContexts) functionalState.activeBottomContext else BottomRowContext.NORMAL
                            selectedFunctionalKey.configFor(effCtx).keyType != VisualKeyType.PLACEHOLDER
                        }
                        selectedKey != null -> selectedKey.keyType != VisualKeyType.PLACEHOLDER
                        else -> false
                    }

                    StudioActionBar(
                        canUndo = effectiveController.canUndo,
                        canRedo = effectiveController.canRedo,
                        canDeleteKey = if (isEditingPopups) {
                            validSelectedPopup != null
                        } else {
                            (isPrimaryKeySelected && pageState.totalKeyCount() > 1) ||
                                (isRow1BottomSelected && row1BottomCount > 1) ||
                                isRow0SideSelected
                        },
                        canAddRow = isPrimaryKeySelected && pageState.rows.size < VisualLayoutStudioController.MAX_ROWS,
                        canCycleStyleType = canCycleStyleType,
                        onUndo = { applyChange { effectiveController.undo() } },
                        onRedo = { applyChange { effectiveController.redo() } },
                        onDeleteKey = {
                            if (isEditingPopups) {
                                val target = validSelectedPopup
                                if (target != null) {
                                    selectedPopupSelection = null
                                    applyChange {
                                        if (target.first == null) {
                                            mainController.removePopupFromSelectedBottomKey(target.second)
                                        } else {
                                            pageController.removePopupFromSelected(target.first!!, target.second)
                                        }
                                    }
                                }
                            } else {
                                applyChange {
                                    if (isRow1BottomSelected || isRow0SideSelected) mainController.deleteSelectedBottomKey()
                                    else pageController.deleteSelectedKey()
                                }
                            }
                        },
                        onAddRow = { applyChange { pageController.addRow() } },
                        onCycleStyleType = {
                            applyChange {
                                if (selectedFunctionalKey != null) {
                                    mainController.cycleSelectedBottomKeyStyleType()
                                } else {
                                    pageController.cycleSelectedKeyStyleType()
                                }
                            }
                        },
                        onReset = {
                            selectedPopupSelection = null
                            if (effectiveController === mainController) {
                                StudioRootOverrideHelper.resetAllRootOverrides(ctx, locale)
                                KeyboardSwitcher.getInstance().setThemeNeedsReload()
                            }
                            applyChange { effectiveController.reset() }
                        },
                    )

                    // ── Bottom Section: True Live-Themed 1:1 Interactive Keyboard Canvas (Zero Gap!) ──
                    StudioKeyboardCanvas(
                        state = pageState,
                        functionalKeys = activeModeFunctionalKeys,
                        selectedFunctionalKeyId = selectedFunctionalKey?.id,
                        activeBottomContext = functionalState.activeBottomContext,
                        activePage = activePage,
                        hasNoShiftKey = hasNoShiftKey,
                        currencySymbol = currencySymbol,
                        popupResolver = popupResolver,
                        studioTheme = studioTheme,
                        paletteDropTarget = activePaletteDropTarget,
                        onRowBoundsChanged = { rIdx, rect -> sharedRowBounds[rIdx] = rect },
                        onKeyBoundsChanged = { kId, rect -> sharedKeyBounds[kId] = rect },
                        onBottomRowBoundsChanged = { rect -> sharedBottomRowRect = rect },
                        onBottomKeyBoundsChanged = { bkId, rect -> sharedBottomKeyBounds[bkId] = rect },
                        onSelectKey = { id ->
                            applyChange {
                                mainController.clearBottomKeySelection()
                                pageController.selectKey(id)
                            }
                        },
                        onSelectFunctionalKey = { id ->
                            applyChange {
                                mainController.setActiveFunctionalMode(activePage.functionalRowMode())
                                mainController.selectBottomKey(id)
                            }
                        },
                        onDropContentKey = { srcId, target ->
                            applyChange {
                                when (target) {
                                    is PaletteDropTarget.ContentRow -> {
                                        mainController.clearBottomKeySelection()
                                        pageController.moveKeyToGap(srcId, target.rowIndex, target.insertIndex)
                                    }
                                    is PaletteDropTarget.BottomRow -> {
                                        mainController.setActiveFunctionalMode(activePage.functionalRowMode())
                                        if (pageController === mainController) {
                                            mainController.moveContentKeyToBottomRow(srcId, target.insertIndex)
                                        } else {
                                            val extracted = pageController.extractContentKeyForCrossMove(srcId)
                                            if (extracted != null) {
                                                mainController.insertBottomKeyFromContent(target.insertIndex, extracted)
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        onDropFunctionalKey = { srcId, isRow0Side, target ->
                            applyChange {
                                mainController.setActiveFunctionalMode(activePage.functionalRowMode())
                                when (target) {
                                    is PaletteDropTarget.BottomRow -> {
                                        if (isRow0Side) {
                                            mainController.moveRow0KeyToBottomRow(srcId, target.insertIndex)
                                        } else {
                                            mainController.moveBottomKeyToGap(srcId, target.insertIndex)
                                        }
                                    }
                                    is PaletteDropTarget.ContentRow -> {
                                        if (pageController === mainController) {
                                            mainController.moveBottomKeyToContentRow(srcId, target.rowIndex, target.insertIndex)
                                        } else {
                                            val extracted = mainController.extractFunctionalKeyForCrossMove(srcId)
                                            if (extracted != null) {
                                                pageController.insertContentKeyFromBottom(
                                                    target.rowIndex,
                                                    target.insertIndex,
                                                    extracted,
                                                    mainController.state.activeBottomContext,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    )
                }

                // ── Root-Level Floating Drag Ghost for Palette-to-Keyboard Drag-and-Drop ──
                val pDrag = paletteDraggingItem
                if (pDrag != null) {
                    val localPos = paletteDragFingerRoot - studioRootOrigin
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .offset { IntOffset((localPos.x - 36f).roundToInt(), (localPos.y - 54f).roundToInt()) }
                            .size(width = 60.dp, height = 46.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (pDrag.iconResId != null) {
                                Icon(
                                    painter = painterResource(pDrag.iconResId),
                                    contentDescription = pDrag.label,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .rotate(pDrag.iconRotationDegrees),
                                )
                            } else {
                                Text(
                                    text = pDrag.displayCap,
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
    }

    // ── In-Studio Code Editor Overlay (`</>`) — Keeps Studio Session Alive! ──
    if (showInStudioCodeEditor) {
        val currentPageJson = pageController.state.rawJsonOverride
            ?: VisualLayoutSerializer.compileToHeliBoardJson(pageController.state)
        val currentFullFuncJson = if (activePage.takesBottomFunctionalRow()) {
            mainController.state.rawFunctionalJsonOverride
                ?: FunctionalLayoutSerializer.compileFunctionalJsonByMode(
                    originalFunctionalContent = rawFunctionalContent,
                    row0Keys = mainController.state.row0FunctionalKeys(),
                    bottomKeysByMode = mainController.state.effectiveBottomKeysByMode(),
                    sideKeysByMode = mainController.state.effectiveSideKeysByMode(),
                    hasRow0PlaceholderByMode = mainController.state.effectiveHasRow0PlaceholderByMode(),
                )
        } else null
        val currentSliceFuncJson = currentFullFuncJson?.let { full ->
            FunctionalLayoutSerializer.extractFunctionalSliceJson(full, activePage.functionalRowMode())
        }
        val activePageShortTitle = when (activePage) {
            StudioPage.MAIN, StudioPage.SHIFT -> ctx.getString(R.string.visual_studio_page_main)
            StudioPage.SYMBOLS -> ctx.getString(R.string.visual_studio_page_symbols)
            StudioPage.MORE_SYMBOLS -> ctx.getString(R.string.visual_studio_page_more_symbols)
            StudioPage.DPAD -> ctx.getString(R.string.visual_studio_page_dpad)
            else -> ctx.getString(activePage.toLayoutType().displayNameId)
        }
        StudioCodeEditorOverlay(
            pageTitle = activePageShortTitle,
            initialPageJson = currentPageJson,
            initialFunctionalSliceJson = currentSliceFuncJson,
            initialFunctionalFullJson = currentFullFuncJson,
            startOnFunctional = selectedFunctionalKey != null,
            onDismiss = { showInStudioCodeEditor = false },
            onApplyJson = { isFunctional, isFullFunctional, validatedJson ->
                if (isFunctional) {
                    val mergedFullJson = if (isFullFunctional || currentFullFuncJson == null) {
                        validatedJson
                    } else {
                        FunctionalLayoutSerializer.mergeFunctionalSliceIntoFullJson(
                            currentFullFunctionalJson = currentFullFuncJson,
                            mode = activePage.functionalRowMode(),
                            editedSliceJson = validatedJson,
                        )
                    }
                    val parsedFunc = FunctionalLayoutSerializer.loadFunctionalLayout(
                        functionalContent = mergedFullJson,
                        popupResolver = popupResolver,
                        showEmojiKey = mainController.state.showEmojiKey,
                        showLanguageSwitchKey = mainController.state.showLanguageSwitchKey,
                    )
                    applyChange {
                        mainController.applyParsedFunctionalLayout(
                            parsed = parsedFunc,
                            rawFunctionalJsonOverride = mergedFullJson,
                        )
                    }
                } else {
                    val resolverForPage = if (activePage.toLayoutType() == LayoutType.MAIN) popupResolver else null
                    val parsedState = VisualLayoutSerializer.loadFromLayout(validatedJson, locale, resolverForPage)
                    applyChange {
                        pageController.applyParsedRows(
                            newRows = parsedState.rows,
                            rawJsonOverride = validatedJson,
                        )
                    }
                }
                showInStudioCodeEditor = false
            },
        )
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
    dirtyTypes: Set<LayoutType>,
    locale: Locale,
    currentBaseLayoutForPage: (StudioPage) -> String,
    onSelectPage: (StudioPage) -> Unit,
    onSwitchPageLayout: (StudioPage, String) -> Unit,
) {
    val ctx = LocalContext.current
    var expandedMenuPage by remember { mutableStateOf<StudioPage?>(null) }
    val pages = remember(showShiftPage) {
        buildList {
            add(StudioPage.MAIN to R.string.visual_studio_page_main)
            if (showShiftPage) add(StudioPage.SHIFT to R.string.visual_studio_page_shift)
            add(StudioPage.SYMBOLS to R.string.visual_studio_page_symbols)
            add(StudioPage.MORE_SYMBOLS to R.string.visual_studio_page_more_symbols)
            add(StudioPage.NUMBER_ROW to R.string.visual_studio_page_number_row)
            add(StudioPage.NUMBER to R.string.visual_studio_page_number)
            add(StudioPage.NUMPAD to R.string.visual_studio_page_numpad)
            add(StudioPage.NUMPAD_LANDSCAPE to R.string.visual_studio_page_numpad_landscape)
            add(StudioPage.PHONE to R.string.visual_studio_page_phone)
            add(StudioPage.PHONE_SYMBOLS to R.string.visual_studio_page_phone_symbols)
            add(StudioPage.DPAD to R.string.visual_studio_page_dpad)
            add(StudioPage.EMOJI_BOTTOM to R.string.visual_studio_page_emoji_bottom)
            add(StudioPage.CLIPBOARD_BOTTOM to R.string.visual_studio_page_clipboard_bottom)
        }
    }
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(pages, key = { it.first.name }) { (page, labelRes) ->
            val isSelected = activePage == page
            val canBrowseLayouts = page != StudioPage.SHIFT
            val isPageDirty = page.toLayoutType() in dirtyTypes
            val baseLabel = stringResource(labelRes)
            val chipLabel = buildString {
                append(baseLabel)
                if (isPageDirty) append(" •")
                if (isSelected && canBrowseLayouts) append(" ⌄")
            }
            Box {
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        if (isSelected && canBrowseLayouts) {
                            expandedMenuPage = page
                        } else {
                            onSelectPage(page)
                        }
                    },
                    label = {
                        Text(
                            text = chipLabel,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    },
                    modifier = Modifier.height(30.dp),
                )
                if (expandedMenuPage == page && canBrowseLayouts) {
                    val type = page.toLayoutType()
                    val presetLayouts = remember(type, locale) {
                        if (type == LayoutType.MAIN) LayoutUtils.getAvailableLayouts(LayoutType.MAIN, ctx, locale)
                        else LayoutUtils.getAvailableLayouts(type, ctx)
                    }
                    val customLayouts = remember(type, locale) {
                        LayoutUtilsCustom.getLayoutFiles(type, ctx, if (type == LayoutType.MAIN) locale else null).map { it.name }
                    }
                    val activeName = currentBaseLayoutForPage(page)
                    DropdownMenu(
                        expanded = true,
                        onDismissRequest = { expandedMenuPage = null },
                    ) {
                        (presetLayouts + customLayouts).forEach { layoutOption ->
                            val isCurrent = layoutOption == activeName
                            val display = if (type == LayoutType.MAIN) {
                                SubtypeLocaleUtils.getLayoutDisplayNameInSystemLocale(layoutOption, locale)
                            } else if (LayoutUtilsCustom.isCustomLayout(layoutOption)) {
                                LayoutUtilsCustom.getDisplayName(layoutOption)
                            } else {
                                layoutOption.getStringResourceOrName("layout_", ctx)
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (isCurrent) "✓  $display" else display,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 13.sp,
                                    )
                                },
                                onClick = {
                                    expandedMenuPage = null
                                    if (!isCurrent) {
                                        onSwitchPageLayout(page, layoutOption)
                                    }
                                },
                            )
                        }
                    }
                }
            }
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
    onPaletteDragStart: (PaletteDragItem, Offset) -> Unit,
    onPaletteDragMove: (Offset) -> Unit,
    onPaletteDragEnd: () -> Unit,
    onPaletteDragCancel: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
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
                modifier = Modifier.height(36.dp),
                text = { Text(stringResource(R.string.visual_studio_tab_tools), maxLines = 1, fontSize = 12.sp) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                modifier = Modifier.height(36.dp),
                text = { Text(stringResource(R.string.visual_studio_tab_emojis), maxLines = 1, fontSize = 12.sp) }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                modifier = Modifier.height(36.dp),
                text = { Text(stringResource(R.string.visual_studio_tab_unicodes), maxLines = 1, fontSize = 12.sp) }
            )
        }

        when (selectedTab) {
            0 -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 82.dp),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(StudioToolPresets.all, key = { it.jsonLabel }) { preset ->
                        val title = if (preset.jsonLabel == StudioToolPresets.PLACEHOLDER_LABEL) {
                            stringResource(R.string.visual_studio_placeholder)
                        } else preset.title
                        val dragItem = remember(preset) {
                            PaletteDragItem(
                                label = preset.jsonLabel,
                                keyType = if (preset.jsonLabel == StudioToolPresets.PLACEHOLDER_LABEL) VisualKeyType.PLACEHOLDER else VisualKeyType.ACTION,
                                keyCode = preset.keyCode.takeIf { preset.jsonLabel != StudioToolPresets.PLACEHOLDER_LABEL },
                                displayCap = preset.shortCapLabel,
                                iconResId = preset.iconResId,
                                iconRotationDegrees = preset.iconRotationDegrees,
                            )
                        }
                        var itemRect by remember { mutableStateOf(Rect.Zero) }
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .height(46.dp)
                                .onGloballyPositioned { itemRect = it.boundsInRoot() }
                                .clickable { onPickTool(preset) }
                                .pointerInput(preset.jsonLabel) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { localOffset ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onPaletteDragStart(dragItem, itemRect.topLeft + localOffset)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            onPaletteDragMove(dragAmount)
                                        },
                                        onDragEnd = { onPaletteDragEnd() },
                                        onDragCancel = { onPaletteDragCancel() },
                                    )
                                },
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                            ) {
                                if (preset.iconResId != null) {
                                    Icon(
                                        painter = painterResource(preset.iconResId),
                                        contentDescription = title,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .rotate(preset.iconRotationDegrees),
                                    )
                                } else {
                                    Text(
                                        preset.shortCapLabel,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = title,
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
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
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        StudioEmojiCategories.all.forEachIndexed { idx, cat ->
                            FilterChip(
                                selected = selectedEmojiCatIdx == idx,
                                onClick = { selectedEmojiCatIdx = idx },
                                label = { Text(cat.title, fontSize = 11.sp) },
                                modifier = Modifier.height(26.dp),
                            )
                        }
                    }
                    val activeCat = StudioEmojiCategories.all[selectedEmojiCatIdx]
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 40.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(activeCat.emojis) { emoji ->
                            val dragItem = remember(emoji) {
                                PaletteDragItem(label = emoji, keyType = VisualKeyType.EMOJI, displayCap = emoji)
                            }
                            var itemRect by remember { mutableStateOf(Rect.Zero) }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .height(34.dp)
                                    .onGloballyPositioned { itemRect = it.boundsInRoot() }
                                    .clickable { onPickEmoji(emoji) }
                                    .pointerInput(emoji) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { localOffset ->
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onPaletteDragStart(dragItem, itemRect.topLeft + localOffset)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                onPaletteDragMove(dragAmount)
                                            },
                                            onDragEnd = { onPaletteDragEnd() },
                                            onDragCancel = { onPaletteDragCancel() },
                                        )
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(emoji, fontSize = 18.sp)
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
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = customPhrase,
                            onValueChange = { if (it.length <= maxPhraseLen) customPhrase = it },
                            placeholder = { Text(stringResource(R.string.visual_studio_custom_phrase_hint), fontSize = 12.sp) },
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
                        columns = GridCells.Adaptive(minSize = 38.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        unicodeSections.forEach { section ->
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 3.dp, bottom = 1.dp),
                                )
                            }
                            items(section.chars) { ch ->
                                val displayCh = com.macboard.keyboard.latin.common.formatCombiningMarkForDisplay(ch)
                                val dragItem = remember(ch, displayCh) {
                                    PaletteDragItem(label = ch, keyType = VisualKeyType.CHARACTER, displayCap = displayCh)
                                }
                                var itemRect by remember { mutableStateOf(Rect.Zero) }
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .height(34.dp)
                                        .onGloballyPositioned { itemRect = it.boundsInRoot() }
                                        .clickable { onPickChar(ch) }
                                        .pointerInput(ch) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { localOffset ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onPaletteDragStart(dragItem, itemRect.topLeft + localOffset)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    onPaletteDragMove(dragAmount)
                                                },
                                                onDragEnd = { onPaletteDragEnd() },
                                                onDragCancel = { onPaletteDragCancel() },
                                            )
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(displayCh, fontSize = 16.sp, textAlign = TextAlign.Center)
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
    activePage: StudioPage,
    popupResolver: PopupSourceResolver?,
    selectedPopupId: String?,
    onModeChange: (InspectorMode) -> Unit,
    onContextChange: (BottomRowContext) -> Unit,
    onPreviewWidthChange: (Float) -> Unit,
    onWidthGestureEnd: () -> Unit,
    onSetAutoWidth: () -> Unit,
    onResetWidth: () -> Unit,
    onSelectPopup: (String) -> Unit,
    onMovePopupToGap: (String, Int) -> Unit,
    onResetContext: () -> Unit,
    onResetKey: () -> Unit,
) {
    val effectiveContext = if (selectedBottomKey.supportsContexts) activeContext else BottomRowContext.NORMAL
    val cfg = selectedBottomKey.configFor(effectiveContext)
    val isAutoWidth = selectedBottomKey.width < 0f
    val currentWidth = if (isAutoWidth) 1.50f else VisualLayoutSerializer.snapRelativeWidth(selectedBottomKey.width)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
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
                        modifier = Modifier.height(26.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = onResetContext,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp),
                ) {
                    Text(stringResource(R.string.visual_studio_reset_context), fontSize = 11.sp)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = mode == InspectorMode.MAIN_KEY,
                onClick = { onModeChange(InspectorMode.MAIN_KEY) },
                label = { Text(stringResource(R.string.visual_studio_mode_main), fontSize = 12.sp) },
                modifier = Modifier.height(28.dp),
            )
            FilterChip(
                selected = mode == InspectorMode.POPUPS,
                onClick = { onModeChange(InspectorMode.POPUPS) },
                label = { Text("${stringResource(R.string.visual_studio_mode_popups)} (${cfg.popups.size})", fontSize = 12.sp) },
                modifier = Modifier.height(28.dp),
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onResetKey,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp),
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
                // Slim portrait selected-key preview card matching real keycap proportions + style type label
                SelectedKeyPreviewCard(
                    isPlaceholder = cfg.keyType == VisualKeyType.PLACEHOLDER,
                    styleType = selectedBottomKey.styleType,
                    hint = cfg.primaryHintLabel(),
                    iconRes = selectedBottomKey.displayIconResId(effectiveContext, activePage),
                    iconRotationDegrees = selectedBottomKey.displayIconRotationDegrees(effectiveContext, activePage),
                    label = selectedBottomKey.displayCapLabel(effectiveContext, activePage, popupResolver),
                    contentDescription = cfg.label,
                    labelFontSize = 15.sp,
                )

                CompactWidthControl(
                    keyId = selectedBottomKey.id,
                    currentWidth = currentWidth,
                    enabled = true,
                    showAutoChip = selectedBottomKey.role == BottomKeyRole.SPACE,
                    isAutoWidth = isAutoWidth,
                    onToggleAuto = {
                        if (isAutoWidth) {
                            onPreviewWidthChange(currentWidth)
                            onWidthGestureEnd()
                        } else {
                            onSetAutoWidth()
                        }
                    },
                    onPreviewWidthChange = onPreviewWidthChange,
                    onWidthGestureEnd = onWidthGestureEnd,
                    onResetWidth = onResetWidth,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.visual_studio_popup_tap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                )
                DraggablePopupTileRow(
                    items = cfg.popups,
                    currencySymbol = popupResolver?.currencySymbol ?: "$",
                    popupResolver = popupResolver,
                    selectedPopupId = selectedPopupId,
                    canReorder = true,
                    onSelectItem = { onSelectPopup(it.id) },
                    onMoveItemToGap = { item, gap -> onMovePopupToGap(item.id, gap) },
                )
            }
        }
    }
}

@Composable
private fun StudioInspectorPanel(
    mode: InspectorMode,
    selectedKey: VisualKey?,
    isShiftLayer: Boolean,
    currencySymbol: String,
    popupResolver: PopupSourceResolver?,
    activePopupSource: VisualPopupSource,
    selectedPopup: Pair<VisualPopupSource, String>?,
    onModeChange: (InspectorMode) -> Unit,
    onActivePopupSourceChange: (VisualPopupSource) -> Unit,
    onPreviewWidthChange: (Float) -> Unit,
    onWidthGestureEnd: () -> Unit,
    onResetWidth: () -> Unit,
    onSelectPopup: (VisualPopupSource, String) -> Unit,
    onMovePopupToGap: (VisualPopupSource, String, Int) -> Unit,
    onResetPopups: () -> Unit,
) {
    val popupCount = selectedKey?.popups?.totalCount() ?: 0
    val isPlaceholder = selectedKey?.keyType == VisualKeyType.PLACEHOLDER
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = mode == InspectorMode.MAIN_KEY || isPlaceholder,
                onClick = { onModeChange(InspectorMode.MAIN_KEY) },
                label = { Text(stringResource(R.string.visual_studio_mode_main), fontSize = 12.sp) },
                modifier = Modifier.height(28.dp),
            )
            if (!isShiftLayer && !isPlaceholder) {
                FilterChip(
                    selected = mode == InspectorMode.POPUPS,
                    onClick = { onModeChange(InspectorMode.POPUPS) },
                    label = { Text("${stringResource(R.string.visual_studio_mode_popups)} ($popupCount)", fontSize = 12.sp) },
                    modifier = Modifier.height(28.dp),
                )
            } else if (isShiftLayer) {
                Text(
                    text = stringResource(R.string.visual_studio_shift_layer_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.weight(1f))
            if (!isShiftLayer && !isPlaceholder && mode == InspectorMode.POPUPS && selectedKey != null) {
                TextButton(
                    onClick = onResetPopups,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(stringResource(R.string.visual_studio_popup_reset), fontSize = 11.sp)
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        if (isShiftLayer || isPlaceholder || mode == InspectorMode.MAIN_KEY) {
            MainKeyWidthInspector(
                selectedKey = selectedKey,
                isShiftLayer = isShiftLayer,
                currencySymbol = currencySymbol,
                popupResolver = popupResolver,
                onPreviewWidthChange = onPreviewWidthChange,
                onWidthGestureEnd = onWidthGestureEnd,
                onResetWidth = onResetWidth,
            )
        } else {
            MultiSourcePopupInspector(
                selectedKey = selectedKey,
                currencySymbol = currencySymbol,
                popupResolver = popupResolver,
                activePopupSource = activePopupSource,
                selectedPopup = selectedPopup,
                onActivePopupSourceChange = onActivePopupSourceChange,
                onSelectPopup = onSelectPopup,
                onMovePopupToGap = onMovePopupToGap,
            )
        }
    }
}

@Composable
private fun MainKeyWidthInspector(
    selectedKey: VisualKey?,
    isShiftLayer: Boolean,
    currencySymbol: String,
    popupResolver: PopupSourceResolver?,
    onPreviewWidthChange: (Float) -> Unit,
    onWidthGestureEnd: () -> Unit,
    onResetWidth: () -> Unit,
) {
    val currentWidth = (selectedKey?.width ?: 1.0f).let {
        if (it < 0f) 1.0f else VisualLayoutSerializer.snapRelativeWidth(it)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Slim portrait selected-key preview card matching real keycap proportions + style type label
        SelectedKeyPreviewCard(
            isPlaceholder = selectedKey?.keyType == VisualKeyType.PLACEHOLDER,
            styleType = selectedKey?.styleType ?: VisualKeyStyleType.NORMAL,
            hint = if (isShiftLayer) selectedKey?.label else selectedKey?.popups?.primaryHintLabel(currencySymbol, popupResolver),
            iconRes = selectedKey?.displayIconResId(isShiftLayer),
            iconRotationDegrees = selectedKey?.displayIconRotationDegrees(isShiftLayer) ?: 0f,
            label = selectedKey?.displayCapLabel(isShiftLayer, currencySymbol, popupResolver) ?: "—",
            contentDescription = selectedKey?.label ?: "",
            labelFontSize = 17.sp,
        )

        CompactWidthControl(
            keyId = selectedKey?.id ?: "",
            currentWidth = currentWidth,
            enabled = selectedKey != null,
            showAutoChip = false,
            isAutoWidth = false,
            onToggleAuto = {},
            onPreviewWidthChange = onPreviewWidthChange,
            onWidthGestureEnd = onWidthGestureEnd,
            onResetWidth = onResetWidth,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Slim portrait selected-key preview card (`50dp × 60dp`) displaying the corner hint, centered
 * character/icon, and compact single-line style type badge (`Normal` / `Function` / `Action` /
 * `Spacer`) directly underneath with subtle style-matched colors.
 */
@Composable
private fun SelectedKeyPreviewCard(
    isPlaceholder: Boolean,
    styleType: VisualKeyStyleType,
    hint: String?,
    @DrawableRes iconRes: Int?,
    iconRotationDegrees: Float,
    label: String,
    contentDescription: String,
    labelFontSize: androidx.compose.ui.unit.TextUnit,
) {
    val cardBg = when {
        isPlaceholder -> MaterialTheme.colorScheme.surfaceVariant
        styleType == VisualKeyStyleType.ACTION -> MaterialTheme.colorScheme.primary
        styleType == VisualKeyStyleType.FUNCTION -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val cardFg = when {
        isPlaceholder -> MaterialTheme.colorScheme.onSurfaceVariant
        styleType == VisualKeyStyleType.ACTION -> MaterialTheme.colorScheme.onPrimary
        styleType == VisualKeyStyleType.FUNCTION -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val typeLabel = when {
        isPlaceholder -> stringResource(R.string.visual_studio_style_spacer)
        styleType == VisualKeyStyleType.ACTION -> stringResource(R.string.visual_studio_style_action)
        styleType == VisualKeyStyleType.FUNCTION -> stringResource(R.string.visual_studio_style_function)
        else -> stringResource(R.string.visual_studio_style_normal)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cardBg,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .width(50.dp)
            .height(60.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 3.dp)) {
            if (!isPlaceholder && hint != null) {
                Text(
                    text = hint,
                    fontSize = 8.5.sp,
                    lineHeight = 9.sp,
                    color = cardFg.copy(alpha = 0.72f),
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 2.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isPlaceholder) {
                    Icon(
                        painter = painterResource(R.drawable.ic_studio_placeholder),
                        contentDescription = stringResource(R.string.visual_studio_placeholder),
                        tint = cardFg,
                        modifier = Modifier.size(18.dp),
                    )
                } else if (iconRes != null) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = contentDescription,
                        tint = cardFg,
                        modifier = Modifier
                            .size(19.dp)
                            .rotate(iconRotationDegrees),
                    )
                } else {
                    Text(
                        text = label,
                        fontSize = labelFontSize,
                        fontWeight = FontWeight.Bold,
                        color = cardFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = typeLabel,
                fontSize = 8.5.sp,
                lineHeight = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = cardFg.copy(alpha = 0.86f),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            )
        }
    }
}

/**
 * Compact 0.01x (1%) precision width control with a thin continuous slider (zero discrete ticks),
 * single-tap +/- 0.01x steps, press-and-hold acceleration (280ms delay -> 50ms ticks of 0.01x ->
 * 0.03x -> 0.05x), and Undo/Redo coalescing via [onPreviewWidthChange] + [onWidthGestureEnd].
 */
@Composable
private fun CompactWidthControl(
    keyId: String,
    currentWidth: Float,
    enabled: Boolean,
    showAutoChip: Boolean,
    isAutoWidth: Boolean,
    onToggleAuto: () -> Unit,
    onPreviewWidthChange: (Float) -> Unit,
    onWidthGestureEnd: () -> Unit,
    onResetWidth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderValue by remember(keyId, currentWidth) { mutableFloatStateOf(currentWidth) }
    val latestValue by rememberUpdatedState(sliderValue)
    val latestPreview by rememberUpdatedState(onPreviewWidthChange)
    val latestEnd by rememberUpdatedState(onWidthGestureEnd)

    fun stepBy(delta: Float) {
        val next = VisualLayoutSerializer.snapRelativeWidth(latestValue + delta)
        if (next != latestValue) {
            sliderValue = next
            latestPreview(next)
        }
    }

    Column(
        modifier = modifier.padding(vertical = 1.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.visual_studio_width),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showAutoChip) {
                    FilterChip(
                        selected = isAutoWidth,
                        onClick = onToggleAuto,
                        label = { Text(stringResource(R.string.visual_studio_width_auto), fontSize = 10.sp) },
                        modifier = Modifier.height(22.dp),
                    )
                }
                Text(
                    text = if (isAutoWidth) "Auto" else String.format(Locale.US, "%.2f×", sliderValue),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = enabled) { onResetWidth() }
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            WidthStepHoldButton(
                symbol = "−",
                direction = -1,
                enabled = enabled,
                onStep = ::stepBy,
                onGestureEnd = { latestEnd() },
            )
            Slider(
                value = sliderValue,
                onValueChange = { raw ->
                    val snapped = VisualLayoutSerializer.snapRelativeWidth(raw)
                    sliderValue = snapped
                    latestPreview(snapped)
                },
                onValueChangeFinished = { latestEnd() },
                valueRange = VisualLayoutSerializer.MIN_RELATIVE_WIDTH..VisualLayoutSerializer.MAX_RELATIVE_WIDTH,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .height(22.dp),
            )
            WidthStepHoldButton(
                symbol = "+",
                direction = 1,
                enabled = enabled,
                onStep = ::stepBy,
                onGestureEnd = { latestEnd() },
            )
        }
    }
}

@Composable
private fun WidthStepHoldButton(
    symbol: String,
    direction: Int,
    enabled: Boolean,
    onStep: (Float) -> Unit,
    onGestureEnd: () -> Unit,
) {
    val latestOnStep by rememberUpdatedState(onStep)
    val latestOnEnd by rememberUpdatedState(onGestureEnd)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 28.dp, height = 24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (enabled) 1f else 0.4f))
            .pointerInput(enabled, direction) {
                if (!enabled) return@pointerInput
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val repeatJob = launch {
                            // Immediate 0.01x single-tap step
                            latestOnStep(0.01f * direction)
                            delay(280L)
                            var tick = 0
                            while (true) {
                                val step = when {
                                    tick < 8 -> 0.01f
                                    tick < 18 -> 0.03f
                                    else -> 0.05f
                                }
                                latestOnStep(step * direction)
                                tick++
                                delay(50L)
                            }
                        }
                        waitForUpOrCancellation()
                        repeatJob.cancel()
                        latestOnEnd()
                    }
                }
            },
    ) {
        Text(
            text = symbol,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f),
        )
    }
}

@Composable
private fun MultiSourcePopupInspector(
    selectedKey: VisualKey?,
    currencySymbol: String,
    popupResolver: PopupSourceResolver?,
    activePopupSource: VisualPopupSource,
    selectedPopup: Pair<VisualPopupSource, String>?,
    onActivePopupSourceChange: (VisualPopupSource) -> Unit,
    onSelectPopup: (VisualPopupSource, String) -> Unit,
    onMovePopupToGap: (VisualPopupSource, String, Int) -> Unit,
) {
    val popups = selectedKey?.popups ?: VisualKeyPopups()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 180.dp)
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
            currencySymbol = currencySymbol,
            popupResolver = popupResolver,
            selectedPopupId = selectedPopup?.takeIf { it.first == VisualPopupSource.LAYOUT }?.second,
            isActiveTarget = activePopupSource == VisualPopupSource.LAYOUT,
            canReorder = true,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.LAYOUT) },
            onSelectItem = { onSelectPopup(VisualPopupSource.LAYOUT, it.id) },
            onMoveItemToGap = { item, gap -> onMovePopupToGap(VisualPopupSource.LAYOUT, item.id, gap) },
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_language_priority),
            source = VisualPopupSource.LANGUAGE_PRIORITY,
            items = popups.languagePriorityPopups,
            currencySymbol = currencySymbol,
            popupResolver = popupResolver,
            selectedPopupId = selectedPopup?.takeIf { it.first == VisualPopupSource.LANGUAGE_PRIORITY }?.second,
            isActiveTarget = activePopupSource == VisualPopupSource.LANGUAGE_PRIORITY,
            canReorder = true,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.LANGUAGE_PRIORITY) },
            onSelectItem = { onSelectPopup(VisualPopupSource.LANGUAGE_PRIORITY, it.id) },
            onMoveItemToGap = { item, gap -> onMovePopupToGap(VisualPopupSource.LANGUAGE_PRIORITY, item.id, gap) },
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_language),
            source = VisualPopupSource.LANGUAGE,
            items = popups.languagePopups,
            currencySymbol = currencySymbol,
            popupResolver = popupResolver,
            selectedPopupId = selectedPopup?.takeIf { it.first == VisualPopupSource.LANGUAGE }?.second,
            isActiveTarget = activePopupSource == VisualPopupSource.LANGUAGE,
            canReorder = true,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.LANGUAGE) },
            onSelectItem = { onSelectPopup(VisualPopupSource.LANGUAGE, it.id) },
            onMoveItemToGap = { item, gap -> onMovePopupToGap(VisualPopupSource.LANGUAGE, item.id, gap) },
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_number),
            source = VisualPopupSource.NUMBER_ROW,
            items = listOfNotNull(popups.numberPopup),
            currencySymbol = currencySymbol,
            popupResolver = popupResolver,
            selectedPopupId = selectedPopup?.takeIf { it.first == VisualPopupSource.NUMBER_ROW }?.second,
            isActiveTarget = activePopupSource == VisualPopupSource.NUMBER_ROW,
            canReorder = false,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.NUMBER_ROW) },
            onSelectItem = { onSelectPopup(VisualPopupSource.NUMBER_ROW, it.id) },
            onMoveItemToGap = { _, _ -> },
        )

        PopupSourceRow(
            title = stringResource(R.string.visual_studio_popup_source_symbols),
            source = VisualPopupSource.SYMBOLS,
            items = listOfNotNull(popups.symbolPopup),
            currencySymbol = currencySymbol,
            popupResolver = popupResolver,
            selectedPopupId = selectedPopup?.takeIf { it.first == VisualPopupSource.SYMBOLS }?.second,
            isActiveTarget = activePopupSource == VisualPopupSource.SYMBOLS,
            canReorder = false,
            onSelectTarget = { onActivePopupSourceChange(VisualPopupSource.SYMBOLS) },
            onSelectItem = { onSelectPopup(VisualPopupSource.SYMBOLS, it.id) },
            onMoveItemToGap = { _, _ -> },
        )
    }
}

@Composable
private fun PopupSourceRow(
    title: String,
    @Suppress("UNUSED_PARAMETER") source: VisualPopupSource,
    items: List<VisualPopupItem>,
    currencySymbol: String,
    popupResolver: PopupSourceResolver?,
    selectedPopupId: String?,
    isActiveTarget: Boolean,
    canReorder: Boolean,
    onSelectTarget: () -> Unit,
    onSelectItem: (VisualPopupItem) -> Unit,
    onMoveItemToGap: (VisualPopupItem, Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = if (isActiveTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .widthIn(min = 66.dp, max = 78.dp)
                .clickable { onSelectTarget() },
        ) {
            Text(
                text = title,
                fontSize = 10.sp,
                lineHeight = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isActiveTarget) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
            )
        }

        DraggablePopupTileRow(
            items = items,
            currencySymbol = currencySymbol,
            popupResolver = popupResolver,
            selectedPopupId = selectedPopupId,
            canReorder = canReorder,
            onSelectItem = onSelectItem,
            onMoveItemToGap = onMoveItemToGap,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Clean, larger square popup tiles (`40dp` tall, `minWidth = 40dp`, minimal padding, `19sp` glyph,
 * zero inline `×`, `‹ ›`, or `★`). Single tap selects a tile (for deletion via the Action Bar Trash
 * button); long-press + horizontal drag reorders with a crisp blue vertical insertion bar & ghost.
 */
@Composable
private fun DraggablePopupTileRow(
    items: List<VisualPopupItem>,
    currencySymbol: String,
    popupResolver: PopupSourceResolver?,
    selectedPopupId: String?,
    canReorder: Boolean,
    onSelectItem: (VisualPopupItem) -> Unit,
    onMoveItemToGap: (VisualPopupItem, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    var rowOriginRoot by remember { mutableStateOf(Offset.Zero) }
    val tileBounds = remember { mutableStateMapOf<String, Rect>() }
    var draggingItemId by remember { mutableStateOf<String?>(null) }
    var dragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    var insertGapIdx by remember { mutableStateOf<Int?>(null) }

    val latestItems by rememberUpdatedState(items)
    val latestOnMove by rememberUpdatedState(onMoveItemToGap)

    fun resolveGap(fingerX: Float): Int {
        val current = latestItems
        if (current.isEmpty()) return 0
        for (i in current.indices) {
            val rect = tileBounds[current[i].id] ?: continue
            if (fingerX < rect.center.x) return i
        }
        return current.size
    }

    Box(
        modifier = modifier.onGloballyPositioned { coords ->
            rowOriginRoot = coords.boundsInRoot().topLeft
        },
    ) {
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.visual_studio_popup_none),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                items.forEachIndexed { idx, item ->
                    if (insertGapIdx == idx && draggingItemId != null) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(32.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    val isSelected = item.id == selectedPopupId
                    val isDragging = item.id == draggingItemId
                    val displayText = item.displayLabel(currencySymbol, popupResolver)
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 0.75.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .height(40.dp)
                            .widthIn(min = 40.dp)
                            .alpha(if (isDragging) 0.35f else 1f)
                            .onGloballyPositioned { coords ->
                                tileBounds[item.id] = coords.boundsInRoot()
                            }
                            .clickable { onSelectItem(item) }
                            .pointerInput(item.id, canReorder, items.size) {
                                if (!canReorder || items.size <= 1) return@pointerInput
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { localOffset ->
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        val rect = tileBounds[item.id]
                                        draggingItemId = item.id
                                        onSelectItem(item)
                                        dragFingerRoot = (rect?.topLeft ?: Offset.Zero) + localOffset
                                        insertGapIdx = resolveGap(dragFingerRoot.x)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragFingerRoot += dragAmount
                                        insertGapIdx = resolveGap(dragFingerRoot.x)
                                    },
                                    onDragEnd = {
                                        val srcId = draggingItemId
                                        val gap = insertGapIdx
                                        draggingItemId = null
                                        insertGapIdx = null
                                        if (srcId != null && gap != null) {
                                            val movedItem = latestItems.firstOrNull { it.id == srcId }
                                            if (movedItem != null) {
                                                latestOnMove(movedItem, gap)
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        draggingItemId = null
                                        insertGapIdx = null
                                    },
                                )
                            },
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = displayText,
                                fontSize = if (displayText.length <= 2) 19.sp else 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (insertGapIdx == items.size && draggingItemId != null) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }

        // Subtle floating drag ghost while reordering popup tiles
        val ghostItem = draggingItemId?.let { id -> items.firstOrNull { it.id == id } }
        if (ghostItem != null) {
            val relOffset = dragFingerRoot - rowOriginRoot
            val ghostLabel = ghostItem.displayLabel(currencySymbol, popupResolver)
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset((relOffset.x - 20f).roundToInt(), (relOffset.y - 24f).roundToInt()) }
                    .height(40.dp)
                    .widthIn(min = 40.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = ghostLabel,
                        fontSize = if (ghostLabel.length <= 2) 19.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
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
    canCycleStyleType: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDeleteKey: () -> Unit,
    onAddRow: () -> Unit,
    onCycleStyleType: () -> Unit,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ActionIconButton(R.drawable.ic_undo_rounded, "Undo", enabled = canUndo, onClick = onUndo)
        ActionIconButton(R.drawable.ic_redo_rounded, "Redo", enabled = canRedo, onClick = onRedo)
        ActionIconButton(R.drawable.ic_bin_rounded, stringResource(R.string.visual_studio_delete_key), enabled = canDeleteKey, onClick = onDeleteKey)
        ActionChipButton("+Row", enabled = canAddRow, isSquare = false, onClick = onAddRow)
        ActionChipButton(stringResource(R.string.visual_studio_key_type), enabled = canCycleStyleType, isSquare = false, onClick = onCycleStyleType)
        ActionChipButton("↻", enabled = true, isSquare = true, onClick = onReset)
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
        shape = RoundedCornerShape(11.dp),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(46.dp),
        colors = ButtonDefaults.filledTonalButtonColors(),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            modifier = Modifier
                .size(22.dp)
                .rotate(rotationDegrees),
        )
    }
}

@Composable
private fun ActionChipButton(
    text: String,
    enabled: Boolean,
    isSquare: Boolean = false,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(11.dp),
        contentPadding = if (isSquare) PaddingValues(0.dp) else PaddingValues(horizontal = 11.dp, vertical = 0.dp),
        modifier = if (isSquare) Modifier.size(46.dp) else Modifier.height(46.dp),
        colors = ButtonDefaults.filledTonalButtonColors(),
    ) {
        Text(
            text = text,
            fontSize = if (isSquare) 20.sp else 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun readStudioLayoutContent(
    type: LayoutType,
    layoutName: String,
    locale: Locale,
    ctx: Context,
): String = when {
    LayoutUtilsCustom.isCustomLayout(layoutName) ->
        LayoutUtilsCustom.getLayoutFile(layoutName, type, ctx).readText()
    type == LayoutType.MAIN ->
        LayoutUtils.getContentWithPlus(layoutName, locale, ctx)
    else ->
        LayoutUtils.getContent(type, layoutName, ctx)
}

@Composable
private fun StudioKeyboardCanvas(
    state: VisualLayoutState,
    functionalKeys: List<VisualBottomKey>,
    selectedFunctionalKeyId: String?,
    activeBottomContext: BottomRowContext,
    activePage: StudioPage,
    hasNoShiftKey: Boolean,
    currencySymbol: String,
    popupResolver: PopupSourceResolver?,
    studioTheme: StudioKeyboardTheme,
    paletteDropTarget: PaletteDropTarget?,
    onRowBoundsChanged: (Int, Rect) -> Unit,
    onKeyBoundsChanged: (String, Rect) -> Unit,
    onBottomRowBoundsChanged: (Rect) -> Unit,
    onBottomKeyBoundsChanged: (String, Rect) -> Unit,
    onSelectKey: (String) -> Unit,
    onSelectFunctionalKey: (String) -> Unit,
    onDropContentKey: (sourceKeyId: String, target: PaletteDropTarget) -> Unit,
    onDropFunctionalKey: (sourceBottomKeyId: String, isRow0Side: Boolean, target: PaletteDropTarget) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val isShiftLayer = activePage == StudioPage.SHIFT
    val rowBounds = remember { mutableStateMapOf<Int, Rect>() }
    val keyBounds = remember { mutableStateMapOf<String, Rect>() }
    val bottomKeyBounds = remember { mutableStateMapOf<String, Rect>() }
    var bottomRowRect by remember { mutableStateOf<Rect?>(null) }
    var canvasOrigin by remember { mutableStateOf(Offset.Zero) }

    var draggingKeyId by remember { mutableStateOf<String?>(null) }
    var draggingFunctionalId by remember { mutableStateOf<String?>(null) }
    var draggingFunctionalIsRow0 by remember { mutableStateOf(false) }
    var dragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    var internalDropTarget by remember { mutableStateOf<PaletteDropTarget?>(null) }

    val rowPlan = StudioCanvasRowPlan.build(state, functionalKeys, activePage, hasNoShiftKey)
    val leftEdgeKeys = rowPlan.leftEdgeKeys
    val rightEdgeKeys = rowPlan.rightEdgeKeys
    val showBottomRow = rowPlan.bottomSlots.isNotEmpty()

    // Single unified blue vertical insertion bar for ALL drags (palette, content, bottom row, Row 0 Delete/Shift)
    val activeInsertTarget: PaletteDropTarget? = paletteDropTarget ?: internalDropTarget

    val keyCorner = if (studioTheme.isRoundedStyle) 8.dp else 5.dp
    val canvasShape = RoundedCornerShape(
        topStart = studioTheme.keyboardCornerRadius,
        topEnd = studioTheme.keyboardCornerRadius,
    )

    fun resolveCanvasDropTarget(fingerRoot: Offset): PaletteDropTarget? {
        // Check Bottom Functional Row if visible on current page
        val bRect = bottomRowRect
        if (showBottomRow && bRect != null &&
            fingerRoot.y >= bRect.top - 10f && fingerRoot.y <= bRect.bottom + 36f
        ) {
            var insertIdx = rowPlan.bottomSlots.size
            for (i in rowPlan.bottomSlots.indices) {
                val slotId = when (val s = rowPlan.bottomSlots[i]) {
                    is StudioBottomSlot.Functional -> s.key.id
                    is StudioBottomSlot.MergedContent -> s.key.id
                }
                val rect = bottomKeyBounds[slotId] ?: keyBounds[slotId] ?: continue
                if (fingerRoot.x < rect.center.x) {
                    insertIdx = i
                    break
                }
            }
            return PaletteDropTarget.BottomRow(insertIdx)
        }
        // Check Content Rows
        val targetRow = rowBounds.entries.minByOrNull { (_, rect) ->
            when {
                fingerRoot.y < rect.top -> rect.top - fingerRoot.y
                fingerRoot.y > rect.bottom -> fingerRoot.y - rect.bottom
                else -> 0f
            }
        }?.key ?: return null

        val rowKeys = rowPlan.contentRows.getOrNull(targetRow)?.keys ?: return null
        var insertIdx = rowKeys.size
        for (i in rowKeys.indices) {
            val rect = keyBounds[rowKeys[i].id] ?: continue
            if (fingerRoot.x < rect.center.x) {
                insertIdx = i
                break
            }
        }
        return PaletteDropTarget.ContentRow(targetRow, insertIdx)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(canvasShape)
            .background(studioTheme.mainBackground)
            .onGloballyPositioned { canvasOrigin = it.boundsInRoot().topLeft },
    ) {
        if (studioTheme.backgroundImage != null) {
            Image(
                bitmap = studioTheme.backgroundImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = studioTheme.sidePadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(studioTheme.keyGapVertical),
        ) {
            rowPlan.contentRows.forEachIndexed { rowIdx, row ->
                val isLastRow = rowIdx == rowPlan.contentRows.lastIndex
                val rowInsertIdx = (activeInsertTarget as? PaletteDropTarget.ContentRow)
                    ?.takeIf { it.rowIndex == rowIdx }?.insertIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(studioTheme.rowHeight)
                        .onGloballyPositioned { coords ->
                            val rect = coords.boundsInRoot()
                            rowBounds[rowIdx] = rect
                            onRowBoundsChanged(rowIdx, rect)
                        },
                    horizontalArrangement = Arrangement.spacedBy(studioTheme.keyGapHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Functional Row 0 Left Edge keys (e.g. Shift, or Shift + Delete when placeholder is omitted!)
                    if (isLastRow && leftEdgeKeys.isNotEmpty()) {
                        leftEdgeKeys.forEach { edgeKey ->
                            val isDraggingEdge = draggingFunctionalId == edgeKey.id
                            FunctionalKeyCap(
                                bk = edgeKey,
                                isSelected = edgeKey.id == selectedFunctionalKeyId,
                                activeContext = activeBottomContext,
                                activePage = activePage,
                                popupResolver = popupResolver,
                                studioTheme = studioTheme,
                                modifier = Modifier
                                    .weight(edgeKey.width.coerceIn(0.5f, 3.0f))
                                    .fillMaxSize()
                                    .alpha(if (isDraggingEdge) 0.35f else 1f)
                                    .onGloballyPositioned { coords ->
                                        bottomKeyBounds[edgeKey.id] = coords.boundsInRoot()
                                    }
                                    .pointerInput(edgeKey.id, rowPlan.contentRows.size, rowPlan.bottomSlots.size) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { localOffset ->
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                val rect = bottomKeyBounds[edgeKey.id]
                                                draggingFunctionalId = edgeKey.id
                                                draggingFunctionalIsRow0 = true
                                                onSelectFunctionalKey(edgeKey.id)
                                                dragFingerRoot = (rect?.topLeft ?: Offset.Zero) + localOffset
                                                internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragFingerRoot += dragAmount
                                                internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                            },
                                            onDragEnd = {
                                                val srcId = draggingFunctionalId
                                                val target = internalDropTarget
                                                draggingFunctionalId = null
                                                draggingFunctionalIsRow0 = false
                                                internalDropTarget = null
                                                if (srcId != null && target != null) {
                                                    onDropFunctionalKey(srcId, true, target)
                                                }
                                            },
                                            onDragCancel = {
                                                draggingFunctionalId = null
                                                draggingFunctionalIsRow0 = false
                                                internalDropTarget = null
                                            },
                                        )
                                    },
                                onClick = { onSelectFunctionalKey(edgeKey.id) },
                            )
                        }
                    }

                    row.keys.forEachIndexed { keyIdx, key ->
                        if (rowInsertIdx == keyIdx) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(studioTheme.rowHeight - 10.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        val isSelected = selectedFunctionalKeyId == null && key.id == state.selectedKeyId
                        val isDragging = key.id == draggingKeyId
                        val weight = key.width.let { if (it <= 0f) 1.0f else it }.coerceIn(VisualLayoutSerializer.MIN_RELATIVE_WIDTH, VisualLayoutSerializer.MAX_RELATIVE_WIDTH)
                        val isPlaceholder = key.keyType == VisualKeyType.PLACEHOLDER
                        val cornerHint = if (isShiftLayer) key.label else key.popups.primaryHintLabel(currencySymbol, popupResolver)
                        val iconRes = key.displayIconResId(isShiftLayer)
                        val dashColor = if (isSelected) MaterialTheme.colorScheme.primary else studioTheme.keyHintText.copy(alpha = 0.7f)
                        val isActionStyle = !isPlaceholder && key.styleType == VisualKeyStyleType.ACTION
                        val keyBg = when {
                            isPlaceholder -> if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent
                            key.styleType == VisualKeyStyleType.ACTION -> studioTheme.actionKeyBackground
                            key.styleType == VisualKeyStyleType.FUNCTION -> studioTheme.functionalKeyBackground
                            else -> studioTheme.keyBackground
                        }
                        val keyFg = when (key.styleType) {
                            VisualKeyStyleType.ACTION -> studioTheme.actionKeyIcon
                            VisualKeyStyleType.FUNCTION -> studioTheme.functionalKeyText
                            VisualKeyStyleType.NORMAL -> studioTheme.keyText
                        }
                        val keyIconTint = when (key.styleType) {
                            VisualKeyStyleType.ACTION -> studioTheme.actionKeyIcon
                            VisualKeyStyleType.FUNCTION -> studioTheme.keyIcon
                            VisualKeyStyleType.NORMAL -> studioTheme.keyText
                        }
                        val keyShape = if (isActionStyle && studioTheme.isRoundedStyle) {
                            RoundedCornerShape(percent = 50)
                        } else {
                            RoundedCornerShape(keyCorner)
                        }

                        Surface(
                            shape = keyShape,
                            color = keyBg,
                            border = when {
                                isPlaceholder -> null
                                isSelected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                !studioTheme.hasKeyBorders && !isActionStyle -> BorderStroke(0.5.dp, studioTheme.keyHintText.copy(alpha = 0.16f))
                                else -> null
                            },
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxSize()
                                .alpha(if (isDragging) 0.35f else 1f)
                                .then(
                                    if (isPlaceholder) Modifier.drawBehind {
                                        drawRoundRect(
                                            color = dashColor,
                                            cornerRadius = CornerRadius(keyCorner.toPx(), keyCorner.toPx()),
                                            style = Stroke(
                                                width = if (isSelected) 2.dp.toPx() else 1.25.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                                            ),
                                        )
                                    } else Modifier
                                )
                                .onGloballyPositioned { coords ->
                                    val rect = coords.boundsInRoot()
                                    keyBounds[key.id] = rect
                                    onKeyBoundsChanged(key.id, rect)
                                }
                                .clickable { onSelectKey(key.id) }
                                .pointerInput(key.id, rowPlan.contentRows.size, rowPlan.bottomSlots.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { localOffset ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val rect = keyBounds[key.id]
                                            draggingKeyId = key.id
                                            onSelectKey(key.id)
                                            dragFingerRoot = (rect?.topLeft ?: Offset.Zero) + localOffset
                                            internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragFingerRoot += dragAmount
                                            internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                        },
                                        onDragEnd = {
                                            val srcId = draggingKeyId
                                            val target = internalDropTarget
                                            draggingKeyId = null
                                            internalDropTarget = null
                                            if (srcId != null && target != null) {
                                                onDropContentKey(srcId, target)
                                            }
                                        },
                                        onDragCancel = {
                                            draggingKeyId = null
                                            internalDropTarget = null
                                        },
                                    )
                                },
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp)) {
                                if (isPlaceholder) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_studio_placeholder),
                                        contentDescription = stringResource(R.string.visual_studio_placeholder),
                                        tint = dashColor.copy(alpha = 0.7f),
                                        modifier = Modifier.size(16.dp).align(Alignment.Center),
                                    )
                                } else {
                                    if (cornerHint != null) {
                                        Text(
                                            text = cornerHint,
                                            fontSize = (10f * studioTheme.fontScale).coerceIn(8f, 13f).sp,
                                            lineHeight = 11.sp,
                                            fontFamily = studioTheme.customFontFamily,
                                            color = if (isActionStyle) studioTheme.actionKeyIcon.copy(alpha = 0.8f) else studioTheme.keyHintText.copy(alpha = 0.85f),
                                            maxLines = 1,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = 2.dp, end = 3.dp),
                                        )
                                    }
                                    if (iconRes != null) {
                                        Icon(
                                            painter = painterResource(iconRes),
                                            contentDescription = key.label,
                                            tint = keyIconTint,
                                            modifier = Modifier
                                                .size(20.dp)
                                                .rotate(key.displayIconRotationDegrees(isShiftLayer))
                                                .align(Alignment.Center),
                                        )
                                    } else {
                                        val cap = key.displayCapLabel(isShiftLayer, currencySymbol, popupResolver)
                                        val baseSp = if (cap.length > 3) 11f else 19.5f
                                        Text(
                                            text = cap,
                                            fontSize = (baseSp * studioTheme.fontScale).coerceIn(9f, 26f).sp,
                                            fontFamily = studioTheme.customFontFamily,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            color = keyFg,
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

                    if (rowInsertIdx != null && rowInsertIdx >= row.keys.size) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(studioTheme.rowHeight - 10.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }

                    // Functional Row 0 Right Edge keys (e.g. Delete when placeholder is present; empty when omitted!)
                    if (isLastRow && rightEdgeKeys.isNotEmpty()) {
                        rightEdgeKeys.forEach { edgeKey ->
                            val isDraggingEdge = draggingFunctionalId == edgeKey.id
                            FunctionalKeyCap(
                                bk = edgeKey,
                                isSelected = edgeKey.id == selectedFunctionalKeyId,
                                activeContext = activeBottomContext,
                                activePage = activePage,
                                popupResolver = popupResolver,
                                studioTheme = studioTheme,
                                modifier = Modifier
                                    .weight(edgeKey.width.coerceIn(0.5f, 3.0f))
                                    .fillMaxSize()
                                    .alpha(if (isDraggingEdge) 0.35f else 1f)
                                    .onGloballyPositioned { coords ->
                                        bottomKeyBounds[edgeKey.id] = coords.boundsInRoot()
                                    }
                                    .pointerInput(edgeKey.id, rowPlan.contentRows.size, rowPlan.bottomSlots.size) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { localOffset ->
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                val rect = bottomKeyBounds[edgeKey.id]
                                                draggingFunctionalId = edgeKey.id
                                                draggingFunctionalIsRow0 = true
                                                onSelectFunctionalKey(edgeKey.id)
                                                dragFingerRoot = (rect?.topLeft ?: Offset.Zero) + localOffset
                                                internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragFingerRoot += dragAmount
                                                internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                            },
                                            onDragEnd = {
                                                val srcId = draggingFunctionalId
                                                val target = internalDropTarget
                                                draggingFunctionalId = null
                                                draggingFunctionalIsRow0 = false
                                                internalDropTarget = null
                                                if (srcId != null && target != null) {
                                                    onDropFunctionalKey(srcId, true, target)
                                                }
                                            },
                                            onDragCancel = {
                                                draggingFunctionalId = null
                                                draggingFunctionalIsRow0 = false
                                                internalDropTarget = null
                                            },
                                        )
                                    },
                                onClick = { onSelectFunctionalKey(edgeKey.id) },
                            )
                        }
                    }
                }
            }

            // Functional Row 1: Bottom Functional Row (per-mode isolated, unified vertical blue insertion bar, bidirectional cross-row drag!)
            if (showBottomRow) {
                val bottomInsertIdx = (activeInsertTarget as? PaletteDropTarget.BottomRow)?.insertIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(studioTheme.bottomRowHeight)
                        .onGloballyPositioned { coords ->
                            val rect = coords.boundsInRoot()
                            bottomRowRect = rect
                            onBottomRowBoundsChanged(rect)
                        },
                    horizontalArrangement = Arrangement.spacedBy(studioTheme.keyGapHorizontal),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowPlan.bottomSlots.forEachIndexed { bIdx, slot ->
                        if (bottomInsertIdx == bIdx) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(studioTheme.bottomRowHeight - 10.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        when (slot) {
                            is StudioBottomSlot.MergedContent -> {
                                val mKey = slot.key
                                val isSelected = selectedFunctionalKeyId == null && mKey.id == state.selectedKeyId
                                val weight = mKey.width.let { if (it <= 0f) 1.0f else it }
                                    .coerceIn(VisualLayoutSerializer.MIN_RELATIVE_WIDTH, VisualLayoutSerializer.MAX_RELATIVE_WIDTH)
                                val cornerHint = mKey.popups.primaryHintLabel(currencySymbol, popupResolver)
                                val iconRes = mKey.displayIconResId(false)
                                val mEffectiveStyle = if (mKey.styleTypeEdited) mKey.styleType else VisualKeyStyleType.FUNCTION
                                val mIsAction = mEffectiveStyle == VisualKeyStyleType.ACTION
                                val mBg = when (mEffectiveStyle) {
                                    VisualKeyStyleType.ACTION -> studioTheme.actionKeyBackground
                                    VisualKeyStyleType.FUNCTION -> studioTheme.functionalKeyBackground
                                    VisualKeyStyleType.NORMAL -> studioTheme.keyBackground
                                }
                                val mFg = when (mEffectiveStyle) {
                                    VisualKeyStyleType.ACTION -> studioTheme.actionKeyIcon
                                    VisualKeyStyleType.FUNCTION -> studioTheme.functionalKeyText
                                    VisualKeyStyleType.NORMAL -> studioTheme.keyText
                                }
                                val mIconTint = when (mEffectiveStyle) {
                                    VisualKeyStyleType.ACTION -> studioTheme.actionKeyIcon
                                    VisualKeyStyleType.FUNCTION -> studioTheme.keyIcon
                                    VisualKeyStyleType.NORMAL -> studioTheme.keyText
                                }
                                Surface(
                                    shape = if (mIsAction && studioTheme.isRoundedStyle) RoundedCornerShape(percent = 50) else RoundedCornerShape(keyCorner),
                                    color = mBg,
                                    border = when {
                                        isSelected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                        !studioTheme.hasKeyBorders && !mIsAction -> BorderStroke(0.5.dp, studioTheme.keyHintText.copy(alpha = 0.16f))
                                        else -> null
                                    },
                                    modifier = Modifier
                                        .weight(weight)
                                        .fillMaxSize()
                                        .onGloballyPositioned { coords ->
                                            val rect = coords.boundsInRoot()
                                            keyBounds[mKey.id] = rect
                                            bottomKeyBounds[mKey.id] = rect
                                            onKeyBoundsChanged(mKey.id, rect)
                                        }
                                        .clickable { onSelectKey(mKey.id) },
                                ) {
                                    Box(modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp)) {
                                        if (cornerHint != null) {
                                            Text(
                                                text = cornerHint,
                                                fontSize = (9f * studioTheme.fontScale).coerceIn(7.5f, 12f).sp,
                                                lineHeight = 10.sp,
                                                fontFamily = studioTheme.customFontFamily,
                                                color = if (mIsAction) studioTheme.actionKeyIcon.copy(alpha = 0.8f) else studioTheme.keyHintText.copy(alpha = 0.85f),
                                                maxLines = 1,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 2.dp, end = 3.dp),
                                            )
                                        }
                                        if (iconRes != null) {
                                            Icon(
                                                painter = painterResource(iconRes),
                                                contentDescription = mKey.label,
                                                tint = mIconTint,
                                                modifier = Modifier
                                                    .size(19.dp)
                                                    .rotate(mKey.displayIconRotationDegrees(false))
                                                    .align(Alignment.Center),
                                            )
                                        } else {
                                            val cap = mKey.displayCapLabel(false, currencySymbol, popupResolver)
                                            Text(
                                                text = cap,
                                                fontSize = (16f * studioTheme.fontScale).coerceIn(10f, 22f).sp,
                                                fontFamily = studioTheme.customFontFamily,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = mFg,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.align(Alignment.Center),
                                            )
                                        }
                                    }
                                }
                            }
                            is StudioBottomSlot.Functional -> {
                                val bk = slot.key
                                val weight = when {
                                    bk.width < 0f -> 3.6f
                                    else -> bk.width.coerceIn(VisualLayoutSerializer.MIN_RELATIVE_WIDTH, VisualLayoutSerializer.MAX_RELATIVE_WIDTH)
                                }
                                val isDraggingBottom = bk.id == draggingFunctionalId
                                FunctionalKeyCap(
                                    bk = bk,
                                    isSelected = bk.id == selectedFunctionalKeyId,
                                    activeContext = activeBottomContext,
                                    activePage = activePage,
                                    popupResolver = popupResolver,
                                    studioTheme = studioTheme,
                                    modifier = Modifier
                                        .weight(weight)
                                        .fillMaxSize()
                                        .alpha(if (isDraggingBottom) 0.35f else 1f)
                                        .onGloballyPositioned { coords ->
                                            val rect = coords.boundsInRoot()
                                            bottomKeyBounds[bk.id] = rect
                                            onBottomKeyBoundsChanged(bk.id, rect)
                                        }
                                        .pointerInput(bk.id, rowPlan.contentRows.size, rowPlan.bottomSlots.size) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { localOffset ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    val rect = bottomKeyBounds[bk.id]
                                                    draggingFunctionalId = bk.id
                                                    draggingFunctionalIsRow0 = false
                                                    onSelectFunctionalKey(bk.id)
                                                    dragFingerRoot = (rect?.topLeft ?: Offset.Zero) + localOffset
                                                    internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragFingerRoot += dragAmount
                                                    internalDropTarget = resolveCanvasDropTarget(dragFingerRoot)
                                                },
                                                onDragEnd = {
                                                    val srcId = draggingFunctionalId
                                                    val target = internalDropTarget
                                                    draggingFunctionalId = null
                                                    draggingFunctionalIsRow0 = false
                                                    internalDropTarget = null
                                                    if (srcId != null && target != null) {
                                                        onDropFunctionalKey(srcId, false, target)
                                                    }
                                                },
                                                onDragCancel = {
                                                    draggingFunctionalId = null
                                                    draggingFunctionalIsRow0 = false
                                                    internalDropTarget = null
                                                },
                                            )
                                        },
                                    onClick = { onSelectFunctionalKey(bk.id) },
                                )
                            }
                        }
                    }
                    if (bottomInsertIdx != null && bottomInsertIdx >= rowPlan.bottomSlots.size) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(studioTheme.bottomRowHeight - 10.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }

        // Floating drag ghost preview (content rows)
        val draggedKey = draggingKeyId?.let { id -> state.rows.asSequence().flatMap { it.keys }.firstOrNull { it.id == id } }
        if (draggedKey != null) {
            val localPos = dragFingerRoot - canvasOrigin
            Surface(
                shape = RoundedCornerShape(keyCorner),
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset((localPos.x - 40f).roundToInt(), (localPos.y - 60f).roundToInt()) }
                    .size(width = 58.dp, height = 46.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val dragIcon = if (draggedKey.keyType == VisualKeyType.PLACEHOLDER) R.drawable.ic_studio_placeholder
                    else draggedKey.displayIconResId(isShiftLayer)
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
                            text = draggedKey.displayCapLabel(isShiftLayer, currencySymbol, popupResolver),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Floating drag ghost preview (Row 0 side keys + Row 1 Bottom Functional Row)
        val draggedFuncKey = draggingFunctionalId?.let { id -> functionalKeys.firstOrNull { it.id == id } }
        if (draggedFuncKey != null) {
            val localPos = dragFingerRoot - canvasOrigin
            Surface(
                shape = RoundedCornerShape(keyCorner),
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset((localPos.x - 40f).roundToInt(), (localPos.y - 54f).roundToInt()) }
                    .size(width = 64.dp, height = 44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val dragIcon = draggedFuncKey.displayIconResId(activeBottomContext, activePage, studioTheme.spaceBarLabel)
                    if (dragIcon != null) {
                        Icon(
                            painter = painterResource(dragIcon),
                            contentDescription = draggedFuncKey.configFor(activeBottomContext).label,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(draggedFuncKey.displayIconRotationDegrees(activeBottomContext, activePage, studioTheme.spaceBarLabel)),
                        )
                    } else {
                        Text(
                            text = draggedFuncKey.displayCapLabel(activeBottomContext, activePage, popupResolver, studioTheme.spaceBarLabel),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 16.sp,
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
private fun FunctionalKeyCap(
    bk: VisualBottomKey,
    isSelected: Boolean,
    activeContext: BottomRowContext,
    activePage: StudioPage,
    popupResolver: PopupSourceResolver?,
    studioTheme: StudioKeyboardTheme,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val cfg = bk.configFor(activeContext)
    val isPlaceholder = cfg.keyType == VisualKeyType.PLACEHOLDER
    val hint = if (isPlaceholder) null else cfg.primaryHintLabel()
    val spaceLabel = if (bk.role == BottomKeyRole.SPACE) studioTheme.spaceBarLabel else null
    val iconRes = bk.displayIconResId(activeContext, activePage, spaceLabel)
    val dashColor = if (isSelected) MaterialTheme.colorScheme.primary else studioTheme.keyHintText.copy(alpha = 0.7f)

    val isActionPill = !isPlaceholder && bk.styleType == VisualKeyStyleType.ACTION
    val isSpaceDefault = bk.role == BottomKeyRole.SPACE && !bk.styleTypeEdited && bk.styleType == VisualKeyStyleType.NORMAL
    val cornerShape = when {
        isActionPill && studioTheme.isRoundedStyle -> RoundedCornerShape(percent = 50)
        studioTheme.isRoundedStyle -> RoundedCornerShape(8.dp)
        else -> RoundedCornerShape(5.dp)
    }

    val bgColor = when {
        isPlaceholder -> if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent
        bk.styleType == VisualKeyStyleType.ACTION -> studioTheme.actionKeyBackground
        isSpaceDefault -> studioTheme.spaceBarBackground
        bk.styleType == VisualKeyStyleType.NORMAL -> studioTheme.keyBackground
        else -> studioTheme.functionalKeyBackground
    }
    val fgColor = when {
        bk.styleType == VisualKeyStyleType.ACTION -> studioTheme.actionKeyIcon
        isSpaceDefault -> studioTheme.spaceBarText
        bk.styleType == VisualKeyStyleType.NORMAL -> studioTheme.keyText
        else -> studioTheme.functionalKeyText
    }
    val iconTint = when {
        bk.styleType == VisualKeyStyleType.ACTION -> studioTheme.actionKeyIcon
        bk.styleType == VisualKeyStyleType.NORMAL -> studioTheme.keyText
        else -> studioTheme.keyIcon
    }

    Surface(
        shape = cornerShape,
        color = bgColor,
        border = when {
            isPlaceholder -> null
            isSelected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            !studioTheme.hasKeyBorders && !isActionPill && !isSpaceDefault ->
                BorderStroke(0.5.dp, studioTheme.keyHintText.copy(alpha = 0.16f))
            else -> null
        },
        modifier = modifier
            .then(
                if (isPlaceholder) Modifier.drawBehind {
                    drawRoundRect(
                        color = dashColor,
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                        style = Stroke(
                            width = if (isSelected) 2.dp.toPx() else 1.25.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                        ),
                    )
                } else Modifier
            )
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp)) {
            if (isPlaceholder) {
                Icon(
                    painter = painterResource(R.drawable.ic_studio_placeholder),
                    contentDescription = stringResource(R.string.visual_studio_placeholder),
                    tint = dashColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp).align(Alignment.Center),
                )
            } else {
                if (hint != null) {
                    Text(
                        text = hint,
                        fontSize = (9f * studioTheme.fontScale).coerceIn(7.5f, 12f).sp,
                        lineHeight = 10.sp,
                        fontFamily = studioTheme.customFontFamily,
                        color = if (isActionPill) studioTheme.actionKeyIcon.copy(alpha = 0.8f) else studioTheme.keyHintText.copy(alpha = 0.85f),
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 2.dp, end = 3.dp),
                    )
                }
                if (iconRes != null) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = cfg.label,
                        tint = iconTint,
                        modifier = Modifier
                            .size(19.dp)
                            .rotate(bk.displayIconRotationDegrees(activeContext, activePage, spaceLabel))
                            .align(Alignment.Center),
                    )
                } else {
                    val cap = bk.displayCapLabel(activeContext, activePage, popupResolver, spaceLabel)
                    val baseSp = when {
                        bk.role == BottomKeyRole.SPACE -> 13f
                        cap.length > 3 -> 11f
                        else -> 16f
                    }
                    Text(
                        text = cap,
                        fontSize = (baseSp * studioTheme.fontScale).coerceIn(9f, 22f).sp,
                        fontFamily = studioTheme.customFontFamily,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = fgColor,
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
