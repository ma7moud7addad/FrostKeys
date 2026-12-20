// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard.clipboard

import com.macboard.keyboard.latin.ClipboardHistoryEntry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
 * 1. Pinned entries (if any) appear first under a "Pinned" header.
 * 2. Unpinned entries are grouped in reverse chronological order by local calendar date:
 *    - Today's calendar date -> "Today"
 *    - Yesterday's calendar date (today - 1 day) -> "Yesterday"
 *    - Older (same calendar year) -> "d MMM" (e.g., "21 Nov", "14 Sep", "22 Jun")
 *    - Older (previous calendar year) -> "d MMM yyyy" (e.g., "21 Nov 2025")
 * 3. Empty sections are never emitted.
 */
object ClipboardSectionGrouper {

    fun buildItems(
        entries: List<ClipboardHistoryEntry>,
        labels: ClipboardSectionLabels,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault(),
    ): List<ClipboardListItem> {
        if (entries.isEmpty()) return emptyList()

        val indexed = entries.withIndex()
        val pinned = indexed.filter { it.value.isPinned }
        val unpinned = indexed
            .filter { !it.value.isPinned }
            .sortedByDescending { it.value.timeStamp }

        val result = ArrayList<ClipboardListItem>(entries.size + 4)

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
