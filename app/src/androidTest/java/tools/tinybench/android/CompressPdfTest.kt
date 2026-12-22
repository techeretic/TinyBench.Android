package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.math.abs
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.GrayJpeg
import tools.tinybench.android.core.PdfCompressor
import tools.tinybench.android.core.PdfCompressor.Level
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.PdfProblem

/** Ported from the iOS app's PDFCompressorTests. Looks are compared with Android's own reader. */
@RunWith(AndroidJUnit4::class)
class CompressPdfTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir, "compress-pdf-test").apply { mkdirs() }
    private val out = File(folder, "out.pdf")

    init { PdfFiles.start(app) }

    @After fun clean() { folder.deleteRecursively() }

    private enum class Kind(val stays: Boolean = false) {
        COLOR, GRAY_JPEG, LOSSLESS, GRAY, SEE_THROUGH, INVERTED, NESTED, TURNED, CMYK(true), PALETTE(true), COLOR_KEY(true)
    }

    private val width = 1200
    private val height = 900

    /** Soft shapes with some grain, as a photo has. */
    private fun bytes(numbers: Int): ByteArray {
        val random = Random(numbers)
        return ByteArray(width * height * numbers) { index ->
            val x = index / numbers % width
            val y = index / numbers / width
            (when (index % numbers) { 0 -> x * 220 / width; 1 -> y * 220 / height; else -> 120 } + random.nextInt(24)).toByte()
        }
    }

    private fun raw(document: PDDocument, bytes: ByteArray, space: COSName) =
        PDImageXObject(document, flate(bytes).inputStream(), COSName.FLATE_DECODE, width, height, 8, null)
            .apply { cosObject.setItem(COSName.COLORSPACE, space) }

    private fun flate(bytes: ByteArray) = java.io.ByteArrayOutputStream().also { out -> java.util.zip.DeflaterOutputStream(out).use { it.write(bytes) } }.toByteArray()

    private fun bitmap() = bytes(3).let { data ->
        Bitmap.createBitmap(IntArray(width * height) { Color.rgb(data[it * 3].toInt() and 255, data[it * 3 + 1].toInt() and 255, data[it * 3 + 2].toInt() and 255) }, width, height, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
    }

    private fun grayJpeg(document: PDDocument): PDImageXObject {
        val data = GrayJpeg.write(bytes(1), width, height, 95)
        return PDImageXObject(document, data.inputStream(), COSName.DCT_DECODE, width, height, 8, null).apply { cosObject.setItem(COSName.COLORSPACE, COSName.DEVICEGRAY) }
    }

    /** A page for each kind, with the picture 240 points wide and a few words. */
    private fun sample(kinds: List<Kind> = Kind.entries, name: String = "pictures.pdf") = File(folder, name).also { file ->
        PDDocument().use { document ->
            for (kind in kinds) {
                val page = PDPage(PDRectangle(300f, 400f)).also(document::addPage)
                val image = when (kind) {
                    Kind.COLOR, Kind.NESTED, Kind.TURNED -> JPEGFactory.createFromImage(document, bitmap(), 0.95f)
                    Kind.GRAY_JPEG -> grayJpeg(document)
                    Kind.LOSSLESS -> raw(document, bytes(3), COSName.DEVICERGB)
                    Kind.GRAY -> raw(document, bytes(1), COSName.DEVICEGRAY)
                    Kind.SEE_THROUGH -> raw(document, bytes(3), COSName.DEVICERGB).apply {
                        cosObject.setItem(COSName.SMASK, raw(document, bytes(1), COSName.DEVICEGRAY))
                    }
                    Kind.INVERTED -> raw(document, bytes(1), COSName.DEVICEGRAY).apply {
                        cosObject.setItem(COSName.DECODE, COSArray().apply { add(COSInteger.ONE); add(COSInteger.ZERO) })
                    }
                    Kind.CMYK -> raw(document, bytes(4), COSName.DEVICECMYK)
                    Kind.PALETTE -> raw(document, ByteArray(width * height) { (it / 97 % 2).toByte() }, COSName.DEVICEGRAY).apply {
                        cosObject.setItem(
                            COSName.COLORSPACE,
                            COSArray().apply {
                                add(COSName.INDEXED); add(COSName.DEVICERGB); add(COSInteger.ONE)
                                add(com.tom_roush.pdfbox.cos.COSString(byteArrayOf(-1, 0, 0, 0, 0, -1)))
                            },
                        )
                    }
                    Kind.COLOR_KEY -> raw(document, bytes(3), COSName.DEVICERGB).apply {
                        cosObject.setItem(COSName.MASK, COSArray().apply { repeat(3) { add(COSInteger.ZERO); add(COSInteger.get(40)) } })
                    }
                }
                PDPageContentStream(document, page).use { content ->
                    content.beginText(); content.setFont(PDType1Font.HELVETICA, 20f); content.newLineAtOffset(30f, 350f)
                    content.showText("Words on $kind"); content.endText()
                    when (kind) {
                        Kind.NESTED -> {
                            val form = PDFormXObject(document).apply { bBox = PDRectangle(300f, 400f); resources = PDResources(); setMatrix(Matrix.getScaleInstance(0.5f, 0.5f).createAffineTransform()) }
                            val key = form.resources.add(image)
                            form.stream.createOutputStream().use { it.write("q 240 0 0 180 0 0 cm /${key.name} Do Q".toByteArray()) }
                            content.drawForm(form)
                        }
                        Kind.TURNED -> content.drawImage(image, Matrix(0f, 240f, -180f, 0f, 240f, 40f))
                        else -> content.drawImage(image, 30f, 60f, 240f, 180f)
                    }
                }
            }
            document.save(file)
        }
    }

    /** Width and way of packing of every picture, page by page. */
    private fun pictures(file: File): List<List<Pair<Int, String>>> = PDDocument.load(file).use { document ->
        fun all(resources: PDResources): List<Pair<Int, String>> = resources.xObjectNames.flatMap { name ->
            when (val found = resources.getXObject(name)) {
                is PDImageXObject -> listOf(found.cosObject, found.cosObject.getDictionaryObject(COSName.SMASK)).filterIsInstance<COSStream>()
                    .map { it.getInt(COSName.WIDTH) to it.getNameAsString(COSName.FILTER) }
                is PDFormXObject -> all(found.resources)
                else -> emptyList()
            }
        }
        document.pages.map { all(it.resources) }
    }

    private fun difference(old: File, new: File, page: Int): Double {
        val (before, after) = listOf(old, new).map { file -> PdfPages(file).use { it.draw(page, 300) } }
        assertEquals(before.height, after.height)
        val (a, b) = listOf(before, after).map { picture -> IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) } }
        return a.indices.sumOf { abs(Color.red(a[it]) - Color.red(b[it])) + abs(Color.green(a[it]) - Color.green(b[it])) + abs(Color.blue(a[it]) - Color.blue(b[it])) } / 3.0 / a.size
    }

    @Test fun picturesOfEveryKindLookTheSame() {
        val source = sample()
        val original = source.readBytes()
        for (level in Level.entries) {
            val steps = mutableListOf<Float>()
            val made = PdfCompressor.compress(source, out, level) { steps += it }
            assertTrue(made.isSmaller && !made.brokeSignature)
            assertEquals(Kind.entries.size, made.summary.pages)
            assertEquals(steps.sorted(), steps)
            val before = pictures(source)
            val after = pictures(out)
            for (kind in Kind.entries) {
                val far = difference(source, out, kind.ordinal)
                assertTrue("$kind at $level: $far", far < if (kind.stays) 0.01 else 4.0)
                if (kind.stays) assertEquals("$kind", before[kind.ordinal], after[kind.ordinal])
                // At the best level these are nearly the right size, so they keep their pixels.
                else if (level != Level.BEST) assertTrue("$kind at $level: ${after[kind.ordinal]}", after[kind.ordinal].all { it.first < width })
            }
        }
        assertArrayEquals("the original is never changed", original, source.readBytes())
        assertEquals("nothing else may stay behind", setOf("pictures.pdf", "out.pdf"), folder.list()!!.toSet())
    }

    /** Read back with Android's own decoder. Text and noise are the hardest, and sizes that aren't a multiple of 8. */
    @Test fun writesGrayJpegsThatAndroidReadsTheSame() {
        for ((wide, high) in listOf(1 to 1, 8 to 8, 203 to 117, 640 to 9)) for ((quality, most) in listOf(95 to 3.0, 65 to 12.0, 20 to 25.0)) {
            val random = Random(7)
            val pixels = ByteArray(wide * high) { (if (it / 30 % 5 == 0) 0 else it % wide * 200 / wide + random.nextInt(20)).toByte() }
            val data = GrayJpeg.write(pixels, wide, high, quality)
            val back = BitmapFactory.decodeByteArray(data, 0, data.size)
            assertEquals(wide to high, back.width to back.height)
            val far = pixels.indices.sumOf { abs((pixels[it].toInt() and 255) - Color.red(back.getPixel(it % wide, it / wide))) }.toDouble() / pixels.size
            assertTrue("$wide x $high at $quality: $far", far < most)
        }
    }

    @Test fun picturesOnlyGetThePixelsThatTheirSizeOnPaperNeeds() {
        // A page of 400 points counts as 595. The nested one is half as large.
        PdfCompressor.compress(sample(listOf(Kind.COLOR, Kind.NESTED, Kind.SEE_THROUGH)), out, Level.BALANCED)
        val sizes = pictures(out)
        assertEquals(744.0, sizes[0].single().first.toDouble(), 1.0)
        assertEquals(372.0, sizes[1].single().first.toDouble(), 1.0)
        assertEquals(listOf("DCTDecode", "FlateDecode"), sizes[2].map { it.second })
    }

    @Test fun givesTheOriginalWhenItCannotBeSmaller() {
        val first = File(folder, "first.pdf")
        assertTrue(PdfCompressor.compress(sample(listOf(Kind.COLOR, Kind.LOSSLESS)), first, Level.SMALLEST).isSmaller)
        for (level in Level.entries) {
            assertFalse(PdfCompressor.compress(first, out, level).isSmaller)
            assertArrayEquals(first.readBytes(), out.readBytes())
        }
    }

    @Test fun saysWhenOnlyTheMemoryIsTooLittle() {
        val problem = assertThrows(PdfProblem::class.java) { PdfCompressor.compress(sample(listOf(Kind.LOSSLESS)), out, Level.BALANCED, { 100_000 }) }
        assertEquals(PdfProblem.Kind.TOO_BIG, problem.kind)
        assertFalse(out.exists())
    }

    @Test fun stopsWhenAskedAndLeavesNothingBehind() {
        val source = sample(listOf(Kind.COLOR, Kind.GRAY))
        assertThrows(CancellationException::class.java) { PdfCompressor.compress(source, out, Level.BALANCED) { if (it > 0) throw CancellationException() } }
        assertEquals(setOf(source.name), folder.list()!!.toSet())
    }
}
