// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.clipboard

import com.macboard.keyboard.latin.ClipboardHistoryEntry
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipboardSectionGrouperTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val labels = ClipboardSectionLabels(
        pinned = "Pinned",
        today = "Today",
        yesterday = "Yesterday",
    )

    private fun millis(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(utc).apply {
            set(year, monthZeroBased, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun todayVsYesterdayUsesLocalCalendarMidnightNot24HourSubtraction() {
        // Now: Dec 20, 2026 at 00:10 UTC
        val now = millis(2026, Calendar.DECEMBER, 20, 0, 10)
        // Entry 1: Dec 20 at 00:05 (5 mins ago -> Today)
        val todayEntry = ClipboardHistoryEntry(id = 1L, timeStamp = millis(2026, Calendar.DECEMBER, 20, 0, 5), isPinned = false, text = "today")
        // Entry 2: Dec 19 at 23:55 (only 15 mins ago, but previous calendar day -> Yesterday!)
        val yesterdayEntry = ClipboardHistoryEntry(id = 2L, timeStamp = millis(2026, Calendar.DECEMBER, 19, 23, 55), isPinned = false, text = "yesterday")

        val items = ClipboardSectionGrouper.buildItems(
            entries = listOf(todayEntry, yesterdayEntry),
            labels = labels,
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )

        assertEquals(4, items.size)
        val h0 = items[0] as ClipboardListItem.Header
        assertEquals("Today", h0.title)
        assertTrue(h0.isFirst)
        assertEquals(1L, (items[1] as ClipboardListItem.Entry).entry.id)

        val h1 = items[2] as ClipboardListItem.Header
        assertEquals("Yesterday", h1.title)
        assertFalse(h1.isFirst)
        assertEquals(2L, (items[3] as ClipboardListItem.Entry).entry.id)
    }

    @Test
    fun olderDatesFormatAsDayMonthForSameYearAndDayMonthYearForPreviousYear() {
        val now = millis(2026, Calendar.DECEMBER, 20, 12, 0)
        val entries = listOf(
            ClipboardHistoryEntry(1L, millis(2026, Calendar.NOVEMBER, 21, 15, 0), false, "nov"),
            ClipboardHistoryEntry(2L, millis(2026, Calendar.SEPTEMBER, 14, 9, 30), false, "sep"),
            ClipboardHistoryEntry(3L, millis(2026, Calendar.JUNE, 22, 18, 0), false, "jun"),
            ClipboardHistoryEntry(4L, millis(2025, Calendar.NOVEMBER, 21, 10, 0), false, "prevYear"),
        )

        val items = ClipboardSectionGrouper.buildItems(
            entries = entries,
            labels = labels,
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )

        val headers = items.filterIsInstance<ClipboardListItem.Header>().map { it.title }
        assertEquals(listOf("21 Nov", "14 Sep", "22 Jun", "21 Nov 2025"), headers)
    }

    @Test
    fun pinnedSectionShownOnlyWhenPinnedEntriesExistFollowedByDateGroups() {
        val now = millis(2026, Calendar.DECEMBER, 20, 12, 0)
        val pinnedOld = ClipboardHistoryEntry(10L, millis(2025, Calendar.JANUARY, 5, 8, 0), true, "pin")
        val todayUnpinned = ClipboardHistoryEntry(11L, millis(2026, Calendar.DECEMBER, 20, 11, 0), false, "today")
        val olderUnpinned = ClipboardHistoryEntry(12L, millis(2026, Calendar.NOVEMBER, 21, 11, 0), false, "older")

        val withPinned = ClipboardSectionGrouper.buildItems(
            entries = listOf(pinnedOld, todayUnpinned, olderUnpinned),
            labels = labels,
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )
        val headersWithPinned = withPinned.filterIsInstance<ClipboardListItem.Header>()
        assertEquals(listOf("Pinned", "Today", "21 Nov"), headersWithPinned.map { it.title })
        assertTrue(headersWithPinned[0].isFirst)
        assertFalse(headersWithPinned[1].isFirst)

        // Removing the only pinned item removes the Pinned header cleanly (no orphan header).
        val withoutPinned = ClipboardSectionGrouper.buildItems(
            entries = listOf(todayUnpinned, olderUnpinned),
            labels = labels,
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )
        val headersWithoutPinned = withoutPinned.filterIsInstance<ClipboardListItem.Header>()
        assertEquals(listOf("Today", "21 Nov"), headersWithoutPinned.map { it.title })
        assertTrue(headersWithoutPinned[0].isFirst)
    }

    @Test
    fun emptyInputProducesEmptyItemsAndRemovingLastEntryInGroupLeavesNoOrphanHeader() {
        val now = millis(2026, Calendar.DECEMBER, 20, 12, 0)
        assertTrue(
            ClipboardSectionGrouper.buildItems(emptyList(), labels, ClipboardFilter.ALL, now, utc, Locale.US).isEmpty()
        )

        val todayOnly = ClipboardHistoryEntry(1L, millis(2026, Calendar.DECEMBER, 20, 11, 0), false, "only")
        val yesterdayOnly = ClipboardHistoryEntry(2L, millis(2026, Calendar.DECEMBER, 19, 11, 0), false, "yest")

        val afterDeletingYesterday = ClipboardSectionGrouper.buildItems(
            entries = listOf(todayOnly),
            labels = labels,
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )
        assertEquals(listOf("Today"), afterDeletingYesterday.filterIsInstance<ClipboardListItem.Header>().map { it.title })
        assertEquals(1, afterDeletingYesterday.filterIsInstance<ClipboardListItem.Entry>().size)

        // Manager index mapping stays exact even with headers inserted
        val withBoth = ClipboardSectionGrouper.buildItems(
            entries = listOf(todayOnly, yesterdayOnly),
            labels = labels,
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )
        val entryItems = withBoth.filterIsInstance<ClipboardListItem.Entry>()
        assertEquals(0, entryItems[0].managerIndex)
        assertEquals(1, entryItems[1].managerIndex)
    }

    @Test
    fun filteringByTextImagesAndAllRecalculatesHeadersWithZeroOrphansAndPreservesManagerIndices() {
        val now = millis(2026, Calendar.DECEMBER, 20, 12, 0)
        val encodedImage1 = "\u0001image\tcontent://com.macboard.keyboard/cache/clipboard/shot1.png\timage/png\tScreenshot"
        val encodedImage2 = "\u0001image\tcontent://com.macboard.keyboard/cache/clipboard/shot2.png\timage/png\tScreenshot"

        val entries = listOf(
            // index 0: pinned image
            ClipboardHistoryEntry(100L, millis(2026, Calendar.DECEMBER, 18, 9, 0), isPinned = true, text = encodedImage1),
            // index 1: unpinned today text
            ClipboardHistoryEntry(101L, millis(2026, Calendar.DECEMBER, 20, 11, 0), isPinned = false, text = "Hello text"),
            // index 2: unpinned yesterday image
            ClipboardHistoryEntry(102L, millis(2026, Calendar.DECEMBER, 19, 15, 0), isPinned = false, text = encodedImage2),
            // index 3: unpinned older text
            ClipboardHistoryEntry(103L, millis(2026, Calendar.NOVEMBER, 21, 10, 0), isPinned = false, text = "Older text"),
        )

        // ALL -> Pinned + Today + Yesterday + 21 Nov (all 4 entries)
        val allItems = ClipboardSectionGrouper.buildItems(entries, labels, ClipboardFilter.ALL, now, utc, Locale.US)
        assertEquals(listOf("Pinned", "Today", "Yesterday", "21 Nov"), allItems.filterIsInstance<ClipboardListItem.Header>().map { it.title })
        assertEquals(4, allItems.filterIsInstance<ClipboardListItem.Entry>().size)

        // TEXT -> omits Pinned (only pinned item is an image!) and omits Yesterday (only item is an image!)
        val textItems = ClipboardSectionGrouper.buildItems(entries, labels, ClipboardFilter.TEXT, now, utc, Locale.US)
        val textHeaders = textItems.filterIsInstance<ClipboardListItem.Header>()
        assertEquals(listOf("Today", "21 Nov"), textHeaders.map { it.title })
        assertTrue(textHeaders[0].isFirst)
        val textEntries = textItems.filterIsInstance<ClipboardListItem.Entry>()
        assertEquals(listOf(101L, 103L), textEntries.map { it.entry.id })
        assertEquals(listOf(1, 3), textEntries.map { it.managerIndex })

        // IMAGES -> Pinned + Yesterday only (omits Today and 21 Nov!)
        val imageItems = ClipboardSectionGrouper.buildItems(entries, labels, ClipboardFilter.IMAGES, now, utc, Locale.US)
        val imageHeaders = imageItems.filterIsInstance<ClipboardListItem.Header>()
        assertEquals(listOf("Pinned", "Yesterday"), imageHeaders.map { it.title })
        assertTrue(imageHeaders[0].isFirst)
        val imageEntries = imageItems.filterIsInstance<ClipboardListItem.Entry>()
        assertEquals(listOf(100L, 102L), imageEntries.map { it.entry.id })
        assertEquals(listOf(0, 2), imageEntries.map { it.managerIndex })

        // Filter with zero matches -> empty list (triggers filtered empty state)
        val textOnly = listOf(entries[1], entries[3])
        assertTrue(
            ClipboardSectionGrouper.buildItems(textOnly, labels, ClipboardFilter.IMAGES, now, utc, Locale.US).isEmpty()
        )
    }
}
