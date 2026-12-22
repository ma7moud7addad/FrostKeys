package com.macboard.keyboard

import com.macboard.keyboard.keyboard.KeyboardId
import com.macboard.keyboard.keyboard.KeyboardLayoutSet
import com.macboard.keyboard.keyboard.internal.KeyboardParams
import com.macboard.keyboard.keyboard.internal.keyboard_parser.POPUP_KEYS_NORMAL
import com.macboard.keyboard.keyboard.internal.keyboard_parser.addLocaleKeyTextsToParams
import com.macboard.keyboard.latin.LatinIME
import com.macboard.keyboard.latin.common.LocaleUtils.constructLocale
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import com.macboard.keyboard.latin.utils.LayoutType
import com.macboard.keyboard.latin.utils.LayoutUtils
import com.macboard.keyboard.latin.utils.POPUP_KEYS_LAYOUT
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils.displayName
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.SubtypeUtilsAdditional
import com.macboard.keyboard.latin.utils.locale
import com.macboard.keyboard.latin.utils.mainLayoutName
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.latin.utils.withMainLayoutAndLocaleDefaults
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowInputMethodManager2::class
])
class SubtypeTest {
    private lateinit var latinIME: LatinIME
    private lateinit var params: KeyboardParams

    @BeforeTest fun setUp() {
        latinIME = Robolectric.setupService(LatinIME::class.java)
        ShadowLog.setupLogging()
        ShadowLog.stream = System.out
        params = KeyboardParams()
        params.mId = KeyboardLayoutSet.getFakeKeyboardId(KeyboardId.ELEMENT_ALPHABET)
        params.mPopupKeyOrder.add(POPUP_KEYS_LAYOUT)
        addLocaleKeyTextsToParams(latinIME, params, POPUP_KEYS_NORMAL)
    }

    @Test fun emptyAdditionalSubtypesResultsInEmptyList() {
        // avoid issues where empty string results in additional subtype for undefined locale
        val prefs = latinIME.prefs()
        prefs.edit().putString(Settings.PREF_ADDITIONAL_SUBTYPES, "").apply()
        assertTrue(SubtypeSettings.getAdditionalSubtypes().isEmpty())
        val from = SubtypeSettings.getResourceSubtypesForLocale("es".constructLocale()).first()

        // no change, and "changed" subtype actually is resource subtype -> still expect empty list
        SubtypeUtilsAdditional.changeAdditionalSubtype(from.toSettingsSubtype(), from.toSettingsSubtype(), latinIME)
        assertEquals(emptyList(), SubtypeSettings.getAdditionalSubtypes().map { it.toSettingsSubtype() })
    }

    @Test fun subtypeStaysEnabledOnEdits() {
        val prefs = latinIME.prefs()
        prefs.edit()
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, "")
            .apply() // clear for test isolation (default_backup.zip pre-enables subtypes on fresh install)
        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        // edit enabled resource subtype
        val from = SubtypeSettings.getResourceSubtypesForLocale("es".constructLocale()).first()
        SubtypeSettings.addEnabledSubtype(prefs, from)
        val to = from.toSettingsSubtype().withLayout(LayoutType.SYMBOLS, "symbols_arabic")
        SubtypeUtilsAdditional.changeAdditionalSubtype(from.toSettingsSubtype(), to, latinIME)
        assertEquals(to, SubtypeSettings.getEnabledSubtypes(false).single().toSettingsSubtype())

        // change the new subtype to effectively be the same as original resource subtype
        val toNew = to.withoutLayout(LayoutType.SYMBOLS)
        assertEquals(from.toSettingsSubtype(), toNew)
        SubtypeUtilsAdditional.changeAdditionalSubtype(to, toNew, latinIME)
        assertEquals(emptyList(), SubtypeSettings.getAdditionalSubtypes().map { it.toSettingsSubtype() })
        assertEquals(from.toSettingsSubtype(), SubtypeSettings.getEnabledSubtypes(false).single().toSettingsSubtype())
    }

    @Test fun burmeseResourceSubtypeIsAvailable() {
        val subtype = SubtypeSettings.getResourceSubtypesForLocale("my".constructLocale()).single()
        assertEquals(LayoutUtils.LAYOUT_MYANMAR_G, subtype.mainLayoutName())
        assertTrue(!subtype.extraValue.contains("SYMBOLS:"))
        assertTrue(subtype.extraValue.contains("EmojiCapable"))
        assertTrue(!subtype.isAsciiCapable)

        val layouts = LayoutUtils.getAvailableLayouts(LayoutType.MAIN, latinIME, "my".constructLocale()).toList()
        assertEquals(LayoutUtils.LAYOUT_MYANMAR_G, layouts[0])
        assertTrue(LayoutUtils.LAYOUT_MYANMAR_BASIC in layouts)

        val basicSubtype = subtype.toSettingsSubtype().withMainLayoutAndLocaleDefaults(LayoutUtils.LAYOUT_MYANMAR_BASIC)
        assertEquals(LayoutUtils.LAYOUT_MYANMAR_BASIC, basicSubtype.mainLayoutName())
        assertEquals(LayoutUtils.LAYOUT_MYANMAR_BASIC_SYMBOLS, basicSubtype.layoutName(LayoutType.SYMBOLS))

        val defaultSubtype = basicSubtype.withMainLayoutAndLocaleDefaults(LayoutUtils.LAYOUT_MYANMAR_G)
        assertEquals(LayoutUtils.LAYOUT_MYANMAR_G, defaultSubtype.mainLayoutName())
        assertEquals(null, defaultSubtype.layoutName(LayoutType.SYMBOLS))
    }

    @Test fun arabicConsolidatedToSingleLanguageWithAllThreeLayouts() {
        val prefs = latinIME.prefs()
        prefs.edit()
            .remove(Settings.PREF_ARABIC_PRESET_LAYOUT)
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, "")
            .putString(Settings.PREF_SELECTED_SUBTYPE, "")
            .apply()
        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        val arLocale = LayoutUtils.LANGUAGE_ARABIC.constructLocale()
        val resourceSubtypes = SubtypeSettings.getResourceSubtypesForLocale(arLocale)
        assertEquals(1, resourceSubtypes.size)
        assertEquals(LayoutUtils.LAYOUT_ARABIC, resourceSubtypes.single().mainLayoutName())

        val layouts = LayoutUtils.getAvailableLayouts(LayoutType.MAIN, latinIME, arLocale).toList()
        assertEquals(
            listOf(LayoutUtils.LAYOUT_ARABIC, LayoutUtils.LAYOUT_ARABIC_PC, LayoutUtils.LAYOUT_ARABIC_HIJAI),
            layouts
        )
        assertTrue(SubtypeLocaleUtils.getLayoutDisplayNameInSystemLocale(LayoutUtils.LAYOUT_ARABIC_PC, arLocale).contains("PC"))
        assertTrue(SubtypeLocaleUtils.getLayoutDisplayNameInSystemLocale(LayoutUtils.LAYOUT_ARABIC_HIJAI, arLocale).contains("Hija'i"))
    }

    @Test fun arabicDropdownEndToEndSwitchesLiveKeyboardAndKeepsSingleEntry() {
        val prefs = latinIME.prefs()
        val arLocale = LayoutUtils.LANGUAGE_ARABIC.constructLocale()
        prefs.edit()
            .remove(Settings.PREF_ARABIC_PRESET_LAYOUT)
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, "")
            .putString(Settings.PREF_SELECTED_SUBTYPE, "")
            .apply()
        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        val initialAr = SubtypeSettings.getResourceSubtypesForLocale(arLocale).single()
        val baseDisplayName = initialAr.displayName()
        val initialSubtypeId = initialAr.hashCode()
        SubtypeSettings.addEnabledSubtype(prefs, initialAr)
        SubtypeSettings.setSelectedSubtype(prefs, initialAr)
        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        fun assertArabicKeyboard(
            subtype: android.view.inputmethod.InputMethodSubtype,
            expectedLetterCount: Int,
            expectedTopRow: List<Char>,
            label: String,
        ) {
            val layoutSet = KeyboardLayoutSet.Builder(latinIME, null)
                .setKeyboardGeometry(1080, 600)
                .setSubtype(com.macboard.keyboard.latin.RichInputMethodSubtype.get(subtype))
                .build()
            val alphabetKeyboard = layoutSet.getKeyboard(KeyboardId.ELEMENT_ALPHABET)
            val hasShiftKey = alphabetKeyboard.sortedKeys.any {
                it.code == com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.SHIFT
            }
            assertTrue(!hasShiftKey, "$label must not render a Shift key")

            val arabicLetters = alphabetKeyboard.sortedKeys.filter {
                it.code > 0
                    && Character.isLetter(it.code)
                    && com.macboard.keyboard.latin.utils.ScriptUtils.isLetterPartOfScript(
                        it.code,
                        com.macboard.keyboard.latin.utils.ScriptUtils.SCRIPT_ARABIC
                    )
            }
            assertEquals(expectedLetterCount, arabicLetters.size, "Unexpected Arabic letter count for $label")

            val minY = arabicLetters.minOf { it.y }
            val topRowChars = arabicLetters
                .filter { it.y == minY }
                .sortedBy { it.x }
                .map { it.code.toChar() }
            assertTrue(
                topRowChars == expectedTopRow || topRowChars == expectedTopRow.reversed(),
                "Unexpected top row for $label: $topRowChars (expected $expectedTopRow)"
            )
        }

        // 1. Switch from Arabic -> Arabic (PC) using exact dropdown handler
        var current = initialAr.toSettingsSubtype()
        current = SubtypeUtilsAdditional.selectMainLayout(current, LayoutUtils.LAYOUT_ARABIC_PC, latinIME)
        assertEquals(LayoutUtils.LAYOUT_ARABIC_PC, current.mainLayoutName())
        assertTrue(current.hasExtraValueOf(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))

        val enabledAfterPc = SubtypeSettings.getEnabledSubtypes(false).filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, enabledAfterPc.size)
        val pcSubtype = enabledAfterPc.single()
        assertEquals(LayoutUtils.LAYOUT_ARABIC_PC, pcSubtype.mainLayoutName())
        assertTrue(pcSubtype.containsExtraValueKey(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))
        assertTrue(pcSubtype.hashCode() != initialSubtypeId, "arabic_pc must have distinct subtypeId to invalidate keyboard cache")
        assertEquals(pcSubtype, SubtypeSettings.getSelectedSubtype(prefs))
        assertArabicKeyboard(pcSubtype, 29, listOf('ض', 'ص', 'ق', 'ف', 'غ', 'ع', 'ه', 'خ', 'ح', 'ج'), "arabic_pc")

        val allArabicAfterPc = SubtypeSettings.getAllAvailableSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, allArabicAfterPc.size)
        assertTrue(!SubtypeSettings.showsAsCustomSubtype(allArabicAfterPc.single()))
        assertTrue(SubtypeSettings.isArabicPresetSubtype(current))
        assertEquals("$baseDisplayName (PC)", allArabicAfterPc.single().displayName())

        // 2. Switch from Arabic (PC) -> Arabic (Hija'i) using exact dropdown handler
        current = SubtypeUtilsAdditional.selectMainLayout(current, LayoutUtils.LAYOUT_ARABIC_HIJAI, latinIME)
        assertEquals(LayoutUtils.LAYOUT_ARABIC_HIJAI, current.mainLayoutName())
        assertTrue(current.hasExtraValueOf(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))

        val enabledAfterHijai = SubtypeSettings.getEnabledSubtypes(false).filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, enabledAfterHijai.size)
        val hijaiSubtype = enabledAfterHijai.single()
        assertEquals(LayoutUtils.LAYOUT_ARABIC_HIJAI, hijaiSubtype.mainLayoutName())
        assertTrue(hijaiSubtype.containsExtraValueKey(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))
        assertTrue(hijaiSubtype.hashCode() != pcSubtype.hashCode() && hijaiSubtype.hashCode() != initialSubtypeId)
        assertEquals(hijaiSubtype, SubtypeSettings.getSelectedSubtype(prefs))
        assertArabicKeyboard(hijaiSubtype, 32, listOf('ز', 'ر', 'ذ', 'د', 'خ', 'ح', 'ج', 'ث', 'ت', 'ب', 'ا'), "arabic_hijai")

        val allArabicAfterHijai = SubtypeSettings.getAllAvailableSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, allArabicAfterHijai.size)
        assertTrue(!SubtypeSettings.showsAsCustomSubtype(allArabicAfterHijai.single()))
        assertTrue(SubtypeSettings.isArabicPresetSubtype(current))
        assertEquals("$baseDisplayName (Hija'i)", allArabicAfterHijai.single().displayName())

        // 3. Switch back from Arabic (Hija'i) -> Arabic using exact dropdown handler
        current = SubtypeUtilsAdditional.selectMainLayout(current, LayoutUtils.LAYOUT_ARABIC, latinIME)
        assertEquals(LayoutUtils.LAYOUT_ARABIC, current.mainLayoutName())
        assertTrue(current.hasExtraValueOf(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))

        val enabledAfterDefault = SubtypeSettings.getEnabledSubtypes(false).filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, enabledAfterDefault.size)
        val defaultSubtype = enabledAfterDefault.single()
        assertEquals(LayoutUtils.LAYOUT_ARABIC, defaultSubtype.mainLayoutName())
        assertTrue(defaultSubtype.containsExtraValueKey(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))
        assertEquals(emptyList(), SubtypeSettings.getAdditionalSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC })
        assertArabicKeyboard(defaultSubtype, 32, listOf('ض', 'ص', 'ث', 'ق', 'ف', 'غ', 'ع', 'ه', 'خ', 'ح', 'ج'), "arabic")

        val allArabicAfterDefault = SubtypeSettings.getAllAvailableSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, allArabicAfterDefault.size)
        assertTrue(!SubtypeSettings.showsAsCustomSubtype(allArabicAfterDefault.single()))
        assertEquals(baseDisplayName, allArabicAfterDefault.single().displayName())
    }

    @Test fun arabicPencilCustomLayoutReplacesSingleArabicEntryWithoutDuplicate() {
        val prefs = latinIME.prefs()
        val arLocale = LayoutUtils.LANGUAGE_ARABIC.constructLocale()
        prefs.edit()
            .remove(Settings.PREF_ARABIC_PRESET_LAYOUT)
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, "")
            .putString(Settings.PREF_SELECTED_SUBTYPE, "")
            .apply()
        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        val initialAr = SubtypeSettings.getResourceSubtypesForLocale(arLocale).single()
        SubtypeSettings.addEnabledSubtype(prefs, initialAr)
        val current = initialAr.toSettingsSubtype()

        val customLayoutName = "custom.arabic_test"
        val edited = current.withLayout(LayoutType.MAIN, customLayoutName)
        SubtypeUtilsAdditional.changeAdditionalSubtype(current, edited, latinIME)

        val allArabic = SubtypeSettings.getAllAvailableSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, allArabic.size, "Saving an edited custom Arabic layout must replace the single Arabic row, not duplicate it")
        assertEquals(customLayoutName, allArabic.single().mainLayoutName())
        assertTrue(SubtypeSettings.showsAsCustomSubtype(allArabic.single()))

        val enabledAr = SubtypeSettings.getEnabledSubtypes(false).filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, enabledAr.size)
        assertEquals(customLayoutName, enabledAr.single().mainLayoutName())

        // Switching back to built-in Arabic removes the custom additional subtype and keeps count == 1
        SubtypeUtilsAdditional.selectMainLayout(edited, LayoutUtils.LAYOUT_ARABIC, latinIME)
        assertEquals(1, SubtypeSettings.getAllAvailableSubtypes().count { it.locale().language == LayoutUtils.LANGUAGE_ARABIC })
        assertEquals(emptyList(), SubtypeSettings.getAdditionalSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC })
    }

    @Test fun arabicMigrationDeduplicatesGhostAndLegacyPresetEntries() {
        val prefs = latinIME.prefs()
        val arLocale = LayoutUtils.LANGUAGE_ARABIC.constructLocale()
        prefs.edit()
            .remove(Settings.PREF_ARABIC_PRESET_LAYOUT)
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, "")
            .putString(Settings.PREF_SELECTED_SUBTYPE, "")
            .apply()
        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        val canonicalAr = SubtypeSettings.getResourceSubtypesForLocale(arLocale).single().toSettingsSubtype()
        val ghostHijai = canonicalAr
            .withLayout(LayoutType.MAIN, LayoutUtils.LAYOUT_ARABIC_HIJAI)
            .without(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY)

        prefs.edit()
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, SubtypeSettings.createPrefSubtypes(listOf(ghostHijai)))
            .putString(Settings.PREF_ENABLED_SUBTYPES, SubtypeSettings.createPrefSubtypes(listOf(canonicalAr, ghostHijai)))
            .putString(Settings.PREF_SELECTED_SUBTYPE, ghostHijai.toPref())
            .apply()

        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        val allArabic1 = SubtypeSettings.getAllAvailableSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, allArabic1.size)
        assertEquals(LayoutUtils.LAYOUT_ARABIC_HIJAI, allArabic1.single().mainLayoutName())
        assertTrue(!SubtypeSettings.showsAsCustomSubtype(allArabic1.single()))
        assertTrue(allArabic1.single().containsExtraValueKey(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))
        assertEquals(1, SubtypeSettings.getEnabledSubtypes(false).size)
        assertEquals(LayoutUtils.LAYOUT_ARABIC_HIJAI, SubtypeSettings.getSelectedSubtype(prefs).mainLayoutName())

        // Legacy PREF_ARABIC_PRESET_LAYOUT + stale enabled MAIN:arabic_pc migration
        val stalePc = canonicalAr.withLayout(LayoutType.MAIN, LayoutUtils.LAYOUT_ARABIC_PC)
        prefs.edit()
            .putString(Settings.PREF_ARABIC_PRESET_LAYOUT, LayoutUtils.LAYOUT_ARABIC_PC)
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, SubtypeSettings.createPrefSubtypes(listOf(stalePc)))
            .putString(Settings.PREF_SELECTED_SUBTYPE, canonicalAr.toPref())
            .apply()

        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        assertTrue(!prefs.contains(Settings.PREF_ARABIC_PRESET_LAYOUT))
        val allArabic2 = SubtypeSettings.getAllAvailableSubtypes().filter { it.locale().language == LayoutUtils.LANGUAGE_ARABIC }
        assertEquals(1, allArabic2.size)
        assertEquals(LayoutUtils.LAYOUT_ARABIC_PC, allArabic2.single().mainLayoutName())
        assertTrue(allArabic2.single().containsExtraValueKey(com.macboard.keyboard.latin.common.Constants.Subtype.ExtraValue.NO_SHIFT_KEY))
        assertTrue(!SubtypeSettings.showsAsCustomSubtype(allArabic2.single()))
        assertEquals(LayoutUtils.LAYOUT_ARABIC_PC, SubtypeSettings.getEnabledSubtypes(false).single().mainLayoutName())
        assertEquals(LayoutUtils.LAYOUT_ARABIC_PC, SubtypeSettings.getSelectedSubtype(prefs).mainLayoutName())
    }

    @Test fun universalLanguageLayoutDisplayNameAndNoCustomSubtitle() {
        val arLocale = LayoutUtils.LANGUAGE_ARABIC.constructLocale()
        val arBase = SubtypeSettings.getResourceSubtypesForLocale(arLocale).single()
        val arPc = arBase.toSettingsSubtype().withMainLayoutAndLocaleDefaults(LayoutUtils.LAYOUT_ARABIC_PC).toAdditionalSubtype()
        val arHijai = arBase.toSettingsSubtype().withMainLayoutAndLocaleDefaults(LayoutUtils.LAYOUT_ARABIC_HIJAI).toAdditionalSubtype()
        val customLayoutName = com.macboard.keyboard.latin.utils.LayoutUtilsCustom.getLayoutName("new lay out", LayoutType.MAIN, arLocale)
        val arCustom = arBase.toSettingsSubtype().withLayout(LayoutType.MAIN, customLayoutName).toAdditionalSubtype()

        val enGb = SubtypeSettings.getResourceSubtypesForLocale("en_GB".constructLocale()).single()
        val enGbDvorak = enGb.toSettingsSubtype().withLayout(LayoutType.MAIN, "dvorak").toAdditionalSubtype()
        val fr = SubtypeSettings.getResourceSubtypesForLocale("fr".constructLocale()).single()
        val es = SubtypeSettings.getResourceSubtypesForLocale("es".constructLocale()).single()

        // 1. Arabic display names: no redundant "Arabic (Arabic)" and no double-wrapping "Arabic (Arabic (PC))"
        assertEquals("Arabic", arBase.displayName(java.util.Locale.US))
        assertEquals("Arabic (PC)", arPc.displayName(java.util.Locale.US))
        assertEquals("Arabic (Hija'i)", arHijai.displayName(java.util.Locale.US))
        assertEquals("Arabic (new lay out)", arCustom.displayName(java.util.Locale.US))

        // 2. Other languages consistently use "<Language> (<Layout>)"
        assertTrue(enGb.displayName(java.util.Locale.US).endsWith(" (QWERTY)"))
        assertTrue(enGbDvorak.displayName(java.util.Locale.US).endsWith(" (Dvorak)"))
        assertEquals("French (AZERTY)", fr.displayName(java.util.Locale.US))
        assertEquals("Spanish (QWERTY+)", es.displayName(java.util.Locale.US))

        // 3. "Custom subtype" subtitle is never shown for preset or custom layouts
        for (st in listOf(arBase, arPc, arHijai, arCustom, enGb, enGbDvorak, fr, es)) {
            assertEquals(null, com.macboard.keyboard.settings.screens.subtypeRowSubtitle(st, latinIME.resources))
        }
    }
}
