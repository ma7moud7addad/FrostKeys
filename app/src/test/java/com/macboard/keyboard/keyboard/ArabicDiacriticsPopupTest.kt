// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import android.graphics.Paint
import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.macboard.keyboard.keyboard.internal.keyboard_parser.LocaleKeyTextsOverrideStore
import com.macboard.keyboard.latin.LatinIME
import com.macboard.keyboard.latin.RichInputMethodSubtype
import com.macboard.keyboard.latin.common.formatCombiningMarkForDisplay
import com.macboard.keyboard.latin.utils.SubtypeSettings
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ArabicDiacriticsPopupTest {
    private lateinit var latinIME: LatinIME

    @Before
    fun setUp() {
        latinIME = Robolectric.buildService(LatinIME::class.java).create().get()
    }

    @Test
    fun formatCombiningMarkForDisplay_prefixesStandaloneDiacriticsOnly() {
        // Standalone Arabic diacritics (with or without leading space) get dotted circle U+25CC
        assertEquals("\u25CC\u064E", formatCombiningMarkForDisplay("\u064E"))
        assertEquals("\u25CC\u064E", formatCombiningMarkForDisplay(" \u064E"))
        assertEquals("\u25CC\u0651", formatCombiningMarkForDisplay("\u0651"))
        assertEquals("\u25CC\u0652", formatCombiningMarkForDisplay(" \u0652 "))
        assertEquals("\u25CC\u064B", formatCombiningMarkForDisplay("\u064B"))
        assertEquals("\u25CC\u0670", formatCombiningMarkForDisplay("\u0670"))

        // Idempotent when dotted circle already present
        assertEquals("\u25CC\u064E", formatCombiningMarkForDisplay("\u25CC\u064E"))

        // Tatweel / kashida and normal letters/punctuation are NEVER prefixed
        assertEquals("ـــ", formatCombiningMarkForDisplay("ـــ"))
        assertEquals("ـ", formatCombiningMarkForDisplay("ـ"))
        assertEquals("ا", formatCombiningMarkForDisplay("ا"))
        assertEquals("ب", formatCombiningMarkForDisplay("ب"))
        assertEquals("a", formatCombiningMarkForDisplay("a"))
        assertEquals(",", formatCombiningMarkForDisplay(","))
        assertEquals(".", formatCombiningMarkForDisplay("."))
    }

    @Test
    fun arabicPeriodDiacriticsPopup_rendersInTwoHorizontalRowsAndCommitsPureDiacritic() {
        val arLocale = Locale.forLanguageTag("ar")
        val arSubtype = SubtypeSettings.getResourceSubtypesForLocale(arLocale).first()
        val screenWidth = 1080

        fun buildPeriodPopup(): Pair<Key, PopupKeysKeyboard> {
            val rich = RichInputMethodSubtype.get(arSubtype)
            val ei = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
            val kb = KeyboardLayoutSet.Builder(latinIME, ei)
                .setKeyboardGeometry(screenWidth, 600)
                .setSubtype(rich)
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val space = kb.sortedKeys.first { it.code == com.macboard.keyboard.latin.common.Constants.CODE_SPACE }
            val periodKey = kb.sortedKeys.first { it.label == "." && it.y == space.y }
            val popupKb = PopupKeysKeyboard.Builder(
                latinIME,
                periodKey,
                kb,
                false,
                0,
                0,
                Paint().apply { textSize = 40f },
            ).build()
            return periodKey to popupKb
        }

        try {
            // 1. Built-in ar.txt (14 diacritics + kashida): 2 crisp rows of 7, width <= screenWidth
            LocaleKeyTextsOverrideStore.clearLocaleOverrides(latinIME, arLocale)
            val (builtInPeriod, builtInPopup) = buildPeriodPopup()
            val builtInKeys = builtInPopup.sortedKeys.filter { !it.isSpacer }
            assertEquals(14, builtInKeys.size, "Expected 14 items on Arabic period popup")
            val builtInRows = builtInKeys.groupBy { it.y }
            assertEquals(2, builtInRows.size, "Arabic period popup must have exactly 2 rows, got ${builtInRows.size}")
            builtInRows.values.forEach { row ->
                assertEquals(7, row.size, "Each row of 14 Arabic diacritics must have 7 keys")
            }
            assertTrue(
                builtInPopup.mOccupiedWidth <= screenWidth,
                "Popup width ${builtInPopup.mOccupiedWidth} must fit within screenWidth $screenWidth",
            )

            // Verify committed output for fatha is PURE '\u064E' (zero U+25CC) while display adds U+25CC!
            val fathaKey = builtInKeys.first { it.code == '\u064E'.code || it.outputText == "\u064E" }
            assertFalse(fathaKey.outputText?.contains('\u25CC') == true, "Committed output must NEVER contain U+25CC")
            assertEquals("\u25CC\u064E", formatCombiningMarkForDisplay(fathaKey.label!!))

            // 2. After reordering via LocaleKeyTextsOverrideStore: STILL 2 clean rows of 7!
            val reordered = builtInPeriod.popupKeys.orEmpty().reversed().map { spec ->
                val out = spec.mOutputText ?: if (spec.mCode > 0) String(Character.toChars(spec.mCode)) else ""
                val lbl = spec.mLabel?.trim().orEmpty()
                if (out.isNotEmpty() && lbl != out) "$lbl|$out" else lbl
            }
            LocaleKeyTextsOverrideStore.setPopupOverride(latinIME, arLocale, "punctuation", reordered)
            val (_, overridePopup) = buildPeriodPopup()
            val overrideKeys = overridePopup.sortedKeys.filter { !it.isSpacer }
            assertEquals(14, overrideKeys.size)
            val overrideRows = overrideKeys.groupBy { it.y }
            assertEquals(2, overrideRows.size, "Reordered Arabic period popup must still have exactly 2 rows")
            overrideRows.values.forEach { row ->
                assertEquals(7, row.size, "Each row of reordered 14 Arabic diacritics must have 7 keys")
            }
            assertTrue(
                overridePopup.mOccupiedWidth <= screenWidth,
                "Reordered popup width ${overridePopup.mOccupiedWidth} must fit within screenWidth $screenWidth",
            )
        } finally {
            LocaleKeyTextsOverrideStore.clearLocaleOverrides(latinIME, arLocale)
        }
    }
}
