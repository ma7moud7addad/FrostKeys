// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.emoji

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QuickEmojiRowLogicTest {

    @Test
    fun seedWithTenOrMoreRecentsTakesNewestTenUnique() {
        val recents = listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "🙃", "😉", "😊"
        )
        val seeded = QuickEmojiRowLogic.seed(recents)
        assertEquals(QuickEmojiRowLogic.CAPACITY, seeded.size)
        assertEquals(recents.take(10), seeded)
        assertEquals(10, seeded.distinct().size)
    }

    @Test
    fun seedWithFewerThanTenRecentsPadsWithUniqueFallbacks() {
        // Fresh install: 0 recents -> 10 unique fallbacks
        val emptySeeded = QuickEmojiRowLogic.seed(emptyList())
        assertEquals(QuickEmojiRowLogic.CAPACITY, emptySeeded.size)
        assertEquals(QuickEmojiRowLogic.DEFAULT_FALLBACK_EMOJIS.take(10), emptySeeded)
        assertEquals(10, emptySeeded.distinct().size)

        // Partial recents (3 items, including one overlapping fallback "😂") -> recents first, then unique fallbacks
        val partialRecents = listOf("🚀", "😂", "🌟")
        val partialSeeded = QuickEmojiRowLogic.seed(partialRecents)
        assertEquals(QuickEmojiRowLogic.CAPACITY, partialSeeded.size)
        assertEquals(partialRecents, partialSeeded.take(3))
        assertEquals(10, partialSeeded.distinct().size)
        assertFalse(partialSeeded.drop(3).contains("😂"))
    }

    @Test
    fun case1_newEmojiFromPanelPrependsAtIndex0ShiftsRightAndEvictsIndex9() {
        // Fresh install seeded with fallbacks
        val initial = QuickEmojiRowLogic.seed(emptyList())
        val oldestFallback = initial[9]

        val afterNew = QuickEmojiRowLogic.onEmojiPickedFromPanel(initial, "🎉")
        assertEquals(QuickEmojiRowLogic.CAPACITY, afterNew.size)
        assertEquals("🎉", afterNew[0])
        assertEquals(initial.subList(0, 9), afterNew.subList(1, 10))
        assertFalse(afterNew.contains(oldestFallback))
        assertEquals(10, afterNew.distinct().size)

        // Second new emoji pushes "🎉" to index 1 and evicts the new oldest
        val secondOldest = afterNew[9]
        val afterSecond = QuickEmojiRowLogic.onEmojiPickedFromPanel(afterNew, "🥳")
        assertEquals("🥳", afterSecond[0])
        assertEquals("🎉", afterSecond[1])
        assertFalse(afterSecond.contains(secondOldest))
        assertEquals(10, afterSecond.distinct().size)
    }

    @Test
    fun case2_existingEmojiFromPanelDoesNotReorderOrModifyRow() {
        val initial = listOf("😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "🙃")

        // Picking index 0, middle (index 5), or last (index 9) from Emoji panel -> zero change
        assertEquals(initial, QuickEmojiRowLogic.onEmojiPickedFromPanel(initial, "😀"))
        assertEquals(initial, QuickEmojiRowLogic.onEmojiPickedFromPanel(initial, "😅"))
        assertEquals(initial, QuickEmojiRowLogic.onEmojiPickedFromPanel(initial, "🙃"))
    }

    @Test
    fun case3_tappingEmojiInQuickRowDoesNotReorderOrModifyRow() {
        val initial = listOf("😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "🙃")

        assertEquals(initial, QuickEmojiRowLogic.onEmojiTappedInQuickRow(initial, "😀"))
        assertEquals(initial, QuickEmojiRowLogic.onEmojiTappedInQuickRow(initial, "😅"))
        assertEquals(initial, QuickEmojiRowLogic.onEmojiTappedInQuickRow(initial, "🙃"))
    }

    @Test
    fun sanitizeDeduplicatesAndAlwaysMaintainsTenUniqueItems() {
        val corrupted = listOf("🔥", "🔥", "", "  ", "🚀", "🔥")
        val recents = listOf("🚀", "🌙", "⚡")
        val sanitized = QuickEmojiRowLogic.sanitize(corrupted, recents)

        assertEquals(QuickEmojiRowLogic.CAPACITY, sanitized.size)
        assertEquals(10, sanitized.distinct().size)
        assertEquals("🔥", sanitized[0])
        assertEquals("🚀", sanitized[1])
        assertEquals("🌙", sanitized[2])
        assertEquals("⚡", sanitized[3])
        assertTrue(sanitized.none { it.isBlank() })
    }
}
