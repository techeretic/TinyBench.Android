package tools.tinybench.android

import kotlin.math.log10
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.ImageComparison
import tools.tinybench.android.core.ImageComparison.Difference
import tools.tinybench.android.core.ImageComparison.Verdict

class ComparisonTest {
    private val blue = 0xFF2050A0.toInt()
    private val red = 0xFFFF0000.toInt()
    private fun flat(w: Int, h: Int, color: Int) = IntArray(w * h) { color }
    private fun boxed() = flat(400, 300, blue).also { for (y in 60 until 110) for (x in 50 until 150) it[y * 400 + x] = red }
    private fun ImageComparison.whole() = ssim(listOf(likeness()))

    @Test fun aRedBoxOnBlue() {
        val comparison = ImageComparison(flat(400, 300, blue), boxed(), 400, 300)
        val marked = IntArray(120_000); val heat = IntArray(120_000)
        val found = comparison.difference(0.1, false) { y, marks, warm -> marks.copyInto(marked, y * 400); warm.copyInto(heat, y * 400) }
        assertEquals(5000, found.differing)
        assertEquals(4.1667, found.share, 0.001)
        assertEquals(10 * log10(65025 / (5000.0 * (223 * 223 + 80 * 80 + 160 * 160) / 360_000)), found.psnr, 1e-9)
        assertEquals(223, found.largest)
        assertEquals(5000, marked.count { it == red })
        assertEquals(115_000, heat.count { (it shr 16 and 0xFF) == (it and 0xFF) })
        // This red and this blue are almost equally bright, and SSIM only looks at that.
        assertEquals(0.9999, comparison.whole(), 0.0001)
        assertEquals(5000, comparison.difference(0.5, false).differing)
    }

    @Test fun aDarkerPixelIsBlue() {
        val light = flat(20, 20, -1)
        val dark = light.copyOf().also { for (y in 5..9) for (x in 5..9) it[y * 20 + x] = 0xFF000000.toInt() }
        val marked = IntArray(400)
        ImageComparison(light, dark, 20, 20).difference(0.1, false) { y, marks, _ -> marks.copyInto(marked, y * 20) }
        assertEquals(25, marked.count { it == 0xFF00A0FF.toInt() })
    }

    @Test fun theSamePictureIsIdentical() {
        val comparison = ImageComparison(boxed(), boxed(), 400, 300)
        val found = comparison.difference(0.1, false)
        assertEquals(Difference(0, 0.0, Double.POSITIVE_INFINITY, 0), found)
        assertEquals(1.0, comparison.whole(), 1e-9)
        assertEquals(Verdict.IDENTICAL, ImageComparison.verdict(found, 1.0))
        assertEquals(1.0, ImageComparison(flat(3, 3, red), flat(3, 3, red), 3, 3).whole(), 0.0)
        assertEquals(0.0, ImageComparison(flat(3, 3, red), flat(3, 3, blue), 3, 3).whole(), 0.0)
    }

    /** The website's reference from scikit-image, for x = (7i + 13j) mod 256 and y = x + (ij mod 5) - 2. */
    @Test fun ssimIsWhatScikitImageSays() {
        val (w, h) = 52 to 40
        fun gray(v: Int) = 0xFF shl 24 or (v * 0x010101)
        val x = IntArray(w * h) { gray((it / w * 7 + it % w * 13) % 256) }
        val y = IntArray(w * h) { gray(((it / w * 7 + it % w * 13) % 256 + (it / w * (it % w)) % 5 - 2).coerceIn(0, 255)) }
        val comparison = ImageComparison(x, y, w, h)
        assertEquals(0.9986295159904534, comparison.whole(), 1e-6)
        // In parts it is the same.
        assertEquals(comparison.whole(), comparison.ssim(listOf(comparison.likeness(0 until 9), comparison.likeness(9 until 10), comparison.likeness(10 until 40))), 1e-12)
    }

    @Test fun smoothedEdgesDontCountUnlessAsked() {
        // The same diagonal edge, once hard and once with a gray step.
        fun edge(step: Int) = IntArray(400) { val by = it % 20 - it / 20; if (by < 0) -1 else if (by == 0) step else 0xFF000000.toInt() }
        val comparison = ImageComparison(edge(0xFF000000.toInt()), edge(0xFF808080.toInt()), 20, 20)
        val without = comparison.difference(0.1, false).differing
        val with = comparison.difference(0.1, true).differing
        assertEquals(20, with)
        assertTrue("$without", without <= 2)
    }

    @Test fun seeThroughPartsAreWhite() {
        assertEquals(-1, ImageComparison.solid(0))
        assertEquals(0, ImageComparison(flat(9, 9, 0), flat(9, 9, -1), 9, 9).difference(0.1, false).largest)
    }

    @Test fun verdicts() {
        fun of(largest: Int, differing: Int, ssim: Double) = ImageComparison.verdict(Difference(differing, 0.0, 50.0, largest), ssim)
        assertEquals(Verdict.NOT_VISIBLE, of(3, 0, 0.999))
        assertEquals(Verdict.VERY_CLOSE, of(90, 10, 0.99))
        assertEquals(Verdict.SIMILAR, of(90, 10, 0.95))
        assertEquals(Verdict.DIFFERENT, of(90, 10, 0.5))
    }
}
