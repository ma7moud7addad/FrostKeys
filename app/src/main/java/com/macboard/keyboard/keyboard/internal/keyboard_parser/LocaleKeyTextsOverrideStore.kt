// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.internal.keyboard_parser

import android.content.Context
import com.macboard.keyboard.latin.utils.SubtypeLocaleUtils
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * Per-locale active root override store persisted under `filesDir/locale_key_texts/<locale>.txt`.
 *
 * Built-in APK assets under `app/src/main/assets/locale_key_texts/` are NEVER modified and remain
 * the permanent read-only backup for Reset. Overrides stored here are layered on top of the built-in
 * assets in [LocaleKeyboardInfos], allowing per-language edits (such as Arabic `punctuation`
 * diacritics, `comma`/`period` base labels, and per-letter `Language` popups) without leaking into
 * other languages or polluting `functional_keys.json`.
 */
object LocaleKeyTextsOverrideStore {
    const val EMPTY_SENTINEL = "__EMPTY__"
    private const val OVERRIDE_DIR = "locale_key_texts"

    private data class LocaleOverrideData(
        val labels: LinkedHashMap<String, String> = linkedMapOf(),
        val popups: LinkedHashMap<String, List<String>> = linkedMapOf(),
    )

    /**
     * Resolves the canonical override key for [locale] matching HeliBoard's built-in asset naming:
     * - Full language tag if an exact built-in asset exists (e.g., `bn-BD`, `bn-IN`, `zh-CN`),
     * - Otherwise the normalized language code (e.g., `ar`, `en`, `my`, `iw` for `he`).
     */
    fun canonicalLocaleKey(context: Context, locale: Locale): String {
        val tag = locale.toLanguageTag()
        if (tag == SubtypeLocaleUtils.NO_LANGUAGE) return "more_popup_keys"
        val hasExactAsset = runCatching {
            context.assets.open("$OVERRIDE_DIR/$tag.txt").close()
            true
        }.getOrDefault(false)
        if (hasExactAsset) return tag
        val lang = locale.language
        if (lang.isEmpty()) return tag
        return if (lang == "he") "iw" else lang
    }

    fun getOverrideFile(context: Context, locale: Locale): File {
        val dir = File(context.filesDir, OVERRIDE_DIR)
        return File(dir, "${canonicalLocaleKey(context, locale)}.txt")
    }

    /**
     * Returns all matching override streams for [locale] in precedence order (language-level first,
     * then exact language-tag if different and present).
     */
    fun getOverrideStreams(context: Context, locale: Locale): List<InputStream> {
        val dir = File(context.filesDir, OVERRIDE_DIR)
        if (!dir.exists()) return emptyList()
        val streams = mutableListOf<InputStream>()
        val langKey = when (val lang = locale.language) {
            "he" -> "iw"
            else -> lang
        }
        val tagKey = if (locale.toLanguageTag() == SubtypeLocaleUtils.NO_LANGUAGE) {
            "more_popup_keys"
        } else {
            locale.toLanguageTag()
        }
        if (langKey.isNotEmpty()) {
            val langFile = File(dir, "$langKey.txt")
            if (langFile.isFile) runCatching { streams.add(langFile.inputStream()) }
        }
        if (tagKey.isNotEmpty() && tagKey != langKey) {
            val tagFile = File(dir, "$tagKey.txt")
            if (tagFile.isFile) runCatching { streams.add(tagFile.inputStream()) }
        }
        return streams
    }

    fun hasOverrides(context: Context, locale: Locale): Boolean =
        getOverrideFile(context, locale).let { it.isFile && it.length() > 0L }

    /** Sets or removes (`value == null`) a `[labels]` override (e.g., `comma`, `period`). */
    fun setLabelOverride(context: Context, locale: Locale, labelKey: String, value: String?) {
        val file = getOverrideFile(context, locale)
        val data = readOverrideFile(file)
        if (value == null) {
            data.labels.remove(labelKey)
        } else {
            data.labels[labelKey] = value
        }
        writeOverrideFile(file, data)
        invalidateCaches()
    }

    /**
     * Sets or removes (`items == null`) a `[popup_keys]` override (e.g., `punctuation`, or a letter
     * like `ا`). Passing an empty list persists [EMPTY_SENTINEL] so the key's popups are cleared
     * rather than falling back to the built-in asset.
     */
    fun setPopupOverride(context: Context, locale: Locale, popupKey: String, items: List<String>?) {
        val file = getOverrideFile(context, locale)
        val data = readOverrideFile(file)
        if (items == null) {
            data.popups.remove(popupKey)
        } else {
            data.popups[popupKey] = items
        }
        writeOverrideFile(file, data)
        invalidateCaches()
    }

    /** Clears all active root overrides for [locale], restoring built-in APK asset defaults. */
    fun clearLocaleOverrides(context: Context, locale: Locale) {
        val dir = File(context.filesDir, OVERRIDE_DIR)
        val langKey = if (locale.language == "he") "iw" else locale.language
        val tagKey = locale.toLanguageTag()
        File(dir, "${canonicalLocaleKey(context, locale)}.txt").delete()
        if (langKey.isNotEmpty()) File(dir, "$langKey.txt").delete()
        if (tagKey.isNotEmpty()) File(dir, "$tagKey.txt").delete()
        invalidateCaches()
    }

    private fun invalidateCaches() {
        clearCache()
        LayoutParser.clearCache()
        com.macboard.keyboard.keyboard.KeyboardLayoutSet.onKeyboardGeometryChanged()
    }

    private fun readOverrideFile(file: File): LocaleOverrideData {
        val data = LocaleOverrideData()
        if (!file.isFile) return data
        var section = ""
        val colonSpaceRegex = ":\\s+".toRegex()
        runCatching {
            file.forEachLine { raw ->
                val line = raw.trim()
                if (line.isEmpty()) return@forEachLine
                when (line) {
                    "[labels]", "[popup_keys]" -> {
                        section = line
                        return@forEachLine
                    }
                }
                when (section) {
                    "[labels]" -> {
                        val parts = line.split(colonSpaceRegex, 2)
                        if (parts.size == 2) data.labels[parts[0]] = parts[1]
                    }
                    "[popup_keys]" -> {
                        val tokens = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
                        if (tokens.size >= 2) {
                            val key = tokens.first()
                            val rest = tokens.drop(1)
                            data.popups[key] = if (rest.size == 1 && rest[0] == EMPTY_SENTINEL) {
                                emptyList()
                            } else {
                                rest.map { unescapeToken(it) }
                            }
                        }
                    }
                }
            }
        }
        return data
    }

    private fun writeOverrideFile(file: File, data: LocaleOverrideData) {
        if (data.labels.isEmpty() && data.popups.isEmpty()) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        val sb = StringBuilder()
        if (data.labels.isNotEmpty()) {
            sb.appendLine("[labels]")
            for ((k, v) in data.labels) {
                sb.append(k).append(": ").appendLine(v)
            }
            sb.appendLine()
        }
        if (data.popups.isNotEmpty()) {
            sb.appendLine("[popup_keys]")
            for ((k, items) in data.popups) {
                sb.append(k).append(' ')
                if (items.isEmpty()) {
                    sb.appendLine(EMPTY_SENTINEL)
                } else {
                    sb.appendLine(items.joinToString(" ") { escapeToken(it) })
                }
            }
        }
        file.writeText(sb.toString())
    }

    internal fun escapeToken(token: String): String {
        // Preserve HeliBoard label|output syntax while escaping simple-popup special chars
        if (token.startsWith("!")) return "\\$token"
        return token
            .replace("\\", "\\\\")
            .replace(",", "\\,")
            .replace("%", "\\%")
    }

    internal fun unescapeToken(token: String): String =
        token.replace("\\!", "!").replace("\\,", ",").replace("\\%", "%").replace("\\\\", "\\")
}
