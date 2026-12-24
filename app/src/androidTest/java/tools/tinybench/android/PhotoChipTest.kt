package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.Adjustment
import tools.tinybench.android.core.ColorTable
import tools.tinybench.android.core.Noise
import tools.tinybench.android.core.NoiseFilter
import tools.tinybench.android.core.NoiseMix
import tools.tinybench.android.core.PhotoEdit
import tools.tinybench.android.core.PhotoLook
import tools.tinybench.android.core.PhotoRenderer

/** What the graphics chip makes of a photo. */
@RunWith(AndroidJUnit4::class)
class PhotoChipTest {
    private fun pixels(of: Bitmap) = IntArray(of.width * of.height).also { of.getPixels(it, 0, of.width, 0, 0, of.width, of.height) }
    private fun gray(pixel: Int) = 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)
    private fun mean(of: Bitmap) = pixels(of).map(::gray).average()
    private fun differs(a: Bitmap, b: Bitmap) = pixels(a).zip(pixels(b)) { p, q -> maxOf(abs(Color.red(p) - Color.red(q)), abs(Color.green(p) - Color.green(q)), abs(Color.blue(p) - Color.blue(q)), abs(Color.alpha(p) - Color.alpha(q))) }.max()

    /** More than one strip high. */
    private val photo = createBitmap(300, 1300).apply {
        setPixels(IntArray(300 * 1300) { val (x, y) = it % 300 to it / 300; Color.rgb(40 + x / 2, 60 + y / 10, 200 - x / 3) }, 0, 300, 0, 0, 300, 1300)
    }

    @Test fun changesNothingWithoutAnEdit() = PhotoRenderer().use { chip ->
        chip.setPhoto(photo)
        assertTrue(differs(photo, chip.draw(PhotoEdit())) <= 1)
    }

    @Test fun changesLightAndColor() = PhotoRenderer().use { chip ->
        chip.setPhoto(photo)
        fun with(what: Adjustment, value: Int) = chip.draw(PhotoEdit().with(what, value))
        val before = mean(photo)
        assertTrue(mean(with(Adjustment.EXPOSURE, 40)) > before + 20)
        assertTrue(mean(with(Adjustment.BRIGHTNESS, -40)) < before - 10)
        assertTrue(mean(with(Adjustment.SHADOWS, 60)) > before + 5)
        val colorless = pixels(with(Adjustment.SATURATION, -100))
        assertTrue(colorless.all { abs(Color.red(it) - Color.blue(it)) <= 1 })
        val warm = pixels(with(Adjustment.TEMPERATURE, 60)).map { Color.red(it) - Color.blue(it) }.average()
        assertTrue(warm > pixels(photo).map { Color.red(it) - Color.blue(it) }.average() + 10)
        val corners = with(Adjustment.VIGNETTE, -100)
        assertTrue(gray(corners.getPixel(0, 0)) < gray(photo.getPixel(0, 0)) / 2)
        assertTrue(abs(gray(corners.getPixel(150, 650)) - gray(photo.getPixel(150, 650))) <= 1)
    }

    @Test fun leavesNoLinesBetweenStrips() = PhotoRenderer().use { chip ->
        chip.setPhoto(photo)
        val made = chip.draw(PhotoLook.DRAMATIC.edit)
        for (y in listOf(511, 1023)) {
            val step = abs(gray(made.getPixel(150, y)) - gray(made.getPixel(150, y + 1)))
            assertTrue("$step", step < 4)
        }
        assertEquals(1300, made.height)
    }

    @Test fun usesAColorTable() = PhotoRenderer().use { chip ->
        chip.setPhoto(photo)
        chip.setTable(ColorTable("invert", 2, FloatArray(32) { val at = it / 4; if (it % 4 == 3) 1f else 1f - (at shr (it % 4) and 1) }))
        assertEquals(255 - mean(photo), mean(chip.draw(PhotoEdit(), 1f)), 2.0)
        assertEquals(127.5, mean(chip.draw(PhotoEdit(), 0.5f)), 2.0)
        assertTrue(differs(photo, chip.draw(PhotoEdit(), 0f)) <= 1)
    }

    @Test fun keepsSeeThroughParts() = PhotoRenderer().use { chip ->
        val glass = createBitmap(64, 64).apply { eraseColor(Color.argb(128, 200, 100, 50)); for (x in 0..31) for (y in 0..63) setPixel(x, y, 0) }
        chip.setPhoto(glass)
        val made = chip.draw(PhotoEdit())
        assertEquals(0, made.getPixel(5, 5))
        assertTrue(abs(Color.red(made.getPixel(50, 50)) - 200) <= 2 && Color.alpha(made.getPixel(50, 50)) == 128)
    }

    private fun noisy(sigma: Double, width: Int = 400, height: Int = 300, isGray: Boolean = false): Bitmap {
        val random = Random(3)
        return createBitmap(width, height).apply {
            setPixels(IntArray(width * height) {
                val light = (if (it % width < width / 2) 0.3 else 0.7) + if (it / width > height / 2) 0.1 else 0.0
                val same = random.nextGaussian()
                fun one() = ((light + sigma * (if (isGray) same else random.nextGaussian())) * 255).toInt().coerceIn(0, 255)
                Color.rgb(one(), one(), one())
            }, 0, width, 0, 0, width, height)
        }
    }

    @Test fun measuresNoise() {
        for (sigma in listOf(0.01, 0.04)) assertEquals(sigma, Noise.of(noisy(sigma, isGray = true)).grain, sigma * 0.25)
        assertEquals(0.0, Noise.of(createBitmap(2, 2)).grain, 0.0)
    }

    /** How uneven an area is that should be flat. */
    private fun roughness(of: Bitmap): Double {
        val values = (20 until 120).flatMap { y -> (20 until 150).map { x -> gray(of.getPixel(x, y)) } }
        val middle = values.average()
        return sqrt(values.sumOf { (it - middle) * (it - middle) } / values.size)
    }

    @Test fun takesNoiseOutAndKeepsEdges() = NoiseFilter().use { filter ->
        val photo = noisy(0.05)
        val all = Rect(0, 0, photo.width, photo.height)
        val clean = filter.clean(photo, all, Noise.of(photo), NoiseMix(100, 100, 0))
        assertTrue("${roughness(photo)} to ${roughness(clean)}", roughness(clean) < roughness(photo) / 2)
        assertTrue(gray(clean.getPixel(205, 60)) - gray(clean.getPixel(194, 60)) > 80)
        assertTrue(differs(photo, filter.clean(photo, all, Noise.of(photo), NoiseMix(0, 0, 0))) <= 1)
    }

    @Test fun partsOfAPhotoFitTogether() = NoiseFilter().use { filter ->
        // Wider than one tile.
        val photo = noisy(0.05, 1300, 60)
        val (noise, mix) = Noise.of(photo) to NoiseMix(100, 100, 30)
        val whole = filter.clean(photo, Rect(0, 0, 1300, 60), noise, mix)
        val part = filter.clean(photo, Rect(1000, 10, 1060, 50), noise, mix)
        assertTrue(differs(part, Bitmap.createBitmap(whole, 1000, 10, 60, 40)) <= 1)
    }
}
