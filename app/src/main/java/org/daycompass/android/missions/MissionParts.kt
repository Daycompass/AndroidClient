package org.daycompass.android.missions

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.daycompass.android.R
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSize
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission
import java.time.format.DateTimeFormatter
import java.util.Locale

// Pieces the Missions screens share.

/** A task on Today: its tracked time, and what can be done with it. */
@Composable
internal fun TaskRow(
    card: TaskCard,
    vm: TodayViewModel,
) {
    val task = card.task
    val tracked = if (card.running != null) formatClock(card.trackedSecs) else formatDuration(card.trackedSecs)
    TaskShell(card, meta = listOfNotNull(card.mission?.title, tracked).joinToString(" · ")) {
        if (task.doneAt != null) {
            IconAction(R.drawable.ic_undo, stringResource(R.string.today_mark_open, task.title)) {
                vm.setDone(task.id, false)
            }
        } else {
            OpenTaskActions(card, vm)
        }
    }
}

/** A task's frame: its mission's stripe, its title, a line under it, and [actions] if any. */
@Composable
internal fun TaskShell(
    card: TaskCard,
    meta: String?,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = Dc.colors
    val task = card.task
    val done = task.doneAt != null
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(DcRadius.lg)
                .background(colors.surfaceSunken),
    ) {
        Box(Modifier.width(STRIPE).fillMaxHeight().background(colors.mission(card.mission?.colour)))
        Column(
            verticalArrangement = Arrangement.spacedBy(DcSpacing.space1),
            // The action buttons bring their own room below.
            modifier =
                Modifier.weight(1f).padding(
                    start = DcSpacing.space3,
                    top = DcSpacing.space3,
                    bottom = if (actions == null) DcSpacing.space3 else 0.dp,
                ),
        ) {
            Text(
                text = task.title,
                style = Dc.type.body.copy(textDecoration = if (done) TextDecoration.LineThrough else null),
                color = if (done) colors.textMuted else colors.text,
            )
            meta?.let {
                Text(text = it, style = Dc.type.caption.copy(fontFeatureSettings = "tnum"), color = colors.textMuted)
            }
            actions?.let { Row(content = it) }
        }
    }
}

@Composable
private fun OpenTaskActions(
    card: TaskCard,
    vm: TodayViewModel,
) {
    val task = card.task
    val running = card.running
    if (running != null) {
        IconAction(R.drawable.ic_pause, stringResource(R.string.today_pause, task.title)) { vm.stop(running.id) }
    } else {
        IconAction(R.drawable.ic_play, stringResource(R.string.today_start, task.title)) { vm.start(task.id) }
    }
    card.up?.let { move ->
        IconAction(R.drawable.ic_up, stringResource(R.string.today_move_up, task.title)) { vm.move(task.id, move) }
    }
    card.down?.let { move ->
        IconAction(R.drawable.ic_down, stringResource(R.string.today_move_down, task.title)) { vm.move(task.id, move) }
    }
    IconAction(R.drawable.ic_right, stringResource(R.string.today_move_tomorrow, task.title)) { vm.tomorrow(task.id) }
    IconAction(R.drawable.ic_check, stringResource(R.string.today_mark_done, task.title)) { vm.setDone(task.id, true) }
}

@Composable
internal fun IconAction(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(painterResource(icon), contentDescription = description, tint = Dc.colors.text)
    }
}

@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(DcSpacing.space3),
        modifier =
            Modifier
                .fillMaxWidth()
                .background(Dc.colors.surface, DcRadius.xl)
                .border(DcSize.controlBorder, Dc.colors.border, DcRadius.xl)
                .padding(DcSpacing.space4),
        content = content,
    )
}

@Composable
internal fun CardHeading(text: String) {
    Text(text, style = Dc.type.heading3, color = Dc.colors.text, modifier = Modifier.semantics { heading() })
}

@Composable
internal fun Swatch(colour: Color) {
    Box(Modifier.size(SWATCH).background(colour, DcRadius.pill))
}

/** Back a week, to this one, on a week. */
@Composable
internal fun WeekNav(
    onShift: (Long) -> Unit,
    onThisWeek: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(R.drawable.ic_left, stringResource(R.string.plan_previous_week)) { onShift(-1) }
        DcButton(stringResource(R.string.plan_this_week), onClick = onThisWeek, variant = DcButtonVariant.Neutral)
        IconAction(R.drawable.ic_right, stringResource(R.string.plan_next_week)) { onShift(1) }
    }
}

// In English like every text of the app.
internal val DAY_NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
internal val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
internal val MENU_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.ENGLISH)

private val STRIPE = 4.dp
private val SWATCH = 12.dp
