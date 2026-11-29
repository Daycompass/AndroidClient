package org.daycompass.android.missions

import android.content.Context
import org.daycompass.android.buffer.BufferDatabase
import org.daycompass.android.sync.Sync

/**
 * Local edits of the missions copy. Every write stamps `updated_at`, marks the record dirty
 * and asks for a sync soon; nothing here talks to the network. Blocks; call it off the main
 * thread.
 */
@Suppress("TooManyFunctions")
class MissionStore(
    private val dao: MissionDao,
    /** Unix seconds of the device clock, corrected by the server's (`GET /api/v1/device/me`). */
    val clock: () -> Long,
    private val onChange: () -> Unit,
) {
    fun save(mission: Mission) = write { saveMission(mission) }

    fun save(task: Task) = write { saveTask(task) }

    fun save(entry: TimeEntry) = write { saveEntry(entry) }

    /**
     * Writes the three answers of the review of the week from [weekStart] (`null` clears one).
     * The first write takes today's goals as the week's; later ones keep them.
     */
    fun saveAnswers(
        weekStart: String,
        wentWell: String?,
        wentBadly: String?,
        changeNext: String?,
    ) = write {
        saveReview(reviewToWrite(weekStart).copy(wentWell = wentWell, wentBadly = wentBadly, changeNext = changeNext))
    }

    /**
     * Sets the weekly goals of live missions, [goals] by mission id, from the review of
     * [weekStart]. That review is written first if there is none, so it keeps the goals the
     * week had, not these.
     */
    fun setGoals(
        weekStart: String,
        goals: Map<String, Long>,
    ) = write {
        val stored = dao.review(weekStart)
        if (stored == null || stored.deleted) saveReview(reviewToWrite(weekStart))
        for ((id, secs) in goals) {
            dao.mission(id)?.takeIf { !it.deleted && it.weeklyGoalSecs != secs }?.let {
                saveMission(it.copy(weeklyGoalSecs = secs))
            }
        }
    }

    /** Adds [mission], or puts its fields on the live mission with its id. Whether that one is archived stays. */
    fun editMission(mission: Mission) =
        write {
            val stored = dao.mission(mission.id)
            if (stored?.deleted != true) saveMission(mission.copy(archived = stored?.archived == true))
        }

    fun setArchived(
        missionId: String,
        archived: Boolean,
    ) = write { dao.mission(missionId)?.takeUnless { it.deleted }?.let { saveMission(it.copy(archived = archived)) } }

    /** Adds time tracked without a timer, `[start, end)`, to a live task. */
    fun addEntry(
        taskId: String,
        start: Long,
        end: Long,
    ) = write {
        if (liveTask(taskId) != null) {
            saveEntry(TimeEntry(id = newRecordId(), taskId = taskId, startTs = start, endTs = end, updatedAt = 0))
        }
    }

    /** Corrects a stopped entry: its task, start and end. As on the dashboard, a running one is stopped first. */
    fun correctEntry(
        entryId: String,
        taskId: String,
        start: Long,
        end: Long,
    ) = write {
        val entry = stoppedEntry(entryId) ?: return@write
        if (liveTask(taskId) != null) saveEntry(entry.copy(taskId = taskId, startTs = start, endTs = end))
    }

    /** Sends a tombstone for a stopped entry. As on the dashboard, only entries are deleted, and nothing with them. */
    fun deleteEntry(entryId: String) = write { stoppedEntry(entryId)?.let { saveEntry(it.copy(deleted = true)) } }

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

    // shortcut: an edit that finds no key between its neighbours (`keyBetween` returns null:
    // two devices picked the same key offline, or 64 characters ran out) does nothing, where the
    // dashboard says "no room". Tell the person if that ever happens in practice.

    /** Adds a task to [day] (`null`: the backlog), after all of its tasks. [missionId] `null` is "Other". */
    fun addTask(
        day: String?,
        title: String,
        missionId: String?,
    ) = write {
        val position = keyBetween(dao.tasksOfDay(day).lastOrNull()?.position, null) ?: return@write
        saveTask(
            Task(
                id = newRecordId(),
                missionId = missionId,
                title = title,
                day = day,
                position = position,
                updatedAt = 0,
            ),
        )
    }

    /** Marks a task done, stopping its timer if it runs, or open again. */
    fun setDone(
        taskId: String,
        done: Boolean,
    ) = write {
        val task = liveTask(taskId) ?: return@write
        val now = clock()
        saveTask(task.copy(doneAt = if (done) task.doneAt ?: now else null))
        val running = if (done) dao.runningTimeEntries().filter { it.taskId == taskId } else emptyList()
        running.forEach { saveEntry(it.copy(endTs = endAt(now, it))) }
    }

    /** Puts a task between two others of its day (`null`: at that end). */
    fun moveTask(
        taskId: String,
        move: Move,
    ) = write {
        val task = liveTask(taskId) ?: return@write
        val after = move.after?.let { liveTask(it) ?: return@write }
        val before = move.before?.let { liveTask(it) ?: return@write }
        val position = keyBetween(after?.position, before?.position) ?: return@write
        saveTask(task.copy(position = position))
    }

    /** Plans a task for [day] (`null`: the backlog), after all of that day's other tasks. */
    fun moveToEndOf(
        taskId: String,
        day: String?,
    ) = write {
        val task = liveTask(taskId) ?: return@write
        val last = dao.tasksOfDay(day).lastOrNull { it.id != taskId }
        val position = keyBetween(last?.position, null) ?: return@write
        saveTask(task.copy(day = day, position = position))
    }

    /** Moves the open tasks of every day before [day] to its end, oldest day first, in their order. */
    fun carryOver(day: String) =
        write {
            var last = dao.tasksOfDay(day).lastOrNull()?.position
            for (task in dao.openTasksBefore(day)) {
                val position = keyBetween(last, null) ?: return@write
                last = position
                saveTask(task.copy(day = day, position = position))
            }
        }

    /** Sets a task's notes; `null` clears them. */
    fun setNotes(
        taskId: String,
        notes: String?,
    ) = write { liveTask(taskId)?.let { saveTask(it.copy(notes = notes)) } }

    private fun liveTask(id: String) = dao.task(id)?.takeUnless { it.deleted }

    private fun stoppedEntry(id: String) = dao.timeEntry(id)?.takeIf { it.endTs != null && !it.deleted }

    private fun saveMission(mission: Mission) =
        dao.saveMission(mission.copy(updatedAt = stamp(dao.mission(mission.id)), dirty = true))

    private fun saveTask(task: Task) = dao.saveTask(task.copy(updatedAt = stamp(dao.task(task.id)), dirty = true))

    private fun saveEntry(entry: TimeEntry) =
        dao.saveTimeEntry(entry.copy(updatedAt = stamp(dao.timeEntry(entry.id)), dirty = true))

    private fun saveReview(review: Review) =
        dao.saveReview(review.copy(updatedAt = stamp(dao.review(review.weekStart)), dirty = true))

    /** The live review of [weekStart], or a new one that takes today's goals. A tombstone's stamp still counts. */
    private fun reviewToWrite(weekStart: String) =
        dao.review(weekStart)?.takeUnless { it.deleted }
            ?: Review(weekStart = weekStart, goals = goalsOf(dao.liveMissions()), updatedAt = 0)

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
