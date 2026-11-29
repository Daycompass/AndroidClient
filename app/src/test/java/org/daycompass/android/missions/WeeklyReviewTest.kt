package org.daycompass.android.missions

import org.daycompass.android.api.TestValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class WeeklyReviewTest {
    private val dao = FakeMissionDao()

    // Wednesday 2026-12-02 12:00 UTC; its week starts Monday 2026-11-30.
    private val monday = LocalDate.of(2026, 11, 30)
    private val now = at(2, 12)
    private var clock = now
    private val store = MissionStore(dao, clock = { clock }, onChange = {})

    /** Unix seconds of [day] days after Monday, at [hour]:[minute] UTC. */
    private fun at(
        day: Long,
        hour: Int,
        minute: Int = 0,
    ) = monday.plusDays(day).atTime(hour, minute).toEpochSecond(ZoneOffset.UTC)

    private fun mission(
        title: String,
        goalHours: Long = 0,
        archived: Boolean = false,
    ) = Mission(
        id = TestValues.hex(),
        title = title,
        colour = 1,
        weeklyGoalSecs = goalHours * HOUR,
        archived = archived,
        updatedAt = 0,
    ).also(dao::saveMission)

    private fun task(
        missionId: String?,
        title: String = "Exercise 4",
        doneAt: Long? = null,
        deleted: Boolean = false,
    ) = Task(
        id = TestValues.hex(),
        missionId = missionId,
        title = title,
        position = "a0",
        doneAt = doneAt,
        deleted = deleted,
        updatedAt = 0,
    ).also(dao::saveTask)

    private fun tracked(
        missionId: String?,
        start: Long,
        end: Long?,
    ) {
        val task = task(missionId)
        dao.saveTimeEntry(
            TimeEntry(id = TestValues.hex(), taskId = task.id, startTs = start, endTs = end, updatedAt = 0),
        )
    }

    private fun view() = dao.weekReview(monday, ZoneOffset.UTC).view(now)

    @Test
    fun hoursPerDayCountMissionTimeAndTheShareIsOfAllTrackedTime() {
        val maths = mission("Maths")
        tracked(maths.id, at(-1, 23), at(0, 1)) // From the week before: one hour on Monday.
        tracked(maths.id, at(1, 23, 30), at(2, 0, 30)) // Half an hour on Tuesday, half on Wednesday.
        tracked(maths.id, at(2, 11), null) // Running: an hour up to now.
        tracked(null, at(3, 10), at(3, 13)) // "Other": three hours, tracked but no mission hours.

        val view = view()

        assertEquals(
            listOf(HOUR, HOUR / 2, HOUR + HOUR / 2, 0, 0, 0, 0),
            view.days.map { it.second },
        )
        assertEquals(monday, view.days.first().first)
        assertEquals(3 * HOUR, view.missionSecs)
        assertEquals(6 * HOUR, view.trackedSecs)
        assertEquals(50L, view.share)
        assertEquals(listOf(maths.id), view.goals.map { it.mission.id })
    }

    @Test
    fun withNothingTrackedThereIsNoShare() {
        assertNull(view().share)
    }

    @Test
    fun goalsAreTodaysUntilTheWeekIsReviewedThenItsSnapshot() {
        val maths = mission("Maths", goalHours = 10)
        val art = mission("art")
        mission("Chemistry") // No goal and no time: not listed.
        mission("Biology", goalHours = 5, archived = true) // Archived: no goal of today's.
        tracked(art.id, at(0, 9), at(0, 10))

        val today = view()
        assertFalse(today.snapshot)
        assertEquals(listOf(art.id to 0L, maths.id to 10 * HOUR), today.goals.map { it.mission.id to it.goalSecs })

        store.saveAnswers(monday.toString(), null, null, null)
        dao.saveMission(maths.copy(weeklyGoalSecs = 20 * HOUR))

        val reviewed = view()
        assertTrue(reviewed.snapshot)
        assertEquals(10 * HOUR, reviewed.goals.single { it.mission.id == maths.id }.goalSecs)
    }

    @Test
    fun doneListsTheWeeksLiveTasksInTheOrderTheyWereDone() {
        val maths = mission("Maths")
        val later = task(maths.id, title = "Later", doneAt = at(3, 9))
        val first = task(null, title = "First", doneAt = at(0, 9))
        task(null, doneAt = at(-1, 9)) // The week before.
        task(null, doneAt = at(1, 9), deleted = true)
        task(null) // Open.

        val done = view().done

        assertEquals(listOf(first.id, later.id), done.map { it.task.id })
        assertEquals(listOf(null, maths.id), done.map { it.mission?.id })
        assertEquals(listOf(monday, monday.plusDays(3)), done.map { it.date })
    }

    @Test
    fun theFirstAnswersTakeTodaysGoalsAndLaterEditsKeepThem() {
        val maths = mission("Maths", goalHours = 10)
        val week = monday.toString()

        store.saveAnswers(week, "Exercises\nevery day", null, null)
        dao.saveMission(maths.copy(weeklyGoalSecs = 20 * HOUR))
        clock += 60
        store.saveAnswers(week, "Exercises", "Sleep", null)

        val review = dao.reviews.getValue(week)
        assertEquals(listOf(ReviewGoal(maths.id, 10 * HOUR)), review.goals)
        assertEquals("Exercises", review.wentWell)
        assertEquals("Sleep", review.wentBadly)
        assertNull(review.changeNext)
        assertEquals(clock, review.updatedAt)
        assertTrue(review.dirty)
        assertEquals(listOf(week), dao.weekReview(monday, ZoneOffset.UTC).history)
    }

    @Test
    fun aReviewWrittenAfterADeleteTakesTodaysGoalsAndAStampAfterTheTombstone() {
        val maths = mission("Maths", goalHours = 10)
        val week = monday.toString()
        dao.saveReview(Review(weekStart = week, deleted = true, updatedAt = clock + 5))

        store.saveAnswers(week, "Exercises", null, null)

        val review = dao.reviews.getValue(week)
        assertFalse(review.deleted)
        assertEquals(listOf(ReviewGoal(maths.id, 10 * HOUR)), review.goals)
        assertEquals(clock + 6, review.updatedAt)
    }

    @Test
    fun settingGoalsWritesTheReviewFirstSoTheWeekKeepsTheGoalsItHad() {
        val maths = mission("Maths", goalHours = 10)
        val art = mission("Art", goalHours = 2)
        val week = monday.toString()

        store.setGoals(week, mapOf(maths.id to 20 * HOUR, art.id to 2 * HOUR, TestValues.hex() to HOUR))

        assertEquals(
            listOf(ReviewGoal(art.id, 2 * HOUR), ReviewGoal(maths.id, 10 * HOUR)),
            dao.reviews.getValue(week).goals,
        )
        assertEquals(20 * HOUR, dao.missions.getValue(maths.id).weeklyGoalSecs)
        assertTrue(dao.missions.getValue(maths.id).dirty)
        // Unchanged: not written again.
        assertFalse(dao.missions.getValue(art.id).dirty)

        clock += 60
        store.setGoals(week, mapOf(maths.id to 20 * HOUR))
        assertEquals(now, dao.reviews.getValue(week).updatedAt)
    }

    @Test
    fun theMarkdownHasTheNumbersAndLeavesOutEmptySections() {
        val maths = mission("Maths", goalHours = 10)
        tracked(maths.id, at(0, 9), at(0, 14))
        tracked(null, at(0, 15), at(0, 20))

        val text = view().markdown(wentWell = " Exercises\nevery day ", wentBadly = "", changeNext = "  ")

        assertEquals(
            "# Week of 30 November 2026\n\n" +
                "Mission Hours: 5h 0m, 50% of 10h 0m tracked\n\n" +
                "## Mission Hours per day\n\n" +
                "- Monday 30 Nov: 5h 0m\n" +
                "- Tuesday 1 Dec: 0m\n" +
                "- Wednesday 2 Dec: 0m\n" +
                "- Thursday 3 Dec: 0m\n" +
                "- Friday 4 Dec: 0m\n" +
                "- Saturday 5 Dec: 0m\n" +
                "- Sunday 6 Dec: 0m\n\n" +
                "## Missions\n\n" +
                "- Maths: 5h 0m of 10h 0m\n\n" +
                "## What went well\n\n" +
                "Exercises\nevery day\n",
            text,
        )
    }

    private companion object {
        const val HOUR = 3600L
    }
}
