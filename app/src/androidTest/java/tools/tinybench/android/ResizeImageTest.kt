package tools.tinybench.android

import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.ImageResizer.Limits
import tools.tinybench.android.core.ImageResizer.Size
import tools.tinybench.android.core.Resizing
import tools.tinybench.android.job.ToolOptions

@RunWith(AndroidJUnit4::class)
class ResizeImageTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "resize-test").apply { mkdirs() }
    private val to = File(folder, "made.jpg")

    @After fun clean() { folder.deleteRecursively() }

    @Test fun makesExactlyTheSize() {
        val photo = Samples.photo(folder, "a.jpg")
        for (size in listOf(Size(1, 1), Size(17, 400), Size(63, 41), Size(900, 700))) {
            val picture = ImageResizer.picture(photo, size)
            assertEquals(size, Size(picture.width, picture.height))
        }
    }

    /** Half black and half white in thin lines is gray from far away. Taking single pixels would give stripes. */
    @Test fun thinLinesBecomeGray() {
        val lines = createBitmap(1024, 64)
        for (x in 0 until 1024) for (y in 0 until 64) lines.setPixel(x, y, if (x % 2 == 0) Color.BLACK else Color.WHITE)
        val small = ImageResizer.scaled(lines, 100, 6)
        for (x in 5 until 95) assertTrue("${Color.red(small.getPixel(x, 3))} at $x", Color.red(small.getPixel(x, 3)) in 105..150)
        assertFalse(lines.isRecycled)
    }

    @Test fun aColorBehindSeeThroughParts() {
        val made = ImageResizer.on(0x00FF00, createBitmap(4, 4))
        assertEquals(Color.GREEN, made.getPixel(1, 1))
        assertFalse(made.hasAlpha())
    }

    @Test fun staysWithinAFormsLimits() {
        val photo = Samples.photo(folder, "a.jpg", orientation = 6)
        val original = ImageFiles.inspect(photo)
        for (limits in listOf(Limits(1200, null, 500_000.0), Limits(100, null, 500_000.0), Limits(1200, 50, 500_000.0), Limits(1200, null, 3_000.0))) {
            val made = ImageResizer.fit(photo, limits, false, to)
            val size = ImageFiles.inspect(to)
            assertTrue("$limits $size", size.width <= limits.wide && size.height <= (limits.tall ?: 99_999) && size.bytes < limits.bytes)
            assertEquals(original.width.toDouble() / original.height, size.width.toDouble() / size.height, 0.1)
            assertFalse(made.hasLocation)
        }
    }

    @Test fun keepsDetailsOnlyIfAsked() {
        val photo = Samples.photo(folder, "a.jpg")
        ImageResizer.fit(photo, Limits(1200, null, 500_000.0), false, to)
        assertEquals(null, ExifInterface(to).getAttribute(ExifInterface.TAG_MODEL))
        assertTrue(ImageResizer.fit(photo, Limits(1200, null, 500_000.0), true, to).hasLocation)
    }

    @Test fun onlyTheNumbersThatAreNeededMustBeRight() {
        val options = ToolOptions(wide = "400", tall = "x")
        assertEquals(Size(400, 300), options.resized(800, 600))
        for (wrong in listOf("", "0", "-5", "1.5", "20001", "99999999999")) assertNull(options.copy(wide = wrong).resized(800, 600))
        assertNull(options.copy(resizing = Resizing.FIT).resized(800, 600))
        assertEquals(Size(400, 300), options.copy(resizing = Resizing.PERCENT, wide = "").resized(800, 600))
    }

    @Test fun limitsOfAForm() {
        assertEquals(ImageResizer.Limits(1200, null, 500_000.0), ToolOptions().limits)
        assertEquals(ImageResizer.Limits(10, 20, 1500.0), ToolOptions(mostWide = " 10", mostTall = "20", mostKilobytes = "1,5").limits)
        for (wrong in listOf(ToolOptions(mostWide = ""), ToolOptions(mostTall = "a"), ToolOptions(mostKilobytes = "0"), ToolOptions(mostKilobytes = "NaN"), ToolOptions(mostKilobytes = "Infinity"))) assertNull(wrong.limits)
    }

    @Test fun saysWhenALimitCantBeReached() {
        val problem = runCatching { ImageResizer.fit(Samples.photo(folder, "a.jpg"), Limits(1200, null, 1.0), false, to) }.exceptionOrNull()
        assertEquals(ImageProblem.Kind.LIMIT_TOO_LOW, (problem as? ImageProblem)?.kind)
        assertFalse(to.exists())
    }
}
