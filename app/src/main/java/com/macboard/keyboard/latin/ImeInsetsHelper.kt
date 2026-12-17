// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.latin

import kotlin.math.max
import kotlin.math.min

/**
 * Pure geometry helper for computing `contentTopInsets` / `visibleTopInsets` in IME `decorView`
 * coordinates from the actual collapsed top of `main_keyboard_frame`.
 *
 * Enforces the invariant that a full-screen `decorView` taller than the collapsed frame never
 * reports `0` (which would crush the host app's `adjustResize` content to a solid black screen).
 */
object ImeInsetsHelper {
    @JvmStatic
    fun computeCollapsedTopInWindow(
        decorHeightPx: Int,
        frameTopInWindowPx: Int,
        frameHeightPx: Int,
        expandableExtraHeightPx: Int,
        collapsedTotalHeightPx: Int,
    ): Int {
        if (decorHeightPx <= 0) {
            return 0
        }
        val safeExtra = max(0, expandableExtraHeightPx)
        val collapsedFrameHeight = if (frameHeightPx > 0) {
            max(0, frameHeightPx - safeExtra)
        } else {
            max(0, collapsedTotalHeightPx)
        }
        var topInWindow = if (frameTopInWindowPx >= 0 && frameHeightPx > 0) {
            max(0, frameTopInWindowPx + safeExtra)
        } else {
            max(0, decorHeightPx - collapsedFrameHeight)
        }
        if (collapsedFrameHeight > 0 && decorHeightPx > collapsedFrameHeight) {
            topInWindow = max(topInWindow, decorHeightPx - collapsedFrameHeight)
        }
        return min(topInWindow, decorHeightPx)
    }
}
