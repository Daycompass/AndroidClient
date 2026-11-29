package org.daycompass.android.missions

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.daycompass.android.buffer.BufferDatabase

/** Missions: every mission of the local copy and the time on it, read again whenever it changes. */
class ManageViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val db = BufferDatabase.get(application)
    private val store = MissionStore.get(application)

    // As on Today: one write at a time, in order, not cancelled with the screen.
    private val writes = Dispatchers.IO.limitedParallelism(1) + NonCancellable

    /** The corrected clock, looked at every minute: the screen shows whole minutes. */
    var now by mutableLongStateOf(store.clock())
        private set

    /** `null` until the first read. */
    var data by mutableStateOf<ManageData?>(null)
        private set

    init {
        viewModelScope.launch {
            while (true) {
                delay(MINUTE_MILLIS)
                now = store.clock()
            }
        }
        viewModelScope.launch {
            db.invalidationTracker
                .createFlow("mission", "task", "time_entry")
                .collectLatest { data = withContext(Dispatchers.IO) { db.missionDao().manage() } }
        }
    }

    /** Adds the mission [id] or edits it. `false` when [input] has errors, and nothing was saved. */
    fun save(
        id: String,
        input: MissionInput,
    ): Boolean {
        if (input.errors.isNotEmpty()) return false
        val mission = input.toMission(id)
        edit { editMission(mission) }
        return true
    }

    fun setArchived(
        missionId: String,
        archived: Boolean,
    ) = edit { setArchived(missionId, archived) }

    private fun edit(block: MissionStore.() -> Unit) {
        viewModelScope.launch(writes) { store.block() }
    }
}
