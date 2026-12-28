package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.Favicon

@RunWith(AndroidJUnit4::class)
class FaviconTest {
    private val blue = 0xFF4F46E5.toInt()
    private fun icon(text: String = "P", shape: Favicon.Shape = Favicon.Shape.ROUNDED, padding: Int = 14, photo: Bitmap? = null) =
        Favicon(text, photo, Favicon.Face.SANS, true, shape, Color.WHITE, blue, padding)

    @Test fun shortensToThreeLetters() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(listOf("P", "TBx", "", family), listOf(" P ", "TBxyz", "  ", family).map(Favicon::shortened))
    }

    @Test fun drawsTheLetterInTheMiddle() {
        val made = icon("H").draw(200)
        val white = (0 until 200).flatMap { y -> (0 until 200).map { it to y } }.filter { (x, y) -> made.getPixel(x, y) == Color.WHITE }
        assertEquals(100.0, (white.minOf { it.first } + white.maxOf { it.first }) / 2.0, 4.0)
        assertEquals(100.0, (white.minOf { it.second } + white.maxOf { it.second }) / 2.0, 3.0)
        assertTrue(white.minOf { it.second } >= 26 && white.minOf { it.first } >= 26)
        assertEquals(0, made.getPixel(1, 1))
        assertEquals(blue, made.getPixel(3, 100))
    }

    @Test fun usesAPicture() {
        val made = icon(photo = createBitmap(40, 20).apply { eraseColor(Color.RED) }, shape = Favicon.Shape.NONE, padding = 0).draw(100)
        assertEquals(listOf(Color.RED, 0), listOf(made.getPixel(50, 50), made.getPixel(50, 10)))
        assertEquals(blue, icon(shape = Favicon.Shape.NONE).draw(180, isSolid = true).getPixel(1, 1))
    }

    @Test fun makesAllFiles() {
        val files = icon().files("My \"best\" site/shop", "Read this")
        assertEquals(listOf("favicon.ico", "favicon-16x16.png", "favicon-32x32.png", "icon-192.png", "icon-512.png", "apple-touch-icon.png", "site.webmanifest", "README.txt"), files.keys.toList())
        fun side(name: String) = files.getValue(name).let { BitmapFactory.decodeByteArray(it, 0, it.size) }.width
        assertEquals(listOf(16, 32, 192, 512, 180), listOf("favicon-16x16.png", "favicon-32x32.png", "icon-192.png", "icon-512.png", "apple-touch-icon.png").map(::side))
        val manifest = JSONObject(files.getValue("site.webmanifest").decodeToString())
        assertEquals("My \"best\" site/shop", manifest.getString("name"))
        assertEquals("My \"best\" si", manifest.getString("short_name"))
        assertEquals("#4f46e5", manifest.getString("theme_color"))
        val ico = files.getValue("favicon.ico")
        val head = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf(0, 1, 3), (0..2).map { head.getShort(it * 2).toInt() })
        for ((index, side) in listOf(16, 32, 48).withIndex()) {
            val entry = 6 + index * 16
            assertEquals(side, ico[entry].toInt())
            val (size, at) = head.getInt(entry + 8) to head.getInt(entry + 12)
            assertEquals(side, BitmapFactory.decodeByteArray(ico, at, size).width)
        }
        assertEquals(ico.size, head.getInt(6 + 32 + 8) + head.getInt(6 + 32 + 12))
    }
}
