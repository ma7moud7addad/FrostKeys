// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import com.macboard.keyboard.keyboard.BottomActionBarView.TopLeftStripRole
import com.macboard.keyboard.latin.settings.Defaults
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BottomActionBarTest {

    @Test
    fun defaultSettingIsOff() {
        assertFalse(Defaults.PREF_BOTTOM_ACTION_BAR)
    }

    @Test
    fun shouldShowOnlyWhenEnabledAndOnMainKeyboardOutsideSecondaryPanels() {
        // Setting ON + main frame & keyboard visible + not in secondary panel -> visible.
        assertTrue(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )

        // Setting OFF -> hidden.
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = false,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )

        // Secondary panel open (Emoji, Clipboard, Klipy, Access Point Menu, AI Tools) -> hidden.
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = true,
            )
        )

        // Main keyboard view hidden -> hidden.
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = false,
                isInSecondaryPanel = false,
            )
        )

        // Main keyboard frame hidden -> hidden.
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = false,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )
    }

    @Test
    fun topLeftSuggestionStripButtonSwapsBetweenEmojiAndAccessPointFallback() {
        // Bottom action bar ON + menu closed -> top-left slot becomes Emoji button.
        assertEquals(
            TopLeftStripRole.EMOJI,
            BottomActionBarView.resolveTopLeftStripRole(
                bottomActionBarEnabled = true,
                isAccessPointMenuOpen = false,
            )
        )

        // Bottom action bar OFF + menu closed -> safety fallback keeps Access Point Menu in top-left.
        assertEquals(
            TopLeftStripRole.ACCESS_POINT_MENU,
            BottomActionBarView.resolveTopLeftStripRole(
                bottomActionBarEnabled = false,
                isAccessPointMenuOpen = false,
            )
        )

        // Access Point Menu open -> top-left slot is always the Back arrow regardless of setting.
        assertEquals(
            TopLeftStripRole.BACK_FROM_ACCESS_POINT,
            BottomActionBarView.resolveTopLeftStripRole(
                bottomActionBarEnabled = true,
                isAccessPointMenuOpen = true,
            )
        )
        assertEquals(
            TopLeftStripRole.BACK_FROM_ACCESS_POINT,
            BottomActionBarView.resolveTopLeftStripRole(
                bottomActionBarEnabled = false,
                isAccessPointMenuOpen = true,
            )
        )
    }
}
