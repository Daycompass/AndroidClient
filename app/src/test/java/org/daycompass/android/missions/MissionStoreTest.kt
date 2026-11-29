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

        store.delete(entry)

        val tombstone = dao.timeEntries.getValue(entry.id)
        assertTrue(tombstone.deleted && tombstone.dirty)
        assertEquals(now + 1, tombstone.updatedAt)
    }
}
