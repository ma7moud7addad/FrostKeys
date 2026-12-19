// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.emoji

import android.content.Context
import android.content.SharedPreferences
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.JsonUtils
import com.macboard.keyboard.latin.utils.prefs

/**
 * Pure-Kotlin 10-slot queue logic for the persistent Quick Emoji Row.
 *
 * Rules (CAPACITY = 10, index 0 = newest/first slot, index 9 = oldest/last slot):
 * - Seed: take up to 10 unique most-recent emojis from Recents; pad remaining slots up to 10
 *   with unique fallback emojis.
 * - Case 1 (picked from Emoji panel, NOT in current row): prepend at index 0, shift 0..8 -> 1..9,
 *   evict index 9.
 * - Case 2 (picked from Emoji panel, ALREADY in current row): leave row completely unchanged.
 * - Case 3 (tapped directly on Quick Emoji Row): leave row completely unchanged.
 */
object QuickEmojiRowLogic {
    const val CAPACITY = 10

    val DEFAULT_FALLBACK_EMOJIS: List<String> = listOf(
        "😂", "❤️", "😍", "🙏", "🔥", "👍", "😭", "🤣", "🥺", "✨",
        "😊", "🎉", "🥰", "😁", "💯"
    )

    fun seed(
        recents: List<String>,
        fallbacks: List<String> = DEFAULT_FALLBACK_EMOJIS
    ): List<String> {
        val result = LinkedHashSet<String>(CAPACITY)
        for (emoji in recents) {
            if (emoji.isNotBlank()) {
                result.add(emoji)
                if (result.size >= CAPACITY) return result.toList()
            }
        }
        for (fallback in fallbacks) {
            if (fallback.isNotBlank()) {
                result.add(fallback)
                if (result.size >= CAPACITY) return result.toList()
            }
        }
        return result.toList()
    }

    fun sanitize(
        persisted: List<String>,
        recents: List<String>,
        fallbacks: List<String> = DEFAULT_FALLBACK_EMOJIS
    ): List<String> {
        val result = LinkedHashSet<String>(CAPACITY)
        for (emoji in persisted) {
            if (emoji.isNotBlank()) {
                result.add(emoji)
                if (result.size >= CAPACITY) return result.toList()
            }
        }
        for (emoji in recents) {
            if (emoji.isNotBlank()) {
                result.add(emoji)
                if (result.size >= CAPACITY) return result.toList()
            }
        }
        for (fallback in fallbacks) {
            if (fallback.isNotBlank()) {
                result.add(fallback)
                if (result.size >= CAPACITY) return result.toList()
            }
        }
        return result.toList()
    }

    /**
     * Case 1 & Case 2: emoji picked from the Emoji panel.
     * - If already present in [currentRow], returns [currentRow] unchanged (no reorder).
     * - Otherwise prepends [emoji] at index 0, shifts existing items right, and trims to [CAPACITY].
     */
    fun onEmojiPickedFromPanel(currentRow: List<String>, emoji: String): List<String> {
        if (emoji.isBlank()) return currentRow
        if (emoji in currentRow) return currentRow
        val updated = ArrayList<String>(CAPACITY)
        updated.add(emoji)
        for (existing in currentRow) {
            if (updated.size >= CAPACITY) break
            if (existing.isNotBlank() && existing != emoji) {
                updated.add(existing)
            }
        }
        return updated
    }

    /**
     * Case 3: emoji tapped directly on the Quick Emoji Row.
     * Always preserves exact slot order with zero modifications.
     */
    fun onEmojiTappedInQuickRow(currentRow: List<String>, emoji: String): List<String> = currentRow
}

/**
 * Persistent storage and in-memory cache for the 10-slot Quick Emoji Row.
 */
object QuickEmojiRowStore {
    const val PREF_QUICK_EMOJI_ROW_ITEMS = "pref_quick_emoji_row_items"

    @Volatile
    private var cachedRow: List<String>? = null

    @JvmStatic
    fun getRow(context: Context): List<String> {
        cachedRow?.let { if (it.size == QuickEmojiRowLogic.CAPACITY) return it }
        synchronized(this) {
            cachedRow?.let { if (it.size == QuickEmojiRowLogic.CAPACITY) return it }
            val prefs = context.prefs()
            val persisted = readStringList(prefs.getString(PREF_QUICK_EMOJI_ROW_ITEMS, null))
            val resolved = if (persisted.size == QuickEmojiRowLogic.CAPACITY && persisted.distinct().size == QuickEmojiRowLogic.CAPACITY) {
                persisted
            } else {
                val recents = readRecentEmojis(prefs)
                val seeded = if (persisted.isEmpty()) {
                    QuickEmojiRowLogic.seed(recents)
                } else {
                    QuickEmojiRowLogic.sanitize(persisted, recents)
                }
                persistRow(prefs, seeded)
                seeded
            }
            cachedRow = resolved
            return resolved
        }
    }

    /**
     * Records an emoji picked from the Emoji panel (Case 1 / Case 2).
     * Returns true if the Quick Emoji Row changed, false if the emoji was already in the row.
     */
    @JvmStatic
    fun onEmojiPickedFromPanel(context: Context, emoji: String): Boolean {
        if (emoji.isBlank()) return false
        synchronized(this) {
            val current = getRow(context)
            val updated = QuickEmojiRowLogic.onEmojiPickedFromPanel(current, emoji)
            if (updated == current) return false
            persistRow(context.prefs(), updated)
            cachedRow = updated
            return true
        }
    }

    @JvmStatic
    fun clearMemoryCache() {
        cachedRow = null
    }

    private fun persistRow(prefs: SharedPreferences, row: List<String>) {
        val objects = ArrayList<Any>(row.size).apply { addAll(row) }
        prefs.edit()
            .putString(PREF_QUICK_EMOJI_ROW_ITEMS, JsonUtils.listToJsonStr(objects))
            .apply()
    }

    private fun readStringList(jsonStr: String?): List<String> {
        if (jsonStr.isNullOrEmpty()) return emptyList()
        val raw = JsonUtils.jsonStrToList(jsonStr)
        val result = ArrayList<String>(raw.size)
        for (item in raw) {
            if (item is String && item.isNotBlank()) {
                result.add(item)
            }
        }
        return result
    }

    private fun readRecentEmojis(prefs: SharedPreferences): List<String> {
        val strRecent = prefs.getString(Settings.PREF_EMOJI_RECENT_KEYS, Defaults.PREF_EMOJI_RECENT_KEYS)
        if (strRecent.isNullOrEmpty()) return emptyList()
        val recentKeys = JsonUtils.jsonStrToList(strRecent)
        val result = ArrayList<String>(recentKeys.size)
        for (item in recentKeys) {
            val emoji = when (item) {
                is Int -> runCatching { String(Character.toChars(item)) }.getOrNull()
                is String -> item
                else -> null
            }
            if (!emoji.isNullOrBlank()) {
                result.add(emoji)
            }
        }
        return result
    }
}
