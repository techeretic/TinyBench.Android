package tools.tinybench.android.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** A QR code, as in ISO/IEC 18004: the smallest one that holds a text. */
class QrCode private constructor(val version: Int, val level: Level, private val data: IntArray, mask: Int?) {
    /** How much of the code can be missing: about 7, 15, 25 and 30 percent. */
    enum class Level(internal val bits: Int) { L(1), M(0), Q(3), H(2) }
    /** The text is longer than any code can hold. */
    class TooLong : Exception()

    val size = version * 4 + 17
    private val dark = Array(size) { BooleanArray(size) }
    private val isFixed = Array(size) { BooleanArray(size) }
    val mask: Int

    operator fun get(x: Int, y: Int) = dark[y][x]

    init {
        drawPatterns()
        place(withCorrection(data, version, level))
        this.mask = mask ?: (0..7).minBy { drawFormat(it); flip(it); penalty().also { _ -> flip(it) } }
        drawFormat(this.mask)
        flip(this.mask)
    }

    private fun set(x: Int, y: Int, isDark: Boolean) { dark[y][x] = isDark; isFixed[y][x] = true }

    private fun drawPatterns() {
        for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((x, y) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) for (down in -4..4) for (across in -4..4) {
            if (x + across in 0 until size && y + down in 0 until size) set(x + across, y + down, max(abs(across), abs(down)).let { it != 2 && it != 4 })
        }
        val places = alignments()
        for (x in places) for (y in places) {
            if ((x == 6 && y == 6) || (x == 6 && y == places.last()) || (x == places.last() && y == 6)) continue
            for (down in -2..2) for (across in -2..2) set(x + across, y + down, max(abs(across), abs(down)) != 1)
        }
        drawFormat(0)
        if (version >= 7) {
            var rest = version
            repeat(12) { rest = (rest shl 1) xor ((rest ushr 11) * 0x1F25) }
            val bits = version shl 12 or rest
            for (i in 0..17) { val (a, b) = size - 11 + i % 3 to i / 3; val isDark = bits ushr i and 1 == 1; set(a, b, isDark); set(b, a, isDark) }
        }
    }

    private fun alignments(): List<Int> {
        if (version == 1) return emptyList()
        val count = version / 7 + 2
        val step = if (version == 32) 26 else (version * 4 + count * 2 + 1) / (count * 2 - 2) * 2
        return listOf(6) + (0 until count - 1).map { size - 7 - it * step }.reversed()
    }

    private fun drawFormat(mask: Int) {
        val data = level.bits shl 3 or mask
        var rest = data
        repeat(10) { rest = (rest shl 1) xor ((rest ushr 9) * 0x537) }
        val bits = (data shl 10 or rest) xor 0x5412
        fun bit(i: Int) = bits ushr i and 1 == 1
        for (i in 0..5) set(8, i, bit(i))
        set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
        for (i in 9..14) set(14 - i, 8, bit(i))
        for (i in 0..7) set(size - 1 - i, 8, bit(i))
        for (i in 8..14) set(8, size - 15 + i, bit(i))
        set(8, size - 8, true)
    }

    /** Up and down in columns of two, from the right. */
    private fun place(bytes: IntArray) {
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) for (j in 0..1) {
                val x = right - j
                val y = if ((right + 1) and 2 == 0) size - 1 - step else step
                if (!isFixed[y][x] && i < bytes.size * 8) { dark[y][x] = bytes[i ushr 3] ushr (7 - (i and 7)) and 1 == 1; i++ }
            }
            right -= 2
        }
    }

    private fun flip(mask: Int) {
        for (y in 0 until size) for (x in 0 until size) if (!isFixed[y][x]) {
            val flips = when (mask) {
                0 -> (x + y) % 2; 1 -> y % 2; 2 -> x % 3; 3 -> (x + y) % 3; 4 -> (x / 3 + y / 2) % 2
                5 -> x * y % 2 + x * y % 3; 6 -> (x * y % 2 + x * y % 3) % 2; else -> ((x + y) % 2 + x * y % 3) % 2
            } == 0
            if (flips) dark[y][x] = !dark[y][x]
        }
    }

    /** How hard it is to read: long lines, blocks, shapes like the corners, and too much of one color. */
    private fun penalty(): Int {
        var points = 0
        for (isAcross in listOf(true, false)) for (line in 0 until size) {
            fun at(i: Int) = if (isAcross) dark[line][i] else dark[i][line]
            var run = 0
            for (i in 0 until size) {
                run = if (i > 0 && at(i) == at(i - 1)) run + 1 else 1
                if (run == 5) points += 3 else if (run > 5) points++
            }
            var bits = 0
            for (i in 0 until size) {
                bits = (bits shl 1 and 0x7FF) or (if (at(i)) 1 else 0)
                if (i >= 10 && (bits == 0x5D0 || bits == 0x05D)) points += 40
            }
        }
        for (y in 1 until size) for (x in 1 until size) if (dark[y][x] == dark[y][x - 1] && dark[y][x] == dark[y - 1][x] && dark[y][x] == dark[y - 1][x - 1]) points += 3
        val share = dark.sumOf { row -> row.count { it } } * 100.0 / (size * size)
        return points + (abs(ceil(share / 5) - 10) * 10).toInt()
    }

    companion object {
        /** [mask] is only for tests: otherwise the one that is easiest to read. */
        fun of(text: String, level: Level = Level.M, mask: Int? = null): QrCode {
            val bytes = text.toByteArray()
            val kind = if (text.all { it in '0'..'9' }) Kind.DIGITS else if (text.all { it in LETTERS }) Kind.CAPITALS else Kind.BYTES
            val count = if (kind == Kind.BYTES) bytes.size else text.length
            val needed = when (kind) { Kind.DIGITS -> count / 3 * 10 + listOf(0, 4, 7)[count % 3]; Kind.CAPITALS -> count / 2 * 11 + count % 2 * 6; Kind.BYTES -> count * 8 }
            val version = (1..40).firstOrNull { 4 + kind.counts(it) + needed <= capacity(it, level) * 8 } ?: throw TooLong()
            val bits = Bits()
            bits.add(kind.mark, 4)
            bits.add(count, kind.counts(version))
            when (kind) {
                Kind.DIGITS -> text.chunked(3).forEach { bits.add(it.toInt(), it.length * 3 + 1) }
                Kind.CAPITALS -> text.chunked(2).forEach { if (it.length == 2) bits.add(LETTERS.indexOf(it[0]) * 45 + LETTERS.indexOf(it[1]), 11) else bits.add(LETTERS.indexOf(it[0]), 6) }
                Kind.BYTES -> bytes.forEach { bits.add(it.toInt() and 0xFF, 8) }
            }
            val room = capacity(version, level) * 8
            bits.add(0, min(4, room - bits.size))
            bits.add(0, (8 - bits.size % 8) % 8)
            var fill = 0xEC
            while (bits.size < room) { bits.add(fill, 8); fill = fill xor 0xEC xor 0x11 }
            return QrCode(version, level, bits.bytes(), mask)
        }

        private enum class Kind(val mark: Int, private val small: Int, private val medium: Int, private val large: Int) {
            DIGITS(1, 10, 12, 14), CAPITALS(2, 9, 11, 13), BYTES(4, 8, 16, 16);
            fun counts(version: Int) = if (version < 10) small else if (version < 27) medium else large
        }
        private const val LETTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

        private class Bits {
            private val all = ArrayList<Boolean>()
            val size get() = all.size
            fun add(value: Int, count: Int) { for (i in count - 1 downTo 0) all += value ushr i and 1 == 1 }
            fun bytes() = IntArray(all.size / 8) { at -> (0..7).fold(0) { byte, i -> byte shl 1 or if (all[at * 8 + i]) 1 else 0 } }
        }

        /** All bytes of a code, with those for correction. */
        internal fun total(version: Int): Int {
            var bits = (16 * version + 128) * version + 64
            if (version >= 2) { val count = version / 7 + 2; bits -= (25 * count - 10) * count - 55; if (version >= 7) bits -= 36 }
            return bits / 8
        }
        private fun capacity(version: Int, level: Level) = total(version) - CORRECTION[level.ordinal][version - 1] * BLOCKS[level.ordinal][version - 1]

        /** The data in blocks, each with its correction, and then a byte of each in turn. */
        internal fun withCorrection(data: IntArray, version: Int, level: Level): IntArray {
            val count = BLOCKS[level.ordinal][version - 1]; val extra = CORRECTION[level.ordinal][version - 1]
            val all = total(version)
            val short = all / count - extra; val shorts = count - all % count
            val divisor = divisor(extra)
            var at = 0
            val blocks = List(count) { block -> data.copyOfRange(at, at + short + if (block < shorts) 0 else 1).also { at += it.size } }
            val ends = blocks.map { remainder(it, divisor) }
            return ((0..short).flatMap { i -> blocks.mapNotNull { it.getOrNull(i) } } + (0 until extra).flatMap { i -> ends.map { it[i] } }).toIntArray()
        }

        private fun times(x: Int, y: Int): Int {
            var z = 0
            for (i in 7 downTo 0) { z = (z shl 1) xor ((z ushr 7) * 0x11D); z = z xor ((y ushr i and 1) * x) }
            return z
        }
        private fun divisor(degree: Int): IntArray {
            val result = IntArray(degree).also { it[degree - 1] = 1 }
            var root = 1
            repeat(degree) {
                for (j in result.indices) { result[j] = times(result[j], root); if (j + 1 < degree) result[j] = result[j] xor result[j + 1] }
                root = times(root, 2)
            }
            return result
        }
        internal fun remainder(data: IntArray, divisor: IntArray): IntArray {
            val result = IntArray(divisor.size)
            for (byte in data) {
                val factor = byte xor result[0]
                result.copyInto(result, 0, 1)
                result[result.size - 1] = 0
                for (j in result.indices) result[j] = result[j] xor times(divisor[j], factor)
            }
            return result
        }

        private fun table(text: String) = text.split(" ").map(String::toInt).toIntArray()
        private val CORRECTION = listOf(
            table("7 10 15 20 26 18 20 24 30 18 20 24 26 30 22 24 28 30 28 28 28 28 30 30 26 28 30 30 30 30 30 30 30 30 30 30 30 30 30 30"),
            table("10 16 26 18 24 16 18 22 22 26 30 22 22 24 24 28 28 26 26 26 26 28 28 28 28 28 28 28 28 28 28 28 28 28 28 28 28 28 28 28"),
            table("13 22 18 26 18 24 18 22 20 24 28 26 24 20 30 24 28 28 26 30 28 30 30 30 30 28 30 30 30 30 30 30 30 30 30 30 30 30 30 30"),
            table("17 28 22 16 22 28 26 26 24 28 24 28 22 24 24 30 28 28 26 28 30 24 30 30 30 30 30 30 30 30 30 30 30 30 30 30 30 30 30 30"),
        )
        private val BLOCKS = listOf(
            table("1 1 1 1 1 2 2 2 2 4 4 4 4 4 6 6 6 6 7 8 8 9 9 10 12 12 12 13 14 15 16 17 18 19 19 20 21 22 24 25"),
            table("1 1 1 2 2 4 4 4 5 5 5 8 9 9 10 10 11 13 14 16 17 17 18 20 21 23 25 26 28 29 31 33 35 37 38 40 43 45 47 49"),
            table("1 1 2 2 4 4 6 6 8 8 8 10 12 16 12 17 16 18 21 20 23 23 25 27 29 34 34 35 38 40 43 45 48 51 53 56 59 62 65 68"),
            table("1 1 2 4 4 4 5 6 8 8 11 11 16 16 18 16 19 21 25 25 25 34 30 32 35 37 40 42 45 48 51 54 57 60 63 66 70 74 77 81"),
        )

        /** What a phone's camera reads as a network to join. [security] is WPA, WEP or nopass. */
        fun wifi(name: String, security: String, password: String, isHidden: Boolean): String {
            fun safe(text: String) = text.replace(Regex("[\\\\;,:\"]")) { "\\${it.value}" }
            return "WIFI:T:$security;S:${safe(name)};" + (if (security == "nopass") "" else "P:${safe(password)};") + (if (isHidden) "H:true;" else "") + ";"
        }
    }

    /** As a drawing, with [margin] empty modules around it. */
    fun svg(ink: Int, ground: Int, margin: Int = 2): String {
        val side = size + 2 * margin
        val path = StringBuilder()
        for (y in 0 until size) {
            var x = 0
            while (x < size) {
                if (!this[x, y]) { x++; continue }
                val start = x
                while (x < size && this[x, y]) x++
                path.append("M${start + margin} ${y + margin}h${x - start}v1h-${x - start}z")
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $side $side\" shape-rendering=\"crispEdges\"><path fill=\"${ColorCode.hex(ground)}\" d=\"M0 0h${side}v${side}H0z\"/><path fill=\"${ColorCode.hex(ink)}\" d=\"$path\"/></svg>\n"
    }
}
