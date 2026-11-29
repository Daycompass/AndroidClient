package org.daycompass.android.missions

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// What the Today and Focus screens show, worked out the way the dashboard's `/missions/today`
// and `/missions/focus` do (backend `routes/pages/today.rs`, `focus.rs`, `missions/service.rs`).
// Pure: the screens recompute it every second from the last [TodayData] read.

/** A time entry with what Today shows of its task. */
data class TrackedEntry(
    val id: String,
    val taskId: String,
    val startTs: Long,
    /** `null` while the timer runs. */
    val endTs: Long?,
    val title: String,
    val missionId: String?,
) {
    override fun toString() = "TrackedEntry(id=$id, taskId=$taskId, startTs=$startTs, endTs=$endTs)"
}

/** A calendar day of the phone's time zone, and its ISO week (Monday to Sunday). Unix seconds, `[start, end)`. */
data class Day(
    val date: LocalDate,
    val start: Long,
    val end: Long,
    val weekStart: Long,
    val weekEnd: Long,
) {
    /** `YYYY-MM-DD`, the value of a task's `day`. */
    val key: String get() = date.toString()

    val tomorrow: String get() = date.plusDays(1).toString()

    companion object {
        fun of(
            now: Long,
            zone: ZoneId,
        ): Day {
            val date = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
            val monday = mondayOf(date)

            // A day is 23 to 25 hours long around a clock change, so each bound is its own midnight.
            fun startOf(day: LocalDate) = day.atStartOfDay(zone).toEpochSecond()
            return Day(date, startOf(date), startOf(date.plusDays(1)), startOf(monday), startOf(monday.plusWeeks(1)))
        }
    }
}

/** The Monday of [date]'s ISO week. */
fun mondayOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** Non-archived missions, by title: a filter and a new task offer these. */
internal fun List<Mission>.active() = filterNot { it.archived }.sortedBy { it.title.lowercase() }

/** Everything Today and Focus need, read in one go. */
data class TodayData(
    val day: Day,
    /** Live missions, archived ones included. */
    val missions: List<Mission>,
    /** Today's tasks, in their order. */
    val tasks: List<Task>,
    /** All entries of today's tasks. */
    val dayEntries: List<TimeEntry>,
    /** Entries overlapping this week. */
    val weekEntries: List<TrackedEntry>,
    /** Open tasks still planned for an earlier day. */
    val leftOver: Int,
)

/** Where a move puts a task: between two others, `null` for an end. */
data class Move(
    val after: String?,
    val before: String?,
)

data class TaskCard(
    val task: Task,
    /** `null`: no mission, or its mission is gone ("Other"). */
    val mission: Mission?,
    /** All time tracked on it, up to now. Plan does not count it. */
    val trackedSecs: Long = 0,
    /** Its running timer. */
    val running: TimeEntry? = null,
    val up: Move? = null,
    val down: Move? = null,
)

/** One stretch of tracked time on the day's timeline, clipped to the day. */
data class Block(
    val entry: TrackedEntry,
    val from: Long,
    val until: Long,
    val colour: Int?,
) {
    val secs: Long get() = (until - from).coerceAtLeast(0)
}

data class TodayView(
    /** Non-archived missions, by title: the filter and the quick entry offer these. */
    val active: List<Mission>,
    /** The filter in effect, `null` for all. */
    val filter: String?,
    /** Tasks under a mission, then "Other". */
    val open: List<TaskCard>,
    val done: List<TaskCard>,
    val otherOpen: List<TaskCard>,
    val otherDone: List<TaskCard>,
    val todaySecs: Long,
    val weekSecs: Long,
    val weekGoalSecs: Long,
    val blocks: List<Block>,
    val trackedTodaySecs: Long,
    val leftOver: Int,
) {
    val empty get() = open.isEmpty() && done.isEmpty() && otherOpen.isEmpty() && otherDone.isEmpty()
}

/**
 * Today as of [now]. A [filter] (a mission id) only narrows the task lists; the hours and the
 * timeline always count everything. One that names no active mission counts as none.
 */
fun TodayData.view(
    now: Long,
    filter: String? = null,
): TodayView {
    val active = missions.active()
    val shownFilter = filter?.takeIf { id -> active.any { it.id == id } }
    val byId = missions.associateBy { it.id }
    val running = dayEntries.filter { it.endTs == null }.associateBy { it.taskId }
    val tracked = dayEntries.groupBy { it.taskId }.mapValues { (_, list) -> list.sumOf { lengthOf(it, now) } }
    val cards =
        tasks
            .filter { shownFilter == null || it.missionId == shownFilter }
            .map { TaskCard(it, it.missionId?.let(byId::get), tracked[it.id] ?: 0, running[it.id]) }
    val (under, other) = cards.partition { it.mission != null }
    val (open, done) = under.partition { it.task.doneAt == null }
    val (otherOpen, otherDone) = other.partition { it.task.doneAt == null }
    // Entries of tasks under no mission, or under a deleted one, count for no mission.
    val missionEntries = weekEntries.filter { it.missionId in byId }
    val blocks = blocksOf(weekEntries, day.start, day.end, now, byId)
    return TodayView(
        active = active,
        filter = shownFilter,
        open = withMoves(open),
        done = done,
        otherOpen = withMoves(otherOpen),
        otherDone = otherDone,
        todaySecs = missionEntries.sumOf { within(it, day.start, day.end, now) },
        weekSecs = missionEntries.sumOf { within(it, day.weekStart, day.weekEnd, now) },
        weekGoalSecs = active.sumOf { it.weeklyGoalSecs },
        blocks = blocks,
        trackedTodaySecs = blocks.sumOf { it.secs },
        leftOver = leftOver,
    )
}

/** The stretches of [entries] within `[start, end)`, a running one up to [now]. */
internal fun blocksOf(
    entries: List<TrackedEntry>,
    start: Long,
    end: Long,
    now: Long,
    missions: Map<String, Mission>,
) = entries
    .filter { it.startTs < end && (it.endTs ?: now) > start }
    .map { Block(it, maxOf(it.startTs, start), minOf(it.endTs ?: now, end), missions[it.missionId]?.colour) }

/** Gives each card the moves one place up and one place down, within its own list. */
internal fun withMoves(cards: List<TaskCard>): List<TaskCard> {
    val ids = cards.map { it.task.id }
    return cards.mapIndexed { i, card ->
        card.copy(
            up = if (i > 0) Move(after = ids.getOrNull(i - 2), before = ids[i - 1]) else null,
            down = if (i + 1 < ids.size) Move(after = ids[i + 1], before = ids.getOrNull(i + 2)) else null,
        )
    }
}

private fun lengthOf(
    entry: TimeEntry,
    now: Long,
) = ((entry.endTs ?: now) - entry.startTs).coerceAtLeast(0)

/** The part of [entry] within `[start, end)`, a running one up to [now]. */
internal fun within(
    entry: TrackedEntry,
    start: Long,
    end: Long,
    now: Long,
) = (minOf(entry.endTs ?: now, end) - maxOf(entry.startTs, start)).coerceAtLeast(0)

data class FocusView(
    /** The open task with the running timer, else the first open one in Today's order. */
    val current: TaskCard?,
    /** Today's other open tasks. */
    val more: Int,
    /** Whether anything at all is planned for today. */
    val planned: Boolean,
    val todaySecs: Long,
)

/** Focus out of an unfiltered [TodayView]. */
fun TodayView.focus(): FocusView {
    val open = open + otherOpen
    val current = open.firstOrNull { it.running != null } ?: open.firstOrNull()
    return FocusView(current, (open.size - 1).coerceAtLeast(0), !empty, todaySecs)
}

internal const val SECONDS_PER_MINUTE = 60L
private const val MINUTES_PER_HOUR = 60L
private const val SECONDS_PER_HOUR = SECONDS_PER_MINUTE * MINUTES_PER_HOUR

/** `2h 14m`: a tracked duration, rounded down to the minute. */
fun formatDuration(secs: Long): String {
    val minutes = secs.coerceAtLeast(0) / SECONDS_PER_MINUTE
    val hours = minutes / MINUTES_PER_HOUR
    return if (hours > 0) "${hours}h ${minutes % MINUTES_PER_HOUR}m" else "${minutes}m"
}

/** `2:05:09`: a running timer. */
fun formatClock(secs: Long): String {
    val s = secs.coerceAtLeast(0)
    return String.format(
        Locale.ROOT,
        "%d:%02d:%02d",
        s / SECONDS_PER_HOUR,
        s / SECONDS_PER_MINUTE % MINUTES_PER_HOUR,
        s % SECONDS_PER_MINUTE,
    )
}
