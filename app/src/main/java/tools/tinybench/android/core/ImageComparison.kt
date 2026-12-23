package tools.tinybench.android.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How much two pictures of the same size differ. Pixels are 0xAARRGGBB.
 *
 * - Pixels that differ: as people see it, in the YIQ colors of Kotsarenko and Ramos, "Measuring perceived color difference
 *   using YIQ" (2010). Smoothed edges are found as in Vyšniauskas, "Anti-aliased pixel and intensity slope detector" (2009).
 *   The website's pixelmatch works the same way.
 * - PSNR: over red, green and blue, with 255 as the largest value.
 * - SSIM: of the brightness, with a Gaussian window of 11 pixels, as scikit-image does it.
 */
class ImageComparison(private val first: IntArray, private val second: IntArray, val width: Int, val height: Int) {
    init { require(first.size == width * height && second.size == first.size) }

    data class Difference(val differing: Int, val share: Double, /** Infinite if they are the same. */ val psnr: Double, /** The largest one in any color, up to 255. */ val largest: Int)

    enum class Verdict { IDENTICAL, NOT_VISIBLE, VERY_CLOSE, SIMILAR, DIFFERENT }

    /** [row] gets each row in turn: the pixels that differ marked on a pale first picture, and how much each one does as heat. */
    fun difference(threshold: Double, countsEdges: Boolean, goOn: () -> Unit = {}, row: ((y: Int, marked: IntArray, heat: IntArray) -> Unit)? = null): Difference {
        val marked = IntArray(width)
        val heat = IntArray(width)
        val most = 35215 * threshold * threshold
        var differing = 0
        var squares = 0L
        var largest = 0
        for (y in 0 until height) {
            if (y % 16 == 0) goOn()
            for (x in 0 until width) {
                val at = y * width + x
                val a = solid(first[at])
                val b = solid(second[at])
                val red = abs(red(a) - red(b)); val green = abs(green(a) - green(b)); val blue = abs(blue(a) - blue(b))
                squares += red * red + green * green + blue * blue
                val by = max(red, max(green, blue))
                if (by > largest) largest = by
                if (row != null) heat[x] = warmth(a, by)
                val delta = if (by == 0) 0.0 else seen(a, b)
                val color = when {
                    abs(delta) <= most -> null
                    !countsEdges && (isSmoothed(first, x, y, second) || isSmoothed(second, x, y, first)) -> YELLOW
                    else -> { differing++; if (delta < 0) BLUE else RED }
                }
                if (row != null) marked[x] = color ?: gray(255 + (bright(a) - 255) * 0.15)
            }
            row?.invoke(y, marked, heat)
        }
        val mean = squares / (3.0 * width * height)
        return Difference(differing, 100.0 * differing / (width * height), if (squares == 0L) Double.POSITIVE_INFINITY else 10 * log10(255.0 * 255 / mean), largest)
    }

    /** Negative if [b] is darker. */
    private fun seen(a: Int, b: Int): Double {
        val r = red(a) - red(b); val g = green(a) - green(b); val bl = blue(a) - blue(b)
        val y = r * 0.29889531 + g * 0.58662247 + bl * 0.11448223
        val i = r * 0.59597799 - g * 0.27417610 - bl * 0.32180189
        val q = r * 0.21147017 - g * 0.52261711 + bl * 0.31114694
        val delta = 0.5053 * y * y + 0.299 * i * i + 0.1957 * q * q
        return if (y > 0) -delta else delta
    }

    /** Whether a pixel is only there to make an edge smooth: between a darker and a lighter one that are part of larger areas. */
    private fun isSmoothed(picture: IntArray, x: Int, y: Int, other: IntArray): Boolean {
        var same = if (isBorder(x, y)) 1 else 0
        var darkest = 0.0; var darkX = 0; var darkY = 0
        var lightest = 0.0; var lightX = 0; var lightY = 0
        val middle = bright(solid(picture[y * width + x]))
        for (ny in max(y - 1, 0)..min(y + 1, height - 1)) for (nx in max(x - 1, 0)..min(x + 1, width - 1)) {
            if (nx == x && ny == y) continue
            val by = bright(solid(picture[ny * width + nx])) - middle
            if (by == 0.0) { if (++same > 2) return false }
            else if (by < darkest) { darkest = by; darkX = nx; darkY = ny }
            else if (by > lightest) { lightest = by; lightX = nx; lightY = ny }
        }
        if (darkest == 0.0 || lightest == 0.0) return false
        return (isInArea(picture, darkX, darkY) && isInArea(other, darkX, darkY)) || (isInArea(picture, lightX, lightY) && isInArea(other, lightX, lightY))
    }

    private fun isInArea(picture: IntArray, x: Int, y: Int): Boolean {
        var same = if (isBorder(x, y)) 1 else 0
        val color = picture[y * width + x]
        for (ny in max(y - 1, 0)..min(y + 1, height - 1)) for (nx in max(x - 1, 0)..min(x + 1, width - 1)) {
            if ((nx != x || ny != y) && picture[ny * width + nx] == color && ++same > 2) return true
        }
        return false
    }

    private fun isBorder(x: Int, y: Int) = x == 0 || y == 0 || x == width - 1 || y == height - 1

    /** Of all rows, or of a part of them to work on several parts at once: the sum, and of how many pixels. */
    fun likeness(rows: IntRange = 0 until height, goOn: () -> Unit = {}): Pair<Double, Long> {
        val from = max(rows.first, REACH)
        val to = min(rows.last, height - 1 - REACH)
        var total = 0.0
        var count = 0L
        if (width <= 2 * REACH) return 0.0 to 0L
        // Only as many blurred rows as one window needs, so that big photos fit in memory.
        val tall = 2 * REACH + 1
        val rings = Array(5) { Array(tall) { FloatArray(width) } }
        val a = FloatArray(width); val b = FloatArray(width)
        fun blur(y: Int) {
            for (x in 0 until width) { a[x] = luma(first[y * width + x]); b[x] = luma(second[y * width + x]) }
            val place = y % tall
            val (ra, rb, raa, rbb) = rings
            val rab = rings[4]
            // The border doesn't count, so nothing outside the picture is needed.
            for (x in REACH until width - REACH) {
                var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
                for (k in 0 until tall) {
                    val p = a[x + k - REACH]; val q = b[x + k - REACH]; val g = WINDOW[k]
                    sa += g * p; sb += g * q; saa += g * p * p; sbb += g * q * q; sab += g * p * q
                }
                ra[place][x] = sa.toFloat(); rb[place][x] = sb.toFloat(); raa[place][x] = saa.toFloat(); rbb[place][x] = sbb.toFloat(); rab[place][x] = sab.toFloat()
            }
        }
        if (from > to) return 0.0 to 0L
        for (y in from - REACH until from + REACH) blur(y)
        for (y in from..to) {
            goOn()
            blur(y + REACH)
            for (x in REACH until width - REACH) {
                var ma = 0.0; var mb = 0.0; var aa = 0.0; var bb = 0.0; var ab = 0.0
                for (k in 0 until tall) {
                    val place = (y - REACH + k) % tall; val g = WINDOW[k]
                    ma += g * rings[0][place][x]; mb += g * rings[1][place][x]
                    aa += g * rings[2][place][x]; bb += g * rings[3][place][x]; ab += g * rings[4][place][x]
                }
                val va = aa - ma * ma; val vb = bb - mb * mb; val both = ab - ma * mb
                total += ((2 * ma * mb + C1) * (2 * both + C2)) / ((ma * ma + mb * mb + C1) * (va + vb + C2))
                count++
            }
        }
        return total to count
    }

    /** From the parts of [likeness]. Pictures too small for a window are either the same or not. */
    fun ssim(parts: List<Pair<Double, Long>>): Double {
        val count = parts.sumOf { it.second }
        return if (count > 0) parts.sumOf { it.first } / count else if (first.contentEquals(second)) 1.0 else 0.0
    }

    companion object {
        /** The window is this many pixels to each side. */
        private const val REACH = 5
        private const val C1 = (0.01 * 255) * (0.01 * 255)
        private const val C2 = (0.03 * 255) * (0.03 * 255)
        private val WINDOW = DoubleArray(2 * REACH + 1) { exp(-((it - REACH) * (it - REACH)) / (2 * 1.5 * 1.5)) }.let { all -> val sum = all.sum(); DoubleArray(all.size) { all[it] / sum } }
        private const val RED = 0xFFFF0000.toInt()
        private const val BLUE = 0xFF00A0FF.toInt()
        private const val YELLOW = 0xFFFFFF00.toInt()

        private fun red(color: Int) = color shr 16 and 0xFF
        private fun green(color: Int) = color shr 8 and 0xFF
        private fun blue(color: Int) = color and 0xFF
        private fun rgb(r: Int, g: Int, b: Int) = 0xFF shl 24 or (r shl 16) or (g shl 8) or b
        private fun gray(value: Double) = value.roundToInt().coerceIn(0, 255).let { rgb(it, it, it) }
        private fun bright(color: Int) = red(color) * 0.29889531 + green(color) * 0.58662247 + blue(color) * 0.11448223
        private fun luma(color: Int) = solid(color).let { (0.299 * red(it) + 0.587 * green(it) + 0.114 * blue(it)).toFloat() }

        /** On white. */
        fun solid(color: Int): Int {
            val alpha = color ushr 24
            if (alpha == 255) return color
            fun on(part: Int) = ((part * alpha + 255 * (255 - alpha)) / 255.0).roundToInt()
            return rgb(on(red(color)), on(green(color)), on(blue(color)))
        }

        /** Pale gray where nothing changed, then a tint, and from red over yellow to white the more it did. */
        private fun warmth(color: Int, by: Int): Int {
            val pale = 255 + (0.299 * red(color) + 0.587 * green(color) + 0.114 * blue(color) - 255) * 0.15
            if (by == 0) return gray(pale)
            val t = min(1.0, by / 160.0)
            val much = min(1.0, 0.12 + by / 40.0)
            fun mix(to: Double) = (pale + (to - pale) * much).roundToInt().coerceIn(0, 255)
            return rgb(mix(200 + t * 55), mix(((t - 0.25) * 1.6 * 255).coerceIn(0.0, 255.0)), mix(((t - 0.7) * 3.3 * 255).coerceIn(0.0, 255.0)))
        }

        fun verdict(difference: Difference, ssim: Double) = when {
            difference.largest == 0 -> Verdict.IDENTICAL
            difference.differing == 0 -> Verdict.NOT_VISIBLE
            ssim > 0.98 -> Verdict.VERY_CLOSE
            ssim > 0.9 -> Verdict.SIMILAR
            else -> Verdict.DIFFERENT
        }
    }
}
