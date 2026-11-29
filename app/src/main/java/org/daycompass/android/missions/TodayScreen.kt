package org.daycompass.android.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.daycompass.android.R
import org.daycompass.android.pairing.ScreenColumn
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSpacing
import java.time.ZoneId
import java.time.format.DateTimeFormatter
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
    val tracked = formatDuration(view.trackedTodaySecs)
    Card {
        CardHeading(stringResource(R.string.today_timeline))
        DayTimeline(view.blocks, day.start, day.end, now, stringResource(R.string.today_tracked, tracked))
        HourLabels()
        Text(
            text = stringResource(R.string.today_zone, tracked, ZoneId.systemDefault().id),
            style = Dc.type.caption,
            color = Dc.colors.textMuted,
        )
        view.blocks.forEach { EntryRow(it, now) }
    }
}

/** `Thursday, 5 November`, in English like every text of the app. */
private val DAY_HEADING = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val BAR = 8.dp
