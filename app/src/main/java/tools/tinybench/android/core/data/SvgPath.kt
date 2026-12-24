package tools.tinybench.android.core.data

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/** The line of an SVG path: read, and written as short as it can be. */
object SvgPath {
    /** One step, with places from the corner of the picture. [kind] is one of M L C Q A Z, with all that is needed to draw it. */
    class Step(val kind: Char, val numbers: DoubleArray) { val x get() = numbers[numbers.size - 2]; val y get() = numbers[numbers.size - 1] }

    private val COUNTS = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'S' to 4, 'Q' to 4, 'T' to 2, 'A' to 7, 'Z' to 0)
    private val NUMBER = Regex("""[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""")

    /** Null if it is damaged. Such a path is drawn up to the damage, which nobody should make worse. */
    fun read(text: String, goOn: () -> Unit = {}): List<Step>? {
        val steps = mutableListOf<Step>()
        var at = 0
        var x = 0.0; var y = 0.0; var startX = 0.0; var startY = 0.0
        // Where a smooth curve gets its first handle from.
        var handle: DoubleArray? = null; var before = ' '
        fun skip() { while (at < text.length && (Xml.isSpace(text[at]) || text[at] == ',')) at++ }
        while (true) {
            skip()
            if (at >= text.length) return steps
            val letter = text[at++]
            val kind = letter.uppercaseChar()
            val count = COUNTS[kind] ?: return null
            if (steps.isEmpty() && kind != 'M') return null
            val isRelative = letter.isLowerCase()
            if (kind == 'Z') { steps += Step('Z', doubleArrayOf(startX, startY)); x = startX; y = startY; before = 'Z'; continue }
            var isFirst = true
            while (true) {
                goOn()
                skip()
                if (!isFirst && (at >= text.length || text[at] in 'a'..'z' || text[at] in 'A'..'Z')) break
                val given = DoubleArray(count)
                for (index in 0 until count) {
                    skip()
                    if (kind == 'A' && index in 3..4) { given[index] = when (text.getOrNull(at++)) { '0' -> 0.0; '1' -> 1.0; else -> return null }; continue }
                    val found = NUMBER.matchAt(text, at) ?: return null
                    given[index] = found.value.toDouble().takeIf { it.isFinite() } ?: return null
                    at = found.range.last + 1
                }
                val dx = if (isRelative) x else 0.0; val dy = if (isRelative) y else 0.0
                fun moved(from: Int) = DoubleArray(count - from) { given[it + from] + if (it % 2 == 0) dx else dy }
                val step = when (kind) {
                    'M' -> Step(if (isFirst) 'M' else 'L', moved(0))
                    'L' -> Step('L', moved(0))
                    'H' -> Step('L', doubleArrayOf(given[0] + dx, y))
                    'V' -> Step('L', doubleArrayOf(x, given[0] + dy))
                    'C' -> Step('C', moved(0))
                    'S' -> { val from = handle.takeIf { before == 'C' }; Step('C', doubleArrayOf(from?.let { 2 * x - it[0] } ?: x, from?.let { 2 * y - it[1] } ?: y) + moved(0)) }
                    'Q' -> Step('Q', moved(0))
                    'T' -> { val from = handle.takeIf { before == 'Q' }; Step('Q', doubleArrayOf(from?.let { 2 * x - it[0] } ?: x, from?.let { 2 * y - it[1] } ?: y) + moved(0)) }
                    else -> Step('A', given.copyOf(5) + moved(5))
                }
                handle = when (step.kind) { 'C' -> doubleArrayOf(step.numbers[2], step.numbers[3]); 'Q' -> doubleArrayOf(step.numbers[0], step.numbers[1]); else -> null }
                before = step.kind
                x = step.x; y = step.y
                if (step.kind == 'M') { startX = x; startY = y }
                steps += step
                isFirst = false
            }
        }
    }

    fun rounded(value: Double, places: Int): Double = if (abs(value) >= 1e12) value else BigDecimal(value).setScale(places, RoundingMode.HALF_UP).toDouble()

    /** As short as it can be: ".5", "-3". */
    fun short(value: Double, places: Int): String {
        if (abs(value) >= 1e12) return value.toString()
        val plain = BigDecimal(value).setScale(places, RoundingMode.HALF_UP).stripTrailingZeros()
        if (plain.signum() == 0) return "0"
        val written = plain.toPlainString()
        return if (written.startsWith("0.")) written.drop(1) else if (written.startsWith("-0.")) "-" + written.drop(2) else written
    }

    /** With a space only where two numbers would run together. */
    fun joined(numbers: List<String>): String {
        val made = StringBuilder()
        for ((index, number) in numbers.withIndex()) {
            if (index > 0 && needsSpace(numbers[index - 1], number)) made.append(' ')
            made.append(number)
        }
        return made.toString()
    }
    private fun needsSpace(before: String, next: String) = next[0] != '-' && !(next[0] == '.' && '.' in before)

    /** [isPlain] is for a path without a line of its own or signs on its corners, of which steps without a length can go. */
    fun write(steps: List<Step>, places: Int, isPlain: Boolean, hasMarkers: Boolean, goOn: () -> Unit = {}): String {
        val made = StringBuilder()
        val unit = 10.0.pow(-places)
        // Where the pen really is after rounding, so that small mistakes don't add up.
        var x = 0.0; var y = 0.0; var startX = 0.0; var startY = 0.0
        var letter = ' '; var last = ""
        var handle: Pair<Double, Double>? = null; var handleOf = ' '
        fun put(sign: Char, numbers: List<String>) {
            // After a move, numbers alone are a line.
            val isSame = sign == letter && sign !in "MmZz" || (letter == 'M' && sign == 'L') || (letter == 'm' && sign == 'l')
            val text = joined(numbers)
            if (!isSame) made.append(sign) else if (needsSpace(last, numbers[0])) made.append(' ')
            made.append(text)
            letter = sign; last = numbers.lastOrNull().orEmpty()
        }
        for ((index, step) in steps.withIndex()) {
            goOn()
            if (step.kind == 'Z') {
                if (letter != 'z') { made.append('z'); letter = 'z'; last = "" }
                x = startX; y = startY; handle = null; handleOf = ' '
                continue
            }
            val next = steps.getOrNull(index + 1)
            // Only the last of some moves counts.
            if (step.kind == 'M' && (next == null || next.kind == 'M') && isPlain && steps.any { it.kind != 'M' }) continue
            var kind = step.kind
            var numbers = step.numbers
            if (kind == 'C' && isStraight(x, y, numbers, unit / 2)) { kind = 'L'; numbers = doubleArrayOf(step.x, step.y) }
            if (kind == 'A' && (numbers[0] == 0.0 || numbers[1] == 0.0)) { kind = 'L'; numbers = doubleArrayOf(step.x, step.y) }
            val fromX = x; val fromY = y; val handleBefore = handle.takeIf { handleOf == kind }
            fun absolute(from: Int = 0) = numbers.drop(from).map { short(it, places) }
            fun relative(from: Int = 0) = numbers.drop(from).mapIndexed { at, it -> short(it - if (at % 2 == 0) fromX else fromY, places) }
            val endX = rounded(step.x, places); val endY = rounded(step.y, places)
            val stepX = rounded(step.x - fromX, places); val stepY = rounded(step.y - fromY, places)
            if (kind == 'L' && !hasMarkers) {
                if (stepX == 0.0 && stepY == 0.0 && isPlain) continue
                // Closing the shape draws this line too.
                if (next?.kind == 'Z' && abs(step.x - startX) < unit / 2 && abs(step.y - startY) < unit / 2 && steps[index - 1].kind != 'M') continue
            }
            val ways = when (kind) {
                'M' -> listOf('M' to absolute(), 'm' to relative())
                'L' -> if (stepY == 0.0) listOf('H' to listOf(short(step.x, places)), 'h' to listOf(short(step.x - fromX, places)))
                else if (stepX == 0.0) listOf('V' to listOf(short(step.y, places)), 'v' to listOf(short(step.y - fromY, places)))
                else listOf('L' to absolute(), 'l' to relative())
                'C', 'Q' -> {
                    val from = handleBefore
                    val smoothX = from?.let { 2 * fromX - it.first } ?: fromX; val smoothY = from?.let { 2 * fromY - it.second } ?: fromY
                    val isSmooth = abs(numbers[0] - smoothX) < unit / 2 && abs(numbers[1] - smoothY) < unit / 2
                    val (long, brief) = if (kind == 'C') "Cc" to "Ss" else "Qq" to "Tt"
                    if (isSmooth) listOf(brief[0] to absolute(2), brief[1] to relative(2)) else listOf(long[0] to absolute(), long[1] to relative())
                }
                else -> {
                    val shape = listOf(short(numbers[0], places), short(numbers[1], places), short(numbers[2], places), if (numbers[3] != 0.0) "1" else "0", if (numbers[4] != 0.0) "1" else "0")
                    listOf('A' to shape + absolute(5), 'a' to shape + relative(5))
                }
            }
            // The first is always written from the corner of the picture, as both ways are the same.
            val isFirst = made.isEmpty()
            val (sign, chosen) = if (isFirst) ways[0] else ways.minBy { (sign, numbers) ->
                joined(numbers).length + if (sign == letter || (letter == 'M' && sign == 'L') || (letter == 'm' && sign == 'l')) (if (needsSpace(last, numbers[0])) 1 else 0) else 1
            }
            val isRelative = sign.isLowerCase()
            put(sign, chosen)
            x = when { sign == 'V' || sign == 'v' -> fromX; isRelative -> fromX + stepX; else -> endX }
            y = when { sign == 'H' || sign == 'h' -> fromY; isRelative -> fromY + stepY; else -> endY }
            handle = null; handleOf = kind
            if (kind == 'C' || kind == 'Q') {
                val at = if (kind == 'C') 2 else 0
                handle = if (sign == 'T' || sign == 't') (2 * fromX - (handleBefore?.first ?: fromX)) to (2 * fromY - (handleBefore?.second ?: fromY))
                else if (isRelative) (fromX + rounded(numbers[at] - fromX, places)) to (fromY + rounded(numbers[at + 1] - fromY, places))
                else rounded(numbers[at], places) to rounded(numbers[at + 1], places)
            }
            if (kind == 'M') { startX = x; startY = y }
        }
        return made.toString()
    }

    /** Both handles are on the line between the ends. */
    private fun isStraight(x: Double, y: Double, curve: DoubleArray, near: Double): Boolean {
        val dx = curve[4] - x; val dy = curve[5] - y
        val length = hypot(dx, dy)
        if (length < near) return false
        return listOf(0, 2).all { at ->
            val px = curve[at] - x; val py = curve[at + 1] - y
            abs(px * dy - py * dx) / length < near / 5 && (px * dx + py * dy) / length in 0.0..length
        }
    }

    /** What it covers at most: left, top, right, bottom. */
    fun bounds(steps: List<Step>): DoubleArray {
        val all = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
        fun add(x: Double, y: Double, more: Double = 0.0) { all[0] = minOf(all[0], x - more); all[1] = minOf(all[1], y - more); all[2] = maxOf(all[2], x + more); all[3] = maxOf(all[3], y + more) }
        var x = 0.0; var y = 0.0
        for (step in steps) {
            if (step.kind == 'A') { val far = 2 * maxOf(abs(step.numbers[0]), abs(step.numbers[1]), hypot(step.x - x, step.y - y)); add(x, y, far); add(step.x, step.y, far) }
            else for (at in step.numbers.indices step 2) add(step.numbers[at], step.numbers[at + 1])
            x = step.x; y = step.y
        }
        return all
    }
}
