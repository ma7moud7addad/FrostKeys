// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin

import com.macboard.keyboard.keyboard.BottomActionBarView
import com.macboard.keyboard.latin.ClipboardSuggestionGestureHelper.DragAxis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipboardSuggestionGestureTest {

    @Test
    fun leftRightAndUpSwipesPastThresholdDismissChip() {
        val threshold = 84f // 28dp at 3x density

        assertTrue(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = -85f, dy = 10f, thresholdPx = threshold))
        assertTrue(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 85f, dy = -12f, thresholdPx = threshold))
        assertTrue(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 15f, dy = -90f, thresholdPx = threshold))

        assertFalse(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 40f, dy = -10f, thresholdPx = threshold))
        assertFalse(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = -5f, dy = -60f, thresholdPx = threshold))
    }

    @Test
    fun downwardSwipeNeverDismissesChipSoHideKeyboardBySwipeWorks() {
        val threshold = 84f
        val slop = 24f

        assertFalse(ClipboardSuggestionGestureHelper.shouldDismissOnSwipe(dx = 10f, dy = 180f, thresholdPx = threshold))
        assertTrue(ClipboardSuggestionGestureHelper.isDownwardSwipePastSlop(dx = 10f, dy = 40f, touchSlopPx = slop))
        assertEquals(DragAxis.DOWN_PASSTHROUGH, ClipboardSuggestionGestureHelper.classifyDragAxis(dx = 10f, dy = 40f, touchSlopPx = slop))

        // Downward drag produces zero translation/fade on the chip
        val visual = ClipboardSuggestionGestureHelper.computeDragVisualState(DragAxis.DOWN_PASSTHROUGH, dx = 10f, dy = 90f, dismissThresholdPx = threshold)
        assertEquals(0f, visual.translationX)
        assertEquals(0f, visual.translationY)
        assertEquals(1f, visual.alpha)
        assertEquals(1f, visual.scale)
        assertFalse(
            ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                axis = DragAxis.DOWN_PASSTHROUGH,
                dx = 10f,
                dy = 200f,
                velocityX = 0f,
                velocityY = 1500f,
                thresholdPx = threshold,
                minFlingVelocityPxPerSec = 900f
            )
        )
    }

    @Test
    fun interactiveDragTracksOneToOneWithAlphaAndScaleFade() {
        val threshold = 100f

        // Horizontal drag halfway -> translationX == dx, translationY == 0, alpha/scale interpolated
        val halfHoriz = ClipboardSuggestionGestureHelper.computeDragVisualState(
            axis = DragAxis.HORIZONTAL,
            dx = -50f,
            dy = 15f,
            dismissThresholdPx = threshold
        )
        assertEquals(-50f, halfHoriz.translationX)
        assertEquals(0f, halfHoriz.translationY)
        assertEquals(0.5f, halfHoriz.progress, 0.001f)
        assertEquals(0.675f, halfHoriz.alpha, 0.001f)
        assertEquals(0.98f, halfHoriz.scale, 0.001f)

        // Upward drag clamps positive dy to 0f and fades to min alpha/scale at full progress
        val fullUp = ClipboardSuggestionGestureHelper.computeDragVisualState(
            axis = DragAxis.UP,
            dx = 20f,
            dy = -140f,
            dismissThresholdPx = threshold
        )
        assertEquals(0f, fullUp.translationX)
        assertEquals(-140f, fullUp.translationY)
        assertEquals(1f, fullUp.progress, 0.001f)
        assertEquals(ClipboardSuggestionGestureHelper.MIN_DRAG_ALPHA, fullUp.alpha, 0.001f)
        assertEquals(ClipboardSuggestionGestureHelper.MIN_DRAG_SCALE, fullUp.scale, 0.001f)

        val reversedUp = ClipboardSuggestionGestureHelper.computeDragVisualState(
            axis = DragAxis.UP,
            dx = 0f,
            dy = 25f,
            dismissThresholdPx = threshold
        )
        assertEquals(0f, reversedUp.translationY)
        assertEquals(1f, reversedUp.alpha, 0.001f)
    }

    @Test
    fun releasePhysicsCommitsOnDistanceOrOutwardFlingAndSnapsBackOtherwise() {
        val threshold = 84f
        val minFling = 900f

        // Distance past threshold commits even at zero velocity
        assertTrue(
            ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                axis = DragAxis.HORIZONTAL, dx = -90f, dy = 0f, velocityX = 0f, velocityY = 0f,
                thresholdPx = threshold, minFlingVelocityPxPerSec = minFling
            )
        )
        // Fast outward fling commits even below distance threshold
        assertTrue(
            ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                axis = DragAxis.HORIZONTAL, dx = 35f, dy = 0f, velocityX = 1100f, velocityY = 0f,
                thresholdPx = threshold, minFlingVelocityPxPerSec = minFling
            )
        )
        // Fast fling BACK toward center does NOT commit (snaps back)
        assertFalse(
            ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                axis = DragAxis.HORIZONTAL, dx = 35f, dy = 0f, velocityX = -1100f, velocityY = 0f,
                thresholdPx = threshold, minFlingVelocityPxPerSec = minFling
            )
        )
        // Short slow drag snaps back
        assertFalse(
            ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                axis = DragAxis.HORIZONTAL, dx = 30f, dy = 0f, velocityX = 200f, velocityY = 0f,
                thresholdPx = threshold, minFlingVelocityPxPerSec = minFling
            )
        )
        // Upward fling commits, downward fling on UP axis snaps back
        assertTrue(
            ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                axis = DragAxis.UP, dx = 0f, dy = -30f, velocityX = 0f, velocityY = -1000f,
                thresholdPx = threshold, minFlingVelocityPxPerSec = minFling
            )
        )
        assertFalse(
            ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                axis = DragAxis.UP, dx = 0f, dy = -30f, velocityX = 0f, velocityY = 1000f,
                thresholdPx = threshold, minFlingVelocityPxPerSec = minFling
            )
        )
    }

    @Test
    fun exitTargetsAndSilentDismissContract() {
        val leftExit = ClipboardSuggestionGestureHelper.computeExitTarget(
            axis = DragAxis.HORIZONTAL, dx = -40f, velocityX = -500f, chipWidthPx = 300f, stripHeightPx = 120f
        )
        assertEquals(-210f, leftExit.translationX, 0.01f)
        assertEquals(0f, leftExit.translationY, 0.01f)

        val upExit = ClipboardSuggestionGestureHelper.computeExitTarget(
            axis = DragAxis.UP, dx = 0f, velocityX = 0f, chipWidthPx = 300f, stripHeightPx = 120f
        )
        assertEquals(0f, upExit.translationX, 0.01f)
        assertEquals(-120f, upExit.translationY, 0.01f)

        // Dismissal must remain completely silent (zero audio feedback)
        assertFalse(ClipboardSuggestionGestureHelper.DISMISS_PLAYS_AUDIO)
    }

    @Test
    fun bottomActionBarMatches40dpRowHeight() {
        assertEquals(40f, BottomActionBarView.BAR_HEIGHT_DP)
    }
}
