// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin

import kotlin.math.abs

/**
 * Pure-Kotlin gesture classifier for dismissing clipboard suggestion chips.
 * Left, right, and upward swipes past [thresholdPx] dismiss the chip; downward swipes
 * are intentionally never consumed so SuggestionStripView's Hide-keyboard-by-swipe works.
 */
object ClipboardSuggestionGestureHelper {
    const val SWIPE_DISMISS_THRESHOLD_DP = 28f

    fun shouldDismissOnSwipe(dx: Float, dy: Float, thresholdPx: Float): Boolean {
        if (thresholdPx <= 0f) return false
        val absDx = abs(dx)
        val absDy = abs(dy)
        if (absDx >= thresholdPx && absDx >= absDy) return true
        if (dy <= -thresholdPx && absDy > absDx) return true
        return false
    }

    fun isDownwardSwipePastSlop(dx: Float, dy: Float, touchSlopPx: Float): Boolean =
        dy > touchSlopPx && abs(dy) > abs(dx)
}
