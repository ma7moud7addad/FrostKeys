// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import com.macboard.keyboard.latin.database.KlipyHistoryDao

/**
 * Pure-Kotlin helpers for Klipy panel tab/page mapping (strictly LTR: Stickers = 0, GIFs = 1)
 * and a bounded LRU cache. Kept free of Android framework calls so it can be unit-tested on JVM.
 */
object KlipyTabOrder {
    const val PAGE_STICKERS = 0
    const val PAGE_GIFS = 1

    fun pageIndexForTab(tab: String): Int =
        if (normalizeTab(tab) == KlipyHistoryDao.TYPE_STICKER) PAGE_STICKERS else PAGE_GIFS

    fun tabForPageIndex(position: Int): String =
        if (position == PAGE_STICKERS) KlipyHistoryDao.TYPE_STICKER else KlipyHistoryDao.TYPE_GIF

    fun normalizeTab(tab: String): String = when (tab.trim().uppercase()) {
        KlipyHistoryDao.TYPE_STICKER, "STICKERS" -> KlipyHistoryDao.TYPE_STICKER
        else -> KlipyHistoryDao.TYPE_GIF
    }
}

/**
 * Thread-safe bounded LRU cache keyed by stable string key (e.g., media URL) with a byte/weight
 * budget. Avoids Android's LruCache static dependencies for plain JVM unit testing.
 */
class BoundedMemoryCache<V : Any>(
    private val maxSize: Int,
    private val sizeOf: (V) -> Int = { 1 },
) {
    private val map = LinkedHashMap<String, V>(16, 0.75f, true)
    private var currentSize = 0

    @Synchronized
    fun get(key: String): V? = map[key]

    @Synchronized
    fun put(key: String, value: V) {
        if (maxSize <= 0) return
        val itemSize = sizeOf(value).coerceAtLeast(1)
        if (itemSize > maxSize) {
            remove(key)
            return
        }
        val previous = map.put(key, value)
        if (previous != null) {
            currentSize -= sizeOf(previous).coerceAtLeast(1)
        }
        currentSize += itemSize
        trimToSize(maxSize)
    }

    @Synchronized
    fun remove(key: String): V? {
        val removed = map.remove(key)
        if (removed != null) {
            currentSize -= sizeOf(removed).coerceAtLeast(1)
        }
        return removed
    }

    @Synchronized
    fun clear() {
        map.clear()
        currentSize = 0
    }

    @Synchronized
    fun size(): Int = currentSize

    @Synchronized
    fun count(): Int = map.size

    private fun trimToSize(limit: Int) {
        val iterator = map.entries.iterator()
        while (currentSize > limit && iterator.hasNext()) {
            val eldest = iterator.next()
            currentSize -= sizeOf(eldest.value).coerceAtLeast(1)
            iterator.remove()
        }
    }
}
