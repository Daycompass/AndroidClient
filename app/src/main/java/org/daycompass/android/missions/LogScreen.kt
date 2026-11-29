package org.daycompass.android.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import org.daycompass.android.R
import org.daycompass.android.pairing.ScreenColumn
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.components.DcTextField
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSize
import org.daycompass.android.ui.theme.DcSpacing

/** Tasks to put time on, under the name of their group. */
private typealias TaskGroups = List<Pair<String, List<TaskChoice>>>

/**
 * The Log tab: one week of tracked time, a timeline a day. Time can be added by hand, and each
 * entry corrected, deleted or, while it runs, stopped.
 */
@Composable
fun LogTab(vm: LogViewModel = viewModel()) {
    // Blank while the first read runs, a moment at most.
    val data = vm.data ?: return
    val view = data.view(vm.now)
    val groups = groupsOf(view)
    ScreenColumn {
        Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space1)) {
            Text(
                text = stringResource(R.string.log_title),
                style = Dc.type.heading1,
                color = Dc.colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(text = weekHeading(data.plan.monday), style = Dc.type.body, color = Dc.colors.textMuted)
        }
        WeekNav(onShift = vm::shift, onThisWeek = vm::thisWeek)
        Card {
            CardHeading(stringResource(R.string.log_add_time))
            if (groups.isEmpty()) {
                Text(stringResource(R.string.log_no_tasks), style = Dc.type.body, color = Dc.colors.textMuted)
            } else {
                AddTime(groups, vm)
            }
        }
        Card {
            CardHeading(stringResource(R.string.log_week_total, formatDuration(view.weekSecs)))
            HourLabels()
            view.days.forEach { day -> key(day.date) { LogDayRow(day, groups, vm) } }
            Text(
                text = stringResource(R.string.log_zone, data.zone.id),
                style = Dc.type.caption,
                color = Dc.colors.textMuted,
            )
        }
    }
}

/** The backlog, the week's days, then other weeks, as on the dashboard. */
@Composable
private fun groupsOf(view: LogView): TaskGroups {
    val backlog = stringResource(R.string.plan_backlog)
    val other = stringResource(R.string.log_other_weeks)
    return view.planned.map { (it.date?.let(MENU_DAY::format) ?: backlog) to it.tasks } +
        listOf(other to view.otherWeeks).filter { it.second.isNotEmpty() }
}

/** How long, ending just now unless an end is picked: the usual case is one field. */
@Composable
private fun AddTime(
    groups: TaskGroups,
    vm: LogViewModel,
) {
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // The first task until one is picked, and again if the picked one is gone.
    val choices = groups.flatMap { it.second }
    val taskId = picked?.takeIf { id -> choices.any { it.id == id } } ?: choices.first().id
    var minutes by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf<Long?>(null) }
    var error by rememberSaveable { mutableStateOf<EntryError?>(null) }
    val submit = {
        error = vm.add(taskId, minutes, end)
        if (error == null) {
            minutes = ""
            end = null
        }
    }
    Text(stringResource(R.string.log_add_hint), style = Dc.type.body, color = Dc.colors.textMuted)
    TaskPicker(groups, taskId, onPick = { picked = it })
    DcTextField(
        value = minutes,
        onValueChange = {
            minutes = it
            error = null
        },
        label = stringResource(R.string.log_minutes),
        placeholder = stringResource(R.string.log_minutes_placeholder),
        error = messageOf(error?.takeIf { it == EntryError.MinutesOutOfRange }),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
    )
    DateTimeField(
        label = stringResource(R.string.log_ended_at),
        value = end,
        now = vm.now,
        onChange = {
            end = it
            error = null
        },
        error = messageOf(error?.takeIf { it != EntryError.MinutesOutOfRange }),
        onClear = {
            end = null
            error = null
        },
    )
    DcButton(stringResource(R.string.log_add_time), onClick = submit)
}

/** One day: its name, total and timeline, then each of its entries, which opens its editor. */
@Composable
private fun LogDayRow(
    day: LogDay,
    groups: TaskGroups,
    vm: LogViewModel,
) {
    val total = formatDuration(day.trackedSecs)
    Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space2)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = DAY_NAME.format(day.date),
                style = Dc.type.label,
                color = Dc.colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(SHORT_DATE.format(day.date), style = Dc.type.body, color = Dc.colors.textMuted)
            Text(total, style = Dc.type.body.copy(fontFeatureSettings = "tnum"), color = Dc.colors.text)
            if (day.date == vm.today) {
                Text(stringResource(R.string.plan_today), style = Dc.type.label, color = Dc.colors.primary)
            }
        }
        DayTimeline(
            blocks = day.blocks,
            start = day.start,
            end = day.end,
            now = vm.now,
            label = stringResource(R.string.log_day_tracked, MENU_DAY.format(day.date), total),
        )
        day.blocks.forEach { block ->
            val picked = day.date to block.entry.id
            key(block.entry.id) {
                val open = vm.editing == picked
                EntryRow(
                    block = block,
                    now = vm.now,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = DcSize.controlMd)
                            .clickable(onClickLabel = stringResource(R.string.log_edit), role = Role.Button) {
                                vm.editing = if (open) null else picked
                            },
                )
                if (open) Editor(block.entry, groups, vm)
            }
        }
    }
}

@Composable
private fun Editor(
    entry: TrackedEntry,
    groups: TaskGroups,
    vm: LogViewModel,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(DcSpacing.space3),
        modifier =
            Modifier
                .fillMaxWidth()
                .background(Dc.colors.surfaceSunken, DcRadius.lg)
                .padding(DcSpacing.space3),
    ) {
        val end = entry.endTs
        if (end == null) {
            Text(stringResource(R.string.log_running), style = Dc.type.body, color = Dc.colors.text)
            Actions {
                DcButton(stringResource(R.string.log_stop), onClick = { vm.stop(entry.id) })
                DcButton(
                    text = stringResource(R.string.plan_close),
                    onClick = { vm.editing = null },
                    variant = DcButtonVariant.Neutral,
                )
            }
        } else {
            Correct(entry, end, groups, vm)
        }
    }
}

/** A stopped entry's task, start and end, as on the dashboard. */
@Composable
private fun Correct(
    entry: TrackedEntry,
    endTs: Long,
    groups: TaskGroups,
    vm: LogViewModel,
) {
    var taskId by rememberSaveable { mutableStateOf(entry.taskId) }
    var start by rememberSaveable { mutableLongStateOf(entry.startTs) }
    var end by rememberSaveable { mutableLongStateOf(endTs) }
    var error by rememberSaveable { mutableStateOf<EntryError?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    Text(
        text = stringResource(R.string.log_correct),
        style = Dc.type.label,
        color = Dc.colors.text,
        modifier = Modifier.semantics { heading() },
    )
    TaskPicker(groups, taskId, onPick = { taskId = it })
    DateTimeField(
        label = stringResource(R.string.log_start),
        value = start,
        now = vm.now,
        onChange = {
            start = it
            error = null
        },
        error = messageOf(error?.takeIf { it == EntryError.StartInFuture }),
    )
    DateTimeField(
        label = stringResource(R.string.log_end),
        value = end,
        now = vm.now,
        onChange = {
            end = it
            error = null
        },
        error = messageOf(error?.takeIf { it != EntryError.StartInFuture }),
    )
    Actions {
        DcButton(stringResource(R.string.log_save), onClick = { error = vm.correct(entry.id, taskId, start, end) })
        DcButton(stringResource(R.string.log_delete), onClick = { deleting = true }, variant = DcButtonVariant.Neutral)
        DcButton(
            text = stringResource(R.string.plan_close),
            onClick = { vm.editing = null },
            variant = DcButtonVariant.Neutral,
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            confirmButton = {
                DcButton(stringResource(R.string.log_delete), onClick = {
                    deleting = false
                    vm.delete(entry.id)
                })
            },
            dismissButton = {
                DcButton(
                    text = stringResource(R.string.log_cancel),
                    onClick = { deleting = false },
                    variant = DcButtonVariant.Neutral,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.log_delete_confirm, entry.title),
                    style = Dc.type.body,
                    color = Dc.colors.text,
                )
            },
            containerColor = Dc.colors.surface,
        )
    }
}

@Composable
private fun Actions(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        verticalArrangement = Arrangement.spacedBy(DcSpacing.space2),
    ) { content() }
}

/** "Task: …", and a menu of every task time can go on, by group. */
@Composable
private fun TaskPicker(
    groups: TaskGroups,
    selected: String,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val title = groups.firstNotNullOfOrNull { (_, tasks) -> tasks.firstOrNull { it.id == selected } }?.title.orEmpty()
    Box {
        DcButton(stringResource(R.string.log_task, title), onClick = { open = true }, variant = DcButtonVariant.Neutral)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            groups.forEach { (name, tasks) ->
                Text(
                    text = name,
                    style = Dc.type.label,
                    color = Dc.colors.textMuted,
                    modifier =
                        Modifier
                            .padding(horizontal = DcSpacing.space4, vertical = DcSpacing.space2)
                            .semantics { heading() },
                )
                tasks.forEach { task ->
                    DropdownMenuItem(
                        text = { Text(task.title, style = Dc.type.body) },
                        onClick = {
                            onPick(task.id)
                            open = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun messageOf(error: EntryError?): String? =
    error?.let {
        stringResource(
            when (it) {
                EntryError.MinutesOutOfRange -> R.string.log_minutes_invalid
                EntryError.StartInFuture -> R.string.log_start_in_future
                EntryError.EndInFuture -> R.string.log_end_in_future
                EntryError.EndNotAfterStart -> R.string.log_end_not_after_start
            },
        )
    }
