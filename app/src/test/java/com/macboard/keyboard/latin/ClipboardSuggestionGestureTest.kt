// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin

import com.macboard.keyboard.keyboard.BottomActionBarView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipboardSuggestionGestureTest {

    @Test
    fun leftRightAndUpSwipesPastThresholdDismissChip() {
        val threshold = 84f // 28dp at 3x density

        // Swipe left -> dismiss
        assertTrue(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = -85f, dy = 10f, thresholdPx = threshold))
        // Swipe right -> dismiss
        assertTrue(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 85f, dy = -12f, thresholdPx = threshold))
        // Swipe up -> dismiss
        assertTrue(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 15f, dy = -90f, thresholdPx = threshold))

        // Below threshold -> do not dismiss (allows tap/long-press)
        assertFalse(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 40f, dy = -10f, thresholdPx = threshold))
        assertFalse(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = -5f, dy = -60f, thresholdPx = threshold))
    }

    @Test
    fun downwardSwipeNeverDismissesChipSoHideKeyboardBySwipeWorks() {
        val threshold = 84f
        val slop = 24f

        // Straight downward swipe -> never dismisses chip, recognized as downward pass-through
        assertFalse(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 10f, dy = 180f, thresholdPx = threshold))
        assertTrue(ClipboardSuggestionGestureHelper.isDownwardSwipePastSlop(dx = 10f, dy = 40f, touchSlopPx = slop))

        // Mostly horizontal swipe with slight downward drift -> still dismisses as horizontal, not downward
        assertTrue(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 100f, dy = 30f, thresholdPx = threshold))
        assertFalse(ClipboardSuggestionGestureHelper.isDownwardSwipePastSlop(dx = 100f, dy = 30f, touchSlopPx = slop))
    }

    @Test
    fun bottomActionBarMatches40dpRowHeight() {
        assertEquals(40f, BottomActionBarView.BAR_HEIGHT_DP)
    }
}
