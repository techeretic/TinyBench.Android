package tools.tinybench.android

import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.DateMath
import tools.tinybench.android.core.FocusClock
import tools.tinybench.android.core.Invoice
import tools.tinybench.android.core.Measure
import tools.tinybench.android.core.Numbers
import tools.tinybench.android.core.ZoneTimes

class UtilityTest {
    @Test fun readsNumbersAsPeopleWriteThem() {
        for ((typed, number) in mapOf(
            "12,50" to 12.5, "1.234,56" to 1234.56, "1,234.56" to 1234.56, "1,234" to 1234.0, "1.234" to 1.234, "1,234,567" to 1234567.0, "12,34,567" to 1234567.0, "1 234,5" to 1234.5, "1’234.5" to 1234.5,
            ".5" to 0.5, "-3" to -3.0, "\u22123" to -3.0, "2e3" to 2000.0, " 7 " to 7.0, "0,123" to 0.123, "٣" to 3.0,
        )) assertEquals(typed, number, Numbers.read(typed, Locale.US)!!, 0.0)
        assertEquals(1.234, Numbers.read("1,234", Locale.GERMANY)!!, 0.0)
        assertEquals(1234.0, Numbers.read("1.234", Locale.GERMANY)!!, 0.0)
        for (typed in listOf("", "12x", "1,23,4", "--1", ".", "1e999", "1.2.3,4")) assertNull(typed, Numbers.read(typed, Locale.US))
    }

    @Test fun saysNumbers() {
        assertEquals("6.213711922", Numbers.say(10 / 1.609344, Locale.US))
        assertEquals("1,234,567.891", Numbers.say(1234567.891, Locale.US))
        assertEquals("1234567,891", Numbers.say(1234567.891, Locale.GERMANY, isPlain = true))
        assertEquals("1.234568e+20", Numbers.say(123456789012345678901.0, Locale.US))
        assertEquals("-1e-9", Numbers.say(-1e-9, Locale.US))
        assertEquals("0", Numbers.say(0.0, Locale.US))
        assertEquals("0.3", Numbers.say(0.1 + 0.2, Locale.US))
    }

    @Test fun convertsUnits() {
        fun convert(kind: Measure, value: Double, from: String, to: String) = Numbers.say(kind.unit(to).fromBase(kind.unit(from).toBase(value)), Locale.US)
        assertEquals("212", convert(Measure.TEMP, 100.0, "c", "f"))
        assertEquals("-40", convert(Measure.TEMP, -40.0, "f", "c"))
        assertEquals("0", convert(Measure.TEMP, 273.15, "k", "c"))
        assertEquals("2.204622622", convert(Measure.WEIGHT, 1.0, "kg", "lb"))
        assertEquals("953.6743164", convert(Measure.DATA, 1.0, "GB", "MiB"))
        assertEquals("100", convert(Measure.SPEED, 27.777777777777778, "ms", "kmh"))
        assertEquals("8", convert(Measure.DATA, 1.0, "B", "b"))
        for (kind in Measure.entries) {
            assertEquals(kind.units.size, kind.units.map { it.id }.toSet().size)
            for (unit in kind.units) assertEquals(5.0, unit.fromBase(unit.toBase(5.0)), 1e-9)
        }
    }

    private fun day(text: String) = LocalDate.parse(text)

    @Test fun countsDays() {
        fun span(start: String, end: String, countsEnd: Boolean = false) = DateMath.between(day(start), day(end), countsEnd)
        assertEquals(DateMath.Span(31, 31, 0, 1, 0, 22), span("2026-12-01", "2027-01-01").copy(working = 22))
        span("2024-01-31", "2024-03-01").let { assertEquals(listOf(30L, 1, 1), listOf(it.days, it.months.toLong(), it.restDays.toLong())) }
        span("2027-03-01", "2026-12-23").let { assertEquals(listOf(-68L, 68), listOf(it.days, it.counted)) }
        assertEquals(1L, span("2026-12-23", "2026-12-23", true).counted)
        assertEquals(1L, span("2026-12-23", "2026-12-23", true).working)
        assertEquals(5L, span("2026-12-21", "2026-12-28").working)
        assertEquals(26, span("2000-02-29", "2026-12-23").years)
    }

    @Test fun workingDaysAreTheSameOneByOne() {
        val random = Random(3)
        repeat(300) {
            val start = LocalDate.of(2026, 1, 1).plusDays(random.nextLong(400)); val end = start.plusDays(random.nextLong(60))
            val slowly = generateSequence(start) { it.plusDays(1) }.takeWhile { it < end }.count { it.dayOfWeek.value < 6 }
            assertEquals("$start $end", slowly.toLong(), DateMath.between(start, end, false).working)
            for (sign in listOf(1, -1)) {
                val count = random.nextLong(40)
                var now = start; var left = count
                while (left > 0) { now = now.plusDays(sign.toLong()); if (now.dayOfWeek.value < 6) left-- }
                assertEquals("$start $count", now, DateMath.plusWorking(start, count * sign))
            }
        }
    }

    @Test fun addsTime() {
        assertEquals(day("2027-02-28"), DateMath.plus(day("2027-01-31"), 0, 1, 0, 0))
        assertEquals(day("2025-02-28"), DateMath.plus(day("2024-02-29"), 1, 0, 0, 0))
        assertEquals(day("2026-11-23"), DateMath.plus(day("2026-12-23"), 0, 0, 0, -30))
        assertEquals(day("2027-01-06"), DateMath.plusWorking(day("2026-12-23"), 10))
    }

    @Test fun knowsTimesElsewhere() {
        val at = Instant.parse("2026-07-01T20:00:00Z")
        assertEquals("UTC+05:30", ZoneTimes.offset("Asia/Kolkata", at))
        assertEquals("UTC\u221204:00", ZoneTimes.offset("America/New_York", at))
        assertEquals("UTC\u221202:30", ZoneTimes.offset("America/St_Johns", at))
        assertEquals("UTC+00:00", ZoneTimes.offset("UTC", at))
        assertEquals(1, ZoneTimes.dayShift("America/New_York", "Asia/Tokyo", at))
        assertEquals(-1, ZoneTimes.dayShift("Asia/Tokyo", "America/New_York", at))
        assertEquals("Los Angeles", ZoneTimes.city("America/Los_Angeles"))
        assertTrue("Asia/Kolkata" in ZoneTimes.all && ZoneTimes.all.size > 300)
        assertEquals(listOf(true, false), listOf("Asia/Tokyo", "Nowhere/Else").map(ZoneTimes::isKnown))
    }

    @Test fun keepsTimeForWorkAndBreaks() {
        val plan = FocusClock.Plan()
        val minute = 60_000L
        var clock = FocusClock.new(plan)
        assertEquals("25:00", FocusClock.say(clock.left(0)))
        clock = clock.start(0)
        assertEquals("24:00", FocusClock.say(clock.left(minute)))
        clock = clock.pause(minute)
        assertEquals("24:00", FocusClock.say(clock.left(9 * minute)))
        clock = clock.start(9 * minute).caughtUp(plan, 33 * minute)
        assertEquals(listOf(FocusClock.Phase.SHORT, 1, false, 1), listOf(clock.phase, clock.done, clock.isRunning, clock.round(plan)))
        clock = clock.next(plan, 0, false)
        assertEquals(listOf(FocusClock.Phase.WORK, 2), listOf(clock.phase, clock.round(plan)))
        // Two hours away, with everything starting by itself: ten minutes of the long break are left.
        val by = plan.copy(startsNext = true)
        clock = FocusClock.new(by).start(0).caughtUp(by, 120 * minute)
        assertEquals(listOf(FocusClock.Phase.LONG, 4, 4, "10:00"), listOf(clock.phase, clock.done, clock.round(by), FocusClock.say(clock.left(120 * minute))))
        clock = clock.caughtUp(by, 130 * minute)
        assertEquals(listOf(FocusClock.Phase.WORK, 1, true), listOf(clock.phase, clock.round(by), clock.isRunning))
        assertEquals("1:30:05", FocusClock.say(5_404_001))
    }

    private fun invoice(currency: String, items: List<Pair<String, String>>, discount: String = "0", tax: String = "0", isPercent: Boolean = true) = Invoice(
        "INV-0041", day("2026-12-01"), null, currency, Invoice.Party(), Invoice.Party(), items.map { Invoice.Item("x", it.first.toBigDecimal(), it.second.toBigDecimal()) },
        taxRate = tax.toBigDecimal(), discount = discount.toBigDecimal(), isDiscountPercent = isPercent,
    )

    @Test fun addsUpInvoices() {
        invoice("USD", listOf("3" to "120.5", "1" to "99.99"), "10", "20").let {
            assertEquals(listOf("461.49", "46.15", "83.07", "498.41"), it.totals().run { listOf(subtotal, discount, tax, total) }.map { one -> one.toPlainString() })
            assertEquals("$498.41", it.money(it.totals().total, Locale.US))
        }
        assertEquals("30000", invoice("JPY", List(30) { "1" to "1000.4" }).totals().total.toPlainString())
        assertEquals("1.01", invoice("USD", listOf("1" to "1.005")).totals().total.toPlainString())
        assertEquals("0.00", invoice("USD", listOf("1" to "5"), "9", isPercent = false).totals().total.toPlainString())
        assertEquals("$0.0025", invoice("USD", emptyList()).money("0.0025".toBigDecimal(), Locale.US))
        assertEquals(listOf("INV-0010", "2026-100", "ABC-2", "INV-0001", "A9-10b"), listOf("INV-0009", "2026-099", "ABC", "", "A9-09b").map(Invoice::next))
    }
}
