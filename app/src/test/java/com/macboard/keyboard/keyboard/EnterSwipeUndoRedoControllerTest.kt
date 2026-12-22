// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import com.macboard.keyboard.keyboard.EnterSwipeUndoRedoController.MoveResult
import com.macboard.keyboard.keyboard.EnterSwipeUndoRedoController.State
import com.macboard.keyboard.keyboard.EnterSwipeUndoRedoController.UpResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EnterSwipeUndoRedoControllerTest {

    // Enter key bounds: [900, 450) .. [1080, 600), down at center (990, 525)
    private val left = 900
    private val top = 450
    private val right = 1080
    private val bottom = 600
    private val startX = 990
    private val startY = 525

    @Test fun bothSettingsOffNeverArmsUndoOrRedo() {
        val c = EnterSwipeUndoRedoController()
        assertEquals(MoveResult.NONE, c.onMove(850, 525, startX, startY, left, top, right, bottom, undoEnabled = false, redoEnabled = false))
        assertEquals(MoveResult.NONE, c.onMove(990, 400, startX, startY, left, top, right, bottom, undoEnabled = false, redoEnabled = false))
        assertEquals(State.IDLE, c.state)
        assertEquals(EnterKeyIconMode.NORMAL, c.iconMode())
        assertFalse(c.isEngaged())
        assertEquals(UpResult.NOT_ENGAGED, c.onUp())
    }

    @Test fun onlyUndoEnabledGatesRedoIndependently() {
        val c = EnterSwipeUndoRedoController()
        // Swipe up -> ignored when redoEnabled = false
        assertEquals(MoveResult.NONE, c.onMove(990, 400, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = false))
        assertEquals(State.IDLE, c.state)

        // Swipe left -> arms Undo
        assertEquals(MoveResult.ARMED_UNDO_NOW, c.onMove(880, 525, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = false))
        assertEquals(EnterKeyIconMode.UNDO, c.iconMode())
        assertEquals(UpResult.COMMIT_UNDO, c.onUp())
    }

    @Test fun onlyRedoEnabledGatesUndoIndependently() {
        val c = EnterSwipeUndoRedoController()
        // Swipe left -> ignored when undoEnabled = false
        assertEquals(MoveResult.NONE, c.onMove(880, 525, startX, startY, left, top, right, bottom, undoEnabled = false, redoEnabled = true))
        assertEquals(State.IDLE, c.state)

        // Swipe up -> arms Redo
        assertEquals(MoveResult.ARMED_REDO_NOW, c.onMove(990, 430, startX, startY, left, top, right, bottom, undoEnabled = false, redoEnabled = true))
        assertEquals(EnterKeyIconMode.REDO, c.iconMode())
        assertEquals(UpResult.COMMIT_REDO, c.onUp())
    }

    @Test fun horizontalExitArmsUndoAndSlideBackCancelsWithoutEnter() {
        val c = EnterSwipeUndoRedoController()
        // Still inside Enter key -> not engaged
        assertEquals(MoveResult.NONE, c.onMove(920, 525, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertFalse(c.isEngaged())

        // Cross left edge -> arms UNDO
        assertEquals(MoveResult.ARMED_UNDO_NOW, c.onMove(899, 520, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(State.ARMED_UNDO, c.state)
        assertEquals(EnterKeyIconMode.UNDO, c.iconMode())
        assertTrue(c.isEngaged())

        // Slide back inside Enter key -> disarms to NORMAL
        assertEquals(MoveResult.DISARMED_NOW, c.onMove(950, 525, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(State.DISARMED, c.state)
        assertEquals(EnterKeyIconMode.NORMAL, c.iconMode())
        assertTrue(c.isEngaged())

        // Release while disarmed -> aborts cleanly (NO Undo, NO Enter)
        assertEquals(UpResult.CANCEL_NO_OP, c.onUp())
        assertEquals(State.IDLE, c.state)
    }

    @Test fun horizontalRightEdgeExitSupportsRtlAndCommitsUndo() {
        val c = EnterSwipeUndoRedoController()
        // Cross right edge (e.g., RTL Enter key on left side) -> arms UNDO
        assertEquals(MoveResult.ARMED_UNDO_NOW, c.onMove(1085, 525, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(EnterKeyIconMode.UNDO, c.iconMode())
        assertEquals(UpResult.COMMIT_UNDO, c.onUp())
        assertEquals(State.IDLE, c.state)
    }

    @Test fun verticalTopExitArmsRedoAndSlideBackCancelsWithoutEnter() {
        val c = EnterSwipeUndoRedoController()
        // Cross top edge -> arms REDO
        assertEquals(MoveResult.ARMED_REDO_NOW, c.onMove(985, 449, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(State.ARMED_REDO, c.state)
        assertEquals(EnterKeyIconMode.REDO, c.iconMode())

        // Slide back inside Enter -> disarms
        assertEquals(MoveResult.DISARMED_NOW, c.onMove(990, 500, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(EnterKeyIconMode.NORMAL, c.iconMode())

        // Release -> CANCEL_NO_OP
        assertEquals(UpResult.CANCEL_NO_OP, c.onUp())
    }

    @Test fun mutualExclusionHorizontalUndoCannotSwitchToRedo() {
        val c = EnterSwipeUndoRedoController()
        assertEquals(MoveResult.ARMED_UNDO_NOW, c.onMove(880, 520, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        // Move sharply upward while outside -> must STAY_ARMED as UNDO, never switch to REDO
        assertEquals(MoveResult.STAY_ARMED, c.onMove(880, 200, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(EnterKeyIconMode.UNDO, c.iconMode())

        // Slide back inside Enter -> disarms, then move straight up -> still locked to horizontal axis, must NOT arm REDO
        assertEquals(MoveResult.DISARMED_NOW, c.onMove(990, 525, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(MoveResult.STAY_DISARMED, c.onMove(990, 350, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(EnterKeyIconMode.NORMAL, c.iconMode())
        assertEquals(UpResult.CANCEL_NO_OP, c.onUp())
    }

    @Test fun mutualExclusionVerticalRedoCannotSwitchToUndo() {
        val c = EnterSwipeUndoRedoController()
        assertEquals(MoveResult.ARMED_REDO_NOW, c.onMove(990, 440, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        // Move sharply sideways while outside -> must STAY_ARMED as REDO, never switch to UNDO
        assertEquals(MoveResult.STAY_ARMED, c.onMove(600, 440, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(EnterKeyIconMode.REDO, c.iconMode())

        // Slide back inside Enter -> disarms, then move left -> locked to vertical axis, must NOT arm UNDO
        assertEquals(MoveResult.DISARMED_NOW, c.onMove(990, 525, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(MoveResult.STAY_DISARMED, c.onMove(800, 525, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(EnterKeyIconMode.NORMAL, c.iconMode())

        // Moving back up re-arms REDO cleanly
        assertEquals(MoveResult.ARMED_REDO_NOW, c.onMove(990, 420, startX, startY, left, top, right, bottom, undoEnabled = true, redoEnabled = true))
        assertEquals(EnterKeyIconMode.REDO, c.iconMode())
        assertEquals(UpResult.COMMIT_REDO, c.onUp())
    }
}
