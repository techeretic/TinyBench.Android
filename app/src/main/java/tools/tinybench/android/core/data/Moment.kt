package tools.tinybench.android.core.data

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import kotlin.math.abs

/** A moment that is typed as a number or a date. [unit] is what a number counted. */
class Moment private constructor(val at: Instant, val unit: Unit?) {
    enum class Unit { SECONDS, MILLISECONDS, MICROSECONDS, NANOSECONDS }
    class Problem(val isTooFar: Boolean) : Exception()

    companion object {
        /** As far as a date in JavaScript goes. */
        private const val FARTHEST = 8.64e15

        fun read(text: String, zone: ZoneId = ZoneId.systemDefault()): Moment {
            val plain = text.trim()
            if (Regex("-?\\d+(\\.\\d+)?").matches(plain)) {
                val number = plain.toBigDecimal()
                val size = abs(plain.toDouble())
                val (unit, shift) = when { size < 1e11 -> Unit.SECONDS to 0; size < 1e14 -> Unit.MILLISECONDS to 3; size < 1e17 -> Unit.MICROSECONDS to 6; else -> Unit.NANOSECONDS to 9 }
                val nanos = number.movePointLeft(shift).movePointRight(9).toBigInteger()
                if (abs(nanos.toDouble() / 1e6) > FARTHEST) throw Problem(true)
                val (seconds, rest) = nanos.divideAndRemainder(1_000_000_000.toBigInteger())
                return Moment(Instant.ofEpochSecond(seconds.toLong(), rest.toLong()), unit)
            }
            return Moment(try { date(plain, zone) } catch (_: DateTimeException) { null } ?: throw Problem(false), null)
        }

        private val days = listOf("d MMM uuuu", "d MMMM uuuu", "MMM d uuuu", "MMMM d uuuu", "M/d/uuuu", "uuuu/M/d", "MMM d, uuuu", "MMMM d, uuuu")
            .map { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.ENGLISH) }

        /** "14:30:05", "2:30 PM" or "2 pm" */
        private fun clock(text: String): LocalTime {
            val numbers = Regex("\\d+").findAll(text).map { it.value.toInt() }.toList()
            val half = text.trimEnd().takeLast(2).lowercase()
            val hour = if (half == "am" || half == "pm") { if (numbers[0] !in 1..12) throw DateTimeException(text); numbers[0] % 12 + (if (half == "pm") 12 else 0) } else numbers[0]
            return LocalTime.of(hour, numbers.getOrElse(1) { 0 }, numbers.getOrElse(2) { 0 })
        }

        private fun date(text: String, zone: ZoneId): Instant? {
            // A day alone is in UTC, as the standard for the web has it. With a time but no zone, it is this device's.
            Regex("(\\d{4}-\\d{2}-\\d{2})(?:[T ]\\s*(\\d{1,2}:\\d{2}(?::\\d{2}(?:[.,]\\d{1,9})?)?)\\s*(Z|UTC|GMT|[+-]\\d{2}(?::?\\d{2})?)?)?", RegexOption.IGNORE_CASE).matchEntire(text)?.let { found ->
                val (day, time, offset) = found.destructured
                val date = LocalDate.parse(day)
                if (time.isEmpty()) return date.atStartOfDay(ZoneOffset.UTC).toInstant()
                val there = date.atTime(LocalTime.parse(time.replace(',', '.').padStart(if (time.indexOf(':') == 1) time.length + 1 else 0, '0')))
                return if (offset.isEmpty()) there.atZone(zone).toInstant() else there.toInstant(if (offset[0].isLetter()) ZoneOffset.UTC else ZoneOffset.of(offset))
            }
            try { return OffsetDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() } catch (_: DateTimeException) { }
            // "Thu, 3 Dec 2026 14:30:00 GMT", "Dec 3, 2026, 2:30 PM" and the like.
            val plain = text.replace(Regex("^(mon|tue|wed|thu|fri|sat|sun)[a-z]*,?\\s+", RegexOption.IGNORE_CASE), "").replace(Regex("\\s+"), " ")
            val offset = Regex("\\s*(?:\\b(Z|UTC|GMT)|(?:UTC|GMT)?([+-]\\d{2}:?\\d{2}))$", RegexOption.IGNORE_CASE).find(plain)
            val local = if (offset != null) plain.substring(0, offset.range.first) else plain
            val at = Regex(",? (?:at )?(\\d{1,2}(?::\\d{2}){0,2} ?(?:[ap]m)?)$", RegexOption.IGNORE_CASE).find(local)?.takeIf { ':' in it.value || it.value.endsWith("m", ignoreCase = true) }
            val time = at?.let { clock(it.groupValues[1]) } ?: LocalTime.MIDNIGHT
            val words = (if (at != null) local.substring(0, at.range.first) else local).trim()
            val day = days.firstNotNullOfOrNull { try { LocalDate.parse(words, it) } catch (_: DateTimeException) { null } } ?: return null
            val there: LocalDateTime = day.atTime(time)
            return if (offset == null) there.atZone(zone).toInstant() else there.toInstant(offset.groupValues[2].takeIf { it.isNotEmpty() }?.let(ZoneOffset::of) ?: ZoneOffset.UTC)
        }
    }
}
