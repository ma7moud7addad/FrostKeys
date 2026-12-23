// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.settings.studio

import com.macboard.keyboard.ShadowInputMethodManager2
import com.macboard.keyboard.keyboard.KeyboardId
import com.macboard.keyboard.keyboard.KeyboardLayoutSet
import com.macboard.keyboard.keyboard.internal.KeyboardParams
import com.macboard.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_NORMAL
import com.macboard.keyboard.keyboard.internal.keyboard_parser.addLocaleKeyTextsToParams
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.ShiftStateSelector
import com.macboard.keyboard.latin.LatinIME
import com.macboard.keyboard.latin.common.LocaleUtils.constructLocale
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutUtils
import com.macboard.keyboard.latin.utils.LayoutUtilsCustom
import com.macboard.keyboard.latin.utils.POPUP_KEYS_LAYOUT
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class])
class VisualLayoutStudioTest {
    private lateinit var latinIME: LatinIME
    private lateinit var params: KeyboardParams

    @BeforeTest fun setUp() {
        latinIME = Robolectric.setupService(LatinIME::class.java)
        params = KeyboardParams()
        params.mId = KeyboardLayoutSet.getFakeKeyboardId(KeyboardId.ELEMENT_ALPHABET)
        params.mPopupKeyOrder.add(POPUP_KEYS_LAYOUT)
        addLocaleKeyTextsToParams(latinIME, params, POPUP_KEYS_NORMAL)
    }

    @Test fun roundTripArabicQwertyAndUrduThroughRealLayoutParser() {
        val layouts = listOf(
            "arabic" to "ar".constructLocale(),
            "qwerty" to Locale.US,
            "urdu" to "ur-PK".constructLocale(),
        )

        for ((layoutName, locale) in layouts) {
            val raw = LayoutUtils.getContent(LayoutType.MAIN, layoutName, latinIME)
            val initial = VisualLayoutSerializer.loadFromLayout(raw, locale)
            assertTrue(initial.rows.size >= 3, "$layoutName should have at least 3 rows")

            val controller = VisualLayoutStudioController(initial)
            val initialRowCount = controller.state.rows.size

            // 1. Modify first key label & set custom width 1.8x
            val firstKeyId = controller.state.rows[0].keys[0].id
            controller.selectKey(firstKeyId)
            controller.assignCharacter("★")
            controller.setSelectedKeyWidth(1.8f)

            // 2. Move second key from row 0 into row 1
            val movedKeyId = controller.state.rows[0].keys[1].id
            assertTrue(controller.moveKeyTo(movedKeyId, targetRowIndex = 1, targetKeyIndex = 0))

            // 3. Add a custom row with an Emoji + Action (Clipboard) + Custom Phrase
            assertTrue(controller.addRow())
            controller.assignEmoji("🔥")
            assertTrue(controller.addKeyAfterSelected())
            controller.assignTool(StudioToolPresets.byJsonLabel("clipboard")!!)
            assertTrue(controller.addKeyAfterSelected())
            controller.assignPhrase("السلام عليكم")

            assertEquals(initialRowCount + 1, controller.state.rows.size)

            // 4. Compile to HeliBoard JSON and validate with real LayoutUtilsCustom + LayoutParser
            val compiledJson = VisualLayoutSerializer.compileToHeliBoardJson(controller.state)
            assertTrue(LayoutUtilsCustom.checkLayout(compiledJson, latinIME), "$layoutName compiled JSON must pass checkLayout")

            val parsedAbstract = LayoutParser.parseJsonString(compiledJson, strict = true)
            assertEquals(initialRowCount + 1, parsedAbstract.size)

            val parsedKeys = parsedAbstract.map { row ->
                row.mapNotNull { it.compute(params)?.toKeyParams(params) }
            }
            // Verify modified first key label and width (1.8x -> 0.18f)
            val key0 = parsedKeys[0][0]
            assertEquals("★", key0.mLabel)
            assertTrue(abs(key0.mWidth - 0.18f) < 0.001f, "Expected width 0.18f, got ${key0.mWidth}")

            // Verify added custom row: emoji, clipboard action key, and phrase
            val addedRow = parsedKeys.last()
            assertEquals(3, addedRow.size)
            assertEquals("🔥", addedRow[0].mLabel)
            assertEquals(KeyCode.CLIPBOARD, addedRow[1].mCode)
            assertEquals("السلام عليكم", addedRow[2].mLabel)

            // Verify urdu.json preserves ShiftStateSelector on untouched keys
            if (layoutName == "urdu") {
                val hasPreservedShiftSelector = parsedAbstract[0].any { it is ShiftStateSelector }
                assertTrue(hasPreservedShiftSelector, "urdu.json untouched keys must preserve ShiftStateSelector")
            }

            // 5. Re-load compiled JSON back into VisualLayoutState and verify width round-trips
            val reloaded = VisualLayoutSerializer.loadFromLayout(compiledJson, locale)
            assertEquals(initialRowCount + 1, reloaded.rows.size)
            assertEquals(1.8f, reloaded.rows[0].keys[0].width)
        }
    }

    @Test fun undoRedoStackAndUndoableReset() {
        val initial = VisualLayoutSerializer.loadFromLayout("a\nb\nc\n\nd\ne\nf", Locale.US)
        val controller = VisualLayoutStudioController(initial)
        assertFalse(controller.canUndo)
        assertFalse(controller.canRedo)
        assertFalse(controller.isDirty)

        controller.assignCharacter("z")
        controller.setSelectedKeyWidth(2.0f)
        controller.addRow()
        assertTrue(controller.canUndo)
        assertTrue(controller.isDirty)
        assertEquals(3, controller.state.rows.size)

        // Undo 3 times -> back to original
        assertTrue(controller.undo())
        assertEquals(2, controller.state.rows.size)
        assertTrue(controller.undo())
        assertEquals(1.0f, controller.state.rows[0].keys[0].width)
        assertTrue(controller.undo())
        assertEquals("a", controller.state.rows[0].keys[0].label)
        assertFalse(controller.canUndo)
        assertTrue(controller.canRedo)

        // Redo all 3
        assertTrue(controller.redo())
        assertTrue(controller.redo())
        assertTrue(controller.redo())
        assertEquals(3, controller.state.rows.size)
        assertEquals("z", controller.state.rows[0].keys[0].label)
        assertEquals(2.0f, controller.state.rows[0].keys[0].width)

        // Reset is undoable via Undo
        assertTrue(controller.reset())
        assertEquals(2, controller.state.rows.size)
        assertEquals("a", controller.state.rows[0].keys[0].label)
        assertTrue(controller.undo())
        assertEquals(3, controller.state.rows.size)
        assertEquals("z", controller.state.rows[0].keys[0].label)
    }

    @Test fun deleteLastKeyGuardPreventsEmptyLayout() {
        val singleKeyState = VisualLayoutState(
            rows = listOf(VisualKeyRow(keys = listOf(VisualKey(id = "only", label = "a")))),
            selectedKeyId = "only",
        )
        val controller = VisualLayoutStudioController(singleKeyState)
        assertFalse(controller.deleteSelectedKey())
        assertEquals(1, controller.state.totalKeyCount())
        assertFalse(controller.deleteSelectedRow())
        assertEquals(1, controller.state.rows.size)
    }

    @Test fun scriptUnicodePalettesReturnRelevantCharacters() {
        val arabicChars = ScriptUnicodePalettes.sectionsForLocale("ar".constructLocale()).flatMap { it.chars }
        assertTrue("ض" in arabicChars && "ء" in arabicChars && "َ" in arabicChars && "پ" in arabicChars)

        val latinChars = ScriptUnicodePalettes.sectionsForLocale(Locale.US).flatMap { it.chars }
        assertTrue("é" in latinChars && "ñ" in latinChars && "ß" in latinChars)

        val cyrillicChars = ScriptUnicodePalettes.sectionsForLocale("ru".constructLocale()).flatMap { it.chars }
        assertTrue("ж" in cyrillicChars && "ш" in cyrillicChars && "я" in cyrillicChars)
    }
}
