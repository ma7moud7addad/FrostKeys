// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import com.macboard.keyboard.latin.ClearAllTextExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteSwipeUpClearTest {

    private val deleteKeyTopY = 300
    private val startX = 950
    private val startY = 330

    @Test
    fun settingOff_neverArmsOrClears() {
        val controller = DeleteSwipeUpClearController()

        val move = controller.onMove(
            x = startX,
            y = deleteKeyTopY - 5,
            startX = startX,
            startY = startY,
            deleteKeyTopY = deleteKeyTopY,
            settingEnabled = false,
            horizontalDeleteSwipeActive = false,
        )
        assertEquals(DeleteSwipeUpClearController.MoveResult.NONE, move)
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)
        assertEquals(
            DeleteKeyIconMode.NORMAL,
            DeleteSwipeUpClearController.resolveDeleteIconMode(controller.state, false, false),
        )
        assertEquals(DeleteSwipeUpClearController.UpResult.NOT_ENGAGED, controller.onUp())
    }

    @Test
    fun crossingJustAboveDeleteTopEdge_immediatelyArmsBroomAndCommitsOnRelease() {
        val controller = DeleteSwipeUpClearController()

        // Still inside Delete key (y >= deleteKeyTopY) -> IDLE / NORMAL
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.NONE,
            controller.onMove(startX, deleteKeyTopY, startX, startY, deleteKeyTopY, true, false),
        )
        assertEquals(
            DeleteKeyIconMode.NORMAL,
            DeleteSwipeUpClearController.resolveDeleteIconMode(controller.state, false, false),
        )

        // Crossing just 1px above deleteKeyTopY with vertical intent -> ARMED_NOW / BROOM
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.ARMED_NOW,
            controller.onMove(startX, deleteKeyTopY - 1, startX, startY, deleteKeyTopY, true, false),
        )
        assertEquals(
            DeleteKeyIconMode.BROOM,
            DeleteSwipeUpClearController.resolveDeleteIconMode(controller.state, false, false),
        )

        // Release while armed -> COMMIT_CLEAR and resets to IDLE / NORMAL
        assertEquals(DeleteSwipeUpClearController.UpResult.COMMIT_CLEAR, controller.onUp())
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)
        assertEquals(
            DeleteKeyIconMode.NORMAL,
            DeleteSwipeUpClearController.resolveDeleteIconMode(controller.state, false, false),
        )
    }

    @Test
    fun slidingBackIntoDeleteKey_disarmsRestoresNormalAndCancelsOnRelease() {
        val controller = DeleteSwipeUpClearController()

        assertEquals(
            DeleteSwipeUpClearController.MoveResult.ARMED_NOW,
            controller.onMove(startX, deleteKeyTopY - 2, startX, startY, deleteKeyTopY, true, false),
        )
        assertEquals(
            DeleteKeyIconMode.BROOM,
            DeleteSwipeUpClearController.resolveDeleteIconMode(controller.state, false, false),
        )

        // Slide back inside Delete key (y >= deleteKeyTopY) -> DISARMED_NOW / NORMAL
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.DISARMED_NOW,
            controller.onMove(startX, deleteKeyTopY, startX, startY, deleteKeyTopY, true, false),
        )
        assertEquals(
            DeleteKeyIconMode.NORMAL,
            DeleteSwipeUpClearController.resolveDeleteIconMode(controller.state, false, false),
        )

        // Release while disarmed -> CANCEL_NO_OP (no clear, no stray delete)
        assertEquals(DeleteSwipeUpClearController.UpResult.CANCEL_NO_OP, controller.onUp())
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)
    }

    @Test
    fun horizontalDeleteSwipe_switchesToSweepAndRevertsOnCancelOrRelease() {
        val controller = DeleteSwipeUpClearController()

        // Horizontal drag with slight upward drift (|dx| >= |dy|) -> must NOT arm Clear
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.NONE,
            controller.onMove(startX - 80, deleteKeyTopY - 10, startX, startY, deleteKeyTopY, true, false),
        )

        // Horizontal delete swipe active with selection -> SWEEP icon
        assertEquals(
            DeleteKeyIconMode.SWEEP,
            DeleteSwipeUpClearController.resolveDeleteIconMode(
                clearState = controller.state,
                horizontalDeleteSwipeActive = true,
                hasActiveDeleteSelection = true,
            ),
        )

        // Upward jitter while horizontal delete swipe is active -> must NOT arm Clear
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.NONE,
            controller.onMove(startX, deleteKeyTopY - 50, startX, startY, deleteKeyTopY, true, true),
        )

        // User slides back to Delete key so selection becomes empty -> reverts to NORMAL
        assertEquals(
            DeleteKeyIconMode.NORMAL,
            DeleteSwipeUpClearController.resolveDeleteIconMode(
                clearState = controller.state,
                horizontalDeleteSwipeActive = true,
                hasActiveDeleteSelection = false,
            ),
        )

        // Release -> reverts to NORMAL
        assertEquals(
            DeleteKeyIconMode.NORMAL,
            DeleteSwipeUpClearController.resolveDeleteIconMode(
                clearState = controller.state,
                horizontalDeleteSwipeActive = false,
                hasActiveDeleteSelection = false,
            ),
        )
    }

    @Test
    fun horizontalSweepActive_triggersImmediatelyOnLeftSwipeEvenIfSelectionAsync() {
        val deleteKeyLeftX = 900
        val downX = 950

        // First left step while finger still inside Delete and InputConnection selection not yet updated
        assertTrue(
            DeleteSwipeUpClearController.isHorizontalSweepActive(
                horizontalDeleteSwipeActive = true,
                lastStepDirection = -1,
                pointerX = 920,
                deleteKeyLeftX = deleteKeyLeftX,
                downX = downX,
                hasActiveDeleteSelection = false,
            )
        )

        // Finger dragged left of Delete key (even between step ticks) -> stays SWEEP
        assertTrue(
            DeleteSwipeUpClearController.isHorizontalSweepActive(
                horizontalDeleteSwipeActive = true,
                lastStepDirection = 0,
                pointerX = 820,
                deleteKeyLeftX = deleteKeyLeftX,
                downX = downX,
                hasActiveDeleteSelection = false,
            )
        )

        // Finger slid back right onto Delete key with empty selection -> reverts to NORMAL
        assertFalse(
            DeleteSwipeUpClearController.isHorizontalSweepActive(
                horizontalDeleteSwipeActive = true,
                lastStepDirection = 1,
                pointerX = 920,
                deleteKeyLeftX = deleteKeyLeftX,
                downX = downX,
                hasActiveDeleteSelection = false,
            )
        )

        // Finger slid all the way back to/past downX on Delete key -> reverts to NORMAL
        assertFalse(
            DeleteSwipeUpClearController.isHorizontalSweepActive(
                horizontalDeleteSwipeActive = true,
                lastStepDirection = 0,
                pointerX = 955,
                deleteKeyLeftX = deleteKeyLeftX,
                downX = downX,
                hasActiveDeleteSelection = true,
            )
        )
    }

    @Test
    fun clearAllTextExecutor_primarySelectAllAndCommitEmptyPath() {
        val calls = mutableListOf<String>()
        var remaining = true
        val target = object : ClearAllTextExecutor.Target {
            override fun beginBatchEdit() { calls += "beginBatchEdit" }
            override fun endBatchEdit() { calls += "endBatchEdit" }
            override fun finishComposingText() { calls += "finishComposingText" }
            override fun performSelectAll(): Boolean { calls += "selectAll"; return true }
            override fun commitEmptyText(): Boolean { calls += "commitEmpty"; remaining = false; return true }
            override fun hasRemainingText(): Boolean = remaining
            override fun deleteAllSurroundingText(): Boolean { calls += "deleteSurrounding"; return true }
            override fun setSelectionAll(): Boolean { calls += "setSelectionAll"; return true }
        }

        assertTrue(ClearAllTextExecutor.clearAll(target))
        assertEquals(
            listOf("beginBatchEdit", "finishComposingText", "selectAll", "commitEmpty", "endBatchEdit"),
            calls,
        )
    }

    @Test
    fun clearAllTextExecutor_fallsBackToDeleteSurroundingTextWhenSelectAllIgnored() {
        val calls = mutableListOf<String>()
        var remaining = true
        val target = object : ClearAllTextExecutor.Target {
            override fun beginBatchEdit() { calls += "beginBatchEdit" }
            override fun endBatchEdit() { calls += "endBatchEdit" }
            override fun finishComposingText() { calls += "finishComposingText" }
            override fun performSelectAll(): Boolean { calls += "selectAll"; return false }
            override fun commitEmptyText(): Boolean { calls += "commitEmpty"; return true }
            override fun hasRemainingText(): Boolean = remaining
            override fun deleteAllSurroundingText(): Boolean {
                calls += "deleteSurrounding"
                remaining = false
                return true
            }
            override fun setSelectionAll(): Boolean { calls += "setSelectionAll"; return true }
        }

        assertTrue(ClearAllTextExecutor.clearAll(target))
        assertEquals(
            listOf(
                "beginBatchEdit",
                "finishComposingText",
                "selectAll",
                "commitEmpty",
                "deleteSurrounding",
                "endBatchEdit",
            ),
            calls,
        )
        assertFalse(remaining)
    }
}
