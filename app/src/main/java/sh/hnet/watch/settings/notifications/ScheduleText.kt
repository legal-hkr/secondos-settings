package sh.hnet.watch.settings.notifications

import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

/** The week's days (`Calendar.SUNDAY` …) in the language's order: Monday first for Polish, Sunday for American English. */
fun weekDays(locale: Locale): List<Int> {
    val first = Calendar.getInstance(locale).firstDayOfWeek
    return (0 until 7).map { (first - 1 + it) % 7 + 1 }
}

/** What a schedule's days read as (SPEC §3.4.2): every day, weekdays, or the short names joined, in the week's order. */
sealed interface DaysText {
    data object EveryDay : DaysText
    data object Weekdays : DaysText
    data class Listed(val days: List<Int>) : DaysText
}

fun daysText(days: Set<Int>, locale: Locale): DaysText = when (days) {
    ALL_DAYS -> DaysText.EveryDay
    WORK_DAYS -> DaysText.Weekdays
    else -> DaysText.Listed(weekDays(locale).filter { it in days })
}

/** A day's name: [short] as the language abbreviates it for lists ("pon.", "Mon"), else the full one starting with a capital ("Poniedziałek"). */
fun dayName(day: Int, locale: Locale, short: Boolean): String {
    val symbols = DateFormatSymbols.getInstance(locale)
    return if (short) symbols.shortWeekdays[day] else symbols.weekdays[day].replaceFirstChar { it.titlecase(locale) }
}

/** "Harmonogram N" for a new schedule: the smallest N from 2 that no schedule's name uses yet. */
fun newScheduleNumber(names: Collection<String>, nameOf: (Int) -> String): Int = generateSequence(2) { it + 1 }.first { nameOf(it) !in names }

private val ALL_DAYS = (Calendar.SUNDAY..Calendar.SATURDAY).toSet()
private val WORK_DAYS = (Calendar.MONDAY..Calendar.FRIDAY).toSet()

/** Minutes of the day for a new schedule (22:00–7:00, SPEC §3.4.2); "Sen" is Android's own (22:00–7:00 too). */
const val NEW_START = 22 * 60
const val SCHEDULE_END = 7 * 60
val EVERY_DAY: Set<Int> = ALL_DAYS
