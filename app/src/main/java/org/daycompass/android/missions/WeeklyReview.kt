package org.daycompass.android.missions

import org.daycompass.android.usage.sanitizeText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// What the weekly review shows, worked out the way the dashboard's `/missions/review` does
// (backend `routes/pages/review.rs`, `missions/service.rs`). Pure, like Today. Screen time
// (the dashboard's "Distraction") stays on the dashboard: a device never gets it.

/** The server's limit for each of the three answers, in code points. */
private const val MAX_ANSWER_LENGTH = 2000

/** The most goals one review's snapshot may list. */
private const val MAX_REVIEW_GOALS = 100
private const val PERCENT = 100

/** One ISO week to look back on, read in one go. */
data class ReviewData(
    val monday: LocalDate,
    /** The days are this zone's. */
    val zone: ZoneId,
    /** Live missions, archived ones included. */
    val missions: List<Mission>,
    /** Live entries of live tasks overlapping the week. */
    val entries: List<TrackedEntry>,
    /** Live tasks done within the week, in the order they were done. */
    val done: List<Task>,
    /** The week's live review, if it has one. */
    val review: Review?,
    /** Mondays of the weeks with a live review, newest first. */
    val history: List<String>,
)

/** One mission's week: tracked time against its goal. */
data class GoalRow(
    val mission: Mission,
    val actualSecs: Long,
    /** 0: no goal. */
    val goalSecs: Long,
)

data class DoneRow(
    val task: Task,
    val mission: Mission?,
    val date: LocalDate,
)

data class ReviewView(
    val monday: LocalDate,
    /** Mission hours of each day, Monday to Sunday. */
    val days: List<Pair<LocalDate, Long>>,
    val missionSecs: Long,
    /** All tracked time, on tasks with a mission or without. */
    val trackedSecs: Long,
    /** Mission hours as a share of all tracked time, in percent; `null` if nothing was tracked. */
    val share: Long?,
    /** Missions with a goal or tracked time this week, by title. */
    val goals: List<GoalRow>,
    /** Whether the goals are the review's snapshot, or today's. */
    val snapshot: Boolean,
    val done: List<DoneRow>,
    /** Active missions, by title: the goals next week starts with. */
    val active: List<Mission>,
)

/** The week as of [now]; a running timer counts up to [now]. */
fun ReviewData.view(now: Long): ReviewView {
    val byId = missions.associateBy { it.id }
    // As on Today: entries of tasks under no mission, or under a deleted one, count for no mission.
    val onMissions = entries.filter { it.missionId in byId }
    val start = monday.startIn(zone)
    val end = monday.plusWeeks(1).startIn(zone)
    val days =
        (0 until DAYS_PER_WEEK).map { monday.plusDays(it) }.map { date ->
            date to onMissions.sumOf { within(it, date.startIn(zone), date.plusDays(1).startIn(zone), now) }
        }
    val missionSecs = onMissions.sumOf { within(it, start, end, now) }
    val trackedSecs = entries.sumOf { within(it, start, end, now) }
    val goalOf = (review?.goals ?: goalsOf(missions)).associate { it.missionId to it.weeklyGoalSecs }
    val byMission = onMissions.groupBy { it.missionId }
    val rows =
        missions
            .sortedBy { it.title.lowercase() }
            .map { mission ->
                val actual = byMission[mission.id].orEmpty().sumOf { within(it, start, end, now) }
                GoalRow(mission, actual, goalOf[mission.id] ?: 0)
            }.filter { it.actualSecs > 0 || it.goalSecs > 0 }
    return ReviewView(
        monday = monday,
        days = days,
        missionSecs = missionSecs,
        trackedSecs = trackedSecs,
        share = if (trackedSecs > 0) missionSecs * PERCENT / trackedSecs else null,
        goals = rows,
        snapshot = review != null,
        done =
            done.mapNotNull { task ->
                task.doneAt?.let { at ->
                    DoneRow(task, task.missionId?.let(byId::get), Instant.ofEpochSecond(at).atZone(zone).toLocalDate())
                }
            },
        active = missions.active(),
    )
}

/** Today's goals, as a review keeps them: the active missions that have one. A mission left out had no goal. */
internal fun goalsOf(missions: List<Mission>) =
    missions
        .active()
        .filter { it.weeklyGoalSecs > 0 }
        .take(MAX_REVIEW_GOALS)
        .map { ReviewGoal(it.id, it.weeklyGoalSecs) }

/** One of the three answers, as typed, cleaned as the server takes it; `null` when blank. */
fun answerOf(typed: String) = sanitizeText(typed, MAX_ANSWER_LENGTH, keepNewlines = true)

/** `16 November 2026`, the Monday a review is named after. */
fun reviewDate(monday: LocalDate): String = REVIEW_DATE.format(monday)

/**
 * The week in Markdown, as the dashboard's download, for sharing outside Daycompass. The
 * answers go in as typed: it is the person's own text.
 */
fun ReviewView.markdown(
    wentWell: String,
    wentBadly: String,
    changeNext: String,
): String =
    buildString {
        append("# Week of ${reviewDate(monday)}\n\n")
        val share = share?.let { ", $it% of ${formatDuration(trackedSecs)} tracked" }.orEmpty()
        append("Mission Hours: ${formatDuration(missionSecs)}$share\n\n")
        append("## Mission Hours per day\n\n")
        days.forEach { (date, secs) -> append("- ${MENU_DAY.format(date)}: ${formatDuration(secs)}\n") }
        if (goals.isNotEmpty()) {
            append("\n## Missions\n\n")
            goals.forEach { row ->
                val goal = if (row.goalSecs > 0) " of ${formatDuration(row.goalSecs)}" else ""
                append("- ${row.mission.title}: ${formatDuration(row.actualSecs)}$goal\n")
            }
        }
        if (done.isNotEmpty()) {
            append("\n## Done\n\n")
            done.forEach { row ->
                val mission = row.mission?.let { " (${it.title})" }.orEmpty()
                append("- ${row.task.title}$mission, ${DONE_DAY.format(row.date)}\n")
            }
        }
        listOf(
            "What went well" to wentWell,
            "What went badly, and why" to wentBadly,
            "What changes next week" to changeNext,
        ).forEach { (title, text) -> if (text.isNotBlank()) append("\n## $title\n\n${text.trim()}\n") }
    }

// In English like every text of the app.
private val REVIEW_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
internal val DONE_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
