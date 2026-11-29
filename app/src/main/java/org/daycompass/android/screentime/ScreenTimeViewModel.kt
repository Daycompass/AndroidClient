package org.daycompass.android.screentime

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.daycompass.android.missions.mondayOf
import org.daycompass.android.sync.Sync
import java.time.LocalDate
import java.time.ZoneId

/**
 * The account's screen time, read from the server once per week shown: when the screen opens,
 * when the picked day moves into another week, and on retry. Never on a timer.
 */
class ScreenTimeViewModel(
    application: Application,
) : AndroidViewModel(application) {
    val zone: ZoneId = ZoneId.systemDefault()

    var day by mutableStateOf(LocalDate.now(zone))
        private set

    /** `null` while the week of [day] is being read. */
    var read by mutableStateOf<ScreenTimeRead?>(null)
        private set

    private var attempt by mutableIntStateOf(0)

    init {
        viewModelScope.launch {
            combine(snapshotFlow { mondayOf(day) }, snapshotFlow { attempt }) { monday, _ -> monday }
                .collectLatest { monday ->
                    read = null
                    val (start, end) = weekWindow(monday, zone)
                    read = withContext(Dispatchers.IO) { Sync.screenTime(application, start, end) }
                }
        }
    }

    fun show(date: LocalDate) {
        day = date
    }

    fun today() = show(LocalDate.now(zone))

    fun retry() {
        attempt++
    }
}
