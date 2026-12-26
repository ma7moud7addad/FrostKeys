// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin.settings

import android.content.Context
import android.content.SharedPreferences
import android.view.inputmethod.InputMethodSubtype
import androidx.core.content.edit
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils
import com.macboard.keyboard.latin.utils.SubtypeSettings
import com.macboard.keyboard.latin.utils.locale
import com.macboard.keyboard.latin.utils.prefs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/**
 * Dynamic per-language custom spacebar text storage, legacy migration (`ar`/`en`), enabled-language
 * deduplication, and runtime lookup shared by the live keyboard, Settings UI, and Layout Studio.
 */
object SpacebarTextHelper {
    data class EnabledLanguageEntry(
        val languageCode: String,
        val displayName: String,
    )

    /**
     * Returns deduplicated enabled languages in the user's enabled order from
     * [SubtypeSettings.getEnabledSubtypes], falling back to the active subtype if empty.
     */
    fun getEnabledLanguages(context: Context): List<EnabledLanguageEntry> {
        val enabled = SubtypeSettings.getEnabledSubtypes(true)
        val source = enabled.ifEmpty { listOf(SubtypeSettings.getSelectedSubtype(context.prefs())) }
        return deduplicateSubtypesByLanguage(source)
    }

    /**
     * Pure helper: deduplicates [subtypes] by `locale.language` (e.g., `en_US` + `en_GB` -> single
     * `"en"` entry) preserving first-seen order and clean localized display names.
     */
    fun deduplicateSubtypesByLanguage(
        subtypes: List<InputMethodSubtype>,
        displayLocale: Locale = Locale.getDefault(),
    ): List<EnabledLanguageEntry> {
        val seen = LinkedHashMap<String, EnabledLanguageEntry>()
        for (subtype in subtypes) {
            val loc = subtype.locale()
            val code = languageKeyFor(loc)
            if (code.isEmpty() || seen.containsKey(code)) continue
            val rawName = if (loc.toLanguageTag() == SubtypeLocaleUtils.NO_LANGUAGE) {
                SubtypeLocaleUtils.getSubtypeLanguageDisplayName(loc)
            } else {
                loc.getDisplayLanguage(displayLocale).takeIf { it.isNotBlank() && it != code }
                    ?: SubtypeLocaleUtils.getSubtypeLanguageDisplayName(loc)
            }
            val displayName = rawName.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(displayLocale) else ch.toString()
            }
            seen[code] = EnabledLanguageEntry(languageCode = code, displayName = displayName)
        }
        return seen.values.toList()
    }

    @JvmStatic
    fun languageKeyFor(locale: Locale): String =
        locale.language.ifEmpty { locale.toLanguageTag() }

    /**
     * Loads the per-language custom spacebar text map from [prefs], seamlessly migrating any legacy
     * `PREF_SPACE_BAR_TEXT_ARABIC` / `PREF_SPACE_BAR_TEXT_ENGLISH` values when not yet present in
     * the dynamic JSON map.
     */
    @JvmStatic
    fun loadPerLanguageMap(prefs: SharedPreferences): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val rawJson = prefs.getString(Settings.PREF_SPACE_BAR_TEXT_PER_LANGUAGE, null)
        if (!rawJson.isNullOrBlank()) {
            runCatching {
                val obj = Json.parseToJsonElement(rawJson).jsonObject
                for ((k, v) in obj) {
                    val text = v.jsonPrimitive.contentOrNull
                    if (k.isNotEmpty() && text != null) {
                        map[k] = text
                    }
                }
            }
        }
        // Seamless migration from legacy Arabic/English keys without losing existing user values
        if (!map.containsKey("ar") && prefs.contains(Settings.PREF_SPACE_BAR_TEXT_ARABIC)) {
            prefs.getString(Settings.PREF_SPACE_BAR_TEXT_ARABIC, null)?.let { map["ar"] = it }
        }
        if (!map.containsKey("en") && prefs.contains(Settings.PREF_SPACE_BAR_TEXT_ENGLISH)) {
            prefs.getString(Settings.PREF_SPACE_BAR_TEXT_ENGLISH, null)?.let { map["en"] = it }
        }
        return map
    }

    @JvmStatic
    fun resolveLegacyFallback(prefs: SharedPreferences): String =
        if (prefs.contains(Settings.PREF_SPACE_BAR_TEXT)) {
            prefs.getString(Settings.PREF_SPACE_BAR_TEXT, Defaults.PREF_SPACE_BAR_TEXT)
                ?: Defaults.PREF_SPACE_BAR_TEXT
        } else {
            Defaults.PREF_SPACE_BAR_TEXT
        }

    @JvmStatic
    fun resolveSpaceBarText(prefs: SharedPreferences, locale: Locale): String =
        resolveSpaceBarText(loadPerLanguageMap(prefs), resolveLegacyFallback(prefs), locale)

    @JvmStatic
    fun resolveSpaceBarText(
        perLanguageMap: Map<String, String>,
        legacyFallback: String,
        locale: Locale,
    ): String {
        val key = languageKeyFor(locale)
        return perLanguageMap[key] ?: legacyFallback
    }

    /**
     * Merges [updates] (keyed by `locale.language`) into the persisted per-language JSON map and
     * keeps legacy `ar`/`en` keys synced for backwards compatibility.
     */
    fun savePerLanguageTexts(prefs: SharedPreferences, updates: Map<String, String>) {
        val merged = LinkedHashMap(loadPerLanguageMap(prefs))
        for ((lang, text) in updates) {
            if (lang.isNotEmpty()) merged[lang] = text
        }
        val json = buildJsonObject {
            for ((lang, text) in merged) {
                put(lang, JsonPrimitive(text))
            }
        }.toString()
        prefs.edit {
            putString(Settings.PREF_SPACE_BAR_TEXT_PER_LANGUAGE, json)
            if (updates.containsKey("ar")) {
                putString(Settings.PREF_SPACE_BAR_TEXT_ARABIC, updates["ar"])
            }
            if (updates.containsKey("en")) {
                putString(Settings.PREF_SPACE_BAR_TEXT_ENGLISH, updates["en"])
            }
        }
    }

    /**
     * Resets the specified [languageCodes] back to default spacebar text semantics.
     */
    fun resetLanguagesToDefault(prefs: SharedPreferences, languageCodes: Collection<String>) {
        val remaining = LinkedHashMap(loadPerLanguageMap(prefs))
        for (code in languageCodes) {
            remaining.remove(code)
        }
        prefs.edit {
            if (remaining.isEmpty()) {
                remove(Settings.PREF_SPACE_BAR_TEXT_PER_LANGUAGE)
                remove(Settings.PREF_SPACE_BAR_TEXT)
            } else {
                val json = buildJsonObject {
                    for ((lang, text) in remaining) {
                        put(lang, JsonPrimitive(text))
                    }
                }.toString()
                putString(Settings.PREF_SPACE_BAR_TEXT_PER_LANGUAGE, json)
            }
            if ("ar" in languageCodes) remove(Settings.PREF_SPACE_BAR_TEXT_ARABIC)
            if ("en" in languageCodes) remove(Settings.PREF_SPACE_BAR_TEXT_ENGLISH)
        }
    }

    /**
     * Formats a concise summary string for the Appearance preference row across [enabledLanguages].
     */
    fun formatSummary(
        prefs: SharedPreferences,
        enabledLanguages: List<EnabledLanguageEntry>,
    ): String? {
        val map = loadPerLanguageMap(prefs)
        val fallback = resolveLegacyFallback(prefs)
        val joined = enabledLanguages
            .map { entry -> map[entry.languageCode] ?: fallback }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" / ")
        return joined.takeIf { it.isNotEmpty() }
    }
}
