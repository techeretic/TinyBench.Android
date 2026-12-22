package tools.tinybench.android

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.BlackBox
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageItems
import tools.tinybench.android.core.PageReader
import tools.tinybench.android.core.PageSpace
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfRedactor
import tools.tinybench.android.core.PdfSearch
import tools.tinybench.android.core.PdfStamper

/** Ported from the iOS app's RedactionTests and PDFSearchTests. */
@RunWith(AndroidJUnit4::class)
class RedactTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir, "redact-test").apply { mkdirs() }
    private val output = File(folder, "redacted.pdf")
    private val box = Frame(30f, 30f, 230f, 70f)

    init { PdfFiles.start(app) }

    @After fun clean() { folder.deleteRecursively() }

    private fun boxes(file: File, vararg frames: Pair<Int, Frame>) = PDDocument.load(file).use { document ->
        PageItems<BlackBox>().addCut(BlackBox, frames.map { (page, frame) -> PageItems.Cut(page, frame, PageSpace(document.getPage(page - 1)).size) }).all
    }

    private fun save(file: File, vararg frames: Pair<Int, Frame>, looked: List<String> = emptyList(), memory: Long = 2_000_000_000, spoil: (File) -> Unit = {}) =
        PdfRedactor.save(file, boxes(file, *frames), looked, output, { memory }, spoil)

    private fun texts(file: File) = PDDocument.load(file).use { document -> (1..document.numberOfPages).map { PageReader(it).getText(document).trim() } }

    @Test fun takesASecretOutOfEveryPlace() {
        for (place in SecretSample.PLACES) {
            val source = SecretSample.write(folder, place)
            assertTrue("the finder has to be able to find it in $place", SecretSample.find(source).isNotEmpty())
            val result = save(source, 1 to box, looked = listOf(SecretSample.WORD))
            assertEquals(place, emptyList<String>(), SecretSample.find(output))
            assertEquals(place, emptyList<PdfRedactor.Left>(), result.left)
            assertEquals(listOf(1), result.pictures)
        }
    }

    @Test fun takesAllOutAtOnceAndKeepsTheOtherPages() {
        val source = SecretSample.write(folder)
        val before = source.readBytes()
        val result = save(source, 1 to box)
        assertEquals(emptyList<String>(), SecretSample.find(output))
        assertArrayEquals(before, source.readBytes())
        assertEquals(listOf(3), result.lostFields)
        assertFalse(result.lostMedia || result.brokeSignature)
        assertEquals(listOf("", "Second page", "Third page"), texts(output))
        PDDocument.load(output).use { document ->
            assertEquals(3, document.getPage(1).annotations.count { it is PDAnnotationLink })
            val fields = document.documentCatalog.acroForm.fieldTree.toList()
            assertEquals(listOf("Field 1" to "Kept value"), fields.map { it.partialName to it.valueAsString })
            assertEquals(null, document.documentInformation.title)
            assertEquals(null, document.documentCatalog.documentOutline)
        }
        val shown = PdfPages(output).use { it.draw(1, 300) }
        assertEquals("the layer still shows", Color.BLUE, shown.getPixel(30, 390))
    }

    /** Pages that are turned, cropped, or of an odd size, all red, with a box right over a blue part. */
    @Test fun aBoxCoversTheSamePlaceOnEveryKindOfPage() {
        val source = File(folder, "kinds.pdf")
        PDDocument().use { document ->
            for (turn in listOf(0, 90, 180, 270)) for (crop in listOf(null, PDRectangle(20f, 30f, 200.3f, 150.7f))) {
                val page = com.tom_roush.pdfbox.pdmodel.PDPage(PDRectangle(300.3f, 200.7f)).apply { rotation = turn; crop?.let { cropBox = it } }
                document.addPage(page)
                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(document, page).use {
                    it.setNonStrokingColor(1f, 0f, 0f); it.addRect(0f, 0f, 400f, 400f); it.fill()
                    it.setNonStrokingColor(0f, 0f, 1f); it.addRect(60f, 50f, 70f, 33f); it.fill()
                }
            }
            document.save(source)
        }
        val places = PDDocument.load(source).use { document -> document.pages.mapIndexed { index, page -> index + 1 to PageSpace(page).shown(PDRectangle(60f, 50f, 70f, 33f)) } }
        save(source, *places.toTypedArray())
        PdfPages(output).use { pages ->
            for ((page, place) in places) {
                val picture = pages.draw(page - 1, 600)
                val scale = 600 / pages.size(page - 1).first
                var black = 0
                for (y in 0 until picture.height) for (x in 0 until 600) {
                    val color = picture.getPixel(x, y)
                    assertTrue("blue is left on page $page at $x, $y", Color.blue(color) < 60)
                    if (color == Color.BLACK) black++
                }
                // A little larger than asked, but never by more than a point and a bit on each side.
                val least = place.width * place.height * scale * scale
                val most = (place.width + 3) * (place.height + 3) * scale * scale
                assertTrue("page $page: $black", black > least * 0.99 && black < most)
            }
        }
    }

    @Test fun reachesTheVeryEdge() {
        val source = Samples.pdf(folder, "a.pdf", 1)
        save(source, 1 to Frame(-50f, -50f, 900f, 900f))
        val picture = PdfPages(output).use { it.draw(0, 300) }
        val pixels = IntArray(300 * picture.height).also { picture.getPixels(it, 0, 300, 0, 0, 300, picture.height) }
        assertTrue(pixels.all { it == Color.BLACK })
    }

    @Test fun aResultThatFailsItsCheckIsNeverGivenToAnyone() {
        val source = SecretSample.write(folder)
        val other = File(folder, "other.pdf")
        fun wrong(frame: Frame) { save(source, 1 to frame); output.renameTo(other) }
        fun change(work: (PDDocument) -> Unit): (File) -> Unit = { file -> val bytes = file.readBytes(); PDDocument.load(bytes).use { work(it); it.save(file) } }
        val troubles = mapOf<String, (File) -> Unit>(
            "old file" to { source.copyTo(it, true) },
            "smaller box" to { wrong(box.copy(right = 229f)); other.copyTo(it, true) },
            "box elsewhere" to { wrong(box.moved(0f, 60f)); other.copyTo(it, true) },
            // A black shape on top of a page is what this tool must never make.
            "covered text" to { PdfStamper.stamp(source, listOf(1), it) { canvas, _ -> canvas.drawRect(30f, 30f, 230f, 70f, Paint()) } },
            "note" to change { it.getPage(0).annotations = listOf(PDAnnotationText().apply { rectangle = PDRectangle(9f, 9f, 9f, 9f) }) },
            "lost page" to change { it.removePage(2) },
            "details" to change { it.documentInformation = PDDocumentInformation().apply { title = "Zorblax" } },
            "lost text" to change { it.getPage(1).cosObject.removeItem(com.tom_roush.pdfbox.cos.COSName.CONTENTS) },
            "nothing" to { it.writeBytes(ByteArray(0)) },
        )
        for ((name, spoil) in troubles) {
            val problem = assertThrows(name, PdfProblem::class.java) { save(source, 1 to box) { made -> val kept = made.readBytes(); made.writeBytes(kept); spoil(made) } }
            assertEquals(name, PdfProblem.Kind.NOT_SAFE, problem.kind)
            assertFalse(name, output.exists())
        }
        save(source, 1 to box)
        assertTrue("it works if nothing goes wrong", output.exists())
    }

    @Test fun findsWordsWhereverTheyAre() {
        val source = File(folder, "words.pdf")
        val document = PdfDocument()
        val lines = listOf(listOf("Dr. José Müller, Tel. 555", "an agree-", "ment with JOSE MULLER"), listOf("Nothing here"), emptyList())
        lines.forEachIndexed { index, text ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(300, 400, index + 1).create())
            text.forEachIndexed { row, line -> page.canvas.drawText(line, 40f, 100f + row * 30, Paint().apply { textSize = 14f }) }
            document.finishPage(page)
        }
        source.outputStream().use(document::writeTo)
        val names = PdfSearch.find("jose  müller", source)
        assertEquals(2, names.count)
        assertEquals(listOf(1), names.pages)
        assertEquals(listOf(3), names.silent)
        assertTrue(names.places[0].frame.contains(90f, 96f) && names.places[1].frame.contains(120f, 156f))
        assertFalse("not the whole line", names.places[0].frame.contains(200f, 96f))
        assertEquals("one match on two lines", 1 to 2, PdfSearch.find("agreement", source).run { count to places.size })
        assertEquals(0, PdfSearch.find("Zorblax", source).count)
        assertFalse(PdfSearch.canFind("  "))
        for (place in listOf("text", "hexText", "spacedText", "sharedDrawing", "inlineDescription", "note", "wideNote", "link", "fieldValue", "groupValue", "appearance")) {
            assertEquals(place, listOf(1), PdfSearch.find("zorblax", SecretSample.write(folder, place)).pages.take(1))
        }
    }

    @Test fun saysWhatIsStillThere() {
        val source = Samples.pdf(folder, "Lease.pdf", 12, "Tenant Smith")
        val result = save(source, 11 to Frame(0f, 60f, 300f, 120f), looked = listOf("tenant"))
        assertEquals(listOf("tenant" to 11), result.left.filter { it.text == "tenant" }.map { it.text to it.pages.size })
        assertEquals(12, result.summary.pages)
    }

    @Test fun stopsWithoutAFile() {
        val source = Samples.pdf(folder, "Lease.pdf", 2)
        fun kind(work: () -> Unit) = assertThrows(PdfProblem::class.java) { work() }.kind.also { assertFalse(output.exists()) }
        assertEquals(PdfProblem.Kind.NOT_SAFE, kind { save(source) })
        assertEquals(PdfProblem.Kind.TOO_BIG, kind { save(source, 1 to box, memory = 30_000_000) })
        assertEquals(PdfProblem.Kind.NOT_SAFE, kind { PdfRedactor.save(source, listOf(PageItems.Item(1, 3, box, BlackBox)), emptyList(), output, { 1L shl 40 }) })
        assertEquals(PdfProblem.Kind.PROTECTED, kind { save2(Samples.lockedPdf(folder, "locked.pdf", "")) })
        assertEquals(PdfProblem.Kind.UNREADABLE, kind { save2(Samples.broken(folder, "bad.pdf")) })
        assertThrows(CancellationException::class.java) { PdfRedactor.save(source, boxes(source, 1 to box), emptyList(), output, { 1L shl 40 }) { if (it > 0.7f) throw CancellationException() } }
        assertFalse(output.exists())
    }

    private fun save2(file: File) { PdfRedactor.save(file, listOf(PageItems.Item(1, 1, box, BlackBox)), emptyList(), output, { 1L shl 40 }) }
}
