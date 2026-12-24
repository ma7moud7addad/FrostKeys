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

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val selectedBaseLayoutName: String get() = state.baseLayoutName
    val hasSwitchedBaseLayout: Boolean get() = state.baseLayoutName != initialState.baseLayoutName
    val hasContentEdits: Boolean
        get() = state.rows != (baselineRowsByBaseName[state.baseLayoutName] ?: initialState.rows)
    val isMainDirty: Boolean get() = hasSwitchedBaseLayout || hasContentEdits
    val isBottomRowDirty: Boolean
        get() = state.bottomKeys != initialState.bottomKeys ||
            state.bottomKeysByMode != initialState.bottomKeysByMode
    val isDirty: Boolean get() = isMainDirty || isBottomRowDirty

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
            )
        )
        return true
    }

    /**
     * Replaces content rows from in-Studio Code Editor (`</>` -> Apply), pushing onto Undo/Redo.
     */
    fun applyParsedRows(newRows: List<VisualKeyRow>): Boolean {
        if (newRows.isEmpty()) return false
        commit(
            state.copy(
                rows = newRows,
                selectedKeyId = newRows.firstOrNull()?.keys?.firstOrNull()?.id,
                selectedBottomKeyId = null,
            )
        )
        return true
    }

    /**
     * Replaces functional keys (Row 0 + per-mode Row 1) from in-Studio Code Editor (`</>` -> Apply).
     */
    fun applyParsedFunctionalKeysByMode(
        row0Keys: List<VisualBottomKey>,
        byMode: Map<FunctionalRowMode, List<VisualBottomKey>>,
    ): Boolean {
        val alphaRow1 = byMode[FunctionalRowMode.ALPHABET].orEmpty()
        if (alphaRow1.isEmpty()) return false
        val newBottomKeys = row0Keys + alphaRow1
        val allIds = (newBottomKeys + byMode.values.flatten()).mapTo(HashSet()) { it.id }
        val keepSelected = state.selectedBottomKeyId?.takeIf { it in allIds }
        commit(
            state.copy(
                bottomKeys = newBottomKeys,
                bottomKeysByMode = byMode,
                selectedBottomKeyId = keepSelected,
            )
        )
        return true
    }

    /**
     * Backwards-compatible functional key replacement for single-list callers.
     */
    fun applyParsedFunctionalKeys(newFunctionalKeys: List<VisualBottomKey>): Boolean {
        if (newFunctionalKeys.none { it.functionalRow == 1 }) return false
        val row0 = newFunctionalKeys.filter { it.functionalRow == 0 }
        val row1 = newFunctionalKeys.filter { it.functionalRow == 1 }
        val updatedByMode = state.effectiveBottomKeysByMode() + (state.activeFunctionalMode to row1)
        val keepSelected = state.selectedBottomKeyId?.takeIf { id -> newFunctionalKeys.any { it.id == id } }
        commit(
            state.copy(
                bottomKeys = row0 + (updatedByMode[FunctionalRowMode.ALPHABET] ?: row1),
                bottomKeysByMode = updatedByMode,
                selectedBottomKeyId = keepSelected,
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
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null))
        return true
    }

    /**
     * Inserts a brand-new key dragged directly from the top palette into Row 1 (Bottom Functional
     * Row) of the active [FunctionalRowMode] at [insertRow1Index], marking ONLY `LayoutType.FUNCTIONAL` dirty.
     */
    fun insertBottomFromPalette(insertRow1Index: Int, item: PaletteDragItem): Boolean {
        val mode = state.activeFunctionalMode
        val row1 = state.row1FunctionalKeys(mode).toMutableList()
        if (row1.size >= MAX_KEYS_PER_ROW) return false
        val clampedIdx = insertRow1Index.coerceIn(0, row1.size)
        val newKey = VisualBottomKey(
            role = BottomKeyRole.OTHER,
            functionalRow = 1,
            width = 1.0f,
            defaultWidth = 1.0f,
            widthEdited = false,
            supportsContexts = false,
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
        row1.add(clampedIdx, newKey)
        commitModeRow1(mode, row1, selectedBottomId = newKey.id)
        return true
    }

    fun setActiveFunctionalMode(mode: FunctionalRowMode) {
        if (state.activeFunctionalMode == mode) return
        val selected = state.selectedBottomKey()
        val keepSelection = selected != null && selected.functionalRow == 0
        state = state.copy(
            activeFunctionalMode = mode,
            selectedBottomKeyId = if (keepSelection) state.selectedBottomKeyId else null,
        )
    }

    fun selectKey(keyId: String) {
        if (state.findKeyPosition(keyId) != null) {
            state = state.copy(selectedKeyId = keyId, selectedBottomKeyId = null)
        }
    }

    fun selectBottomKey(bottomKeyId: String) {
        val exists = state.bottomKeys.any { it.id == bottomKeyId } ||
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
        if (selected.functionalRow != 1) return false
        val mode = state.activeFunctionalMode
        val row1 = state.row1FunctionalKeys(mode).toMutableList()
        if (row1.size <= 1) return false
        val idx = row1.indexOfFirst { it.id == selected.id }
        if (idx < 0) return false
        row1.removeAt(idx)
        val nextId = row1.getOrNull(idx.coerceAtMost(row1.lastIndex))?.id
        commitModeRow1(mode, row1, selectedBottomId = nextId)
        return true
    }

    fun moveSelectedBottomKey(dx: Int): Boolean {
        if (dx == 0) return false
        val selected = state.selectedBottomKey() ?: return false
        if (selected.functionalRow != 1) return false
        val mode = state.activeFunctionalMode
        val row1 = state.row1FunctionalKeys(mode)
        val idx = row1.indexOfFirst { it.id == selected.id }
        if (idx < 0) return false
        val target = (idx + dx).coerceIn(0, row1.lastIndex)
        if (target == idx) return false
        return moveBottomKeyTo(selected.id, target)
    }

    fun moveBottomKeyTo(sourceBottomKeyId: String, targetRow1Index: Int): Boolean {
        val mode = state.activeFunctionalMode
        val row1 = state.row1FunctionalKeys(mode).toMutableList()
        val srcIdx = row1.indexOfFirst { it.id == sourceBottomKeyId }
        if (srcIdx < 0) return false
        val clampedTarget = targetRow1Index.coerceIn(0, row1.lastIndex)
        if (clampedTarget == srcIdx) return false
        val moved = row1.removeAt(srcIdx)
        row1.add(clampedTarget, moved)
        commitModeRow1(mode, row1, selectedBottomId = moved.id)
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
        val clamped = ((relativeWidth.coerceIn(
            VisualLayoutSerializer.MIN_RELATIVE_WIDTH,
            VisualLayoutSerializer.MAX_RELATIVE_WIDTH
        )) * 10f).roundToInt() / 10f
        mutateSelectedBottomKey { key ->
            if (key.width == clamped) key
            else key.copy(width = clamped, widthEdited = clamped != key.defaultWidth)
        }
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

    private fun commitModeRow1(
        mode: FunctionalRowMode,
        newRow1: List<VisualBottomKey>,
        selectedBottomId: String? = state.selectedBottomKeyId,
    ) {
        val row0 = state.row0FunctionalKeys()
        val updatedByMode = state.effectiveBottomKeysByMode() + (mode to newRow1)
        val newBottomKeys = if (mode == FunctionalRowMode.ALPHABET) row0 + newRow1 else state.bottomKeys
        commit(
            state.copy(
                bottomKeys = newBottomKeys,
                bottomKeysByMode = updatedByMode,
                selectedKeyId = null,
                selectedBottomKeyId = selectedBottomId,
            )
        )
    }

    private fun mutateSelectedBottomKey(transform: (VisualBottomKey) -> VisualBottomKey) {
        val targetId = state.selectedBottomKeyId ?: return
        // Check Row 0 first (shared Shift / Delete side keys)
        val row0Idx = state.bottomKeys.indexOfFirst { it.id == targetId && it.functionalRow == 0 }
        if (row0Idx >= 0) {
            val oldKey = state.bottomKeys[row0Idx]
            val newKey = transform(oldKey)
            if (newKey == oldKey) return
            val newList = state.bottomKeys.toMutableList()
            newList[row0Idx] = newKey
            commit(state.copy(bottomKeys = newList))
            return
        }
        // Check active mode's Row 1 (or fallback search across all modes)
        val mode = state.activeFunctionalMode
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
                VisualPopupSource.LANGUAGE -> p.copy(
                    languagePopups = p.languagePopups + item,
                    isExplicit = true,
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
                VisualPopupSource.LANGUAGE -> p.copy(
                    languagePopups = p.languagePopups.filterNot { it.id == itemId },
                    mainHintItemId = if (p.mainHintItemId == itemId) null else p.mainHintItemId,
                    isExplicit = true,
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
                VisualPopupSource.LANGUAGE -> p.copy(languagePopups = moveInList(p.languagePopups), isExplicit = true)
                else -> p
            }
            key.copy(popups = updated)
        }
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

    fun setSelectedKeyWidth(relativeWidth: Float) {
        val clamped = ((relativeWidth.coerceIn(
            VisualLayoutSerializer.MIN_RELATIVE_WIDTH,
            VisualLayoutSerializer.MAX_RELATIVE_WIDTH
        )) * 10f).roundToInt() / 10f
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
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null))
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
        commit(state.copy(rows = newRows, selectedKeyId = nextSelectedId, selectedBottomKeyId = null))
        return true
    }

    fun addRow(insertAtTop: Boolean = false): Boolean {
        if (state.rows.size >= MAX_ROWS) return false
        val newKey = VisualKey(label = "★", keyType = VisualKeyType.CHARACTER)
        val newRow = VisualKeyRow(keys = listOf(newKey))
        val newRows = state.rows.toMutableList()
        if (insertAtTop) newRows.add(0, newRow) else newRows.add(newRow)
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null))
        return true
    }

    fun deleteSelectedRow(): Boolean {
        if (state.rows.size <= 1) return false
        val (rIdx, _) = state.findKeyPosition(state.selectedKeyId) ?: (state.rows.lastIndex to 0)
        val newRows = state.rows.toMutableList()
        newRows.removeAt(rIdx)
        val fallbackRow = newRows.getOrNull(rIdx.coerceAtMost(newRows.lastIndex))
        commit(state.copy(rows = newRows, selectedKeyId = fallbackRow?.keys?.firstOrNull()?.id, selectedBottomKeyId = null))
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
            commit(state.copy(rows = newRows, selectedKeyId = moved.id, selectedBottomKeyId = null))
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
            commit(state.copy(rows = newRows, selectedKeyId = moved.id, selectedBottomKeyId = null))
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
        commit(state.copy(rows = newRows, selectedKeyId = newKey.id, selectedBottomKeyId = null))
    }

    private fun commit(next: VisualLayoutState) {
        undoStack.addLast(state)
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        state = next
    }
}
