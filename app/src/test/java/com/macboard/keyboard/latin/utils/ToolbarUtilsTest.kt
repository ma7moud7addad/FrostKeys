// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.utils

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.macboard.keyboard.latin.common.Constants.Separators
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ToolbarUtilsTest {
    private lateinit var prefs: SharedPreferences

    @BeforeTest
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        prefs = context.getSharedPreferences("toolbar-utils-test", Context.MODE_PRIVATE)
        prefs.edit { clear() }
    }

    @Test
    fun persistentToolbarKeyFallsBackToClipboardForInvalidValue() {
        prefs.edit { putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, "NOT_A_TOOLBAR_KEY") }

        assertEquals(ToolbarKey.CLIPBOARD, getPersistentToolbarKey(prefs))
        assertEquals(Defaults.PREF_PERSISTENT_TOOLBAR_KEY, prefs.getString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, null))
    }

    @Test
    fun fourCornerSlotsHaveIndependentDefaultsAndAcceptAnyKeyOrNone() {
        // Exact required defaults
        assertEquals(ToolbarKey.EMOJI, getLeftToolbarKey(prefs))
        assertEquals(ToolbarKey.CLIPBOARD, getPersistentToolbarKey(prefs))
        assertEquals(ToolbarKey.TOOLBAR_EXPAND, getBottomLeftToolbarKey(prefs))
        assertEquals(ToolbarKey.VOICE, getBottomRightToolbarKey(prefs))

        // Independently assign any ToolbarKey (including TOOLBAR_EXPAND & VOICE)
        prefs.edit {
            putString(Settings.PREF_LEFT_TOOLBAR_KEY, ToolbarKey.TOOLBAR_EXPAND.name)
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.VOICE.name)
            putString(Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY, ToolbarKey.UNDO.name)
            putString(Settings.PREF_BOTTOM_RIGHT_TOOLBAR_KEY, ToolbarKey.REDO.name)
        }
        assertEquals(ToolbarKey.TOOLBAR_EXPAND, getLeftToolbarKey(prefs))
        assertEquals(ToolbarKey.VOICE, getPersistentToolbarKey(prefs))
        assertEquals(ToolbarKey.UNDO, getBottomLeftToolbarKey(prefs))
        assertEquals(ToolbarKey.REDO, getBottomRightToolbarKey(prefs))

        // Independently assign NONE to all 4 corners
        prefs.edit {
            putString(Settings.PREF_LEFT_TOOLBAR_KEY, TOOLBAR_KEY_NONE)
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, TOOLBAR_KEY_NONE)
            putString(Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY, TOOLBAR_KEY_NONE)
            putString(Settings.PREF_BOTTOM_RIGHT_TOOLBAR_KEY, TOOLBAR_KEY_NONE)
        }
        assertEquals(null, getLeftToolbarKey(prefs))
        assertEquals(null, getPersistentToolbarKey(prefs))
        assertEquals(null, getBottomLeftToolbarKey(prefs))
        assertEquals(null, getBottomRightToolbarKey(prefs))
    }

    @Test
    fun legacyAccessPointMenuPreferencesMigrateCleanlyToToolbarExpand() {
        prefs.edit {
            putString(Settings.PREF_LEFT_TOOLBAR_KEY, LEGACY_ACCESS_POINT_MENU_NAME)
            putString(Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY, LEGACY_ACCESS_POINT_MENU_NAME)
            putString(
                Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES,
                "$LEGACY_ACCESS_POINT_MENU_NAME,${com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.TOOLBAR_EXPAND},${com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.SETTINGS}"
            )
        }
        clearCustomToolbarKeyCodes()

        assertEquals(ToolbarKey.TOOLBAR_EXPAND, getLeftToolbarKey(prefs))
        assertEquals(ToolbarKey.TOOLBAR_EXPAND.name, prefs.getString(Settings.PREF_LEFT_TOOLBAR_KEY, null))
        assertEquals(ToolbarKey.TOOLBAR_EXPAND, getBottomLeftToolbarKey(prefs))
        assertEquals(ToolbarKey.TOOLBAR_EXPAND.name, prefs.getString(Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY, null))
        assertEquals(
            com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.SETTINGS,
            getCustomLongpressKeyCode(ToolbarKey.TOOLBAR_EXPAND, prefs)
        )
        clearCustomToolbarKeyCodes()
    }

    @Test
    fun toolbarExpandExcludedFromInlineToolbarAndPinnedRowsButSelectableInCorners() {
        assertTrue(ToolbarKey.TOOLBAR_EXPAND in selectableCornerToolbarKeys())
        assertFalse(ToolbarKey.CLOSE_HISTORY in selectableCornerToolbarKeys())
        assertFalse(ToolbarKey.TOOLBAR_EXPAND in getEnabledToolbarKeys(prefs))
        assertFalse(defaultToolbarPref.contains(ToolbarKey.TOOLBAR_EXPAND.name))
        assertFalse(defaultPinnedToolbarPref.contains(ToolbarKey.TOOLBAR_EXPAND.name))
    }

    @Test
    fun toolbarExpandSupportsCustomPressAndLongPressWhileVoiceLongPressIsProtected() {
        val codes = java.util.EnumMap<ToolbarKey, Pair<Int?, Int?>>(ToolbarKey::class.java)
        codes[ToolbarKey.TOOLBAR_EXPAND] =
            com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.TOOLBAR_EXPAND to
                com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.SETTINGS
        // Attempt to set a custom long-press code on VOICE — must be strictly stripped/ignored
        codes[ToolbarKey.VOICE] =
            com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.VOICE_INPUT to
                com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.CLIPBOARD
        writeCustomKeyCodes(prefs, codes)
        clearCustomToolbarKeyCodes()

        assertEquals(
            com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.TOOLBAR_EXPAND,
            getCustomKeyCode(ToolbarKey.TOOLBAR_EXPAND, prefs)
        )
        assertEquals(
            com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.SETTINGS,
            getCustomLongpressKeyCode(ToolbarKey.TOOLBAR_EXPAND, prefs)
        )
        assertEquals(
            com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.VOICE_INPUT,
            getCustomKeyCode(ToolbarKey.VOICE, prefs)
        )
        assertEquals(null, getCustomLongpressKeyCode(ToolbarKey.VOICE, prefs))
        assertEquals(
            com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.UNSPECIFIED,
            getCodeForToolbarKeyLongClick(ToolbarKey.VOICE)
        )
        clearCustomToolbarKeyCodes()
    }

    @Test
    fun pinnedToolbarKeysAreLimitedToFive() {
        val enabled = listOf(
            ToolbarKey.VOICE,
            ToolbarKey.CLIPBOARD,
            ToolbarKey.NUMPAD,
            ToolbarKey.UNDO,
            ToolbarKey.REDO,
            ToolbarKey.SETTINGS,
        )
        prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, pinnedPref(enabled)) }

        assertEquals(enabled.take(MAX_PINNED_TOOLBAR_KEYS), getPinnedToolbarKeys(prefs))
    }

    @Test
    fun persistentToolbarKeyIsExcludedFromMiddlePinnedKeys() {
        val enabled = listOf(
            ToolbarKey.VOICE,
            ToolbarKey.CLIPBOARD,
            ToolbarKey.NUMPAD,
            ToolbarKey.UNDO,
            ToolbarKey.REDO,
            ToolbarKey.SETTINGS,
        )
        prefs.edit { putString(Settings.PREF_PINNED_TOOLBAR_KEYS, pinnedPref(enabled)) }

        assertEquals(
            listOf(ToolbarKey.CLIPBOARD, ToolbarKey.NUMPAD, ToolbarKey.UNDO, ToolbarKey.REDO, ToolbarKey.SETTINGS),
            getPinnedToolbarKeys(prefs, ToolbarKey.VOICE)
        )
    }

    @Test
    fun quickPinRefusesSixthMiddlePinnedKey() {
        val enabled = listOf(ToolbarKey.CLIPBOARD, ToolbarKey.NUMPAD, ToolbarKey.UNDO, ToolbarKey.REDO, ToolbarKey.SETTINGS)
        prefs.edit {
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.VOICE.name)
            putString(Settings.PREF_PINNED_TOOLBAR_KEYS, pinnedPref(enabled))
        }

        assertFalse(addPinnedKey(prefs, ToolbarKey.STICKERS))
        assertEquals(enabled, getPinnedToolbarKeys(prefs, ToolbarKey.VOICE))
    }

    @Test
    fun quickPinRefusesPersistentToolbarKeyDuplicate() {
        prefs.edit { putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.STICKERS.name) }

        assertFalse(addPinnedKey(prefs, ToolbarKey.STICKERS))
        assertTrue(getPinnedToolbarKeys(prefs, ToolbarKey.STICKERS).isEmpty())
    }

    @Test
    fun dragPinFromAccessInsertsAtIndexAndPushesOverflow() {
        val enabled = listOf(ToolbarKey.CLIPBOARD, ToolbarKey.NUMPAD, ToolbarKey.UNDO, ToolbarKey.REDO, ToolbarKey.SETTINGS)
        prefs.edit {
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.VOICE.name)
            putString(Settings.PREF_PINNED_TOOLBAR_KEYS, pinnedPref(enabled))
        }

        assertEquals(
            listOf(ToolbarKey.CLIPBOARD, ToolbarKey.NUMPAD, ToolbarKey.STICKERS, ToolbarKey.UNDO, ToolbarKey.REDO),
            pinToolbarKeyAt(prefs, ToolbarKey.STICKERS, 2)
        )
    }

    @Test
    fun dragPinFromAccessAppendsWhenDroppedPastShortRow() {
        val enabled = listOf(ToolbarKey.CLIPBOARD, ToolbarKey.NUMPAD, ToolbarKey.UNDO)
        prefs.edit {
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.VOICE.name)
            putString(Settings.PREF_PINNED_TOOLBAR_KEYS, pinnedPref(enabled))
        }

        assertEquals(
            listOf(ToolbarKey.CLIPBOARD, ToolbarKey.NUMPAD, ToolbarKey.UNDO, ToolbarKey.STICKERS),
            pinToolbarKeyAt(prefs, ToolbarKey.STICKERS, 99)
        )
    }

    @Test
    fun dragPinnedKeyMovesExistingKeyWithoutDuplicating() {
        val enabled = listOf(ToolbarKey.CLIPBOARD, ToolbarKey.NUMPAD, ToolbarKey.UNDO, ToolbarKey.REDO)
        prefs.edit {
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.VOICE.name)
            putString(Settings.PREF_PINNED_TOOLBAR_KEYS, pinnedPref(enabled))
        }

        assertEquals(
            listOf(ToolbarKey.NUMPAD, ToolbarKey.UNDO, ToolbarKey.CLIPBOARD, ToolbarKey.REDO),
            pinToolbarKeyAt(prefs, ToolbarKey.CLIPBOARD, 2)
        )
    }

    private fun pinnedPref(enabled: List<ToolbarKey>): String {
        return ToolbarKey.entries
            .filterNot { it == ToolbarKey.CLOSE_HISTORY }
            .joinToString(Separators.ENTRY) { it.name + Separators.KV + (it in enabled) }
    }
}
