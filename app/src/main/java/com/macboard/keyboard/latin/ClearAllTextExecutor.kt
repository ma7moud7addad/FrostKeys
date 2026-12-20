// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin

/**
 * Reliable, O(1)-IPC clear-all-text engine that works for arbitrarily long text
 * (including 1,000,000+ characters without TransactionTooLargeException).
 */
object ClearAllTextExecutor {

    interface Target {
        fun beginBatchEdit()
        fun endBatchEdit()
        fun finishComposingText()
        fun performSelectAll(): Boolean
        fun commitEmptyText(): Boolean
        fun hasRemainingText(): Boolean
        fun deleteAllSurroundingText(): Boolean
        fun setSelectionAll(): Boolean
    }

    @JvmStatic
    fun clearAll(target: Target): Boolean {
        target.beginBatchEdit()
        return try {
            target.finishComposingText()
            // Primary O(1) IPC: selectAll + replace selection with empty text
            target.performSelectAll()
            target.commitEmptyText()

            // Fallback for custom editors / WebViews that ignore performContextMenuAction(selectAll)
            if (target.hasRemainingText()) {
                target.deleteAllSurroundingText()
                if (target.hasRemainingText()) {
                    target.setSelectionAll()
                    target.commitEmptyText()
                }
            }
            !target.hasRemainingText()
        } finally {
            target.endBatchEdit()
        }
    }
}
