package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.PhotoMark
import tools.tinybench.android.core.PhotoMark.Kind
import tools.tinybench.android.core.PhotoMark.Place

@RunWith(AndroidJUnit4::class)
class PhotoMarkDrawingTest {
    /** How much of each ninth of a gray photo got lighter. */
    private fun light(mark: PhotoMark, logo: Bitmap? = null, width: Int = 1200, height: Int = 900): List<Double> {
        val photo = createBitmap(width, height).apply { eraseColor(Color.rgb(90, 90, 90)) }
        mark.draw(Canvas(photo), width, height, logo)
        val counts = IntArray(9)
        val row = IntArray(width)
        for (y in 0 until height) {
            photo.getPixels(row, 0, width, 0, y, width, 1)
            for (x in 0 until width) if (Color.green(row[x]) > 130) counts[y * 3 / height * 3 + x * 3 / width]++
        }
        return counts.map { it * 9.0 / (width * height) }
    }

    @Test fun textStaysInItsPlace() {
        for (place in Place.entries) for (turn in listOf(0, 45, -90)) {
            val found = light(PhotoMark(text = "© Me", size = 14, place = place, turn = turn))
            assertTrue("$place $turn $found", found[place.ordinal] > 0.01)
            for (other in Place.entries - place) assertTrue("$place $turn $other $found", found[other.ordinal] < 0.0005)
        }
    }

    @Test fun repeatsEverywhereInEveryDirection() {
        for ((w, h) in listOf(1200 to 900, 400 to 1600)) for (turn in listOf(0, 30, -90)) {
            val found = light(PhotoMark(text = "© Me", isTiled = true, turn = turn), width = w, height = h)
            assertTrue("$w $turn $found", found.all { it > 0.003 })
        }
    }

    @Test fun captionsAreAtTheTopAndBottomAndFit() {
        val mark = PhotoMark(top = "when it works", bottom = "a very long caption that has to be made smaller before it fits on three lines of a photo").turnedInto(Kind.CAPTIONS)
        assertEquals(100, mark.opacity)
        val found = light(mark)
        assertTrue("$found", found[1] > 0.02 && found[7] > 0.02 && found[4] < 0.001)
        val photo = createBitmap(1200, 900).apply { eraseColor(Color.rgb(90, 90, 90)) }.also { mark.draw(Canvas(it), 1200, 900, null) }
        assertTrue((0 until 900).none { photo.getPixel(2, it) != Color.rgb(90, 90, 90) || photo.getPixel(1197, it) != Color.rgb(90, 90, 90) })
    }

    @Test fun aLogoKeepsItsShapeAndSeeThroughParts() {
        val logo = createBitmap(400, 200).apply { for (y in 0 until 200) for (x in 0 until 200) setPixel(x, y, Color.WHITE) }
        val photo = createBitmap(1000, 1000).apply { eraseColor(Color.rgb(90, 90, 90)) }
        PhotoMark(Kind.LOGO, place = Place.TOP_LEFT, size = 20, margin = 0, opacity = 100, hasShadow = false).draw(Canvas(photo), 1000, 1000, logo)
        assertEquals(Color.WHITE, photo.getPixel(75, 75))
        assertEquals(Color.rgb(90, 90, 90), photo.getPixel(225, 75))
        assertEquals(Color.rgb(90, 90, 90), photo.getPixel(75, 155))
    }

    @Test fun nothingToDraw() {
        assertTrue(light(PhotoMark(text = " ")).all { it == 0.0 })
        assertTrue(light(PhotoMark(Kind.LOGO)).all { it == 0.0 })
    }
}
