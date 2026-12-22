package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.ImageDetails
import tools.tinybench.android.core.ImageDetails.Removal
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageParts
import tools.tinybench.android.core.ImagesToPdf
import tools.tinybench.android.core.ImagesToPdf.Paper
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfToImages
import tools.tinybench.android.core.PdfToImages.Resolution

/** The tools that see and remove details, convert photos, and go between photos and PDFs. */
@RunWith(AndroidJUnit4::class)
class ConvertTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "convert-test").apply { mkdirs() }

    init { PdfFiles.start(context) }

    @After fun clean() { folder.deleteRecursively() }

    private fun out(ending: String) = File(folder, "out.$ending")
    private fun remove(removal: Removal, file: File) = ImageDetails.remove(removal, file, { true }, ::out)
    private fun pixels(file: File) = BitmapFactory.decodeFile(file.path).run { IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) } }
    private fun value(details: ImageDetails, name: Int) = details.sections.flatMap { it.fields }.find { it.name == name }?.value

    /** Everything a photo can hide, in the ways that kind of file has. */
    private fun telling(format: ImageFormat, orientation: Int = 6): File {
        val plain = Samples.photo(folder, "plain.jpg")
        val file = File(folder, "telling.${format.extension}")
        BitmapFactory.decodeFile(plain.path).let { picture -> file.outputStream().use { picture.compress(ImageFiles.encoder(format), 80, it) } }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_MAKE, "TestCam")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:05:01 10:00:00")
            setAttribute(ExifInterface.TAG_USER_COMMENT, "secret comment")
            setAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER, "serial123")
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            setLatLong(-33.86, 151.21)
            saveAttributes()
        }
        val bytes = file.readBytes()
        fun block(marker: Int, text: String) = byteArrayOf(-1, marker.toByte(), 0, (text.length + 2).toByte()) + text.toByteArray()
        when (format) {
            ImageFormat.JPEG -> file.writeBytes(
                bytes.copyOfRange(0, 2) + block(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x exif:GPSLatitude='secret'/>") +
                    block(0xED, "Photoshop 3.0\u0000secret city") + block(0xFE, "secret note") + bytes.copyOfRange(2, bytes.size) + "secret video".toByteArray(),
            )
            ImageFormat.PNG -> {
                val body = "tEXtComment\u0000secret note".toByteArray()
                val check = java.util.zip.CRC32().apply { update(body) }.value.toInt()
                val chunk = java.nio.ByteBuffer.allocate(body.size + 8).putInt(body.size - 4).put(body).putInt(check).array()
                file.writeBytes(bytes.copyOfRange(0, 33) + chunk + bytes.copyOfRange(33, bytes.size) + "secret end".toByteArray())
            }
            ImageFormat.WEBP -> file.appendBytes("secret end".toByteArray())
        }
        return file
    }

    private val secrets = listOf("secret", "TestCam", "serial123", "2026")
    private fun found(file: File) = file.readBytes().toString(Charsets.ISO_8859_1).let { all -> secrets.filter { it in all } }

    @Test fun removesEverythingWithoutTouchingThePicture() = ImageFormat.entries.forEach { format ->
        val photo = telling(format)
        assertEquals("$format", secrets, found(photo))
        val before = ImageDetails.read(photo)
        assertTrue(before.hasLocation)
        assertTrue("$format says there is more", before.sections.flatMap { it.fields }.any { it.name == R.string.other_hidden })
        val made = remove(Removal.EVERYTHING, photo)
        assertTrue("$format", made.isSameKind)
        assertEquals("$format", emptyList<String>(), found(made.file))
        assertTrue("$format", ImageDetails.read(made.file).isEmpty)
        // It still shows the right way up, and no pixel changed.
        ImageFiles.inspect(made.file).run { assertEquals("$format", ImageFiles.inspect(photo).run { width to height }, width to height) }
        assertEquals("$format", 6, ExifInterface(made.file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertArrayEquals("$format", pixels(photo), pixels(made.file))
    }

    @Test fun removesOnlyTheLocation() = ImageFormat.entries.forEach { format ->
        val photo = telling(format)
        val made = remove(Removal.LOCATION, photo).file
        val left = ImageDetails.read(made)
        assertFalse("$format", left.hasLocation)
        assertNull("$format", ExifInterface(made).latLong)
        assertEquals("$format", "TestCam", value(left, R.string.make))
        assertEquals("$format", "serial123", value(left, R.string.serial_number))
        assertNotNull("$format", value(left, R.string.taken))
        assertEquals("$format", 6, ExifInterface(made).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertArrayEquals("$format", pixels(photo), pixels(made))
    }

    @Test fun readsDetails() {
        val details = ImageDetails.read(telling(ImageFormat.JPEG))
        assertEquals("33.86000° S, 151.21000° E", value(details, R.string.coordinates))
        assertEquals("800 × 1200", value(details, R.string.size))
        assertEquals("secret comment", value(details, R.string.comment))
        assertNull(value(details, R.string.changed))
        assertTrue(ImageDetails.read(Samples.clear(folder, "plain.png")).isEmpty)
    }

    @Test fun savesOtherKindsAgain() {
        val made = remove(Removal.EVERYTHING, MorePhotos.raw(folder))
        assertFalse(made.isSameKind)
        assertEquals(ImageFormat.JPEG, made.format)
        assertTrue(ImageDetails.read(made.file).isEmpty)
    }

    @Test fun damagedFilesAreNotTakenApart() {
        val photo = Samples.photo(folder, "a.jpg").readBytes()
        assertNotNull(ImageParts.of(photo))
        for (length in listOf(0, 1, 3, 20, 200, photo.size / 2, photo.size - 1)) assertNull("$length", ImageParts.of(photo.copyOf(length)))
        val clear = MorePhotos.halfClear(folder).readBytes()
        for (length in listOf(8, 20, 60, clear.size - 1)) assertNull("$length", ImageParts.of(clear.copyOf(length)))
    }

    @Test fun developsACamerasRawFile() {
        val raw = MorePhotos.raw(folder)
        ImageFiles.inspect(raw).run { assertTrue("$width x $height", width in 480..512 && height in 360..384) }
        for (format in ImageFormat.entries) {
            ImageFiles.convert(raw, out(format.extension), format, 92)
            assertEquals(format.mime, ImageFiles.inspect(out(format.extension)).mime)
            assertEquals("$format", "TestCam", ExifInterface(out(format.extension)).getAttribute(ExifInterface.TAG_MAKE))
            val picture = ImageFiles.picture(out(format.extension))
            val (left, right) = listOf(40, picture.width - 40).map { Color.green(picture.getPixel(it, picture.height / 2)) }
            assertTrue("$format: $left, $right", right > left + 20)
        }
    }

    @Test fun convertsHeicTheRightWayUp() {
        val heic = MorePhotos.heic(folder)
        assumeNotNull(heic)
        assertEquals("image/heif", ImageFiles.inspect(heic!!).mime.replace("heic", "heif"))
        for (format in ImageFormat.entries) {
            ImageFiles.convert(heic, out(format.extension), format, 92)
            val picture = ImageFiles.picture(out(format.extension))
            assertEquals(512 to 512, picture.width to picture.height)
            // Turned a quarter clockwise, so the bright left is on top.
            assertTrue("$format", Color.green(picture.getPixel(256, 100)) > Color.green(picture.getPixel(256, 400)) + 80)
        }
    }

    @Test fun convertingKeepsSeeThroughPartsWhereItCan() {
        val clear = MorePhotos.halfClear(folder)
        ImageFiles.convert(clear, out("webp"), ImageFormat.WEBP, 92)
        assertTrue(ImageFiles.isSeeThrough(ImageFiles.picture(out("webp"))))
        ImageFiles.convert(clear, out("jpg"), ImageFormat.JPEG, 92)
        assertTrue(near(Color.WHITE, ImageFiles.picture(out("jpg")).getPixel(170, 50)))
    }

    private fun near(a: Int, b: Int, most: Int = 24) =
        abs(Color.red(a) - Color.red(b)) <= most && abs(Color.green(a) - Color.green(b)) <= most && abs(Color.blue(a) - Color.blue(b)) <= most

    private fun page(pdf: File, number: Int, width: Int = 600): Bitmap = tools.tinybench.android.core.PdfPages(pdf).use { it.draw(number, width) }

    @Test fun photosInAPdfShowTheRightWayUp() {
        val photos = (1..8).map { Samples.photo(folder, "$it.jpg", orientation = it) }
        val pdf = out("pdf")
        assertEquals(8, ImagesToPdf.write(photos, pdf).pages)
        photos.forEachIndexed { index, photo ->
            val expected = ImageFiles.picture(photo)
            val drawn = page(pdf, index)
            assertTrue("turn ${index + 1}", abs(drawn.height * expected.width - drawn.width * expected.height) < expected.height * 3)
            for (x in listOf(0.1f, 0.9f)) for (y in listOf(0.1f, 0.9f)) {
                fun Bitmap.around(): Pair<Int, Int> { // Average, because of the noise.
                    val small = Bitmap.createScaledBitmap(this, 12, 12, true)
                    return small.getPixel((x * 12).toInt(), (y * 12).toInt()).let { Color.red(it) to Color.blue(it) }
                }
                assertEquals("turn ${index + 1} at $x, $y", expected.around().run { first > second }, drawn.around().run { first > second })
            }
        }
    }

    @Test fun jpegsGoInAsTheyAreButWithoutTheirDetails() {
        val photo = telling(ImageFormat.JPEG)
        val pdf = out("pdf")
        ImagesToPdf.write(listOf(photo), pdf)
        assertEquals(emptyList<String>(), found(pdf))
        PDDocument.load(pdf).use { document ->
            val name = document.getPage(0).resources.xObjectNames.single()
            val image = document.getPage(0).resources.getXObject(name).cosObject as COSStream
            val stored = image.createRawInputStream().readBytes()
            assertArrayEquals(ImageParts.of(photo.readBytes())!!.clean, stored)
        }
    }

    @Test fun keepsTheColorsOfWidePhotos() {
        val wide = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.DISPLAY_P3)).apply { eraseColor(Color.GREEN) }
        val photo = File(folder, "wide.jpg").also { file -> file.outputStream().use { wide.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        ImagesToPdf.write(listOf(photo), out("pdf"))
        PDDocument.load(out("pdf")).use { document ->
            val resources = document.getPage(0).resources
            val colors = resources.getXObject(resources.xObjectNames.single()).cosObject.getDictionaryObject(COSName.COLORSPACE)
            assertEquals(COSName.ICCBASED, (colors as COSArray).getObject(0))
        }
        assertTrue(Color.green(page(out("pdf"), 0).getPixel(300, 300)) > 200)
    }

    @Test fun putsEveryKindOfPhotoInAPdf() {
        val photos = listOfNotNull(MorePhotos.halfClear(folder), telling(ImageFormat.WEBP), MorePhotos.raw(folder), MorePhotos.heic(folder))
        ImagesToPdf.write(photos, out("pdf"))
        val first = page(out("pdf"), 0)
        assertTrue(near(Color.RED, first.getPixel(150, 150)))
        assertTrue("see-through is paper", near(Color.WHITE, first.getPixel(450, 150)))
        assertEquals(photos.size, PdfFiles.inspect(out("pdf")).pages)
        assertEquals(emptyList<String>(), found(out("pdf")))
    }

    private fun shape(pdf: File) = PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { it.openPage(0).use { page -> page.width to page.height } }

    @Test fun usesThePaperAndMarginSomeoneChose() {
        val wide = Samples.photo(folder, "wide.jpg")
        fun made(paper: Paper, margin: Float) = out("pdf").also { ImagesToPdf.write(listOf(wide), it, paper, margin) }
        assertEquals(842 to 595, shape(made(Paper.A4, 0f)))
        assertEquals(792 to 612, shape(made(Paper.LETTER, 0f)))
        val (width, height) = shape(made(Paper.FIT, 36f))
        assertEquals(595, width)
        assertTrue("$height", abs(height - (523 * 2 / 3 + 72)) <= 1)
        val page = page(out("pdf"), 0, 595)
        for ((x, y) in listOf(30 to 200, 565 to 200, 300 to 30, 300 to height - 30)) assertTrue("$x, $y", near(Color.WHITE, page.getPixel(x, y)))
        for ((x, y) in listOf(42 to 200, 553 to 200, 300 to 42, 300 to height - 42)) assertFalse("$x, $y", near(Color.WHITE, page.getPixel(x, y)))
    }

    private fun pictures(pdf: File, pages: List<Int>, format: ImageFormat = ImageFormat.PNG, resolution: Resolution = Resolution.NORMAL, memory: Long = Long.MAX_VALUE) =
        PdfToImages.write(pdf, pages, format, resolution, { memory }) { File(folder, "page$it.${format.extension}") }

    @Test fun makesAPictureOfEachPage() {
        val pdf = PdfSamples.turned(folder)
        val made = pictures(pdf, listOf(1, 3))
        assertEquals(listOf("page1.png", "page3.png"), made.map { it.file.name })
        // The first page is 700 by 300 and turned, at 150 dots per inch.
        assertEquals(listOf(625 to 1458, 1458 to 625), made.map { it.image.width to it.image.height })
        for (one in made) {
            assertEquals(one.image, ImageFiles.inspect(one.file).copy(mime = one.image.mime))
            val picture = ImageFiles.picture(one.file)
            assertEquals("on white", Color.WHITE, picture.getPixel(3, 3))
            assertFalse(ImageFiles.isSeeThrough(picture))
            assertFalse(one.isReduced)
        }
    }

    @Test fun picturesSayHowBigTheyAreOnPaper() {
        val pdf = Samples.pdf(folder, "a.pdf", 1)
        val jpeg = pictures(pdf, listOf(1), ImageFormat.JPEG, Resolution.HIGH).single().file.readBytes()
        assertEquals(listOf(1, 1, 44, 1, 44), jpeg.slice(13..17).map { it.toInt() })
        val png = pictures(pdf, listOf(1)).single().file
        assertTrue("pHYs" in png.readBytes().copyOf(60).toString(Charsets.ISO_8859_1))
        assertNotNull(BitmapFactory.decodeFile(png.path))
    }

    @Test fun hugePagesGetLessDetailAndLeaveNothingWhenThereIsNoRoom() {
        val pdf = Samples.pdf(folder, "huge.pdf", 1, width = 5000, height = 3000)
        val made = pictures(pdf, listOf(1), ImageFormat.JPEG, Resolution.HIGH).single()
        assertTrue(made.isReduced)
        assertTrue(made.image.width.toLong() * made.image.height <= 40_100_000)
        made.file.delete()
        val problem = assertThrows(PdfProblem::class.java) { pictures(pdf, listOf(1), ImageFormat.JPEG, memory = 1_000_000) }
        assertEquals(PdfProblem.Kind.TOO_BIG, problem.kind)
        assertFalse(made.file.exists())
        assertThrows(PdfProblem::class.java) { pictures(Samples.broken(folder, "bad.pdf"), listOf(1)) }
    }
}
