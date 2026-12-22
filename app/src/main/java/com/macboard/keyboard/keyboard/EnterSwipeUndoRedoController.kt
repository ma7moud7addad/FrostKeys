// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import kotlin.math.abs

/**
 * In-place icon states rendered directly on the Enter / Action key.
 */
enum class EnterKeyIconMode {
    NORMAL,
    UNDO,
    REDO,
}

/**
 * Pure state machine for Enter-key Swipe-Side (Undo) and Swipe-Up (Redo) gestures using immediate
 * Enter-key boundary detection and in-place icon morphing.
 *
 * - Horizontal exit (`x < enterKeyLeftX || x >= enterKeyRightX`) with `|dx| > |dy|` arms UNDO.
 * - Vertical upward exit (`y < enterKeyTopY`) with `|dy| > |dx|` arms REDO.
 * - Strictly mutually exclusive per gesture once engaged: horizontal Undo cannot switch to Redo
 *   on upward jitter, and vertical Redo cannot switch to Undo on sideways jitter.
 * - Sliding back inside Enter key bounds disarms and reverts the icon; releasing while disarmed
 *   aborts cleanly without firing Undo, Redo, or Enter.
 */
class EnterSwipeUndoRedoController {

    enum class State {
        IDLE,
        ARMED_UNDO,
        ARMED_REDO,
        DISARMED,
    }

    enum class LockedAxis {
        NONE,
        HORIZONTAL_UNDO,
        VERTICAL_REDO,
    }

    enum class MoveResult {
        NONE,
        ARMED_UNDO_NOW,
        ARMED_REDO_NOW,
        STAY_ARMED,
        DISARMED_NOW,
        STAY_DISARMED,
    }

    enum class UpResult {
        NOT_ENGAGED,
        COMMIT_UNDO,
        COMMIT_REDO,
        CANCEL_NO_OP,
    }

    var state: State = State.IDLE
        private set

    var lockedAxis: LockedAxis = LockedAxis.NONE
        private set

    fun isEngaged(): Boolean = state != State.IDLE

    fun iconMode(): EnterKeyIconMode = when (state) {
        State.ARMED_UNDO -> EnterKeyIconMode.UNDO
        State.ARMED_REDO -> EnterKeyIconMode.REDO
        else -> EnterKeyIconMode.NORMAL
    }

    fun reset() {
        state = State.IDLE
        lockedAxis = LockedAxis.NONE
    }

    fun onMove(
        x: Int,
        y: Int,
        startX: Int,
        startY: Int,
        enterKeyLeftX: Int,
        enterKeyTopY: Int,
        enterKeyRightX: Int,
        enterKeyBottomY: Int,
        undoEnabled: Boolean,
        redoEnabled: Boolean,
    ): MoveResult {
        if (!undoEnabled && !redoEnabled) {
            if (state != State.IDLE) {
                reset()
                return MoveResult.DISARMED_NOW
            }
            return MoveResult.NONE
        }

        val dx = x - startX
        val dy = y - startY
        val isInsideEnterKey = x >= enterKeyLeftX && x < enterKeyRightX
            && y >= enterKeyTopY && y < enterKeyBottomY
        val crossedHorizontal = x < enterKeyLeftX || x >= enterKeyRightX
        val crossedTop = y < enterKeyTopY

        return when (state) {
            State.IDLE -> {
                if (undoEnabled && crossedHorizontal && abs(dx) > abs(dy)) {
                    lockedAxis = LockedAxis.HORIZONTAL_UNDO
                    state = State.ARMED_UNDO
                    MoveResult.ARMED_UNDO_NOW
                } else if (redoEnabled && crossedTop && abs(dy) > abs(dx)) {
                    lockedAxis = LockedAxis.VERTICAL_REDO
                    state = State.ARMED_REDO
                    MoveResult.ARMED_REDO_NOW
                } else {
                    MoveResult.NONE
                }
            }
            State.ARMED_UNDO -> {
                if (isInsideEnterKey) {
                    state = State.DISARMED
                    MoveResult.DISARMED_NOW
                } else {
                    MoveResult.STAY_ARMED
                }
            }
            State.ARMED_REDO -> {
                if (isInsideEnterKey) {
                    state = State.DISARMED
                    MoveResult.DISARMED_NOW
                } else {
                    MoveResult.STAY_ARMED
                }
            }
            State.DISARMED -> {
                when (lockedAxis) {
                    LockedAxis.HORIZONTAL_UNDO -> {
                        if (undoEnabled && crossedHorizontal) {
                            state = State.ARMED_UNDO
                            MoveResult.ARMED_UNDO_NOW
                        } else {
                            MoveResult.STAY_DISARMED
                        }
                    }
                    LockedAxis.VERTICAL_REDO -> {
                        if (redoEnabled && crossedTop) {
                            state = State.ARMED_REDO
                            MoveResult.ARMED_REDO_NOW
                        } else {
                            MoveResult.STAY_DISARMED
                        }
                    }
                    LockedAxis.NONE -> MoveResult.STAY_DISARMED
                }
            }
        }
    }

    fun onUp(): UpResult = when (state) {
        State.IDLE -> UpResult.NOT_ENGAGED
        State.ARMED_UNDO -> {
            reset()
            UpResult.COMMIT_UNDO
        }
        State.ARMED_REDO -> {
            reset()
            UpResult.COMMIT_REDO
        }
        State.DISARMED -> {
            reset()
            UpResult.CANCEL_NO_OP
        }
    }
}
