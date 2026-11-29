package org.daycompass.android.screentime

import org.daycompass.android.api.DailyCategoryTotal
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ScreenTimeTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    // Wednesday; its week runs from Monday 23 November to Sunday 29 November.
    private val wednesday = LocalDate.of(2026, 11, 25)

    @Test
    fun theDayHasItsCategoriesLongestFirstAndNoCategoryLast() {
        val midnight = wednesday.atStartOfDay(berlin).toEpochSecond()
        val view =
            screenTimeView(
                listOf(
                    DailyCategoryTotal(midnight, null, 900),
                    DailyCategoryTotal(midnight, "Games", 600),
                    DailyCategoryTotal(midnight, "Study", 1800),
                ),
                wednesday,
                berlin,
            )

        assertEquals(listOf("Study" to 1800L, "Games" to 600L, null to 900L), view.categories)
        assertEquals(3300L, view.dayTotalSecs)
        assertEquals(LocalDate.of(2026, 11, 23), view.week.first().first)
        assertEquals(LocalDate.of(2026, 11, 29), view.week.last().first)
        assertEquals(3300L, view.week[2].second)
        assertEquals(3300L, view.weekTotalSecs)
    }

    @Test
    fun accountDaysLandOnTheirDateInAZoneLessThanHalfADayAway() {
        // The account's default zone is UTC; a phone in New York sees UTC midnight the evening before.
        val newYork = ZoneId.of("America/New_York")
        val utcMidnight = wednesday.atStartOfDay(ZoneId.of("UTC")).toEpochSecond()
        val sundayBefore = LocalDate.of(2026, 11, 22).atStartOfDay(ZoneId.of("UTC")).toEpochSecond()

        val view =
            screenTimeView(
                listOf(DailyCategoryTotal(utcMidnight, "Study", 60), DailyCategoryTotal(sundayBefore, "Study", 30)),
                wednesday,
                newYork,
            )

        assertEquals(listOf("Study" to 60L), view.categories)
        assertEquals(60L, view.weekTotalSecs)
    }

    @Test
    fun theWindowCoversTheWeekWithADayToSpare() {
        val (start, end) = weekWindow(LocalDate.of(2026, 11, 23), berlin)

        assertEquals(LocalDate.of(2026, 11, 22).atStartOfDay(berlin).toEpochSecond(), start)
        assertEquals(LocalDate.of(2026, 12, 1).atStartOfDay(berlin).toEpochSecond(), end)
    }

    @Test
    fun categoryColoursMatchTheDashboard() {
        // Pinned in the backend's categories::palette tests.
        assertEquals(6, categorySlot("Study"))
        assertEquals(4, categorySlot("Games"))
        // Multi-byte UTF-8 must hash byte by byte, unsigned, as on the server.
        assertEquals(3, categorySlot("Ünïcode"))
    }
}
