// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.internal.keyboard_parser

import android.content.Context
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Global active root store for smart `comma` key popups across `Normal`, `URL`, and `Email`
 * contexts, persisted at `filesDir/locale_key_texts/global_comma_popups.json`.
 *
 * HeliBoard's built-in `TextKeyData.getCommaPopupKeys` defaults remain untouched as the permanent
 * Reset backup. Any comma item inside `URL` or `Email` popups is stored symbolically as
 * [KeyLabel.COMMA] (`"comma"`) so it dynamically resolves to each active language's `[labels] comma`
 * (e.g., Arabic `،` or overridden `ؤ`, English `,`, Burmese `၊`).
 */
object CommaPopupOverrideStore {
    const val CONTEXT_NORMAL = "normal"
    const val CONTEXT_URL = "uri"
    const val CONTEXT_EMAIL = "email"

    private const val STORE_RELATIVE_PATH = "locale_key_texts/global_comma_popups.json"

    @Volatile
    private var loaded: Boolean = false

    @Volatile
    private var overrides: Map<String, List<String>> = emptyMap()

    fun getStoreFile(context: Context): File = File(context.filesDir, STORE_RELATIVE_PATH)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            overrides = readFromDisk(getStoreFile(context))
            loaded = true
        }
    }

    /** Returns the global popup token override for [contextKey], or `null` to use built-in defaults. */
    fun getOverride(contextKey: String): List<String>? = overrides[contextKey]

    fun hasAnyOverrides(context: Context): Boolean {
        ensureLoaded(context)
        return overrides.isNotEmpty()
    }

    /**
     * Persists (`tokens != null`) or clears (`tokens == null`) the global comma popup override for
     * [contextKey] (`normal`, `uri`, or `email`), immediately invalidating parser caches.
     */
    fun setOverride(context: Context, contextKey: String, tokens: List<String>?) {
        ensureLoaded(context)
        synchronized(this) {
            val next = LinkedHashMap(overrides)
            if (tokens == null) {
                next.remove(contextKey)
            } else {
                next[contextKey] = tokens
            }
            overrides = next
            writeToDisk(getStoreFile(context), next)
        }
        clearCache()
        LayoutParser.clearCache()
        com.macboard.keyboard.keyboard.KeyboardLayoutSet.onKeyboardGeometryChanged()
    }

    /** Clears all global comma popup overrides, restoring HeliBoard's built-in defaults. */
    fun clearAll(context: Context) {
        synchronized(this) {
            overrides = emptyMap()
            loaded = true
            getStoreFile(context).delete()
        }
        clearCache()
        LayoutParser.clearCache()
        com.macboard.keyboard.keyboard.KeyboardLayoutSet.onKeyboardGeometryChanged()
    }

    /**
     * Normalizes any literal comma character (`,` or the active locale's `[labels] comma` such as
     * `،`, `ؤ`, `၊`) to the symbolic [KeyLabel.COMMA] (`"comma"`) token so URL/Email popups resolve
     * dynamically per language.
     */
    fun normalizeTokenForStorage(rawLabel: String, activeLocaleComma: String?): String {
        val trimmed = rawLabel.trim()
        if (trimmed == KeyLabel.COMMA || trimmed == "," || (!activeLocaleComma.isNullOrEmpty() && trimmed == activeLocaleComma)) {
            return KeyLabel.COMMA
        }
        return trimmed
    }

    private fun readFromDisk(file: File): Map<String, List<String>> {
        if (!file.isFile) return emptyMap()
        return runCatching {
            val root = Json.parseToJsonElement(file.readText()).jsonObject
            val result = LinkedHashMap<String, List<String>>()
            for ((k, v) in root) {
                if (v is JsonArray) {
                    result[k] = v.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun writeToDisk(file: File, map: Map<String, List<String>>) {
        if (map.isEmpty()) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        val obj: JsonObject = buildJsonObject {
            for ((k, list) in map) {
                put(k, buildJsonArray { list.forEach { add(JsonPrimitive(it)) } })
            }
        }
        file.writeText(obj.toString())
    }
}
