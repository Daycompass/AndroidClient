package org.daycompass.android.missions

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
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
import org.daycompass.android.ui.theme.mission
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** The Today tab: Today, or Focus on top of it. */
@Composable
fun TodayTab(vm: TodayViewModel = viewModel()) {
    var focusing by rememberSaveable { mutableStateOf(false) }
    // Blank while the first read runs, a moment at most.
    val data = vm.data ?: return
    if (focusing) {
        FocusScreen(vm, data.view(vm.now).focus(), onBack = { focusing = false })
    } else {
        TodayScreen(vm, data, onFocus = { focusing = true })
    }
}

@Composable
private fun TodayScreen(
    vm: TodayViewModel,
    data: TodayData,
    onFocus: () -> Unit,
) {
    val view = data.view(vm.now, vm.filter)
    ScreenColumn {
        Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space1)) {
            Text(
                text = stringResource(R.string.today_title),
                style = Dc.type.heading1,
                color = Dc.colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(text = DAY_HEADING.format(data.day.date), style = Dc.type.body, color = Dc.colors.textMuted)
        }
        DcButton(
            text = stringResource(R.string.today_open_focus),
            onClick = onFocus,
            variant = DcButtonVariant.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
        if (view.leftOver > 0) LeftOver(view.leftOver, onCarryOver = vm::carryOver)
        if (view.active.isNotEmpty()) FilterChips(view.active, view.filter, onSelect = { vm.filter = it })
        Card {
            CardHeading(stringResource(R.string.today_tasks))
            QuickEntry(view.active, view.filter, onAdd = vm::add)
            if (view.empty) {
                Text(stringResource(R.string.today_nothing_planned), style = Dc.type.body, color = Dc.colors.textMuted)
            }
            (view.open + view.done).forEach { TaskRow(it, vm) }
            if (view.otherOpen.isNotEmpty() || view.otherDone.isNotEmpty()) {
                if (view.open.isNotEmpty() || view.done.isNotEmpty()) {
                    Text(stringResource(R.string.today_other), style = Dc.type.overline, color = Dc.colors.textMuted)
                }
                (view.otherOpen + view.otherDone).forEach { TaskRow(it, vm) }
            }
        }
        Hours(view)
        Timeline(view, data.day, vm.now)
    }
}

@Composable
private fun LeftOver(
    count: Int,
    onCarryOver: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        modifier = Modifier.fillMaxWidth().background(Dc.colors.infoSoft, DcRadius.lg).padding(DcSpacing.space4),
    ) {
        Text(
            pluralStringResource(R.plurals.today_left_over, count, count),
            style = Dc.type.body,
            color = Dc.colors.text,
        )
        DcButton(stringResource(R.string.today_carry_over), onClick = onCarryOver, variant = DcButtonVariant.Neutral)
    }
}

/** "All", then each active mission. Only narrows the task lists. */
@Composable
private fun FilterChips(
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
private fun Chip(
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
private fun QuickEntry(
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

/** Mission hours today, and this week against the active missions' weekly goals. */
@Composable
private fun Hours(view: TodayView) {
    Card {
        Text(stringResource(R.string.today_hours_today), style = Dc.type.label, color = Dc.colors.textMuted)
        Text(formatDuration(view.todaySecs), style = Dc.type.numberLg, color = Dc.colors.text)
    }
    Card {
        val week = formatDuration(view.weekSecs)
        val goal = formatDuration(view.weekGoalSecs)
        val value = if (view.weekGoalSecs > 0) stringResource(R.string.today_hours_of_goal, week, goal) else week
        Text(stringResource(R.string.today_hours_week), style = Dc.type.label, color = Dc.colors.textMuted)
        Text(value, style = Dc.type.numberLg, color = Dc.colors.text)
        if (view.weekGoalSecs > 0) {
            LinearProgressIndicator(
                progress = { (view.weekSecs.toFloat() / view.weekGoalSecs).coerceIn(0f, 1f) },
                color = Dc.colors.primary,
                trackColor = Dc.colors.surfaceSunken,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth().height(BAR).clip(DcRadius.pill),
            )
        }
    }
}

/** The day from midnight to midnight, with each stretch of tracked time in its mission's colour. */
@Composable
private fun Timeline(
    view: TodayView,
    day: Day,
    now: Long,
) {
    val colors = Dc.colors
    val tracked = formatDuration(view.trackedTodaySecs)
    val label = stringResource(R.string.today_tracked, tracked)
    val blockColours = view.blocks.map { colors.mission(it.colour) }
    Card {
        CardHeading(stringResource(R.string.today_timeline))
        Canvas(Modifier.fillMaxWidth().height(TIMELINE).semantics { contentDescription = label }) {
            val x = { ts: Long -> ((ts - day.start).toFloat() / (day.end - day.start)).coerceIn(0f, 1f) * size.width }
            drawRoundRect(colors.surfaceSunken, cornerRadius = CornerRadius(TIMELINE_CORNER.toPx()))
            for (quarter in 1 until QUARTERS) {
                val tickX = size.width * quarter / QUARTERS
                drawLine(colors.border, Offset(tickX, 0f), Offset(tickX, size.height), TICK.toPx())
            }
            view.blocks.forEachIndexed { i, block ->
                drawRect(blockColours[i], Offset(x(block.from), 0f), Size(x(block.until) - x(block.from), size.height))
            }
            if (now in day.start until day.end) {
                drawLine(colors.text, Offset(x(now), 0f), Offset(x(now), size.height), TICK.toPx())
            }
        }
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        ) {
            listOf("00", "06", "12", "18", "24").forEach {
                Text(it, style = Dc.type.caption, color = Dc.colors.textMuted)
            }
        }
        Text(
            text = stringResource(R.string.today_zone, tracked, ZoneId.systemDefault().id),
            style = Dc.type.caption,
            color = colors.textMuted,
        )
        view.blocks.forEach { EntryRow(it, now) }
    }
}

/** `Exercise 4`, `09:00 to 09:45 · 45m`. */
@Composable
private fun EntryRow(
    block: Block,
    now: Long,
) {
    val context = LocalContext.current
    val clock = DateFormat.getTimeFormat(context)
    val entry = block.entry
    val ends =
        entry.endTs?.let { clock.format(Date(it * MILLIS_PER_SECOND)) } ?: stringResource(R.string.today_entry_now)
    Row(
        horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Swatch(Dc.colors.mission(block.colour))
        Column {
            Text(entry.title, style = Dc.type.body, color = Dc.colors.text)
            Text(
                text =
                    stringResource(
                        R.string.today_entry_span,
                        clock.format(Date(entry.startTs * MILLIS_PER_SECOND)),
                        ends,
                        formatDuration((entry.endTs ?: now) - entry.startTs),
                    ),
                style = Dc.type.caption,
                color = Dc.colors.textMuted,
            )
        }
    }
}

/** `Thursday, 5 November`, in English like every text of the app. */
private val DAY_HEADING = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private const val MILLIS_PER_SECOND = 1_000L
private const val QUARTERS = 4
private val BAR = 8.dp
private val TIMELINE = 40.dp
private val TIMELINE_CORNER = 8.dp
private val TICK = 2.dp
