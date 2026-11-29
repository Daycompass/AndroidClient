package org.daycompass.android.missions

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

// What the Plan screen shows, worked out the way the dashboard's `/missions/plan` does
// (backend `routes/pages/plan.rs`). Pure, like Today.

internal const val DAYS_PER_WEEK = 7L

/** The backlog and one ISO week, read in one go. */
data class PlanData(
    val monday: LocalDate,
    /** Live missions, archived ones included. */
    val missions: List<Mission>,
    /** The backlog's tasks and the week's, in their order. */
    val tasks: List<Task>,
)

/** The backlog (`date` `null`) or one day. */
data class PlanColumn(
    val date: LocalDate?,
    /** In their order, each with its moves up and down. */
    val open: List<TaskCard>,
    /** Empty while done tasks are hidden. */
    val done: List<TaskCard>,
) {
    /** The value of a task's `day` here. */
    val day: String? get() = date?.toString()
}

data class PlanView(
    /** As on Today. */
    val active: List<Mission>,
    val filter: String?,
    /** The backlog, then Monday to Sunday. */
    val columns: List<PlanColumn>,
)

/** A [filter] (a mission id) and [hideDone] only narrow what is shown, as on Today. */
fun PlanData.view(
    filter: String? = null,
    hideDone: Boolean = false,
): PlanView {
    val active = missions.active()
    val shownFilter = filter?.takeIf { id -> active.any { it.id == id } }
    val byId = missions.associateBy { it.id }
    val byDay =
        tasks
            .filter { shownFilter == null || it.missionId == shownFilter }
            .filterNot { hideDone && it.doneAt != null }
            .groupBy { it.day }
    val dates = listOf(null) + (0 until DAYS_PER_WEEK).map { monday.plusDays(it) }
    val columns =
        dates.map { date ->
            val (open, done) =
                byDay[date?.toString()]
                    .orEmpty()
                    .map { TaskCard(it, it.missionId?.let(byId::get)) }
                    .partition { it.task.doneAt == null }
            PlanColumn(date, withMoves(open), done)
        }
    return PlanView(active, shownFilter, columns)
}

/** `November 2026`, `November - December 2026`, `December 2026 - January 2027`. */
fun weekHeading(monday: LocalDate): String {
    val sunday = monday.plusDays(DAYS_PER_WEEK - 1)
    return when {
        YearMonth.from(monday) == YearMonth.from(sunday) -> MONTH_YEAR.format(monday)
        monday.year == sunday.year -> "${MONTH.format(monday)} - ${MONTH_YEAR.format(sunday)}"
        else -> "${MONTH_YEAR.format(monday)} - ${MONTH_YEAR.format(sunday)}"
    }
}

// In English like every text of the app.
private val MONTH = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)
private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
