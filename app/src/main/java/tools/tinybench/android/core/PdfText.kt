package tools.tinybench.android.core

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.IOException

/** The text of a PDF, page by page. Scans are only pictures, so they have none. */
data class PdfText(val pages: List<Page>) {
    enum class Source {
        FILE,
        /** A picture of a page. It can have a little text, such as a line that a scanner or fax put on it. */
        SCAN,
        /** A blank page. */
        NOTHING,
    }

    data class Page(val number: Int, val text: String, val source: Source)

    val isEmpty get() = pages.all { it.text.isEmpty() }
    val scans get() = pages.filter { it.source == Source.SCAN }.map { it.number }

    /** Reads the scans too, one by one. Those without any text stay scans. */
    fun readingScans(file: File, goOn: (Float) -> Unit, read: (Bitmap) -> String): PdfText {
        val count = scans.size
        var done = 0
        return PdfText(
            pages.map { page ->
                if (page.source != Source.SCAN) return@map page
                goOn(done.toFloat() / count)
                val text = read(PdfPages(file).use { it.draw(page.number - 1, SCAN_WIDTH) })
                done++
                if (text.isEmpty()) page else page.copy(text = text, source = Source.FILE)
            },
        )
    }

    /** All text, with an empty line between pages. [marked]: with a line above each page that says its number. */
    fun joined(marked: Boolean): String = pages.filter { marked || it.text.isNotEmpty() }.joinToString("\n\n") { page ->
        if (marked) "--- Page ${page.number} ---" + (if (page.text.isEmpty()) "" else "\n${page.text}") else page.text
    }

    companion object {
        /** About 270 dots per inch on A4, which small print needs. */
        private const val SCAN_WIDTH = 2200
        /** Below this, a page that is one big picture counts as a scan with a line added to it. */
        private const val LITTLE_TEXT = 200

        /** The text the file has, in the order it was written. [goOn] is told how far it is, from 0 to 1, and throws to stop. */
        fun read(file: File, scratch: File = file, goOn: (Float) -> Unit = {}): PdfText = PdfFiles.load(file, scratch = scratch).use { document ->
            if (document.numberOfPages == 0) throw PdfProblem(PdfProblem.Kind.EMPTY)
            if (document.isEncrypted && !document.currentAccessPermission.canExtractContent()) throw PdfProblem(PdfProblem.Kind.PROTECTED)
            val texts = (1..document.numberOfPages).map { number ->
                goOn((number - 1f) / document.numberOfPages)
                text(document, number)
            }
            val pictures = if (texts.any { it.length < LITTLE_TEXT }) PicturePlaces(document) { goOn(1f) }.covered else emptyMap()
            PdfText(
                texts.mapIndexed { index, text ->
                    val source = when {
                        text.length < LITTLE_TEXT && (pictures[index] ?: 0f) > 0.85f -> Source.SCAN
                        text.isNotEmpty() -> Source.FILE
                        isBlank(file, index) -> Source.NOTHING
                        else -> Source.SCAN
                    }
                    Page(index + 1, text, source)
                },
            )
        }

        internal fun text(document: PDDocument, number: Int): String = try {
            PageText.tidy(PageReader(number).getText(document))
        } catch (e: IOException) {
            throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
        } catch (e: RuntimeException) { // Damaged fonts can break PdfBox in many ways.
            throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
        } catch (e: StackOverflowError) {
            throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
        }

        /** Whether nothing at all is drawn on it. A small drawing is enough to see that. */
        private fun isBlank(file: File, index: Int): Boolean {
            val picture = PdfPages(file).use { it.draw(index, 300) }
            val pixels = IntArray(picture.width * picture.height)
            picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            return pixels.all { it and 255 >= 245 && it shr 8 and 255 >= 245 && it shr 16 and 255 >= 245 }
        }

        /** As UTF-8, which every device reads. */
        fun write(text: String, to: File): TextSummary = PdfFiles.writing(listOf(to)) {
            try { to.writeText(text) } catch (e: IOException) { throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE, e) }
            TextSummary.of(text)
        }

        /** Pages as people write them, such as "3, 5-7, 9". */
        fun words(pages: List<Int>, most: Int = 8): String {
            val parts = mutableListOf<IntRange>()
            for (page in pages) if (parts.lastOrNull()?.last == page - 1) parts[parts.lastIndex] = parts.last().first..page else parts += page..page
            return parts.take(most).joinToString(", ") { if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}" } + if (parts.size > most) "…" else ""
        }
    }
}
