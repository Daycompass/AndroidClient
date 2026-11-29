package org.daycompass.android.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import org.daycompass.android.R
import org.daycompass.android.ui.components.DcButton
import org.daycompass.android.ui.components.DcButtonVariant
import org.daycompass.android.ui.components.DcTextField
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSize
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission

// The mission filter and the one-line task entry, shared by Today and Plan.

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
