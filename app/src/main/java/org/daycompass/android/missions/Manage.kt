package org.daycompass.android.missions

import org.daycompass.android.usage.sanitizeText
import java.io.Serializable
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

// What the Missions screen shows and takes, worked out the way the dashboard's `/missions/manage`
// does (backend `routes/pages/missions.rs`, `missions/validate.rs`). Pure, like Today.

/** Palette slots 0 to 7. */
private const val COLOURS = 8

/** Above this many active missions the screen suggests archiving some. A hint only, as on the dashboard. */
const val ACTIVE_HINT_ABOVE = 3

// The server's limits, in code points.
private const val MAX_MISSION_TITLE_LENGTH = 100
private const val MAX_MISSION_TEXT_LENGTH = 2000

/** One week. */
private const val MAX_WEEKLY_GOAL_SECS = 7 * 24 * 3600L
private const val SECONDS_PER_HOUR = 3600.0

/** Every live mission and every tracked entry, read in one go. */
data class ManageData(
    val missions: List<Mission>,
    val entries: List<TrackedEntry>,
)

data class MissionRow(
    val mission: Mission,
    val weekSecs: Long,
    val totalSecs: Long,
)

data class ManageView(
    /** Active missions first, then archived ones, each by title. */
    val rows: List<MissionRow>,
    val active: Int,
    /** The first colour no active mission uses, so a new mission needs only a title. */
    val freeColour: Int,
)

/** As of [now], weeks those of [zone]. Time on a task counts for its mission, a running timer's up to [now]. */
fun ManageData.view(
    now: Long,
    zone: ZoneId,
): ManageView {
    val day = Day.of(now, zone)
    val byMission = entries.groupBy { it.missionId }
    val rows =
        missions.sortedWith(compareBy({ it.archived }, { it.title.lowercase() })).map { mission ->
            val own = byMission[mission.id].orEmpty()
            MissionRow(
                mission = mission,
                weekSecs = own.sumOf { within(it, day.weekStart, day.weekEnd, now) },
                totalSecs = own.sumOf { within(it, Long.MIN_VALUE, Long.MAX_VALUE, now) },
            )
        }
    val active = missions.filterNot { it.archived }
    val free = (0 until COLOURS).firstOrNull { slot -> active.none { it.colour == slot } } ?: 0
    return ManageView(rows, active.size, free)
}

enum class MissionError { TitleBlank, GoalInvalid, PeriodInverted }

/** The create and edit form, as typed. */
data class MissionInput(
    val colour: Int,
    val title: String = "",
    val goalHours: String = "",
    val description: String = "",
    val why: String = "",
    val startsOn: LocalDate? = null,
    val endsOn: LocalDate? = null,
) : Serializable {
    val errors: Set<MissionError>
        get() =
            buildSet {
                if (cleanTitle == null) add(MissionError.TitleBlank)
                if (goalSecsOf(goalHours) == null) add(MissionError.GoalInvalid)
                if (startsOn != null && endsOn != null && endsOn < startsOn) add(MissionError.PeriodInverted)
            }

    /** Whether anything under "More details" is set. */
    val hasDetails: Boolean
        get() =
            goalHours.isNotBlank() || description.isNotBlank() || why.isNotBlank() || startsOn != null || endsOn != null

    private val cleanTitle get() = sanitizeText(title, MAX_MISSION_TITLE_LENGTH)

    /** The mission [id] with these fields, cleaned as the server takes them. Only once [errors] is empty. */
    fun toMission(id: String) =
        Mission(
            id = id,
            title = checkNotNull(cleanTitle),
            colour = colour,
            weeklyGoalSecs = checkNotNull(goalSecsOf(goalHours)),
            description = sanitizeText(description, MAX_MISSION_TEXT_LENGTH, keepNewlines = true),
            why = sanitizeText(why, MAX_MISSION_TEXT_LENGTH, keepNewlines = true),
            startsOn = startsOn?.toString(),
            endsOn = endsOn?.toString(),
            updatedAt = 0,
        )

    // Leaves out what was typed, like the records' own `toString`.
    override fun toString() = "MissionInput(colour=$colour, startsOn=$startsOn, endsOn=$endsOn)"

    private companion object {
        // Kept across a configuration change by `rememberSaveable`.
        private const val serialVersionUID = 1L
    }
}

/** The edit form's starting values. The server sends dates only in `YYYY-MM-DD`. */
fun Mission.input() =
    MissionInput(
        colour = colour,
        title = title,
        goalHours = goalHours(weeklyGoalSecs),
        description = description.orEmpty(),
        why = why.orEmpty(),
        startsOn = startsOn?.let(LocalDate::parse),
        endsOn = endsOn?.let(LocalDate::parse),
    )

/** A weekly goal typed in hours, in seconds; empty is no goal. `null` for anything but 0 to 168 hours. */
fun goalSecsOf(typed: String): Long? =
    typed
        .trim()
        // Keyboards of many languages type a decimal comma.
        .replace(',', '.')
        .ifEmpty { "0" }
        .toDoubleOrNull()
        ?.takeIf { it.isFinite() && it >= 0 }
        ?.let { (it * SECONDS_PER_HOUR).roundToLong() }
        ?.takeIf { it <= MAX_WEEKLY_GOAL_SECS }

/** `7.5` for a goal of 7 h 30 min, `10` for 10 h, empty for no goal: the goal as it is typed. */
fun goalHours(secs: Long): String =
    if (secs == 0L) "" else (secs / SECONDS_PER_HOUR).toBigDecimal().stripTrailingZeros().toPlainString()
