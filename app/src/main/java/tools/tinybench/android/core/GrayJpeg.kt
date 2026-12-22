package tools.tinybench.android.core

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Writes a grey JPEG, with one number per pixel. Android only writes them in colour. The tables are the standard's own (T.81, annex K). */
object GrayJpeg {
    /** [pixels] has a byte for each pixel, row by row. [quality] is from 1 to 100, as Android counts it. */
    fun write(pixels: ByteArray, width: Int, height: Int, quality: Int): ByteArray {
        require(width in 1..65_535 && height in 1..65_535 && pixels.size >= width * height)
        val scale = quality.coerceIn(1, 100).let { if (it < 50) 5000 / it else 200 - it * 2 }
        val steps = IntArray(64) { ((STEPS[it] * scale + 50) / 100).coerceIn(1, 255) }
        val out = ByteArrayOutputStream(width * height / 8 + 1000)
        fun part(kind: Int, vararg body: Int) {
            out.write(0xFF); out.write(kind); out.write((body.size + 2) shr 8); out.write((body.size + 2) and 255)
            body.forEach(out::write)
        }
        out.write(0xFF); out.write(0xD8)
        part(0xE0, 'J'.code, 'F'.code, 'I'.code, 'F'.code, 0, 1, 1, 0, 0, 1, 0, 1, 0, 0)
        part(0xDB, 0, *IntArray(64) { steps[ZIGZAG[it]] })
        part(0xC0, 8, height shr 8, height and 255, width shr 8, width and 255, 1, 1, 0x11, 0)
        part(0xC4, 0x00, *DC_COUNTS, *DC_VALUES)
        part(0xC4, 0x10, *AC_COUNTS, *AC_VALUES)
        part(0xDA, 1, 1, 0, 0, 63, 0)
        val bits = Bits(out)
        val block = FloatArray(64)
        val half = FloatArray(64)
        var last = 0
        for (top in 0 until height step 8) for (left in 0 until width step 8) {
            // Past the edge, the last pixel goes on.
            for (y in 0..7) for (x in 0..7) {
                block[y * 8 + x] = (pixels[minOf(top + y, height - 1) * width + minOf(left + x, width - 1)].toInt() and 255) - 128f
            }
            turn(block, half)
            turn(half, block)
            last = encode(block, steps, last, bits)
        }
        bits.finish()
        out.write(0xFF); out.write(0xD9)
        return out.toByteArray()
    }

    /** The cosine transform of each row, written as columns. Done twice, it is that of the whole block. */
    private fun turn(from: FloatArray, to: FloatArray) {
        for (row in 0..7) for (wave in 0..7) {
            var sum = 0f
            for (x in 0..7) sum += from[row * 8 + x] * WAVES[wave * 8 + x]
            to[wave * 8 + row] = sum
        }
    }

    private fun encode(block: FloatArray, steps: IntArray, last: Int, bits: Bits): Int {
        val first = (block[0] / steps[0]).roundToInt()
        val change = first - last
        val size = size(change)
        bits.add(DC_CODES[size]); bits.add(change, size)
        var zeros = 0
        for (index in 1..63) {
            val place = ZIGZAG[index]
            val value = (block[place] / steps[place]).roundToInt().coerceIn(-1023, 1023)
            if (value == 0) { zeros++; continue }
            while (zeros > 15) { bits.add(AC_CODES[0xF0]); zeros -= 16 }
            bits.add(AC_CODES[(zeros shl 4) or size(value)]); bits.add(value, size(value))
            zeros = 0
        }
        if (zeros > 0) bits.add(AC_CODES[0])
        return first
    }

    private fun size(value: Int) = 32 - Integer.numberOfLeadingZeros(if (value < 0) -value else value)

    private class Bits(private val out: ByteArrayOutputStream) {
        private var waiting = 0
        private var count = 0

        /** A code from a table: its length above its bits. */
        fun add(code: Int) = put(code and 0xFFFF, code shr 16)
        /** Below zero, one less in as many bits. */
        fun add(value: Int, size: Int) = put((if (value < 0) value - 1 else value) and ((1 shl size) - 1), size)
        fun finish() { if (count > 0) put((1 shl (8 - count)) - 1, 8 - count) }

        private fun put(value: Int, size: Int) {
            waiting = (waiting shl size) or value
            count += size
            while (count >= 8) {
                val byte = (waiting shr (count - 8)) and 255
                out.write(byte)
                if (byte == 0xFF) out.write(0)
                count -= 8
            }
            waiting = waiting and ((1 shl count) - 1)
        }
    }

    private val WAVES = FloatArray(64) { val wave = it / 8; ((if (wave == 0) sqrt(0.125) else 0.5) * cos((2 * (it % 8) + 1) * wave * PI / 16)).toFloat() }

    private val ZIGZAG = intArrayOf(
        0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28,
        35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63,
    )
    private val STEPS = intArrayOf(
        16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55, 14, 13, 16, 24, 40, 57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62,
        18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92, 49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99,
    )
    private val DC_COUNTS = intArrayOf(0, 1, 5, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0)
    private val DC_VALUES = IntArray(12) { it }
    private val AC_COUNTS = intArrayOf(0, 2, 1, 3, 3, 2, 4, 3, 5, 5, 4, 4, 0, 0, 1, 0x7D)
    private val AC_VALUES = (
        "01020300041105122131410613516107227114328191A1082342B1C11552D1F02433627282090A161718191A25262728292A3435363738393A" +
            "434445464748494A535455565758595A636465666768696A737475767778797A838485868788898A92939495969798999AA2A3A4A5A6A7A8A9AA" +
            "B2B3B4B5B6B7B8B9BAC2C3C4C5C6C7C8C9CAD2D3D4D5D6D7D8D9DAE1E2E3E4E5E6E7E8E9EAF1F2F3F4F5F6F7F8F9FA"
        ).chunked(2).map { it.toInt(16) }.toIntArray()
    private val DC_CODES = codes(DC_COUNTS, DC_VALUES)
    private val AC_CODES = codes(AC_COUNTS, AC_VALUES)

    /** For each value its code, with the number of bits above it. */
    private fun codes(counts: IntArray, values: IntArray) = IntArray(256).also { codes ->
        var code = 0
        var next = 0
        counts.forEachIndexed { index, count ->
            repeat(count) { codes[values[next++]] = ((index + 1) shl 16) or code++ }
            code = code shl 1
        }
    }
}
