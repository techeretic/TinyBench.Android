package tools.tinybench.android.core

import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlin.math.ceil

/**
 * Draws something on top of a PDF's pages, such as a number. The pages themselves aren't drawn again, so text, links and forms
 * stay as they are. Android does the drawing, in a PDF of its own: any language and emoji will do, and the letters that are
 * used go along once for all pages. New text can be selected and found.
 */
object PdfStamper {
    /** A page to draw on, the way people see it: turned and cropped. In points, with 0, 0 at the top left. */
    data class Page(val number: Int, val width: Float, val height: Float)

    /** [brokeSignature] if it was signed, as a changed copy is no longer what was signed. */
    data class Result(val summary: PdfSummary, val brokeSignature: Boolean)

    /**
     * Saves a copy with something drawn on [pages]. Pages for which [same] gives the same value share one drawing. [goOn] is
     * told how far it is, from 0 to 1, and throws to stop.
     */
    fun stamp(
        file: File, pages: List<Int>, to: File, goOn: (Float) -> Unit = {}, same: (Page) -> Any = { it.number }, draw: (Canvas, Page) -> Unit,
    ): Result {
        val drawings = File(to.parentFile, "${to.name}.drawings")
        try {
            return PdfFiles.writing(listOf(to)) {
                PdfFiles.open(file, scratch = to).use { document ->
                    if (document.isEncrypted && !document.currentAccessPermission.canModify()) throw PdfProblem(PdfProblem.Kind.PROTECTED)
                    val isSigned = PdfFiles.isSigned(document)
                    val places = pages.map { number -> Place(number, document.getPage(number - 1)) }
                    val order = places.map { same(it.shown) }.distinct().withIndex().associate { it.value to it.index }
                    draw(places.distinctBy { same(it.shown) }.map { it.shown }, drawings, draw)
                    PDDocument.load(drawings, PdfFiles.onDisk(to)).use { drawn ->
                        val layers = LayerUtility(document)
                        val forms = HashMap<Int, PDFormXObject>()
                        places.forEachIndexed { index, place ->
                            goOn(index.toFloat() / places.size)
                            val key = order.getValue(same(place.shown))
                            place.add(forms.getOrPut(key) { layers.importPageAsForm(drawn, key) }, document)
                        }
                        document.isAllSecurityToBeRemoved = true
                        PdfFiles.save(document, to)
                    }
                    val summary = PdfFiles.inspect(to)
                    if (summary.pages != document.numberOfPages) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
                    Result(summary, isSigned)
                }
            }
        } finally {
            drawings.delete()
        }
    }

    private fun draw(pages: List<Page>, to: File, draw: (Canvas, Page) -> Unit) {
        val document = PdfDocument()
        try {
            for ((index, page) in pages.withIndex()) {
                val sheet = document.startPage(PdfDocument.PageInfo.Builder(whole(page.width), whole(page.height), index + 1).create())
                draw(sheet.canvas, page)
                document.finishPage(sheet)
            }
            to.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    /** Android's pages are whole points. What is drawn starts at the top left, so the rest is on the other sides. */
    private fun whole(size: Float) = ceil(size).toInt().coerceAtLeast(1)

    private class Place(number: Int, private val page: PDPage) {
        /** A crop that misses the paper leaves nothing. Then the whole page is shown. */
        private val box: PDRectangle = page.cropBox.takeIf { it.width > 0 && it.height > 0 } ?: page.mediaBox
        private val turn = page.rotation.mod(360)
        val shown = if (turn % 180 == 0) Page(number, box.width, box.height) else Page(number, box.height, box.width)

        /** From the page as people see it, counted from the bottom left, to the page's own coordinates. */
        private val toPage = when (turn) {
            90 -> Matrix(0f, 1f, -1f, 0f, box.upperRightX, box.lowerLeftY)
            180 -> Matrix(-1f, 0f, 0f, -1f, box.upperRightX, box.upperRightY)
            270 -> Matrix(0f, -1f, 1f, 0f, box.lowerLeftX, box.upperRightY)
            else -> Matrix(1f, 0f, 0f, 1f, box.lowerLeftX, box.lowerLeftY)
        }

        fun add(drawing: PDFormXObject, document: PDDocument) {
            if (!isTidy(page)) wrap(document)
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
                content.beginMarkedContent(COSName.ARTIFACT)
                content.saveGraphicsState()
                content.transform(toPage)
                content.transform(Matrix.getTranslateInstance(0f, shown.height - whole(shown.height)))
                content.drawForm(drawing)
                content.restoreGraphicsState()
                content.endMarkedContent()
            }
        }

        /** What a page draws can leave everything after it moved, clipped or hidden. As a drawing of its own, it can't. */
        private fun wrap(document: PDDocument) {
            val whole = PDFormXObject(document)
            whole.stream.createOutputStream(COSName.FLATE_DECODE).use { out -> page.contents?.use { it.copyTo(out) } }
            whole.resources = page.resources ?: PDResources()
            whole.bBox = page.mediaBox
            page.resources = PDResources()
            page.setContents(PDStream(document))
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { it.drawForm(whole) }
        }
    }

    /** Whether a page closes everything it opens, and nothing else. */
    private fun isTidy(page: PDPage): Boolean = try {
        var saved = 0
        var texts = 0
        var marks = 0
        var isTidy = true
        val parser = PDFStreamParser(page)
        while (isTidy) {
            val token = parser.parseNextToken() ?: break
            when ((token as? Operator)?.name) {
                "q" -> saved++
                "Q" -> saved--
                "BT" -> texts++
                "ET" -> texts--
                "BMC", "BDC" -> marks++
                "EMC" -> marks--
            }
            isTidy = saved >= 0 && texts in 0..1 && marks >= 0
        }
        isTidy && saved == 0 && texts == 0 && marks == 0
    } catch (_: Exception) { // It can't be read, so it can't be trusted either.
        false
    }
}
