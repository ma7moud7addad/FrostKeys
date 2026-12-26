// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.macboard.keyboard.latin.LatinIME
import com.macboard.keyboard.latin.utils.SubtypeSettings
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class SpacebarTextHelperTest {
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = Robolectric.buildService(LatinIME::class.java).create().get()
        prefs = context.getSharedPreferences("spacebar_text_helper_test", Context.MODE_PRIVATE)
        prefs.edit { clear() }
    }

    @Test
    fun deduplicateSubtypesByLanguage_handlesSingleTwoAndMultiWithRegionDedup() {
        val ar = SubtypeSettings.getResourceSubtypesForLocale(Locale.forLanguageTag("ar")).first()
        val enUs = SubtypeSettings.getResourceSubtypesForLocale(Locale.US).first()
        val enGb = SubtypeSettings.getResourceSubtypesForLocale(Locale.UK).first()
        val ru = SubtypeSettings.getResourceSubtypesForLocale(Locale.forLanguageTag("ru")).first()
        val fr = SubtypeSettings.getResourceSubtypesForLocale(Locale.FRENCH).first()
        val de = SubtypeSettings.getResourceSubtypesForLocale(Locale.GERMAN).first()

        // 1 language: Arabic only
        val single = SpacebarTextHelper.deduplicateSubtypesByLanguage(listOf(ar), Locale.ENGLISH)
        assertEquals(listOf("ar"), single.map { it.languageCode })
        assertEquals(listOf("Arabic"), single.map { it.displayName })

        // 2 languages: Arabic + English
        val two = SpacebarTextHelper.deduplicateSubtypesByLanguage(listOf(ar, enUs), Locale.ENGLISH)
        assertEquals(listOf("ar", "en"), two.map { it.languageCode })
        assertEquals(listOf("Arabic", "English"), two.map { it.displayName })

        // Multiple languages with en_US + en_GB deduplicated into ONE English entry preserving order
        val multi = SpacebarTextHelper.deduplicateSubtypesByLanguage(
            listOf(ar, enUs, enGb, ru, fr, de),
            Locale.ENGLISH,
        )
        assertEquals(listOf("ar", "en", "ru", "fr", "de"), multi.map { it.languageCode })
        assertEquals(listOf("Arabic", "English", "Russian", "French", "German"), multi.map { it.displayName })
    }

    @Test
    fun legacyArabicAndEnglishPrefsMigrateAutomatically() {
        prefs.edit {
            putString(Settings.PREF_SPACE_BAR_TEXT_ARABIC, "مسافة")
            putString(Settings.PREF_SPACE_BAR_TEXT_ENGLISH, "space")
        }

        val migrated = SpacebarTextHelper.loadPerLanguageMap(prefs)
        assertEquals("مسافة", migrated["ar"])
        assertEquals("space", migrated["en"])
        assertEquals("مسافة", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.forLanguageTag("ar")))
        assertEquals("space", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.US))
        assertEquals("space", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.UK))
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.FRENCH))
    }

    @Test
    fun perLanguageSaveLookupSummaryAndDefaultReset() {
        val entries = listOf(
            SpacebarTextHelper.EnabledLanguageEntry("ar", "Arabic"),
            SpacebarTextHelper.EnabledLanguageEntry("en", "English"),
            SpacebarTextHelper.EnabledLanguageEntry("ru", "Russian"),
            SpacebarTextHelper.EnabledLanguageEntry("fr", "French"),
            SpacebarTextHelper.EnabledLanguageEntry("de", "German"),
        )

        SpacebarTextHelper.savePerLanguageTexts(
            prefs,
            mapOf(
                "ar" to "مسافة",
                "en" to "space",
                "ru" to "Пробел",
                "fr" to "Espace",
                "de" to "",
            ),
        )

        assertEquals("مسافة", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.forLanguageTag("ar")))
        assertEquals("space", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.US))
        assertEquals("Пробел", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.forLanguageTag("ru")))
        assertEquals("Espace", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.FRENCH))
        // Explicit empty string stays empty (so keyboard falls back to language name instead of "MacBoard")
        assertEquals("", SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.GERMAN))
        // Unset language falls back cleanly to default
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.forLanguageTag("my")))

        assertEquals("مسافة / space / Пробел / Espace", SpacebarTextHelper.formatSummary(prefs, entries))

        // Reset displayed languages back to defaults
        SpacebarTextHelper.resetLanguagesToDefault(prefs, entries.map { it.languageCode })
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.forLanguageTag("ar")))
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.US))
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.forLanguageTag("ru")))
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.FRENCH))
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.resolveSpaceBarText(prefs, Locale.GERMAN))
        assertEquals(Defaults.PREF_SPACE_BAR_TEXT, SpacebarTextHelper.formatSummary(prefs, entries))
    }
}
