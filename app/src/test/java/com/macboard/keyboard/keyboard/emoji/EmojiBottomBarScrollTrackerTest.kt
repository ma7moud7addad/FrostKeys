// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.emoji

import com.macboard.keyboard.keyboard.emoji.EmojiBottomBarScrollTracker.Action
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmojiBottomBarScrollTrackerTest {

    private fun startDrag(tracker: EmojiBottomBarScrollTracker) {
        assertEquals(
            Action.NONE,
            tracker.onScrollStateChanged(isDragging = true, isSettling = false, isIdle = false, canScrollUp = true)
        )
    }

    private fun setIdle(tracker: EmojiBottomBarScrollTracker, canScrollUp: Boolean = true): Action =
        tracker.onScrollStateChanged(isDragging = false, isSettling = false, isIdle = true, canScrollUp = canScrollUp)

    @Test
    fun hidesOnDownwardUserScrollPastThresholdAndShowsOnUpwardScroll() {
        val tracker = EmojiBottomBarScrollTracker(thresholdPx = 40f)
        startDrag(tracker)

        // Below threshold -> does not hide.
        assertEquals(Action.NONE, tracker.onScrolled(dy = 20, canScrollUp = true))
        assertEquals(Action.NONE, tracker.onScrolled(dy = 19, canScrollUp = true))
        assertFalse(tracker.isHidden)

        // Crosses threshold -> hides once.
        assertEquals(Action.HIDE, tracker.onScrolled(dy = 5, canScrollUp = true))
        assertTrue(tracker.isHidden)
        assertEquals(Action.NONE, tracker.onScrolled(dy = 50, canScrollUp = true))

        // Upward drag below threshold -> stays hidden.
        assertEquals(Action.NONE, tracker.onScrolled(dy = -25, canScrollUp = true))
        assertTrue(tracker.isHidden)

        // Crosses upward threshold -> shows once.
        assertEquals(Action.SHOW, tracker.onScrolled(dy = -20, canScrollUp = true))
        assertFalse(tracker.isHidden)
        assertEquals(Action.NONE, tracker.onScrolled(dy = -50, canScrollUp = true))
    }

    @Test
    fun directionReversalAndIdleResetHysteresisAccumulator() {
        val tracker = EmojiBottomBarScrollTracker(thresholdPx = 40f)
        startDrag(tracker)

        // Jitter down then up then down: never accumulates to 40.
        assertEquals(Action.NONE, tracker.onScrolled(dy = 30, canScrollUp = true))
        assertEquals(Action.NONE, tracker.onScrolled(dy = -10, canScrollUp = true))
        assertEquals(Action.NONE, tracker.onScrolled(dy = 30, canScrollUp = true))
        assertFalse(tracker.isHidden)

        // Idle resets accumulator.
        assertEquals(Action.NONE, setIdle(tracker))
        startDrag(tracker)
        assertEquals(Action.NONE, tracker.onScrolled(dy = 30, canScrollUp = true))
        assertFalse(tracker.isHidden)

        // Continuing past threshold hides.
        assertEquals(Action.HIDE, tracker.onScrolled(dy = 15, canScrollUp = true))
        assertTrue(tracker.isHidden)
    }

    @Test
    fun ignoresProgrammaticScrollsAndSupportsUserFling() {
        val tracker = EmojiBottomBarScrollTracker(thresholdPx = 40f)

        // Scroll without prior drag (programmatic settling or idle) is ignored.
        tracker.onScrollStateChanged(isDragging = false, isSettling = true, isIdle = false, canScrollUp = true)
        assertEquals(Action.NONE, tracker.onScrolled(dy = 100, canScrollUp = true))
        assertFalse(tracker.isHidden)

        // Explicit programmatic scroll started during drag is ignored until next drag/idle.
        startDrag(tracker)
        tracker.onProgrammaticScrollStarted()
        assertEquals(Action.NONE, tracker.onScrolled(dy = 100, canScrollUp = true))
        assertFalse(tracker.isHidden)

        // User drag followed by settling (fling) continues tracking.
        startDrag(tracker)
        assertEquals(Action.NONE, tracker.onScrolled(dy = 15, canScrollUp = true))
        tracker.onScrollStateChanged(isDragging = false, isSettling = true, isIdle = false, canScrollUp = true)
        assertEquals(Action.HIDE, tracker.onScrolled(dy = 30, canScrollUp = true))
        assertTrue(tracker.isHidden)
    }

    @Test
    fun showsImmediatelyWhenReachingTopOfList() {
        val tracker = EmojiBottomBarScrollTracker(thresholdPx = 40f)
        startDrag(tracker)
        assertEquals(Action.HIDE, tracker.onScrolled(dy = 60, canScrollUp = true))
        assertTrue(tracker.isHidden)

        // Even a tiny upward scroll reaching the top (!canScrollUp) shows the bar.
        assertEquals(Action.SHOW, tracker.onScrolled(dy = -2, canScrollUp = false))
        assertFalse(tracker.isHidden)

        // Also if idle is reached at the top while hidden.
        assertEquals(Action.HIDE, tracker.onScrolled(dy = 60, canScrollUp = true))
        assertEquals(Action.SHOW, setIdle(tracker, canScrollUp = false))
        assertFalse(tracker.isHidden)
    }

    @Test
    fun opaqueBackgroundColorForcesFullAlphaForBottomBarOcclusion() {
        assertEquals(0xFF000000.toInt(), EmojiBottomBarScrollTracker.opaqueBackgroundColor(0x00000000))
        assertEquals(0xFF191C1E.toInt(), EmojiBottomBarScrollTracker.opaqueBackgroundColor(0x80191C1E.toInt()))
        assertEquals(0xFF263238.toInt(), EmojiBottomBarScrollTracker.opaqueBackgroundColor(0xFF263238.toInt()))
        assertEquals(0xFFECEFF1.toInt(), EmojiBottomBarScrollTracker.opaqueBackgroundColor(0x00ECEFF1))
    }

    @Test
    fun resetRestoresVisibleStateForEmptyOrReopenedPanel() {
        val tracker = EmojiBottomBarScrollTracker(thresholdPx = 40f)
        startDrag(tracker)
        assertEquals(Action.HIDE, tracker.onScrolled(dy = 60, canScrollUp = true))
        assertTrue(tracker.isHidden)

        tracker.reset()
        assertFalse(tracker.isHidden)
        // After reset without a new drag, stale scrolled callbacks do not immediately re-hide.
        assertEquals(Action.NONE, tracker.onScrolled(dy = 60, canScrollUp = true))
        assertFalse(tracker.isHidden)
    }
}
