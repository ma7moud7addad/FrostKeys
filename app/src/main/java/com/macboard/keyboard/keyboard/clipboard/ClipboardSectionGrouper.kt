// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.clipboard

import com.macboard.keyboard.latin.ClipboardHistoryEntry
import com.macboard.keyboard.latin.ClipboardImageHistoryClip
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ClipboardFilter {
    ALL,
    TEXT,
    IMAGES,
}

sealed class ClipboardListItem {
    abstract val stableId: String

    data class Header(
        val id: String,
        val title: String,
        val isFirst: Boolean,
    ) : ClipboardListItem() {
        override val stableId: String = "header:$id"
    }

    data class Entry(
        val entry: ClipboardHistoryEntry,
        val managerIndex: Int,
    ) : ClipboardListItem() {
        override val stableId: String = "entry:${entry.id}"
    }
}

data class ClipboardSectionLabels(
    val pinned: String,
    val today: String,
    val yesterday: String,
)

/**
 * Pure-Kotlin grouper & local-calendar date formatter for the Clipboard History panel.
 *
 * Grouping rules:
 * 1. View-layer filter (ALL / TEXT / IMAGES) is applied before grouping while preserving each
 *    entry's original managerIndex for swipe-to-dismiss, pin, and undo.
 * 2. Pinned entries (if any match the filter) appear first under a "Pinned" header.
 * 3. Unpinned entries are grouped in reverse chronological order by local calendar date:
 *    - Today's calendar date -> "Today"
 *    - Yesterday's calendar date (today - 1 day) -> "Yesterday"
 *    - Older (same calendar year) -> "d MMM" (e.g., "21 Nov", "14 Sep", "22 Jun")
 *    - Older (previous calendar year) -> "d MMM yyyy" (e.g., "21 Nov 2025")
 * 4. Empty sections are never emitted.
 */
object ClipboardSectionGrouper {

    fun matchesFilter(entry: ClipboardHistoryEntry, filter: ClipboardFilter): Boolean = when (filter) {
        ClipboardFilter.ALL -> true
        ClipboardFilter.TEXT -> !ClipboardImageHistoryClip.isEncodedImageClip(entry.text)
        ClipboardFilter.IMAGES -> ClipboardImageHistoryClip.isEncodedImageClip(entry.text)
    }

    fun buildItems(
        entries: List<ClipboardHistoryEntry>,
        labels: ClipboardSectionLabels,
        filter: ClipboardFilter = ClipboardFilter.ALL,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault(),
    ): List<ClipboardListItem> {
        if (entries.isEmpty()) return emptyList()

        // Preserve original managerIndex before filtering so swipe/undo/pin always hit the right item.
        val indexed = entries.withIndex().filter { matchesFilter(it.value, filter) }
        if (indexed.isEmpty()) return emptyList()

        val pinned = indexed.filter { it.value.isPinned }
        val unpinned = indexed
            .filter { !it.value.isPinned }
            .sortedByDescending { it.value.timeStamp }

        val result = ArrayList<ClipboardListItem>(indexed.size + 4)

        if (pinned.isNotEmpty()) {
            result.add(
                ClipboardListItem.Header(
                    id = "pinned",
                    title = labels.pinned,
                    isFirst = true,
                )
            )
            for (item in pinned) {
                result.add(ClipboardListItem.Entry(item.value, item.index))
            }
        }

        if (unpinned.isEmpty()) return result

        val todayCal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val todayYear = todayCal.get(Calendar.YEAR)
        val todayDayOfYear = todayCal.get(Calendar.DAY_OF_YEAR)

        val yesterdayCal = (todayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterdayYear = yesterdayCal.get(Calendar.YEAR)
        val yesterdayDayOfYear = yesterdayCal.get(Calendar.DAY_OF_YEAR)

        val sameYearFormat = SimpleDateFormat("d MMM", locale).apply { this.timeZone = timeZone }
        val otherYearFormat = SimpleDateFormat("d MMM yyyy", locale).apply { this.timeZone = timeZone }
        val entryCal = Calendar.getInstance(timeZone)

        var lastSectionId: String? = null
        for (item in unpinned) {
            entryCal.timeInMillis = item.value.timeStamp
            val year = entryCal.get(Calendar.YEAR)
            val dayOfYear = entryCal.get(Calendar.DAY_OF_YEAR)
            val sectionId = "date:$year-$dayOfYear"

            if (sectionId != lastSectionId) {
                lastSectionId = sectionId
                val title = when {
                    year == todayYear && dayOfYear == todayDayOfYear -> labels.today
                    year == yesterdayYear && dayOfYear == yesterdayDayOfYear -> labels.yesterday
                    year == todayYear -> sameYearFormat.format(Date(item.value.timeStamp))
                    else -> otherYearFormat.format(Date(item.value.timeStamp))
                }
                result.add(
                    ClipboardListItem.Header(
                        id = sectionId,
                        title = title,
                        isFirst = result.isEmpty(),
                    )
                )
            }
            result.add(ClipboardListItem.Entry(item.value, item.index))
        }

        return result
    }
}
