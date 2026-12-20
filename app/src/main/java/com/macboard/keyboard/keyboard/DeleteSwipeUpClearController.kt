// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import kotlin.math.abs

/**
 * In-place icon states rendered directly on the Delete key (`KeyCode.DELETE`).
 */
enum class DeleteKeyIconMode {
    NORMAL,
    BROOM,
    SWEEP,
}

/**
 * Pure state machine for the Swipe-Up-on-Delete-to-Clear gesture using immediate top-edge
 * boundary detection (`y < deleteKeyTopY`) and in-place Delete key icon morphing.
 *
 * Separates vertical upward swipes cleanly from horizontal Delete swipe (letters/words),
 * supports sliding back down inside the Delete key (`y >= deleteKeyTopY`) to disarm/abort
 * without deleting any text, and ensures releasing while armed commits clear-all.
 */
class DeleteSwipeUpClearController {

    enum class State {
        IDLE,
        ARMED,
        DISARMED,
    }

    enum class MoveResult {
        NONE,
        ARMED_NOW,
        STAY_ARMED,
        DISARMED_NOW,
        STAY_DISARMED,
    }

    enum class UpResult {
        NOT_ENGAGED,
        COMMIT_CLEAR,
        CANCEL_NO_OP,
    }

    var state: State = State.IDLE
        private set

    fun isEngaged(): Boolean = state != State.IDLE

    fun reset() {
        state = State.IDLE
    }

    /**
     * Evaluates pointer coordinates `(x, y)` against the down point `(startX, startY)` and the
     * Delete key's top boundary `deleteKeyTopY`.
     */
    fun onMove(
        x: Int,
        y: Int,
        startX: Int,
        startY: Int,
        deleteKeyTopY: Int,
        settingEnabled: Boolean,
        horizontalDeleteSwipeActive: Boolean,
    ): MoveResult {
        if (!settingEnabled || horizontalDeleteSwipeActive) {
            if (state != State.IDLE) {
                state = State.IDLE
                return MoveResult.DISARMED_NOW
            }
            return MoveResult.NONE
        }

        val dx = x - startX
        val dy = y - startY

        return when (state) {
            State.IDLE -> {
                if (y < deleteKeyTopY && abs(dy) > abs(dx)) {
                    state = State.ARMED
                    MoveResult.ARMED_NOW
                } else {
                    MoveResult.NONE
                }
            }
            State.ARMED -> {
                if (y >= deleteKeyTopY) {
                    state = State.DISARMED
                    MoveResult.DISARMED_NOW
                } else {
                    MoveResult.STAY_ARMED
                }
            }
            State.DISARMED -> {
                if (y < deleteKeyTopY && abs(dy) > abs(dx)) {
                    state = State.ARMED
                    MoveResult.ARMED_NOW
                } else {
                    MoveResult.STAY_DISARMED
                }
            }
        }
    }

    fun onUp(): UpResult = when (state) {
        State.IDLE -> UpResult.NOT_ENGAGED
        State.ARMED -> {
            state = State.IDLE
            UpResult.COMMIT_CLEAR
        }
        State.DISARMED -> {
            state = State.IDLE
            UpResult.CANCEL_NO_OP
        }
    }

    companion object {
        @JvmStatic
        fun isHorizontalSweepActive(
            horizontalDeleteSwipeActive: Boolean,
            lastStepDirection: Int,
            pointerX: Int,
            deleteKeyLeftX: Int,
            downX: Int,
            hasActiveDeleteSelection: Boolean,
        ): Boolean {
            if (!horizontalDeleteSwipeActive) return false
            if (lastStepDirection < 0) return true
            if (pointerX < deleteKeyLeftX) return true
            if (pointerX >= downX) return false
            return hasActiveDeleteSelection
        }

        @JvmStatic
        fun resolveDeleteIconMode(
            clearState: State,
            horizontalDeleteSwipeActive: Boolean,
            hasActiveDeleteSelection: Boolean,
        ): DeleteKeyIconMode = when {
            clearState == State.ARMED -> DeleteKeyIconMode.BROOM
            horizontalDeleteSwipeActive && hasActiveDeleteSelection -> DeleteKeyIconMode.SWEEP
            else -> DeleteKeyIconMode.NORMAL
        }
    }
}
