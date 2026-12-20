// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import com.macboard.keyboard.latin.ClearAllTextExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteSwipeUpClearTest {

    @Test
    fun settingOff_neverArmsOrClears() {
        val controller = DeleteSwipeUpClearController(armThresholdPx = 84f, cancelThresholdPx = 42f)

        val move = controller.onMove(
            dx = 0f,
            dy = -140f,
            settingEnabled = false,
            horizontalDeleteSwipeActive = false,
        )
        assertEquals(DeleteSwipeUpClearController.MoveResult.NONE, move)
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)
        assertEquals(DeleteSwipeUpClearController.UpResult.NOT_ENGAGED, controller.onUp())
    }

    @Test
    fun horizontalSwipe_neverTriggersClear() {
        val controller = DeleteSwipeUpClearController(armThresholdPx = 84f, cancelThresholdPx = 42f)

        // Horizontal drag left (|dx| >= |dy|)
        val moveHorizontal = controller.onMove(
            dx = -120f,
            dy = -90f,
            settingEnabled = true,
            horizontalDeleteSwipeActive = false,
        )
        assertEquals(DeleteSwipeUpClearController.MoveResult.NONE, moveHorizontal)
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)

        // Even a vertical move after horizontal Delete swipe is already active must not arm
        val moveAfterHorizontal = controller.onMove(
            dx = 0f,
            dy = -150f,
            settingEnabled = true,
            horizontalDeleteSwipeActive = true,
        )
        assertEquals(DeleteSwipeUpClearController.MoveResult.NONE, moveAfterHorizontal)
        assertEquals(DeleteSwipeUpClearController.UpResult.NOT_ENGAGED, controller.onUp())
    }

    @Test
    fun upwardSwipePastThreshold_armsAndCommitsOnRelease() {
        val controller = DeleteSwipeUpClearController(armThresholdPx = 84f, cancelThresholdPx = 42f)

        // Small upward move below threshold -> still IDLE
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.NONE,
            controller.onMove(dx = 4f, dy = -40f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)

        // Past arm threshold with vertical dominance -> ARMED_NOW
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.ARMED_NOW,
            controller.onMove(dx = 10f, dy = -90f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )
        assertEquals(DeleteSwipeUpClearController.State.ARMED, controller.state)

        // Further upward move -> STAY_ARMED
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.STAY_ARMED,
            controller.onMove(dx = 12f, dy = -130f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )

        // Release while armed -> COMMIT_CLEAR and reset to IDLE
        assertEquals(DeleteSwipeUpClearController.UpResult.COMMIT_CLEAR, controller.onUp())
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)
    }

    @Test
    fun slideBackDown_disarmsAndCancelsWithoutStrayDelete() {
        val controller = DeleteSwipeUpClearController(armThresholdPx = 84f, cancelThresholdPx = 42f)

        assertEquals(
            DeleteSwipeUpClearController.MoveResult.ARMED_NOW,
            controller.onMove(dx = 0f, dy = -100f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )
        // Slide back down toward Delete key (dy > -42) -> DISARMED_NOW
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.DISARMED_NOW,
            controller.onMove(dx = 0f, dy = -20f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )
        assertEquals(DeleteSwipeUpClearController.State.DISARMED, controller.state)

        // Release while disarmed -> CANCEL_NO_OP (no clear, no stray delete)
        assertEquals(DeleteSwipeUpClearController.UpResult.CANCEL_NO_OP, controller.onUp())
        assertEquals(DeleteSwipeUpClearController.State.IDLE, controller.state)
    }

    @Test
    fun slideDownThenBackUp_rearmsAndCommits() {
        val controller = DeleteSwipeUpClearController(armThresholdPx = 84f, cancelThresholdPx = 42f)

        assertEquals(
            DeleteSwipeUpClearController.MoveResult.ARMED_NOW,
            controller.onMove(dx = 0f, dy = -100f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.DISARMED_NOW,
            controller.onMove(dx = 0f, dy = -10f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )
        assertEquals(
            DeleteSwipeUpClearController.MoveResult.ARMED_NOW,
            controller.onMove(dx = 0f, dy = -100f, settingEnabled = true, horizontalDeleteSwipeActive = false),
        )
        assertEquals(DeleteSwipeUpClearController.UpResult.COMMIT_CLEAR, controller.onUp())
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
