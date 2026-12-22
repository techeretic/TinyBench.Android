package tools.tinybench.android

import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.ImageCompressor
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageProblem

@RunWith(AndroidJUnit4::class)
class ImageTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "image-test").apply { mkdirs() }

    @After fun clean() { folder.deleteRecursively() }

    private fun compress(file: File, format: ImageFormat?, quality: Int = 70, longest: Int? = null) =
        ImageCompressor.compress(file, format, quality, longest) { File(folder, "out.$it") }

    @Test fun makesAPhotoSmaller() {
        val photo = Samples.photo(folder, "a.jpg")
        val result = compress(photo, ImageFormat.JPEG, 40)
        assertTrue(result.isSmaller)
        assertTrue(result.file.length() < photo.length())
    }

    @Test fun keepsTheOriginalWhenCompressingWouldMakeItBigger() {
        val small = Samples.photo(folder, "small.jpg", quality = 10)
        val result = compress(small, ImageFormat.JPEG, 100)
        assertFalse(result.isSmaller)
        assertArrayEquals(small.readBytes(), result.file.readBytes())
    }

    @Test fun keepsDateCameraAndLocationInEveryFormat() = listOf(ImageFormat.JPEG, ImageFormat.WEBP, ImageFormat.PNG).forEach { format ->
        val out = compress(Samples.photo(folder, "a.jpg"), format).file
        assertEquals(format.mime, ImageFiles.inspect(out).mime)
        val details = ExifInterface(out)
        assertEquals("TestCam", details.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("2026:05:01 10:00:00", details.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertNotNull("$format lost the location", details.latLong)
    }

    @Test fun turnsSidewaysPhotosUprightInEveryFormat() = listOf(ImageFormat.JPEG, ImageFormat.WEBP, ImageFormat.PNG).forEach { format ->
        val photo = Samples.photo(folder, "a.jpg", orientation = 6)
        ImageFiles.inspect(photo).run { assertEquals(800 to 1200, width to height) }
        val out = compress(photo, format).file
        ImageFiles.inspect(out).run { assertEquals("$format", 800 to 1200, width to height) }
        // Turned a quarter clockwise, what was on the left is on top.
        val picture = ImageFiles.picture(out)
        assertTrue("$format", Color.red(picture.getPixel(400, 200)) > Color.blue(picture.getPixel(400, 200)))
        assertTrue("$format", Color.blue(picture.getPixel(400, 1000)) > Color.red(picture.getPixel(400, 1000)))
    }

    @Test fun makesThePictureSmallerOnItsLongerSideButNeverBigger() {
        val photo = Samples.photo(folder, "a.jpg")
        ImageFiles.inspect(compress(photo, null, longest = 600).file).run { assertEquals(600 to 400, width to height) }
        ImageFiles.inspect(compress(photo, null, longest = 5000).file).run { assertEquals(1200 to 800, width to height) }
    }

    @Test fun seeThroughPartsTurnWhiteInAJpegAndStayInAWebp() {
        val clear = Samples.clear(folder, "clear.png")
        assertEquals(Color.WHITE, ImageFiles.picture(compress(clear, ImageFormat.JPEG).file).getPixel(25, 25))
        val automatic = compress(clear, null)
        assertEquals(ImageFormat.WEBP, automatic.format)
        assertEquals(0, Color.alpha(ImageFiles.picture(automatic.file).getPixel(25, 25)))
    }

    @Test fun turnsAPngWithNothingSeeThroughIntoAJpeg() {
        val solid = File(folder, "solid.png")
        val picture = android.graphics.Bitmap.createBitmap(80, 40, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        solid.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(ImageFormat.JPEG, compress(solid, null).format)
    }

    @Test fun saysAFileIsNotAnImage() {
        val problem = assertThrows(ImageProblem::class.java) { ImageFiles.inspect(Samples.broken(folder, "a.jpg")) }
        assertEquals(ImageProblem.Kind.UNREADABLE, problem.kind)
    }
}
