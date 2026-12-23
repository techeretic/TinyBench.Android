package tools.tinybench.android.core

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The colors a picture is mostly made of. Its pixels are divided into boxes along the channel they differ most in, and then
 * each pixel counts for the color it is closest to, so that the shares say how much of the picture has that color.
 */
object MainColors {
    data class Found(val color: Int, /** From 0 to 1. */ val share: Double)

    /** Mostly see-through pixels don't count. */
    fun of(pixels: IntArray, count: Int): List<Found> {
        val seen = pixels.filter { it ushr 24 >= 128 }.toIntArray()
        if (seen.isEmpty()) return emptyList()
        var boxes = listOf(seen)
        while (boxes.size < count) {
            // Large boxes first, or a few odd pixels would get a color of their own.
            val best = boxes.withIndex().filter { it.value.size > 1 }.map { (index, box) -> spread(box).let { (range, shift) -> Triple(index, shift, range * sqrt(box.size.toDouble())) } }.maxByOrNull { it.third } ?: break
            if (best.third == 0.0) break
            val (one, two) = divide(boxes[best.first], best.second)
            boxes = boxes.take(best.first) + listOf(one, two) + boxes.drop(best.first + 1)
        }
        var centers = boxes.map { box -> DoubleArray(3) { channel -> box.sumOf { (it shr SHIFTS[channel] and 0xFF).toDouble() } / box.size } }
        var counts = IntArray(centers.size)
        repeat(4) {
            val sums = Array(centers.size) { DoubleArray(3) }
            counts = IntArray(centers.size)
            for (pixel in seen) {
                val r = pixel shr 16 and 0xFF; val g = pixel shr 8 and 0xFF; val b = pixel and 0xFF
                var closest = 0
                var least = Double.MAX_VALUE
                for ((index, center) in centers.withIndex()) {
                    val dr = r - center[0]; val dg = g - center[1]; val db = b - center[2]
                    val distance = dr * dr + dg * dg + db * db
                    if (distance < least) { least = distance; closest = index }
                }
                sums[closest].let { it[0] += r.toDouble(); it[1] += g.toDouble(); it[2] += b.toDouble() }
                counts[closest]++
            }
            centers = centers.mapIndexed { index, center -> if (counts[index] == 0) center else DoubleArray(3) { sums[index][it] / counts[index] } }
        }
        return centers.mapIndexed { index, it -> Found(ColorCode.of(it[0].roundToInt(), it[1].roundToInt(), it[2].roundToInt()), counts[index].toDouble() / seen.size) }
            .filter { it.share > 0 }.sortedByDescending { it.share }
    }

    private val SHIFTS = intArrayOf(16, 8, 0)

    /** How far apart the pixels are in the channel they differ most in, and which one that is. */
    private fun spread(box: IntArray): Pair<Int, Int> = SHIFTS.map { shift ->
        var least = 255
        var most = 0
        for (pixel in box) { val value = pixel shr shift and 0xFF; if (value < least) least = value; if (value > most) most = value }
        most - least to shift
    }.maxByOrNull { it.first }!!

    /** In the middle, but never between pixels with the same value, so one color doesn't end up on both sides. */
    private fun divide(box: IntArray, shift: Int): Pair<IntArray, IntArray> {
        val sorted = box.sortedBy { it shr shift and 0xFF }.toIntArray()
        fun value(at: Int) = sorted[at] shr shift and 0xFF
        val half = sorted.size / 2
        var up = half
        while (up < sorted.size && value(up) == value(up - 1)) up++
        var down = half
        while (down > 0 && value(down) == value(down - 1)) down--
        val middle = if (up >= sorted.size) down else if (down <= 0) up else if (up - half <= half - down) up else down
        return sorted.copyOfRange(0, middle) to sorted.copyOfRange(middle, sorted.size)
    }

    fun css(found: List<Found>) = found.withIndex().joinToString("\n", ":root {\n", "\n}\n") { (index, it) -> "  --color-${index + 1}: ${ColorCode.hex(it.color)};" }

    fun json(found: List<Found>) = found.joinToString(",\n", "[\n", "\n]\n") {
        val share = (it.share * 10_000).roundToInt() / 10_000.0
        "  { \"hex\": \"${ColorCode.hex(it.color)}\", \"rgb\": [${ColorCode.red(it.color)}, ${ColorCode.green(it.color)}, ${ColorCode.blue(it.color)}], \"share\": $share }"
    }
}
