package org.daycompass.android.missions

import org.daycompass.android.api.TestValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PlanTest {
    private val dao = FakeMissionDao()
    private val monday = LocalDate.of(2026, 11, 30)

    private fun mission(archived: Boolean = false) =
        Mission(
            id = TestValues.hex(),
            title = "Alpha",
            colour = 2,
            weeklyGoalSecs = 0,
            archived = archived,
            updatedAt = 0,
        ).also(dao::saveMission)

    private fun task(
        day: String?,
        position: String,
        missionId: String? = null,
        done: Boolean = false,
    ) = Task(
        id = TestValues.hex(),
        missionId = missionId,
        title = "Exercise 4",
        day = day,
        position = position,
        doneAt = if (done) 1 else null,
        updatedAt = 0,
    ).also(dao::saveTask)

    private fun ids(cards: List<TaskCard>) = cards.map { it.task.id }

    @Test
    fun theBacklogComesFirstThenMondayToSundayEachInItsOrder() {
        val backlog = task(null, "a0")
        val second = task("2026-11-30", "a1")
        val first = task("2026-11-30", "a0")
        val done = task("2026-11-30", "a2", done = true)
        val sunday = task("2026-12-06", "a0")
        // Outside the week.
        task("2026-11-29", "a0")
        task("2026-12-07", "a0")

        val view = dao.plan(monday).view()

        assertEquals(listOf(null) + (0L..6L).map { monday.plusDays(it) }, view.columns.map { it.date })
        assertEquals(listOf(backlog.id), ids(view.columns[0].open))
        assertEquals(listOf(first.id, second.id), ids(view.columns[1].open))
        assertEquals(listOf(done.id), ids(view.columns[1].done))
        assertEquals(listOf(sunday.id), ids(view.columns[7].open))
        assertEquals((2..6).map { emptyList<String>() }, (2..6).map { ids(view.columns[it].open) })
    }

    @Test
    fun movesStayWithinTheOpenTasksOfOneColumn() {
        val a = task("2026-11-30", "a0")
        val b = task("2026-11-30", "a1")
        task("2026-11-30", "a2", done = true)
        task("2026-12-01", "a0")

        val view = dao.plan(monday).view()
        val (first, second) = view.columns[1].open

        assertNull(first.up)
        assertEquals(Move(after = b.id, before = null), first.down)
        assertEquals(Move(after = null, before = a.id), second.up)
        assertNull(second.down)
    }

    @Test
    fun theFilterAndHideDoneOnlyNarrowWhatIsShown() {
        val alpha = mission()
        val archived = mission(archived = true)
        val under = task("2026-11-30", "a0", alpha.id)
        task("2026-11-30", "a1")
        task("2026-11-30", "a2", alpha.id, done = true)
        val goneMission = task(null, "a0", TestValues.hex())

        val filtered = dao.plan(monday).view(filter = alpha.id, hideDone = true)

        assertEquals(alpha.id, filtered.filter)
        assertEquals(listOf(alpha), filtered.active)
        assertEquals(listOf(under.id), ids(filtered.columns[1].open))
        assertEquals(emptyList<TaskCard>(), filtered.columns[1].done)
        assertEquals(emptyList<TaskCard>(), filtered.columns[0].open)

        // An archived mission is no filter; a task whose mission is gone counts as "Other".
        val all = dao.plan(monday).view(filter = archived.id)
        val (backlog, planned) = all.columns
        assertNull(all.filter)
        assertEquals(alpha, planned.open[0].mission)
        assertEquals(listOf(goneMission.id), ids(backlog.open))
        assertNull(backlog.open[0].mission)
    }

    @Test
    fun theHeadingNamesEveryMonthTheWeekTouches() {
        assertEquals("November 2026", weekHeading(LocalDate.of(2026, 11, 16)))
        assertEquals("November - December 2026", weekHeading(monday))
        assertEquals("December 2026 - January 2027", weekHeading(LocalDate.of(2026, 12, 28)))
    }
}
