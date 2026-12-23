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
import com.macboard.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutUtils
import com.macboard.keyboard.latin.utils.LayoutUtilsCustom
import com.macboard.keyboard.latin.utils.POPUP_KEYS_LAYOUT
import com.macboard.keyboard.latin.utils.mainLayoutName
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

    @Test fun multiSourcePopupResolutionForArabicAndEnglish() {
        val arLocale = "ar".constructLocale()
        val arResolver = PopupSourceResolver.create(latinIME, arLocale)
        val arRaw = LayoutUtils.getContent(LayoutType.MAIN, "arabic", latinIME)
        val arState = VisualLayoutSerializer.loadFromLayout(arRaw, arLocale, arResolver)

        // Row 0, Col 0 in arabic.txt is 'ض' -> has Number Row popup
        val dadKey = arState.rows[0].keys[0]
        assertEquals("ض", dadKey.label)
        assertTrue(dadKey.popups.numberPopup != null, "Arabic row 0 key 'ض' must resolve Number Row popup")
        assertFalse(dadKey.popups.isExplicit)

        // Locate 'ا' in arabic.txt -> has Language popups (آ, ء, أ, إ, ٱ) and Symbols popup
        val alefKey = arState.rows.flatMap { it.keys }.first { it.label == "ا" }
        val langLabels = alefKey.popups.languagePopups.map { it.label }
        assertTrue("آ" in langLabels && "أ" in langLabels && "إ" in langLabels, "Arabic 'ا' should resolve Language popups, got $langLabels")
        assertTrue(alefKey.popups.symbolPopup != null, "Arabic 'ا' should resolve Symbols popup")

        // English qwerty: 'q' has Number Row '1'; 'a' has Language accented popups
        val enResolver = PopupSourceResolver.create(latinIME, Locale.US)
        val enRaw = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val enState = VisualLayoutSerializer.loadFromLayout(enRaw, Locale.US, enResolver)
        val qKey = enState.rows[0].keys[0]
        assertEquals("q", qKey.label)
        assertEquals("1", qKey.popups.numberPopup?.label)
        val aKey = enState.rows.flatMap { it.keys }.first { it.label == "a" }
        assertTrue(aKey.popups.languagePopups.isNotEmpty() || aKey.popups.symbolPopup != null)
    }

    @Test fun explicitPopupPreventsGhostReinjectionInRealKeyboardParserAndRoundTrips() {
        val arLocale = "ar".constructLocale()
        val arSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(arLocale)
            .first { it.mainLayoutName() == "arabic" }
        val arResolver = PopupSourceResolver.create(latinIME, arLocale, arSubtype.toSettingsSubtype())
        val arRaw = LayoutUtils.getContent(LayoutType.MAIN, "arabic", latinIME)
        val initial = VisualLayoutSerializer.loadFromLayout(arRaw, arLocale, arResolver)
        val controller = VisualLayoutStudioController(initial, arResolver)

        // 1. Edit 'ا': remove Symbols popup, remove 'إ' from Language, add 🔥 + Clipboard tool, make 🔥 primary hint
        val alefKey = controller.state.rows.flatMap { it.keys }.first { it.label == "ا" }
        controller.selectKey(alefKey.id)
        alefKey.popups.symbolPopup?.let { controller.removePopupFromSelected(VisualPopupSource.SYMBOLS, it.id) }
        alefKey.popups.languagePopups.firstOrNull { it.label == "إ" }?.let {
            controller.removePopupFromSelected(VisualPopupSource.LANGUAGE, it.id)
        }
        assertTrue(controller.addPopupToSelected("🔥", VisualKeyType.EMOJI, VisualPopupSource.LAYOUT))
        assertTrue(controller.addToolPopupToSelected(StudioToolPresets.byJsonLabel("clipboard")!!))
        val fireItem = controller.state.selectedKey()!!.popups.layoutPopups.first { it.label == "🔥" }
        controller.setPrimaryHintPopupOnSelected(fireItem.id)

        // Verify Undo / Redo on popup edits
        assertTrue(controller.undo())
        assertTrue(controller.redo())
        assertEquals("🔥", controller.state.selectedKey()!!.popups.primaryHintLabel())

        // 2. Edit 'ض' (Row 0, Col 0): remove ALL popups (Number Row, Symbols, Language, Layout) -> must stay empty!
        val dadKey = controller.state.rows[0].keys[0]
        controller.selectKey(dadKey.id)
        dadKey.popups.numberPopup?.let { controller.removePopupFromSelected(VisualPopupSource.NUMBER_ROW, it.id) }
        dadKey.popups.symbolPopup?.let { controller.removePopupFromSelected(VisualPopupSource.SYMBOLS, it.id) }
        dadKey.popups.languagePopups.forEach { controller.removePopupFromSelected(VisualPopupSource.LANGUAGE, it.id) }
        dadKey.popups.layoutPopups.forEach { controller.removePopupFromSelected(VisualPopupSource.LAYOUT, it.id) }
        assertTrue(controller.state.selectedKey()!!.popups.isExplicit)
        assertEquals(0, controller.state.selectedKey()!!.popups.totalCount())

        // 3. Compile to JSON and save as a temporary custom layout, then build via REAL KeyboardLayoutSet + KeyboardParser
        val compiledJson = VisualLayoutSerializer.compileToHeliBoardJson(controller.state)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledJson, latinIME))
        assertTrue(compiledJson.contains("\"explicitPopup\":true"))

        val customName = LayoutUtilsCustom.getLayoutName("phase2_test_ar", LayoutType.MAIN, arLocale)
        val layoutFile = LayoutUtilsCustom.getLayoutFile(customName, LayoutType.MAIN, latinIME)
        layoutFile.writeText(compiledJson)
        LayoutUtilsCustom.onLayoutFileChanged()
        LayoutParser.clearCache()
        try {
            val customSubtype = arSubtype.toSettingsSubtype().withLayout(LayoutType.MAIN, customName).toAdditionalSubtype()
            val keyboard = KeyboardLayoutSet.Builder(latinIME, null)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype))
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)

            // 'ا': must have 🔥 first (and as corner hint), clipboard code, NO 'إ' and NO removed symbol
            val parsedAlef = keyboard.sortedKeys.first { it.label == "ا" }
            val alefPopupLabels = parsedAlef.popupKeys?.mapNotNull { it.mLabel }.orEmpty()
            val alefPopupCodes = parsedAlef.popupKeys?.map { it.mCode }.orEmpty()
            assertEquals("🔥", parsedAlef.hintLabel)
            assertTrue("🔥" in alefPopupLabels, "Expected 🔥 in 'ا' popups: $alefPopupLabels")
            assertTrue(KeyCode.CLIPBOARD in alefPopupCodes, "Expected CLIPBOARD code in 'ا' popups")
            assertFalse("إ" in alefPopupLabels, "Deleted language popup 'إ' must NOT be re-injected")

            // 'ض': explicitly cleared -> ZERO popups and null hintLabel (NO ghost number/symbol re-injected!)
            val parsedDad = keyboard.sortedKeys.first { it.label == "ض" }
            assertEquals(null, parsedDad.popupKeys, "Cleared explicitPopup key 'ض' must have zero popups")
            assertEquals(null, parsedDad.hintLabel, "Cleared explicitPopup key 'ض' must have null hintLabel")

            // Untouched 'ص' (Row 0, Col 1): explicitPopup=false -> retains standard HeliBoard auto-popups!
            val parsedSad = keyboard.sortedKeys.first { it.label == "ص" }
            assertTrue(parsedSad.popupKeys != null && parsedSad.popupKeys!!.isNotEmpty(), "Untouched key 'ص' must retain auto-popups")
        } finally {
            layoutFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }

        // 4. Round-trip reload of compiledJson restores explicitPopup state accurately
        val reloaded = VisualLayoutSerializer.loadFromLayout(compiledJson, arLocale, arResolver)
        val reloadedDad = reloaded.rows[0].keys[0]
        assertTrue(reloadedDad.popups.isExplicit)
        assertEquals(0, reloadedDad.popups.totalCount())
        val reloadedAlef = reloaded.rows.flatMap { it.keys }.first { it.label == "ا" }
        assertTrue(reloadedAlef.popups.isExplicit)
        assertEquals("🔥", reloadedAlef.popups.primaryHintLabel())
        assertFalse(reloadedAlef.popups.allItemsInOrder().any { it.label == "إ" })
    }

    @Test fun allKeyboardElementsAndStudioDrawablesLoadWithoutCrash() {
        val localesAndLayouts = listOf(
            "ar".constructLocale() to "arabic",
            "ar".constructLocale() to "arabic_pc",
            "ar".constructLocale() to "arabic_hijai",
            Locale.US to "qwerty",
            Locale.UK to "qwerty",
        )
        val elements = listOf(
            KeyboardId.ELEMENT_ALPHABET,
            KeyboardId.ELEMENT_ALPHABET_AUTOMATIC_SHIFTED,
            KeyboardId.ELEMENT_SYMBOLS,
            KeyboardId.ELEMENT_SYMBOLS_SHIFTED,
            KeyboardId.ELEMENT_NUMPAD,
            KeyboardId.ELEMENT_NUMBER,
            KeyboardId.ELEMENT_PHONE,
            KeyboardId.ELEMENT_DPAD,
            KeyboardId.ELEMENT_EMOJI_BOTTOM_ROW,
            KeyboardId.ELEMENT_CLIPBOARD_BOTTOM_ROW,
        )

        for ((locale, layoutName) in localesAndLayouts) {
            val subtype = com.macboard.keyboard.latin.utils.SubtypeSettings
                .getResourceSubtypesForLocale(locale)
                .first { it.mainLayoutName() == layoutName || (layoutName == "qwerty" && it.mainLayoutName() == null) }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, null)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(com.macboard.keyboard.latin.RichInputMethodSubtype.get(subtype))
                .build()
            for (elementId in elements) {
                val kb = layoutSet.getKeyboard(elementId)
                assertTrue(kb.sortedKeys.isNotEmpty(), "Expected non-empty keys for $locale/$layoutName element=$elementId")
            }
            // Verify reflection-free PopupSourceResolver works cleanly
            val resolver = PopupSourceResolver.create(latinIME, locale, subtype.toSettingsSubtype())
            assertTrue(resolver.resolveNumberRowPopup(0, 0) != null)
        }

        // Verify every StudioToolPresets iconResId is a real VectorDrawable (never <rotate>, which crashes Compose painterResource)
        for (preset in StudioToolPresets.all) {
            val resId = preset.iconResId ?: continue
            val drawable = androidx.core.content.ContextCompat.getDrawable(latinIME, resId)
            assertTrue(
                drawable is android.graphics.drawable.VectorDrawable,
                "StudioToolPreset '${preset.jsonLabel}' icon must be a VectorDrawable, got ${drawable?.javaClass?.simpleName}"
            )
        }
    }
}
