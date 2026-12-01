package com.umuieme.videowebbrowser.data.history

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryGroupingTest {

    private val zone = ZoneId.of("Asia/Kathmandu")
    private val now = ZonedDateTime.of(2025, 11, 27, 15, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun entry(id: Long, time: Long) = HistoryEntry(id = id, url = "https://e.com/$id", lastVisitedAt = time)

    @Test
    fun `empty history gives no rows`() {
        assertTrue(HistoryGrouping.group(emptyList(), now, zone).isEmpty())
    }

    @Test
    fun `entries are grouped under today, yesterday and older days in order`() {
        val entries = listOf(
            entry(1, at(2025, 11, 27, 14)),
            entry(2, at(2025, 11, 27, 9)),
            entry(3, at(2025, 11, 26, 23)),
            entry(4, at(2025, 11, 24, 10)),
        )

        val rows = HistoryGrouping.group(entries, now, zone)

        assertEquals(
            listOf(
                HistoryRow.Header(LocalDate.of(2025, 11, 27), DayLabelKind.Today),
                HistoryRow.Entry(entries[0]),
                HistoryRow.Entry(entries[1]),
                HistoryRow.Header(LocalDate.of(2025, 11, 26), DayLabelKind.Yesterday),
                HistoryRow.Entry(entries[2]),
                HistoryRow.Header(LocalDate.of(2025, 11, 24), DayLabelKind.Date),
                HistoryRow.Entry(entries[3]),
            ),
            rows,
        )
    }

    @Test
    fun `an entry just after local midnight lands on the new day`() {
        val entries = listOf(entry(1, at(2025, 11, 27, 0, 1)), entry(2, at(2025, 11, 26, 23, 59)))

        val headers = HistoryGrouping.group(entries, now, zone).filterIsInstance<HistoryRow.Header>()

        assertEquals(listOf(DayLabelKind.Today, DayLabelKind.Yesterday), headers.map { it.kind })
    }

    @Test
    fun `day label kinds`() {
        val today = LocalDate.of(2025, 3, 1)
        assertEquals(DayLabelKind.Today, HistoryGrouping.dayLabelKind(today, today))
        assertEquals(DayLabelKind.Yesterday, HistoryGrouping.dayLabelKind(LocalDate.of(2025, 2, 28), today))
        assertEquals(DayLabelKind.Date, HistoryGrouping.dayLabelKind(LocalDate.of(2025, 2, 27), today))
    }
}
