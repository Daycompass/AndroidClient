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
import org.daycompass.android.usage.sanitizeText
import java.time.ZoneId

/** Longest task title and notes the server accepts, in code points. */
internal const val MAX_TITLE_LENGTH = 200
private const val MAX_NOTES_LENGTH = 4000
private const val TICK_MILLIS = 1_000L

/**
 * Today and Focus: the local missions copy, read again whenever it changes (an edit here, or a
 * sync) and when the day turns, plus a clock that ticks every second for running timers.
 */
class TodayViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val db = BufferDatabase.get(application)
    private val store = MissionStore.get(application)

    // One write at a time, in the order they were asked for: a pause tapped right after a
    // start must not overtake it. Not cancelled with the screen, so no tap is lost.
    private val writes = Dispatchers.IO.limitedParallelism(1) + NonCancellable

    /** The corrected clock, Unix seconds. */
    var now by mutableLongStateOf(store.clock())
        private set

    /** `null` until the first read. */
    var data by mutableStateOf<TodayData?>(null)
        private set

    /** A mission id, or `null` for all. */
    var filter by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            while (true) {
                now = store.clock()
                delay(TICK_MILLIS)
            }
        }
        viewModelScope.launch {
            val days = snapshotFlow { Day.of(now, ZoneId.systemDefault()) }
            combine(days, db.invalidationTracker.createFlow("mission", "task", "time_entry")) { day, _ -> day }
                .collectLatest { day -> data = withContext(Dispatchers.IO) { db.missionDao().today(day) } }
        }
    }

    /** `false` when the title is blank once cleaned, and nothing was added. */
    fun add(
        title: String,
        missionId: String?,
    ): Boolean {
        val clean = sanitizeText(title, MAX_TITLE_LENGTH) ?: return false
        edit { addTask(it.key, clean, missionId) }
        return true
    }

    fun setDone(
        taskId: String,
        done: Boolean,
    ) = edit { setDone(taskId, done) }

    fun start(taskId: String) = edit { startTimer(taskId) }

    fun stop(entryId: String) = edit { stopTimer(entryId) }

    fun move(
        taskId: String,
        move: Move,
    ) = edit { moveTask(taskId, move) }

    fun tomorrow(taskId: String) = edit { moveToEndOf(taskId, it.tomorrow) }

    fun carryOver() = edit { carryOver(it.key) }

    fun saveNotes(
        taskId: String,
        notes: String,
    ) = edit { setNotes(taskId, sanitizeText(notes, MAX_NOTES_LENGTH, keepNewlines = true)) }

    /** Runs [block] against the day on screen. */
    private fun edit(block: MissionStore.(Day) -> Unit) {
        val day = data?.day ?: return
        viewModelScope.launch(writes) { store.block(day) }
    }
}
