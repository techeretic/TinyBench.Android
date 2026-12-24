package tools.tinybench.android.core

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.text.Normalizer

/**
 * Puts the text of scanned pages behind them, where nobody sees it but every PDF app finds it. The pages themselves stay as they are:
 * nothing is drawn or compressed again. Follows the website.
 */
object SearchablePdf {
    /** What was read on [read] pages. Those in [silent] have none that could be read, and [skipped] had text already. */
    data class Result(val summary: PdfSummary, val brokeSignature: Boolean, val read: Int, val words: Int, val silent: List<Int>, val skipped: Int)

    /** With fewer letters than this, a page counts as one without text. */
    private const val LITTLE = 8
    private const val DOTS = 300
    /** Of a picture to read. A larger page gets fewer dots, as more only costs time. */
    private const val LONGEST = 3508f

    /** [goOn] is told how far it is, from 0 to 1, and throws to stop. */
    fun make(file: File, to: File, skipsText: Boolean, memory: () -> Long, goOn: (Float) -> Unit = {}, read: (Bitmap) -> List<PhotoText.Word>): Result = PdfFiles.writing(listOf(to)) {
        PdfFiles.open(file, scratch = to).use { document ->
            if (document.isEncrypted && !document.currentAccessPermission.canModify()) throw PdfProblem(PdfProblem.Kind.PROTECTED)
            val isSigned = PdfFiles.isSigned(document)
            val count = document.numberOfPages
            var done = 0; var words = 0; var skipped = 0
            val silent = mutableListOf<Int>()
            PdfPages(file).use { pages ->
                for (number in 1..count) {
                    goOn((number - 1f) / count)
                    if (skipsText && PdfText.text(document, number).count { !it.isWhitespace() } > LITTLE) { skipped++; continue }
                    val place = PdfStamper.Place(number, document.getPage(number - 1))
                    val dots = minOf(DOTS.toFloat(), LONGEST * 72 / maxOf(place.shown.width, place.shown.height, 1f)).toInt().coerceAtLeast(1)
                    val picture = pages.picture(number - 1, dots, memory()).bitmap
                    val found = try { read(picture) } finally { picture.recycle() }
                    if (found.isEmpty()) { silent += number; continue }
                    add(found, place, picture.width / place.shown.width, picture.height / place.shown.height, document)
                    words += found.size
                    done++
                }
            }
            if (done == 0) throw PdfProblem(if (skipped == count) PdfProblem.Kind.HAS_TEXT else PdfProblem.Kind.NO_TEXT)
            document.isAllSecurityToBeRemoved = true
            PdfFiles.save(document, to)
            val summary = PdfFiles.inspect(to)
            if (summary.pages != count) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
            Result(summary, isSigned, done, words, silent, skipped)
        }
    }

    /** The words of a line share their size and the line they stand on, so other apps read them as one line. */
    private fun add(words: List<PhotoText.Word>, place: PdfStamper.Place, across: Float, down: Float, document: PDDocument) {
        val font = PDType1Font.HELVETICA
        PdfStamper.tidy(place.page, document)
        PDPageContentStream(document, place.page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
            content.saveGraphicsState()
            content.transform(place.toPage)
            content.beginText()
            content.setRenderingMode(RenderingMode.NEITHER)
            for (line in lines(words)) {
                val bottom = middle(line.map { it.place.bottom })
                val height = middle(line.map { it.place.height() })
                // On a tilted scan the words of a line stand higher and higher.
                val isTilted = line.maxOf { it.place.bottom } - line.minOf { it.place.bottom } > height
                val size = height / down * 0.9f
                if (size < 0.5f) continue
                for (word in line) {
                    val text = written(word.text, font)
                    val width = word.place.width() / across
                    val natural = if (text.isEmpty()) 0f else font.getStringWidth(text) / 1000 * size
                    if (natural <= 0 || width < 0.5f) continue
                    content.setFont(font, size)
                    // As wide as the word in the picture, so that selecting it marks that one.
                    content.setHorizontalScaling(width / natural * 100)
                    content.setTextMatrix(Matrix.getTranslateInstance(word.place.left / across, place.shown.height - (if (isTilted) word.place.bottom else bottom) / down))
                    content.showText(text)
                }
            }
            content.endText()
            content.restoreGraphicsState()
        }
    }

    private fun lines(words: List<PhotoText.Word>): List<List<PhotoText.Word>> {
        val lines = mutableListOf<MutableList<PhotoText.Word>>()
        for (word in words) if (lines.isEmpty() || word.startsLine) lines += mutableListOf(word) else lines.last() += word
        return lines
    }

    private fun middle(all: List<Float>) = all.sorted()[all.size / 2]

    /** This font has every letter of the languages that can be read. For the odd other sign there is a plain one, or none. */
    private fun written(text: String, font: PDFont): String = buildString {
        for (sign in text) {
            if (has(font, "$sign")) append(sign)
            else Normalizer.normalize("$sign", Normalizer.Form.NFKD).filter { it.code < 128 && !it.isISOControl() }.let(::append)
        }
    }
    private fun has(font: PDFont, sign: String) = sign[0] >= ' ' && try { font.encode(sign); true } catch (_: IllegalArgumentException) { false }
}
