// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.emoji

/**
 * Pure state machine deciding when the Emoji panel's bottom row bar should hide or show
 * in response to vertical scrolling. Kept free of Android framework calls for JVM testing.
 */
class EmojiBottomBarScrollTracker(
    private val thresholdPx: Float,
) {
    companion object {
        const val DEFAULT_SCROLL_THRESHOLD_DP = 14f
        const val DEFAULT_ANIM_DURATION_MS = 190L

        @JvmStatic
        fun opaqueBackgroundColor(color: Int): Int = color or 0xFF000000.toInt()
    }

    enum class Action {
        NONE,
        HIDE,
        SHOW,
    }

    var isHidden: Boolean = false
        private set

    private var accumulatedDy: Float = 0f
    private var isUserDraggingOrFlinging: Boolean = false
    private var ignoreNextScrollUntilIdle: Boolean = false

    fun onScrollStateChanged(
        isDragging: Boolean,
        isSettling: Boolean,
        isIdle: Boolean,
        canScrollUp: Boolean,
    ): Action {
        if (isDragging) {
            isUserDraggingOrFlinging = true
            ignoreNextScrollUntilIdle = false
            return Action.NONE
        }
        if (isSettling) {
            // Preserve isUserDraggingOrFlinging: true for user flings, false for programmatic scrolls.
            return Action.NONE
        }
        if (isIdle) {
            isUserDraggingOrFlinging = false
            ignoreNextScrollUntilIdle = false
            accumulatedDy = 0f
            if (!canScrollUp && isHidden) {
                isHidden = false
                return Action.SHOW
            }
        }
        return Action.NONE
    }

    fun onProgrammaticScrollStarted() {
        ignoreNextScrollUntilIdle = true
        isUserDraggingOrFlinging = false
        accumulatedDy = 0f
    }

    fun onScrolled(dy: Int, canScrollUp: Boolean): Action {
        if (!canScrollUp) {
            accumulatedDy = 0f
            if (isHidden) {
                isHidden = false
                return Action.SHOW
            }
            return Action.NONE
        }
        if (dy == 0 || ignoreNextScrollUntilIdle || !isUserDraggingOrFlinging) {
            return Action.NONE
        }
        if ((dy > 0 && accumulatedDy < 0f) || (dy < 0 && accumulatedDy > 0f)) {
            accumulatedDy = 0f
        }
        accumulatedDy += dy
        if (accumulatedDy >= thresholdPx && !isHidden) {
            isHidden = true
            accumulatedDy = 0f
            return Action.HIDE
        }
        if (accumulatedDy <= -thresholdPx && isHidden) {
            isHidden = false
            accumulatedDy = 0f
            return Action.SHOW
        }
        return Action.NONE
    }

    fun reset() {
        isHidden = false
        accumulatedDy = 0f
        isUserDraggingOrFlinging = false
        ignoreNextScrollUntilIdle = false
    }
}
