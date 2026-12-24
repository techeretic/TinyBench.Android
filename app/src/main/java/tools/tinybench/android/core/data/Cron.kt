package tools.tinybench.android.core.data

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** When a cron job runs. */
class Cron private constructor(val parts: List<String>, val fields: List<Field>) {
    enum class Part(val range: IntRange, val names: List<String> = emptyList()) {
        MINUTE(0..59), HOUR(0..23), DAY(1..31), MONTH(1..12, listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")),
        /** Sunday is 0, and also 7. */
        WEEKDAY(0..7, listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")),
    }

    class Problem(val kind: Kind, val part: Part? = null, val found: String = "") : Exception("$kind $part $found") { enum class Kind { COUNT, VALUE, STEP, BACKWARDS } }

    /** One of the things between commas. [step] is 1 if there is none. */
    class Piece(val from: Int, val to: Int, val step: Int, val isAll: Boolean, val hasStep: Boolean)
    class Field(val part: Part, val pieces: List<Piece>) {
        val values = pieces.flatMap { it.from..it.to step it.step }.map { if (part == Part.WEEKDAY && it == 7) 0 else it }.toSortedSet()
        /** Not set at all, so only the other of the two days counts. */
        val isStar = pieces.size == 1 && pieces[0].isAll && !pieces[0].hasStep
    }

    private val minutes get() = fields[0].values
    private val hours get() = fields[1].values
    val days get() = fields[2]
    val weekdays get() = fields[4]

    private fun runsOn(day: LocalDate): Boolean {
        if (day.monthValue !in fields[3].values) return false
        val isDay = day.dayOfMonth in days.values; val isWeekday = day.dayOfWeek.value % 7 in weekdays.values
        return when { days.isStar && weekdays.isStar -> true; days.isStar -> isWeekday; weekdays.isStar -> isDay; else -> isDay || isWeekday }
    }

    /** The next times after [from]. None within so many years means never: a leap day can be eight years away. */
    fun next(from: ZonedDateTime, count: Int, zone: ZoneId = from.zone): List<ZonedDateTime> {
        val made = mutableListOf<ZonedDateTime>()
        val start = from.withZoneSameInstant(zone).truncatedTo(ChronoUnit.MINUTES)
        var day = start.toLocalDate()
        val end = day.plusYears(29)
        while (made.size < count && day < end) {
            if (runsOn(day)) for (hour in hours) for (minute in minutes) {
                val at = day.atTime(hour, minute).atZone(zone)
                // Skipped when the clocks go forward: that time isn't there that day.
                if (at.hour != hour || at <= start || made.size == count) continue
                made += at
            }
            day = if (day.monthValue in fields[3].values) day.plusDays(1) else day.plusMonths(1).withDayOfMonth(1)
        }
        return made
    }

    companion object {
        private val shortcuts = mapOf(
            "@yearly" to "0 0 1 1 *", "@annually" to "0 0 1 1 *", "@monthly" to "0 0 1 * *", "@weekly" to "0 0 * * 0", "@daily" to "0 0 * * *", "@midnight" to "0 0 * * *", "@hourly" to "0 * * * *",
        )

        fun read(text: String): Cron {
            val parts = (shortcuts[text.trim().lowercase()] ?: text.trim()).split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.size != 5) throw Problem(Problem.Kind.COUNT, found = "${parts.size}")
            return Cron(parts, parts.mapIndexed { index, it -> field(it, Part.entries[index]) })
        }

        private fun field(text: String, part: Part): Field {
            fun number(word: String): Int {
                val name = part.names.indexOf(word.uppercase())
                val value = if (name >= 0) name + part.range.first else word.takeIf { it.isNotEmpty() && it.length < 4 && it.all { sign -> sign in '0'..'9' } }?.toInt()
                return value?.takeIf { it in part.range } ?: throw Problem(Problem.Kind.VALUE, part, word)
            }
            return Field(part, text.split(',').map { piece ->
                val range = piece.substringBefore('/')
                val steps = piece.substringAfter('/', "").takeIf { '/' in piece }
                val step = if (steps == null) 1 else steps.toIntOrNull()?.takeIf { it > 0 } ?: throw Problem(Problem.Kind.STEP, part, steps)
                // The last weekday is Saturday: 7 is Sunday again.
                val last = if (part == Part.WEEKDAY) 6 else part.range.last
                when {
                    range == "*" -> Piece(part.range.first, last, step, true, steps != null)
                    '-' in range -> {
                        val from = number(range.substringBefore('-')); val to = number(range.substringAfter('-'))
                        if (from > to) throw Problem(Problem.Kind.BACKWARDS, part, range)
                        Piece(from, to, step, false, steps != null)
                    }
                    else -> number(range).let { Piece(it, if (steps == null) it else maxOf(last, it), step, false, steps != null) }
                }
            })
        }
    }
}
