package org.daycompass.android.missions

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.daycompass.android.buffer.BufferDatabase
import org.daycompass.android.usage.sanitizeText
import java.time.LocalDate
import java.time.ZoneId

internal const val MINUTE_MILLIS = 60_000L

/** Plan: one week of the local missions copy next to the backlog, read again whenever it changes. */
class PlanViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val db = BufferDatabase.get(application)
    private val store = MissionStore.get(application)

    // As on Today: one write at a time, in order, not cancelled with the screen.
    private val writes = Dispatchers.IO.limitedParallelism(1) + NonCancellable

    /** The phone's date by the corrected clock, looked at every minute. */
    var today by mutableStateOf(date())
        private set

    /** Monday of the week on screen. */
    var monday by mutableStateOf(mondayOf(today))
        private set

    /** `null` until the first read. */
    var data by mutableStateOf<PlanData?>(null)
        private set

    /** A mission id, or `null` for all. */
    var filter by mutableStateOf<String?>(null)

    var hideDone by mutableStateOf(false)

    init {
        viewModelScope.launch {
            while (true) {
                delay(MINUTE_MILLIS)
                today = date()
            }
        }
        viewModelScope.launch {
            combine(snapshotFlow { monday }, db.invalidationTracker.createFlow("mission", "task")) { week, _ -> week }
                .collectLatest { week -> data = withContext(Dispatchers.IO) { db.missionDao().plan(week) } }
        }
    }

    /** [weeks] earlier (negative) or later. */
    fun shift(weeks: Long) {
        monday = monday.plusWeeks(weeks)
    }

    fun thisWeek() {
        monday = mondayOf(today)
    }

    /** `false` when the title is blank once cleaned, and nothing was added. [day] `null` is the backlog. */
    fun add(
        day: String?,
        title: String,
        missionId: String?,
    ): Boolean {
        val clean = sanitizeText(title, MAX_TITLE_LENGTH) ?: return false
        edit { addTask(day, clean, missionId) }
        return true
    }

    fun move(
        taskId: String,
        move: Move,
    ) = edit { moveTask(taskId, move) }

    /** To the end of [day], `null` for the backlog. */
    fun moveTo(
        taskId: String,
        day: String?,
    ) = edit { moveToEndOf(taskId, day) }

    private fun edit(block: MissionStore.() -> Unit) {
        viewModelScope.launch(writes) { store.block() }
    }

    private fun date(): LocalDate = Day.of(store.clock(), ZoneId.systemDefault()).date
}
