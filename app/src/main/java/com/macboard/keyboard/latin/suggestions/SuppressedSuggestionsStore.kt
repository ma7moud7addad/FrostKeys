// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.latin.suggestions

import com.macboard.keyboard.latin.SuggestedWords.SuggestedWordInfo
import com.macboard.keyboard.latin.utils.Log
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Lightweight, locale-aware persistent store for suggestions explicitly removed by the user.
 *
 * Removing a word from user history / personal dictionary is not sufficient for words that also
 * exist in built-in/static, contacts, apps, or addon dictionaries. This store records suppressed
 * words per language on disk and filters them out when building suggestion lists.
 */
class SuppressedSuggestionsStore(
    private val storageDir: File?,
    private val ioExecutor: Executor = DEFAULT_IO_EXECUTOR,
) {
    private val cache = ConcurrentHashMap<String, MutableSet<String>>()
    private val loadedKeys = ConcurrentHashMap.newKeySet<String>()
    private val fileLock = Any()

    fun suppress(word: String, locale: Locale) {
        val normalized = normalizeWord(word, locale) ?: return
        val key = localeKey(locale)
        val set = getOrLoadSet(key)
        val addedExact = set.add(word.trim())
        val addedNormalized = set.add(normalized)
        if (!addedExact && !addedNormalized) return
        persistSnapshot(key, set)
    }

    fun unsuppress(word: String, locale: Locale) {
        val normalized = normalizeWord(word, locale) ?: return
        val key = localeKey(locale)
        val set = getOrLoadSet(key)
        val removedExact = set.remove(word.trim())
        val removedNormalized = set.remove(normalized)
        if (!removedExact && !removedNormalized) return
        persistSnapshot(key, set)
    }

    fun isSuppressed(word: String, locale: Locale): Boolean {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) return false
        val key = localeKey(locale)
        val set = getOrLoadSet(key)
        if (set.isEmpty()) return false
        if (set.contains(trimmed)) return true
        val normalized = normalizeWord(trimmed, locale) ?: return false
        return set.contains(normalized)
    }

    fun isSuppressedInAnyLocale(word: String, locales: Collection<Locale>): Boolean {
        if (word.isBlank()) return false
        for (locale in locales) {
            if (isSuppressed(word, locale)) return true
        }
        return false
    }

    fun filterSuppressed(
        words: List<SuggestedWordInfo>,
        locale: Locale,
        preserveTypedWord: Boolean = false,
    ): ArrayList<SuggestedWordInfo> {
        val filtered = ArrayList<SuggestedWordInfo>(words.size)
        for (info in words) {
            if (preserveTypedWord && info.isKindOf(SuggestedWordInfo.KIND_TYPED)) {
                filtered.add(info)
                continue
            }
            if (!isSuppressed(info.mWord, locale)) {
                filtered.add(info)
            }
        }
        return filtered
    }

    fun filterSuppressedWords(words: List<String>, locale: Locale): List<String> =
        words.filterNot { isSuppressed(it, locale) }

    fun preload(locale: Locale) {
        getOrLoadSet(localeKey(locale))
    }

    fun clear(locale: Locale) {
        val key = localeKey(locale)
        cache[key]?.clear()
        loadedKeys.add(key)
        val file = fileForKey(key) ?: return
        ioExecutor.execute {
            synchronized(fileLock) {
                try {
                    if (file.exists()) file.delete()
                } catch (e: IOException) {
                    Log.e(TAG, "Failed to delete suppressed suggestions file ${file.name}", e)
                }
            }
        }
    }

    private fun getOrLoadSet(key: String): MutableSet<String> {
        val set = cache.computeIfAbsent(key) { ConcurrentHashMap.newKeySet() }
        if (loadedKeys.add(key)) {
            loadFromDiskInto(key, set)
        }
        return set
    }

    private fun loadFromDiskInto(key: String, target: MutableSet<String>) {
        val file = fileForKey(key) ?: return
        synchronized(fileLock) {
            if (!file.isFile) return
            try {
                file.readLines().forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        target.add(trimmed)
                    }
                }
            } catch (e: IOException) {
                Log.e(TAG, "Failed to read suppressed suggestions from ${file.name}", e)
            }
        }
    }

    private fun persistSnapshot(key: String, set: Set<String>) {
        val file = fileForKey(key) ?: return
        val snapshot = set.toList()
        ioExecutor.execute {
            synchronized(fileLock) {
                try {
                    val parent = file.parentFile
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs()
                    }
                    if (file.isDirectory) {
                        file.delete()
                    }
                    file.writeText(snapshot.joinToString("\n"))
                } catch (e: IOException) {
                    Log.e(TAG, "Failed to persist suppressed suggestions to ${file.name}", e)
                }
            }
        }
    }

    private fun fileForKey(key: String): File? {
        val dir = storageDir ?: return null
        val safeName = key.replace(Regex("[^a-z0-9_-]"), "_")
        return File(dir, "$safeName.txt")
    }

    companion object {
        private const val TAG = "SuppressedSuggestions"
        private const val DIR_NAME = "suppressed_suggestions"
        private val DEFAULT_IO_EXECUTOR: Executor = Executors.newSingleThreadExecutor()

        @Volatile
        private var sharedInstance: SuppressedSuggestionsStore? = null

        @JvmStatic
        fun getInstance(filesDir: File?): SuppressedSuggestionsStore {
            val existing = sharedInstance
            if (existing != null) return existing
            return synchronized(this) {
                sharedInstance ?: SuppressedSuggestionsStore(
                    filesDir?.let { File(it, DIR_NAME) }
                ).also { sharedInstance = it }
            }
        }

        internal fun localeKey(locale: Locale): String {
            val lang = locale.language.trim().lowercase(Locale.ROOT)
            if (lang.isNotEmpty() && lang != "und") return lang
            val tag = locale.toLanguageTag().trim().lowercase(Locale.ROOT)
            return if (tag.isNotEmpty() && tag != "und") tag else "default"
        }

        internal fun normalizeWord(word: String, locale: Locale): String? {
            val trimmed = word.trim()
            if (trimmed.isEmpty()) return null
            return trimmed.lowercase(locale)
        }
    }
}
