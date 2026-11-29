package org.daycompass.android.missions

import org.daycompass.android.api.TestValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ManageTest {
    private val dao = FakeMissionDao()

    // Wednesday 2026-12-02 12:00 UTC; its week starts Monday 2026-11-30.
    private val now = LocalDate.of(2026, 12, 2).atTime(12, 0).toEpochSecond(ZoneOffset.UTC)
    private val monday = LocalDate.of(2026, 11, 30).atStartOfDay().toEpochSecond(ZoneOffset.UTC)

    private fun mission(
        title: String,
        colour: Int = 0,
        archived: Boolean = false,
    ) = Mission(
        id = TestValues.hex(),
        title = title,
        colour = colour,
        weeklyGoalSecs = 0,
        archived = archived,
        updatedAt = 0,
    ).also(dao::saveMission)

    private fun tracked(
        missionId: String?,
        start: Long,
        end: Long?,
        taskDeleted: Boolean = false,
    ) {
        val task =
            Task(
                id = TestValues.hex(),
                missionId = missionId,
                title = "Exercise 4",
                position = "a0",
                deleted = taskDeleted,
                updatedAt = 0,
            ).also(dao::saveTask)
        dao.saveTimeEntry(
            TimeEntry(id = TestValues.hex(), taskId = task.id, startTs = start, endTs = end, updatedAt = 0),
        )
    }

    private fun view() = dao.manage().view(now, ZoneOffset.UTC)

    @Test
    fun activeMissionsComeFirstThenArchivedOnesEachByTitle() {
        val beta = mission("beta")
        val alpha = mission("Alpha")
        val old = mission("Aardvark", archived = true)
        dao.saveMission(mission("Gone").copy(deleted = true))

        val view = view()

        assertEquals(listOf(alpha.id, beta.id, old.id), view.rows.map { it.mission.id })
        assertEquals(2, view.active)
    }

    @Test
    fun aNewMissionTakesTheFirstColourNoActiveMissionUses() {
        assertEquals(0, view().freeColour)
        mission("Alpha", colour = 0)
        mission("Beta", colour = 2)
        mission("Old", colour = 1, archived = true)
        assertEquals(1, view().freeColour)
        (1..7).forEach { mission("M$it", colour = it) }
        assertEquals(0, view().freeColour)
    }

    @Test
    fun weekAndTotalCountTheMissionsTasksARunningTimerUpToNow() {
        val alpha = mission("Alpha")
        val beta = mission("Beta")
        tracked(alpha.id, monday - 3600, monday + 1800)
        tracked(alpha.id, now - 600, null)
        tracked(alpha.id, now - 7 * 86_400, now - 7 * 86_400 + 60)
        tracked(alpha.id, now - 300, now - 200, taskDeleted = true)
        tracked(null, now - 300, now - 200)

        val (first, second) = view().rows

        assertEquals(1800 + 600L, first.weekSecs)
        assertEquals(5400 + 600 + 60L, first.totalSecs)
        assertEquals(beta.id, second.mission.id)
        assertEquals(0L, second.totalSecs)
    }

    @Test
    fun aWeeklyGoalIsTypedInHours() {
        assertEquals(0L, goalSecsOf(""))
        assertEquals(0L, goalSecsOf("  "))
        assertEquals(27_000L, goalSecsOf("7.5"))
        assertEquals(27_000L, goalSecsOf(" 7,5 "))
        assertEquals(604_800L, goalSecsOf("168"))
        listOf("168.01", "-1", "abc", "NaN", "Infinity").forEach { assertNull(it, goalSecsOf(it)) }
    }

    @Test
    fun aGoalReadsBackAsTheHoursItWasTypedAs() {
        assertEquals("7.5", goalHours(27_000))
        assertEquals("10", goalHours(36_000))
        assertEquals("", goalHours(0))
        assertEquals(1000L, goalSecsOf(goalHours(1000)))
    }

    @Test
    fun aTitleIsAllANewMissionNeeds() {
        val input = MissionInput(colour = 3, title = "  Maths  ")

        assertTrue(input.errors.isEmpty())
        val mission = input.toMission("0".repeat(32))
        assertEquals("Maths", mission.title)
        assertEquals(0L, mission.weeklyGoalSecs)
        assertNull(mission.description)
        assertNull(mission.startsOn)
    }

    @Test
    fun theFormSaysWhatIsWrong() {
        val input =
            MissionInput(
                colour = 0,
                title = " \u0007 ",
                goalHours = "200",
                startsOn = LocalDate.of(2026, 9, 1),
                endsOn = LocalDate.of(2026, 8, 31),
            )

        assertEquals(
            setOf(MissionError.TitleBlank, MissionError.GoalInvalid, MissionError.PeriodInverted),
            input.errors,
        )
        assertTrue(input.copy(title = "Maths", goalHours = "", endsOn = input.startsOn).errors.isEmpty())
    }

    @Test
    fun aMissionsFormSavesItBackUnchanged() {
        val mission =
            Mission(
                id = TestValues.hex(),
                title = "Maths",
                colour = 4,
                weeklyGoalSecs = 27_000,
                description = "one\ntwo",
                why = "University",
                startsOn = "2026-09-01",
                endsOn = "2027-07-31",
                updatedAt = 0,
            )

        assertTrue(mission.input().hasDetails)
        assertEquals(mission, mission.input().toMission(mission.id))
    }
}
