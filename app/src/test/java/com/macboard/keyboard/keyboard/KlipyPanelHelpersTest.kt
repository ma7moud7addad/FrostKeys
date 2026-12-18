// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import com.macboard.keyboard.latin.database.KlipyHistoryDao
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KlipyPanelHelpersTest {

    @Test
    fun tabOrderMatchesVisualLeftToRightStickersThenGifs() {
        assertEquals(0, KlipyTabOrder.PAGE_STICKERS)
        assertEquals(1, KlipyTabOrder.PAGE_GIFS)

        assertEquals(0, KlipyTabOrder.pageIndexForTab(KlipyHistoryDao.TYPE_STICKER))
        assertEquals(0, KlipyTabOrder.pageIndexForTab("stickers"))
        assertEquals(1, KlipyTabOrder.pageIndexForTab(KlipyHistoryDao.TYPE_GIF))
        assertEquals(1, KlipyTabOrder.pageIndexForTab("gif"))

        assertEquals(KlipyHistoryDao.TYPE_STICKER, KlipyTabOrder.tabForPageIndex(0))
        assertEquals(KlipyHistoryDao.TYPE_GIF, KlipyTabOrder.tabForPageIndex(1))
    }

    @Test
    fun boundedMemoryCacheHitsAndEvictsLeastRecentlyUsed() {
        val cache = BoundedMemoryCache<String>(maxSize = 10, sizeOf = { it.length })
        cache.put("url1", "aaaa") // 4
        cache.put("url2", "bbbb") // 8
        assertEquals("aaaa", cache.get("url1")) // url1 is now MRU, url2 is LRU
        assertEquals(8, cache.size())

        cache.put("url3", "cccc") // 12 -> evicts url2 (4), total = 8
        assertNull(cache.get("url2"))
        assertEquals("aaaa", cache.get("url1"))
        assertEquals("cccc", cache.get("url3"))
        assertEquals(8, cache.size())

        // Oversized entry is skipped without corrupting existing entries.
        cache.put("huge", "01234567890")
        assertNull(cache.get("huge"))
        assertEquals(8, cache.size())

        // Replacing existing key updates size accurately.
        cache.put("url1", "aa")
        assertEquals(6, cache.size())
        assertEquals("aa", cache.get("url1"))
    }
}
