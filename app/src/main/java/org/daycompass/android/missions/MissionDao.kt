package org.daycompass.android.missions

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

/**
 * The local missions copy. Tombstones (`deleted`) stay as rows, so their `updated_at` keeps
 * counting. One query per table and purpose, which Room needs spelled out for four tables.
 */
@Suppress("TooManyFunctions")
@Dao
interface MissionDao {
    @Query("SELECT * FROM mission WHERE id = :id")
    fun mission(id: String): Mission?

    @Query("SELECT * FROM task WHERE id = :id")
    fun task(id: String): Task?

    @Query("SELECT * FROM time_entry WHERE id = :id")
    fun timeEntry(id: String): TimeEntry?

    @Query("SELECT * FROM review WHERE weekStart = :weekStart")
    fun review(weekStart: String): Review?

    @Upsert
    fun saveMission(mission: Mission)

    @Upsert
    fun saveTask(task: Task)

    @Upsert
    fun saveTimeEntry(entry: TimeEntry)

    @Upsert
    fun saveReview(review: Review)

    @Query("SELECT * FROM mission WHERE dirty = 1 LIMIT :limit")
    fun dirtyMissions(limit: Int): List<Mission>

    @Query("SELECT * FROM task WHERE dirty = 1 LIMIT :limit")
    fun dirtyTasks(limit: Int): List<Task>

    @Query("SELECT * FROM time_entry WHERE dirty = 1 LIMIT :limit")
    fun dirtyTimeEntries(limit: Int): List<TimeEntry>

    @Query("SELECT * FROM review WHERE dirty = 1 LIMIT :limit")
    fun dirtyReviews(limit: Int): List<Review>

    @Query("UPDATE mission SET dirty = 1")
    fun markAllMissionsDirty()

    @Query("UPDATE task SET dirty = 1")
    fun markAllTasksDirty()

    @Query("UPDATE time_entry SET dirty = 1")
    fun markAllTimeEntriesDirty()

    @Query("UPDATE review SET dirty = 1")
    fun markAllReviewsDirty()

    @Query("SELECT * FROM time_entry WHERE endTs IS NULL AND deleted = 0")
    fun runningTimeEntries(): List<TimeEntry>

    @Query("SELECT cursor FROM missions_sync WHERE id = ${MissionsSyncState.SINGLE_ROW}")
    fun cursor(): Long?

    @Upsert
    fun saveSyncState(state: MissionsSyncState)

    /** Runs [block] as one transaction, for edits that read before they write. */
    @Transaction
    fun inTransaction(block: () -> Unit) = block()

    /**
     * Applies one sync response as a unit: [sent] records the server answered are clean again,
     * unless they were edited meanwhile; [changes] replace the local copy (the server's version
     * wins), except a newer edit made here that the next push will deliver.
     */
    @Transaction
    fun applySync(
        sent: MissionChanges,
        changes: MissionChanges,
        cursor: Long,
    ) {
        merge(sent.missions, changes.missions, { mission(it.id) }, ::saveMission) { it.copy(dirty = false) }
        merge(sent.tasks, changes.tasks, { task(it.id) }, ::saveTask) { it.copy(dirty = false) }
        merge(sent.timeEntries, changes.timeEntries, { timeEntry(it.id) }, ::saveTimeEntry) { it.copy(dirty = false) }
        merge(sent.reviews, changes.reviews, { review(it.weekStart) }, ::saveReview) { it.copy(dirty = false) }
        saveSyncState(MissionsSyncState(cursor = cursor))
    }

    /**
     * `invalid_sync_cursor`: the server lost state (restored from a backup). Pull everything
     * again, and push everything again so what this device knows is not lost with it.
     */
    @Transaction
    fun restartSync() {
        markAllMissionsDirty()
        markAllTasksDirty()
        markAllTimeEntriesDirty()
        markAllReviewsDirty()
        saveSyncState(MissionsSyncState(cursor = 0))
    }
}

private fun <T : SyncRecord> merge(
    sent: List<T>,
    changes: List<T>,
    local: (T) -> T?,
    save: (T) -> Unit,
    clean: (T) -> T,
) {
    for (record in sent) {
        local(record)?.takeIf { it.dirty && it.updatedAt == record.updatedAt }?.let { save(clean(it)) }
    }
    for (record in changes) {
        val editedSince = local(record)?.let { it.dirty && it.updatedAt > record.updatedAt } == true
        if (!editedSince) save(record)
    }
}
