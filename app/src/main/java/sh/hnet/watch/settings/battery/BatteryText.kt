package sh.hnet.watch.settings.battery

import kotlin.math.roundToInt

/** The battery's state from `ACTION_BATTERY_CHANGED`: the level (%) and charging. */
data class BatteryLevel(val percent: Int, val charging: Boolean)

/** How the time left reads (SPEC §3.6): whole days from 2, "about a day" from 1, hours, under an hour. */
sealed interface Remaining {
    data class Days(val days: Int) : Remaining
    data object AboutDay : Remaining
    data class Hours(val hours: Int) : Remaining
    data object UnderHour : Remaining
}

fun remaining(ms: Long): Remaining {
    val hours = ms / 3_600_000.0
    return when {
        hours >= 48 -> Remaining.Days((hours / 24).roundToInt())
        hours >= 24 -> Remaining.AboutDay
        hours >= 1 -> Remaining.Hours(hours.roundToInt().coerceAtMost(23))
        else -> Remaining.UnderHour
    }
}

/** The level's bars, 0–6, or 7 for full (Material Symbols' battery_0_bar … battery_full): the launcher's thresholds (its face's battery mark). */
fun levelBars(percent: Int): Int = BAR_THRESHOLDS.indexOfFirst { percent >= it }.let { if (it < 0) 0 else 7 - it }

private val BAR_THRESHOLDS = listOf(95, 80, 65, 50, 35, 20, 5)

/** Usage shares worth listing (SPEC §3.6): 1% or more, largest first. */
fun <T> listed(shares: List<T>, percent: (T) -> Double): List<T> = shares.filter { percent(it) >= 1.0 }.sortedByDescending(percent)

/** The graph shows from 2 hours of history (SPEC §3.6). */
const val GRAPH_MIN_MS = 2 * 3_600_000L
const val GRAPH_WINDOW_MS = 24 * 3_600_000L
