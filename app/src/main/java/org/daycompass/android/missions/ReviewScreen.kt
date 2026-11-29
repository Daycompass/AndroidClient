package org.daycompass.android.missions

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import org.daycompass.android.ui.theme.DcSize
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission
import java.time.LocalDate
import java.time.ZoneId

/** The weekly review, on top of the Missions tab: one week looked back on, and next week's goals. */
@Composable
internal fun ReviewScreen(
    onBack: () -> Unit,
    vm: ReviewViewModel = viewModel(),
) {
    BackHandler(onBack = onBack)
    // Blank while the first read runs, a moment at most.
    val data = vm.data ?: return
    val view = data.view(vm.now)
    ScreenColumn {
        Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space1)) {
            Text(
                text = stringResource(R.string.review_title),
                style = Dc.type.heading1,
                color = Dc.colors.text,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.review_week_of, reviewDate(view.monday)),
                style = Dc.type.body,
                color = Dc.colors.textMuted,
            )
        }
        WeekNav(onShift = vm::shift, onThisWeek = vm::thisWeek)
        Totals(view)
        PerDay(view, data.zone)
        Goals(view)
        Done(view)
        // Ties what is typed to the week it is about, not to the screen.
        key(view.monday) {
            Answers(view, data.review, vm)
            NextGoals(view.active, vm)
        }
        History(data.history, view.monday, onShow = vm::show)
        DcButton(
            text = stringResource(R.string.review_back),
            onClick = onBack,
            variant = DcButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Totals(view: ReviewView) {
    Card {
        Text(stringResource(R.string.review_mission_hours), style = Dc.type.label, color = Dc.colors.textMuted)
        Text(formatDuration(view.missionSecs), style = Dc.type.numberLg, color = Dc.colors.text)
    }
    Card {
        Text(stringResource(R.string.review_share), style = Dc.type.label, color = Dc.colors.textMuted)
        Text(view.share?.let { "$it%" } ?: "–", style = Dc.type.numberLg, color = Dc.colors.text)
        Text(
            text = stringResource(R.string.review_tracked, formatDuration(view.trackedSecs)),
            style = Dc.type.caption,
            color = Dc.colors.textMuted,
        )
    }
}

@Composable
private fun PerDay(
    view: ReviewView,
    zone: ZoneId,
) {
    val longest = view.days.maxOf { it.second }.coerceAtLeast(1)
    Card {
        CardHeading(stringResource(R.string.review_per_day))
        view.days.forEach { (date, secs) ->
            BarRow(MENU_DAY.format(date), formatDuration(secs), secs.toFloat() / longest, Dc.colors.primary)
        }
        Text(
            text = stringResource(R.string.review_zone, zone.id),
            style = Dc.type.caption,
            color = Dc.colors.textMuted,
        )
    }
}

@Composable
private fun Goals(view: ReviewView) {
    Card {
        CardHeading(stringResource(R.string.review_goals))
        if (view.goals.isEmpty()) {
            Text(stringResource(R.string.review_no_goals), style = Dc.type.body, color = Dc.colors.textMuted)
            return@Card
        }
        view.goals.forEach { row ->
            val actual = formatDuration(row.actualSecs)
            val withGoal = row.goalSecs > 0
            BarRow(
                name = row.mission.title,
                value =
                    if (withGoal) {
                        stringResource(
                            R.string.today_hours_of_goal,
                            actual,
                            formatDuration(row.goalSecs),
                        )
                    } else {
                        actual
                    },
                fraction = if (withGoal) row.actualSecs.toFloat() / row.goalSecs else null,
                colour = Dc.colors.mission(row.mission.colour),
                swatch = true,
            )
        }
        Text(
            text = stringResource(if (view.snapshot) R.string.review_snapshot else R.string.review_today_goals),
            style = Dc.type.caption,
            color = Dc.colors.textMuted,
        )
    }
}

/** A name and a value, over a bar filled to [fraction] if there is one. */
@Composable
internal fun BarRow(
    name: String,
    value: String,
    fraction: Float?,
    colour: Color,
    swatch: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(DcSpacing.space1)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (swatch) Swatch(colour)
            Text(name, style = Dc.type.label, color = Dc.colors.text, modifier = Modifier.weight(1f))
            Text(value, style = Dc.type.label.copy(fontFeatureSettings = "tnum"), color = Dc.colors.text)
        }
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                color = colour,
                trackColor = Dc.colors.surfaceSunken,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth().height(BAR).clip(DcRadius.pill),
            )
        }
    }
}

@Composable
private fun Done(view: ReviewView) {
    Card {
        CardHeading(stringResource(R.string.review_done))
        if (view.done.isEmpty()) {
            Text(stringResource(R.string.review_no_done), style = Dc.type.body, color = Dc.colors.textMuted)
        }
        view.done.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.mission?.let { Swatch(Dc.colors.mission(it.colour)) }
                Column(Modifier.weight(1f)) {
                    Text(row.task.title, style = Dc.type.body, color = Dc.colors.text)
                    row.mission?.let { Text(it.title, style = Dc.type.caption, color = Dc.colors.textMuted) }
                }
                Text(DONE_DAY.format(row.date), style = Dc.type.caption, color = Dc.colors.textMuted)
            }
        }
    }
}

/** The three questions. Saved only on "Save review", as on the dashboard; shared only after asking. */
@Composable
private fun Answers(
    view: ReviewView,
    review: Review?,
    vm: ReviewViewModel,
) {
    var wentWell by rememberSaveable { mutableStateOf(review?.wentWell.orEmpty()) }
    var wentBadly by rememberSaveable { mutableStateOf(review?.wentBadly.orEmpty()) }
    var changeNext by rememberSaveable { mutableStateOf(review?.changeNext.orEmpty()) }
    var saved by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    Card {
        CardHeading(stringResource(R.string.review_looking_back))
        Answer(stringResource(R.string.review_went_well), wentWell) {
            wentWell = it
            saved = false
        }
        Answer(stringResource(R.string.review_went_badly), wentBadly) {
            wentBadly = it
            saved = false
        }
        Answer(stringResource(R.string.review_change_next), changeNext) {
            changeNext = it
            saved = false
        }
        if (saved) Text(stringResource(R.string.review_saved), style = Dc.type.body, color = Dc.colors.text)
        Row(horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2)) {
            DcButton(stringResource(R.string.review_save), onClick = {
                vm.saveAnswers(wentWell, wentBadly, changeNext)
                saved = true
            })
            DcButton(
                text = stringResource(R.string.review_share_markdown),
                onClick = { sharing = true },
                variant = DcButtonVariant.Neutral,
            )
        }
    }
    if (sharing) {
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { sharing = false },
            confirmButton = {
                DcButton(stringResource(R.string.review_share_ok), onClick = {
                    sharing = false
                    val text = view.markdown(wentWell, wentBadly, changeNext)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(send, null))
                })
            },
            dismissButton = {
                DcButton(
                    text = stringResource(R.string.log_cancel),
                    onClick = { sharing = false },
                    variant = DcButtonVariant.Neutral,
                )
            },
            text = {
                Text(stringResource(R.string.review_share_confirm), style = Dc.type.body, color = Dc.colors.text)
            },
            containerColor = Dc.colors.surface,
        )
    }
}

@Composable
private fun Answer(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) = DcTextField(
    value = value,
    onValueChange = onChange,
    label = label,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    minLines = ANSWER_LINES,
)

/** Each active mission's weekly goal from now on. Only the ones typed in are sent. */
@Composable
private fun NextGoals(
    active: List<Mission>,
    vm: ReviewViewModel,
) {
    var hours by rememberSaveable { mutableStateOf(mapOf<String, String>()) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf(false) }
    Card {
        CardHeading(stringResource(R.string.review_next_goals))
        if (active.isEmpty()) {
            Text(stringResource(R.string.review_no_active), style = Dc.type.body, color = Dc.colors.textMuted)
            return@Card
        }
        Text(stringResource(R.string.review_next_goals_body), style = Dc.type.body, color = Dc.colors.textMuted)
        active.forEach { mission ->
            val typed = hours[mission.id] ?: goalHours(mission.weeklyGoalSecs)
            DcTextField(
                value = typed,
                onValueChange = {
                    hours = hours + (mission.id to it)
                    saved = false
                },
                label = stringResource(R.string.review_goal_label, mission.title),
                helper = stringResource(R.string.missions_goal_help),
                error =
                    if (tried &&
                        goalSecsOf(typed) == null
                    ) {
                        stringResource(R.string.missions_goal_invalid)
                    } else {
                        null
                    },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        if (saved) Text(stringResource(R.string.review_goals_saved), style = Dc.type.body, color = Dc.colors.text)
        DcButton(stringResource(R.string.review_save_goals), onClick = {
            tried = true
            saved = vm.setGoals(hours)
        })
    }
}

@Composable
private fun History(
    weeks: List<String>,
    shown: LocalDate,
    onShow: (LocalDate) -> Unit,
) {
    Card {
        CardHeading(stringResource(R.string.review_history))
        if (weeks.isEmpty()) {
            Text(stringResource(R.string.review_no_history), style = Dc.type.body, color = Dc.colors.textMuted)
        }
        weeks.map(LocalDate::parse).forEach { monday ->
            val label = stringResource(R.string.review_week_of, reviewDate(monday))
            Row(
                horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = DcSize.controlMd)
                        .clickable(role = Role.Button) { onShow(monday) },
            ) {
                Text(label, style = Dc.type.body, color = Dc.colors.primary, modifier = Modifier.weight(1f))
                if (monday == shown) {
                    Text(stringResource(R.string.review_shown), style = Dc.type.label, color = Dc.colors.textMuted)
                }
            }
        }
    }
}

private val BAR = 8.dp
private const val ANSWER_LINES = 3
