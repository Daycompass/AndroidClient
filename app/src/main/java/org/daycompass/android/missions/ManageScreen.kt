package org.daycompass.android.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.daycompass.android.R
import org.daycompass.android.pairing.ScreenColumn
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.components.DcTextField
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Missions tab: every mission, or the weekly review on top of it. */
@Composable
fun MissionsTab() {
    var reviewing by rememberSaveable { mutableStateOf(false) }
    if (reviewing) {
        ReviewScreen(onBack = { reviewing = false })
    } else {
        ManageScreen(onReview = { reviewing = true })
    }
}

/** Every mission, active ones first, to edit or archive, and a form for a new one. */
@Composable
private fun ManageScreen(
    onReview: () -> Unit,
    vm: ManageViewModel = viewModel(),
) {
    // Blank while the first read runs, a moment at most.
    val data = vm.data ?: return
    val view = data.view(vm.now, ZoneId.systemDefault())
    ScreenColumn {
        Text(
            text = stringResource(R.string.missions_title),
            style = Dc.type.heading1,
            color = Dc.colors.text,
            modifier = Modifier.semantics { heading() },
        )
        DcButton(
            text = stringResource(R.string.missions_open_review),
            onClick = onReview,
            variant = DcButtonVariant.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
        if (view.active > ACTIVE_HINT_ABOVE) {
            Text(
                text = pluralStringResource(R.plurals.missions_many_active, view.active, view.active),
                style = Dc.type.body,
                color = Dc.colors.text,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(Dc.colors.infoSoft, DcRadius.lg)
                        .padding(DcSpacing.space4),
            )
        }
        if (view.rows.isEmpty()) {
            Card {
                CardHeading(stringResource(R.string.missions_empty_title))
                Text(stringResource(R.string.missions_empty_body), style = Dc.type.body, color = Dc.colors.textMuted)
            }
        } else {
            view.rows.forEach { row -> key(row.mission.id) { MissionCard(row, vm) } }
            Text(
                text = stringResource(R.string.missions_zone, ZoneId.systemDefault().id),
                style = Dc.type.caption,
                color = Dc.colors.textMuted,
            )
        }
        NewMission(view, vm)
    }
}

@Composable
private fun MissionCard(
    row: MissionRow,
    vm: ManageViewModel,
) {
    val mission = row.mission
    var editing by rememberSaveable { mutableStateOf(false) }
    Card {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Swatch(Dc.colors.mission(mission.colour))
            Box(Modifier.weight(1f)) { CardHeading(mission.title) }
            if (mission.archived) {
                Text(stringResource(R.string.missions_archived), style = Dc.type.label, color = Dc.colors.textMuted)
            }
        }
        period(mission)?.let { Text(it, style = Dc.type.caption, color = Dc.colors.textMuted) }
        mission.description?.let { Text(it, style = Dc.type.body, color = Dc.colors.text) }
        mission.why?.let {
            Text(stringResource(R.string.missions_why_line, it), style = Dc.type.body, color = Dc.colors.textMuted)
        }
        Week(row)
        Text(
            text = stringResource(R.string.missions_total, formatDuration(row.totalSecs)),
            style = Dc.type.caption,
            color = Dc.colors.textMuted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2)) {
            DcButton(
                text = stringResource(if (mission.archived) R.string.missions_unarchive else R.string.missions_archive),
                onClick = { vm.setArchived(mission.id, !mission.archived) },
                variant = DcButtonVariant.Neutral,
            )
            DcButton(
                text = stringResource(if (editing) R.string.missions_close else R.string.missions_edit),
                onClick = { editing = !editing },
                variant = DcButtonVariant.Neutral,
            )
        }
        if (editing) {
            MissionForm(mission.input(), stringResource(R.string.missions_save)) { input ->
                vm.save(mission.id, input).also { saved -> if (saved) editing = false }
            }
        }
    }
}

/** This week's time, against the weekly goal if there is one. */
@Composable
private fun Week(row: MissionRow) {
    val goal = row.mission.weeklyGoalSecs
    val week = formatDuration(row.weekSecs)
    Row(horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2)) {
        Text(stringResource(R.string.missions_week), style = Dc.type.label, color = Dc.colors.textMuted)
        Text(
            text = if (goal > 0) stringResource(R.string.today_hours_of_goal, week, formatDuration(goal)) else week,
            style = Dc.type.label.copy(fontFeatureSettings = "tnum"),
            color = Dc.colors.text,
        )
    }
    if (goal > 0) {
        LinearProgressIndicator(
            progress = { (row.weekSecs.toFloat() / goal).coerceIn(0f, 1f) },
            color = Dc.colors.mission(row.mission.colour),
            trackColor = Dc.colors.surfaceSunken,
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth().height(BAR).clip(DcRadius.pill),
        )
    }
}

@Composable
private fun period(mission: Mission): String? {
    val start = mission.startsOn?.let { PERIOD_DAY.format(LocalDate.parse(it)) }
    val end = mission.endsOn?.let { PERIOD_DAY.format(LocalDate.parse(it)) }
    return when {
        start != null && end != null -> stringResource(R.string.missions_period, start, end)
        start != null -> stringResource(R.string.missions_from, start)
        end != null -> stringResource(R.string.missions_until, end)
        else -> null
    }
}

/**
 * The form for a new mission. It starts over once the mission it saved is in the local copy,
 * so its colour is again one no active mission uses, as on the dashboard.
 */
@Composable
private fun NewMission(
    view: ManageView,
    vm: ManageViewModel,
) {
    var id by rememberSaveable { mutableStateOf(newRecordId()) }
    val saved = view.rows.any { it.mission.id == id }
    LaunchedEffect(saved) { if (saved) id = newRecordId() }
    Card {
        CardHeading(stringResource(R.string.missions_new))
        key(id) {
            MissionForm(MissionInput(colour = view.freeColour), stringResource(R.string.missions_add)) { input ->
                vm.save(id, input)
            }
        }
    }
}

/** A title is all a mission needs; the rest waits under "More details", open once any of it is set. */
@Composable
private fun MissionForm(
    initial: MissionInput,
    submit: String,
    onSave: (MissionInput) -> Boolean,
) {
    var input by rememberSaveable { mutableStateOf(initial) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(initial.hasDetails) }
    val errors = if (tried) input.errors else emptySet()
    val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    DcTextField(
        value = input.title,
        onValueChange = { input = input.copy(title = it) },
        label = stringResource(R.string.missions_field_title),
        placeholder = stringResource(R.string.missions_title_placeholder),
        error = if (MissionError.TitleBlank in errors) stringResource(R.string.missions_title_blank) else null,
        keyboardOptions = sentences,
    )
    Colours(input.colour) { input = input.copy(colour = it) }
    DcButton(
        text = stringResource(if (more) R.string.missions_fewer else R.string.missions_more),
        onClick = { more = !more },
        variant = DcButtonVariant.Neutral,
    )
    if (more) {
        DcTextField(
            value = input.goalHours,
            onValueChange = { input = input.copy(goalHours = it) },
            label = stringResource(R.string.missions_goal),
            helper = stringResource(R.string.missions_goal_help),
            error = if (MissionError.GoalInvalid in errors) stringResource(R.string.missions_goal_invalid) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        DcTextField(
            value = input.description,
            onValueChange = { input = input.copy(description = it) },
            label = stringResource(R.string.missions_description),
            keyboardOptions = sentences,
            minLines = TEXT_LINES,
        )
        DcTextField(
            value = input.why,
            onValueChange = { input = input.copy(why = it) },
            label = stringResource(R.string.missions_why),
            keyboardOptions = sentences,
            minLines = TEXT_LINES,
        )
        DateField(stringResource(R.string.missions_starts), input.startsOn, { input = input.copy(startsOn = it) })
        DateField(
            label = stringResource(R.string.missions_ends),
            value = input.endsOn,
            onChange = { input = input.copy(endsOn = it) },
            error =
                if (MissionError.PeriodInverted in errors) stringResource(R.string.missions_period_inverted) else null,
        )
    }
    DcButton(submit, onClick = {
        tried = true
        // Shows what is wrong down there, too.
        if (!onSave(input) && input.errors.any { it != MissionError.TitleBlank }) more = true
    })
}

@Composable
private fun Colours(
    selected: Int,
    onPick: (Int) -> Unit,
) {
    Text(stringResource(R.string.missions_colour), style = Dc.type.label, color = Dc.colors.text)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        verticalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        modifier = Modifier.selectableGroup(),
    ) {
        stringArrayResource(R.array.missions_colours).forEachIndexed { slot, name ->
            Chip(name, Dc.colors.mission(slot), selected = slot == selected) { onPick(slot) }
        }
    }
}

// In English like every text of the app.
private val PERIOD_DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val BAR = 8.dp
private const val TEXT_LINES = 3
