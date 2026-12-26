// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import kotlin.math.roundToInt

/**
 * Pure-Kotlin state controller for the Visual Layout Studio with full Undo/Redo history,
 * key editing, multi-source per-key popup editing, width adjustment, row/key operations,
 * and horizontal/vertical repositioning.
 */
class VisualLayoutStudioController(
    private val initialState: VisualLayoutState,
    private val popupResolver: PopupSourceResolver? = null,
) {
    companion object {
        const val MAX_ROWS = 8
        const val MAX_KEYS_PER_ROW = 20
        const val MAX_LABEL_LENGTH = 20
        const val MAX_POPUP_LABEL_LENGTH = 10
        const val MAX_POPUPS_PER_KEY = 20
        private const val MAX_HISTORY = 100
    }

    var state: VisualLayoutState = initialState
        private set

    private val baselineRowsByBaseName = mutableMapOf<String, List<VisualKeyRow>>(
        initialState.baseLayoutName to initialState.rows
    )
    private val undoStack = ArrayDeque<VisualLayoutState>()
    private val redoStack = ArrayDeque<VisualLayoutState>()
    private var widthGestureBaseline: VisualLayoutState? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val selectedBaseLayoutName: String get() = state.baseLayoutName
    val hasSwitchedBaseLayout: Boolean get() = state.baseLayoutName != initialState.baseLayoutName
    val hasRawJsonOverride: Boolean get() = state.rawJsonOverride != null
    val hasRawFunctionalJsonOverride: Boolean get() = state.rawFunctionalJsonOverride != null
    val hasContentEdits: Boolean
        get() = hasRawJsonOverride || state.rows != (baselineRowsByBaseName[state.baseLayoutName] ?: initialState.rows)
    val isMainDirty: Boolean get() = hasSwitchedBaseLayout || hasContentEdits
    val isEmojiToggleDirty: Boolean get() = state.showEmojiKey != initialState.showEmojiKey
    val isLanguageToggleDirty: Boolean get() = state.showLanguageSwitchKey != initialState.showLanguageSwitchKey
    val hasPreferenceToggleChanges: Boolean get() = isEmojiToggleDirty || isLanguageToggleDirty
    val isBottomRowDirty: Boolean
        get() = hasRawFunctionalJsonOverride ||
            stripHidden(state.bottomKeys) != stripHidden(initialState.bottomKeys) ||
            state.sideKeysByMode != initialState.sideKeysByMode ||
            stripHiddenByMode(state.bottomKeysByMode) != stripHiddenByMode(initialState.bottomKeysByMode) ||
            state.hasRow0PlaceholderByMode != initialState.hasRow0PlaceholderByMode
    val isDirty: Boolean get() = isMainDirty || isBottomRowDirty || hasPreferenceToggleChanges

    private fun stripHidden(list: List<VisualBottomKey>): List<VisualBottomKey> =
        list.map { if (it.hiddenByPreference) it.copy(hiddenByPreference = false) else it }

    private fun stripHiddenByMode(
        map: Map<FunctionalRowMode, List<VisualBottomKey>>,
    ): Map<FunctionalRowMode, List<VisualBottomKey>> =
        map.mapValues { (_, list) -> stripHidden(list) }

    /**
     * Switches this controller to another preset or existing custom layout, recording its unmodified
     * rows as the new baseline so saving unmodified simply binds that layout without cloning it.
     */
    fun switchBaseLayout(newBaseLayoutName: String, newRows: List<VisualKeyRow>): Boolean {
        if (newRows.isEmpty()) return false
        baselineRowsByBaseName[newBaseLayoutName] = newRows
        commit(
            state.copy(
                rows = newRows,
                selectedKeyId = newRows.firstOrNull()?.keys?.firstOrNull()?.id,
                selectedBottomKeyId = null,
                baseLayoutName = newBaseLayoutName,
                rawJsonOverride = null,
            )
        )
        return true
    }

    /**
     * Replaces content rows from in-Studio Code Editor (`</>` -> Apply), preserving [rawJsonOverride]
     * verbatim for re-opening `</>` and saving, pushed onto Undo/Redo.
     */
    fun applyParsedRows(newRows: List<VisualKeyRow>, rawJsonOverride: String? = null): Boolean {
        if (newRows.isEmpty()) return false
        commit(
            state.copy(
                rows = newRows,
                selectedKeyId = newRows.firstOrNull()?.keys?.firstOrNull()?.id,
                selectedBottomKeyId = null,
                rawJsonOverride = rawJsonOverride,
            )
        )
        return true
    }

    /**
     * Replaces per-mode Row 0 + Row 1 functional keys and placeholder flags from in-Studio Code
     * Editor (`</>` -> Apply), preserving [rawFunctionalJsonOverride] verbatim until a subsequent
     * visual functional edit occurs.
     */
    fun applyParsedFunctionalLayout(
        parsed: ParsedFunctionalLayout,
        rawFunctionalJsonOverride: String? = null,
    ): Boolean = applyParsedFunctionalByMode(
        sideByMode = parsed.sideKeysByMode,
        row1ByMode = parsed.bottomKeysByMode,
        hasRow0PlaceholderByMode = parsed.hasRow0PlaceholderByMode,
        rawFunctionalJsonOverride = rawFunctionalJsonOverride,
    )

    /**
     * Replaces per-mode Row 0 + Row 1 functional keys from in-Studio Code Editor (`</>` -> Apply).
     */
    fun applyParsedFunctionalByMode(
        sideByMode: Map<FunctionalRowMode, List<VisualBottomKey>>,
        row1ByMode: Map<FunctionalRowMode, List<VisualBottomKey>>,
        hasRow0PlaceholderByMode: Map<FunctionalRowMode, Boolean> = state.effectiveHasRow0PlaceholderByMode(),
        rawFunctionalJsonOverride: String? = null,
    ): Boolean {
        val alphaRow0 = sideByMode[FunctionalRowMode.ALPHABET].orEmpty()
        val alphaRow1 = row1ByMode[FunctionalRowMode.ALPHABET].orEmpty()
        if (alphaRow1.isEmpty()) return false
        val newBottomKeys = alphaRow0 + alphaRow1
        val allIds = (sideByMode.values.flatten() + row1ByMode.values.flatten()).mapTo(HashSet()) { it.id }
        val keepSelected = state.selectedBottomKeyId?.takeIf { it in allIds }
        commit(
            state.copy(
                bottomKeys = newBottomKeys,
                sideKeysByMode = sideByMode,
                bottomKeysByMode = row1ByMode,
                hasRow0PlaceholderByMode = hasRow0PlaceholderByMode,
                selectedBottomKeyId = keepSelected,
                rawFunctionalJsonOverride = rawFunctionalJsonOverride,
            )
        )
        return true
    }

    /**
     * Backwards-compatible functional key replacement for callers with shared Row 0 + per-mode Row 1.
     */
    fun applyParsedFunctionalKeysByMode(
        row0Keys: List<VisualBottomKey>,
        byMode: Map<FunctionalRowMode, List<VisualBottomKey>>,
    ): Boolean = applyParsedFunctionalByMode(
        sideByMode = FunctionalRowMode.entries.associateWith { row0Keys },
        row1ByMode = byMode,
    )

    /**
     * Backwards-compatible functional key replacement for single-list callers.
     */
    fun applyParsedFunctionalKeys(newFunctionalKeys: List<VisualBottomKey>): Boolean {
        if (newFunctionalKeys.none { it.functionalRow == 1 }) return false
        val row0 = newFunctionalKeys.filter { it.functionalRow == 0 }
        val row1 = newFunctionalKeys.filter { it.functionalRow == 1 }
        val updatedSideByMode = state.effectiveSideKeysByMode() + (state.activeFunctionalMode to row0)
        val updatedByMode = state.effectiveBottomKeysByMode() + (state.activeFunctionalMode to row1)
        val keepSelected = state.selectedBottomKeyId?.takeIf { id -> newFunctionalKeys.any { it.id == id } }
        commit(
            state.copy(
                bottomKeys = (updatedSideByMode[FunctionalRowMode.ALPHABET] ?: row0) +
                    (updatedByMode[FunctionalRowMode.ALPHABET] ?: row1),
                sideKeysByMode = updatedSideByMode,
                bottomKeysByMode = updatedByMode,
                selectedBottomKeyId = keepSelected,
                rawFunctionalJsonOverride = null,
            )
        )
        return true
    }

    /**
     * Inserts a brand-new key dragged directly from the top palette (`Tools`, `Emojis`, `Unicodes`)
     * into content row [rowIndex] at [insertIndex], selecting it and pushing onto Undo/Redo.
     */
    fun insertFromPalette(rowIndex: Int, insertIndex: Int, item: PaletteDragItem): Boolean {
        val targetRow = state.rows.getOrNull(rowIndex) ?: return false
        if (targetRow.keys.size >= MAX_KEYS_PER_ROW) return false
        val clampedIdx = insertIndex.coerceIn(0, targetRow.keys.size)
        val popups = if (item.keyType == VisualKeyType.CHARACTER) {
            popupResolver?.resolveDefaultsForKey(item.label, rowIndex, clampedIdx) ?: VisualKeyPopups()
        } else VisualKeyPopups()
        val newKey = VisualKey(
            label = item.label,
            keyCode = item.keyCode,
            width = 1.0f,
            keyType = item.keyType,
            popups = popups,
            contentEdited = true,
        )
        val newKeys = targetRow.keys.toMutableList()
        newKeys.add(clampedIdx, newKey)
        val newRows = state.rows.toMutableList()
        newRows[rowIndex] = targetRow.copy(keys = newKeys)
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null, rawJsonOverride = null))
        return true
    }

    /**
     * Inserts a brand-new key dragged directly from the top palette into Row 1 (Bottom Functional
     * Row) of the active [FunctionalRowMode] at visible gap [insertRow1Index], syncing `showEmojiKey` /
     * `showLanguageSwitchKey` strictly when placed in `ALPHABET` Row 1.
     */
    fun insertBottomFromPalette(insertRow1Index: Int, item: PaletteDragItem): Boolean {
        val mode = state.activeFunctionalMode
        val fullRow1 = state.row1FunctionalKeys(mode)
        if (fullRow1.count { !it.hiddenByPreference } >= MAX_KEYS_PER_ROW) return false
        val toggleKind = if (mode == FunctionalRowMode.ALPHABET) {
            when (item.label) {
                "emoji" -> ConditionalToggleKind.EMOJI
                com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.LANGUAGE_SWITCH -> ConditionalToggleKind.LANGUAGE
                else -> null
            }
        } else null
        val newKey = VisualBottomKey(
            role = BottomKeyRole.OTHER,
            functionalRow = 1,
            width = 1.0f,
            defaultWidth = 1.0f,
            widthEdited = false,
            supportsContexts = false,
            conditionalToggle = toggleKind,
            hiddenByPreference = false,
            contexts = mapOf(
                BottomRowContext.NORMAL to BottomRowContextConfig(
                    label = item.label,
                    keyType = item.keyType,
                    labelEdited = true,
                    popups = emptyList(),
                    popupsEdited = false,
                    defaultLabel = item.label,
                    defaultKeyType = item.keyType,
                    defaultPopups = emptyList(),
                )
            ),
        )
        val (updatedRow1, nextShowEmoji, nextShowLang) = insertIntoRow1WithSync(mode, fullRow1, insertRow1Index, newKey)
        commitModeRow1(
            mode = mode,
            newRow1 = updatedRow1,
            selectedBottomId = newKey.id,
            showEmojiKey = nextShowEmoji,
            showLanguageSwitchKey = nextShowLang,
        )
        return true
    }

    fun setActiveFunctionalMode(mode: FunctionalRowMode) {
        if (state.activeFunctionalMode == mode) return
        state = state.copy(
            activeFunctionalMode = mode,
            selectedBottomKeyId = null,
        )
    }

    fun selectKey(keyId: String) {
        if (state.findKeyPosition(keyId) != null) {
            state = state.copy(selectedKeyId = keyId, selectedBottomKeyId = null)
        }
    }

    fun selectBottomKey(bottomKeyId: String) {
        val exists = state.bottomKeys.any { it.id == bottomKeyId } ||
            state.sideKeysByMode.values.any { list -> list.any { it.id == bottomKeyId } } ||
            state.bottomKeysByMode.values.any { list -> list.any { it.id == bottomKeyId } }
        if (exists) {
            state = state.copy(selectedKeyId = null, selectedBottomKeyId = bottomKeyId)
        }
    }

    fun clearBottomKeySelection() {
        if (state.selectedBottomKeyId != null) {
            state = state.copy(selectedBottomKeyId = null)
        }
    }

    fun setBottomContext(context: BottomRowContext) {
        if (state.activeBottomContext != context) {
            state = state.copy(activeBottomContext = context)
        }
    }

    fun assignCharacter(char: String, shiftLayer: Boolean = false) {
        val trimmed = char.take(MAX_LABEL_LENGTH)
        if (trimmed.isEmpty()) return
        if (state.selectedBottomKeyId != null) {
            assignBottomKeyLabel(trimmed, VisualKeyType.CHARACTER)
            return
        }
        if (shiftLayer) {
            mutateSelectedKey { key ->
                key.copy(shiftLabel = trimmed, shiftKeyType = VisualKeyType.CHARACTER, shiftEdited = true)
            }
            return
        }
        mutateSelectedKeyWithPos { key, rIdx, cIdx ->
            val updatedPopups = if (key.popups.isExplicit) key.popups
            else popupResolver?.resolveDefaultsForKey(trimmed, rIdx, cIdx, key.popups.layoutPopups) ?: key.popups
            key.copy(
                label = trimmed,
                outputText = null,
                keyCode = null,
                keyType = VisualKeyType.CHARACTER,
                preservedRawNode = null,
                popups = updatedPopups,
                contentEdited = true,
            )
        }
    }

    fun assignPhrase(text: String, shiftLayer: Boolean = false) {
        val cleaned = text.trim().take(MAX_LABEL_LENGTH)
        if (cleaned.isEmpty()) return
        val type = if (cleaned.codePointCount(0, cleaned.length) == 1) {
            VisualKeyType.CHARACTER
        } else {
            VisualKeyType.PHRASE
        }
        if (state.selectedBottomKeyId != null) {
            assignBottomKeyLabel(cleaned, type)
            return
        }
        if (shiftLayer) {
            mutateSelectedKey { key ->
                key.copy(shiftLabel = cleaned, shiftKeyType = type, shiftEdited = true)
            }
            return
        }
        mutateSelectedKey { key ->
            key.copy(
                label = cleaned,
                outputText = null,
                keyCode = null,
                keyType = type,
                preservedRawNode = null,
                contentEdited = true,
            )
        }
    }

    fun assignEmoji(emoji: String, shiftLayer: Boolean = false) {
        if (emoji.isBlank()) return
        if (state.selectedBottomKeyId != null) {
            assignBottomKeyLabel(emoji, VisualKeyType.EMOJI)
            return
        }
        if (shiftLayer) {
            mutateSelectedKey { key ->
                key.copy(shiftLabel = emoji, shiftKeyType = VisualKeyType.EMOJI, shiftEdited = true)
            }
            return
        }
        mutateSelectedKey { key ->
            key.copy(
                label = emoji,
                outputText = null,
                keyCode = null,
                keyType = VisualKeyType.EMOJI,
                preservedRawNode = null,
                contentEdited = true,
            )
        }
    }

    fun assignTool(preset: ToolKeyPreset, shiftLayer: Boolean = false) {
        if (preset.jsonLabel == StudioToolPresets.PLACEHOLDER_LABEL) {
            if (state.selectedBottomKeyId != null) {
                assignBottomKeyLabel(StudioToolPresets.PLACEHOLDER_LABEL, VisualKeyType.PLACEHOLDER)
                return
            }
            mutateSelectedKey { key ->
                key.copy(
                    label = StudioToolPresets.PLACEHOLDER_LABEL,
                    outputText = null,
                    keyCode = null,
                    keyType = VisualKeyType.PLACEHOLDER,
                    preservedRawNode = null,
                    preservedPopup = null,
                    popups = VisualKeyPopups(),
                    contentEdited = true,
                )
            }
            return
        }
        if (state.selectedBottomKeyId != null) {
            assignBottomKeyLabel(preset.jsonLabel, VisualKeyType.ACTION)
            return
        }
        if (shiftLayer) {
            mutateSelectedKey { key ->
                key.copy(shiftLabel = preset.jsonLabel, shiftKeyType = VisualKeyType.ACTION, shiftEdited = true)
            }
            return
        }
        mutateSelectedKey { key ->
            key.copy(
                label = preset.jsonLabel,
                outputText = null,
                keyCode = preset.keyCode,
                keyType = VisualKeyType.ACTION,
                preservedRawNode = null,
                contentEdited = true,
            )
        }
    }

    // ── Phase 3: Interactive Bottom Functional Row Operations ───────────────

    fun addBottomKeyAfterSelected(): Boolean {
        val selected = state.selectedBottomKey() ?: return false
        if (selected.functionalRow != 1) return false
        val mode = state.activeFunctionalMode
        val row1 = state.row1FunctionalKeys(mode).toMutableList()
        if (row1.size >= MAX_KEYS_PER_ROW) return false
        val idx = row1.indexOfFirst { it.id == selected.id }
        if (idx < 0) return false
        val newKey = VisualBottomKey(
            role = BottomKeyRole.OTHER,
            functionalRow = 1,
            width = 1.0f,
            defaultWidth = 1.0f,
            widthEdited = false,
            supportsContexts = false,
            contexts = mapOf(
                BottomRowContext.NORMAL to BottomRowContextConfig(
                    label = "?",
                    keyType = VisualKeyType.CHARACTER,
                    labelEdited = true,
                    popups = emptyList(),
                    popupsEdited = false,
                    defaultLabel = "?",
                    defaultKeyType = VisualKeyType.CHARACTER,
                    defaultPopups = emptyList(),
                )
            ),
        )
        row1.add(idx + 1, newKey)
        commitModeRow1(mode, row1, selectedBottomId = newKey.id)
        return true
    }

    fun deleteSelectedBottomKey(): Boolean {
        val selected = state.selectedBottomKey() ?: return false
        val mode = state.activeFunctionalMode
        if (selected.functionalRow == 0) {
            val row0 = state.row0FunctionalKeys(mode).filterNot { it.id == selected.id }
            commitModeRow0(mode, row0, selectedBottomId = null)
            return true
        }
        val fullRow1 = state.row1FunctionalKeys(mode)
        val visibleRow1 = fullRow1.filter { !it.hiddenByPreference }
        if (visibleRow1.size <= 1) return false
        val visIdx = visibleRow1.indexOfFirst { it.id == selected.id }
        if (visIdx < 0) return false
        val (updatedRow1, nextShowEmoji, nextShowLang) = removeOrHideFromRow1WithSync(mode, fullRow1, selected.id)
        val remainingVisible = updatedRow1.filter { !it.hiddenByPreference }
        val nextId = remainingVisible.getOrNull(visIdx.coerceAtMost(remainingVisible.lastIndex))?.id
        commitModeRow1(
            mode = mode,
            newRow1 = updatedRow1,
            selectedBottomId = nextId,
            showEmojiKey = nextShowEmoji,
            showLanguageSwitchKey = nextShowLang,
        )
        return true
    }

    fun moveSelectedBottomKey(dx: Int): Boolean {
        if (dx == 0) return false
        val selected = state.selectedBottomKey() ?: return false
        if (selected.functionalRow != 1) return false
        val mode = state.activeFunctionalMode
        val visibleRow1 = state.visibleRow1FunctionalKeys(mode)
        val idx = visibleRow1.indexOfFirst { it.id == selected.id }
        if (idx < 0) return false
        val target = (idx + dx).coerceIn(0, visibleRow1.lastIndex)
        if (target == idx) return false
        return moveBottomKeyTo(selected.id, target)
    }

    fun moveBottomKeyTo(sourceBottomKeyId: String, targetVisibleRow1Index: Int): Boolean {
        val mode = state.activeFunctionalMode
        val fullRow1 = state.row1FunctionalKeys(mode).toMutableList()
        val srcFullIdx = fullRow1.indexOfFirst { it.id == sourceBottomKeyId }
        if (srcFullIdx < 0) return false
        val visibleCount = fullRow1.count { !it.hiddenByPreference }
        val clampedVisTarget = targetVisibleRow1Index.coerceIn(0, (visibleCount - 1).coerceAtLeast(0))
        val moved = fullRow1.removeAt(srcFullIdx)
        val insertFullIdx = visibleToFullRow1Index(fullRow1, clampedVisTarget)
        fullRow1.add(insertFullIdx, moved)
        commitModeRow1(mode, fullRow1, selectedBottomId = moved.id)
        return true
    }

    /**
     * Moves a Row 1 bottom key to exact visible gap [insertRow1Index] (`0..visibleRow1.size`)
     * matching the blue vertical insertion bar, adjusting for removal when moving rightward.
     */
    fun moveBottomKeyToGap(sourceBottomKeyId: String, insertRow1Index: Int): Boolean {
        val mode = state.activeFunctionalMode
        val visibleRow1 = state.visibleRow1FunctionalKeys(mode)
        val srcIdx = visibleRow1.indexOfFirst { it.id == sourceBottomKeyId }
        if (srcIdx < 0) return false
        val clampedGap = insertRow1Index.coerceIn(0, visibleRow1.size)
        if (clampedGap == srcIdx || clampedGap == srcIdx + 1) return false
        val targetIdx = if (clampedGap > srcIdx) clampedGap - 1 else clampedGap
        return moveBottomKeyTo(sourceBottomKeyId, targetIdx)
    }

    /**
     * Moves a content key to exact gap `(targetRowIndex, insertIndex)` (`0..row.size`) matching
     * the blue vertical insertion bar, adjusting for removal on same-row rightward moves.
     */
    fun moveKeyToGap(sourceKeyId: String, targetRowIndex: Int, insertIndex: Int): Boolean {
        val (srcRowIdx, srcKeyIdx) = state.findKeyPosition(sourceKeyId) ?: return false
        val targetRow = state.rows.getOrNull(targetRowIndex) ?: return false
        val clampedGap = insertIndex.coerceIn(0, targetRow.keys.size)
        if (srcRowIdx == targetRowIndex) {
            if (clampedGap == srcKeyIdx || clampedGap == srcKeyIdx + 1) return false
            val targetIdx = if (clampedGap > srcKeyIdx) clampedGap - 1 else clampedGap
            return moveKeyTo(sourceKeyId, targetRowIndex, targetIdx)
        }
        return moveKeyTo(sourceKeyId, targetRowIndex, clampedGap)
    }

    /**
     * Atomically moves a content key from `state.rows` down into the Bottom Functional Row
     * of `activeFunctionalMode` at visible gap [insertRow1Index] (1 single Undo/Redo step).
     */
    fun moveContentKeyToBottomRow(sourceKeyId: String, insertRow1Index: Int): Boolean {
        if (state.totalKeyCount() <= 1) return false
        val (srcRowIdx, srcKeyIdx) = state.findKeyPosition(sourceKeyId) ?: return false
        val mode = state.activeFunctionalMode
        val fullRow1 = state.row1FunctionalKeys(mode)
        if (fullRow1.count { !it.hiddenByPreference } >= MAX_KEYS_PER_ROW) return false

        val srcRow = state.rows[srcRowIdx]
        val movedKey = srcRow.keys[srcKeyIdx]
        val newRows = state.rows.toMutableList()
        val newSrcKeys = srcRow.keys.toMutableList().apply { removeAt(srcKeyIdx) }
        if (newSrcKeys.isEmpty()) newRows.removeAt(srcRowIdx)
        else newRows[srcRowIdx] = srcRow.copy(keys = newSrcKeys)

        val rawConverted = convertContentKeyToBottomKey(movedKey)
        val toggleKind = if (mode == FunctionalRowMode.ALPHABET) FunctionalLayoutSerializer.detectConditionalToggleKind(rawConverted) else null
        val converted = rawConverted.copy(conditionalToggle = toggleKind, hiddenByPreference = false)
        val (updatedRow1, nextShowEmoji, nextShowLang) = insertIntoRow1WithSync(mode, fullRow1, insertRow1Index, converted)

        val updatedRow1ByMode = state.effectiveBottomKeysByMode() + (mode to updatedRow1)
        val alphaRow0 = state.row0FunctionalKeys(FunctionalRowMode.ALPHABET)
        val alphaRow1 = updatedRow1ByMode[FunctionalRowMode.ALPHABET].orEmpty()
        commit(
            state.copy(
                rows = newRows,
                bottomKeys = alphaRow0 + alphaRow1,
                bottomKeysByMode = updatedRow1ByMode,
                selectedKeyId = null,
                selectedBottomKeyId = converted.id,
                rawJsonOverride = null,
                rawFunctionalJsonOverride = null,
                showEmojiKey = nextShowEmoji,
                showLanguageSwitchKey = nextShowLang,
            )
        )
        return true
    }

    /**
     * Atomically moves EITHER a Row 1 bottom key OR a Row 0 edge key (`Delete` / `Shift`) into
     * content row `(targetRowIndex, insertIndex)` (1 single Undo/Redo step, zero duplicate in Row 0).
     */
    fun moveBottomKeyToContentRow(sourceBottomKeyId: String, targetRowIndex: Int, insertIndex: Int): Boolean {
        val targetRow = state.rows.getOrNull(targetRowIndex) ?: return false
        if (targetRow.keys.size >= MAX_KEYS_PER_ROW) return false
        val mode = state.activeFunctionalMode
        val row0 = state.row0FunctionalKeys(mode)
        val fullRow1 = state.row1FunctionalKeys(mode)

        val row0Idx = row0.indexOfFirst { it.id == sourceBottomKeyId }
        val row1Idx = if (row0Idx < 0) fullRow1.indexOfFirst { it.id == sourceBottomKeyId && !it.hiddenByPreference } else -1
        if (row0Idx < 0 && row1Idx < 0) return false
        if (row1Idx >= 0 && fullRow1.count { !it.hiddenByPreference } <= 1) return false

        val sourceKey = if (row0Idx >= 0) row0[row0Idx] else fullRow1[row1Idx]
        val newVisualKey = convertBottomKeyToContentKey(sourceKey, state.activeBottomContext)

        val newKeys = targetRow.keys.toMutableList()
        newKeys.add(insertIndex.coerceIn(0, newKeys.size), newVisualKey)
        val newRows = state.rows.toMutableList()
        newRows[targetRowIndex] = targetRow.copy(keys = newKeys)

        val updatedSideByMode = if (row0Idx >= 0) {
            state.effectiveSideKeysByMode() + (mode to row0.filterNot { it.id == sourceBottomKeyId })
        } else state.effectiveSideKeysByMode()

        var nextShowEmoji = state.showEmojiKey
        var nextShowLang = state.showLanguageSwitchKey
        val updatedRow1ByMode = if (row1Idx >= 0) {
            val (nextRow1, e, l) = removeOrHideFromRow1WithSync(mode, fullRow1, sourceBottomKeyId)
            nextShowEmoji = e
            nextShowLang = l
            state.effectiveBottomKeysByMode() + (mode to nextRow1)
        } else state.effectiveBottomKeysByMode()

        val alphaRow0 = updatedSideByMode[FunctionalRowMode.ALPHABET].orEmpty()
        val alphaRow1 = updatedRow1ByMode[FunctionalRowMode.ALPHABET].orEmpty()
        commit(
            state.copy(
                rows = newRows,
                bottomKeys = alphaRow0 + alphaRow1,
                sideKeysByMode = updatedSideByMode,
                bottomKeysByMode = updatedRow1ByMode,
                selectedKeyId = newVisualKey.id,
                selectedBottomKeyId = null,
                rawJsonOverride = null,
                rawFunctionalJsonOverride = null,
                showEmojiKey = nextShowEmoji,
                showLanguageSwitchKey = nextShowLang,
            )
        )
        return true
    }

    /**
     * Atomically moves a Row 0 edge key (`Delete` / `Shift`) into Row 1 (Bottom Functional Row)
     * at visible gap [insertRow1Index], omitting it from Row 0 for `activeFunctionalMode` (zero duplicate!).
     */
    fun moveRow0KeyToBottomRow(sourceBottomKeyId: String, insertRow1Index: Int): Boolean {
        val mode = state.activeFunctionalMode
        val row0 = state.row0FunctionalKeys(mode)
        val srcIdx = row0.indexOfFirst { it.id == sourceBottomKeyId }
        if (srcIdx < 0) return false
        val fullRow1 = state.row1FunctionalKeys(mode).toMutableList()
        if (fullRow1.count { !it.hiddenByPreference } >= MAX_KEYS_PER_ROW) return false

        val srcKey = row0[srcIdx]
        val cfg = srcKey.configFor(BottomRowContext.NORMAL)
        val rawLabel = when {
            cfg.labelEdited -> cfg.label
            srcKey.role == BottomKeyRole.DELETE_SIDE -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.DELETE
            srcKey.role == BottomKeyRole.SHIFT_SIDE -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.SHIFT
            else -> cfg.label
        }
        val movedToRow1 = VisualBottomKey(
            role = BottomKeyRole.OTHER,
            functionalRow = 1,
            width = srcKey.width.let { if (it <= 0f) 1.0f else it },
            defaultWidth = 1.0f,
            widthEdited = srcKey.width != 1.0f,
            supportsContexts = false,
            contexts = mapOf(
                BottomRowContext.NORMAL to BottomRowContextConfig(
                    label = rawLabel,
                    keyType = cfg.keyType,
                    labelEdited = true,
                    popups = cfg.popups,
                    popupsEdited = cfg.popupsEdited,
                    defaultLabel = rawLabel,
                    defaultKeyType = cfg.keyType,
                    defaultPopups = cfg.popups,
                )
            ),
        )
        val insertFullIdx = visibleToFullRow1Index(fullRow1, insertRow1Index)
        fullRow1.add(insertFullIdx, movedToRow1)

        val updatedSideByMode = state.effectiveSideKeysByMode() + (mode to row0.filterNot { it.id == sourceBottomKeyId })
        val updatedRow1ByMode = state.effectiveBottomKeysByMode() + (mode to fullRow1)
        val alphaRow0 = updatedSideByMode[FunctionalRowMode.ALPHABET].orEmpty()
        val alphaRow1 = updatedRow1ByMode[FunctionalRowMode.ALPHABET].orEmpty()
        commit(
            state.copy(
                bottomKeys = alphaRow0 + alphaRow1,
                sideKeysByMode = updatedSideByMode,
                bottomKeysByMode = updatedRow1ByMode,
                selectedKeyId = null,
                selectedBottomKeyId = movedToRow1.id,
                rawFunctionalJsonOverride = null,
            )
        )
        return true
    }

    /** Cross-controller helper (for secondary pages like Symbols/More/D-Pad): removes & returns a content key. */
    fun extractContentKeyForCrossMove(sourceKeyId: String): VisualKey? {
        if (state.totalKeyCount() <= 1) return null
        val (srcRowIdx, srcKeyIdx) = state.findKeyPosition(sourceKeyId) ?: return null
        val srcRow = state.rows[srcRowIdx]
        val removed = srcRow.keys[srcKeyIdx]
        val newRows = state.rows.toMutableList()
        val newSrcKeys = srcRow.keys.toMutableList().apply { removeAt(srcKeyIdx) }
        if (newSrcKeys.isEmpty()) newRows.removeAt(srcRowIdx)
        else newRows[srcRowIdx] = srcRow.copy(keys = newSrcKeys)
        commit(state.copy(rows = newRows, selectedKeyId = newRows.firstOrNull()?.keys?.firstOrNull()?.id, selectedBottomKeyId = null, rawJsonOverride = null))
        return removed
    }

    /** Cross-controller helper: inserts a converted bottom/side key into this page's content row. */
    fun insertContentKeyFromBottom(targetRowIndex: Int, insertIndex: Int, bottomKey: VisualBottomKey, context: BottomRowContext): Boolean {
        val targetRow = state.rows.getOrNull(targetRowIndex) ?: return false
        if (targetRow.keys.size >= MAX_KEYS_PER_ROW) return false
        val newVisualKey = convertBottomKeyToContentKey(bottomKey, context)
        val newKeys = targetRow.keys.toMutableList()
        newKeys.add(insertIndex.coerceIn(0, newKeys.size), newVisualKey)
        val newRows = state.rows.toMutableList()
        newRows[targetRowIndex] = targetRow.copy(keys = newKeys)
        commit(state.copy(rows = newRows, selectedKeyId = newVisualKey.id, selectedBottomKeyId = null, rawJsonOverride = null))
        return true
    }

    /** Cross-controller helper: removes & returns a Row 0 or Row 1 functional key from activeFunctionalMode. */
    fun extractFunctionalKeyForCrossMove(sourceBottomKeyId: String): VisualBottomKey? {
        val mode = state.activeFunctionalMode
        val row0 = state.row0FunctionalKeys(mode)
        val row0Match = row0.firstOrNull { it.id == sourceBottomKeyId }
        if (row0Match != null) {
            commitModeRow0(mode, row0.filterNot { it.id == sourceBottomKeyId }, selectedBottomId = null)
            return row0Match
        }
        val fullRow1 = state.row1FunctionalKeys(mode)
        if (fullRow1.count { !it.hiddenByPreference } <= 1) return null
        val row1Match = fullRow1.firstOrNull { it.id == sourceBottomKeyId && !it.hiddenByPreference } ?: return null
        val (updatedRow1, nextShowEmoji, nextShowLang) = removeOrHideFromRow1WithSync(mode, fullRow1, sourceBottomKeyId)
        commitModeRow1(mode, updatedRow1, selectedBottomId = null, showEmojiKey = nextShowEmoji, showLanguageSwitchKey = nextShowLang)
        return row1Match
    }

    /** Cross-controller helper: inserts a converted content key into activeFunctionalMode's Row 1 at visible gap [insertRow1Index]. */
    fun insertBottomKeyFromContent(insertRow1Index: Int, contentKey: VisualKey): Boolean {
        val mode = state.activeFunctionalMode
        val fullRow1 = state.row1FunctionalKeys(mode)
        if (fullRow1.count { !it.hiddenByPreference } >= MAX_KEYS_PER_ROW) return false
        val rawConverted = convertContentKeyToBottomKey(contentKey)
        val toggleKind = if (mode == FunctionalRowMode.ALPHABET) FunctionalLayoutSerializer.detectConditionalToggleKind(rawConverted) else null
        val converted = rawConverted.copy(conditionalToggle = toggleKind, hiddenByPreference = false)
        val (updatedRow1, nextShowEmoji, nextShowLang) = insertIntoRow1WithSync(mode, fullRow1, insertRow1Index, converted)
        commitModeRow1(mode, updatedRow1, selectedBottomId = converted.id, showEmojiKey = nextShowEmoji, showLanguageSwitchKey = nextShowLang)
        return true
    }

    private fun convertContentKeyToBottomKey(key: VisualKey): VisualBottomKey {
        val explicitPopups = if (key.popups.isExplicit) key.popups.allItemsInOrder() else key.popups.layoutPopups
        val w = if (key.width <= 0f) 1.0f else key.width
        return VisualBottomKey(
            role = BottomKeyRole.OTHER,
            functionalRow = 1,
            width = w,
            defaultWidth = 1.0f,
            widthEdited = w != 1.0f,
            supportsContexts = false,
            contexts = mapOf(
                BottomRowContext.NORMAL to BottomRowContextConfig(
                    label = key.label,
                    keyType = key.keyType,
                    labelEdited = true,
                    popups = explicitPopups,
                    popupsEdited = key.popups.isExplicit,
                    defaultLabel = key.label,
                    defaultKeyType = key.keyType,
                    defaultPopups = explicitPopups,
                )
            ),
            styleType = key.styleType,
            defaultStyleType = VisualKeyStyleType.defaultForLabel(key.label),
            styleTypeEdited = key.styleTypeEdited,
        )
    }

    private fun convertBottomKeyToContentKey(bk: VisualBottomKey, context: BottomRowContext): VisualKey {
        val cfg = bk.configFor(context)
        val rawLabel = when {
            cfg.labelEdited -> cfg.label
            bk.role == BottomKeyRole.DELETE_SIDE -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.DELETE
            bk.role == BottomKeyRole.SHIFT_SIDE -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.SHIFT
            bk.role == BottomKeyRole.SYMBOL_ALPHA -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.SYMBOL_ALPHA
            bk.role == BottomKeyRole.SPACE -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.SPACE
            bk.role == BottomKeyRole.ACTION -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.ACTION
            bk.role == BottomKeyRole.NUMPAD -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.NUMPAD
            bk.role == BottomKeyRole.DPAD -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.DPAD
            bk.role == BottomKeyRole.ZWNJ -> com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.ZWNJ
            else -> cfg.label
        }
        val preset = StudioToolPresets.byJsonLabel(rawLabel)
        val keyType = when {
            cfg.keyType == VisualKeyType.PLACEHOLDER -> VisualKeyType.PLACEHOLDER
            preset != null || bk.role in setOf(
                BottomKeyRole.DELETE_SIDE, BottomKeyRole.SHIFT_SIDE, BottomKeyRole.SYMBOL_ALPHA,
                BottomKeyRole.SPACE, BottomKeyRole.ACTION, BottomKeyRole.NUMPAD, BottomKeyRole.DPAD, BottomKeyRole.ZWNJ,
            ) -> VisualKeyType.ACTION
            else -> cfg.keyType
        }
        val w = if (bk.width <= 0f) 1.0f else bk.width
        val popups = if (cfg.popupsEdited) {
            VisualKeyPopups(layoutPopups = cfg.popups, mainHintItemId = cfg.popups.firstOrNull()?.id, isExplicit = true)
        } else {
            VisualKeyPopups()
        }
        return VisualKey(
            label = rawLabel,
            keyCode = preset?.keyCode,
            width = w,
            keyType = keyType,
            popups = popups,
            contentEdited = true,
            styleType = bk.styleType,
            styleTypeEdited = bk.styleType != VisualKeyStyleType.defaultForLabel(rawLabel),
        )
    }

    /**
     * Cycles the selected content key's visual style type (`Normal` -> `Function` -> `Action` -> `Normal`),
     * preserving output character/phrase/code/popups untouched. Disabled on `Placeholder` spacers.
     */
    fun cycleSelectedKeyStyleType(): Boolean {
        val current = state.selectedKey() ?: return false
        if (current.keyType == VisualKeyType.PLACEHOLDER) return false
        val nextStyle = current.styleType.next()
        val defaultStyle = VisualKeyStyleType.defaultForLabel(current.label)
        mutateSelectedKey { key ->
            key.copy(
                styleType = nextStyle,
                styleTypeEdited = nextStyle != defaultStyle,
            )
        }
        return true
    }

    /**
     * Cycles the selected Bottom/Side functional key's visual style type (`Normal` -> `Function` -> `Action` -> `Normal`),
     * preserving all Normal/URL/Email labels, codes, and popups untouched. Disabled on `Placeholder` spacers.
     */
    fun cycleSelectedBottomKeyStyleType(): Boolean {
        val current = state.selectedBottomKey() ?: return false
        val ctx = if (current.supportsContexts) state.activeBottomContext else BottomRowContext.NORMAL
        if (current.configFor(ctx).keyType == VisualKeyType.PLACEHOLDER) return false
        val nextStyle = current.styleType.next()
        mutateSelectedBottomKey { key ->
            key.copy(
                styleType = nextStyle,
                styleTypeEdited = nextStyle != key.defaultStyleType,
            )
        }
        return true
    }

    fun assignBottomKeyLabel(label: String, keyType: VisualKeyType) {
        mutateSelectedBottomKey { key ->
            val ctx = if (key.supportsContexts) state.activeBottomContext else BottomRowContext.NORMAL
            val cfg = key.configFor(ctx)
            val updatedCfg = cfg.copy(
                label = label,
                keyType = keyType,
                labelEdited = true,
            )
            key.copy(contexts = key.contexts + (ctx to updatedCfg))
        }
    }

    fun setSelectedBottomKeyWidth(relativeWidth: Float) {
        val clamped = VisualLayoutSerializer.snapRelativeWidth(relativeWidth)
        mutateSelectedBottomKey { key ->
            if (key.width == clamped) key
            else key.copy(width = clamped, widthEdited = clamped != key.defaultWidth)
        }
    }

    fun previewSelectedBottomKeyWidth(relativeWidth: Float) {
        val clamped = VisualLayoutSerializer.snapRelativeWidth(relativeWidth)
        if (widthGestureBaseline == null) widthGestureBaseline = state
        val next = transformSelectedBottomKeyState(state) { key ->
            if (key.width == clamped) key
            else key.copy(width = clamped, widthEdited = clamped != key.defaultWidth)
        } ?: return
        state = next
    }

    fun setSelectedBottomKeyAutoWidth() {
        mutateSelectedBottomKey { key ->
            if (key.width < 0f) key
            else key.copy(width = -1.0f, widthEdited = key.defaultWidth >= 0f)
        }
    }

    fun resetSelectedBottomKeyWidth() {
        mutateSelectedBottomKey { key ->
            key.copy(width = key.defaultWidth, widthEdited = false)
        }
    }

    fun addPopupToSelectedBottomKey(label: String, keyType: VisualKeyType = VisualKeyType.CHARACTER): Boolean {
        val cleaned = if (keyType == VisualKeyType.ACTION) label else label.trim().take(MAX_POPUP_LABEL_LENGTH)
        if (cleaned.isEmpty()) return false
        val key = state.selectedBottomKey() ?: return false
        val ctx = if (key.supportsContexts) state.activeBottomContext else BottomRowContext.NORMAL
        val cfg = key.configFor(ctx)
        if (cfg.popups.size >= MAX_POPUPS_PER_KEY) return false
        val item = VisualPopupItem(label = cleaned, keyType = keyType)
        mutateSelectedBottomKey { bk ->
            val c = bk.configFor(ctx)
            bk.copy(contexts = bk.contexts + (ctx to c.copy(popups = c.popups + item, popupsEdited = true)))
        }
        return true
    }

    fun removePopupFromSelectedBottomKey(itemId: String) {
        mutateSelectedBottomKey { key ->
            val ctx = if (key.supportsContexts) state.activeBottomContext else BottomRowContext.NORMAL
            val cfg = key.configFor(ctx)
            val nextPopups = cfg.popups.filterNot { it.id == itemId }
            key.copy(contexts = key.contexts + (ctx to cfg.copy(popups = nextPopups, popupsEdited = true)))
        }
    }

    fun reorderPopupInSelectedBottomKey(itemId: String, delta: Int) {
        if (delta == 0) return
        mutateSelectedBottomKey { key ->
            val ctx = if (key.supportsContexts) state.activeBottomContext else BottomRowContext.NORMAL
            val cfg = key.configFor(ctx)
            val idx = cfg.popups.indexOfFirst { it.id == itemId }
            if (idx < 0) return@mutateSelectedBottomKey key
            val target = (idx + delta).coerceIn(0, cfg.popups.lastIndex)
            if (target == idx) return@mutateSelectedBottomKey key
            val mutable = cfg.popups.toMutableList()
            val moved = mutable.removeAt(idx)
            mutable.add(target, moved)
            key.copy(contexts = key.contexts + (ctx to cfg.copy(popups = mutable, popupsEdited = true)))
        }
    }

    fun movePopupInSelectedBottomKeyToGap(itemId: String, insertGapIndex: Int): Boolean {
        val current = state.selectedBottomKey() ?: return false
        val ctx = if (current.supportsContexts) state.activeBottomContext else BottomRowContext.NORMAL
        val popups = current.configFor(ctx).popups
        val srcIdx = popups.indexOfFirst { it.id == itemId }
        if (srcIdx < 0) return false
        val clampedGap = insertGapIndex.coerceIn(0, popups.size)
        if (clampedGap == srcIdx || clampedGap == srcIdx + 1) return false
        val targetIdx = if (clampedGap > srcIdx) clampedGap - 1 else clampedGap
        mutateSelectedBottomKey { key ->
            val cfg = key.configFor(ctx)
            val mutable = cfg.popups.toMutableList()
            val moved = mutable.removeAt(srcIdx)
            mutable.add(targetIdx, moved)
            key.copy(contexts = key.contexts + (ctx to cfg.copy(popups = mutable, popupsEdited = true)))
        }
        return true
    }

    fun resetSelectedBottomContext() {
        mutateSelectedBottomKey { key ->
            val ctx = if (key.supportsContexts) state.activeBottomContext else BottomRowContext.NORMAL
            val cfg = key.configFor(ctx)
            key.copy(contexts = key.contexts + (ctx to cfg.resetToDefault()))
        }
    }

    fun resetSelectedBottomKey() {
        mutateSelectedBottomKey { key -> key.resetToDefault() }
    }

    private fun commitModeRow0(
        mode: FunctionalRowMode,
        newRow0: List<VisualBottomKey>,
        selectedBottomId: String? = state.selectedBottomKeyId,
    ) {
        val updatedSideByMode = state.effectiveSideKeysByMode() + (mode to newRow0)
        val alphaRow0 = updatedSideByMode[FunctionalRowMode.ALPHABET].orEmpty()
        val alphaRow1 = state.row1FunctionalKeys(FunctionalRowMode.ALPHABET)
        commit(
            state.copy(
                bottomKeys = alphaRow0 + alphaRow1,
                sideKeysByMode = updatedSideByMode,
                selectedKeyId = null,
                selectedBottomKeyId = selectedBottomId,
                rawFunctionalJsonOverride = null,
            )
        )
    }

    private fun visibleToFullRow1Index(fullRow1: List<VisualBottomKey>, visibleInsertIndex: Int): Int {
        if (visibleInsertIndex <= 0) return 0
        var seenVisible = 0
        fullRow1.forEachIndexed { idx, bk ->
            if (!bk.hiddenByPreference) {
                if (seenVisible == visibleInsertIndex) return idx
                seenVisible++
            }
        }
        return fullRow1.size
    }

    private fun insertIntoRow1WithSync(
        mode: FunctionalRowMode,
        fullRow1: List<VisualBottomKey>,
        visibleInsertIndex: Int,
        newKey: VisualBottomKey,
    ): Triple<List<VisualBottomKey>, Boolean, Boolean> {
        var nextShowEmoji = state.showEmojiKey
        var nextShowLang = state.showLanguageSwitchKey
        val toggleKind = if (mode == FunctionalRowMode.ALPHABET) newKey.conditionalToggle else null
        // Remove any hidden duplicate anchor of the same toggle kind BEFORE computing insert index
        val cleaned = if (toggleKind != null) {
            fullRow1.filterNot { it.hiddenByPreference && it.conditionalToggle == toggleKind }
        } else fullRow1
        val mutable = cleaned.toMutableList()
        val insertFullIdx = visibleToFullRow1Index(mutable, visibleInsertIndex)
        mutable.add(insertFullIdx, newKey)
        if (toggleKind == ConditionalToggleKind.EMOJI) nextShowEmoji = true
        if (toggleKind == ConditionalToggleKind.LANGUAGE) nextShowLang = true
        return Triple(mutable, nextShowEmoji, nextShowLang)
    }

    private fun removeOrHideFromRow1WithSync(
        mode: FunctionalRowMode,
        fullRow1: List<VisualBottomKey>,
        targetId: String,
    ): Triple<List<VisualBottomKey>, Boolean, Boolean> {
        var nextShowEmoji = state.showEmojiKey
        var nextShowLang = state.showLanguageSwitchKey
        val idx = fullRow1.indexOfFirst { it.id == targetId }
        if (idx < 0) return Triple(fullRow1, nextShowEmoji, nextShowLang)
        val target = fullRow1[idx]
        val toggleKind = if (mode == FunctionalRowMode.ALPHABET) {
            FunctionalLayoutSerializer.detectConditionalToggleKind(target)
        } else null
        val updated = if (toggleKind != null) {
            // Preserve last position as a hidden anchor for future Preferences re-enable
            fullRow1.mapIndexed { i, bk ->
                if (i == idx) bk.copy(conditionalToggle = toggleKind, hiddenByPreference = true)
                else bk
            }
        } else {
            fullRow1.filterNot { it.id == targetId }
        }
        if (toggleKind == ConditionalToggleKind.EMOJI &&
            updated.none { !it.hiddenByPreference && FunctionalLayoutSerializer.detectConditionalToggleKind(it) == ConditionalToggleKind.EMOJI }
        ) {
            nextShowEmoji = false
        }
        if (toggleKind == ConditionalToggleKind.LANGUAGE &&
            updated.none { !it.hiddenByPreference && FunctionalLayoutSerializer.detectConditionalToggleKind(it) == ConditionalToggleKind.LANGUAGE }
        ) {
            nextShowLang = false
        }
        return Triple(updated, nextShowEmoji, nextShowLang)
    }

    private fun commitModeRow1(
        mode: FunctionalRowMode,
        newRow1: List<VisualBottomKey>,
        selectedBottomId: String? = state.selectedBottomKeyId,
        showEmojiKey: Boolean = state.showEmojiKey,
        showLanguageSwitchKey: Boolean = state.showLanguageSwitchKey,
    ) {
        val updatedByMode = state.effectiveBottomKeysByMode() + (mode to newRow1)
        val alphaRow0 = state.row0FunctionalKeys(FunctionalRowMode.ALPHABET)
        val alphaRow1 = updatedByMode[FunctionalRowMode.ALPHABET].orEmpty()
        commit(
            state.copy(
                bottomKeys = alphaRow0 + alphaRow1,
                bottomKeysByMode = updatedByMode,
                selectedKeyId = null,
                selectedBottomKeyId = selectedBottomId,
                rawFunctionalJsonOverride = null,
                showEmojiKey = showEmojiKey,
                showLanguageSwitchKey = showLanguageSwitchKey,
            )
        )
    }

    private fun mutateSelectedBottomKey(transform: (VisualBottomKey) -> VisualBottomKey) {
        val targetId = state.selectedBottomKeyId ?: return
        val mode = state.activeFunctionalMode
        // Check active mode's Row 0 first (Shift / Delete side keys)
        val activeRow0 = state.row0FunctionalKeys(mode)
        val row0Idx = activeRow0.indexOfFirst { it.id == targetId }
        if (row0Idx >= 0) {
            val oldKey = activeRow0[row0Idx]
            val newKey = transform(oldKey)
            if (newKey == oldKey) return
            val updated = activeRow0.toMutableList().apply { set(row0Idx, newKey) }
            commitModeRow0(mode, updated, selectedBottomId = targetId)
            return
        }
        // Check active mode's Row 1
        val activeRow1 = state.row1FunctionalKeys(mode)
        val idxInActive = activeRow1.indexOfFirst { it.id == targetId }
        if (idxInActive >= 0) {
            val oldKey = activeRow1[idxInActive]
            val newKey = transform(oldKey)
            if (newKey == oldKey) return
            val updated = activeRow1.toMutableList()
            updated[idxInActive] = newKey
            commitModeRow1(mode, updated, selectedBottomId = targetId)
            return
        }
        for (m in FunctionalRowMode.entries) {
            val r0 = state.row0FunctionalKeys(m)
            val r0Idx = r0.indexOfFirst { it.id == targetId }
            if (r0Idx >= 0) {
                val oldKey = r0[r0Idx]
                val newKey = transform(oldKey)
                if (newKey == oldKey) return
                val updated = r0.toMutableList().apply { set(r0Idx, newKey) }
                commitModeRow0(m, updated, selectedBottomId = targetId)
                return
            }
            val list = state.row1FunctionalKeys(m)
            val idx = list.indexOfFirst { it.id == targetId }
            if (idx >= 0) {
                val oldKey = list[idx]
                val newKey = transform(oldKey)
                if (newKey == oldKey) return
                val updated = list.toMutableList()
                updated[idx] = newKey
                commitModeRow1(m, updated, selectedBottomId = targetId)
                return
            }
        }
    }

    private fun transformSelectedBottomKeyState(
        base: VisualLayoutState,
        transform: (VisualBottomKey) -> VisualBottomKey,
    ): VisualLayoutState? {
        val targetId = base.selectedBottomKeyId ?: return null
        val mode = base.activeFunctionalMode
        val activeRow0 = base.row0FunctionalKeys(mode)
        val row0Idx = activeRow0.indexOfFirst { it.id == targetId }
        if (row0Idx >= 0) {
            val oldKey = activeRow0[row0Idx]
            val newKey = transform(oldKey)
            if (newKey == oldKey) return null
            val updatedRow0 = activeRow0.toMutableList().apply { set(row0Idx, newKey) }
            val updatedSideByMode = base.effectiveSideKeysByMode() + (mode to updatedRow0)
            val alphaRow0 = updatedSideByMode[FunctionalRowMode.ALPHABET].orEmpty()
            val alphaRow1 = base.row1FunctionalKeys(FunctionalRowMode.ALPHABET)
            return base.copy(
                bottomKeys = alphaRow0 + alphaRow1,
                sideKeysByMode = updatedSideByMode,
                selectedKeyId = null,
                selectedBottomKeyId = targetId,
                rawFunctionalJsonOverride = null,
            )
        }
        val activeRow1 = base.row1FunctionalKeys(mode)
        val row1Idx = activeRow1.indexOfFirst { it.id == targetId }
        if (row1Idx >= 0) {
            val oldKey = activeRow1[row1Idx]
            val newKey = transform(oldKey)
            if (newKey == oldKey) return null
            val updatedRow1 = activeRow1.toMutableList().apply { set(row1Idx, newKey) }
            val updatedByMode = base.effectiveBottomKeysByMode() + (mode to updatedRow1)
            val alphaRow0 = base.row0FunctionalKeys(FunctionalRowMode.ALPHABET)
            val alphaRow1 = updatedByMode[FunctionalRowMode.ALPHABET].orEmpty()
            return base.copy(
                bottomKeys = alphaRow0 + alphaRow1,
                bottomKeysByMode = updatedByMode,
                selectedKeyId = null,
                selectedBottomKeyId = targetId,
                rawFunctionalJsonOverride = null,
            )
        }
        return null
    }

    // ── Phase 2: Multi-Source Per-Key Popup & Hint Operations ───────────────

    fun addPopupToSelected(
        label: String,
        keyType: VisualKeyType = VisualKeyType.CHARACTER,
        source: VisualPopupSource = VisualPopupSource.LAYOUT,
    ): Boolean {
        val cleaned = if (keyType == VisualKeyType.ACTION) label else label.trim().take(MAX_POPUP_LABEL_LENGTH)
        if (cleaned.isEmpty()) return false
        val current = state.selectedKey() ?: return false
        if (current.popups.totalCount() >= MAX_POPUPS_PER_KEY && source != VisualPopupSource.NUMBER_ROW && source != VisualPopupSource.SYMBOLS) {
            return false
        }
        val item = VisualPopupItem(label = cleaned, keyType = keyType)
        mutateSelectedKey { key ->
            val p = key.popups
            val updated = when (source) {
                VisualPopupSource.LAYOUT -> p.copy(
                    layoutPopups = p.layoutPopups + item,
                    isExplicit = true,
                )
                VisualPopupSource.LANGUAGE_PRIORITY -> p.copy(
                    languagePriorityPopups = p.languagePriorityPopups + item,
                    isExplicit = true,
                    languagePriorityPopupsEdited = true,
                )
                VisualPopupSource.LANGUAGE -> p.copy(
                    languagePopups = p.languagePopups + item,
                    isExplicit = true,
                    languagePopupsEdited = true,
                )
                VisualPopupSource.NUMBER_ROW -> p.copy(
                    numberPopup = item,
                    isExplicit = true,
                )
                VisualPopupSource.SYMBOLS -> p.copy(
                    symbolPopup = item,
                    isExplicit = true,
                )
            }
            key.copy(popups = updated)
        }
        return true
    }

    fun addToolPopupToSelected(preset: ToolKeyPreset): Boolean =
        addPopupToSelected(preset.jsonLabel, VisualKeyType.ACTION, VisualPopupSource.LAYOUT)

    fun removePopupFromSelected(source: VisualPopupSource, itemId: String) {
        mutateSelectedKey { key ->
            val p = key.popups
            val updated = when (source) {
                VisualPopupSource.LAYOUT -> p.copy(
                    layoutPopups = p.layoutPopups.filterNot { it.id == itemId },
                    mainHintItemId = if (p.mainHintItemId == itemId) null else p.mainHintItemId,
                    isExplicit = true,
                )
                VisualPopupSource.LANGUAGE_PRIORITY -> p.copy(
                    languagePriorityPopups = p.languagePriorityPopups.filterNot { it.id == itemId },
                    mainHintItemId = if (p.mainHintItemId == itemId) null else p.mainHintItemId,
                    isExplicit = true,
                    languagePriorityPopupsEdited = true,
                )
                VisualPopupSource.LANGUAGE -> p.copy(
                    languagePopups = p.languagePopups.filterNot { it.id == itemId },
                    mainHintItemId = if (p.mainHintItemId == itemId) null else p.mainHintItemId,
                    isExplicit = true,
                    languagePopupsEdited = true,
                )
                VisualPopupSource.NUMBER_ROW -> p.copy(
                    numberPopup = null,
                    mainHintItemId = if (p.mainHintItemId == itemId) null else p.mainHintItemId,
                    isExplicit = true,
                )
                VisualPopupSource.SYMBOLS -> p.copy(
                    symbolPopup = null,
                    mainHintItemId = if (p.mainHintItemId == itemId) null else p.mainHintItemId,
                    isExplicit = true,
                )
            }
            key.copy(popups = updated)
        }
    }

    fun reorderPopupInSelected(source: VisualPopupSource, itemId: String, delta: Int) {
        if (delta == 0) return
        mutateSelectedKey { key ->
            val p = key.popups
            fun moveInList(list: List<VisualPopupItem>): List<VisualPopupItem> {
                val idx = list.indexOfFirst { it.id == itemId }
                if (idx < 0) return list
                val target = (idx + delta).coerceIn(0, list.lastIndex)
                if (target == idx) return list
                val mutable = list.toMutableList()
                val moved = mutable.removeAt(idx)
                mutable.add(target, moved)
                return mutable
            }
            val updated = when (source) {
                VisualPopupSource.LAYOUT -> p.copy(layoutPopups = moveInList(p.layoutPopups), isExplicit = true)
                VisualPopupSource.LANGUAGE_PRIORITY -> p.copy(
                    languagePriorityPopups = moveInList(p.languagePriorityPopups),
                    isExplicit = true,
                    languagePriorityPopupsEdited = true,
                )
                VisualPopupSource.LANGUAGE -> p.copy(
                    languagePopups = moveInList(p.languagePopups),
                    isExplicit = true,
                    languagePopupsEdited = true,
                )
                else -> p
            }
            key.copy(popups = updated)
        }
    }

    fun movePopupInSelectedToGap(source: VisualPopupSource, itemId: String, insertGapIndex: Int): Boolean {
        val current = state.selectedKey() ?: return false
        val list = when (source) {
            VisualPopupSource.LAYOUT -> current.popups.layoutPopups
            VisualPopupSource.LANGUAGE_PRIORITY -> current.popups.languagePriorityPopups
            VisualPopupSource.LANGUAGE -> current.popups.languagePopups
            else -> return false
        }
        val srcIdx = list.indexOfFirst { it.id == itemId }
        if (srcIdx < 0) return false
        val clampedGap = insertGapIndex.coerceIn(0, list.size)
        if (clampedGap == srcIdx || clampedGap == srcIdx + 1) return false
        val targetIdx = if (clampedGap > srcIdx) clampedGap - 1 else clampedGap
        mutateSelectedKey { key ->
            val p = key.popups
            val mutable = list.toMutableList()
            val moved = mutable.removeAt(srcIdx)
            mutable.add(targetIdx, moved)
            val updated = when (source) {
                VisualPopupSource.LAYOUT -> p.copy(layoutPopups = mutable, isExplicit = true)
                VisualPopupSource.LANGUAGE_PRIORITY -> p.copy(
                    languagePriorityPopups = mutable,
                    isExplicit = true,
                    languagePriorityPopupsEdited = true,
                )
                VisualPopupSource.LANGUAGE -> p.copy(
                    languagePopups = mutable,
                    isExplicit = true,
                    languagePopupsEdited = true,
                )
                else -> p
            }
            key.copy(popups = updated)
        }
        return true
    }

    fun setPrimaryHintPopupOnSelected(itemId: String?) {
        mutateSelectedKey { key ->
            key.copy(popups = key.popups.copy(mainHintItemId = itemId, isExplicit = true))
        }
    }

    fun resetSelectedKeyPopups() {
        mutateSelectedKeyWithPos { key, rIdx, cIdx ->
            val restored = popupResolver?.resolveDefaultsForKey(key.label, rIdx, cIdx)
                ?: VisualKeyPopups(isExplicit = false)
            key.copy(popups = restored)
        }
    }

    // ── Width & Structural Operations ───────────────────────────────────────

    fun beginWidthGesture() {
        if (widthGestureBaseline == null) {
            widthGestureBaseline = state
        }
    }

    fun endWidthGesture() {
        val baseline = widthGestureBaseline ?: return
        widthGestureBaseline = null
        if (state != baseline) {
            undoStack.addLast(baseline)
            if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
            redoStack.clear()
        }
    }

    fun previewSelectedKeyWidth(relativeWidth: Float) {
        val clamped = VisualLayoutSerializer.snapRelativeWidth(relativeWidth)
        val (rIdx, kIdx) = state.findKeyPosition(state.selectedKeyId) ?: return
        val row = state.rows[rIdx]
        val oldKey = row.keys[kIdx]
        if (oldKey.width == clamped) return
        if (widthGestureBaseline == null) widthGestureBaseline = state
        val newKeys = row.keys.toMutableList()
        newKeys[kIdx] = oldKey.copy(width = clamped)
        val newRows = state.rows.toMutableList()
        newRows[rIdx] = row.copy(keys = newKeys)
        state = state.copy(rows = newRows, selectedKeyId = oldKey.id, selectedBottomKeyId = null, rawJsonOverride = null)
    }

    fun setSelectedKeyWidth(relativeWidth: Float) {
        val clamped = VisualLayoutSerializer.snapRelativeWidth(relativeWidth)
        val current = state.selectedKey() ?: return
        if (current.width == clamped) return
        mutateSelectedKey { key -> key.copy(width = clamped) }
    }

    fun resetSelectedKeyWidth() = setSelectedKeyWidth(1.0f)

    fun addKeyAfterSelected(): Boolean {
        val (rIdx, kIdx) = state.findKeyPosition(state.selectedKeyId)
            ?: (state.rows.lastIndex to (state.rows.lastOrNull()?.keys?.lastIndex ?: -1))
        val targetRow = state.rows.getOrNull(rIdx) ?: return false
        if (targetRow.keys.size >= MAX_KEYS_PER_ROW) return false

        val newKey = VisualKey(label = "?", keyType = VisualKeyType.CHARACTER)
        val newKeys = targetRow.keys.toMutableList()
        val insertAt = (kIdx + 1).coerceIn(0, newKeys.size)
        newKeys.add(insertAt, newKey)
        val newRows = state.rows.toMutableList()
        newRows[rIdx] = targetRow.copy(keys = newKeys)
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null, rawJsonOverride = null))
        return true
    }

    fun deleteSelectedKey(): Boolean {
        if (state.totalKeyCount() <= 1) return false
        val (rIdx, kIdx) = state.findKeyPosition(state.selectedKeyId) ?: return false
        val targetRow = state.rows[rIdx]
        val newRows = state.rows.toMutableList()

        val nextSelectedId: String?
        if (targetRow.keys.size == 1) {
            newRows.removeAt(rIdx)
            val fallbackRow = newRows.getOrNull(rIdx.coerceAtMost(newRows.lastIndex))
            nextSelectedId = fallbackRow?.keys?.firstOrNull()?.id
        } else {
            val newKeys = targetRow.keys.toMutableList()
            newKeys.removeAt(kIdx)
            newRows[rIdx] = targetRow.copy(keys = newKeys)
            nextSelectedId = newKeys.getOrNull(kIdx.coerceAtMost(newKeys.lastIndex))?.id
        }
        commit(state.copy(rows = newRows, selectedKeyId = nextSelectedId, selectedBottomKeyId = null, rawJsonOverride = null))
        return true
    }

    fun addRow(insertAtTop: Boolean = false): Boolean {
        if (state.rows.size >= MAX_ROWS) return false
        val newKey = VisualKey(label = "★", keyType = VisualKeyType.CHARACTER)
        val newRow = VisualKeyRow(keys = listOf(newKey))
        val newRows = state.rows.toMutableList()
        if (insertAtTop) newRows.add(0, newRow) else newRows.add(newRow)
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null, rawJsonOverride = null))
        return true
    }

    fun deleteSelectedRow(): Boolean {
        if (state.rows.size <= 1) return false
        val (rIdx, _) = state.findKeyPosition(state.selectedKeyId) ?: (state.rows.lastIndex to 0)
        val newRows = state.rows.toMutableList()
        newRows.removeAt(rIdx)
        val fallbackRow = newRows.getOrNull(rIdx.coerceAtMost(newRows.lastIndex))
        commit(state.copy(rows = newRows, selectedKeyId = fallbackRow?.keys?.firstOrNull()?.id, selectedBottomKeyId = null, rawJsonOverride = null))
        return true
    }

    fun moveSelectedKey(dx: Int, dy: Int): Boolean {
        val keyId = state.selectedKeyId ?: return false
        val (rIdx, kIdx) = state.findKeyPosition(keyId) ?: return false
        if (dx != 0) {
            val row = state.rows[rIdx]
            val targetIdx = (kIdx + dx).coerceIn(0, row.keys.lastIndex)
            if (targetIdx == kIdx) return false
            return moveKeyTo(keyId, rIdx, targetIdx)
        }
        if (dy != 0) {
            val targetRowIdx = (rIdx + dy).coerceIn(0, state.rows.lastIndex)
            if (targetRowIdx == rIdx) return false
            val targetRow = state.rows[targetRowIdx]
            if (targetRow.keys.size >= MAX_KEYS_PER_ROW) return false
            val targetIdx = kIdx.coerceIn(0, targetRow.keys.size)
            return moveKeyTo(keyId, targetRowIdx, targetIdx)
        }
        return false
    }

    fun moveKeyTo(sourceKeyId: String, targetRowIndex: Int, targetKeyIndex: Int): Boolean {
        val (srcRowIdx, srcKeyIdx) = state.findKeyPosition(sourceKeyId) ?: return false
        if (targetRowIndex !in state.rows.indices) return false
        if (srcRowIdx == targetRowIndex) {
            val row = state.rows[srcRowIdx]
            val clampedTarget = targetKeyIndex.coerceIn(0, row.keys.lastIndex)
            if (clampedTarget == srcKeyIdx) return false
            val newKeys = row.keys.toMutableList()
            val moved = newKeys.removeAt(srcKeyIdx)
            newKeys.add(clampedTarget, moved)
            val newRows = state.rows.toMutableList()
            newRows[srcRowIdx] = row.copy(keys = newKeys)
            commit(state.copy(rows = newRows, selectedKeyId = moved.id, selectedBottomKeyId = null, rawJsonOverride = null))
            return true
        } else {
            val srcRow = state.rows[srcRowIdx]
            val dstRow = state.rows[targetRowIndex]
            if (dstRow.keys.size >= MAX_KEYS_PER_ROW) return false
            val newSrcKeys = srcRow.keys.toMutableList()
            val moved = newSrcKeys.removeAt(srcKeyIdx)
            val newDstKeys = dstRow.keys.toMutableList()
            newDstKeys.add(targetKeyIndex.coerceIn(0, newDstKeys.size), moved)
            val newRows = state.rows.toMutableList()
            newRows[targetRowIndex] = dstRow.copy(keys = newDstKeys)
            if (newSrcKeys.isEmpty()) {
                newRows.removeAt(srcRowIdx)
            } else {
                newRows[srcRowIdx] = srcRow.copy(keys = newSrcKeys)
            }
            commit(state.copy(rows = newRows, selectedKeyId = moved.id, selectedBottomKeyId = null, rawJsonOverride = null))
            return true
        }
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        redoStack.addLast(state)
        state = undoStack.removeLast()
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        undoStack.addLast(state)
        state = redoStack.removeLast()
        return true
    }

    fun reset(): Boolean {
        if (!isDirty) return false
        commit(initialState)
        return true
    }

    private fun mutateSelectedKey(transform: (VisualKey) -> VisualKey) {
        mutateSelectedKeyWithPos { key, _, _ -> transform(key) }
    }

    private fun mutateSelectedKeyWithPos(transform: (VisualKey, Int, Int) -> VisualKey) {
        val (rIdx, kIdx) = state.findKeyPosition(state.selectedKeyId) ?: return
        val row = state.rows[rIdx]
        val oldKey = row.keys[kIdx]
        val newKey = transform(oldKey, rIdx, kIdx)
        if (newKey == oldKey) return
        val newKeys = row.keys.toMutableList()
        newKeys[kIdx] = newKey
        val newRows = state.rows.toMutableList()
        newRows[rIdx] = row.copy(keys = newKeys)
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null, rawJsonOverride = null))
    }

    private fun commit(next: VisualLayoutState) {
        undoStack.addLast(state)
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        state = next
    }
}
