package org.daycompass.android.missions

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.daycompass.android.R
import org.daycompass.android.ui.theme.Dc
import org.daycompass.android.ui.theme.DcSpacing
import org.daycompass.android.ui.theme.mission
import java.util.Date

// A day's tracked time, shared by Today and Log.

/** One day, `[start, end)`, with each of its [blocks] in its mission's colour, and [now] if it falls in it. */
@Composable
internal fun DayTimeline(
    blocks: List<Block>,
    start: Long,
    end: Long,
    now: Long,
    label: String,
) {
    val colors = Dc.colors
    val blockColours = blocks.map { colors.mission(it.colour) }
    Canvas(Modifier.fillMaxWidth().height(TIMELINE).semantics { contentDescription = label }) {
        val x = { ts: Long -> ((ts - start).toFloat() / (end - start)).coerceIn(0f, 1f) * size.width }
        drawRoundRect(colors.surfaceSunken, cornerRadius = CornerRadius(TIMELINE_CORNER.toPx()))
        for (quarter in 1 until QUARTERS) {
            val tickX = size.width * quarter / QUARTERS
            drawLine(colors.border, Offset(tickX, 0f), Offset(tickX, size.height), TICK.toPx())
        }
        blocks.forEachIndexed { i, block ->
            drawRect(blockColours[i], Offset(x(block.from), 0f), Size(x(block.until) - x(block.from), size.height))
        }
        if (now in start until end) {
            drawLine(colors.text, Offset(x(now), 0f), Offset(x(now), size.height), TICK.toPx())
        }
    }
}

/** `00` to `24` under a [DayTimeline]. Screen readers skip it. */
@Composable
internal fun HourLabels() {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
    ) {
        listOf("00", "06", "12", "18", "24").forEach {
            Text(it, style = Dc.type.caption, color = Dc.colors.textMuted)
        }
    }
}

/** `Exercise 4`, `09:00 to 09:45 · 45m`. */
@Composable
internal fun EntryRow(
    block: Block,
    now: Long,
    modifier: Modifier = Modifier,
) {
    val clock = DateFormat.getTimeFormat(LocalContext.current)
    val entry = block.entry
    val ends =
        entry.endTs?.let { clock.format(Date(it * MILLIS_PER_SECOND)) } ?: stringResource(R.string.today_entry_now)
    Row(
        horizontalArrangement = Arrangement.spacedBy(DcSpacing.space2),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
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

private const val MILLIS_PER_SECOND = 1_000L
private const val QUARTERS = 4
private val TIMELINE = 40.dp
private val TIMELINE_CORNER = 8.dp
private val TICK = 2.dp
