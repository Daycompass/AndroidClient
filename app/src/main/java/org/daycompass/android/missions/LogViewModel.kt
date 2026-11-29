package org.daycompass.android.missions

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import java.time.LocalDate
import java.time.ZoneId

private const val MINUTE_MILLIS = 60_000L

/** Log: one week of tracked time from the local missions copy, read again whenever it changes. */
class LogViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val db = BufferDatabase.get(application)
    private val store = MissionStore.get(application)

    // As on Today: one write at a time, in order, not cancelled with the screen.
    private val writes = Dispatchers.IO.limitedParallelism(1) + NonCancellable

    /** The corrected clock, looked at every minute: a running entry grows by a minute's width. */
    var now by mutableLongStateOf(store.clock())
        private set

    val today: LocalDate get() = Day.of(now, ZoneId.systemDefault()).date

    /** Monday of the week on screen. */
    var monday by mutableStateOf(mondayOf(today))
        private set

    /** `null` until the first read. */
    var data by mutableStateOf<LogData?>(null)
        private set

    /** The entry whose editor is open, and the day it was picked on: one past midnight shows on two. */
    var editing by mutableStateOf<Pair<LocalDate, String>?>(null)

    init {
        viewModelScope.launch {
            while (true) {
                delay(MINUTE_MILLIS)
                now = store.clock()
            }
        }
        viewModelScope.launch {
            val changes = db.invalidationTracker.createFlow("mission", "task", "time_entry")
            combine(snapshotFlow { monday }, changes) { week, _ -> week }.collectLatest { week ->
                data = withContext(Dispatchers.IO) { db.missionDao().log(week, ZoneId.systemDefault()) }
            }
        }
    }

    /** [weeks] earlier (negative) or later. */
    fun shift(weeks: Long) {
        monday = monday.plusWeeks(weeks)
        editing = null
    }

    fun thisWeek() {
        monday = mondayOf(today)
        editing = null
    }

    /** [minutes] as typed, ending at [end], or just now if `null`. `null` once it is on its way. */
    fun add(
        taskId: String,
        minutes: String,
        end: Long?,
    ): EntryError? {
        val count = minutesOf(minutes) ?: return EntryError.MinutesOutOfRange
        val clock = store.clock()
        val until = end ?: clock
        val start = until - count * SECONDS_PER_MINUTE
        val error = checkSpan(start, until, clock)
        if (error == null) edit { addEntry(taskId, start, until) }
        return error
    }

    /** `null` once it is on its way, and the editor closes. */
    fun correct(
        entryId: String,
        taskId: String,
        start: Long,
        end: Long,
    ): EntryError? {
        val error = checkSpan(start, end, store.clock())
        if (error == null) edit { correctEntry(entryId, taskId, start, end) }
        return error
    }

    fun delete(entryId: String) = edit { deleteEntry(entryId) }

    fun stop(entryId: String) = edit { stopTimer(entryId) }

    /** Every write closes the editor, as on the dashboard. */
    private fun edit(block: MissionStore.() -> Unit) {
        editing = null
        viewModelScope.launch(writes) { store.block() }
    }
}
