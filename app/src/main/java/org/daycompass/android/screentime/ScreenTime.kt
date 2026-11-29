package org.daycompass.android.screentime

import org.daycompass.android.api.DailyCategoryTotal
import org.daycompass.android.missions.mondayOf
import org.daycompass.android.sync.SyncResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One read of the account's screen time: its totals, or why there are none. */
sealed interface ScreenTimeRead {
    data class Loaded(
        val totals: List<DailyCategoryTotal>,
    ) : ScreenTimeRead

    data class Failed(
        val reason: SyncResult,
    ) : ScreenTimeRead
}

/** The overview of one day, as on the dashboard: its total, its categories and its week. */
data class ScreenTimeView(
    val day: LocalDate,
    val dayTotalSecs: Long,
    /** Monday to Sunday of [day]'s week, each with its total. */
    val week: List<Pair<LocalDate, Long>>,
    val weekTotalSecs: Long,
    /** [day]'s categories, longest first; `null` (no category) last whatever its size. */
    val categories: List<Pair<String?, Long>>,
)

/**
 * The `[start, end)` to ask for when showing [monday]'s week: a day more on each side, so the
 * account's days are whole even where its time zone is not this phone's.
 */
fun weekWindow(
    monday: LocalDate,
    zone: ZoneId,
): Pair<Long, Long> =
    monday.minusDays(1).atStartOfDay(zone).toEpochSecond() to
        monday.plusDays(DAYS_PER_WEEK + 1).atStartOfDay(zone).toEpochSecond()

fun screenTimeView(
    totals: List<DailyCategoryTotal>,
    day: LocalDate,
    zone: ZoneId,
): ScreenTimeView {
    // day_start_ts is a midnight of the account's zone, which a device cannot read. Its noon
    // falls on the same date here, as long as the two zones are less than 12 hours apart.
    val byDate = totals.groupBy { Instant.ofEpochSecond(it.dayStartTs + HALF_DAY_SECS).atZone(zone).toLocalDate() }
    val week =
        (0 until DAYS_PER_WEEK).map { offset ->
            val date = mondayOf(day).plusDays(offset)
            date to byDate[date].orEmpty().sumOf { it.totalDurationSecs }
        }
    val categories =
        byDate[day]
            .orEmpty()
            .groupBy { it.category }
            .map { (category, rows) -> category to rows.sumOf { it.totalDurationSecs } }
            .sortedWith(compareBy<Pair<String?, Long>> { it.first == null }.thenByDescending { it.second })
    return ScreenTimeView(
        day = day,
        dayTotalSecs = categories.sumOf { it.second },
        week = week,
        weekTotalSecs = week.sumOf { it.second },
        categories = categories,
    )
}

/**
 * The dashboard's colour slot for a category (`categories::palette::slot_for`): FNV-1a over the
 * name's UTF-8 bytes, so a category has the same colour here as there.
 */
fun categorySlot(name: String): Int {
    var hash = FNV_OFFSET
    name.encodeToByteArray().forEach { hash = (hash xor (it.toInt() and BYTE_MASK)) * FNV_PRIME }
    return (hash.toUInt() % CATEGORY_SLOTS).toInt()
}

private const val DAYS_PER_WEEK = 7L
private const val HALF_DAY_SECS = 12 * 60 * 60L
private const val FNV_OFFSET = 0x811c9dc5.toInt()
private const val FNV_PRIME = 0x01000193
private const val BYTE_MASK = 0xff
private const val CATEGORY_SLOTS = 8u
