package org.daycompass.android.missions

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import java.time.LocalDate
import java.time.ZoneId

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

    /** Archived ones included: tasks may still name them. */
    @Query("SELECT * FROM mission WHERE deleted = 0")
    fun liveMissions(): List<Mission>

    /** In their order: by position, bytewise, ties (two devices offline) by id. [day] `null` is the backlog. */
    @Query("SELECT * FROM task WHERE day IS :day AND deleted = 0 ORDER BY position, id")
    fun tasksOfDay(day: String?): List<Task>

    /** The backlog's tasks and those planned for a day in `[from, until)`, in their order. */
    @Query(
        "SELECT * FROM task WHERE deleted = 0 AND (day IS NULL OR (day >= :from AND day < :until)) " +
            "ORDER BY position, id",
    )
    fun planned(
        from: String,
        until: String,
    ): List<Task>

    /** Open tasks still planned for a day before [day], oldest day first, each day in its order. */
    @Query("SELECT * FROM task WHERE day < :day AND doneAt IS NULL AND deleted = 0 ORDER BY day, position, id")
    fun openTasksBefore(day: String): List<Task>

    /** Every live entry of the live tasks planned for [day], whenever it was tracked. */
    @Query(
        "SELECT e.* FROM time_entry e JOIN task t ON t.id = e.taskId " +
            "WHERE e.deleted = 0 AND t.deleted = 0 AND t.day = :day",
    )
    fun entriesOfDay(day: String): List<TimeEntry>

    /** Live entries of live tasks that overlap `[start, end)`, oldest first. A running one always does. */
    @Query(
        "SELECT e.id, e.taskId, e.startTs, e.endTs, t.title, t.missionId FROM time_entry e " +
            "JOIN task t ON t.id = e.taskId AND t.deleted = 0 " +
            "WHERE e.deleted = 0 AND e.startTs < :end AND (e.endTs IS NULL OR e.endTs > :start) " +
            "ORDER BY e.startTs",
    )
    fun trackedEntries(
        start: Long,
        end: Long,
    ): List<TrackedEntry>

    /** Live tasks done within `[start, end)`, in the order they were done. */
    @Query("SELECT * FROM task WHERE deleted = 0 AND doneAt >= :start AND doneAt < :end ORDER BY doneAt, id")
    fun doneBetween(
        start: Long,
        end: Long,
    ): List<Task>

    /** Mondays of the weeks with a live review, newest first. */
    @Query("SELECT weekStart FROM review WHERE deleted = 0 ORDER BY weekStart DESC")
    fun reviewedWeeks(): List<String>

    @Query("SELECT cursor FROM missions_sync WHERE id = ${MissionsSyncState.SINGLE_ROW}")
    fun cursor(): Long?

    @Upsert
    fun saveSyncState(state: MissionsSyncState)

    /** What Today and Focus show of [day], read as one so the lists, hours and timeline agree. */
    @Transaction
    fun today(day: Day) =
        TodayData(
            day = day,
            missions = liveMissions(),
            tasks = tasksOfDay(day.key),
            dayEntries = entriesOfDay(day.key),
            weekEntries = trackedEntries(day.weekStart, day.weekEnd),
            leftOver = openTasksBefore(day.key).size,
        )

    /** What Plan shows: the backlog and the week from [monday], read as one. */
    @Transaction
    fun plan(monday: LocalDate) =
        PlanData(monday, liveMissions(), planned(monday.toString(), monday.plusWeeks(1).toString()))

    /** What Log shows: the week from [monday], its days those of [zone], and the tasks time can go on, read as one. */
    @Transaction
    fun log(
        monday: LocalDate,
        zone: ZoneId,
    ) = LogData(plan(monday), trackedEntries(monday.startIn(zone), monday.plusWeeks(1).startIn(zone)), zone)

    // shortcut: sums every entry in Kotlin; move the sums into SQL if years of entries make this slow.

    /** What the Missions screen shows: every live mission and every tracked entry, read as one. */
    @Transaction
    fun manage() = ManageData(liveMissions(), trackedEntries(Long.MIN_VALUE, Long.MAX_VALUE))

    /** What the weekly review shows: the week from [monday], its days those of [zone], read as one. */
    @Transaction
    fun weekReview(
        monday: LocalDate,
        zone: ZoneId,
    ): ReviewData {
        val start = monday.startIn(zone)
        val end = monday.plusWeeks(1).startIn(zone)
        return ReviewData(
            monday = monday,
            zone = zone,
            missions = liveMissions(),
            entries = trackedEntries(start, end),
            done = doneBetween(start, end),
            review = review(monday.toString())?.takeUnless { it.deleted },
            history = reviewedWeeks(),
        )
    }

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
