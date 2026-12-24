package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.graphics.createBitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.core.PhotoText
import tools.tinybench.android.core.PhotoText.Language
import tools.tinybench.android.core.SearchablePdf

class SearchablePdfTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext.also { PdfFiles.start(it) }
    private val folder = File(context.cacheDir, "searchable-test").apply { mkdirs() }
    private val memory = { Runtime.getRuntime().maxMemory() }
    private val lines = listOf("Invoice number 2041", "Thank you for your order", "Payment within 14 days")

    @After fun clean() { folder.deleteRecursively() }

    /** A page that is a picture of [lines], or one with real text. */
    private fun scans(vararg pages: List<String>, texts: Map<Int, String> = emptyMap(), tilt: Float = 0f) = File(folder, "scan.pdf").also { file ->
        val document = PdfDocument()
        for ((index, lines) in pages.withIndex()) {
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
            val picture = createBitmap(1240, 1754)
            Canvas(picture).run {
                drawColor(Color.rgb(240, 236, 228))
                rotate(tilt, 620f, 877f)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f; typeface = Typeface.SERIF }
                lines.forEachIndexed { line, words -> drawText(words, 150f, 300f + line * 90, paint) }
            }
            page.canvas.drawBitmap(picture, null, Rect(0, 0, 595, 842), null)
            texts[index + 1]?.let { page.canvas.drawText(it, 60f, 700f, Paint().apply { textSize = 14f }) }
            document.finishPage(page)
        }
        file.outputStream().use(document::writeTo)
        document.close()
    }

    private fun make(file: File, language: Language = Language.ENGLISH, skipsText: Boolean = true) = File(folder, "made.pdf").let { to ->
        to to PhotoText(context, language).use { SearchablePdf.make(file, to, skipsText, memory, read = it::words) }
    }
    private fun text(file: File, page: Int = 1) = PDDocument.load(file).use { document -> PDFTextStripper().run { startPage = page; endPage = page; getText(document).trim() } }

    private fun drawn(file: File, page: Int = 0): Bitmap = PdfPages(file).use { it.draw(page, 600) }

    @Test fun addsTheWordsWithoutChangingThePage() {
        val file = scans(lines)
        val (to, result) = make(file)
        assertEquals(1, result.read)
        assertEquals(12, result.words)
        assertEquals(lines, text(to).lines().map { it.trim() })
        assertTrue(drawn(file).sameAs(drawn(to)))
        assertTrue("${to.length() - file.length()}", to.length() - file.length() < 10_000)
    }

    @Test fun putsEachWordWhereItIs() {
        for (turn in listOf(0, 90, 180, 270)) {
            val file = scans(lines)
            // Turned back by the viewer, so people see it upright: the picture itself is on its side.
            val turned = File(folder, "turned.pdf")
            PDDocument.load(file).use { document ->
                val page = document.getPage(0)
                val picture = page.resources.xObjectNames.map(page.resources::getXObject).first()
                if (turn != 0) {
                    val isWide = turn % 180 != 0
                    page.mediaBox = PDRectangle(20f, 30f, if (isWide) 842f else 595f, if (isWide) 595f else 842f)
                    page.cropBox = page.mediaBox
                    page.rotation = turn
                    PDPageContentStream(document, page).use { content ->
                        val place = when (turn) {
                            90 -> Matrix(0f, 595f, -842f, 0f, 862f, 30f)
                            180 -> Matrix(-595f, 0f, 0f, -842f, 615f, 872f)
                            else -> Matrix(0f, -595f, 842f, 0f, 20f, 625f)
                        }
                        content.drawImage(picture as PDImageXObject, place)
                    }
                }
                document.save(turned)
            }
            val (to, _) = make(turned)
            assertEquals("turned $turn", lines, text(to).lines().map { it.trim() })
            // The box around the first letter of each line, as people see the page.
            val places = mutableListOf<TextPosition>()
            PDDocument.load(to).use { document ->
                object : PDFTextStripper() { override fun writeString(text: String, positions: List<TextPosition>) { places += positions; super.writeString(text, positions) } }.getText(document)
            }
            val first = places.first()
            assertTrue("turned $turn: ${first.x} ${first.y}", abs(first.x - 72) < 6 && abs(first.y - 144) < 6)
            assertTrue(drawn(turned).sameAs(drawn(to)))
        }
    }

    @Test fun leavesPagesWithTextAlone() {
        val file = scans(lines, emptyList(), listOf("Second scan with words"), texts = mapOf(1 to "This one has text already"))
        val (to, result) = make(file)
        assertEquals(1, result.skipped)
        assertEquals(listOf(2), result.silent)
        assertEquals("This one has text already", text(to))
        assertEquals("Second scan with words", text(to, 3))
        val (all, read) = make(file, skipsText = false)
        assertEquals(0, read.skipped)
        assertTrue(text(all).contains("Invoice number 2041"))
        // What it made has text now.
        val again = File(folder, "again.pdf")
        make(scans(lines)).first.copyTo(again)
        assertEquals(PdfProblem.Kind.HAS_TEXT, assertThrows(PdfProblem::class.java) { make(again) }.kind)
        assertEquals(PdfProblem.Kind.NO_TEXT, assertThrows(PdfProblem::class.java) { make(scans(emptyList())) }.kind)
    }

    @Test fun knowsTheLettersOfItsLanguages() {
        for ((language, line) in listOf(Language.GERMAN to "Größe und Übergabe für Müller", Language.FRENCH to "Le café était fermé à Noël", Language.SPANISH to "El niño comió una piña mañana")) {
            assertEquals(line, text(make(scans(listOf(line)), language).first))
        }
    }

    @Test fun readsATiltedPage() {
        val (to, _) = make(scans(lines, tilt = 2f))
        assertEquals(lines.joinToString(" "), text(to).replace(Regex("\\s+"), " "))
    }

    @Test fun otherToolsFindItsWords() {
        val (to, _) = make(scans(lines))
        assertTrue(PdfText.read(to).pages[0].text.contains("Thank you for your order"))
    }

    @Test fun stops() {
        class Stop : CancellationException()
        val file = scans(lines, lines)
        val to = File(folder, "made.pdf")
        PhotoText(context, Language.ENGLISH).use { reader ->
            assertThrows(Stop::class.java) { SearchablePdf.make(file, to, true, memory, { if (it > 0) throw Stop() }, reader::words) }
        }
        assertTrue(!to.exists())
    }
}
