package org.daycompass.android.missions

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import org.daycompass.android.R
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.components.DcTextField
import org.daycompass.android.ui.components.SupportingText
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSize
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

// The mission filter and the one-line task entry, shared by Today and Plan, and the inputs of Log
// and Missions.

/** "All", then each active mission. Only narrows the task lists. */
@Composable
internal fun FilterChips(
    missions: List<Mission>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
    ) {
        Chip(stringResource(R.string.today_filter_all), colour = null, selected = selected == null) { onSelect(null) }
        missions.forEach { mission ->
            Chip(mission.title, Dc.colors.mission(mission.colour), selected = selected == mission.id) {
                onSelect(mission.id)
            }
        }
    }
}

@Composable
internal fun Chip(
    text: String,
    colour: Color?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = Dc.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .heightIn(min = DcSize.controlMd)
                .clip(DcRadius.pill)
                .background(if (selected) colors.primarySoft else colors.surface)
                .border(DcSize.controlBorder, if (selected) colors.primaryEdge else colors.neutralEdge, DcRadius.pill)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = DcSpacing.space4),
    ) {
        colour?.let { Swatch(it) }
        Text(text = text, style = Dc.type.label, color = colors.text, maxLines = 1)
    }
}

/** One line and Add; the field is ready for the next task right after. */
@Composable
internal fun QuickEntry(
    missions: List<Mission>,
    filter: String?,
    onAdd: (String, String?) -> Boolean,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var blank by rememberSaveable { mutableStateOf(false) }
    // Follows the filter, as on the dashboard.
    var missionId by rememberSaveable(filter) { mutableStateOf(filter) }
    val submit = {
        if (onAdd(title, missionId)) {
            title = ""
        } else {
            blank = true
        }
    }
    DcTextField(
        value = title,
        onValueChange = {
            title = it
            blank = false
        },
        label = stringResource(R.string.today_new_task),
        placeholder = stringResource(R.string.today_new_task_placeholder),
        error = if (blank) stringResource(R.string.today_new_task_blank) else null,
        keyboardOptions =
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2)) {
        if (missions.isNotEmpty()) MissionPicker(missions, missionId, onPick = { missionId = it })
        DcButton(stringResource(R.string.today_add), onClick = submit)
    }
}

@Composable
private fun MissionPicker(
    missions: List<Mission>,
    selected: String?,
    onPick: (String?) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val other = stringResource(R.string.today_no_mission)
    val current = missions.firstOrNull { it.id == selected }?.title ?: other
    Box {
        DcButton(
            text = stringResource(R.string.today_mission, current),
            onClick = { open = true },
            variant = DcButtonVariant.Neutral,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf(null) + missions).forEach { mission ->
                DropdownMenuItem(
                    text = { Text(mission?.title ?: other, style = Dc.type.body) },
                    leadingIcon = { Swatch(Dc.colors.mission(mission?.colour)) },
                    onClick = {
                        onPick(mission?.id)
                        open = false
                    },
                )
            }
        }
    }
}

private enum class Picking { Date, Time }

/**
 * A date and a time of the phone's zone, each picked in its own dialog, the time to the minute.
 * With [onClear], [value] `null` means just now: it shows [now], and "Just now" brings that back.
 */
@Composable
internal fun DateTimeField(
    label: String,
    value: Long?,
    now: Long,
    onChange: (Long) -> Unit,
    error: String? = null,
    onClear: (() -> Unit)? = null,
) {
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    val shown = Instant.ofEpochSecond(value ?: now).atZone(ZoneId.systemDefault())
    val clock = DateFormat.getTimeFormat(LocalContext.current)
    Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space2)) {
        Text(text = label, style = Dc.type.label, color = Dc.colors.text)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        ) {
            DcButton(PICKED_DAY.format(shown), onClick = { picking = Picking.Date }, variant = DcButtonVariant.Neutral)
            DcButton(
                text = clock.format(Date.from(shown.toInstant())),
                onClick = { picking = Picking.Time },
                variant = DcButtonVariant.Neutral,
            )
            if (value != null && onClear != null) {
                DcButton(stringResource(R.string.log_just_now), onClick = onClear, variant = DcButtonVariant.Neutral)
            }
        }
        val helper = if (value == null && onClear != null) stringResource(R.string.log_just_now_help) else null
        SupportingText(helper = helper, error = error)
    }
    val pick = { ts: Long ->
        onChange(ts)
        picking = null
    }
    val pickDay = { day: LocalDate -> pick(shown.with(day).toEpochSecond()) }
    when (picking) {
        Picking.Date -> DatePick(shown.toLocalDate(), onDismiss = { picking = null }, onPick = pickDay)
        Picking.Time -> TimePick(label, shown, onDismiss = { picking = null }, onPick = pick)
        null -> Unit
    }
}

/** A day, picked in a dialog, or none. */
@Composable
internal fun DateField(
    label: String,
    value: LocalDate?,
    onChange: (LocalDate?) -> Unit,
    error: String? = null,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space2)) {
        Text(text = label, style = Dc.type.label, color = Dc.colors.text)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        ) {
            DcButton(
                text = value?.let(PICKED_DAY::format) ?: stringResource(R.string.missions_pick_date),
                onClick = { picking = true },
                variant = DcButtonVariant.Neutral,
            )
            if (value != null) {
                DcButton(
                    stringResource(R.string.missions_no_date),
                    { onChange(null) },
                    variant = DcButtonVariant.Neutral,
                )
            }
        }
        SupportingText(helper = null, error = error)
    }
    if (picking) {
        DatePick(value, onDismiss = { picking = false }) {
            onChange(it)
            picking = false
        }
    }
}

/** [initial] `null`: nothing picked yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePick(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    // The picker counts in UTC midnights.
    val state = rememberDatePickerState(initialSelectedDateMillis = initial?.let { it.toEpochDay() * DAY_MILLIS })
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            DcButton(stringResource(R.string.log_pick), onClick = {
                val millis = state.selectedDateMillis
                if (millis == null) onDismiss() else onPick(LocalDate.ofEpochDay(millis / DAY_MILLIS))
            })
        },
        dismissButton = {
            DcButton(stringResource(R.string.log_cancel), onClick = onDismiss, variant = DcButtonVariant.Neutral)
        },
    ) {
        DatePicker(state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePick(
    label: String,
    shown: ZonedDateTime,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val state = rememberTimePickerState(shown.hour, shown.minute, DateFormat.is24HourFormat(LocalContext.current))
    TimePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            DcButton(stringResource(R.string.log_pick), onClick = {
                onPick(
                    shown
                        .withHour(state.hour)
                        .withMinute(state.minute)
                        .withSecond(0)
                        .toEpochSecond(),
                )
            })
        },
        title = { Text(text = label, style = Dc.type.label, color = Dc.colors.text) },
        dismissButton = {
            DcButton(stringResource(R.string.log_cancel), onClick = onDismiss, variant = DcButtonVariant.Neutral)
        },
    ) {
        TimePicker(state)
    }
}

// In English like every text of the app.
private val PICKED_DAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)
private const val DAY_MILLIS = 86_400_000L
