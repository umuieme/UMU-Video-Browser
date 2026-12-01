package com.umuieme.videowebbrowser.data.history

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How a day header is worded. [Date] is formatted with the locale by the UI. */
enum class DayLabelKind { Today, Yesterday, Date }

/** One line of the History list: a day header, or a page. */
sealed interface HistoryRow {
    data class Header(val day: LocalDate, val kind: DayLabelKind) : HistoryRow
    data class Entry(val entry: HistoryEntry) : HistoryRow
}

/** Turns the newest-first history into a list with a header before each day. Pure Kotlin. */
object HistoryGrouping {

    /**
     * @param entries newest first, as the DAO returns them.
     * @param nowMs the current time, to tell today and yesterday from older days.
     * @param zone decides where midnight is.
     */
    fun group(entries: List<HistoryEntry>, nowMs: Long, zone: ZoneId): List<HistoryRow> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val rows = mutableListOf<HistoryRow>()
        var currentDay: LocalDate? = null
        for (entry in entries) {
            val day = Instant.ofEpochMilli(entry.lastVisitedAt).atZone(zone).toLocalDate()
            if (day != currentDay) {
                rows += HistoryRow.Header(day, dayLabelKind(day, today))
                currentDay = day
            }
            rows += HistoryRow.Entry(entry)
        }
        return rows
    }

    fun dayLabelKind(day: LocalDate, today: LocalDate): DayLabelKind = when (day) {
        today -> DayLabelKind.Today
        today.minusDays(1) -> DayLabelKind.Yesterday
        else -> DayLabelKind.Date
    }
}
