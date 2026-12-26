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

        // Locate 'ا' in arabic.txt -> has Language (priority) popups (آ, ء, أ, إ, ٱ) and Symbols popup
        val alefKey = arState.rows.flatMap { it.keys }.first { it.label == "ا" }
        val langLabels = alefKey.popups.languagePriorityPopups.map { it.label }
        assertTrue("آ" in langLabels && "أ" in langLabels && "إ" in langLabels, "Arabic 'ا' should resolve Language (priority) popups, got $langLabels")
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

        // 1. Edit 'ا': remove Symbols popup, remove 'إ' from Language (priority), add 🔥 + Clipboard tool, make 🔥 primary hint
        val alefKey = controller.state.rows.flatMap { it.keys }.first { it.label == "ا" }
        controller.selectKey(alefKey.id)
        alefKey.popups.symbolPopup?.let { controller.removePopupFromSelected(VisualPopupSource.SYMBOLS, it.id) }
        alefKey.popups.languagePriorityPopups.firstOrNull { it.label == "إ" }?.let {
            controller.removePopupFromSelected(VisualPopupSource.LANGUAGE_PRIORITY, it.id)
        }
        assertTrue(controller.addPopupToSelected("🔥", VisualKeyType.EMOJI, VisualPopupSource.LAYOUT))
        assertTrue(controller.addToolPopupToSelected(StudioToolPresets.byJsonLabel("clipboard")!!))
        val fireItem = controller.state.selectedKey()!!.popups.layoutPopups.first { it.label == "🔥" }
        controller.setPrimaryHintPopupOnSelected(fireItem.id)

        // Verify Undo / Redo on popup edits
        assertTrue(controller.undo())
        assertTrue(controller.redo())
        assertEquals("🔥", controller.state.selectedKey()!!.popups.primaryHintLabel())

        // 2. Edit 'ض' (Row 0, Col 0): remove ALL popups (Number Row, Symbols, Language (priority), Language, Layout) -> must stay empty!
        val dadKey = controller.state.rows[0].keys[0]
        controller.selectKey(dadKey.id)
        dadKey.popups.numberPopup?.let { controller.removePopupFromSelected(VisualPopupSource.NUMBER_ROW, it.id) }
        dadKey.popups.symbolPopup?.let { controller.removePopupFromSelected(VisualPopupSource.SYMBOLS, it.id) }
        dadKey.popups.languagePriorityPopups.forEach { controller.removePopupFromSelected(VisualPopupSource.LANGUAGE_PRIORITY, it.id) }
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

        // Verify EVERY drawable used in settings/studio/ is a real VectorDrawable (never <rotate>/<selector>)
        val studioDirectDrawables = listOf(
            com.macboard.keyboard.latin.R.drawable.ic_close,
            com.macboard.keyboard.latin.R.drawable.ic_undo_rounded,
            com.macboard.keyboard.latin.R.drawable.ic_redo_rounded,
            com.macboard.keyboard.latin.R.drawable.ic_bin_rounded,
            com.macboard.keyboard.latin.R.drawable.ic_dpad_left_rounded,
            com.macboard.keyboard.latin.R.drawable.ic_studio_placeholder,
        )
        for (resId in studioDirectDrawables + StudioToolPresets.all.mapNotNull { it.iconResId }) {
            val drawable = androidx.core.content.ContextCompat.getDrawable(latinIME, resId)
            assertTrue(
                drawable is android.graphics.drawable.VectorDrawable,
                "Studio drawable 0x${resId.toString(16)} must be a VectorDrawable, got ${drawable?.javaClass?.simpleName}"
            )
        }
    }

    @Test fun bottomFunctionalRowPerContextEditingAndRealKeyboardParser() {
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US)
            .first()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype.toSettingsSubtype())
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)

        val bottomKeys = FunctionalLayoutSerializer.loadBottomRow(rawFunc, resolver)
        assertTrue(bottomKeys.any { it.role == BottomKeyRole.COMMA })
        assertTrue(bottomKeys.any { it.role == BottomKeyRole.PERIOD })
        assertTrue(bottomKeys.any { it.role == BottomKeyRole.SPACE })

        val initial = VisualLayoutSerializer.loadFromLayout(rawMain, Locale.US, resolver, bottomKeys)
        val controller = VisualLayoutStudioController(initial, resolver)
        assertFalse(controller.state.hasBottomRowEdits())

        // 1. Select Comma -> replace ',' with '-' in Normal ONLY (keep Normal popups, URL='/', Email='@')
        val commaId = controller.state.bottomKeys.first { it.role == BottomKeyRole.COMMA }.id
        controller.selectBottomKey(commaId)
        controller.setBottomContext(BottomRowContext.NORMAL)
        controller.assignCharacter("-")
        controller.setSelectedBottomKeyWidth(1.4f)

        val editedComma = controller.state.bottomKeys.first { it.role == BottomKeyRole.COMMA }
        assertEquals("-", editedComma.configFor(BottomRowContext.NORMAL).label)
        assertFalse(editedComma.configFor(BottomRowContext.NORMAL).popupsEdited)
        assertEquals("/", editedComma.configFor(BottomRowContext.URL).label)
        assertEquals("@", editedComma.configFor(BottomRowContext.EMAIL).label)
        assertEquals(1.4f, editedComma.width)

        // Verify Undo / Redo on bottom-row edits
        assertTrue(controller.undo())
        assertEquals(1.0f, controller.state.bottomKeys.first { it.role == BottomKeyRole.COMMA }.width)
        assertTrue(controller.redo())
        assertEquals(1.4f, controller.state.bottomKeys.first { it.role == BottomKeyRole.COMMA }.width)

        // 2. Select Period -> in URL context ONLY, remove '.org' and add '.eg' (Normal & Email untouched!)
        val periodId = controller.state.bottomKeys.first { it.role == BottomKeyRole.PERIOD }.id
        controller.selectBottomKey(periodId)
        controller.setBottomContext(BottomRowContext.URL)
        val orgItem = controller.state.selectedBottomKey()!!.configFor(BottomRowContext.URL).popups.firstOrNull { it.label == ".org" }
        if (orgItem != null) {
            controller.removePopupFromSelectedBottomKey(orgItem.id)
        }
        assertTrue(controller.addPopupToSelectedBottomKey(".eg", VisualKeyType.PHRASE))

        val editedPeriod = controller.state.bottomKeys.first { it.role == BottomKeyRole.PERIOD }
        assertTrue(editedPeriod.configFor(BottomRowContext.URL).popupsEdited)
        assertFalse(editedPeriod.configFor(BottomRowContext.NORMAL).popupsEdited)
        assertFalse(editedPeriod.configFor(BottomRowContext.EMAIL).popupsEdited)

        // 3. Compile custom functional JSON and validate through REAL KeyboardLayoutSet across Normal / URL / Email!
        val compiledFunc = FunctionalLayoutSerializer.compileFunctionalJson(rawFunc, controller.state.bottomKeys)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledFunc, latinIME), "Compiled functional JSON must pass checkLayout")
        assertTrue(compiledFunc.contains("\"variation_selector\""))
        assertTrue(compiledFunc.contains("\"explicitPopup\":true"))

        val customFuncName = LayoutUtilsCustom.getLayoutName("phase3_test_func", LayoutType.FUNCTIONAL)
        val funcFile = LayoutUtilsCustom.getLayoutFile(customFuncName, LayoutType.FUNCTIONAL, latinIME)
        funcFile.writeText(compiledFunc)
        StudioRootOverrideHelper.persistRootOverrides(latinIME, Locale.US, controller.state, resolver.labelComma)
        LayoutUtilsCustom.onLayoutFileChanged()
        LayoutParser.clearCache()
        com.macboard.keyboard.keyboard.internal.keyboard_parser.clearCache()
        try {
            val customSubtype = enSubtype.toSettingsSubtype()
                .withLayout(LayoutType.FUNCTIONAL, customFuncName)
                .toAdditionalSubtype()
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype)

            // Normal EditorInfo
            val normalInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val normalKb = KeyboardLayoutSet.Builder(latinIME, normalInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val normalDash = normalKb.sortedKeys.firstOrNull { it.label == "-" }
            assertTrue(normalDash != null, "Normal bottom row should have '-' replacing comma")
            assertTrue(!normalDash.popupKeys.isNullOrEmpty(), "Normal '-' key must preserve comma smart popups")

            // URL EditorInfo
            val urlInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
            val urlKb = KeyboardLayoutSet.Builder(latinIME, urlInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            assertTrue(urlKb.sortedKeys.any { it.label == "/" }, "URL bottom row must keep '/' on comma slot")
            val urlPeriod = urlKb.sortedKeys.first { it.label == "." }
            val urlPeriodPopups = urlPeriod.popupKeys?.mapNotNull { it.mLabel }.orEmpty()
            assertTrue(".eg" in urlPeriodPopups, "URL period must include added '.eg', got $urlPeriodPopups")
            assertFalse(".org" in urlPeriodPopups, "URL period must NOT include removed '.org', got $urlPeriodPopups")

            // Email EditorInfo
            val emailInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            }
            val emailKb = KeyboardLayoutSet.Builder(latinIME, emailInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            assertTrue(emailKb.sortedKeys.any { it.label == "@" }, "Email bottom row must keep '@' on comma slot")
            val emailPeriod = emailKb.sortedKeys.first { it.label == "." }
            val emailPeriodPopups = emailPeriod.popupKeys?.mapNotNull { it.mLabel }.orEmpty()
            assertFalse(".eg" in emailPeriodPopups, "Email period must NOT be affected by URL popup edits")
        } finally {
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, Locale.US)
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
            com.macboard.keyboard.keyboard.internal.keyboard_parser.clearCache()
        }

        // 4. Reset context & reset key back to smart default
        controller.resetSelectedBottomContext()
        assertFalse(controller.state.bottomKeys.first { it.role == BottomKeyRole.PERIOD }.configFor(BottomRowContext.URL).popupsEdited)
        controller.selectBottomKey(commaId)
        controller.resetSelectedBottomKey()
        assertFalse(controller.state.hasBottomRowEdits())
    }

    @Test fun secondaryLayoutsSymbolsMoreSymbolsAndUrduShiftLayerRoundTrip() {
        // 1. Symbols round-trip
        val rawSymbols = LayoutUtils.getContent(LayoutType.SYMBOLS, "symbols", latinIME)
        val symController = VisualLayoutStudioController(VisualLayoutSerializer.loadFromLayout(rawSymbols, Locale.US))
        symController.assignCharacter("§")
        assertTrue(symController.addPopupToSelected("±", VisualKeyType.CHARACTER, VisualPopupSource.LAYOUT))
        val compiledSym = VisualLayoutSerializer.compileToHeliBoardJson(symController.state)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledSym, latinIME))
        val parsedSym = LayoutParser.parseJsonString(compiledSym, strict = true)
        assertEquals("§", parsedSym[0][0].compute(params)?.label)

        // 2. More Symbols round-trip
        val rawMore = LayoutUtils.getContent(LayoutType.MORE_SYMBOLS, "symbols_shifted", latinIME)
        val moreController = VisualLayoutStudioController(VisualLayoutSerializer.loadFromLayout(rawMore, Locale.US))
        moreController.assignCharacter("∞")
        val compiledMore = VisualLayoutSerializer.compileToHeliBoardJson(moreController.state)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledMore, latinIME))
        val parsedMore = LayoutParser.parseJsonString(compiledMore, strict = true)
        assertEquals("∞", parsedMore[0][0].compute(params)?.label)

        // 3. Urdu Shift layer editing (ShiftStateSelector)
        val rawUrdu = LayoutUtils.getContent(LayoutType.MAIN, "urdu", latinIME)
        val urduState = VisualLayoutSerializer.loadFromLayout(rawUrdu, "ur-PK".constructLocale())
        assertTrue(urduState.hasShiftLayer(), "urdu.json must detect explicit ShiftStateSelector layer")
        val urduController = VisualLayoutStudioController(urduState)
        val originalBaseLabel = urduController.state.rows[0].keys[0].label
        urduController.assignCharacter("★", shiftLayer = true)
        assertEquals(originalBaseLabel, urduController.state.rows[0].keys[0].label)
        assertEquals("★", urduController.state.rows[0].keys[0].shiftLabel)

        val compiledUrdu = VisualLayoutSerializer.compileToHeliBoardJson(urduController.state)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledUrdu, latinIME))
        val parsedUrdu = LayoutParser.parseJsonString(compiledUrdu, strict = true)
        assertTrue(parsedUrdu[0][0] is ShiftStateSelector)
        val shiftedParams = KeyboardParams().apply {
            mId = KeyboardLayoutSet.getFakeKeyboardId(KeyboardId.ELEMENT_ALPHABET_MANUAL_SHIFTED)
        }
        assertEquals(originalBaseLabel, parsedUrdu[0][0].compute(params)?.label)
        assertEquals("★", parsedUrdu[0][0].compute(shiftedParams)?.label)
    }

    @Test fun functionalRow0AndRow1FidelityAcrossPagesAndSubtypes() {
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)

        // English (qwerty): has Shift key on Main
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first()
        val enResolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype.toSettingsSubtype())
        assertFalse(enResolver.hasNoShiftKey, "English qwerty must show Shift key on Main")
        assertEquals("$", enResolver.currencySymbol)

        // Arabic (arabic): has NoShiftKey -> Shift omitted on Main, Delete kept!
        val arLocale = "ar".constructLocale()
        val arSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(arLocale).first { it.mainLayoutName() == "arabic" }
        val arResolver = PopupSourceResolver.create(latinIME, arLocale, arSubtype.toSettingsSubtype())
        assertTrue(arResolver.hasNoShiftKey, "Arabic must omit Shift key on Main")
        assertTrue(arResolver.currencySymbol != "$$$", "Currency symbol must be resolved, not literal $$$")

        val funcKeys = FunctionalLayoutSerializer.loadBottomRow(rawFunc, enResolver)
        val shiftSide = funcKeys.firstOrNull { it.functionalRow == 0 && it.role == BottomKeyRole.SHIFT_SIDE }
        val deleteSide = funcKeys.firstOrNull { it.functionalRow == 0 && it.role == BottomKeyRole.DELETE_SIDE }
        val symbolAlpha = funcKeys.firstOrNull { it.functionalRow == 1 && it.role == BottomKeyRole.SYMBOL_ALPHA }
        assertTrue(shiftSide != null && deleteSide != null && symbolAlpha != null)

        // Verify page-aware display labels (Main vs Symbols vs More Symbols vs D-Pad)
        assertEquals("= \\ <", shiftSide.displayCapLabel(BottomRowContext.NORMAL, StudioPage.SYMBOLS, enResolver))
        assertEquals("?123", shiftSide.displayCapLabel(BottomRowContext.NORMAL, StudioPage.MORE_SYMBOLS, enResolver))
        assertEquals("?123", symbolAlpha.displayCapLabel(BottomRowContext.NORMAL, StudioPage.MAIN, enResolver))
        assertEquals("ABC", symbolAlpha.displayCapLabel(BottomRowContext.NORMAL, StudioPage.SYMBOLS, enResolver))
        assertEquals("ABC", symbolAlpha.displayCapLabel(BottomRowContext.NORMAL, StudioPage.MORE_SYMBOLS, enResolver))
        assertEquals("ABC", symbolAlpha.displayCapLabel(BottomRowContext.NORMAL, StudioPage.DPAD, enResolver))

        // Verify editing Delete side key width compiles into Row 0 while preserving middle placeholder
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val controller = VisualLayoutStudioController(
            VisualLayoutSerializer.loadFromLayout(rawMain, Locale.US, enResolver, funcKeys),
            enResolver,
        )
        controller.selectBottomKey(deleteSide.id)
        controller.setSelectedBottomKeyWidth(2.0f)
        val compiledFunc = FunctionalLayoutSerializer.compileFunctionalJson(rawFunc, controller.state.bottomKeys)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledFunc, latinIME))
        val parsedRows = LayoutParser.parseJsonString(compiledFunc, strict = true)
        assertEquals(2, parsedRows.size)
        val computedRow0 = parsedRows[0].mapNotNull { it.compute(params) }
        assertEquals(3, computedRow0.size) // shift, placeholder, delete for ELEMENT_ALPHABET
        val compiledDelete = computedRow0[2]
        assertTrue(abs(compiledDelete.width - 0.2f) < 0.001f, "Expected Delete width 0.2f, got ${compiledDelete.width}")
    }

    @Test fun placeholderKeyCompilesAndParsesAsNativeSpacer() {
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val controller = VisualLayoutStudioController(VisualLayoutSerializer.loadFromLayout(rawMain, Locale.US))
        val placeholderPreset = StudioToolPresets.byJsonLabel(StudioToolPresets.PLACEHOLDER_LABEL)!!

        // Insert a key and assign Placeholder with fine width 0.4x
        assertTrue(controller.addKeyAfterSelected())
        controller.assignTool(placeholderPreset)
        controller.setSelectedKeyWidth(0.4f)

        val selected = controller.state.selectedKey()!!
        assertEquals(VisualKeyType.PLACEHOLDER, selected.keyType)
        assertEquals(0.4f, selected.width)

        val compiled = VisualLayoutSerializer.compileToHeliBoardJson(controller.state)
        assertTrue(compiled.contains("\"type\":\"placeholder\""), "Compiled JSON must contain native placeholder type")
        assertTrue(compiled.contains("\"width\":0.04"), "Compiled JSON must contain width 0.04 for 0.4x spacer")
        assertTrue(LayoutUtilsCustom.checkLayout(compiled, latinIME), "Layout with Placeholder spacer must pass checkLayout")

        // Verify real LayoutParser + KeyParams builds a spacer with exact width 0.04f
        val parsedRows = LayoutParser.parseJsonString(compiled, strict = true)
        val spacerKeyParams = parsedRows[0][1].compute(params)!!.toKeyParams(params)
        assertTrue(spacerKeyParams.isSpacer, "Compiled placeholder must produce a real KeyParams spacer")
        assertTrue(abs(spacerKeyParams.mWidth - 0.04f) < 0.001f)

        // Verify round-trip reload preserves VisualKeyType.PLACEHOLDER and 0.4f width
        val reloaded = VisualLayoutSerializer.loadFromLayout(compiled, Locale.US)
        assertEquals(VisualKeyType.PLACEHOLDER, reloaded.rows[0].keys[1].keyType)
        assertEquals(0.4f, reloaded.rows[0].keys[1].width)
    }

    @Test fun allSecondaryKeyboardPagesRoundTripCleanly() {
        val secondaryLayouts = listOf(
            LayoutType.NUMBER_ROW to "number_row_basic",
            LayoutType.NUMBER to "number",
            LayoutType.NUMPAD to "numpad",
            LayoutType.PHONE to "phone",
            LayoutType.PHONE_SYMBOLS to "phone_symbols",
            LayoutType.DPAD to "dpad",
        )
        for ((type, layoutName) in secondaryLayouts) {
            val raw = LayoutUtils.getContent(type, layoutName, latinIME)
            val initial = VisualLayoutSerializer.loadFromLayout(raw, Locale.US)
            assertTrue(initial.rows.isNotEmpty(), "$type/$layoutName should load non-empty rows")
            val controller = VisualLayoutStudioController(initial)
            // Edit first key width slightly and verify clean compilation + strict JSON parsing
            controller.setSelectedKeyWidth(1.2f)
            val compiled = VisualLayoutSerializer.compileToHeliBoardJson(controller.state)
            assertTrue(LayoutUtilsCustom.checkLayout(compiled, latinIME), "$type/$layoutName compiled JSON must pass checkLayout")
            val parsed = LayoutParser.parseJsonString(compiled, strict = true)
            assertEquals(initial.rows.size, parsed.size, "$type/$layoutName row count must round-trip")
        }
    }

    @Test fun bottomRowReorderAddDeleteAndRealParserVerification() {
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype.toSettingsSubtype())
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)

        val funcKeys = FunctionalLayoutSerializer.loadBottomRow(rawFunc, resolver)
        val controller = VisualLayoutStudioController(
            VisualLayoutSerializer.loadFromLayout(rawMain, Locale.US, resolver, funcKeys),
            resolver,
        )
        assertFalse(controller.isBottomRowDirty)

        // 1. Reorder: move Period before Space (preserve its Normal/URL/Email contexts!)
        val row1Initial = controller.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
        val periodKey = row1Initial.first { it.role == BottomKeyRole.PERIOD }
        val spaceIdx = row1Initial.indexOfFirst { it.role == BottomKeyRole.SPACE }
        assertTrue(controller.moveBottomKeyTo(periodKey.id, spaceIdx))
        assertTrue(controller.isBottomRowDirty)

        val row1AfterMove = controller.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
        val newPeriodIdx = row1AfterMove.indexOfFirst { it.role == BottomKeyRole.PERIOD }
        val newSpaceIdx = row1AfterMove.indexOfFirst { it.role == BottomKeyRole.SPACE }
        assertTrue(newPeriodIdx < newSpaceIdx, "Period should now be before Space ($newPeriodIdx < $newSpaceIdx)")
        assertTrue(row1AfterMove[newPeriodIdx].supportsContexts, "Reordered Period must preserve Normal/URL/Email contexts")

        // 2. Delete Comma via deleteSelectedBottomKey, verify Undo/Redo restores and re-deletes it
        val commaKey = row1AfterMove.first { it.role == BottomKeyRole.COMMA }
        controller.selectBottomKey(commaKey.id)
        assertTrue(controller.deleteSelectedBottomKey())
        assertTrue(controller.state.bottomKeys.none { it.role == BottomKeyRole.COMMA })
        assertTrue(controller.undo())
        assertTrue(controller.state.bottomKeys.any { it.role == BottomKeyRole.COMMA })
        assertTrue(controller.redo())
        assertTrue(controller.state.bottomKeys.none { it.role == BottomKeyRole.COMMA })

        // 3. Add a Clipboard tool key + a Placeholder spacer (0.5x) via +Key
        val spaceKey = controller.state.bottomKeys.first { it.functionalRow == 1 && it.role == BottomKeyRole.SPACE }
        controller.selectBottomKey(spaceKey.id)
        assertTrue(controller.addBottomKeyAfterSelected())
        controller.assignTool(StudioToolPresets.byJsonLabel("clipboard")!!)
        assertTrue(controller.addBottomKeyAfterSelected())
        controller.assignTool(StudioToolPresets.byJsonLabel(StudioToolPresets.PLACEHOLDER_LABEL)!!)
        controller.setSelectedBottomKeyWidth(0.5f)

        // 4. Compile & verify through REAL KeyboardLayoutSet across Normal, URI, and EMAIL_ADDRESS
        val compiledFunc = FunctionalLayoutSerializer.compileFunctionalJson(rawFunc, controller.state.bottomKeys)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledFunc, latinIME), "Compiled reordered functional JSON must pass checkLayout")
        assertTrue(compiledFunc.contains("\"type\":\"placeholder\""), "Bottom row must include added Placeholder spacer")
        assertTrue(compiledFunc.contains("\"label\":\"clipboard\""), "Bottom row must include added Clipboard key")

        // Verify round-trip reload preserves order + added Placeholder & Clipboard
        val reloadedFunc = FunctionalLayoutSerializer.loadBottomRow(compiledFunc, resolver)
        val reloadedRow1 = reloadedFunc.filter { it.functionalRow == 1 }
        assertTrue(reloadedRow1.indexOfFirst { it.role == BottomKeyRole.PERIOD } < reloadedRow1.indexOfFirst { it.role == BottomKeyRole.SPACE })
        assertTrue(reloadedRow1.any { it.configFor(BottomRowContext.NORMAL).label == "clipboard" })
        assertTrue(reloadedRow1.any { it.configFor(BottomRowContext.NORMAL).keyType == VisualKeyType.PLACEHOLDER })

        val customFuncName = LayoutUtilsCustom.getLayoutName("phase3_reorder_func", LayoutType.FUNCTIONAL)
        val funcFile = LayoutUtilsCustom.getLayoutFile(customFuncName, LayoutType.FUNCTIONAL, latinIME)
        funcFile.writeText(compiledFunc)
        LayoutUtilsCustom.onLayoutFileChanged()
        LayoutParser.clearCache()
        try {
            val customSubtype = enSubtype.toSettingsSubtype()
                .withLayout(LayoutType.FUNCTIONAL, customFuncName)
                .toAdditionalSubtype()
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype)

            val inputTypes = listOf(
                android.text.InputType.TYPE_CLASS_TEXT,
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI,
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            )
            for (inputTypeVal in inputTypes) {
                val info = android.view.inputmethod.EditorInfo().apply { inputType = inputTypeVal }
                val kb = KeyboardLayoutSet.Builder(latinIME, info)
                    .setKeyboardGeometry(1080, 600)
                    .setSubtype(richSubtype)
                    .build()
                    .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
                val period = kb.sortedKeys.first { it.label == "." }
                val space = kb.sortedKeys.first { it.code == com.macboard.keyboard.latin.common.Constants.CODE_SPACE }
                assertTrue(period.x < space.x, "Reordered Period must be positioned left of Space (inputType=$inputTypeVal)")
                assertTrue(kb.sortedKeys.any { it.code == KeyCode.CLIPBOARD }, "Added Clipboard key must exist on bottom row")
                assertFalse(kb.sortedKeys.any { it.label == "," }, "Deleted Comma key must not appear on bottom row")
            }
        } finally {
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }

        // 5. Guard against deleting the very last remaining visible Row 1 key
        while (controller.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).size > 1) {
            val firstRow1 = controller.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).first()
            controller.selectBottomKey(firstRow1.id)
            assertTrue(controller.deleteSelectedBottomKey())
        }
        val lastRemaining = controller.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).first()
        controller.selectBottomKey(lastRemaining.id)
        assertFalse(controller.deleteSelectedBottomKey(), "Must refuse deleting the last remaining bottom-row key")
        assertEquals(1, controller.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).size)
    }

    @Test fun perLayoutDirtyTrackingNumpadLandscapeAndSelectiveBinding() {
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)
        val rawSym = LayoutUtils.getContent(LayoutType.SYMBOLS, "symbols", latinIME)
        val rawMore = LayoutUtils.getContent(LayoutType.MORE_SYMBOLS, "symbols_shifted", latinIME)
        val rawNumpadLand = LayoutUtils.getContent(LayoutType.NUMPAD_LANDSCAPE, "numpad_landscape", latinIME)
        val rawDpad = LayoutUtils.getContent(LayoutType.DPAD, "dpad", latinIME)

        val mainCtrl = VisualLayoutStudioController(
            VisualLayoutSerializer.loadFromLayout(rawMain, Locale.US, resolver, FunctionalLayoutSerializer.loadBottomRow(rawFunc, resolver)),
            resolver,
        )
        val secondaryCtrls = mapOf(
            LayoutType.SYMBOLS to VisualLayoutStudioController(VisualLayoutSerializer.loadFromLayout(rawSym, Locale.US)),
            LayoutType.MORE_SYMBOLS to VisualLayoutStudioController(VisualLayoutSerializer.loadFromLayout(rawMore, Locale.US)),
            LayoutType.NUMPAD_LANDSCAPE to VisualLayoutStudioController(VisualLayoutSerializer.loadFromLayout(rawNumpadLand, Locale.US)),
            LayoutType.DPAD to VisualLayoutStudioController(VisualLayoutSerializer.loadFromLayout(rawDpad, Locale.US)),
        )

        // Initially nothing is dirty
        assertEquals(emptySet(), StudioDirtyTracker.dirtyLayoutTypes(mainCtrl, secondaryCtrls))

        // 1. Edit ONLY More Symbols -> ONLY MORE_SYMBOLS is dirty
        secondaryCtrls[LayoutType.MORE_SYMBOLS]!!.assignCharacter("§")
        assertEquals(setOf(LayoutType.MORE_SYMBOLS), StudioDirtyTracker.dirtyLayoutTypes(mainCtrl, secondaryCtrls))
        // Undo More Symbols -> back to clean
        assertTrue(secondaryCtrls[LayoutType.MORE_SYMBOLS]!!.undo())
        assertEquals(emptySet(), StudioDirtyTracker.dirtyLayoutTypes(mainCtrl, secondaryCtrls))

        // 2. Edit ONLY a Bottom Functional Row key -> ONLY FUNCTIONAL is dirty (MAIN, SYMBOLS, DPAD stay clean!)
        val commaId = mainCtrl.state.bottomKeys.first { it.functionalRow == 1 && it.role == BottomKeyRole.COMMA }.id
        mainCtrl.selectBottomKey(commaId)
        mainCtrl.assignCharacter("-")
        assertEquals(setOf(LayoutType.FUNCTIONAL), StudioDirtyTracker.dirtyLayoutTypes(mainCtrl, secondaryCtrls))
        assertFalse(mainCtrl.isMainDirty)
        assertFalse(secondaryCtrls[LayoutType.SYMBOLS]!!.isDirty)
        assertFalse(secondaryCtrls[LayoutType.DPAD]!!.isDirty)

        // 3. Edit Numpad (landscape) -> loads, edits, compiles, validates, and parses cleanly
        val numpadLandCtrl = secondaryCtrls[LayoutType.NUMPAD_LANDSCAPE]!!
        numpadLandCtrl.setSelectedKeyWidth(1.3f)
        assertEquals(
            setOf(LayoutType.FUNCTIONAL, LayoutType.NUMPAD_LANDSCAPE),
            StudioDirtyTracker.dirtyLayoutTypes(mainCtrl, secondaryCtrls),
        )
        val compiledNumpadLand = VisualLayoutSerializer.compileToHeliBoardJson(numpadLandCtrl.state)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledNumpadLand, latinIME), "Compiled numpad_landscape JSON must pass checkLayout")
        val parsedNumpadLand = LayoutParser.parseJsonString(compiledNumpadLand, strict = true)
        assertEquals(numpadLandCtrl.state.rows.size, parsedNumpadLand.size)

        // 4. Selective subtype binding updates ONLY the modified slot(s), leaving unmodified slots untouched
        val customMoreName = LayoutUtilsCustom.getLayoutName("my_more_only", LayoutType.MORE_SYMBOLS)
        val updatedSubtype = enSubtype.withLayout(LayoutType.MORE_SYMBOLS, customMoreName)
        assertEquals(customMoreName, updatedSubtype.layoutName(LayoutType.MORE_SYMBOLS))
        assertEquals(enSubtype.layoutName(LayoutType.MAIN), updatedSubtype.layoutName(LayoutType.MAIN))
        assertEquals(enSubtype.layoutName(LayoutType.FUNCTIONAL), updatedSubtype.layoutName(LayoutType.FUNCTIONAL))
        assertEquals(enSubtype.layoutName(LayoutType.SYMBOLS), updatedSubtype.layoutName(LayoutType.SYMBOLS))
    }

    @Test fun inStudioCodeApplyPaletteDropAndPresetSwitchingWorkCleanly() {
        val arLocale = Locale("ar")
        val arSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(arLocale).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, arLocale, arSubtype)
        val rawArabic = LayoutUtils.getContent(LayoutType.MAIN, "arabic", latinIME)
        val rawHijai = LayoutUtils.getContent(LayoutType.MAIN, "arabic_hijai", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys_arabic", latinIME)

        val mainCtrl = VisualLayoutStudioController(
            VisualLayoutSerializer.loadFromLayout(
                rawArabic,
                arLocale,
                resolver,
                FunctionalLayoutSerializer.loadBottomRow(rawFunc, resolver),
                baseLayoutName = "arabic",
            ),
            resolver,
        )

        // 1. Preset switching via active page chip dropdown (arabic -> arabic_hijai)
        val hijaiState = VisualLayoutSerializer.loadFromLayout(
            rawHijai, arLocale, resolver, baseLayoutName = "arabic_hijai"
        )
        assertTrue(mainCtrl.switchBaseLayout("arabic_hijai", hijaiState.rows))
        assertEquals("arabic_hijai", mainCtrl.selectedBaseLayoutName)
        assertTrue(mainCtrl.hasSwitchedBaseLayout, "Switching preset must set hasSwitchedBaseLayout")
        assertFalse(mainCtrl.hasContentEdits, "Unmodified preset switch must NOT mark hasContentEdits (Smart Save binds directly)")
        assertTrue(mainCtrl.isMainDirty, "Main must be dirty so Save binds the newly selected preset")
        assertFalse(mainCtrl.isBottomRowDirty, "Switching Main preset must not dirty Functional")

        // Editing after switching flips hasContentEdits -> true (Save will compile a custom file)
        mainCtrl.assignCharacter("پ")
        assertTrue(mainCtrl.hasContentEdits, "Editing after preset switch must set hasContentEdits = true")

        // Undo reverts the edit (back to unmodified arabic_hijai) and second Undo reverts back to arabic
        assertTrue(mainCtrl.undo())
        assertFalse(mainCtrl.hasContentEdits)
        assertTrue(mainCtrl.hasSwitchedBaseLayout)
        assertTrue(mainCtrl.undo())
        assertEquals("arabic", mainCtrl.selectedBaseLayoutName)
        assertFalse(mainCtrl.isMainDirty)

        // 2. Direct Palette-to-Keyboard drag-and-drop insertion into a content row
        val row0Before = mainCtrl.state.rows[0].keys.size
        val emojiDrop = PaletteDragItem(label = "🔥", keyType = VisualKeyType.EMOJI)
        assertTrue(mainCtrl.insertFromPalette(rowIndex = 0, insertIndex = 2, item = emojiDrop))
        assertEquals(row0Before + 1, mainCtrl.state.rows[0].keys.size)
        assertEquals("🔥", mainCtrl.state.rows[0].keys[2].label)
        assertEquals(mainCtrl.state.rows[0].keys[2].id, mainCtrl.state.selectedKeyId)
        assertTrue(mainCtrl.isMainDirty)
        assertFalse(mainCtrl.isBottomRowDirty, "Content-row palette drop must NOT dirty Functional")
        assertTrue(mainCtrl.undo())
        assertEquals(row0Before, mainCtrl.state.rows[0].keys.size)
        assertFalse(mainCtrl.isMainDirty)

        // 3. Direct Palette-to-Keyboard drag-and-drop insertion into Bottom Functional Row
        val row1Before = mainCtrl.state.bottomKeys.count { it.functionalRow == 1 }
        val toolDrop = PaletteDragItem(label = "clipboard", keyType = VisualKeyType.ACTION, keyCode = KeyCode.CLIPBOARD)
        assertTrue(mainCtrl.insertBottomFromPalette(insertRow1Index = 1, item = toolDrop))
        val row1After = mainCtrl.state.bottomKeys.filter { it.functionalRow == 1 }
        assertEquals(row1Before + 1, row1After.size)
        assertEquals("clipboard", row1After[1].configFor(BottomRowContext.NORMAL).label)
        assertFalse(mainCtrl.isMainDirty, "Bottom-row palette drop must NOT dirty Main")
        assertTrue(mainCtrl.isBottomRowDirty, "Bottom-row palette drop must mark ONLY Functional dirty")
        assertTrue(mainCtrl.undo())
        assertEquals(row1Before, mainCtrl.state.bottomKeys.count { it.functionalRow == 1 })
        assertFalse(mainCtrl.isBottomRowDirty)

        // 4. In-Studio Code Editor (`</>` -> Apply) re-parses JSON directly into live visual state + Undo/Redo
        val editedJson = """
            [
              [{"label":"ض"},{"label":"ص"},{"label":"ث"},{"label":"⭐"}],
              [{"label":"ش"},{"label":"س"},{"label":"ي"}]
            ]
        """.trimIndent()
        assertTrue(LayoutUtilsCustom.checkLayout(editedJson, latinIME))
        val reparsed = VisualLayoutSerializer.loadFromLayout(
            editedJson, arLocale, resolver, baseLayoutName = mainCtrl.selectedBaseLayoutName
        )
        assertTrue(mainCtrl.applyParsedRows(reparsed.rows))
        assertEquals(2, mainCtrl.state.rows.size)
        assertEquals("⭐", mainCtrl.state.rows[0].keys[3].label)
        assertTrue(mainCtrl.hasContentEdits)
        assertTrue(mainCtrl.undo())
        assertFalse(mainCtrl.hasContentEdits)

        // And Functional JSON Apply re-parses bottom keys cleanly
        val compiledFunc = FunctionalLayoutSerializer.compileFunctionalJson(rawFunc, mainCtrl.state.bottomKeys)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledFunc, latinIME))
        val reparsedFunc = FunctionalLayoutSerializer.loadBottomRow(compiledFunc, resolver)
        assertTrue(mainCtrl.applyParsedFunctionalKeys(reparsedFunc))
        assertTrue(mainCtrl.canUndo)
    }

    @Test fun widthRoundTripAndPerModeBottomRowIsolationWorkEndToEnd() {
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)

        val (row0, byMode) = FunctionalLayoutSerializer.loadBottomRowsByMode(rawFunc, resolver)

        // 1. Symbols bottom row MUST include 1234 (Numpad) and D-Pad, while Main does NOT
        val alphaRow1 = byMode[FunctionalRowMode.ALPHABET].orEmpty()
        val symRow1 = byMode[FunctionalRowMode.SYMBOLS].orEmpty()
        assertFalse(alphaRow1.any { it.role == BottomKeyRole.NUMPAD }, "Main bottom row must not contain Numpad")
        assertFalse(alphaRow1.any { it.role == BottomKeyRole.DPAD }, "Main bottom row must not contain D-Pad")
        assertTrue(symRow1.any { it.role == BottomKeyRole.NUMPAD }, "Symbols bottom row must contain 1234 Numpad")
        assertTrue(symRow1.any { it.role == BottomKeyRole.DPAD }, "Symbols bottom row must contain D-Pad")

        val initial = VisualLayoutSerializer.loadFromLayout(
            rawMain,
            Locale.US,
            resolver,
            bottomKeys = row0 + alphaRow1,
            baseLayoutName = "qwerty",
            bottomKeysByMode = byMode,
        )
        val ctrl = VisualLayoutStudioController(initial, resolver)

        // 2. Resize a Main key to 1.7x, and on Main bottom row resize Comma to 1.5x, Period to 1.6x, and insert Clipboard
        val firstMainKeyId = ctrl.state.rows[0].keys[0].id
        ctrl.selectKey(firstMainKeyId)
        ctrl.setSelectedKeyWidth(1.7f)

        val commaId = ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.COMMA }.id
        ctrl.selectBottomKey(commaId)
        ctrl.setSelectedBottomKeyWidth(1.5f)

        val periodId = ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.PERIOD }.id
        ctrl.selectBottomKey(periodId)
        ctrl.setSelectedBottomKeyWidth(1.6f)
        assertTrue(ctrl.insertBottomFromPalette(1, PaletteDragItem("clipboard", VisualKeyType.ACTION, KeyCode.CLIPBOARD)))

        // Symbols bottom row must remain 100% untouched in controller
        val symRowAfterAlphaEdit = ctrl.state.row1FunctionalKeys(FunctionalRowMode.SYMBOLS)
        assertEquals(symRow1.size, symRowAfterAlphaEdit.size)
        assertTrue(symRowAfterAlphaEdit.any { it.role == BottomKeyRole.NUMPAD })
        assertTrue(symRowAfterAlphaEdit.any { it.role == BottomKeyRole.DPAD })
        assertEquals(1.0f, symRowAfterAlphaEdit.first { it.role == BottomKeyRole.PERIOD }.width, 0.001f)
        assertEquals(1.0f, symRowAfterAlphaEdit.first { it.role == BottomKeyRole.COMMA }.width, 0.001f)

        // 3. Compile both Main & Functional JSON and verify 100% width & mode round-trip on re-open
        val compiledMain = VisualLayoutSerializer.compileToHeliBoardJson(ctrl.state)
        val compiledFunc = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
            rawFunc,
            ctrl.state.row0FunctionalKeys(),
            ctrl.state.effectiveBottomKeysByMode(),
        )
        assertTrue(LayoutUtilsCustom.checkLayout(compiledMain, latinIME), "Compiled main JSON must pass checkLayout")
        assertTrue(LayoutUtilsCustom.checkLayout(compiledFunc, latinIME), "Compiled per-mode functional JSON must pass checkLayout")

        val (reloadedRow0, reloadedByMode) = FunctionalLayoutSerializer.loadBottomRowsByMode(compiledFunc, resolver)
        val reloadedMain = VisualLayoutSerializer.loadFromLayout(
            compiledMain,
            Locale.US,
            resolver,
            bottomKeys = reloadedRow0 + reloadedByMode[FunctionalRowMode.ALPHABET].orEmpty(),
            baseLayoutName = "custom_main",
            bottomKeysByMode = reloadedByMode,
        )
        assertEquals(1.7f, reloadedMain.rows[0].keys[0].width, 0.001f)
        val reloadedAlpha = reloadedByMode[FunctionalRowMode.ALPHABET].orEmpty()
        assertEquals(1.5f, reloadedAlpha.first { it.role == BottomKeyRole.COMMA }.width, 0.001f)
        assertEquals(1.6f, reloadedAlpha.first { it.role == BottomKeyRole.PERIOD }.width, 0.001f)
        assertTrue(reloadedAlpha.any { it.configFor(BottomRowContext.NORMAL).label == "clipboard" })

        val reloadedSym = reloadedByMode[FunctionalRowMode.SYMBOLS].orEmpty()
        assertTrue(reloadedSym.any { it.role == BottomKeyRole.NUMPAD })
        assertTrue(reloadedSym.any { it.role == BottomKeyRole.DPAD })
        assertEquals(1.0f, reloadedSym.first { it.role == BottomKeyRole.COMMA }.width, 0.001f)
        assertEquals(1.0f, reloadedSym.first { it.role == BottomKeyRole.PERIOD }.width, 0.001f)
        assertFalse(reloadedSym.any { it.configFor(BottomRowContext.NORMAL).label == "clipboard" })

        // Re-opening saved layout must start clean (not falsely dirty!)
        val reopenedCtrl = VisualLayoutStudioController(reloadedMain, resolver)
        assertFalse(reopenedCtrl.isDirty, "Freshly re-opened saved layout must start clean")
        assertFalse(reopenedCtrl.isBottomRowDirty, "Freshly re-opened saved functional layout must start clean")

        // 4. Parse through real KeyboardLayoutSet for both ELEMENT_ALPHABET and ELEMENT_SYMBOLS
        val funcCustomName = LayoutUtilsCustom.getLayoutName("test_per_mode_func", LayoutType.FUNCTIONAL)
        val funcFile = LayoutUtilsCustom.getLayoutFile(funcCustomName, LayoutType.FUNCTIONAL, latinIME)
        try {
            funcFile.parentFile?.mkdirs()
            funcFile.writeText(compiledFunc)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype = enSubtype.withLayout(LayoutType.FUNCTIONAL, funcCustomName)
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(
                customSubtype.toAdditionalSubtype()
            )
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()

            val alphaKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            assertTrue(alphaKb.sortedKeys.any { it.code == KeyCode.CLIPBOARD }, "Main keyboard must have added Clipboard key")
            assertFalse(alphaKb.sortedKeys.any { it.code == KeyCode.NUMPAD }, "Main keyboard must not have Symbols Numpad key")

            val symKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_SYMBOLS)
            assertTrue(symKb.sortedKeys.any { it.code == KeyCode.NUMPAD }, "Symbols keyboard must still have 1234 Numpad key")
            assertTrue(symKb.sortedKeys.any { it.code == KeyCode.DPAD }, "Symbols keyboard must still have D-Pad key")
            assertFalse(symKb.sortedKeys.any { it.code == KeyCode.CLIPBOARD }, "Main's Clipboard key must NOT leak into Symbols")
        } finally {
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }
    }

    @Test fun studioMatchesRealKeyboardAcrossAllPagesForArAndEnUs() {
        val localesToTest = listOf(Locale("ar"), Locale.US)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)

        val pagesAndElements = listOf(
            StudioPage.MAIN to KeyboardId.ELEMENT_ALPHABET,
            StudioPage.SYMBOLS to KeyboardId.ELEMENT_SYMBOLS,
            StudioPage.MORE_SYMBOLS to KeyboardId.ELEMENT_SYMBOLS_SHIFTED,
            StudioPage.DPAD to KeyboardId.ELEMENT_DPAD,
            StudioPage.NUMBER to KeyboardId.ELEMENT_NUMBER,
            StudioPage.NUMPAD to KeyboardId.ELEMENT_NUMPAD,
            StudioPage.PHONE to KeyboardId.ELEMENT_PHONE,
            StudioPage.PHONE_SYMBOLS to KeyboardId.ELEMENT_PHONE_SYMBOLS,
        )

        for (loc in localesToTest) {
            val subtype = com.macboard.keyboard.latin.utils.SubtypeSettings
                .getResourceSubtypesForLocale(loc).first().toSettingsSubtype()
            val resolver = PopupSourceResolver.create(latinIME, loc, subtype)
            val hasNoShiftKey = resolver.hasNoShiftKey
            val (row0, byMode) = FunctionalLayoutSerializer.loadBottomRowsByMode(rawFunc, resolver)

            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(subtype.toAdditionalSubtype())
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()

            for ((page, elementId) in pagesAndElements) {
                val layoutType = page.toLayoutType()
                val layoutName = subtype.layoutName(layoutType)
                    ?: com.macboard.keyboard.latin.settings.Settings.readDefaultLayoutName(
                        layoutType,
                        com.macboard.keyboard.latin.utils.DeviceProtectedUtils.getSharedPreferences(latinIME),
                    )
                val rawContent = if (layoutType == LayoutType.MAIN) {
                    LayoutUtils.getContentWithPlus(layoutName, loc, latinIME)
                } else {
                    LayoutUtils.getContent(layoutType, layoutName, latinIME)
                }

                val state = VisualLayoutSerializer.loadFromLayout(
                    rawContent,
                    loc,
                    if (layoutType == LayoutType.MAIN) resolver else null,
                    baseLayoutName = layoutName,
                )
                val funcKeysForPage = row0 + byMode[page.functionalRowMode()].orEmpty()
                val plan = StudioCanvasRowPlan.build(state, funcKeysForPage, page, hasNoShiftKey)

                val realKb = layoutSet.getKeyboard(elementId)
                // Group real non-spacer keys by Y coordinate to get exact real rows & key counts
                val realRows = realKb.sortedKeys
                    .filter { !it.isSpacer }
                    .groupBy { it.y }
                    .toSortedMap()
                    .values
                    .toList()

                assertEquals(
                    realRows.size,
                    plan.totalVisualRowCount,
                    "Row count mismatch for locale=$loc page=$page (real=${realRows.size}, studio=${plan.totalVisualRowCount})",
                )
                for (rIdx in realRows.indices) {
                    assertEquals(
                        realRows[rIdx].size,
                        plan.keyCountInVisualRow(rIdx),
                        "Key count mismatch for locale=$loc page=$page row=$rIdx",
                    )
                }

                // Detailed assertions on More Symbols (exact 4-row layout, resolved $$$1..4, zero raw ! hints)
                if (page == StudioPage.MORE_SYMBOLS) {
                    assertEquals(4, plan.totalVisualRowCount, "More Symbols must be exactly 4 rows ($loc)")
                    assertEquals(10, plan.keyCountInVisualRow(0))
                    assertEquals(9, plan.keyCountInVisualRow(1))
                    assertEquals(9, plan.keyCountInVisualRow(2))
                    assertEquals(5, plan.keyCountInVisualRow(3))

                    // Row 1 currency placeholders $$$1..$$$4 must resolve to real symbols (zero $$$ literals)
                    val row1Caps = plan.contentRows[1].keys.map { it.displayCapLabel(false, resolver.currencySymbol, resolver) }
                    assertTrue(row1Caps.none { it.contains("$$$") }, "No literal $$$ allowed in More Symbols Row 1: $row1Caps")
                    assertTrue("£" in row1Caps && "¢" in row1Caps && "€" in row1Caps && "¥" in row1Caps, "Expected £ ¢ € ¥ in Row 1: $row1Caps")

                    // Row 3 (bottom row) must be [ABC/أ‌ب‌ج, <, Space, >, Enter] with zero raw '!' hints
                    val bottomMerged = plan.bottomSlots.filterIsInstance<StudioBottomSlot.MergedContent>()
                    assertEquals(listOf("<", ">"), bottomMerged.map { it.key.label })
                    bottomMerged.forEach { slot ->
                        val hint = slot.key.popups.primaryHintLabel(resolver.currencySymbol, resolver)
                        assertTrue(hint == null || !hint.startsWith("!"), "Raw '!' directive leaked into hint of ${slot.key.label}: $hint")
                    }

                    // Action/Enter key must NOT show 'Clip' action text as a corner hint
                    val actionSlot = plan.bottomSlots.filterIsInstance<StudioBottomSlot.Functional>()
                        .first { it.key.role == BottomKeyRole.ACTION }
                    assertEquals(null, actionSlot.key.configFor(BottomRowContext.NORMAL).primaryHintLabel())
                }
            }
        }
    }

    @Test fun crossRowDraggingAndMovableDeleteLeaveZeroDuplicates() {
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)

        val (sideByMode, byMode) = FunctionalLayoutSerializer.loadFunctionalByMode(rawFunc, resolver)
        val initial = VisualLayoutSerializer.loadFromLayout(
            rawMain,
            Locale.US,
            resolver,
            bottomKeys = sideByMode[FunctionalRowMode.ALPHABET].orEmpty() + byMode[FunctionalRowMode.ALPHABET].orEmpty(),
            baseLayoutName = "qwerty",
            bottomKeysByMode = byMode,
            sideKeysByMode = sideByMode,
        )
        val ctrl = VisualLayoutStudioController(initial, resolver)

        // 1. Bidirectional cross-row drag: Main key ('q') -> Bottom Functional Row (atomic Undo/Redo!)
        val qKey = ctrl.state.rows[0].keys[0]
        assertEquals("q", qKey.label)
        val row0SizeBefore = ctrl.state.rows[0].keys.size
        val bottomSizeBefore = ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).size

        assertTrue(ctrl.moveContentKeyToBottomRow(qKey.id, insertRow1Index = 2))
        assertEquals(row0SizeBefore - 1, ctrl.state.rows[0].keys.size)
        assertEquals(bottomSizeBefore + 1, ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).size)
        assertEquals("q", ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)[2].configFor(BottomRowContext.NORMAL).label)
        assertTrue(ctrl.isMainDirty && ctrl.isBottomRowDirty, "Cross-row move must mark BOTH Main and Functional dirty")

        // Single atomic Undo restores BOTH rows
        assertTrue(ctrl.undo())
        assertEquals(row0SizeBefore, ctrl.state.rows[0].keys.size)
        assertEquals(bottomSizeBefore, ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).size)
        assertFalse(ctrl.isDirty)

        // 2. Bidirectional cross-row drag: Bottom Functional Row key (Comma) -> Main Row 0 (atomic Undo/Redo!)
        val commaId = ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.COMMA }.id
        assertTrue(ctrl.moveBottomKeyToContentRow(commaId, targetRowIndex = 0, insertIndex = 1))
        assertEquals(row0SizeBefore + 1, ctrl.state.rows[0].keys.size)
        assertEquals(bottomSizeBefore - 1, ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).size)
        assertEquals(",", ctrl.state.rows[0].keys[1].label)
        assertTrue(ctrl.isMainDirty && ctrl.isBottomRowDirty)
        assertTrue(ctrl.undo())
        assertEquals(row0SizeBefore, ctrl.state.rows[0].keys.size)
        assertEquals(bottomSizeBefore, ctrl.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).size)

        // 3. Drag Row 0 Delete (⌫) from Row 3 edge -> Row 1 (index 0): ZERO duplicate Delete on real keyboard!
        val deleteSide = ctrl.state.row0FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.DELETE_SIDE }
        assertTrue(ctrl.moveBottomKeyToContentRow(deleteSide.id, targetRowIndex = 0, insertIndex = 0))
        assertFalse(
            ctrl.state.row0FunctionalKeys(FunctionalRowMode.ALPHABET).any { it.role == BottomKeyRole.DELETE_SIDE },
            "Alphabet Row 0 must omit DELETE_SIDE after moving Delete",
        )
        assertTrue(
            ctrl.state.row0FunctionalKeys(FunctionalRowMode.SYMBOLS).any { it.role == BottomKeyRole.DELETE_SIDE },
            "Symbols Row 0 must keep its DELETE_SIDE untouched",
        )
        assertEquals("delete", ctrl.state.rows[0].keys[0].label)

        val compiledMain = VisualLayoutSerializer.compileToHeliBoardJson(ctrl.state)
        val compiledFunc = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
            rawFunc,
            ctrl.state.row0FunctionalKeys(),
            ctrl.state.effectiveBottomKeysByMode(),
            ctrl.state.effectiveSideKeysByMode(),
        )
        assertTrue(LayoutUtilsCustom.checkLayout(compiledMain, latinIME))
        assertTrue(LayoutUtilsCustom.checkLayout(compiledFunc, latinIME))

        // Reloading compiledFunc into Studio must NOT spawn a ghost DELETE_SIDE on ALPHABET
        val (reloadedSideByMode, _) = FunctionalLayoutSerializer.loadFunctionalByMode(compiledFunc, resolver)
        assertFalse(
            reloadedSideByMode[FunctionalRowMode.ALPHABET].orEmpty().any { it.role == BottomKeyRole.DELETE_SIDE },
            "Reloading Studio must not re-inject a ghost Delete key in Alphabet Row 0",
        )
        assertTrue(
            reloadedSideByMode[FunctionalRowMode.SYMBOLS].orEmpty().any { it.role == BottomKeyRole.DELETE_SIDE },
            "Reloading Studio must preserve Delete key in Symbols Row 0",
        )

        // Parse through real KeyboardLayoutSet -> assert EXACTLY ONE KeyCode.DELETE on ELEMENT_ALPHABET!
        val mainCustomName = LayoutUtilsCustom.getLayoutName("test_move_del_main", LayoutType.MAIN, Locale.US)
        val funcCustomName = LayoutUtilsCustom.getLayoutName("test_move_del_func", LayoutType.FUNCTIONAL)
        val mainFile = LayoutUtilsCustom.getLayoutFile(mainCustomName, LayoutType.MAIN, latinIME)
        val funcFile = LayoutUtilsCustom.getLayoutFile(funcCustomName, LayoutType.FUNCTIONAL, latinIME)
        try {
            mainFile.parentFile?.mkdirs()
            funcFile.parentFile?.mkdirs()
            mainFile.writeText(compiledMain)
            funcFile.writeText(compiledFunc)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype = enSubtype
                .withLayout(LayoutType.MAIN, mainCustomName)
                .withLayout(LayoutType.FUNCTIONAL, funcCustomName)
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype.toAdditionalSubtype())
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()

            val alphaKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val alphaDeletes = alphaKb.sortedKeys.filter { it.code == KeyCode.DELETE }
            assertEquals(1, alphaDeletes.size, "Main keyboard must have EXACTLY 1 Delete key (zero duplicate!)")
            val minY = alphaKb.sortedKeys.filter { !it.isSpacer }.minOf { it.y }
            assertEquals(minY, alphaDeletes[0].y, "Moved Delete key must be on Row 1 (top row)")

            val symKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_SYMBOLS)
            assertEquals(1, symKb.sortedKeys.count { it.code == KeyCode.DELETE }, "Symbols must still have its 1 Delete key")

            // 4. Also test moving Delete from Row 0 -> Row 4 Bottom Functional Row (atomic Undo/Redo + exact 1 Delete!)
            assertTrue(ctrl.undo())
            val delAgain = ctrl.state.row0FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.DELETE_SIDE }
            assertTrue(ctrl.moveRow0KeyToBottomRow(delAgain.id, insertRow1Index = 0))
            val compiledFuncBottomDel = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
                rawFunc,
                ctrl.state.row0FunctionalKeys(),
                ctrl.state.effectiveBottomKeysByMode(),
                ctrl.state.effectiveSideKeysByMode(),
            )
            assertTrue(LayoutUtilsCustom.checkLayout(compiledFuncBottomDel, latinIME))
            funcFile.writeText(compiledFuncBottomDel)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype2 = enSubtype.withLayout(LayoutType.FUNCTIONAL, funcCustomName)
            val layoutSet2 = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype2.toAdditionalSubtype()))
                .build()
            val alphaKb2 = layoutSet2.getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val alphaDeletes2 = alphaKb2.sortedKeys.filter { it.code == KeyCode.DELETE }
            assertEquals(1, alphaDeletes2.size, "Main keyboard must have EXACTLY 1 Delete key when moved to Bottom Row")
            val maxY = alphaKb2.sortedKeys.filter { !it.isSpacer }.maxOf { it.y }
            assertEquals(maxY, alphaDeletes2[0].y, "Moved Delete key must be on Row 4 (bottom row)")
        } finally {
            mainFile.delete()
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }
    }

    @Test
    fun codeEditor_deleteRow0Placeholder_preservesRawJson_rendersShiftDeleteOnLeft_parsesInRealKeyboard_andUndoRestores() {
        val rawQwerty = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)
        val parsedInit = FunctionalLayoutSerializer.loadFunctionalLayout(rawFunc, resolver)

        val initialState = VisualLayoutSerializer.loadFromLayout(
            rawContent = rawQwerty,
            locale = Locale.US,
            popupResolver = resolver,
            bottomKeys = parsedInit.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty() +
                parsedInit.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty(),
            baseLayoutName = "qwerty",
            bottomKeysByMode = parsedInit.bottomKeysByMode,
            sideKeysByMode = parsedInit.sideKeysByMode,
            hasRow0PlaceholderByMode = parsedInit.hasRow0PlaceholderByMode,
        )
        val ctrl = VisualLayoutStudioController(initialState, resolver)
        assertFalse(ctrl.isBottomRowDirty)
        assertTrue(ctrl.state.hasRow0Placeholder(FunctionalRowMode.ALPHABET))

        // 1. Simulate user opening </> -> functional json and manually deleting {"type":"placeholder"} from Row 0
        val compiledInitialFunc = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
            originalFunctionalContent = rawFunc,
            row0Keys = ctrl.state.row0FunctionalKeys(),
            bottomKeysByMode = ctrl.state.effectiveBottomKeysByMode(),
            sideKeysByMode = ctrl.state.effectiveSideKeysByMode(),
            hasRow0PlaceholderByMode = ctrl.state.effectiveHasRow0PlaceholderByMode(),
        )
        assertTrue(compiledInitialFunc.contains("\"placeholder\""))
        val editedFuncJson = compiledInitialFunc.replace(
            Regex("""\s*\{\s*"type"\s*:\s*"placeholder"\s*\},?"""),
            ""
        )
        assertFalse(editedFuncJson.contains("\"placeholder\""), "Edited functional JSON must omit placeholder")
        assertTrue(LayoutUtilsCustom.checkLayout(editedFuncJson, latinIME), "Edited functional JSON must validate cleanly")

        // 2. Apply via </> code editor
        val parsedEdited = FunctionalLayoutSerializer.loadFunctionalLayout(editedFuncJson, resolver)
        assertFalse(parsedEdited.hasRow0PlaceholderByMode[FunctionalRowMode.ALPHABET] ?: true)
        assertTrue(ctrl.applyParsedFunctionalLayout(parsedEdited, rawFunctionalJsonOverride = editedFuncJson))

        // Dirty tracking + verbatim raw JSON preserved for both Save and re-opening </>
        assertTrue(ctrl.isBottomRowDirty, "FUNCTIONAL must be marked dirty")
        assertTrue(LayoutType.FUNCTIONAL in StudioDirtyTracker.dirtyLayoutTypes(ctrl, emptyMap()))
        assertFalse(ctrl.isMainDirty, "MAIN must stay clean when only functional JSON was edited")
        assertEquals(editedFuncJson, ctrl.state.rawFunctionalJsonOverride, "Exact raw JSON must be preserved verbatim")

        // 3. Visual preview places BOTH Shift and Delete on the left of Row 3 with rightEdgeKeys empty
        val plan = StudioCanvasRowPlan.build(
            state = ctrl.state,
            functionalKeys = ctrl.state.bottomKeysForMode(FunctionalRowMode.ALPHABET),
            activePage = StudioPage.MAIN,
            hasNoShiftKey = false,
        )
        assertFalse(plan.hasRow0Placeholder)
        assertEquals(
            listOf(BottomKeyRole.SHIFT_SIDE, BottomKeyRole.DELETE_SIDE),
            plan.leftEdgeKeys.map { it.role },
            "Studio preview must place Shift and Delete on the left of Row 3 when placeholder is absent"
        )
        assertTrue(plan.rightEdgeKeys.isEmpty(), "Studio preview must have empty rightEdgeKeys when placeholder is absent")

        // 4. Even after a subsequent visual functional edit (which clears rawFunctionalJsonOverride),
        //    re-compiling still respects hasRow0Placeholder = false and NEVER re-injects placeholder!
        val delKey = ctrl.state.row0FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.DELETE_SIDE }
        ctrl.selectBottomKey(delKey.id)
        ctrl.setSelectedBottomKeyWidth(1.2f)
        assertEquals(null, ctrl.state.rawFunctionalJsonOverride, "Visual functional edit clears rawFunctionalJsonOverride")
        val recompiledAfterVisualEdit = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
            originalFunctionalContent = rawFunc,
            row0Keys = ctrl.state.row0FunctionalKeys(),
            bottomKeysByMode = ctrl.state.effectiveBottomKeysByMode(),
            sideKeysByMode = ctrl.state.effectiveSideKeysByMode(),
            hasRow0PlaceholderByMode = ctrl.state.effectiveHasRow0PlaceholderByMode(),
        )
        assertFalse(recompiledAfterVisualEdit.contains("\"placeholder\""), "Serializer must not re-inject placeholder")

        // Undo the visual width edit -> restores exact rawFunctionalJsonOverride verbatim!
        assertTrue(ctrl.undo())
        assertEquals(editedFuncJson, ctrl.state.rawFunctionalJsonOverride)

        // 5. Verify the saved exact raw JSON parses cleanly through MacBoard's real KeyboardParser
        //    placing [Shift][Delete] before z x c v b n m!
        val funcCustomName = LayoutUtilsCustom.getLayoutName("test_no_ph_func", LayoutType.FUNCTIONAL)
        val funcFile = LayoutUtilsCustom.getLayoutFile(funcCustomName, LayoutType.FUNCTIONAL, latinIME)
        try {
            funcFile.parentFile?.mkdirs()
            funcFile.writeText(ctrl.state.rawFunctionalJsonOverride!!)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype = enSubtype.withLayout(LayoutType.FUNCTIONAL, funcCustomName)
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype.toAdditionalSubtype())
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()
            val alphaKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val nonSpacers = alphaKb.sortedKeys.filter { !it.isSpacer }
            val zKey = nonSpacers.first { it.label == "z" }
            val row3Keys = nonSpacers.filter { it.y == zKey.y }.sortedBy { it.x }
            assertEquals(KeyCode.SHIFT, row3Keys[0].code, "Row 3 key 0 must be Shift")
            assertEquals(KeyCode.DELETE, row3Keys[1].code, "Row 3 key 1 must be Delete (immediately after Shift)")
            assertEquals("z", row3Keys[2].label, "Row 3 key 2 must be 'z' right after Shift + Delete")
            assertEquals("m", row3Keys.last().label, "Row 3 right edge must end with 'm' (no right-side Delete)")
        } finally {
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }

        // 6. Undo restores previous state (with placeholder & clean dirty flag); Redo re-applies exact raw JSON!
        assertTrue(ctrl.undo())
        assertTrue(ctrl.state.hasRow0Placeholder(FunctionalRowMode.ALPHABET))
        assertEquals(null, ctrl.state.rawFunctionalJsonOverride)
        assertFalse(ctrl.isBottomRowDirty)
        val restoredPlan = StudioCanvasRowPlan.build(
            state = ctrl.state,
            functionalKeys = ctrl.state.bottomKeysForMode(FunctionalRowMode.ALPHABET),
            activePage = StudioPage.MAIN,
            hasNoShiftKey = false,
        )
        assertEquals(listOf(BottomKeyRole.SHIFT_SIDE), restoredPlan.leftEdgeKeys.map { it.role })
        assertEquals(listOf(BottomKeyRole.DELETE_SIDE), restoredPlan.rightEdgeKeys.map { it.role })

        assertTrue(ctrl.redo())
        assertFalse(ctrl.state.hasRow0Placeholder(FunctionalRowMode.ALPHABET))
        assertEquals(editedFuncJson, ctrl.state.rawFunctionalJsonOverride)
        assertTrue(ctrl.isBottomRowDirty)
    }

    @Test
    fun widthPrecisionOnePercent_coalescedUndo_emptyRowAutoPrune_andEmojiClipboardBottomRows() {
        // 1. 0.01x (1%) decimal rounding and exact JSON round-trip (1.03x -> 0.103 -> 1.03x)
        assertEquals(1.01f, VisualLayoutSerializer.snapRelativeWidth(1.0100001f))
        assertEquals(0.92f, VisualLayoutSerializer.snapRelativeWidth(0.924f))
        assertEquals(0.20f, VisualLayoutSerializer.snapRelativeWidth(0.05f))
        assertEquals(3.00f, VisualLayoutSerializer.snapRelativeWidth(5.00f))
        assertEquals(0.103f, VisualLayoutSerializer.relativeWidthToJsonFraction(1.03f))
        assertEquals(1.03f, VisualLayoutSerializer.jsonFractionToRelativeWidth(0.103f))

        val rawQwerty = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val initial = VisualLayoutSerializer.loadFromLayout(rawQwerty, Locale.US, baseLayoutName = "qwerty")
        val ctrl = VisualLayoutStudioController(initial)
        val firstKeyId = ctrl.state.rows[0].keys[0].id
        ctrl.selectKey(firstKeyId)

        // Coalesced width drag/hold: 15 preview updates -> ONE single Undo history entry!
        ctrl.beginWidthGesture()
        for (i in 1..15) {
            ctrl.previewSelectedKeyWidth(1.00f + i * 0.01f)
        }
        ctrl.endWidthGesture()
        assertEquals(1.15f, ctrl.state.selectedKey()!!.width)

        // Verify exact 1.03x round-trip through JSON compilation & reload
        ctrl.setSelectedKeyWidth(1.03f)
        assertEquals(1.03f, ctrl.state.selectedKey()!!.width)
        val compiled = VisualLayoutSerializer.compileToHeliBoardJson(ctrl.state)
        assertTrue(compiled.contains("0.103"), "Compiled JSON must contain exact 0.103 width")
        val reloaded = VisualLayoutSerializer.loadFromLayout(compiled, Locale.US)
        assertEquals(1.03f, reloaded.rows[0].keys[0].width, "Reloaded key width must stay exact 1.03x")

        // Undo 1.03x -> back to 1.15x; ONE more Undo -> straight back to 1.00x (coalesced!)
        assertTrue(ctrl.undo())
        assertEquals(1.15f, ctrl.state.selectedKey()!!.width)
        assertTrue(ctrl.undo())
        assertEquals(1.00f, ctrl.state.selectedKey()!!.width)
        assertFalse(ctrl.canUndo, "Entire 15-step width drag must coalesce into 1 single Undo entry")

        // 2. Deleting the last remaining key in a row auto-prunes that empty row cleanly
        val rowsBefore = ctrl.state.rows.size
        assertTrue(ctrl.addRow())
        assertEquals(rowsBefore + 1, ctrl.state.rows.size)
        assertEquals(1, ctrl.state.rows.last().keys.size)
        assertTrue(ctrl.deleteSelectedKey())
        assertEquals(rowsBefore, ctrl.state.rows.size, "Deleting the last key in a row must auto-prune the empty row")

        // 3. Emoji Bottom and Clipboard Bottom: load, edit, compile, validate, and parse in real KeyboardLayoutSet
        assertEquals(LayoutType.EMOJI_BOTTOM, StudioPage.EMOJI_BOTTOM.toLayoutType())
        assertEquals(LayoutType.CLIPBOARD_BOTTOM, StudioPage.CLIPBOARD_BOTTOM.toLayoutType())

        val rawEmojiBottom = LayoutUtils.getContent(LayoutType.EMOJI_BOTTOM, "emoji_bottom_row", latinIME)
        val emojiState = VisualLayoutSerializer.loadFromLayout(rawEmojiBottom, Locale.US, baseLayoutName = "emoji_bottom_row")
        assertEquals(1, emojiState.rows.size)
        assertEquals(5, emojiState.rows[0].keys.size, "emoji_bottom_row must preserve all 5 keys including emoji_search")
        val emojiCtrl = VisualLayoutStudioController(emojiState)
        emojiCtrl.selectKey(emojiCtrl.state.rows[0].keys[0].id)
        emojiCtrl.setSelectedKeyWidth(1.23f)
        val compiledEmoji = VisualLayoutSerializer.compileToHeliBoardJson(emojiCtrl.state)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledEmoji, latinIME))
        assertTrue(compiledEmoji.contains("0.123"))

        val rawClipBottom = LayoutUtils.getContent(LayoutType.CLIPBOARD_BOTTOM, "clip_bottom_row", latinIME)
        val clipState = VisualLayoutSerializer.loadFromLayout(rawClipBottom, Locale.US, baseLayoutName = "clip_bottom_row")
        assertEquals(1, clipState.rows.size)
        assertEquals(3, clipState.rows[0].keys.size)
        val clipCtrl = VisualLayoutStudioController(clipState)
        clipCtrl.selectKey(clipCtrl.state.rows[0].keys[1].id)
        clipCtrl.setSelectedKeyWidth(1.37f)
        val compiledClip = VisualLayoutSerializer.compileToHeliBoardJson(clipCtrl.state)
        assertTrue(LayoutUtilsCustom.checkLayout(compiledClip, latinIME))
        assertTrue(compiledClip.contains("0.137"))

        // Verify custom Emoji Bottom & Clipboard Bottom layouts bind & parse cleanly in KeyboardLayoutSet
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val emojiCustomName = LayoutUtilsCustom.getLayoutName("test_emoji_bot", LayoutType.EMOJI_BOTTOM)
        val clipCustomName = LayoutUtilsCustom.getLayoutName("test_clip_bot", LayoutType.CLIPBOARD_BOTTOM)
        val emojiFile = LayoutUtilsCustom.getLayoutFile(emojiCustomName, LayoutType.EMOJI_BOTTOM, latinIME)
        val clipFile = LayoutUtilsCustom.getLayoutFile(clipCustomName, LayoutType.CLIPBOARD_BOTTOM, latinIME)
        try {
            emojiFile.parentFile?.mkdirs()
            clipFile.parentFile?.mkdirs()
            emojiFile.writeText(compiledEmoji)
            clipFile.writeText(compiledClip)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype = enSubtype
                .withLayout(LayoutType.EMOJI_BOTTOM, emojiCustomName)
                .withLayout(LayoutType.CLIPBOARD_BOTTOM, clipCustomName)
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype.toAdditionalSubtype())
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()

            val emojiKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_EMOJI_BOTTOM_ROW)
            val clipKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_CLIPBOARD_BOTTOM_ROW)
            assertTrue(emojiKb.sortedKeys.isNotEmpty(), "Custom Emoji Bottom row must render keys")
            assertTrue(clipKb.sortedKeys.isNotEmpty(), "Custom Clipboard Bottom row must render keys")
        } finally {
            emojiFile.delete()
            clipFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }
    }

    @Test
    fun bidirectionalEmojiAndLanguageSwitchSync_endToEnd() {
        val rawQwerty = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)

        fun buildController(funcJson: String, showEmoji: Boolean, showLang: Boolean): VisualLayoutStudioController {
            val parsed = FunctionalLayoutSerializer.loadFunctionalLayout(
                functionalContent = funcJson,
                popupResolver = resolver,
                showEmojiKey = showEmoji,
                showLanguageSwitchKey = showLang,
            )
            val alphaRow0 = parsed.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty()
            val alphaRow1 = parsed.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty()
            val initial = VisualLayoutSerializer.loadFromLayout(
                rawContent = rawQwerty,
                locale = Locale.US,
                popupResolver = resolver,
                bottomKeys = alphaRow0 + alphaRow1,
                baseLayoutName = "qwerty",
                bottomKeysByMode = parsed.bottomKeysByMode,
                sideKeysByMode = parsed.sideKeysByMode,
                hasRow0PlaceholderByMode = parsed.hasRow0PlaceholderByMode,
                showEmojiKey = showEmoji,
                showLanguageSwitchKey = showLang,
            )
            return VisualLayoutStudioController(initial, resolver)
        }

        // 1. Preferences ON -> Studio loads & displays both Language Switch and Emoji at their exact default positions (between Comma and Space)
        val ctrlOn = buildController(rawFunc, showEmoji = true, showLang = true)
        val visOn = ctrlOn.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
        assertTrue(visOn.any { it.conditionalToggle == ConditionalToggleKind.LANGUAGE })
        assertTrue(visOn.any { it.conditionalToggle == ConditionalToggleKind.EMOJI })
        val commaIdx = visOn.indexOfFirst { it.role == BottomKeyRole.COMMA }
        val langIdx = visOn.indexOfFirst { it.conditionalToggle == ConditionalToggleKind.LANGUAGE }
        val emojiIdx = visOn.indexOfFirst { it.conditionalToggle == ConditionalToggleKind.EMOJI }
        val spaceIdx = visOn.indexOfFirst { it.role == BottomKeyRole.SPACE }
        assertTrue(commaIdx < langIdx && langIdx < emojiIdx && emojiIdx < spaceIdx)

        // 2. Move Emoji right after Period in Studio -> compiled JSON wraps it in emojiKeyEnabled after Period!
        val emojiKey = visOn[emojiIdx]
        val periodIdx = visOn.indexOfFirst { it.role == BottomKeyRole.PERIOD }
        assertTrue(ctrlOn.moveBottomKeyToGap(emojiKey.id, periodIdx + 1))
        assertTrue(ctrlOn.isBottomRowDirty)
        val compiledMoved = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
            originalFunctionalContent = rawFunc,
            row0Keys = ctrlOn.state.row0FunctionalKeys(),
            bottomKeysByMode = ctrlOn.state.effectiveBottomKeysByMode(),
            sideKeysByMode = ctrlOn.state.effectiveSideKeysByMode(),
            hasRow0PlaceholderByMode = ctrlOn.state.effectiveHasRow0PlaceholderByMode(),
        )
        assertTrue(LayoutUtilsCustom.checkLayout(compiledMoved, latinIME))
        assertTrue(compiledMoved.contains("\"emojiKeyEnabled\""))
        assertTrue(compiledMoved.contains("\"languageKeyEnabled\""))

        // Reloading with Preferences OFF hides Emoji, reloading with Preferences ON restores it RIGHT AFTER Period!
        val ctrlMovedOff = buildController(compiledMoved, showEmoji = false, showLang = false)
        val visMovedOff = ctrlMovedOff.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
        assertFalse(visMovedOff.any { it.conditionalToggle == ConditionalToggleKind.EMOJI })
        assertFalse(visMovedOff.any { it.conditionalToggle == ConditionalToggleKind.LANGUAGE })

        val ctrlMovedBackOn = buildController(compiledMoved, showEmoji = true, showLang = false)
        val visMovedBackOn = ctrlMovedBackOn.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
        val restoredPeriodIdx = visMovedBackOn.indexOfFirst { it.role == BottomKeyRole.PERIOD }
        val restoredEmojiIdx = visMovedBackOn.indexOfFirst { it.conditionalToggle == ConditionalToggleKind.EMOJI }
        assertEquals(restoredPeriodIdx + 1, restoredEmojiIdx, "Re-enabling Show emoji key must restore Emoji right after Period!")

        // Verify real KeyboardParser respects emojiKeyEnabled OFF vs ON at exact moved position after Period!
        val funcCustomName = LayoutUtilsCustom.getLayoutName("test_emoji_sync", LayoutType.FUNCTIONAL)
        val funcFile = LayoutUtilsCustom.getLayoutFile(funcCustomName, LayoutType.FUNCTIONAL, latinIME)
        try {
            funcFile.parentFile?.mkdirs()
            funcFile.writeText(compiledMoved)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype = enSubtype.withLayout(LayoutType.FUNCTIONAL, funcCustomName)
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype.toAdditionalSubtype())
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }

            // Toggle OFF in real KeyboardLayoutSet -> Emoji key absent
            val kbOff = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .setEmojiKeyEnabled(false)
                .setLanguageSwitchKeyEnabled(false)
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            assertEquals(0, kbOff.sortedKeys.count { it.code == KeyCode.EMOJI }, "Emoji key must be hidden when emojiKeyEnabled=false")

            // Toggle ON in real KeyboardLayoutSet -> Emoji key present RIGHT AFTER Period!
            val kbOn = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .setEmojiKeyEnabled(true)
                .setLanguageSwitchKeyEnabled(false)
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val bottomY = kbOn.sortedKeys.filter { !it.isSpacer }.maxOf { it.y }
            val bottomKeys = kbOn.sortedKeys.filter { !it.isSpacer && it.y == bottomY }.sortedBy { it.x }
            val livePeriodIdx = bottomKeys.indexOfFirst { it.label == "." }
            val liveEmojiIdx = bottomKeys.indexOfFirst { it.code == KeyCode.EMOJI }
            assertTrue(livePeriodIdx >= 0 && liveEmojiIdx == livePeriodIdx + 1, "Live keyboard must render Emoji right after Period when re-enabled")
        } finally {
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }

        // 3. Starting with Preferences OFF -> drag Emoji & Language into Main Bottom Row -> turns toggles ON with zero duplicate anchors!
        val ctrlOff = buildController(rawFunc, showEmoji = false, showLang = false)
        assertFalse(ctrlOff.state.showEmojiKey)
        assertFalse(ctrlOff.state.showLanguageSwitchKey)
        assertTrue(
            ctrlOff.insertBottomFromPalette(
                insertRow1Index = ctrlOff.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).size,
                item = PaletteDragItem("emoji", VisualKeyType.ACTION, KeyCode.EMOJI),
            )
        )
        assertTrue(ctrlOff.state.showEmojiKey)
        assertTrue(ctrlOff.isEmojiToggleDirty)
        assertEquals(
            1,
            ctrlOff.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).count { it.conditionalToggle == ConditionalToggleKind.EMOJI },
            "Must deduplicate hidden Emoji anchor when adding Emoji to Main bottom row",
        )
        assertTrue(
            ctrlOff.insertBottomFromPalette(
                insertRow1Index = 0,
                item = PaletteDragItem("language_switch", VisualKeyType.ACTION, KeyCode.LANGUAGE_SWITCH),
            )
        )
        assertTrue(ctrlOff.state.showLanguageSwitchKey)
        assertTrue(ctrlOff.isLanguageToggleDirty)
        assertEquals(
            1,
            ctrlOff.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).count { it.conditionalToggle == ConditionalToggleKind.LANGUAGE },
            "Must deduplicate hidden Language anchor when adding Language to Main bottom row",
        )

        // 4. Deleting Emoji from Main Bottom Row via Delete -> flips showEmojiKey OFF, keeps hidden anchor, does NOT dirty functional file on default layout, and Undo restores cleanly!
        val ctrlDeleteDefault = buildController(rawFunc, showEmoji = true, showLang = false)
        val defaultEmoji = ctrlDeleteDefault.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
            .first { it.conditionalToggle == ConditionalToggleKind.EMOJI }
        ctrlDeleteDefault.selectBottomKey(defaultEmoji.id)
        assertTrue(ctrlDeleteDefault.deleteSelectedBottomKey())
        assertFalse(ctrlDeleteDefault.state.showEmojiKey, "Deleting Emoji from Main bottom row must flip showEmojiKey OFF")
        assertTrue(ctrlDeleteDefault.isEmojiToggleDirty)
        assertTrue(ctrlDeleteDefault.hasPreferenceToggleChanges)
        assertFalse(ctrlDeleteDefault.isBottomRowDirty, "Toggle-only delete on default functional layout must NOT force creating a custom functional file")
        assertTrue(
            ctrlDeleteDefault.state.row1FunctionalKeys(FunctionalRowMode.ALPHABET).any { it.conditionalToggle == ConditionalToggleKind.EMOJI && it.hiddenByPreference },
            "Hidden Emoji anchor must be preserved at its last slot",
        )
        // Undo before Save cancels cleanly!
        assertTrue(ctrlDeleteDefault.undo())
        assertTrue(ctrlDeleteDefault.state.showEmojiKey)
        assertFalse(ctrlDeleteDefault.isEmojiToggleDirty)
        assertFalse(ctrlDeleteDefault.isDirty)

        // 5. Adding Emoji into Main Row 1-3 OR Symbols Bottom Row does NOT flip Preferences toggles!
        val ctrlScope = buildController(rawFunc, showEmoji = false, showLang = false)
        assertTrue(ctrlScope.insertFromPalette(0, 0, PaletteDragItem("emoji", VisualKeyType.ACTION, KeyCode.EMOJI)))
        assertFalse(ctrlScope.state.showEmojiKey, "Adding Emoji to Main Row 1 must NOT flip Show emoji key")
        assertFalse(ctrlScope.hasPreferenceToggleChanges)

        ctrlScope.setActiveFunctionalMode(FunctionalRowMode.SYMBOLS)
        assertTrue(ctrlScope.insertBottomFromPalette(0, PaletteDragItem("emoji", VisualKeyType.ACTION, KeyCode.EMOJI)))
        assertFalse(ctrlScope.state.showEmojiKey, "Adding Emoji to Symbols Bottom Row must NOT flip Show emoji key")
        assertFalse(ctrlScope.hasPreferenceToggleChanges)
    }

    @Test
    fun scopedFunctionalJsonSliceAndLosslessReMerge_endToEnd() {
        val rawQwerty = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)

        // 1. Scoped slice for Main (alphabet): clean unwrapped 2 rows, zero symbols/moreSymbols/dpad clutter!
        val mainSlice = FunctionalLayoutSerializer.extractFunctionalSliceJson(rawFunc, FunctionalRowMode.ALPHABET)
        assertTrue(LayoutUtilsCustom.checkLayout(mainSlice, latinIME), "Main slice must be valid JSON layout")
        assertFalse(mainSlice.contains("\"symbols\""), "Main slice must not contain symbols selector")
        assertFalse(mainSlice.contains("\"moreSymbols\""), "Main slice must not contain moreSymbols selector")
        assertFalse(mainSlice.contains("\"dpad\""), "Main slice must not contain dpad selector")
        assertTrue(mainSlice.contains("\"variation_selector\""), "Main slice must preserve inner variation_selector")
        assertTrue(mainSlice.contains("\"emojiKeyEnabled\""), "Main slice must preserve emojiKeyEnabled")
        assertTrue(mainSlice.contains("\"languageKeyEnabled\""), "Main slice must preserve languageKeyEnabled")
        assertTrue(mainSlice.contains("\"placeholder\""), "Main slice must include Row 0 placeholder")

        // Scoped slice for Symbols: includes numpad & dpad keys, zero alphabet/moreSymbols/emojiKeyEnabled clutter!
        val symbolsSlice = FunctionalLayoutSerializer.extractFunctionalSliceJson(rawFunc, FunctionalRowMode.SYMBOLS)
        assertTrue(LayoutUtilsCustom.checkLayout(symbolsSlice, latinIME), "Symbols slice must be valid JSON layout")
        assertTrue(symbolsSlice.contains("\"numpad\""), "Symbols slice must include numpad key")
        assertTrue(symbolsSlice.contains("\"dpad\""), "Symbols slice must include dpad key")
        assertFalse(symbolsSlice.contains("\"alphabet\""), "Symbols slice must not contain alphabet selector")
        assertFalse(symbolsSlice.contains("\"moreSymbols\""), "Symbols slice must not contain moreSymbols selector")
        assertFalse(symbolsSlice.contains("\"emojiKeyEnabled\""), "Symbols slice must not contain emojiKeyEnabled")

        // Verify self-contained pages report takesBottomFunctionalRow() == false
        assertFalse(StudioPage.NUMPAD.takesBottomFunctionalRow())
        assertFalse(StudioPage.PHONE.takesBottomFunctionalRow())
        assertFalse(StudioPage.EMOJI_BOTTOM.takesBottomFunctionalRow())
        assertFalse(StudioPage.CLIPBOARD_BOTTOM.takesBottomFunctionalRow())
        assertTrue(StudioPage.MAIN.takesBottomFunctionalRow())
        assertTrue(StudioPage.SYMBOLS.takesBottomFunctionalRow())
        assertTrue(StudioPage.MORE_SYMBOLS.takesBottomFunctionalRow())
        assertTrue(StudioPage.DPAD.takesBottomFunctionalRow())

        // 2. Edit ONLY Main's slice: delete {"type":"placeholder"} from Row 0 AND change action width to 0.22
        val editedMainSlice = mainSlice
            .replace(Regex("""\s*\{\s*"type"\s*:\s*"placeholder"\s*\},?"""), "")
            .replace("""{"label":"action","width":0.15}""", """{"label":"action","width":0.22}""")
        assertFalse(editedMainSlice.contains("\"placeholder\""))
        assertTrue(editedMainSlice.contains("0.22"))
        assertTrue(LayoutUtilsCustom.checkLayout(editedMainSlice, latinIME))

        val mergedFullJson = FunctionalLayoutSerializer.mergeFunctionalSliceIntoFullJson(
            currentFullFunctionalJson = rawFunc,
            mode = FunctionalRowMode.ALPHABET,
            editedSliceJson = editedMainSlice,
        )
        assertTrue(LayoutUtilsCustom.checkLayout(mergedFullJson, latinIME), "Merged full functional JSON must validate cleanly")

        // Re-extracting Main slice keeps exact edits; Symbols/More/D-Pad slices remain 100% untouched!
        val reExtractedMain = FunctionalLayoutSerializer.extractFunctionalSliceJson(mergedFullJson, FunctionalRowMode.ALPHABET)
        assertFalse(reExtractedMain.contains("\"placeholder\""), "Re-extracted Main slice must still omit placeholder")
        assertTrue(reExtractedMain.contains("0.22"), "Re-extracted Main slice must keep action width 0.22")

        val reExtractedSymbols = FunctionalLayoutSerializer.extractFunctionalSliceJson(mergedFullJson, FunctionalRowMode.SYMBOLS)
        assertTrue(reExtractedSymbols.contains("\"placeholder\""), "Symbols slice must still keep Row 0 placeholder")
        assertTrue(reExtractedSymbols.contains("\"numpad\""), "Symbols slice must still keep numpad")
        assertTrue(reExtractedSymbols.contains("\"dpad\""), "Symbols slice must still keep dpad")
        assertFalse(reExtractedSymbols.contains("0.22"), "Symbols slice must NOT inherit Main's 0.22 action width")

        // 3. Apply into VisualLayoutStudioController + verify Undo/Redo cleanly reverts & re-applies
        val parsedInit = FunctionalLayoutSerializer.loadFunctionalLayout(rawFunc, resolver)
        val initial = VisualLayoutSerializer.loadFromLayout(
            rawContent = rawQwerty,
            locale = Locale.US,
            popupResolver = resolver,
            bottomKeys = parsedInit.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty() +
                parsedInit.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty(),
            baseLayoutName = "qwerty",
            bottomKeysByMode = parsedInit.bottomKeysByMode,
            sideKeysByMode = parsedInit.sideKeysByMode,
            hasRow0PlaceholderByMode = parsedInit.hasRow0PlaceholderByMode,
        )
        val ctrl = VisualLayoutStudioController(initial, resolver)
        val parsedMerged = FunctionalLayoutSerializer.loadFunctionalLayout(mergedFullJson, resolver)
        assertTrue(ctrl.applyParsedFunctionalLayout(parsedMerged, rawFunctionalJsonOverride = mergedFullJson))
        assertTrue(ctrl.isBottomRowDirty)
        assertFalse(ctrl.state.hasRow0Placeholder(FunctionalRowMode.ALPHABET))
        assertTrue(ctrl.state.hasRow0Placeholder(FunctionalRowMode.SYMBOLS))
        assertTrue(ctrl.state.hasRow0Placeholder(FunctionalRowMode.MORE_SYMBOLS))
        assertTrue(ctrl.state.hasRow0Placeholder(FunctionalRowMode.DPAD))

        // 4. Verify real KeyboardLayoutSet renders [Shift][Delete][z..m] on Main while leaving Symbols/More/D-Pad untouched!
        val funcCustomName = LayoutUtilsCustom.getLayoutName("test_scoped_merge", LayoutType.FUNCTIONAL)
        val funcFile = LayoutUtilsCustom.getLayoutFile(funcCustomName, LayoutType.FUNCTIONAL, latinIME)
        try {
            funcFile.parentFile?.mkdirs()
            funcFile.writeText(ctrl.state.rawFunctionalJsonOverride!!)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype = enSubtype.withLayout(LayoutType.FUNCTIONAL, funcCustomName)
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype.toAdditionalSubtype())
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()

            // Main (ELEMENT_ALPHABET): Shift + Delete both on LEFT before 'z', right edge = 'm'
            val alphaKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val alphaNonSpacers = alphaKb.sortedKeys.filter { !it.isSpacer }
            val zKey = alphaNonSpacers.first { it.label == "z" }
            val alphaRow3 = alphaNonSpacers.filter { it.y == zKey.y }.sortedBy { it.x }
            assertEquals(KeyCode.SHIFT, alphaRow3[0].code)
            assertEquals(KeyCode.DELETE, alphaRow3[1].code)
            assertEquals("z", alphaRow3[2].label)
            assertEquals("m", alphaRow3.last().label)

            // Symbols (ELEMENT_SYMBOLS): Delete stays on RIGHT edge of Row 3!
            val symKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_SYMBOLS)
            val symNonSpacers = symKb.sortedKeys.filter { !it.isSpacer }
            val symDel = symNonSpacers.first { it.code == KeyCode.DELETE }
            val symRow3 = symNonSpacers.filter { it.y == symDel.y }.sortedBy { it.x }
            assertEquals(KeyCode.DELETE, symRow3.last().code, "Symbols Delete must remain on the right edge!")
            assertTrue(symNonSpacers.any { it.code == KeyCode.NUMPAD }, "Symbols must still have Numpad key")
            assertTrue(symNonSpacers.any { it.code == KeyCode.DPAD }, "Symbols must still have D-Pad key")

            // More Symbols (ELEMENT_SYMBOLS_SHIFTED): Delete stays on RIGHT edge!
            val moreKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_SYMBOLS_SHIFTED)
            val moreNonSpacers = moreKb.sortedKeys.filter { !it.isSpacer }
            val moreDel = moreNonSpacers.first { it.code == KeyCode.DELETE }
            val moreRow3 = moreNonSpacers.filter { it.y == moreDel.y }.sortedBy { it.x }
            assertEquals(KeyCode.DELETE, moreRow3.last().code, "More Symbols Delete must remain on the right edge!")

            // D-Pad (ELEMENT_DPAD): parses cleanly with bottom row intact
            val dpadKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_DPAD)
            assertTrue(dpadKb.sortedKeys.any { it.code == com.macboard.keyboard.latin.common.Constants.CODE_SPACE })
        } finally {
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }

        // 5. Undo reverts cleanly to initial placeholder state; Redo restores merged override!
        assertTrue(ctrl.undo())
        assertTrue(ctrl.state.hasRow0Placeholder(FunctionalRowMode.ALPHABET))
        assertEquals(null, ctrl.state.rawFunctionalJsonOverride)
        assertFalse(ctrl.isBottomRowDirty)
        assertTrue(ctrl.redo())
        assertFalse(ctrl.state.hasRow0Placeholder(FunctionalRowMode.ALPHABET))
        assertEquals(mergedFullJson, ctrl.state.rawFunctionalJsonOverride)
        assertTrue(ctrl.isBottomRowDirty)
    }

    @Test
    fun popupTileSelectDeleteAndDragReorder_mainAndBottomKeys() {
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)
        val parsedFunc = FunctionalLayoutSerializer.loadFunctionalLayout(rawFunc, resolver)
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val initial = VisualLayoutSerializer.loadFromLayout(
            rawContent = rawMain,
            locale = Locale.US,
            popupResolver = resolver,
            bottomKeys = parsedFunc.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty() +
                parsedFunc.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty(),
            baseLayoutName = "qwerty",
            bottomKeysByMode = parsedFunc.bottomKeysByMode,
            sideKeysByMode = parsedFunc.sideKeysByMode,
            hasRow0PlaceholderByMode = parsedFunc.hasRow0PlaceholderByMode,
        )
        val ctrl = VisualLayoutStudioController(initial, resolver)

        // 1. Select 'a' on Main row 1 and verify Layout popup drag-to-gap + safe delete (parent key stays!)
        val row1 = ctrl.state.rows[1]
        val aKey = row1.keys.first { it.label.equals("a", ignoreCase = true) }
        val row1KeyCountBefore = row1.keys.size
        ctrl.selectKey(aKey.id)

        assertTrue(ctrl.addPopupToSelected("@", VisualKeyType.CHARACTER, VisualPopupSource.LAYOUT))
        assertTrue(ctrl.addPopupToSelected("#", VisualKeyType.CHARACTER, VisualPopupSource.LAYOUT))
        assertTrue(ctrl.addPopupToSelected("$", VisualKeyType.CHARACTER, VisualPopupSource.LAYOUT))
        val layoutItems = ctrl.state.selectedKey()!!.popups.layoutPopups
        assertEquals(listOf("@", "#", "$"), layoutItems.map { it.label })

        // Drag '@' (index 0) to gap 3 (after '$') -> ['#', '$', '@']
        assertTrue(ctrl.movePopupInSelectedToGap(VisualPopupSource.LAYOUT, layoutItems[0].id, 3))
        assertEquals(listOf("#", "$", "@"), ctrl.state.selectedKey()!!.popups.layoutPopups.map { it.label })
        assertTrue(ctrl.state.selectedKey()!!.popups.isExplicit)

        // Drag '@' (index 2) to gap 0 (before '#') -> ['@', '#', '$']
        val atId = ctrl.state.selectedKey()!!.popups.layoutPopups[2].id
        assertTrue(ctrl.movePopupInSelectedToGap(VisualPopupSource.LAYOUT, atId, 0))
        assertEquals(listOf("@", "#", "$"), ctrl.state.selectedKey()!!.popups.layoutPopups.map { it.label })

        // Dropping at adjacent gap (same position) returns false (no-op)
        assertFalse(ctrl.movePopupInSelectedToGap(VisualPopupSource.LAYOUT, atId, 0))
        assertFalse(ctrl.movePopupInSelectedToGap(VisualPopupSource.LAYOUT, atId, 1))

        // Deleting a selected popup removes ONLY that popup — parent 'a' key and row size stay intact!
        val hashId = ctrl.state.selectedKey()!!.popups.layoutPopups[1].id
        ctrl.removePopupFromSelected(VisualPopupSource.LAYOUT, hashId)
        assertEquals(listOf("@", "$"), ctrl.state.selectedKey()!!.popups.layoutPopups.map { it.label })
        assertEquals(row1KeyCountBefore, ctrl.state.rows[1].keys.size)
        assertEquals(aKey.id, ctrl.state.selectedKey()!!.id)

        // Undo restores '#', Redo removes it again
        assertTrue(ctrl.undo())
        assertEquals(listOf("@", "#", "$"), ctrl.state.selectedKey()!!.popups.layoutPopups.map { it.label })
        assertTrue(ctrl.redo())
        assertEquals(listOf("@", "$"), ctrl.state.selectedKey()!!.popups.layoutPopups.map { it.label })

        // 2. Language popup drag-to-gap on 'a' (e.g., à, á, â, ...)
        val langBefore = ctrl.state.selectedKey()!!.popups.languagePopups
        assertTrue(langBefore.size >= 3, "Expected at least 3 language popups for 'a'")
        val firstLang = langBefore[0]
        assertTrue(ctrl.movePopupInSelectedToGap(VisualPopupSource.LANGUAGE, firstLang.id, 3))
        assertEquals(firstLang.label, ctrl.state.selectedKey()!!.popups.languagePopups[2].label)
        assertTrue(ctrl.undo())
        assertEquals(firstLang.label, ctrl.state.selectedKey()!!.popups.languagePopups[0].label)

        // 3. Bottom functional row key popup drag-to-gap + safe delete (parent bottom key stays!)
        val periodKey = ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
            .first { it.role == BottomKeyRole.PERIOD }
        val bottomCountBefore = ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).size
        ctrl.selectBottomKey(periodKey.id)

        val periodPopupsBefore = ctrl.state.selectedBottomKey()!!.configFor(BottomRowContext.NORMAL).popups
        assertTrue(periodPopupsBefore.size >= 3, "Expected at least 3 Normal popups on Period key")
        val firstPeriodPopup = periodPopupsBefore[0]
        val secondPeriodPopup = periodPopupsBefore[1]

        // Drag index 0 to gap 3 -> moves to index 2
        assertTrue(ctrl.movePopupInSelectedBottomKeyToGap(firstPeriodPopup.id, 3))
        val afterDrag = ctrl.state.selectedBottomKey()!!.configFor(BottomRowContext.NORMAL).popups
        assertEquals(secondPeriodPopup.label, afterDrag[0].label)
        assertEquals(firstPeriodPopup.label, afterDrag[2].label)
        assertTrue(ctrl.state.selectedBottomKey()!!.configFor(BottomRowContext.NORMAL).popupsEdited)

        // Delete selected bottom popup removes ONLY that popup, leaving bottom row key intact
        ctrl.removePopupFromSelectedBottomKey(firstPeriodPopup.id)
        assertEquals(periodPopupsBefore.size - 1, ctrl.state.selectedBottomKey()!!.configFor(BottomRowContext.NORMAL).popups.size)
        assertEquals(bottomCountBefore, ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).size)

        // Undo restores deleted bottom popup
        assertTrue(ctrl.undo())
        assertEquals(periodPopupsBefore.size, ctrl.state.selectedBottomKey()!!.configFor(BottomRowContext.NORMAL).popups.size)
    }

    @Test
    fun perKeyVisualStyleTypeCycling_realKeyboardBackgroundAndRoundTrip() {
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(Locale.US).first().toSettingsSubtype()
        val resolver = PopupSourceResolver.create(latinIME, Locale.US, enSubtype)
        val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)
        val parsedFunc = FunctionalLayoutSerializer.loadFunctionalLayout(rawFunc, resolver)
        val rawMain = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
        val initial = VisualLayoutSerializer.loadFromLayout(
            rawContent = rawMain,
            locale = Locale.US,
            popupResolver = resolver,
            bottomKeys = parsedFunc.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty() +
                parsedFunc.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty(),
            baseLayoutName = "qwerty",
            bottomKeysByMode = parsedFunc.bottomKeysByMode,
            sideKeysByMode = parsedFunc.sideKeysByMode,
            hasRow0PlaceholderByMode = parsedFunc.hasRow0PlaceholderByMode,
        )
        val ctrl = VisualLayoutStudioController(initial, resolver)

        // 1. Cycle 'q' through Normal -> Function -> Action -> Normal + verify Undo/Redo & dirty tracking
        val qKey = ctrl.state.rows[0].keys.first { it.label == "q" }
        val wKey = ctrl.state.rows[0].keys.first { it.label == "w" }
        assertEquals(VisualKeyStyleType.NORMAL, qKey.styleType)
        ctrl.selectKey(qKey.id)

        assertTrue(ctrl.cycleSelectedKeyStyleType())
        assertEquals(VisualKeyStyleType.FUNCTION, ctrl.state.selectedKey()!!.styleType)
        assertTrue(ctrl.isMainDirty)
        assertFalse(ctrl.isBottomRowDirty)

        assertTrue(ctrl.cycleSelectedKeyStyleType())
        assertEquals(VisualKeyStyleType.ACTION, ctrl.state.selectedKey()!!.styleType)

        assertTrue(ctrl.cycleSelectedKeyStyleType())
        assertEquals(VisualKeyStyleType.NORMAL, ctrl.state.selectedKey()!!.styleType)

        // Undo returns to Action!
        assertTrue(ctrl.undo())
        assertEquals(VisualKeyStyleType.ACTION, ctrl.state.selectedKey()!!.styleType)

        // Cycle 'w' to Function
        ctrl.selectKey(wKey.id)
        assertTrue(ctrl.cycleSelectedKeyStyleType())
        assertEquals(VisualKeyStyleType.FUNCTION, ctrl.state.selectedKey()!!.styleType)

        // Placeholder spacer key cannot be cycled
        assertTrue(ctrl.insertFromPalette(0, 0, PaletteDragItem(StudioToolPresets.PLACEHOLDER_LABEL, VisualKeyType.PLACEHOLDER)))
        assertEquals(VisualKeyType.PLACEHOLDER, ctrl.state.selectedKey()!!.keyType)
        assertFalse(ctrl.cycleSelectedKeyStyleType())
        // Undo placeholder insertion so qwerty row 0 stays clean
        assertTrue(ctrl.undo())

        // 2. Cycle Row 0 Delete (Function -> Action -> Normal) & Row 1 Comma (Function -> Action -> Normal)
        val deleteKey = ctrl.state.row0FunctionalKeys(FunctionalRowMode.ALPHABET)
            .first { it.role == BottomKeyRole.DELETE_SIDE }
        assertEquals(VisualKeyStyleType.FUNCTION, deleteKey.styleType)
        ctrl.selectBottomKey(deleteKey.id)
        assertTrue(ctrl.cycleSelectedBottomKeyStyleType())
        assertEquals(VisualKeyStyleType.ACTION, ctrl.state.selectedBottomKey()!!.styleType)
        assertTrue(ctrl.cycleSelectedBottomKeyStyleType())
        assertEquals(VisualKeyStyleType.NORMAL, ctrl.state.selectedBottomKey()!!.styleType)
        assertTrue(ctrl.isBottomRowDirty)

        val commaKey = ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
            .first { it.role == BottomKeyRole.COMMA }
        assertEquals(VisualKeyStyleType.FUNCTION, commaKey.styleType)
        ctrl.selectBottomKey(commaKey.id)
        assertTrue(ctrl.cycleSelectedBottomKeyStyleType()) // Action
        assertTrue(ctrl.cycleSelectedBottomKeyStyleType()) // Normal
        assertEquals(VisualKeyStyleType.NORMAL, ctrl.state.selectedBottomKey()!!.styleType)

        // 3. Serialize both MAIN and FUNCTIONAL JSON and verify real KeyboardLayoutSet background types!
        val compiledMainJson = VisualLayoutSerializer.compileToHeliBoardJson(ctrl.state)
        val compiledFuncJson = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
            originalFunctionalContent = rawFunc,
            row0Keys = ctrl.state.row0FunctionalKeys(FunctionalRowMode.ALPHABET),
            bottomKeysByMode = ctrl.state.bottomKeysByMode,
            sideKeysByMode = ctrl.state.sideKeysByMode,
            hasRow0PlaceholderByMode = ctrl.state.hasRow0PlaceholderByMode,
        )
        assertTrue(LayoutUtilsCustom.checkLayout(compiledMainJson, latinIME))
        assertTrue(LayoutUtilsCustom.checkLayout(compiledFuncJson, latinIME))

        val mainCustomName = LayoutUtilsCustom.getLayoutName("test_style_main", LayoutType.MAIN, Locale.US)
        val funcCustomName = LayoutUtilsCustom.getLayoutName("test_style_func", LayoutType.FUNCTIONAL)
        val mainFile = LayoutUtilsCustom.getLayoutFile(mainCustomName, LayoutType.MAIN, latinIME)
        val funcFile = LayoutUtilsCustom.getLayoutFile(funcCustomName, LayoutType.FUNCTIONAL, latinIME)
        try {
            mainFile.parentFile?.mkdirs()
            funcFile.parentFile?.mkdirs()
            mainFile.writeText(compiledMainJson)
            funcFile.writeText(compiledFuncJson)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()

            val customSubtype = enSubtype
                .withLayout(LayoutType.MAIN, mainCustomName)
                .withLayout(LayoutType.FUNCTIONAL, funcCustomName)
            val richSubtype = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype.toAdditionalSubtype())
            val editorInfo = android.view.inputmethod.EditorInfo().apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, editorInfo)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(richSubtype)
                .build()

            val alphaKb = layoutSet.getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val keys = alphaKb.sortedKeys.filter { !it.isSpacer }

            val renderedQ = keys.first { it.label == "q" }
            assertEquals('q'.code, renderedQ.code)
            assertEquals(com.macboard.keyboard.keyboard.Key.BACKGROUND_TYPE_ACTION, renderedQ.backgroundType)

            val renderedW = keys.first { it.label == "w" }
            assertEquals('w'.code, renderedW.code)
            assertEquals(com.macboard.keyboard.keyboard.Key.BACKGROUND_TYPE_FUNCTIONAL, renderedW.backgroundType)

            val renderedE = keys.first { it.label == "e" }
            assertEquals('e'.code, renderedE.code)
            assertEquals(com.macboard.keyboard.keyboard.Key.BACKGROUND_TYPE_NORMAL, renderedE.backgroundType)

            val renderedDelete = keys.first { it.code == KeyCode.DELETE }
            assertEquals(com.macboard.keyboard.keyboard.Key.BACKGROUND_TYPE_NORMAL, renderedDelete.backgroundType)

            val renderedComma = keys.first { it.code == ','.code }
            assertEquals(com.macboard.keyboard.keyboard.Key.BACKGROUND_TYPE_NORMAL, renderedComma.backgroundType)

            val renderedEnter = keys.first { it.code == com.macboard.keyboard.latin.common.Constants.CODE_ENTER }
            assertEquals(com.macboard.keyboard.keyboard.Key.BACKGROUND_TYPE_ACTION, renderedEnter.backgroundType)
        } finally {
            mainFile.delete()
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
        }

        // 4. Round-trip reload into VisualLayoutState restores all 3 style types faithfully!
        val reloadedFunc = FunctionalLayoutSerializer.loadFunctionalLayout(compiledFuncJson, resolver)
        val reloadedMain = VisualLayoutSerializer.loadFromLayout(
            rawContent = compiledMainJson,
            locale = Locale.US,
            popupResolver = resolver,
            bottomKeys = reloadedFunc.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty() +
                reloadedFunc.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty(),
            baseLayoutName = "qwerty",
            bottomKeysByMode = reloadedFunc.bottomKeysByMode,
            sideKeysByMode = reloadedFunc.sideKeysByMode,
            hasRow0PlaceholderByMode = reloadedFunc.hasRow0PlaceholderByMode,
        )
        assertEquals(VisualKeyStyleType.ACTION, reloadedMain.rows[0].keys.first { it.label == "q" }.styleType)
        assertEquals(VisualKeyType.CHARACTER, reloadedMain.rows[0].keys.first { it.label == "q" }.keyType)
        assertEquals(VisualKeyStyleType.FUNCTION, reloadedMain.rows[0].keys.first { it.label == "w" }.styleType)
        assertEquals(VisualKeyType.CHARACTER, reloadedMain.rows[0].keys.first { it.label == "w" }.keyType)
        assertEquals(VisualKeyStyleType.NORMAL, reloadedMain.rows[0].keys.first { it.label == "e" }.styleType)
        assertEquals(
            VisualKeyStyleType.NORMAL,
            reloadedMain.row0FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.DELETE_SIDE }.styleType,
        )
        assertEquals(
            VisualKeyStyleType.NORMAL,
            reloadedMain.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.COMMA }.styleType,
        )
        assertEquals(
            VisualKeyStyleType.ACTION,
            reloadedMain.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET).first { it.role == BottomKeyRole.ACTION }.styleType,
        )
    }

    @Test
    fun rootOverrides_arabicEnglishBurmese_pureFunctionalJsonAndReset() {
        val arLocale = Locale.forLanguageTag("ar")
        val enLocale = Locale.US
        val myLocale = Locale.forLanguageTag("my")

        val arSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(arLocale).first().toSettingsSubtype()
        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(enLocale).first().toSettingsSubtype()
        val mySubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(myLocale).first().toSettingsSubtype()

        val funcCustomName = LayoutUtilsCustom.getLayoutName("test_pure_func_shared", LayoutType.FUNCTIONAL)
        val funcFile = LayoutUtilsCustom.getLayoutFile(funcCustomName, LayoutType.FUNCTIONAL, latinIME)

        try {
            // Ensure clean slate
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, arLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, enLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, myLocale)

            val arResolver = PopupSourceResolver.create(latinIME, arLocale, arSubtype)
            val originalArabicPunct = arResolver.resolvePunctuationPopups().map { it.label }
            assertTrue(originalArabicPunct.size >= 4, "Arabic punctuation should have diacritics")

            val rawFunc = LayoutUtils.getContent(LayoutType.FUNCTIONAL, "functional_keys", latinIME)
            val parsedFunc = FunctionalLayoutSerializer.loadFunctionalLayout(rawFunc, arResolver)
            val rawArMain = LayoutUtils.getContent(LayoutType.MAIN, "arabic", latinIME)
            val initial = VisualLayoutSerializer.loadFromLayout(
                rawContent = rawArMain,
                locale = arLocale,
                popupResolver = arResolver,
                bottomKeys = parsedFunc.sideKeysByMode[FunctionalRowMode.ALPHABET].orEmpty() +
                    parsedFunc.bottomKeysByMode[FunctionalRowMode.ALPHABET].orEmpty(),
                baseLayoutName = "arabic",
                bottomKeysByMode = parsedFunc.bottomKeysByMode,
                sideKeysByMode = parsedFunc.sideKeysByMode,
                hasRow0PlaceholderByMode = parsedFunc.hasRow0PlaceholderByMode,
            )
            val ctrl = VisualLayoutStudioController(initial, arResolver)

            // 1. In Arabic: swap period (left of space) and comma (right of space)
            val row1Before = ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
            val commaKey = row1Before.first { it.role == BottomKeyRole.COMMA }
            val periodKey = row1Before.first { it.role == BottomKeyRole.PERIOD }
            val commaIdxBefore = row1Before.indexOfFirst { it.id == commaKey.id }
            val periodIdxBefore = row1Before.indexOfFirst { it.id == periodKey.id }
            assertTrue(commaIdxBefore < periodIdxBefore, "Initially comma is left of period")

            // Move period to comma's left-of-space slot, then comma to right-of-space slot
            assertTrue(ctrl.moveBottomKeyTo(periodKey.id, commaIdxBefore))
            val afterPeriodMove = ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
            val newSpaceIdx = afterPeriodMove.indexOfFirst { it.role == BottomKeyRole.SPACE }
            assertTrue(ctrl.moveBottomKeyTo(commaKey.id, newSpaceIdx + 1))

            val row1Swapped = ctrl.state.visibleRow1FunctionalKeys(FunctionalRowMode.ALPHABET)
            val pIdx = row1Swapped.indexOfFirst { it.role == BottomKeyRole.PERIOD }
            val sIdx = row1Swapped.indexOfFirst { it.role == BottomKeyRole.SPACE }
            val cIdx = row1Swapped.indexOfFirst { it.role == BottomKeyRole.COMMA }
            assertTrue(pIdx < sIdx && sIdx < cIdx, "Expected period < space < comma after swap")

            // 2. Reorder Arabic diacritics on period's Normal popups (move last item to first!)
            ctrl.selectBottomKey(periodKey.id)
            val arPeriodPopups = ctrl.state.selectedBottomKey()!!.configFor(BottomRowContext.NORMAL).popups
            val movedDiacritic = arPeriodPopups.last()
            assertTrue(ctrl.movePopupInSelectedBottomKeyToGap(movedDiacritic.id, 0))

            // 3. Change Arabic comma base character to 'ؤ' + edit comma Normal popups (remove one_handed, add Copy)
            ctrl.selectBottomKey(commaKey.id)
            ctrl.assignBottomKeyLabel("ؤ", VisualKeyType.CHARACTER)
            val oneHandedItem = ctrl.state.selectedBottomKey()!!
                .configFor(BottomRowContext.NORMAL).popups.first { it.label == "one_handed" }
            ctrl.removePopupFromSelectedBottomKey(oneHandedItem.id)
            assertTrue(ctrl.addPopupToSelectedBottomKey("copy", VisualKeyType.ACTION))

            // Also touch URL popups on comma (keeping the smart comma item!) to verify symbolic "comma" storage
            ctrl.setBottomContext(BottomRowContext.URL)
            assertTrue(ctrl.addPopupToSelectedBottomKey("copy", VisualKeyType.ACTION))

            // 4. Persist root overrides & compile shared functional_keys.json
            assertTrue(
                StudioRootOverrideHelper.persistRootOverrides(
                    context = latinIME,
                    locale = arLocale,
                    state = ctrl.state,
                    activeLocaleComma = arResolver.labelComma,
                )
            )
            val compiledFuncJson = FunctionalLayoutSerializer.compileFunctionalJsonByMode(
                originalFunctionalContent = rawFunc,
                row0Keys = ctrl.state.row0FunctionalKeys(FunctionalRowMode.ALPHABET),
                bottomKeysByMode = ctrl.state.effectiveBottomKeysByMode(),
                sideKeysByMode = ctrl.state.effectiveSideKeysByMode(),
                hasRow0PlaceholderByMode = ctrl.state.effectiveHasRow0PlaceholderByMode(),
            )
            assertTrue(LayoutUtilsCustom.checkLayout(compiledFuncJson, latinIME))

            // Verify compiled functional_keys.json is 100% pure & language-agnostic!
            assertFalse(compiledFuncJson.contains("ؤ"), "functional_keys.json must NOT contain Arabic 'ؤ'")
            assertFalse(compiledFuncJson.contains("\u064E"), "functional_keys.json must NOT contain Arabic fatha diacritic")
            assertFalse(compiledFuncJson.contains("ـــ"), "functional_keys.json must NOT contain Arabic kashida")
            assertFalse(compiledFuncJson.contains("\"copy\""), "functional_keys.json must NOT hardcode comma popups")
            assertFalse(compiledFuncJson.contains("\"explicitPopup\""), "functional_keys.json must NOT bake explicitPopup for period/comma")
            assertTrue(compiledFuncJson.contains("\"period\""), "functional_keys.json must keep symbolic 'period'")
            assertTrue(compiledFuncJson.contains("\"comma\""), "functional_keys.json must keep symbolic 'comma'")

            // Write shared functional_keys.json and bind to Arabic, English, AND Burmese
            funcFile.parentFile?.mkdirs()
            funcFile.writeText(compiledFuncJson)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
            com.macboard.keyboard.keyboard.internal.keyboard_parser.clearCache()

            fun buildKb(
                subtype: com.macboard.keyboard.latin.settings.SettingsSubtype,
                inputType: Int = android.text.InputType.TYPE_CLASS_TEXT,
            ): com.macboard.keyboard.keyboard.Keyboard {
                val bound = subtype.withLayout(LayoutType.FUNCTIONAL, funcCustomName)
                val rich = com.macboard.keyboard.latin.RichInputMethodSubtype.get(bound.toAdditionalSubtype())
                val ei = android.view.inputmethod.EditorInfo().apply { this.inputType = inputType }
                return KeyboardLayoutSet.Builder(latinIME, ei)
                    .setKeyboardGeometry(1080, 600)
                    .setSubtype(rich)
                    .build()
                    .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            }

            // 5A. Arabic (ar): period left of space with reordered diacritic; comma right of space = 'ؤ' + Copy (no one_handed)
            val arKb = buildKb(arSubtype)
            val arSpace = arKb.sortedKeys.first { it.code == com.macboard.keyboard.latin.common.Constants.CODE_SPACE }
            val arPeriod = arKb.sortedKeys.first { it.label == "." && it.y == arSpace.y }
            val arComma = arKb.sortedKeys.first { it.label == "ؤ" && it.y == arSpace.y }
            assertTrue(arPeriod.x < arSpace.x, "Arabic period should be left of space")
            assertTrue(arComma.x > arSpace.x, "Arabic comma ('ؤ') should be right of space")
            val arPeriodPopupLabels = arPeriod.popupKeys?.mapNotNull { it.mLabel }.orEmpty()
            assertEquals(movedDiacritic.label.substringBefore("|"), arPeriodPopupLabels.first())
            val arCommaPopupCodes = arComma.popupKeys?.map { it.mCode }.orEmpty()
            assertTrue(KeyCode.CLIPBOARD_COPY in arCommaPopupCodes, "Arabic comma popup must include Copy")
            assertFalse(KeyCode.TOGGLE_ONE_HANDED_MODE in arCommaPopupCodes, "Arabic comma popup must NOT include one_handed")

            // Arabic URL & Email: smart "comma" popup resolves dynamically to 'ؤ'!
            val arUrlKb = buildKb(arSubtype, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI)
            val arUrlSlash = arUrlKb.sortedKeys.first { it.label == "/" && it.y == arSpace.y }
            assertTrue(arUrlSlash.popupKeys.orEmpty().any { it.mLabel == "ؤ" }, "Arabic URL '/' popup must resolve smart comma to 'ؤ'")
            assertTrue(arUrlSlash.popupKeys.orEmpty().any { it.mCode == KeyCode.CLIPBOARD_COPY }, "Arabic URL '/' popup must include Copy")

            val arEmailKb = buildKb(arSubtype, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            val arEmailAt = arEmailKb.sortedKeys.first { it.label == "@" && it.y == arSpace.y }
            assertTrue(arEmailAt.popupKeys.orEmpty().any { it.mLabel == "ؤ" }, "Arabic Email '@' popup must resolve smart comma to 'ؤ'")

            // 5B. English (en_US): period left of space with English punctuation (ZERO Arabic diacritics!), comma = ',' + Copy
            val enKb = buildKb(enSubtype)
            val enSpace = enKb.sortedKeys.first { it.code == com.macboard.keyboard.latin.common.Constants.CODE_SPACE }
            val enPeriod = enKb.sortedKeys.first { it.label == "." && it.y == enSpace.y }
            val enComma = enKb.sortedKeys.first { it.label == "," && it.y == enSpace.y }
            assertTrue(enPeriod.x < enSpace.x, "English period should be left of space")
            assertTrue(enComma.x > enSpace.x, "English comma should be right of space")
            val enPeriodPopups = enPeriod.popupKeys?.mapNotNull { it.mLabel }.orEmpty()
            assertTrue(enPeriodPopups.contains("?"), "English period must keep English punctuation '?'")
            assertFalse(enPeriodPopups.any { it.contains("\u064E") || it.contains("ـــ") }, "English period must have ZERO Arabic diacritics!")
            assertTrue(enComma.popupKeys.orEmpty().any { it.mCode == KeyCode.CLIPBOARD_COPY }, "English comma popup must include Copy")
            assertFalse(enComma.popupKeys.orEmpty().any { it.mCode == KeyCode.TOGGLE_ONE_HANDED_MODE }, "English comma popup must NOT include one_handed")

            // English URL & Email: smart "comma" popup resolves dynamically to ','!
            val enUrlKb = buildKb(enSubtype, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI)
            val enUrlSlash = enUrlKb.sortedKeys.first { it.label == "/" && it.y == enSpace.y }
            assertTrue(enUrlSlash.popupKeys.orEmpty().any { it.mLabel == "," }, "English URL '/' popup must resolve smart comma to ','")
            val enEmailKb = buildKb(enSubtype, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            val enEmailAt = enEmailKb.sortedKeys.first { it.label == "@" && it.y == enSpace.y }
            assertTrue(enEmailAt.popupKeys.orEmpty().any { it.mLabel == "," }, "English Email '@' popup must resolve smart comma to ','")

            // 5C. Burmese (my): period ('။') left of space, comma right of space with Copy;
            // also verify Burmese per-locale comma root override ('၊') resolves in Normal/URL/Email without affecting ar/en!
            com.macboard.keyboard.keyboard.internal.keyboard_parser.LocaleKeyTextsOverrideStore
                .setLabelOverride(latinIME, myLocale, com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.COMMA, "၊")
            val myKb = buildKb(mySubtype)
            val mySpace = myKb.sortedKeys.first { it.code == com.macboard.keyboard.latin.common.Constants.CODE_SPACE }
            val myPeriod = myKb.sortedKeys.first { it.label == "။" && it.y == mySpace.y }
            val myComma = myKb.sortedKeys.first { it.label == "၊" && it.y == mySpace.y }
            assertTrue(myPeriod.x < mySpace.x, "Burmese period ('။') should be left of space")
            assertTrue(myComma.x > mySpace.x, "Burmese comma ('၊') should be right of space")
            assertTrue(myComma.popupKeys.orEmpty().any { it.mCode == KeyCode.CLIPBOARD_COPY }, "Burmese comma popup must include Copy")
            assertFalse(myComma.popupKeys.orEmpty().any { it.mCode == KeyCode.TOGGLE_ONE_HANDED_MODE }, "Burmese comma popup must NOT include one_handed")

            val myUrlKb = buildKb(mySubtype, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI)
            val myUrlComma = myUrlKb.sortedKeys.first { it.label == "၊" && it.y == mySpace.y }
            assertTrue(myUrlComma.popupKeys.orEmpty().any { it.mCode == KeyCode.CLIPBOARD_COPY }, "Burmese URL comma popup must include Copy")
            val myEmailKb = buildKb(mySubtype, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            val myEmailComma = myEmailKb.sortedKeys.first { it.label == "၊" && it.y == mySpace.y }
            assertEquals("၊", com.macboard.keyboard.keyboard.internal.keyboard_parser.getOrCreate(latinIME, myLocale).labelComma)
            assertTrue(myEmailComma.popupKeys.orEmpty().any { it.mCode == KeyCode.CLIPBOARD_COPY || it.mCode == KeyCode.SETTINGS }, "Burmese Email comma popup must be populated")

            // 6. Reset clears both per-locale & global comma overrides, restoring factory defaults from untouched built-in backups!
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, arLocale)
            val arResetKb = buildKb(arSubtype)
            val arResetSpace = arResetKb.sortedKeys.first { it.code == com.macboard.keyboard.latin.common.Constants.CODE_SPACE }
            val arResetComma = arResetKb.sortedKeys.first { it.label == "،" && it.y == arResetSpace.y }
            assertTrue(arResetComma.popupKeys.orEmpty().any { it.mCode == KeyCode.TOGGLE_ONE_HANDED_MODE }, "Reset must restore one_handed on comma")
            assertFalse(arResetComma.popupKeys.orEmpty().any { it.mCode == KeyCode.CLIPBOARD_COPY }, "Reset must remove custom Copy from comma")
            val arResetPeriod = arResetKb.sortedKeys.first { it.label == "." && it.y == arResetSpace.y }
            assertEquals(
                originalArabicPunct.first().substringBefore("|"),
                arResetPeriod.popupKeys?.mapNotNull { it.mLabel }?.firstOrNull(),
                "Reset must restore original Arabic diacritic order from untouched assets/locale_key_texts/ar.txt",
            )
        } finally {
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, arLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, enLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, myLocale)
            funcFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
            com.macboard.keyboard.keyboard.internal.keyboard_parser.clearCache()
        }
    }

    @Test
    fun splitLanguagePriorityAndNonPriorityPopups_englishArabicGerman_andPersistence() {
        val enLocale = Locale.US
        val arLocale = Locale.forLanguageTag("ar")
        val deLocale = Locale.GERMAN

        val enSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(enLocale).first().toSettingsSubtype()
        val arSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(arLocale).first().toSettingsSubtype()
        val deSubtype = com.macboard.keyboard.latin.utils.SubtypeSettings
            .getResourceSubtypesForLocale(deLocale).first().toSettingsSubtype()

        val mainCustomName = LayoutUtilsCustom.getLayoutName("test_split_lang_popups", LayoutType.MAIN, enLocale)
        val mainFile = LayoutUtilsCustom.getLayoutFile(mainCustomName, LayoutType.MAIN, latinIME)

        try {
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, enLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, arLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, deLocale)

            // 1. English 'a': Language (priority) = empty, Language = [à, á, â, ä, æ, ã, å, ā]
            val enResolver = PopupSourceResolver.create(latinIME, enLocale, enSubtype)
            assertTrue(enResolver.resolveLanguagePriorityPopups("a").isEmpty(), "English 'a' must have empty Language (priority)")
            val enLangLabels = enResolver.resolveLanguagePopups("a").map { it.label }
            assertEquals(listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā"), enLangLabels)

            // 2. Arabic 'ا': Language (priority) = [آ, ء, أ, إ, ٱ], Language = empty
            val arResolver = PopupSourceResolver.create(latinIME, arLocale, arSubtype)
            val arPrioLabels = arResolver.resolveLanguagePriorityPopups("ا").map { it.label }
            assertEquals(listOf("آ", "ء", "أ", "إ", "ٱ"), arPrioLabels)
            assertTrue(arResolver.resolveLanguagePopups("ا").isEmpty(), "Arabic 'ا' must have empty non-priority Language")

            // 3. German 'a': Language (priority) = [ä], Language = [à, á, â, æ, ã, å, ā] (no duplicate 'ä'!)
            val deResolver = PopupSourceResolver.create(latinIME, deLocale, deSubtype)
            val dePrioLabels = deResolver.resolveLanguagePriorityPopups("a").map { it.label }
            val deLangLabels = deResolver.resolveLanguagePopups("a").map { it.label }
            assertTrue("ä" in dePrioLabels, "German 'a' Language (priority) must contain 'ä'")
            assertFalse("ä" in deLangLabels, "German 'a' non-priority Language must NOT duplicate 'ä'")
            assertTrue(listOf("à", "á", "â", "æ", "ã", "å", "ā").all { it in deLangLabels })

            // 4. Edit BOTH Language (priority) AND Language on English 'a' + verify Undo/Redo, Reset popups, and Save persistence!
            val rawQwerty = LayoutUtils.getContent(LayoutType.MAIN, "qwerty", latinIME)
            val initial = VisualLayoutSerializer.loadFromLayout(
                rawContent = rawQwerty,
                locale = enLocale,
                popupResolver = enResolver,
                baseLayoutName = "qwerty",
            )
            val ctrl = VisualLayoutStudioController(initial, enResolver)
            val aKey = ctrl.state.rows[1].keys.first { it.label == "a" }
            ctrl.selectKey(aKey.id)

            // Add priority popups to English 'a' and reorder them
            assertTrue(ctrl.addPopupToSelected("ă", VisualKeyType.CHARACTER, VisualPopupSource.LANGUAGE_PRIORITY))
            assertTrue(ctrl.addPopupToSelected("ą", VisualKeyType.CHARACTER, VisualPopupSource.LANGUAGE_PRIORITY))
            val prioItems = ctrl.state.selectedKey()!!.popups.languagePriorityPopups
            assertEquals(listOf("ă", "ą"), prioItems.map { it.label })
            assertTrue(ctrl.movePopupInSelectedToGap(VisualPopupSource.LANGUAGE_PRIORITY, prioItems[1].id, 0))
            assertEquals(listOf("ą", "ă"), ctrl.state.selectedKey()!!.popups.languagePriorityPopups.map { it.label })

            // Delete 'ä' from non-priority Language row on English 'a'
            val äItem = ctrl.state.selectedKey()!!.popups.languagePopups.first { it.label == "ä" }
            ctrl.removePopupFromSelected(VisualPopupSource.LANGUAGE, äItem.id)
            assertFalse("ä" in ctrl.state.selectedKey()!!.popups.languagePopups.map { it.label })

            // Undo restores 'ä', Redo removes it again
            assertTrue(ctrl.undo())
            assertTrue("ä" in ctrl.state.selectedKey()!!.popups.languagePopups.map { it.label })
            assertTrue(ctrl.redo())
            assertFalse("ä" in ctrl.state.selectedKey()!!.popups.languagePopups.map { it.label })

            // Persist priority root override + compiled MAIN JSON and verify through real KeyboardLayoutSet!
            assertTrue(StudioRootOverrideHelper.persistRootOverrides(latinIME, enLocale, ctrl.state, enResolver.labelComma))
            val compiledMain = VisualLayoutSerializer.compileToHeliBoardJson(ctrl.state)
            assertTrue(LayoutUtilsCustom.checkLayout(compiledMain, latinIME))
            mainFile.parentFile?.mkdirs()
            mainFile.writeText(compiledMain)
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
            com.macboard.keyboard.keyboard.internal.keyboard_parser.clearCache()

            // Verify English priority root override persisted cleanly in filesDir/locale_key_texts/en.txt!
            val reloadedEnResolver = PopupSourceResolver.create(latinIME, enLocale, enSubtype)
            assertEquals(listOf("ą", "ă"), reloadedEnResolver.resolveLanguagePriorityPopups("a").map { it.label })

            // Verify real KeyboardLayoutSet renders exact popups ('ą', 'ă' first, 'ä' removed!)
            val customSubtype = enSubtype.withLayout(LayoutType.MAIN, mainCustomName)
            val rich = com.macboard.keyboard.latin.RichInputMethodSubtype.get(customSubtype.toAdditionalSubtype())
            val ei = android.view.inputmethod.EditorInfo().apply { inputType = android.text.InputType.TYPE_CLASS_TEXT }
            val kb = KeyboardLayoutSet.Builder(latinIME, ei)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(rich)
                .build()
                .getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val renderedA = kb.sortedKeys.first { it.label == "a" }
            val renderedAPopups = renderedA.popupKeys?.mapNotNull { it.mLabel }.orEmpty()
            assertTrue("ą" in renderedAPopups && "ă" in renderedAPopups, "Rendered 'a' must include added priority popups")
            assertFalse("ä" in renderedAPopups, "Rendered 'a' must exclude deleted 'ä'")

            // Reset popups restores defaults cleanly
            ctrl.resetSelectedKeyPopups()
            assertTrue(ctrl.state.selectedKey()!!.popups.languagePriorityPopups.isEmpty())
            assertTrue("ä" in ctrl.state.selectedKey()!!.popups.languagePopups.map { it.label })
        } finally {
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, enLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, arLocale)
            StudioRootOverrideHelper.resetAllRootOverrides(latinIME, deLocale)
            mainFile.delete()
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutParser.clearCache()
            com.macboard.keyboard.keyboard.internal.keyboard_parser.clearCache()
        }
    }
}
