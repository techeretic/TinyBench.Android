package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.ScreenshotStyle
import tools.tinybench.android.core.ScreenshotStyle.Ground
import tools.tinybench.android.core.ScreenshotStyle.Mark

@RunWith(AndroidJUnit4::class)
class ScreenshotStyleTest {
    /** Thin lines and dots, which would show any change. */
    private fun shot(text: String = "", width: Int = 800, height: Int = 500) = createBitmap(width, height).apply {
        eraseColor(Color.WHITE)
        for (y in 0 until height step 2) for (x in y / 2 % 2 until width step 7) if (y !in 60..140) setPixel(x, y, Color.rgb(x * 3 % 255, y * 5 % 255, 90))
        if (text.isNotEmpty()) Canvas(this).drawText(text, 100f, 110f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = Color.BLACK })
    }
    private fun pixels(of: Bitmap, x: Int = 0, y: Int = 0, w: Int = of.width, h: Int = of.height) = IntArray(w * h).also { of.getPixels(it, 0, w, x, y, w, h) }

    @Test fun laysOut() {
        ScreenshotStyle(density = 2, padding = 50, frame = ScreenshotStyle.Frame.LIGHT).layout(1000, 600).let {
            assertEquals(ScreenshotStyle.Layout(600, 436, 50, 50, 500.0, 300.0, 36), it)
        }
        val square = ScreenshotStyle(padding = 0, shape = ScreenshotStyle.Shape.SQUARE)
        assertEquals(ScreenshotStyle.Layout(1000, 1000, 0, 200, 1000.0, 600.0, 0), square.layout(1000, 600))
        assertEquals(3.0, square.copy(scale = 3).fittingScale(1000, 600), 0.0)
        assertEquals(4.0, square.copy(scale = 5).fittingScale(1000, 600), 0.0)
        assertEquals(listOf(3, 2, 1), listOf(1080 to 2400, 2880 to 1800, 800 to 600).map { (w, h) -> ScreenshotStyle.suiting(w, h).density })
    }

    @Test fun keepsEveryPixelAtItsOwnSize() {
        for (density in 1..3) {
            val style = ScreenshotStyle(density = density, scale = density, frame = ScreenshotStyle.Frame.DARK, address = "example.com")
            val shot = shot(width = 600, height = 360)
            val drawn = style.draw(shot, null, density.toDouble())
            val (x, y) = drawn.place.left.toInt() to drawn.place.top.toInt()
            assertEquals(600f, drawn.place.width(), 0f)
            assertTrue(pixels(shot, 100, 60, 400, 200).contentEquals(pixels(drawn.picture, x + 100, y + 60, 400, 200)))
        }
    }

    @Test fun paintsBackgrounds() {
        fun corner(style: ScreenshotStyle, photo: Bitmap? = null) = style.draw(shot(), photo, 1.0).picture.getPixel(1, 1)
        assertEquals(0, corner(ScreenshotStyle(ground = Ground.NONE)))
        assertEquals(Color.rgb(0x12, 0x34, 0x56), corner(ScreenshotStyle(ground = Ground.COLOR, color = 0x123456)))
        val dusk = corner(ScreenshotStyle())
        assertTrue(abs(Color.red(dusk) - 0x4F) < 4 && abs(Color.blue(dusk) - 0xE5) < 4)
        val green = createBitmap(50, 90).apply { eraseColor(Color.GREEN) }
        for (blur in listOf(0, 20)) assertEquals(Color.GREEN, corner(ScreenshotStyle(ground = Ground.IMAGE, blur = blur), green))
    }

    @Test fun shadowsFallOutsideTheCard() {
        val plain = ScreenshotStyle(ground = Ground.COLOR, color = 0xFFFFFF, shadow = null).draw(shot(), null, 1.0)
        val shaded = ScreenshotStyle(ground = Ground.COLOR, color = 0xFFFFFF).draw(shot(), null, 1.0)
        val below = plain.place.bottom.toInt() + 8
        assertEquals(255, Color.red(plain.picture.getPixel(464, below)))
        assertTrue(Color.red(shaded.picture.getPixel(464, below)) in 150..250)
    }

    /** Two screenshots that only differ in the number, hidden the same way: what still differs is what it could be read from. */
    private fun leftOver(kind: Mark.Kind?): Double {
        val (one, two) = listOf("1234 5678 9012", "8087 3365 2741").map { text ->
            val style = ScreenshotStyle(density = 2, marks = if (kind == null) emptyList() else listOf(Mark(kind, 420, 135, 80, 65, 0xE11D48)))
            pixels(style.marked(shot(text)), 80, 65, 340, 70)
        }
        return one.indices.sumOf { abs(Color.red(one[it]) - Color.red(two[it])) } / one.size.toDouble()
    }

    @Test fun hidesText() {
        val open = leftOver(null)
        assertTrue("$open", open > 15)
        assertEquals(0.0, leftOver(Mark.Kind.COVER), 0.0)
        for (kind in listOf(Mark.Kind.BLUR, Mark.Kind.PIXELATE)) leftOver(kind).let { assertTrue("$kind $it of $open", it < open / 4) }
    }

    @Test fun drawsMarksWhereTheyBelong() {
        val shot = createBitmap(400, 300).apply { eraseColor(Color.WHITE) }
        val red = 0xFFFF0000.toInt()
        val style = ScreenshotStyle(marks = listOf(Mark(Mark.Kind.BOX, 50, 50, 150, 100, 0xFF0000), Mark(Mark.Kind.ARROW, 200, 200, 300, 200, 0xFF0000), Mark(Mark.Kind.COVER, -20, 250, 40, 400, 0x00FF00)))
        val made = style.marked(shot)
        assertEquals(red, made.getPixel(100, 50))
        assertEquals(Color.WHITE, made.getPixel(100, 75))
        assertEquals(red, made.getPixel(292, 200))
        assertEquals(Color.GREEN, made.getPixel(0, 299))
        assertEquals(Color.WHITE, shot.getPixel(100, 50))
    }
}
