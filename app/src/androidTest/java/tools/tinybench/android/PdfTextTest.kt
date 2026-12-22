package tools.tinybench.android

import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.core.PdfText.Source
import tools.tinybench.android.core.Watermark
import tools.tinybench.android.core.apart

/** Ported from the iOS app's PDFTextTests, without its scans. */
@RunWith(AndroidJUnit4::class)
class PdfTextTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir, "pdf-text-test").apply { mkdirs() }

    init { PdfFiles.start(app) }

    @After fun clean() { folder.deleteRecursively() }

    /** Lines on a page, or a photo over all of it, or nothing. */
    private fun written(vararg pages: List<String>, scans: Set<Int> = emptySet()) = File(folder, "written.pdf").also { file ->
        val photo = if (scans.isEmpty()) null else BitmapFactory.decodeFile(Samples.photo(folder, "scan.jpg").path)
        val document = PdfDocument()
        pages.forEachIndexed { index, lines ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
            if (index + 1 in scans) page.canvas.drawBitmap(photo!!, null, Rect(0, 0, 595, 842), null)
            lines.forEachIndexed { row, line -> page.canvas.drawText(line, 60f, 100f + row * 24, Paint().apply { textSize = 14f }.apart(line)) }
            document.finishPage(page)
        }
        file.outputStream().use(document::writeTo)
        document.close()
    }

    @Test fun readsEveryPageAndLeavesTheFileAlone() {
        val source = Samples.pdf(folder, "Lease.pdf", 45, "Lease page")
        val before = source.readBytes()
        val steps = mutableListOf<Float>()
        val text = PdfText.read(source) { steps += it }
        assertEquals((1..45).map { "Lease page $it" }, text.pages.map { it.text })
        assertTrue(text.pages.all { it.source == Source.FILE })
        assertEquals(steps.sorted(), steps)
        assertArrayEquals(before, source.readBytes())
    }

    @Test fun keepsAccentsAndOtherLanguages() {
        val words = listOf("Café déjà vu, Ångström, Łódź, đường", "日本語の漢字 한국어", "שלום עולם ועוד")
        assertEquals(words, PdfText.read(written(words)).pages[0].text.lines())
    }

    @Test fun tellsTextScansAndBlankPagesApart() {
        val text = PdfText.read(written(listOf("Words"), emptyList(), emptyList(), listOf("Received 10:33 page 4"), scans = setOf(2, 4)))
        assertEquals(listOf(Source.FILE, Source.SCAN, Source.NOTHING, Source.SCAN), text.pages.map { it.source })
        assertEquals("a line that a fax machine added", "Received 10:33 page 4", text.pages[3].text)
        assertEquals(listOf(2, 4), text.scans)
    }

    /** Some phones have a font that joins "Th" and "ffi", and then those would be missing. */
    @Test fun whatTheAppWritesCanBeRead() {
        val source = Samples.pdf(folder, "Plain.pdf", 1, "Page")
        val to = File(folder, "marked.pdf")
        val words = "This office first 10:33"
        Watermark(words, direction = Watermark.Direction.STRAIGHT).add(source, to)
        val text = PdfText.read(to).pages[0].text.replace(Regex("\\s+"), " ")
        assertTrue(text, words in text)
    }

    @Test fun savesAsPlainText() {
        val to = File(folder, "a.txt")
        assertEquals(2, PdfText.write("Café 日本", to).words)
        assertArrayEquals("nothing in front", "Café 日本".toByteArray(), to.readBytes())
        assertEquals(PdfProblem.Kind.COULD_NOT_SAVE, assertThrows(PdfProblem::class.java) { PdfText.write("a", File(folder, "nowhere/a.txt")) }.kind)
    }

    @Test fun refusesFilesItCannotRead() {
        for ((file, kind) in listOf(Samples.broken(folder, "bad.pdf") to PdfProblem.Kind.UNREADABLE, Samples.lockedPdf(folder, "l.pdf", "x") to PdfProblem.Kind.PROTECTED)) {
            assertEquals(kind, assertThrows(PdfProblem::class.java) { PdfText.read(file) }.kind)
        }
    }
}
