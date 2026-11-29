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

/** The weekly review: one week of the local missions copy, read again whenever it changes. */
class ReviewViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val db = BufferDatabase.get(application)
    private val store = MissionStore.get(application)

    // As on Today: one write at a time, in order, not cancelled with the screen.
    private val writes = Dispatchers.IO.limitedParallelism(1) + NonCancellable

    /** The corrected clock, looked at every minute: the screen shows whole minutes. */
    var now by mutableLongStateOf(store.clock())
        private set

    /** Monday of the week on screen. */
    var monday by mutableStateOf(thisMonday())
        private set

    /** `null` until the first read. */
    var data by mutableStateOf<ReviewData?>(null)
        private set

    init {
        viewModelScope.launch {
            while (true) {
                delay(MINUTE_MILLIS)
                now = store.clock()
            }
        }
        viewModelScope.launch {
            val changes = db.invalidationTracker.createFlow("mission", "task", "time_entry", "review")
            combine(snapshotFlow { monday }, changes) { week, _ -> week }.collectLatest { week ->
                data = withContext(Dispatchers.IO) { db.missionDao().weekReview(week, ZoneId.systemDefault()) }
            }
        }
    }

    /** [weeks] earlier (negative) or later. */
    fun shift(weeks: Long) {
        monday = monday.plusWeeks(weeks)
    }

    fun thisWeek() {
        monday = thisMonday()
    }

    fun show(week: LocalDate) {
        monday = week
    }

    /** The answers as typed. */
    fun saveAnswers(
        wentWell: String,
        wentBadly: String,
        changeNext: String,
    ) = edit { saveAnswers(it, answerOf(wentWell), answerOf(wentBadly), answerOf(changeNext)) }

    /** [hours] as typed, by mission id. `false` when one is not 0 to 168 hours, and nothing was saved. */
    fun setGoals(hours: Map<String, String>): Boolean {
        val goals = hours.mapValues { (_, typed) -> goalSecsOf(typed) ?: return false }
        edit { setGoals(it, goals) }
        return true
    }

    private fun thisMonday() = mondayOf(Day.of(now, ZoneId.systemDefault()).date)

    /** Runs [block] against the week [data] is about, `YYYY-MM-DD`: the one the forms show. */
    private fun edit(block: MissionStore.(String) -> Unit) {
        val week = data?.monday?.toString() ?: return
        viewModelScope.launch(writes) { store.block(week) }
    }
}
