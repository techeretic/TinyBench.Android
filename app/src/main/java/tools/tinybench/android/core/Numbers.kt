package tools.tinybench.android.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/** Numbers as people type and read them, with a comma or a point. */
object Numbers {
    /**
     * Takes "1,234.5", "1.234,5", "1 234,5" and "12e3". Null if it isn't a number. One sign can be either, as in "1,234": then the
     * [locale] decides.
     */
    fun read(typed: String, locale: Locale): Double? {
        // Digits of other scripts, too.
        val text = typed.trim().map { if (it.isDigit()) '0' + it.digitToInt() else if (it.isWhitespace() || it == '\u00A0' || it == '\u202F') ' ' else if (it == '\u2019') '\'' else it }
            .joinToString("").replaceFirst(Regex("^\u2212"), "-").replace('\u066B', '.').replace("\u066C", "")
        val (sign, body, power) = (NUMBER.matchEntire(text) ?: return null).destructured
        if (body.none(Char::isDigit)) return null
        val signs = body.filter { it == '.' || it == ',' }
        val last = signs.lastOrNull()
        var isPoint = last != null
        if (signs.length > 1 && signs.all { it == last }) isPoint = false
        else if (signs.length == 1 && last != point(locale) && power.isEmpty() && THOUSAND.matches(body)) isPoint = false
        val at = if (isPoint) body.lastIndexOf(last!!) else body.length
        val whole = body.take(at); val rest = body.drop(at + 1)
        if (!(GROUPS.matches(whole) || INDIAN.matches(whole) || whole.all(Char::isDigit)) || !rest.all(Char::isDigit)) return null
        return "$sign${whole.filter(Char::isDigit).ifEmpty { "0" }}.${rest.ifEmpty { "0" }}$power".toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun point(locale: Locale): Char = DecimalFormatSymbols.getInstance(locale).decimalSeparator.let { if (it == ',') ',' else '.' }

    /** At most ten digits that count. [isPlain] leaves out the separators, for copying. */
    fun say(number: Double, locale: Locale, isPlain: Boolean = false): String {
        if (!number.isFinite()) return "–"
        if (number == 0.0) return "0"
        if (abs(number) !in 1e-6..<1e15) {
            val exact = BigDecimal(number).round(MathContext(7, RoundingMode.HALF_UP)).stripTrailingZeros()
            val digits = exact.unscaledValue().abs().toString()
            val power = digits.length - 1 - exact.scale()
            return (if (number < 0) "-" else "") + digits[0] + (if (digits.length > 1) point(locale) + digits.drop(1) else "") + "e" + (if (power < 0) "-" else "+") + abs(power)
        }
        val format = NumberFormat.getNumberInstance(locale) as DecimalFormat
        format.maximumFractionDigits = 10
        format.isGroupingUsed = !isPlain
        format.roundingMode = RoundingMode.HALF_UP
        return format.format(BigDecimal(number).round(MathContext(10, RoundingMode.HALF_UP)))
    }

    private val NUMBER = Regex("([+-]?)([\\d., ']+)((?:e[+-]?\\d+)?)", RegexOption.IGNORE_CASE)
    private val THOUSAND = Regex("[1-9]\\d{0,2}[.,]\\d{3}")
    /** Thousands, or the Indian 12,34,567, all with the same sign. */
    private val GROUPS = Regex("\\d{1,3}(?:([., '])\\d{3}(?:\\1\\d{3})*)?")
    private val INDIAN = Regex("\\d{1,2}([., '])(?:\\d{2}\\1)*\\d{3}")
}
