package tools.tinybench.android.core.data

import java.math.BigInteger

/** Whole numbers of any size in base 2 to 36. */
object Radix {
    class Problem(val kind: Kind, val part: String = "", val base: Int = 0) : Exception("$kind $part $base") { enum class Kind { EMPTY, PREFIX, DIGIT, TOO_MANY_BITS, OUT_OF_RANGE } }
    private const val DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz"
    private val prefixes = mapOf("0x" to 16, "0b" to 2, "0o" to 8)

    fun read(text: String, base: Int): BigInteger {
        var left = text.lowercase().filterNot { it.isWhitespace() || it == '_' || it == ',' }
        val isNegative = left.startsWith('-')
        if (isNegative || left.startsWith('+')) left = left.drop(1)
        val prefix = left.take(2)
        // Only a prefix if its letter isn't a digit here: in base 16, 0b101 is the number 0xb101.
        prefixes[prefix]?.let { of ->
            if (of == base || DIGITS.indexOf(prefix[1]) >= base) {
                if (of != base) throw Problem(Problem.Kind.PREFIX, prefix, of)
                left = left.drop(2)
            }
        }
        if (left.isEmpty()) throw Problem(Problem.Kind.EMPTY)
        left.firstOrNull { DIGITS.indexOf(it) !in 0 until base }?.let { throw Problem(Problem.Kind.DIGIT, it.toString(), base) }
        return BigInteger(left, base).let { if (isNegative) it.negate() else it }
    }

    /** What fits in so many bits. */
    fun range(bits: Int, isSigned: Boolean): Pair<BigInteger, BigInteger> {
        val all = BigInteger.ONE.shiftLeft(if (isSigned) bits - 1 else bits)
        return (if (isSigned) all.negate() else BigInteger.ZERO) to all - BigInteger.ONE
    }

    /** As [read], for a number in so many bits. Digits that aren't decimal are the bits themselves, so with a sign, 0xff in 8 bits is -1. */
    fun read(text: String, base: Int, bits: Int, isSigned: Boolean): BigInteger {
        var value = read(text, base)
        if (bits == 0) return value
        if (base != 10 && value.signum() >= 0) {
            if (value > range(bits, false).second) throw Problem(Problem.Kind.TOO_MANY_BITS, "$bits")
            if (isSigned && value.testBit(bits - 1)) value -= BigInteger.ONE.shiftLeft(bits)
        }
        val (least, most) = range(bits, isSigned)
        if (value < least || value > most) throw Problem(Problem.Kind.OUT_OF_RANGE, "$value")
        return value
    }

    /** Below zero in so many bits, it is written as those bits. */
    fun write(value: BigInteger, base: Int, bits: Int = 0): String {
        if (bits == 0 || base == 10) return value.toString(base)
        val made = (if (value.signum() < 0) value + BigInteger.ONE.shiftLeft(bits) else value).toString(base)
        return made.padStart(when (base) { 2 -> bits; 16 -> bits / 4; else -> 0 }, '0')
    }

    /** With a gap after so many digits, counted from the end. */
    fun grouped(digits: String, by: Int, gap: String = " "): String {
        val sign = if (digits.startsWith('-')) "-" else ""
        return sign + digits.removePrefix("-").reversed().chunked(by).joinToString(gap.reversed()).reversed()
    }
}
