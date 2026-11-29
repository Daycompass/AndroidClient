package org.daycompass.android.missions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.viewmodel.compose.viewModel
import org.daycompass.android.R
import org.daycompass.android.pairing.ScreenColumn
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcSpacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Plan tab: the backlog, then one week from Monday to Sunday, one card each. */
@Composable
fun PlanTab(vm: PlanViewModel = viewModel()) {
    // Blank while the first read runs, a moment at most.
    val data = vm.data ?: return
    val view = data.view(vm.filter, vm.hideDone)
    val dates = view.columns.map { it.date }
    ScreenColumn {
        Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space1)) {
            Text(
                text = stringResource(R.string.plan_title),
                style = Dc.type.heading1,
                color = Dc.colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(text = weekHeading(data.monday), style = Dc.type.body, color = Dc.colors.textMuted)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(R.drawable.ic_left, stringResource(R.string.plan_previous_week)) { vm.shift(-1) }
            DcButton(stringResource(R.string.plan_this_week), onClick = vm::thisWeek, variant = DcButtonVariant.Neutral)
            IconAction(R.drawable.ic_right, stringResource(R.string.plan_next_week)) { vm.shift(1) }
        }
        DcButton(
            text = stringResource(if (vm.hideDone) R.string.plan_show_done else R.string.plan_hide_done),
            onClick = { vm.hideDone = !vm.hideDone },
            variant = DcButtonVariant.Neutral,
        )
        if (view.active.isNotEmpty()) FilterChips(view.active, view.filter, onSelect = { vm.filter = it })
        view.columns.forEach { column ->
            // Ties each card's state (an open "Add a task") to its day, not to its place on screen.
            key(column.date) { PlanDay(column, view, dates - column.date, vm) }
        }
    }
}

/**
 * One day, or the backlog: its open tasks, then its done ones, then a way to add one. Its open
 * tasks can move to [targets], every other column.
 */
@Composable
private fun PlanDay(
    column: PlanColumn,
    view: PlanView,
    targets: List<LocalDate?>,
    vm: PlanViewModel,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Card {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val date = column.date
            if (date == null) {
                CardHeading(stringResource(R.string.plan_backlog))
            } else {
                CardHeading(DAY_NAME.format(date))
                Text(SHORT_DATE.format(date), style = Dc.type.body, color = Dc.colors.textMuted)
                if (date == vm.today) {
                    Text(stringResource(R.string.plan_today), style = Dc.type.label, color = Dc.colors.primary)
                }
            }
        }
        column.open.forEach { card -> key(card.task.id) { OpenTask(card, targets, vm) } }
        column.done.forEach { card -> key(card.task.id) { TaskShell(card, meta = card.mission?.title) } }
        DcButton(
            text = stringResource(if (adding) R.string.plan_close else R.string.plan_add_task),
            onClick = { adding = !adding },
            variant = DcButtonVariant.Neutral,
        )
        if (adding) {
            QuickEntry(view.active, view.filter) { title, mission -> vm.add(column.day, title, mission) }
        }
    }
}

@Composable
private fun OpenTask(
    card: TaskCard,
    targets: List<LocalDate?>,
    vm: PlanViewModel,
) {
    val task = card.task
    TaskShell(card, meta = card.mission?.title) {
        card.up?.let { move ->
            IconAction(R.drawable.ic_up, stringResource(R.string.today_move_up, task.title)) { vm.move(task.id, move) }
        }
        card.down?.let { move ->
            IconAction(R.drawable.ic_down, stringResource(R.string.today_move_down, task.title)) {
                vm.move(task.id, move)
            }
        }
        MoveMenu(task.title, targets, onPick = { vm.moveTo(task.id, it?.toString()) })
    }
}

/** To the end of another day of the week, or of the backlog. */
@Composable
private fun MoveMenu(
    title: String,
    targets: List<LocalDate?>,
    onPick: (LocalDate?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val backlog = stringResource(R.string.plan_backlog)
    Box {
        IconAction(R.drawable.ic_nav_plan, stringResource(R.string.plan_move_to, title)) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            targets.forEach { date ->
                DropdownMenuItem(
                    text = { Text(date?.let { MENU_DAY.format(it) } ?: backlog, style = Dc.type.body) },
                    onClick = {
                        open = false
                        onPick(date)
                    },
                )
            }
        }
    }
}

// In English like every text of the app.
private val DAY_NAME = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val MENU_DAY = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.ENGLISH)
