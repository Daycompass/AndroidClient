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

    override fun cursor() = syncCursor

    override fun saveSyncState(state: MissionsSyncState) {
        syncCursor = state.cursor
    }
}
