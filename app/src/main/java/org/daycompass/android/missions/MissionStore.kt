package org.daycompass.android.missions

import android.content.Context
import org.daycompass.android.buffer.BufferDatabase
import org.daycompass.android.sync.Sync

/**
 * Local edits of the missions copy. Every write stamps `updated_at`, marks the record dirty
 * and asks for a sync soon; nothing here talks to the network. Blocks; call it off the main
 * thread.
 */
class MissionStore(
    private val dao: MissionDao,
    /** Unix seconds of the device clock, corrected by the server's (`GET /api/v1/device/me`). */
    private val clock: () -> Long,
    private val onChange: () -> Unit,
) {
    fun save(mission: Mission) =
        write { dao.saveMission(mission.copy(updatedAt = stamp(dao.mission(mission.id)), dirty = true)) }

    fun save(task: Task) = write { dao.saveTask(task.copy(updatedAt = stamp(dao.task(task.id)), dirty = true)) }

    fun save(entry: TimeEntry) = write { saveEntry(entry) }

    fun save(review: Review) =
        write { dao.saveReview(review.copy(updatedAt = stamp(dao.review(review.weekStart)), dirty = true)) }

    /** Sends a tombstone. As on the dashboard, only time entries are deleted, and nothing with them. */
    fun delete(entry: TimeEntry) = save(entry.copy(deleted = true))

    /**
     * Starts a timer on [taskId]. One timer runs per account: one still running here ends at
     * this one's start. A timer running on another device is ended by the server, which says so
     * on the next sync.
     */
    fun startTimer(taskId: String) =
        write {
            val running = dao.runningTimeEntries()
            if (running.none { it.taskId == taskId }) {
                val now = clock()
                running.forEach { saveEntry(it.copy(endTs = endAt(now, it))) }
                saveEntry(TimeEntry(id = newRecordId(), taskId = taskId, startTs = now, updatedAt = now))
            }
        }

    /** Stops the entry if it still runs. */
    fun stopTimer(entryId: String) =
        write {
            dao
                .timeEntry(entryId)
                ?.takeIf { it.endTs == null && !it.deleted }
                ?.let { saveEntry(it.copy(endTs = endAt(clock(), it))) }
        }

    private fun saveEntry(entry: TimeEntry) =
        dao.saveTimeEntry(entry.copy(updatedAt = stamp(dao.timeEntry(entry.id)), dirty = true))

    /**
     * Later than the stored version, even within the same second: an edit made while a sync is
     * on its way must not be mistaken for the version that sync sent.
     */
    private fun stamp(stored: SyncRecord?): Long = maxOf(clock(), (stored?.updatedAt ?: 0) + 1)

    private fun write(block: () -> Unit) {
        dao.inTransaction(block)
        onChange()
    }

    companion object {
        private const val MILLIS_PER_SECOND = 1_000L

        @Volatile private var instance: MissionStore? = null

        fun get(context: Context): MissionStore =
            instance ?: synchronized(this) {
                instance ?: context.applicationContext.let { app ->
                    MissionStore(
                        dao = BufferDatabase.get(app).missionDao(),
                        clock = { System.currentTimeMillis() / MILLIS_PER_SECOND + Sync.clockSkewSeconds(app) },
                        onChange = { Sync.syncMissionsSoon(app) },
                    ).also { instance = it }
                }
            }
    }
}

/** An end the wire format accepts: after the start, even for a timer started this second. */
private fun endAt(
    now: Long,
    entry: TimeEntry,
) = maxOf(now, entry.startTs + 1)
