// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import kotlin.math.roundToInt

/**
 * Pure-Kotlin state controller for the Visual Layout Studio with full Undo/Redo history,
 * key editing, width adjustment, row/key add & delete guards, and horizontal/vertical repositioning.
 */
class VisualLayoutStudioController(
    private val initialState: VisualLayoutState,
) {
    companion object {
        const val MAX_ROWS = 8
        const val MAX_KEYS_PER_ROW = 20
        const val MAX_LABEL_LENGTH = 20
        private const val MAX_HISTORY = 100
    }

    var state: VisualLayoutState = initialState
        private set

    private val undoStack = ArrayDeque<VisualLayoutState>()
    private val redoStack = ArrayDeque<VisualLayoutState>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val isDirty: Boolean get() = state.rows != initialState.rows

    fun selectKey(keyId: String) {
        if (state.findKeyPosition(keyId) != null) {
            state = state.copy(selectedKeyId = keyId)
        }
    }

    fun assignCharacter(char: String) {
        val trimmed = char.take(MAX_LABEL_LENGTH)
        if (trimmed.isEmpty()) return
        mutateSelectedKey { key ->
            key.copy(
                label = trimmed,
                outputText = null,
                keyCode = null,
                keyType = VisualKeyType.CHARACTER,
                preservedRawNode = null,
                contentEdited = true,
            )
        }
    }

    fun assignPhrase(text: String) {
        val cleaned = text.trim().take(MAX_LABEL_LENGTH)
        if (cleaned.isEmpty()) return
        val type = if (cleaned.codePointCount(0, cleaned.length) == 1) {
            VisualKeyType.CHARACTER
        } else {
            VisualKeyType.PHRASE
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

    fun assignEmoji(emoji: String) {
        if (emoji.isBlank()) return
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

    fun assignTool(preset: ToolKeyPreset) {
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
        commit(VisualLayoutState(rows = newRows, selectedKeyId = newKey.id))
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
        commit(VisualLayoutState(rows = newRows, selectedKeyId = nextSelectedId))
        return true
    }

    fun addRow(insertAtTop: Boolean = false): Boolean {
        if (state.rows.size >= MAX_ROWS) return false
        val newKey = VisualKey(label = "★", keyType = VisualKeyType.CHARACTER)
        val newRow = VisualKeyRow(keys = listOf(newKey))
        val newRows = state.rows.toMutableList()
        if (insertAtTop) newRows.add(0, newRow) else newRows.add(newRow)
        commit(VisualLayoutState(rows = newRows, selectedKeyId = newKey.id))
        return true
    }

    fun deleteSelectedRow(): Boolean {
        if (state.rows.size <= 1) return false
        val (rIdx, _) = state.findKeyPosition(state.selectedKeyId) ?: (state.rows.lastIndex to 0)
        val newRows = state.rows.toMutableList()
        newRows.removeAt(rIdx)
        val fallbackRow = newRows.getOrNull(rIdx.coerceAtMost(newRows.lastIndex))
        commit(VisualLayoutState(rows = newRows, selectedKeyId = fallbackRow?.keys?.firstOrNull()?.id))
        return true
    }

    /**
     * Precision movement: `dx` moves left (-1) or right (+1) within the row;
     * `dy` moves up (-1) or down (+1) into an adjacent row.
     */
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

    /**
     * Moves [sourceKeyId] horizontally within its row or vertically into [targetRowIndex] at
     * [targetKeyIndex]. Used by both drag-and-drop and precision arrow buttons.
     */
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
            commit(VisualLayoutState(rows = newRows, selectedKeyId = moved.id))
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
            commit(VisualLayoutState(rows = newRows, selectedKeyId = moved.id))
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

    /** Resets back to the original loaded layout (undoable via [undo]). */
    fun reset(): Boolean {
        if (state.rows == initialState.rows) return false
        commit(initialState)
        return true
    }

    private fun mutateSelectedKey(transform: (VisualKey) -> VisualKey) {
        val (rIdx, kIdx) = state.findKeyPosition(state.selectedKeyId) ?: return
        val row = state.rows[rIdx]
        val oldKey = row.keys[kIdx]
        val newKey = transform(oldKey)
        if (newKey == oldKey) return
        val newKeys = row.keys.toMutableList()
        newKeys[kIdx] = newKey
        val newRows = state.rows.toMutableList()
        newRows[rIdx] = row.copy(keys = newKeys)
        commit(VisualLayoutState(rows = newRows, selectedKeyId = newKey.id))
    }

    private fun commit(next: VisualLayoutState) {
        undoStack.addLast(state)
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        state = next
    }
}
