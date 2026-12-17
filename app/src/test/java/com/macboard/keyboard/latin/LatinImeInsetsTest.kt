// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.latin

import kotlin.test.Test
import kotlin.test.assertEquals

class LatinImeInsetsTest {

    @Test
    fun wrapContentWindowReturnsZeroTopInset() {
        val top = ImeInsetsHelper.computeCollapsedTopInWindow(
            /* decorHeightPx = */ 900,
            /* frameTopInWindowPx = */ 0,
            /* frameHeightPx = */ 900,
            /* expandableExtraHeightPx = */ 0,
            /* collapsedTotalHeightPx = */ 900,
        )
        assertEquals(0, top)
    }

    @Test
    fun fullscreenDecorViewNeverReturnsZeroWhenFrameIsCollapsed() {
        // Normal keyboard or Klipy: decorView is still 2400px while frame is 900px at bottom (y=1500).
        val topAtBottom = ImeInsetsHelper.computeCollapsedTopInWindow(
            /* decorHeightPx = */ 2400,
            /* frameTopInWindowPx = */ 1500,
            /* frameHeightPx = */ 900,
            /* expandableExtraHeightPx = */ 0,
            /* collapsedTotalHeightPx = */ 900,
        )
        assertEquals(1500, topAtBottom)

        // Even if frameTopInWindowPx is stale (0), invariant keeps top at 2400 - 900 = 1500.
        val topWithStaleZero = ImeInsetsHelper.computeCollapsedTopInWindow(
            /* decorHeightPx = */ 2400,
            /* frameTopInWindowPx = */ 0,
            /* frameHeightPx = */ 900,
            /* expandableExtraHeightPx = */ 0,
            /* collapsedTotalHeightPx = */ 900,
        )
        assertEquals(1500, topWithStaleZero)
    }

    @Test
    fun expandedPanelKeepsInsetsAnchoredToCollapsedTop() {
        // decorView = 2400px, collapsed frame = 900px, expanded by +800px -> frame = 1700px at y=700.
        val top = ImeInsetsHelper.computeCollapsedTopInWindow(
            /* decorHeightPx = */ 2400,
            /* frameTopInWindowPx = */ 700,
            /* frameHeightPx = */ 1700,
            /* expandableExtraHeightPx = */ 800,
            /* collapsedTotalHeightPx = */ 900,
        )
        assertEquals(1500, top)
    }
}
