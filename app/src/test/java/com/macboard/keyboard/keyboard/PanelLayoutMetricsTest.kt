// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelLayoutMetricsTest {

    @Test
    fun collapsedContentHeight_excludesQuickEmojiRow_andAbsorbsBottomActionBar() {
        val mainKeyboardHeightPx = 780
        val bottomActionBarHeightPx = 132

        val withoutBottomBar = PanelLayoutMetrics.computeCollapsedContentHeightPx(
            mainKeyboardHeightPx = mainKeyboardHeightPx,
            bottomActionBarEnabled = false,
            bottomActionBarHeightPx = bottomActionBarHeightPx,
        )
        assertEquals(780, withoutBottomBar)

        val withBottomBar = PanelLayoutMetrics.computeCollapsedContentHeightPx(
            mainKeyboardHeightPx = mainKeyboardHeightPx,
            bottomActionBarEnabled = true,
            bottomActionBarHeightPx = bottomActionBarHeightPx,
        )
        assertEquals(912, withBottomBar)
    }

    @Test
    fun collapsedPanelTotalHeight_matchesMainKeyboardTopBarLevel_andKeepsHeaderFixed() {
        val headerHeightPx = 120 // 40dp @ 3x density
        val bottomActionBarHeightPx = 132 // 44dp @ 3x density

        // Main keyboard height (up to top of SuggestionStripView) = H_HEADER + H_CONTENT
        val totalSmall = PanelLayoutMetrics.computeCollapsedPanelTotalHeightPx(
            headerHeightPx = headerHeightPx,
            mainKeyboardHeightPx = 700,
            bottomActionBarEnabled = true,
            bottomActionBarHeightPx = bottomActionBarHeightPx,
        )
        val totalLarge = PanelLayoutMetrics.computeCollapsedPanelTotalHeightPx(
            headerHeightPx = headerHeightPx,
            mainKeyboardHeightPx = 860,
            bottomActionBarEnabled = true,
            bottomActionBarHeightPx = bottomActionBarHeightPx,
        )

        assertEquals(120 + 700 + 132, totalSmall)
        assertEquals(120 + 860 + 132, totalLarge)
        // Growth is strictly absorbed by H_CONTENT; H_HEADER remains fixed.
        assertEquals(160, totalLarge - totalSmall)
    }

    @Test
    fun quickEmojiRow_visibleOnlyOnMainKeyboardWhenEnabled() {
        // Main typing keyboard with setting ON -> visible
        assertTrue(
            PanelLayoutMetrics.shouldShowQuickEmojiRow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )

        // Setting OFF -> hidden
        assertFalse(
            PanelLayoutMetrics.shouldShowQuickEmojiRow(
                settingEnabled = false,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )

        // Access Point Menu (main keyboard GONE, inSecondaryPanel true) -> hidden
        assertFalse(
            PanelLayoutMetrics.shouldShowQuickEmojiRow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = false,
                isInSecondaryPanel = true,
            )
        )

        // Secondary panels (Emoji / Clipboard / Klipy / AI Tools) -> hidden even if mainKeyboardVisible flag stale
        assertFalse(
            PanelLayoutMetrics.shouldShowQuickEmojiRow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = true,
            )
        )

        // Main keyboard hidden (e.g., transitioning) -> hidden
        assertFalse(
            PanelLayoutMetrics.shouldShowQuickEmojiRow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = false,
                isInSecondaryPanel = false,
            )
        )

        // Main frame hidden -> hidden
        assertFalse(
            PanelLayoutMetrics.shouldShowQuickEmojiRow(
                settingEnabled = true,
                isMainFrameVisible = false,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )
    }
}
