// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard.internal

import com.macboard.keyboard.event.Event
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.latin.common.Constants
import com.macboard.keyboard.latin.utils.RecapitalizeMode
import kotlin.test.Test
import kotlin.test.assertEquals

class KeyboardStatePanelReturnTest {

    private class RecordingSwitchActions : KeyboardState.SwitchActions {
        var lastLayout: String = ""
        var symbolsCount = 0
        var alphabetCount = 0

        override fun setAlphabetKeyboard() {
            lastLayout = "ALPHABET"
            alphabetCount++
        }

        override fun setAlphabetManualShiftedKeyboard() { lastLayout = "ALPHABET_SHIFT" }
        override fun setAlphabetAutomaticShiftedKeyboard() { lastLayout = "ALPHABET_AUTO_SHIFT" }
        override fun setAlphabetShiftLockedKeyboard() { lastLayout = "ALPHABET_CAPS" }
        override fun setAlphabetShiftLockShiftedKeyboard() { lastLayout = "ALPHABET_CAPS_SHIFT" }

        override fun setSymbolsKeyboard() {
            lastLayout = "SYMBOLS"
            symbolsCount++
        }

        override fun setSymbolsShiftedKeyboard() { lastLayout = "SYMBOLS_SHIFTED" }
        override fun setEmojiKeyboard() { lastLayout = "EMOJI" }
        override fun setClipboardKeyboard() { lastLayout = "CLIPBOARD" }
        override fun setAiToolsKeyboard() { lastLayout = "AI_TOOLS" }
        override fun setAccessPointKeyboard() { lastLayout = "ACCESS_POINT" }
        override fun setNumpadKeyboard() { lastLayout = "NUMPAD" }
        override fun setDpadKeyboard() { lastLayout = "DPAD" }
        override fun requestUpdatingShiftState(autoCapsFlags: Int, recapitalizeMode: RecapitalizeMode?) {}
        override fun startDoubleTapShiftKeyTimer() {}
        override val isInDoubleTapShiftKeyTimeout: Boolean = false
        override fun cancelDoubleTapShiftKeyTimer() {}
        override fun toggleNumpad(withSliding: Boolean, autoCapsFlags: Int, recapitalizeMode: RecapitalizeMode?, forceReturnToAlpha: Boolean) {}
        override fun setOneHandedModeEnabled(enabled: Boolean) {}
        override fun switchOneHandedMode() {}
    }

    @Test
    fun symbolsKeyOpensOnFirstTapAfterClosingEmojiViaForceReset() {
        val actions = RecordingSwitchActions()
        val state = KeyboardState(actions)
        state.onLoadKeyboard(Constants.TextUtils.CAP_MODE_OFF, null, false)
        assertEquals("ALPHABET", actions.lastLayout)

        // Open Emoji panel.
        state.onEvent(Event.createSoftwareKeypressEvent(Event.NOT_A_CODE_POINT, KeyCode.EMOJI, 0, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false), Constants.TextUtils.CAP_MODE_OFF, null)
        assertEquals("EMOJI", actions.lastLayout)

        // Close Emoji back to Alphabet via forceResetToAlphabet (as LatinIME.onEvent now does).
        state.forceResetToAlphabet(Constants.TextUtils.CAP_MODE_OFF, null)
        assertEquals("ALPHABET", actions.lastLayout)

        // First tap on ?123 (KeyCode.SYMBOL_ALPHA) MUST open SYMBOLS immediately.
        state.onPressKey(KeyCode.SYMBOL_ALPHA, true, Constants.TextUtils.CAP_MODE_OFF, null)
        assertEquals("SYMBOLS", actions.lastLayout)
        assertEquals(1, actions.symbolsCount)

        state.onReleaseKey(KeyCode.SYMBOL_ALPHA, false, Constants.TextUtils.CAP_MODE_OFF, null)
        assertEquals("SYMBOLS", actions.lastLayout)
    }

    @Test
    fun symbolsKeyOpensOnFirstTapAfterSyncToAlphabetIfInPanel() {
        val actions = RecordingSwitchActions()
        val state = KeyboardState(actions)
        state.onLoadKeyboard(Constants.TextUtils.CAP_MODE_OFF, null, false)

        // Simulate entering Emoji then returning directly via setAlphabetKeyboard + sync.
        state.onEvent(Event.createSoftwareKeypressEvent(Event.NOT_A_CODE_POINT, KeyCode.EMOJI, 0, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false), Constants.TextUtils.CAP_MODE_OFF, null)
        assertEquals("EMOJI", actions.lastLayout)

        state.syncToAlphabetIfInPanel()

        // First tap on ?123 MUST open SYMBOLS immediately.
        state.onPressKey(KeyCode.SYMBOL_ALPHA, true, Constants.TextUtils.CAP_MODE_OFF, null)
        assertEquals("SYMBOLS", actions.lastLayout)
        assertEquals(1, actions.symbolsCount)
    }
}
