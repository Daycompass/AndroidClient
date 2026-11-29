package org.daycompass.android.missions

import org.daycompass.android.api.TestValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class LogTest {
    private val dao = FakeMissionDao()
    private val monday = LocalDate.of(2026, 11, 30)
    private val utc: ZoneId = ZoneOffset.UTC
    private val mondayStart = monday.startIn(utc)

    private fun task(day: String?) =
        Task(id = TestValues.hex(), title = "Exercise 4", day = day, position = "a0", updatedAt = 0).also(dao::saveTask)

    private fun entry(
        task: Task,
        start: Long,
        end: Long?,
    ) = TimeEntry(id = TestValues.hex(), taskId = task.id, startTs = start, endTs = end, updatedAt = 0)
        .also(dao::saveTimeEntry)

    @Test
    fun anEntryPastMidnightCountsOnBothDaysAndARunningOneUpToNow() {
        val task = task("2026-11-30")
        val tuesday = mondayStart + 86_400
        entry(task, tuesday - 1800, tuesday + 1800)
        val running = entry(task, tuesday + 7200, null)
        val now = tuesday + 7200 + 600

        val view = dao.log(monday, utc).view(now)

        assertEquals((0L..6L).map { monday.plusDays(it) }, view.days.map { it.date })
        assertEquals(listOf(1800L, 1800L + 600L), view.days.take(2).map { it.trackedSecs })
        val last = view.days[1].blocks.last()
        assertEquals(running.id, last.entry.id)
        assertEquals(now, last.until)
        assertEquals(3600L + 600L, view.weekSecs)
    }

    @Test
    fun aDayIsAsLongAsTheClocksMakeIt() {
        val berlin = ZoneId.of("Europe/Berlin")

        // Summer time ends on Sunday 25 October 2026.
        val view = dao.log(LocalDate.of(2026, 10, 19), berlin).view(0)

        assertEquals(25L * 3600, view.days[6].end - view.days[6].start)
    }

    @Test
    fun timeGoesOnTheBacklogTheWeeksDaysOrATaskOfAnotherWeekTrackedInIt() {
        val backlog = task(null)
        val wednesday = task("2026-12-02")
        val earlier = task("2026-11-23")
        entry(earlier, mondayStart + 60, mondayStart + 120)
        // Another week, no time this week.
        task("2026-11-16")

        val view = dao.log(monday, utc).view(mondayStart)

        assertEquals(listOf(null, LocalDate.of(2026, 12, 2)), view.planned.map { it.date })
        assertEquals(listOf(backlog.id, wednesday.id), view.planned.flatMap { group -> group.tasks.map { it.id } })
        assertEquals(listOf(earlier.id), view.otherWeeks.map { it.id })
    }

    @Test
    fun minutesAreAWholeNumberUpToADay() {
        assertEquals(45L, minutesOf("45"))
        assertEquals(1440L, minutesOf(" 1440 "))
        listOf("0", "1441", "-5", "1.5", "", "abc").forEach { assertNull(it, minutesOf(it)) }
    }

    @Test
    fun aSpanEndsAfterItStartsAndNeitherIsAhead() {
        val now = 1_800_000_000L
        assertNull(checkSpan(now - 60, now, now))
        assertEquals(EntryError.StartInFuture, checkSpan(now + 1, now + 60, now))
        assertEquals(EntryError.EndInFuture, checkSpan(now - 60, now + 1, now))
        assertEquals(EntryError.EndNotAfterStart, checkSpan(now - 60, now - 60, now))
    }
}
