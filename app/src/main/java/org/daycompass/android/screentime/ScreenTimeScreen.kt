package org.daycompass.android.screentime

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.daycompass.android.R
import org.daycompass.android.missions.BarRow
import org.daycompass.android.missions.Card
import org.daycompass.android.missions.CardHeading
import org.daycompass.android.missions.IconAction
import org.daycompass.android.missions.MENU_DAY
import org.daycompass.android.missions.formatDuration
import org.daycompass.android.pairing.ScreenColumn
import org.daycompass.android.sync.SyncResult
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The account's screen time, as on the dashboard's overview: one day, its categories, its week. */
@Composable
fun ScreenTimeScreen(
    onBack: () -> Unit,
    onNeedsRepairing: () -> Unit,
    vm: ScreenTimeViewModel = viewModel(),
) {
    BackHandler(onBack = onBack)
    val read = vm.read
    LaunchedEffect(read) {
        if ((read as? ScreenTimeRead.Failed)?.reason == SyncResult.NeedsRepairing) onNeedsRepairing()
    }
    ScreenColumn {
        Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space1)) {
            Text(
                text = stringResource(R.string.screen_time_title),
                style = Dc.type.heading1,
                color = Dc.colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.screen_time_subtitle), style = Dc.type.body, color = Dc.colors.textMuted)
        }
        when (read) {
            null -> {
                Text(stringResource(R.string.screen_time_loading), style = Dc.type.body, color = Dc.colors.textMuted)
            }

            is ScreenTimeRead.Failed -> {
                Failure(read.reason, onRetry = vm::retry)
            }

            is ScreenTimeRead.Loaded -> {
                val view = screenTimeView(read.totals, vm.day, vm.zone)
                val today = LocalDate.now(vm.zone)
                Day(view, today, onShow = vm::show, onToday = vm::today)
                Categories(view, today)
            }
        }
        DcButton(
            text = stringResource(R.string.screen_time_back),
            onClick = onBack,
            variant = DcButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Day(
    view: ScreenTimeView,
    today: LocalDate,
    onShow: (LocalDate) -> Unit,
    onToday: () -> Unit,
) {
    Card {
        Column {
            Text(MENU_DAY.format(view.day), style = Dc.type.label, color = Dc.colors.textMuted)
            Text(formatDuration(view.dayTotalSecs), style = Dc.type.numberLg, color = Dc.colors.text)
        }
        WeekBars(view, today, onShow)
        Row(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(R.drawable.ic_left, stringResource(R.string.screen_time_previous_day)) {
                onShow(view.day.minusDays(1))
            }
            if (view.day != today) {
                DcButton(
                    stringResource(R.string.screen_time_today),
                    onClick = onToday,
                    variant = DcButtonVariant.Neutral,
                )
            }
            if (view.day.isBefore(today)) {
                IconAction(R.drawable.ic_right, stringResource(R.string.screen_time_next_day)) {
                    onShow(view.day.plusDays(1))
                }
            }
        }
        Text(
            text = stringResource(R.string.screen_time_week_total, formatDuration(view.weekTotalSecs)),
            style = Dc.type.caption,
            color = Dc.colors.textMuted,
        )
    }
}

/** A bar per day, Monday to Sunday; a past day's bar picks it. */
@Composable
private fun WeekBars(
    view: ScreenTimeView,
    today: LocalDate,
    onShow: (LocalDate) -> Unit,
) {
    val longest = view.week.maxOf { it.second }.coerceAtLeast(1)
    Row(horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2), modifier = Modifier.fillMaxWidth()) {
        view.week.forEach { (date, secs) ->
            val picked = date == view.day
            val description = "${MENU_DAY.format(date)}: ${formatDuration(secs)}"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(DcSpacing.space1),
                modifier =
                    Modifier
                        .weight(1f)
                        .selectable(selected = picked, enabled = !date.isAfter(today), role = Role.Tab) { onShow(date) }
                        .semantics { contentDescription = description },
            ) {
                Box(Modifier.fillMaxWidth().height(WEEK_PLOT), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(secs.toFloat() / longest)
                            .background(if (picked) Dc.colors.primary else Dc.colors.dataNeutral, DcRadius.sm),
                    )
                }
                Text(
                    text = WEEKDAY.format(date),
                    style = Dc.type.caption,
                    color = if (picked) Dc.colors.text else Dc.colors.textMuted,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
private fun Categories(
    view: ScreenTimeView,
    today: LocalDate,
) {
    Card {
        if (view.categories.isEmpty()) {
            CardHeading(
                stringResource(
                    if (view.day ==
                        today
                    ) {
                        R.string.screen_time_empty_today
                    } else {
                        R.string.screen_time_empty_day
                    },
                ),
            )
            Text(stringResource(R.string.screen_time_empty_body), style = Dc.type.body, color = Dc.colors.textMuted)
            return@Card
        }
        CardHeading(stringResource(R.string.screen_time_by_category))
        val longest = view.categories.maxOf { it.second }.coerceAtLeast(1)
        view.categories.forEach { (name, secs) ->
            BarRow(
                name = name ?: stringResource(R.string.screen_time_uncategorized),
                value = formatDuration(secs),
                fraction = secs.toFloat() / longest,
                colour = name?.let { Dc.colors.mission(categorySlot(it)) } ?: Dc.colors.dataNeutral,
                swatch = true,
            )
        }
    }
}

@Composable
private fun Failure(
    reason: SyncResult,
    onRetry: () -> Unit,
) {
    val message =
        when (reason) {
            SyncResult.Unreachable -> R.string.screen_time_unreachable
            is SyncResult.RateLimited -> R.string.screen_time_rate_limited
            else -> R.string.screen_time_failed
        }
    Card {
        Text(
            text = stringResource(message),
            style = Dc.type.body,
            color = Dc.colors.warning,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        DcButton(stringResource(R.string.screen_time_retry), onClick = onRetry, variant = DcButtonVariant.Neutral)
    }
}

// In English like every text of the app.
private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val WEEK_PLOT = 96.dp
