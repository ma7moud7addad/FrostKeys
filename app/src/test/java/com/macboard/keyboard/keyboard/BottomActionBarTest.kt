// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import com.macboard.keyboard.latin.settings.Defaults
import kotlin.test.Test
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
}
