package org.daycompass.android.missions

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

// The local copy of the account's missions, in the exact shapes of the backend's
// `POST /api/v1/missions/sync` (docs/wire-format.md). Each class is both the Room row and
// the wire record. Titles, notes and answers are private: `toString` leaves them out so
// they can never end up in a log.

/** What every synced record has besides its own fields. */
interface SyncRecord {
    /** The device clock, corrected by the server's, at the last edit. Unix seconds. */
    val updatedAt: Long

    /** Edited here and not yet answered by the server. Never sent. */
    val dirty: Boolean
}

/** 32 lowercase hex characters, as the wire format asks for. */
fun newRecordId(): String = UUID.randomUUID().toString().replace("-", "")

@Serializable
@Entity(tableName = "mission")
data class Mission(
    @PrimaryKey val id: String,
    val title: String,
    /** Palette slot 0-7. */
    val colour: Int,
    /** 0 means no goal. */
    @SerialName("weekly_goal_secs") val weeklyGoalSecs: Long,
    val description: String? = null,
    val why: String? = null,
    /** `YYYY-MM-DD`. */
    @SerialName("starts_on") val startsOn: String? = null,
    @SerialName("ends_on") val endsOn: String? = null,
    val archived: Boolean = false,
    val deleted: Boolean = false,
    @SerialName("updated_at") override val updatedAt: Long,
    @Transient override val dirty: Boolean = false,
) : SyncRecord {
    override fun toString() = "Mission(id=$id, deleted=$deleted, updatedAt=$updatedAt, dirty=$dirty)"
}

@Serializable
@Entity(tableName = "task")
data class Task(
    @PrimaryKey val id: String,
    /** `null`: no mission ("Other"). */
    @SerialName("mission_id") val missionId: String? = null,
    val title: String,
    val notes: String? = null,
    /** `YYYY-MM-DD`; `null` is the backlog. */
    val day: String? = null,
    /** A fractional index key, see [keyBetween]. */
    val position: String,
    @SerialName("done_at") val doneAt: Long? = null,
    val deleted: Boolean = false,
    @SerialName("updated_at") override val updatedAt: Long,
    @Transient override val dirty: Boolean = false,
) : SyncRecord {
    override fun toString() = "Task(id=$id, deleted=$deleted, updatedAt=$updatedAt, dirty=$dirty)"
}

@Serializable
@Entity(tableName = "time_entry")
data class TimeEntry(
    @PrimaryKey val id: String,
    @SerialName("task_id") val taskId: String,
    @SerialName("start_ts") val startTs: Long,
    /** `null` while the timer runs. */
    @SerialName("end_ts") val endTs: Long? = null,
    val deleted: Boolean = false,
    @SerialName("updated_at") override val updatedAt: Long,
    @Transient override val dirty: Boolean = false,
) : SyncRecord

@Serializable
data class ReviewGoal(
    @SerialName("mission_id") val missionId: String,
    @SerialName("weekly_goal_secs") val weeklyGoalSecs: Long,
)

/** One week has one review, so its key is the week's Monday, not an id. */
@Serializable
@Entity(tableName = "review")
data class Review(
    @PrimaryKey @SerialName("week_start") val weekStart: String,
    @SerialName("went_well") val wentWell: String? = null,
    @SerialName("went_badly") val wentBadly: String? = null,
    @SerialName("change_next") val changeNext: String? = null,
    /** The goals the week is measured against: taken on the first write, kept after. */
    val goals: List<ReviewGoal> = emptyList(),
    val deleted: Boolean = false,
    @SerialName("updated_at") override val updatedAt: Long,
    @Transient override val dirty: Boolean = false,
) : SyncRecord {
    override fun toString() = "Review(weekStart=$weekStart, deleted=$deleted, updatedAt=$updatedAt, dirty=$dirty)"
}

/** Where the pull stands: the `cursor` of the last applied response. */
@Entity(tableName = "missions_sync")
data class MissionsSyncState(
    @PrimaryKey val id: Int = SINGLE_ROW,
    val cursor: Long,
) {
    companion object {
        const val SINGLE_ROW = 0
    }
}

/** Records of all four kinds, pushed or pulled. */
@Serializable
data class MissionChanges(
    val missions: List<Mission> = emptyList(),
    val tasks: List<Task> = emptyList(),
    @SerialName("time_entries") val timeEntries: List<TimeEntry> = emptyList(),
    val reviews: List<Review> = emptyList(),
) {
    val size get() = missions.size + tasks.size + timeEntries.size + reviews.size
}

class ReviewGoalsConverter {
    // Typed explicitly: KSP cannot see the serialization plugin's generated serializer().
    private val serializer: KSerializer<List<ReviewGoal>> = ListSerializer(ReviewGoal.serializer())

    @TypeConverter
    fun fromGoals(goals: List<ReviewGoal>): String = Json.encodeToString(serializer, goals)

    @TypeConverter
    fun toGoals(json: String): List<ReviewGoal> = Json.decodeFromString(serializer, json)
}
