package org.daycompass.android.missions

import org.daycompass.android.api.TestValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionStoreTest {
    private val dao = FakeMissionDao()
    private var now = 1_800_000_000L
    private var changes = 0
    private val store = MissionStore(dao, clock = { now }, onChange = { changes++ })

    @Test
    fun anEditTakesTheCorrectedClockAndAsksForASync() {
        val id = newRecordId()
        store.save(Mission(id = id, title = "Alpha", colour = 0, weeklyGoalSecs = 0, updatedAt = 0))

        assertTrue(Regex("[0-9a-f]{32}").matches(id))
        assertEquals(now, dao.missions.getValue(id).updatedAt)
        assertTrue(dao.missions.getValue(id).dirty)
        assertEquals(1, changes)
    }

    @Test
    fun aSecondEditInTheSameSecondIsStillNewer() {
        val task = Task(id = newRecordId(), title = "Alpha", position = "a0", updatedAt = 0)
        store.save(task)
        store.save(task.copy(title = "Beta"))

        assertEquals(now + 1, dao.tasks.getValue(task.id).updatedAt)
    }

    @Test
    fun startingATimerEndsTheRunningOneAtItsStart() {
        val running = runningSince(now - 600)
        dao.saveTimeEntry(running)
        val taskId = TestValues.hex()

        store.startTimer(taskId)

        assertEquals(now, dao.timeEntries.getValue(running.id).endTs)
        val started = dao.runningTimeEntries().single()
        assertEquals(taskId, started.taskId)
        assertEquals(now, started.startTs)
        assertTrue(dao.timeEntries.values.all { it.dirty })
    }

    @Test
    fun startingTheRunningTaskAgainChangesNothing() {
        val running = runningSince(now - 600)
        dao.saveTimeEntry(running)

        store.startTimer(running.taskId)

        assertEquals(listOf(running), dao.timeEntries.values.toList())
    }

    @Test
    fun stoppingEndsAfterTheStartEvenWithinTheSameSecond() {
        store.startTimer(TestValues.hex())
        val entry = dao.runningTimeEntries().single()

        store.stopTimer(entry.id)

        assertEquals(now + 1, dao.timeEntries.getValue(entry.id).endTs)
        assertNull(dao.runningTimeEntries().firstOrNull())
    }

    private fun runningSince(start: Long) =
        TimeEntry(id = TestValues.hex(), taskId = TestValues.hex(), startTs = start, updatedAt = start)

    @Test
    fun deletingSendsATombstone() {
        val entry =
            TimeEntry(
                id = TestValues.hex(),
                taskId = TestValues.hex(),
                startTs = now - 60,
                endTs = now,
                updatedAt = now,
            )
        dao.saveTimeEntry(entry)

        store.deleteEntry(entry.id)

        val tombstone = dao.timeEntries.getValue(entry.id)
        assertTrue(tombstone.deleted && tombstone.dirty)
        assertEquals(now + 1, tombstone.updatedAt)
    }

    @Test
    fun addedTimeGoesOnALiveTaskOnly() {
        val live = task(day = null, position = "a0")
        val gone = task(day = null, position = "a1").copy(deleted = true).also(dao::saveTask)

        store.addEntry(live.id, now - 2700, now)
        store.addEntry(gone.id, now - 2700, now)

        val added = dao.timeEntries.values.single()
        assertEquals(listOf(live.id, now - 2700, now), listOf(added.taskId, added.startTs, added.endTs))
        assertTrue(added.dirty)
    }

    @Test
    fun aCorrectionChangesTaskStartAndEnd() {
        val other = task(day = null, position = "a0")
        val entry =
            TimeEntry(id = TestValues.hex(), taskId = TestValues.hex(), startTs = now - 60, endTs = now, updatedAt = 0)
        dao.saveTimeEntry(entry)

        store.correctEntry(entry.id, other.id, now - 3600, now - 1800)

        val corrected = dao.timeEntries.getValue(entry.id)
        assertEquals(
            listOf(other.id, now - 3600, now - 1800),
            listOf(corrected.taskId, corrected.startTs, corrected.endTs),
        )
        assertTrue(corrected.dirty)
    }

    @Test
    fun aRunningEntryIsNeitherCorrectedNorDeleted() {
        val other = task(day = null, position = "a0")
        val running = runningSince(now - 600)
        dao.saveTimeEntry(running)

        store.correctEntry(running.id, other.id, now - 3600, now - 1800)
        store.deleteEntry(running.id)

        assertEquals(running, dao.timeEntries.getValue(running.id))
    }

    private fun task(
        day: String?,
        position: String,
        doneAt: Long? = null,
    ) = Task(id = TestValues.hex(), title = "Alpha", day = day, position = position, doneAt = doneAt, updatedAt = 0)
        .also(dao::saveTask)

    @Test
    fun aNewTaskGoesAfterTheDaysOtherTasks() {
        val first = task("2026-11-30", "a0")

        store.addTask("2026-11-30", "Beta", missionId = null)

        val added = dao.tasksOfDay("2026-11-30").last()
        assertEquals("Beta", added.title)
        assertTrue(added.position > first.position)
        assertTrue(added.dirty)
    }

    @Test
    fun doneStopsTheTasksTimerAndOpenAgainKeepsIt() {
        val todo = task("2026-11-30", "a0")
        store.startTimer(todo.id)

        store.setDone(todo.id, done = true)

        assertEquals(now, dao.tasks.getValue(todo.id).doneAt)
        assertTrue(dao.runningTimeEntries().isEmpty())

        store.setDone(todo.id, done = false)

        assertNull(dao.tasks.getValue(todo.id).doneAt)
        assertTrue(dao.runningTimeEntries().isEmpty())
    }

    @Test
    fun aMoveLandsBetweenItsNeighbours() {
        val a = task("2026-11-30", "a0")
        val b = task("2026-11-30", "a1")
        val c = task("2026-11-30", "a2")

        store.moveTask(c.id, Move(after = a.id, before = b.id))

        assertEquals(listOf(a.id, c.id, b.id), dao.tasksOfDay("2026-11-30").map { it.id })
    }

    @Test
    fun tomorrowPutsTheTaskAtTheEndOfThatDay() {
        val todo = task("2026-11-30", "a0")
        val planned = task("2026-12-01", "a5")

        store.moveToEndOf(todo.id, "2026-12-01")

        assertEquals(listOf(planned.id, todo.id), dao.tasksOfDay("2026-12-01").map { it.id })
    }

    @Test
    fun theBacklogTakesNewAndMovedTasksAtItsEnd() {
        val planned = task("2026-11-30", "a0")
        val waiting = task(null, "a0")

        store.addTask(null, "Beta", missionId = null)
        store.moveToEndOf(planned.id, null)

        val backlog = dao.tasksOfDay(null)
        assertEquals("Beta", backlog[1].title)
        assertEquals(listOf(waiting.id, backlog[1].id, planned.id), backlog.map { it.id })
        assertNull(dao.tasks.getValue(planned.id).day)
    }

    @Test
    fun carryOverMovesOnlyOpenTasksOfEarlierDaysInTheirOrder() {
        val today = task("2026-11-30", "a0")
        val older = task("2026-11-27", "a9")
        val yesterday = task("2026-11-29", "a0")
        task("2026-11-29", "a1", doneAt = now)
        task(day = null, position = "a0")

        store.carryOver("2026-11-30")

        assertEquals(listOf(today.id, older.id, yesterday.id), dao.tasksOfDay("2026-11-30").map { it.id })
        assertTrue(dao.openTasksBefore("2026-11-30").isEmpty())
    }

    @Test
    fun clearedNotesAreGone() {
        val todo = task("2026-11-30", "a0")
        store.setNotes(todo.id, "Chapter 3")
        store.setNotes(todo.id, null)

        assertNull(dao.tasks.getValue(todo.id).notes)
    }

    @Test
    fun anEditKeepsWhetherTheMissionIsArchivedAndSkipsADeletedOne() {
        val alpha = Mission(id = newRecordId(), title = "Alpha", colour = 0, weeklyGoalSecs = 0, updatedAt = 0)
        store.editMission(alpha)
        store.setArchived(alpha.id, true)
        store.editMission(alpha.copy(title = "Beta"))

        val stored = dao.missions.getValue(alpha.id)
        assertEquals("Beta", stored.title)
        assertTrue(stored.archived && stored.dirty)

        dao.saveMission(stored.copy(deleted = true, dirty = false))
        store.editMission(alpha.copy(title = "Gamma"))
        store.setArchived(alpha.id, false)

        assertEquals(stored.copy(deleted = true, dirty = false), dao.missions.getValue(alpha.id))
    }
}
