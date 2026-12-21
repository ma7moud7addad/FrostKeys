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
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.SubtypeUtilsAdditional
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

    @Test fun legacyArabicPcAndHijaiEnabledSubtypesAreMigratedAndDeduplicated() {
        val prefs = latinIME.prefs()
        val arLocale = LayoutUtils.LANGUAGE_ARABIC.constructLocale()
        val canonicalAr = SubtypeSettings.getResourceSubtypesForLocale(arLocale).single().toSettingsSubtype()
        val legacyPc = canonicalAr.withLayout(LayoutType.MAIN, LayoutUtils.LAYOUT_ARABIC_PC)
        val legacyHijai = canonicalAr.withLayout(LayoutType.MAIN, LayoutUtils.LAYOUT_ARABIC_HIJAI)

        prefs.edit()
            .putString(Settings.PREF_ADDITIONAL_SUBTYPES, "")
            .putString(Settings.PREF_ENABLED_SUBTYPES, SubtypeSettings.createPrefSubtypes(listOf(canonicalAr, legacyPc, legacyHijai)))
            .putString(Settings.PREF_SELECTED_SUBTYPE, legacyPc.toPref())
            .apply()

        SubtypeSettings.reloadEnabledSubtypes(latinIME)

        val enabled = SubtypeSettings.getEnabledSubtypes(false)
        assertEquals(1, enabled.size)
        assertEquals(LayoutUtils.LAYOUT_ARABIC, enabled.single().mainLayoutName())
        assertEquals(canonicalAr, SubtypeSettings.getSelectedSubtype(prefs).toSettingsSubtype())
    }
}
