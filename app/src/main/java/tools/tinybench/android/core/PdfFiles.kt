package tools.tinybench.android.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.IOException

class PdfProblem(val kind: Kind, cause: Throwable? = null) : Exception(kind.name, cause) {
    enum class Kind { UNREADABLE, PROTECTED, EMPTY, TOO_BIG, COULD_NOT_SAVE }
}

data class PdfSummary(val pages: Int, val bytes: Long)

/** Reads and changes PDFs. The only place that knows about PdfBox: see docs/PDF.md. */
object PdfFiles {
    fun start(context: Context) = PDFBoxResourceLoader.init(context)

    fun inspect(file: File): PdfSummary = open(file).use { PdfSummary(it.numberOfPages, file.length()) }

    /**
     * Joins the PDFs in order. Pages are copied as they are: text stays text and nothing is compressed again. Links and
     * bookmarks still go to the right page. [goOn] is asked before each file, and throws to stop.
     */
    fun merge(files: List<File>, to: File, goOn: () -> Unit = {}): PdfSummary {
        // What was copied still reads from the file it came from, so all of them stay open until the end.
        val open = mutableListOf<PDDocument>()
        try {
            val merged = PDDocument(onDisk(to)).also { open += it }
            val merger = PDFMergerUtility()
            for (file in files) {
                goOn()
                val source = open(file, scratch = to).also { open += it }
                try {
                    merger.appendDocument(merged, source)
                } catch (e: Exception) { // Damaged files can break PdfBox in many ways.
                    throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
                } catch (e: StackOverflowError) {
                    throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
                }
            }
            if (merged.numberOfPages == 0) throw PdfProblem(PdfProblem.Kind.EMPTY)
            goOn()
            try {
                merged.save(to)
            } catch (e: IOException) {
                throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE, e)
            } catch (e: RuntimeException) {
                throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
            }
            return PdfSummary(merged.numberOfPages, to.length())
        } catch (e: OutOfMemoryError) {
            throw PdfProblem(PdfProblem.Kind.TOO_BIG, e)
        } finally {
            open.asReversed().forEach { runCatching { it.close() } }
        }
    }

    /** The first page, on white, for a list or a result. Drawn by Android. */
    fun firstPage(file: File, width: Int): Bitmap = PdfPages(file).use { it.draw(0, width) }

    private fun open(file: File, scratch: File = file): PDDocument {
        val document = try {
            PDDocument.load(file, onDisk(scratch))
        } catch (e: InvalidPasswordException) {
            throw PdfProblem(PdfProblem.Kind.PROTECTED, e)
        } catch (e: OutOfMemoryError) {
            throw PdfProblem(PdfProblem.Kind.TOO_BIG, e)
        } catch (e: StackOverflowError) {
            throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
        } catch (e: Exception) { // Damaged files can break PdfBox in many ways.
            throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
        }
        val problem = when {
            document.isEncrypted && !document.currentAccessPermission.canAssembleDocument() -> PdfProblem.Kind.PROTECTED
            document.numberOfPages == 0 -> PdfProblem.Kind.EMPTY
            else -> return document
        }
        document.close()
        throw PdfProblem(problem)
    }

    /** Big files would not fit in memory. Next to [file], so it goes when the job does. */
    private fun onDisk(file: File) = MemoryUsageSetting.setupTempFileOnly().setTempDir(file.parentFile)
}

/** The pages of a PDF as pictures, with Android's own reader. It can only do one thing at a time, so calls wait. */
class PdfPages(file: File) : AutoCloseable {
    private val open = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val reader = try { PdfRenderer(open) } catch (e: Exception) { open.close(); throw e }
    private var isClosed = false
    val count = reader.pageCount

    /** Height for a width of 1. */
    @Synchronized fun shape(number: Int): Float = page(number) { it.height.toFloat() / it.width.coerceAtLeast(1) }

    @Synchronized fun draw(number: Int, width: Int): Bitmap = page(number) { page ->
        val height = (width.toLong() * page.height / page.width.coerceAtLeast(1)).coerceIn(1, MOST_HEIGHT).toInt()
        createBitmap(width, height).also {
            it.eraseColor(Color.WHITE)
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    private fun <T> page(number: Int, use: (PdfRenderer.Page) -> T): T {
        check(!isClosed) { "closed" }
        return reader.openPage(number).use(use)
    }

    @Synchronized override fun close() {
        if (isClosed) return
        isClosed = true
        reader.close()
    }

    private companion object { const val MOST_HEIGHT = 6000L }
}
