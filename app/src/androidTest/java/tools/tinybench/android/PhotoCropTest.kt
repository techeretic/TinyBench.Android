package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.PhotoCrop
import tools.tinybench.android.core.PhotoTurn
import tools.tinybench.android.core.PixelArea

@RunWith(AndroidJUnit4::class)
class PhotoCropTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "crop-test").apply { mkdirs() }

    @After fun clean() { folder.deleteRecursively() }

    /** Every pixel has its own color, so one that is in the wrong place shows. */
    private fun numbered(name: String) = File(folder, name).also { file ->
        val picture = createBitmap(12, 8)
        for (y in 0 until 8) for (x in 0 until 12) picture.setPixel(x, y, Color.rgb(x * 20, y * 30, 7))
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun cutsTheSamePixelsAsAreSeenInEveryTurn() {
        val file = numbered("a.png")
        val photo = ImageFiles.picture(file)
        for (degrees in listOf(0, 90, 180, 270)) for (across in listOf(false, true)) for (down in listOf(false, true)) {
            val turn = PhotoTurn(degrees, across, down)
            val seen = PhotoCrop.turned(photo, turn)
            val crop = PhotoCrop(12, 8, turn, area = PixelArea(1, 2, 5, 4))
            assertEquals(crop.width to crop.height, seen.width to seen.height)
            val cut = crop.cut(file)
            assertEquals(5 to 4, cut.width to cut.height)
            for (y in 0 until 4) for (x in 0 until 5) assertEquals("$turn $x $y", seen.getPixel(x + 1, y + 2), cut.getPixel(x, y))
        }
    }

    /** A phone stores a photo lying on its side, with a note about which way is up. */
    @Test fun cutsAnUprightAreaFromAPhotoStoredOnItsSide() {
        val file = Samples.photo(folder, "b.jpg", orientation = 6)
        val seen = ImageFiles.picture(file)
        assertEquals(800 to 1200, seen.width to seen.height)
        val cut = PhotoCrop(800, 1200, area = PixelArea(133, 517, 301, 205)).cut(file)
        assertEquals(301 to 205, cut.width to cut.height)
        for (y in 0 until 205 step 12) for (x in 0 until 301 step 7) assertEquals("$x $y", seen.getPixel(x + 133, y + 517), cut.getPixel(x, y))
    }
}
