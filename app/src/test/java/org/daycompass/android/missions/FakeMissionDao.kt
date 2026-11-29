package org.daycompass.android.missions

/** In-memory stand-in for the Room DAO; the default methods (applySync, restartSync) run as they are. */
class FakeMissionDao : MissionDao {
    val missions = linkedMapOf<String, Mission>()
    val tasks = linkedMapOf<String, Task>()
    val timeEntries = linkedMapOf<String, TimeEntry>()
    val reviews = linkedMapOf<String, Review>()
    var syncCursor: Long? = null

    override fun mission(id: String) = missions[id]

    override fun task(id: String) = tasks[id]

    override fun timeEntry(id: String) = timeEntries[id]

    override fun review(weekStart: String) = reviews[weekStart]

    override fun saveMission(mission: Mission) = missions.set(mission.id, mission)

    override fun saveTask(task: Task) = tasks.set(task.id, task)

    override fun saveTimeEntry(entry: TimeEntry) = timeEntries.set(entry.id, entry)

    override fun saveReview(review: Review) = reviews.set(review.weekStart, review)

    override fun dirtyMissions(limit: Int) = missions.values.filter { it.dirty }.take(limit)

    override fun dirtyTasks(limit: Int) = tasks.values.filter { it.dirty }.take(limit)

    override fun dirtyTimeEntries(limit: Int) = timeEntries.values.filter { it.dirty }.take(limit)

    override fun dirtyReviews(limit: Int) = reviews.values.filter { it.dirty }.take(limit)

    override fun markAllMissionsDirty() = missions.replaceAll { _, record -> record.copy(dirty = true) }

    override fun markAllTasksDirty() = tasks.replaceAll { _, record -> record.copy(dirty = true) }

    override fun markAllTimeEntriesDirty() = timeEntries.replaceAll { _, record -> record.copy(dirty = true) }

    override fun markAllReviewsDirty() = reviews.replaceAll { _, record -> record.copy(dirty = true) }

    override fun runningTimeEntries() = timeEntries.values.filter { it.endTs == null && !it.deleted }

    override fun liveMissions() = missions.values.filterNot { it.deleted }

    private val order = compareBy<Task>({ it.day }, { it.position }, { it.id })

    override fun tasksOfDay(day: String?) = tasks.values.filter { it.day == day && !it.deleted }.sortedWith(order)

    override fun planned(
        from: String,
        until: String,
    ) = tasks.values
        .filter { !it.deleted && (it.day == null || (it.day >= from && it.day < until)) }
        .sortedWith(compareBy({ it.position }, { it.id }))

    override fun openTasksBefore(day: String) =
        tasks.values
            .filter { it.day != null && it.day < day && it.doneAt == null && !it.deleted }
            .sortedWith(order)

    override fun entriesOfDay(day: String) =
        timeEntries.values.filter { !it.deleted && tasks[it.taskId]?.let { t -> !t.deleted && t.day == day } == true }

    override fun trackedEntries(
        start: Long,
        end: Long,
    ) = timeEntries.values
        .filter { !it.deleted && it.startTs < end && (it.endTs == null || it.endTs > start) }
        .mapNotNull { e ->
            val task = tasks[e.taskId]?.takeUnless { it.deleted }
            task?.let { TrackedEntry(e.id, e.taskId, e.startTs, e.endTs, it.title, it.missionId) }
        }.sortedBy { it.startTs }

    override fun doneBetween(
        start: Long,
        end: Long,
    ) = tasks.values
        .filter { !it.deleted && it.doneAt != null && it.doneAt >= start && it.doneAt < end }
        .sortedWith(compareBy({ it.doneAt }, { it.id }))

    override fun reviewedWeeks() =
        reviews.values
            .filterNot { it.deleted }
            .map { it.weekStart }
            .sortedDescending()

    override fun cursor() = syncCursor

    override fun saveSyncState(state: MissionsSyncState) {
        syncCursor = state.cursor
    }
}
