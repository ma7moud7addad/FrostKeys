// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import android.content.res.Resources
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.SettingsValues
import com.macboard.keyboard.latin.utils.ResourceUtils

/**
 * Single source of truth for unified keyboard & secondary-panel height calculations
 * and Quick Emoji Row visibility rules.
 *
 * Invariants:
 * 1. [getHeaderHeightPx] (H_HEADER) is identical across Main Keyboard (`SuggestionStripView`),
 *    Emoji (`emoji_tab_strip_container`), Clipboard (`clipboard_toolbar`), and Access Point Menu.
 * 2. [getCollapsedContentHeightPx] (H_CONTENT) equals the main keyboard body height below
 *    `SuggestionStripView` (main keyboard height + Bottom Action Bar height when enabled),
 *    and is strictly independent of Quick Emoji Row.
 * 3. Quick Emoji Row is shown ONLY on the main typing keyboard when enabled, never on
 *    secondary panels (Access Point Menu, Emoji, Clipboard, Klipy, AI Tools).
 */
object PanelLayoutMetrics {

    @JvmStatic
    fun computeCollapsedContentHeightPx(
        mainKeyboardHeightPx: Int,
        bottomActionBarEnabled: Boolean,
        bottomActionBarHeightPx: Int,
    ): Int {
        val extraBottomBar = if (bottomActionBarEnabled) bottomActionBarHeightPx.coerceAtLeast(0) else 0
        return mainKeyboardHeightPx.coerceAtLeast(0) + extraBottomBar
    }

    @JvmStatic
    fun computeCollapsedPanelTotalHeightPx(
        headerHeightPx: Int,
        mainKeyboardHeightPx: Int,
        bottomActionBarEnabled: Boolean,
        bottomActionBarHeightPx: Int,
    ): Int = headerHeightPx.coerceAtLeast(0) + computeCollapsedContentHeightPx(
        mainKeyboardHeightPx = mainKeyboardHeightPx,
        bottomActionBarEnabled = bottomActionBarEnabled,
        bottomActionBarHeightPx = bottomActionBarHeightPx,
    )

    @JvmStatic
    fun shouldShowQuickEmojiRow(
        settingEnabled: Boolean,
        isMainFrameVisible: Boolean,
        isMainKeyboardVisible: Boolean,
        isInSecondaryPanel: Boolean,
    ): Boolean = settingEnabled && isMainFrameVisible && isMainKeyboardVisible && !isInSecondaryPanel

    @JvmStatic
    fun getHeaderHeightPx(resources: Resources): Int =
        resources.getDimensionPixelSize(R.dimen.config_main_suggestion_strip_height)

    @JvmStatic
    fun getBottomActionBarHeightPx(resources: Resources, heightDp: Int): Int {
        val clampedDp = BottomActionBarView.clampHeightDp(heightDp)
        return (clampedDp * resources.displayMetrics.density).toInt()
    }

    @JvmStatic
    fun getCollapsedContentHeightPx(resources: Resources, settings: SettingsValues): Int {
        val mainKeyboardHeightPx = ResourceUtils.getKeyboardHeight(resources, settings)
        val bottomActionBarHeightPx = getBottomActionBarHeightPx(resources, settings.mBottomActionBarHeightDp)
        return computeCollapsedContentHeightPx(
            mainKeyboardHeightPx = mainKeyboardHeightPx,
            bottomActionBarEnabled = settings.mShowBottomActionBar,
            bottomActionBarHeightPx = bottomActionBarHeightPx,
        )
    }

    @JvmStatic
    fun getCollapsedPanelTotalHeightPx(resources: Resources, settings: SettingsValues): Int =
        getHeaderHeightPx(resources) + getCollapsedContentHeightPx(resources, settings)
}
