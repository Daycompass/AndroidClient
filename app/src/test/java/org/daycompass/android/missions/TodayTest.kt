package org.daycompass.android.missions

import org.daycompass.android.api.TestValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class TodayTest {
    private val dao = FakeMissionDao()

    // A Thursday; its ISO week starts on Monday 2026-11-30.
    private val day = Day.of(LocalDate.of(2026, 12, 3).atStartOfDay(ZoneOffset.UTC).toEpochSecond(), ZoneOffset.UTC)
    private val now = day.start + 12 * HOUR

    private fun mission(
        goal: Long,
        archived: Boolean = false,
    ) = Mission(
        id = TestValues.hex(),
        title = "Alpha",
        colour = 2,
        weeklyGoalSecs = goal,
        archived = archived,
        updatedAt = 0,
    ).also(dao::saveMission)

    private fun task(
        missionId: String?,
        position: String,
        done: Boolean = false,
        on: String = day.key,
    ) = Task(
        id = TestValues.hex(),
        missionId = missionId,
        title = "Exercise 4",
        day = on,
        position = position,
        doneAt = if (done) now else null,
        updatedAt = 0,
    ).also(dao::saveTask)

    private fun entry(
        task: Task,
        start: Long,
        end: Long?,
    ) = TimeEntry(id = TestValues.hex(), taskId = task.id, startTs = start, endTs = end, updatedAt = 0)
        .also(dao::saveTimeEntry)

    @Test
    fun aDayIsItsOwnMidnightsAndItsWeekStartsOnMonday() {
        val berlin = ZoneId.of("Europe/Berlin")
        // The clocks go back that night, so the day has 25 hours.
        val sunday = Day.of(LocalDate.of(2026, 10, 25).atStartOfDay(berlin).toEpochSecond() + HOUR, berlin)

        assertEquals("2026-10-25", sunday.key)
        assertEquals(25 * HOUR, sunday.end - sunday.start)
        assertEquals(LocalDate.of(2026, 10, 19).atStartOfDay(berlin).toEpochSecond(), sunday.weekStart)
        assertEquals("2026-12-04", day.tomorrow)
    }

    @Test
    fun tasksUnderAMissionComeFirstAndTheirTimeCounts() {
        val alpha = mission(goal = 10 * HOUR)
        val archived = mission(goal = 5 * HOUR, archived = true)
        val running = task(alpha.id, "a0")
        val done = task(alpha.id, "a1", done = true)
        val other = task(null, "a2")
        val goneMission = task(TestValues.hex(), "a3")
        entry(running, day.start + HOUR, day.start + 2 * HOUR)
        entry(running, now - 600, null)
        // Earlier this week, under the archived mission: counts for the week, not for today.
        entry(task(archived.id, "a0", on = "2026-11-30"), day.weekStart, day.weekStart + 1800)
        // Under no mission: tracked, but no mission hours.
        entry(other, day.start + 3 * HOUR, day.start + 4 * HOUR)

        val view = dao.today(day).view(now)

        assertEquals(listOf(running.id), view.open.map { it.task.id })
        assertEquals(listOf(done.id), view.done.map { it.task.id })
        assertEquals(listOf(other.id, goneMission.id), view.otherOpen.map { it.task.id })
        assertEquals(HOUR + 600, view.open.single().trackedSecs)
        assertNotNull(view.open.single().running)
        assertEquals(HOUR + 600, view.todaySecs)
        assertEquals(HOUR + 600 + 1800, view.weekSecs)
        assertEquals("only active missions have a goal", 10 * HOUR, view.weekGoalSecs)
        assertEquals(listOf(alpha.id), view.active.map { it.id })
    }

    @Test
    fun theTimelineClipsToTheDayAndRunsToNow() {
        val todo = task(null, "a0")
        entry(todo, day.start - HOUR, day.start + HOUR)
        entry(todo, now - 600, null)

        val view = dao.today(day).view(now)

        assertEquals(listOf(day.start, now - 600), view.blocks.map { it.from })
        assertEquals(listOf(day.start + HOUR, now), view.blocks.map { it.until })
        assertEquals(HOUR + 600, view.trackedTodaySecs)
        assertNull(view.blocks.first().colour)
    }

    @Test
    fun aFilterNarrowsTheTasksButNotTheHours() {
        val alpha = mission(goal = 0)
        val beta = mission(goal = 0)
        val mine = task(alpha.id, "a0")
        entry(task(beta.id, "a1"), day.start, day.start + HOUR)

        val view = dao.today(day).view(now, filter = alpha.id)

        assertEquals(listOf(mine.id), (view.open + view.otherOpen).map { it.task.id })
        assertEquals(HOUR, view.todaySecs)
        assertNull("a mission that is gone filters nothing", dao.today(day).view(now, TestValues.hex()).filter)
    }

    @Test
    fun movesNameTheTwoTasksToLandBetween() {
        val (a, b, c) = listOf("a0", "a1", "a2").map { task(null, it) }

        val cards = dao.today(day).view(now).otherOpen

        assertNull(cards[0].up)
        assertEquals(Move(after = b.id, before = c.id), cards[0].down)
        assertEquals(Move(after = null, before = a.id), cards[1].up)
        assertEquals(Move(after = c.id, before = null), cards[1].down)
        assertEquals(Move(after = a.id, before = b.id), cards[2].up)
        assertNull(cards[2].down)
    }

    @Test
    fun focusIsTheRunningTaskElseTheFirstOpenOne() {
        val alpha = mission(goal = 0)
        val other = task(null, "a0")
        val first = task(alpha.id, "a1")
        assertEquals(
            "mission tasks come first",
            first.id,
            dao
                .today(day)
                .view(now)
                .focus()
                .current
                ?.task
                ?.id,
        )

        entry(other, now - 60, null)
        val focus = dao.today(day).view(now).focus()

        assertEquals(other.id, focus.current?.task?.id)
        assertEquals(1, focus.more)
    }

    @Test
    fun focusWithEverythingDoneSaysTheDayIsDone() {
        assertFalse(
            dao
                .today(day)
                .view(now)
                .focus()
                .planned,
        )

        task(null, "a0", done = true)
        val focus = dao.today(day).view(now).focus()

        assertNull(focus.current)
        assertTrue(focus.planned)
    }

    @Test
    fun durationsAndClocks() {
        assertEquals("2h 14m", formatDuration(2 * HOUR + 14 * 60 + 59))
        assertEquals("0m", formatDuration(59))
        assertEquals("2:05:09", formatClock(2 * HOUR + 5 * 60 + 9))
    }

    private companion object {
        const val HOUR = 3600L
    }
}
