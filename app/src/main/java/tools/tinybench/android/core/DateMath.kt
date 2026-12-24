package tools.tinybench.android.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Time between days, and days from others. Monday to Friday are working days, whatever the holidays. */
object DateMath {
    /** [days] is below 0 if the end is before the start. The rest counts the end too if asked to. */
    data class Span(val days: Long, val counted: Long, val years: Int, val months: Int, val restDays: Int, val working: Long)

    fun between(start: LocalDate, end: LocalDate, countsEnd: Boolean): Span {
        val (first, last) = if (start <= end) start to end else end to start
        val days = ChronoUnit.DAYS.between(start, end)
        // Whole months from the first day, so 31 January and one month is the last of February.
        var months = ((last.year - first.year) * 12L + last.monthValue - first.monthValue)
        if (first.plusMonths(months) > last) months--
        val counted = abs(days) + if (countsEnd) 1 else 0
        return Span(days, counted, (months / 12).toInt(), (months % 12).toInt(), ChronoUnit.DAYS.between(first.plusMonths(months), last).toInt(), working(first, counted))
    }

    private fun working(first: LocalDate, days: Long): Long = days / 7 * 5 + (0 until days % 7).count { isWorking(first.plusDays(it)) }
    private fun isWorking(day: LocalDate) = day.dayOfWeek != DayOfWeek.SATURDAY && day.dayOfWeek != DayOfWeek.SUNDAY

    /** Below 0 goes back. Years and months come first, and a day the month doesn't have becomes its last. */
    fun plus(day: LocalDate, years: Long, months: Long, weeks: Long, days: Long): LocalDate = day.plusMonths(years * 12 + months).plusDays(weeks * 7 + days)

    fun plusWorking(day: LocalDate, days: Long): LocalDate {
        // Whole weeks at once, and then day by day.
        var now = day
        val step = if (days < 0) -1L else 1L
        var left = abs(days)
        // From a weekend, the first step lands on a working day.
        while (left > 0 && (left % 5 != 0L || !isWorking(now))) { now = now.plusDays(step); if (isWorking(now)) left-- }
        return now.plusWeeks(left / 5 * step)
    }
}
