package org.daycompass.android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.daycompass.android.R
import org.daycompass.android.ui.theme.DaycompassTheme
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcRadius
import org.daycompass.android.ui.theme.DcSize
import org.daycompass.android.ui.theme.DcSpacing

/** The bottom bar of the dashboard's mobile layout. Put one [DcNavItem] per destination in it. */
@Composable
fun DcNavBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = Dc.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.surface)
                .drawBehind { drawRect(colors.border, size = Size(size.width, BORDER.toPx())) }
                .windowInsetsPadding(BAR_INSETS)
                .heightIn(min = BAR_HEIGHT)
                .padding(horizontal = DcSpacing.space2)
                .selectableGroup(),
        content = content,
    )
}

/** One destination. The label is always shown, so the icon stays decorative. */
@Composable
fun RowScope.DcNavItem(
    label: String,
    @DrawableRes icon: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = Dc.colors
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val content = if (selected) colors.text else colors.textMuted
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        modifier =
            Modifier
                .weight(1f)
                .heightIn(min = ITEM_HEIGHT)
                .focusRing(focused, colors.focus)
                .clip(DcRadius.lg)
                .background(if (selected) colors.primarySoft else Color.Transparent)
                .selectable(
                    selected = selected,
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Tab,
                    onClick = onClick,
                ).padding(horizontal = DcSpacing.space1),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = content, modifier = Modifier.size(DcSize.iconMd))
        Text(
            text = label,
            style = Dc.type.overline.copy(letterSpacing = 0.sp),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val BAR_HEIGHT = 72.dp
private val ITEM_HEIGHT = 56.dp
private val BORDER = 2.dp
private val BAR_INSETS
    @Composable get() = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)

@Preview(showBackground = true)
@Composable
private fun DcNavBarPreview() {
    DaycompassTheme(darkTheme = false) {
        var selected by remember { mutableIntStateOf(0) }
        DcNavBar {
            val items = listOf("Today" to R.drawable.ic_nav_today, "Device" to R.drawable.ic_nav_device)
            items.forEachIndexed { i, (label, icon) ->
                DcNavItem(label, icon, selected = i == selected, onClick = { selected = i })
            }
        }
    }
}
