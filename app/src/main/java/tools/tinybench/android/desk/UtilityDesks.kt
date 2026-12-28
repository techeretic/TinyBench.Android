package tools.tinybench.android.desk

import android.content.res.Resources
import androidx.compose.ui.text.input.KeyboardType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import tools.tinybench.android.R
import tools.tinybench.android.core.DateMath
import tools.tinybench.android.core.Measure
import tools.tinybench.android.core.MeasureUnit
import tools.tinybench.android.core.Numbers
import tools.tinybench.android.core.ZoneTimes
import tools.tinybench.android.ui.ZonePlanner
import tools.tinybench.android.ui.ZoneRows

object UnitConverter : Desk() {
    private val measure = Choice("measure", R.string.measure, Measure.entries, Measure.LENGTH) { getString(it.title) }
    private val value = Line("value", R.string.value, "10", suggests = KeyboardType.Decimal)
    // Each kind keeps its own two units.
    private val from = Measure.entries.associateWith { Choice("from-${it.name}", R.string.from, it.units, it.first, isList = true) { unit -> getString(unit.title) } }
    private val to = Measure.entries.associateWith { Choice("to-${it.name}", R.string.to, it.units, it.second, isList = true) { unit -> getString(unit.title) } }

    override fun parts(answers: Answers): List<Part> {
        val (from, to) = from.getValue(answers[measure]) to to.getValue(answers[measure])
        return listOf(measure, value, from, to, Act("swap", R.string.swap_units, R.drawable.ic_swap) { it.with(from, it[to]).with(to, it[from]) })
    }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val kind = answers[measure]
        val (from, to) = answers[from.getValue(kind)] to answers[to.getValue(kind)]
        val typed = answers[value]
        val number = Numbers.read(typed, work.locale) ?: return Made(listOf(if (typed.isBlank()) Block.Note(say.getString(R.string.type_a_number)) else Block.Trouble(say.getString(R.string.not_a_number))))
        val base = from.toBase(number)
        fun name(unit: MeasureUnit) = say.getString(unit.title)
        val result = Numbers.say(to.fromBase(base), work.locale)
        val rows = kind.units.map { Block.Row(name(it), Numbers.say(it.fromBase(base), work.locale), it.id) }
        return Made(
            listOf(Block.Big(listOf(name(to) to result)), Block.Rows(say.getString(R.string.in_every_unit, typed.trim(), name(from).replaceFirstChar { it.lowercase(work.locale) }), rows, canCopy = true)),
            words = Numbers.say(to.fromBase(base), work.locale, isPlain = true), fact = "$result ${name(to)}",
        )
    }
}

object DateCalculator : Desk() {
    private enum class Way { BETWEEN, ADD }
    private val way = Choice("way", R.string.what_to_do, Way.entries, Way.BETWEEN) { getString(if (it == Way.BETWEEN) R.string.days_between else R.string.add_or_subtract) }
    private val start = Day("start", R.string.start_date)
    private val end = Day("end", R.string.end_date) { LocalDate.of(LocalDate.now().year, 12, 31) }
    private val countsEnd = Switch("counts-end", R.string.include_end)
    private val isBack = Choice("back", R.string.direction, listOf(false, true), false) { getString(if (it) R.string.subtract else R.string.add) }
    private val working = Switch("working", R.string.working_only)
    private val years = Line("years", R.string.years, "0", suggests = KeyboardType.Number)
    private val months = Line("months", R.string.months, "0", suggests = KeyboardType.Number)
    private val weeks = Line("weeks", R.string.weeks, "0", suggests = KeyboardType.Number)
    private val days = Line("days", R.string.days, "30", suggests = KeyboardType.Number)
    /** About 10,000 years. */
    private val most = mapOf(years to 10_000L, months to 120_000L, weeks to 520_000L, days to 3_650_000L)

    override fun parts(answers: Answers): List<Part> =
        if (answers[way] == Way.BETWEEN) listOf(way, start, end, Act("swap", R.string.swap_dates, R.drawable.ic_swap) { it.with(start, it[end]).with(end, it[start]) }, countsEnd)
        else listOf(way, start, isBack) + (if (answers[working]) listOf(weeks, days) else listOf(years, months, weeks, days)) + working

    override fun make(answers: Answers, work: Work) = if (answers[way] == Way.BETWEEN) between(answers, work) else added(answers, work)

    private fun full(work: Work) = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(work.locale)
    private fun Resources.count(plural: Int, count: Long, locale: Locale) = getQuantityString(plural, count.coerceAtMost(1000).toInt(), Numbers.say(count.toDouble(), locale))

    private fun between(answers: Answers, work: Work): Made {
        val say = work.say
        val span = DateMath.between(answers[start], answers[end], answers[countsEnd])
        fun count(plural: Int, count: Long) = say.count(plural, count, work.locale)
        val calendar = listOfNotNull(
            span.years.takeIf { it > 0 }?.let { count(R.plurals.years_count, it.toLong()) }, span.months.takeIf { it > 0 }?.let { count(R.plurals.months_count, it.toLong()) }, count(R.plurals.days_count, span.restDays.toLong()),
        ).joinToString(", ")
        val fact = say.getString(if (span.days < 0) R.string.days_before else if (span.counted == 0L) R.string.same_day else R.string.days_apart, count(R.plurals.days_count, span.counted))
        val rows = listOf(
            Block.Row(say.getString(R.string.calendar), calendar, "calendar"),
            Block.Row(say.getString(R.string.weeks), "${count(R.plurals.weeks_count, span.counted / 7)}, ${count(R.plurals.days_count, span.counted % 7)}", "weeks"),
            Block.Row(say.getString(R.string.working_days), Numbers.say(span.working.toDouble(), work.locale), "working"),
            Block.Row(say.getString(R.string.hours), Numbers.say(span.counted * 24.0, work.locale), "hours"),
        )
        return Made(
            listOf(
                Block.Big(listOf(say.getString(if (span.days < 0) R.string.end_is_before else if (span.counted == 0L) R.string.end_is_same else R.string.apart) to count(R.plurals.days_count, span.counted))),
                Block.Rows(null, rows, "${answers[start].format(full(work))} → ${answers[end].format(full(work))}. ${say.getString(R.string.holidays_count)}"),
            ),
            words = (listOf(fact) + rows.map { "${it.name}: ${it.value}" }).joinToString("\n"), fact = fact,
        )
    }

    private fun added(answers: Answers, work: Work): Made {
        val say = work.say
        val isWorking = answers[working]
        val amounts = (if (isWorking) listOf(weeks, days) else most.keys.toList()).associateWith { field ->
            val typed = answers[field].trim().ifEmpty { "0" }
            typed.toLongOrNull()?.takeIf { it in 0..most.getValue(field) } ?: return Made(listOf(Block.Trouble(say.getString(R.string.whole_number_up_to, say.getString(field.label), Numbers.say(most.getValue(field).toDouble(), work.locale)))))
        }
        val sign = if (answers[isBack]) -1 else 1
        fun amount(field: Line) = (amounts[field] ?: 0) * sign
        val from = answers[start]
        val day = if (isWorking) DateMath.plusWorking(from, amount(weeks) * 5 + amount(days)) else DateMath.plus(from, amount(years), amount(months), amount(weeks), amount(days))
        val apart = say.count(R.plurals.calendar_days, abs(ChronoUnit.DAYS.between(from, day)), work.locale)
        val text = day.format(full(work))
        return Made(
            listOf(
                Block.Rows(say.getString(R.string.result), listOf(Block.Row(say.getString(R.string.date), text, "date"), Block.Row(say.getString(R.string.as_iso), "$day", "iso")), canCopy = true),
                Block.Note(say.getString(if (sign > 0) R.string.after_start else R.string.before_start, apart) + if (isWorking) " ${say.getString(R.string.skips_weekends)}" else ""),
            ),
            words = text, fact = text,
        )
    }
}

object TimeZones : Desk() {
    private val own get() = ZoneId.systemDefault().id
    private val day = Day("day", R.string.date)
    private val time = Clock("time", R.string.time) { LocalTime.now().truncatedTo(ChronoUnit.HOURS) }
    private val from = object {
        // The device can move to another zone while the app is open.
        val field get() = Choice("zone", R.string.in_time_zone, (ZoneTimes.all + own).distinct(), own, isList = true) { zone -> "${tools.tinybench.android.job.Cities.name(zone, configuration.locales[0])} · $zone" }
    }
    /** The cities to compare. Null stands for the usual ones. */
    private object Cities : Hidden<List<String>?>("cities", null)
    private fun cities(answers: Answers) = answers[Cities] ?: ZoneTimes.usual(own)
    private val added get() = Choice("add-city", R.string.add_a_city, listOf("") + ZoneTimes.all, "", isList = true) { zone -> if (zone.isEmpty()) getString(R.string.choose) else "${tools.tinybench.android.job.Cities.name(zone, configuration.locales[0])} · $zone" }

    /** Everything the views need. */
    class Shown(val at: Instant, val from: String, val cities: List<String>, val midnight: Instant)

    override fun parts(answers: Answers) = listOf(
        day, time, from.field,
        Act("now", R.string.now, R.drawable.ic_again) { it.with(day, LocalDate.now()).with(time, LocalTime.now().truncatedTo(ChronoUnit.MINUTES)).with(from.field, own) },
        added,
    )

    override fun toKeep(answers: Answers) = cities(answers).joinToString("\n")
    override fun fromKept(text: String) = text.lines().filter(ZoneTimes::isKnown).let { if (it.isEmpty() || it == ZoneTimes.usual(own)) Answers() else Answers().with(Cities, it) }
    /** A city someone chose goes to the list, and the choice is open for another one. */
    override fun settled(answers: Answers) = answers[added].let { new -> if (new.isEmpty()) answers else answers.with(Cities, (cities(answers) + new).distinct()).with(added, "") }

    fun choose(job: DeskJob, zone: String) = job.change { answers ->
        // The moment stays the same: only the words for it change.
        val now = moment(answers).atZone(ZoneId.of(zone))
        answers.with(from.field, zone).with(day, now.toLocalDate()).with(time, now.toLocalTime())
    }
    fun remove(job: DeskJob, zone: String) = job.change { it.with(Cities, cities(it) - zone) }
    fun chooseHour(job: DeskJob, at: Instant) = job.change { answers -> at.atZone(ZoneId.of(answers[from.field])).let { answers.with(day, it.toLocalDate()).with(time, it.toLocalTime()) } }
    private fun moment(answers: Answers) = answers[day].atTime(answers[time]).atZone(ZoneId.of(answers[from.field])).toInstant()

    override fun make(answers: Answers, work: Work): Made {
        val zone = answers[from.field]
        val at = moment(answers)
        val shown = Shown(at, zone, cities(answers), answers[day].atStartOfDay(ZoneId.of(zone)).toInstant())
        val lines = shown.cities.map { "${tools.tinybench.android.job.Cities.name(it, work.locale)}: ${at.atZone(ZoneId.of(it)).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(work.locale))} (${ZoneTimes.offset(it, at)})" }
        return Made(listOf(Block.Drawn { ZoneRows(it, shown) }, Block.Drawn { ZonePlanner(it, shown) }), words = lines.joinToString("\n").ifEmpty { null })
    }
}
