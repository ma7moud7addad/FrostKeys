// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import kotlin.math.abs

/**
 * Pure state machine for the Swipe-Up-on-Delete-to-Clear gesture.
 *
 * Separates vertical upward swipes cleanly from horizontal Delete swipe (letters/words),
 * supports sliding back down toward Delete to disarm/abort without deleting any text,
 * and ensures releasing while armed commits clear-all.
 */
class DeleteSwipeUpClearController(
    private val armThresholdPx: Float,
    private val cancelThresholdPx: Float,
    private val verticalDominanceRatio: Float = DEFAULT_VERTICAL_DOMINANCE_RATIO,
) {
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
     * Evaluates a pointer movement delta `(dx, dy)` relative to the `ACTION_DOWN` point on the
     * Delete key (negative `dy` is upward).
     */
    fun onMove(
        dx: Float,
        dy: Float,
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

        return when (state) {
            State.IDLE -> {
                if (dy <= -armThresholdPx && abs(dy) > abs(dx) * verticalDominanceRatio) {
                    state = State.ARMED
                    MoveResult.ARMED_NOW
                } else {
                    MoveResult.NONE
                }
            }
            State.ARMED -> {
                if (dy > -cancelThresholdPx) {
                    state = State.DISARMED
                    MoveResult.DISARMED_NOW
                } else {
                    MoveResult.STAY_ARMED
                }
            }
            State.DISARMED -> {
                if (dy <= -armThresholdPx && abs(dy) > abs(dx) * verticalDominanceRatio) {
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
        const val ARM_THRESHOLD_DP = 28f
        const val CANCEL_THRESHOLD_DP = 14f
        const val DEFAULT_VERTICAL_DOMINANCE_RATIO = 1.4f
    }
}
