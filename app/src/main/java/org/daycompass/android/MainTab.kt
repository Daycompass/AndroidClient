package org.daycompass.android

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import org.daycompass.android.missions.LogTab
import org.daycompass.android.missions.PlanTab
import org.daycompass.android.missions.TodayTab
import org.daycompass.android.pairing.ScreenColumn
import org.daycompass.android.ui.components.DcNavBar
import org.daycompass.android.ui.components.DcNavItem
import org.daycompass.android.ui.theme.Dc

enum class MainTab(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
) {
    Today(R.string.tab_today, R.drawable.ic_nav_today),
    Plan(R.string.tab_plan, R.drawable.ic_nav_plan),
    Log(R.string.tab_log, R.drawable.ic_nav_log),
    Missions(R.string.tab_missions, R.drawable.ic_nav_missions),
    Device(R.string.tab_device, R.drawable.ic_nav_device),
}

/** The app after pairing: one screen per [MainTab] above the bottom bar. */
@Composable
fun MainTabs(device: @Composable () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(MainTab.Today) }
    Scaffold(
        containerColor = Dc.colors.bg,
        bottomBar = {
            DcNavBar {
                MainTab.entries.forEach {
                    DcNavItem(stringResource(it.label), it.icon, selected = it == tab, onClick = { tab = it })
                }
            }
        },
    ) { padding ->
        // Screens pad for the system bars themselves; this hands them only what the bar leaves over.
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            when (tab) {
                MainTab.Today -> TodayTab()
                MainTab.Plan -> PlanTab()
                MainTab.Log -> LogTab()
                MainTab.Device -> device()
                else -> NotBuiltYet(stringResource(tab.label))
            }
        }
    }
}

// shortcut: placeholder until the Missions screen lands (#30), remove then.
@Composable
private fun NotBuiltYet(title: String) {
    ScreenColumn {
        Text(
            text = title,
            style = Dc.type.heading1,
            color = Dc.colors.text,
            modifier = Modifier.semantics { heading() },
        )
        Text(text = stringResource(R.string.tab_not_built), style = Dc.type.body, color = Dc.colors.textMuted)
    }
}
