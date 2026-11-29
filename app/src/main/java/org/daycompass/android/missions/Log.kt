package org.daycompass.android.missions

import java.time.LocalDate
import java.time.ZoneId

// What the Log screen shows, worked out the way the dashboard's `/missions/log` does
// (backend `routes/pages/log.rs`, `missions/service.rs`). Pure, like Today.

/** The most one entry added by hand can hold: a day. */
const val MAX_ADDED_MINUTES = 24 * 60L

/** One ISO week of tracked time and the tasks time can go on, read in one go. */
data class LogData(
    /** The backlog and the week's tasks. */
    val plan: PlanData,
    /** Live entries of live tasks overlapping the week, oldest first. */
    val entries: List<TrackedEntry>,
    /** The days are this zone's. */
    val zone: ZoneId,
)

/** A task time can go on. */
data class TaskChoice(
    val id: String,
    val title: String,
) {
    override fun toString() = "TaskChoice(id=$id)"
}

/** The tasks of the backlog (`date` `null`) or of one day, in their order. */
data class TaskGroup(
    val date: LocalDate?,
    val tasks: List<TaskChoice>,
)

/** One day, `[start, end)` in Unix seconds, and its tracked time. */
data class LogDay(
    val date: LocalDate,
    val start: Long,
    val end: Long,
    val blocks: List<Block>,
) {
    val trackedSecs: Long get() = blocks.sumOf { it.secs }
}

data class LogView(
    /** Monday to Sunday. */
    val days: List<LogDay>,
    val weekSecs: Long,
    /** The backlog, then the week's days: those with tasks. */
    val planned: List<TaskGroup>,
    /** Tasks of the week's entries that are planned for none of its days. */
    val otherWeeks: List<TaskChoice>,
)

/** The week as of [now]. Every entry counts, under a mission or not, as on the dashboard. */
fun LogData.view(now: Long): LogView {
    val byId = plan.missions.associateBy { it.id }
    val dates = (0 until DAYS_PER_WEEK).map { plan.monday.plusDays(it) }
    val days =
        dates.map { date ->
            val start = date.startIn(zone)
            val end = date.plusDays(1).startIn(zone)
            LogDay(date, start, end, blocksOf(entries, start, end, now, byId))
        }
    val byDay = plan.tasks.groupBy { it.day }
    val planned =
        (listOf(null) + dates)
            .map { date -> TaskGroup(date, byDay[date?.toString()].orEmpty().map { TaskChoice(it.id, it.title) }) }
            .filter { it.tasks.isNotEmpty() }
    val listed = plan.tasks.mapTo(HashSet()) { it.id }
    val otherWeeks =
        entries.filter { it.taskId !in listed }.distinctBy { it.taskId }.map { TaskChoice(it.taskId, it.title) }
    return LogView(days, days.sumOf { it.trackedSecs }, planned, otherWeeks)
}

/** Unix seconds of this date's first moment in [zone]. A day is 23 to 25 hours long around a clock change. */
internal fun LocalDate.startIn(zone: ZoneId) = atStartOfDay(zone).toEpochSecond()

enum class EntryError { MinutesOutOfRange, StartInFuture, EndInFuture, EndNotAfterStart }

/** Minutes typed for time added by hand, 1 to a day's worth; `null` for anything else. */
fun minutesOf(typed: String): Long? = typed.trim().toLongOrNull()?.takeIf { it in 1..MAX_ADDED_MINUTES }

/**
 * Stricter than the sync rules, which allow 300 s of skew, as on the dashboard: time entered
 * here is read off the corrected clock, [now].
 */
fun checkSpan(
    start: Long,
    end: Long,
    now: Long,
): EntryError? =
    when {
        start > now -> EntryError.StartInFuture
        end > now -> EntryError.EndInFuture
        end <= start -> EntryError.EndNotAfterStart
        else -> null
    }
