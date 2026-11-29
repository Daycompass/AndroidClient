package org.daycompass.android.missions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import org.daycompass.android.R
import org.daycompass.android.pairing.ScreenColumn
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.components.DcTextField
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission

/**
 * Only the task to work on now: the open one with the running timer, else the first open one
 * in Today's order. Once it is done the next one follows; with none left the day is done.
 */
@Composable
internal fun FocusScreen(
    vm: TodayViewModel,
    focus: FocusView,
    onBack: () -> Unit,
) {
    val current = focus.current
    var notes by rememberSaveable(current?.task?.id) { mutableStateOf(current?.task?.notes.orEmpty()) }
    // Typed notes go in before the task moves on or the screen is left, never lost.
    val saveNotes = {
        if (current != null && notes != current.task.notes.orEmpty()) vm.saveNotes(current.task.id, notes)
    }
    val back = {
        saveNotes()
        onBack()
    }
    BackHandler(onBack = back)
    ScreenColumn {
        Text(
            text = stringResource(R.string.focus_title),
            style = Dc.type.heading1,
            color = Dc.colors.text,
            modifier = Modifier.semantics { heading() },
        )
        when {
            current != null -> {
                CurrentTask(current, notes, onNotesChange = { notes = it }, saveNotes, vm)
                if (focus.more > 0) {
                    Text(
                        pluralStringResource(R.plurals.focus_more, focus.more, focus.more),
                        style = Dc.type.body,
                        color = Dc.colors.textMuted,
                    )
                }
            }

            focus.planned -> {
                Card {
                    Text(stringResource(R.string.focus_day_done), style = Dc.type.heading2, color = Dc.colors.text)
                    Text(
                        stringResource(R.string.focus_day_done_body, formatDuration(focus.todaySecs)),
                        style = Dc.type.body,
                        color = Dc.colors.textMuted,
                    )
                }
            }

            else -> {
                Card {
                    Text(
                        stringResource(R.string.today_nothing_planned),
                        style = Dc.type.body,
                        color = Dc.colors.textMuted,
                    )
                }
            }
        }
        DcButton(
            text = stringResource(if (focus.planned) R.string.focus_back else R.string.focus_add_task),
            onClick = back,
            variant = DcButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CurrentTask(
    card: TaskCard,
    notes: String,
    onNotesChange: (String) -> Unit,
    saveNotes: () -> Unit,
    vm: TodayViewModel,
) {
    val task = card.task
    val running = card.running
    Card {
        card.mission?.let { mission ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Swatch(Dc.colors.mission(mission.colour))
                Text(mission.title, style = Dc.type.label, color = Dc.colors.textMuted)
            }
        }
        Text(task.title, style = Dc.type.heading2, color = Dc.colors.text)
        Text(
            text = if (running != null) formatClock(card.trackedSecs) else formatDuration(card.trackedSecs),
            style = Dc.type.numberXl,
            color = Dc.colors.text,
        )
        val wide = Modifier.fillMaxWidth()
        if (running != null) {
            DcButton(
                stringResource(R.string.focus_pause),
                onClick = { vm.stop(running.id) },
                variant = DcButtonVariant.Secondary,
                modifier = wide,
            )
        } else {
            DcButton(
                stringResource(if (card.trackedSecs > 0) R.string.focus_resume else R.string.focus_start),
                onClick = { vm.start(task.id) },
                variant = DcButtonVariant.Neutral,
                modifier = wide,
            )
        }
        DcButton(
            stringResource(R.string.focus_complete),
            onClick = {
                saveNotes()
                vm.setDone(task.id, true)
            },
            modifier = wide,
        )
        DcButton(
            stringResource(R.string.focus_tomorrow),
            onClick = {
                saveNotes()
                vm.tomorrow(task.id)
            },
            variant = DcButtonVariant.Neutral,
            modifier = wide,
        )
        DcTextField(
            value = notes,
            onValueChange = onNotesChange,
            label = stringResource(R.string.focus_notes),
            minLines = 5,
        )
        DcButton(stringResource(R.string.focus_save_notes), onClick = saveNotes, variant = DcButtonVariant.Neutral)
    }
}
