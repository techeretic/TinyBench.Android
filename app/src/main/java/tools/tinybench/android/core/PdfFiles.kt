package tools.tinybench.android.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageTree
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlin.math.roundToInt

class PdfProblem(val kind: Kind, cause: Throwable? = null) : Exception(kind.name, cause) {
    enum class Kind { UNREADABLE, PROTECTED, EMPTY, TOO_BIG, COULD_NOT_SAVE, WRONG_PASSWORD, UNKNOWN_LOCK, NO_TEXT, HAS_TEXT, NOT_SAFE }
}

data class PdfSummary(
    val pages: Int,
    val bytes: Long,
    /** The numbers of the pages that are wider than tall as people see them. */
    val sideways: List<Int> = emptyList(),
    val isEncrypted: Boolean = false,
    /** It needs its password before anyone can see it. */
    val isLocked: Boolean = false,
)

/** Reads and changes PDFs. Only this, PageCopy and ImagesToPdf know about PdfBox: see docs/PDF.md. */
object PdfFiles {
    fun start(context: Context) = PDFBoxResourceLoader.init(context)

    fun inspect(file: File): PdfSummary = open(file).use { document ->
        val sideways = document.pages.mapIndexedNotNull { index, page ->
            val box = page.cropBox
            val isWide = if (page.rotation % 180 == 0) box.width > box.height else box.height > box.width
            if (isWide) index + 1 else null
        }
        PdfSummary(document.numberOfPages, file.length(), sideways, document.isEncrypted)
    }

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

    /**
     * Writes a PDF with these pages of another one, in this order. Pages are not redrawn, so text, forms and pictures stay
     * as they are. Links and bookmarks still go to the right page, and those to pages that are left out are removed.
     */
    fun organize(file: File, pages: List<PdfPage>, to: File, goOn: () -> Unit = {}): PdfSummary = writing(listOf(to)) {
        goOn()
        open(file, scratch = to).use { source ->
            check(pages, source)
            if (pages.map { it.number }.sorted() == (1..source.numberOfPages).toList()) {
                rearrange(source, pages)
                goOn()
                save(source, to)
            } else {
                PageCopy(source).make(pages, withBookmarks = true, onDisk(to)).use { goOn(); save(it, to) }
            }
        }
        inspect(to).also { if (it.pages != pages.size) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE) }
    }

    /** Adds the turn to the rotation these pages already have. Without pages to turn, the new file is a copy. */
    fun rotate(file: File, pages: List<Int>, by: Int, to: File, goOn: () -> Unit = {}): PdfSummary {
        if (pages.isEmpty()) {
            try { file.copyTo(to, overwrite = true) } catch (e: IOException) { throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE, e) }
            return inspect(to)
        }
        val turned = pages.toSet()
        return organize(file, (1..inspect(file).pages).map { PdfPage(it, if (it in turned) by else 0) }, to, goOn)
    }

    /**
     * Writes a new PDF for each part, in the place [place] gives for it. Bookmarks are not carried over, nor links to pages
     * that end up in another file.
     */
    fun split(file: File, parts: List<List<Int>>, place: (List<Int>) -> File, goOn: () -> Unit = {}): List<Pair<File, PdfSummary>> {
        val made = mutableListOf<File>()
        return writing(made) {
            open(file).use { source ->
                val copy = PageCopy(source)
                parts.map { part ->
                    goOn()
                    val pages = part.map { PdfPage(it) }
                    check(pages, source)
                    val to = place(part).also { made += it }
                    copy.make(pages, withBookmarks = false, onDisk(to)).use { save(it, to) }
                    to to PdfSummary(part.size, to.length())
                }
            }
        }
    }

    private fun check(pages: List<PdfPage>, source: PDDocument) {
        if (pages.isEmpty()) throw PdfProblem(PdfProblem.Kind.EMPTY)
        if (pages.any { it.number !in 1..source.numberOfPages }) throw PdfProblem(PdfProblem.Kind.UNREADABLE)
    }

    /** All pages stay, so the rest of the file can too. */
    private fun rearrange(document: PDDocument, pages: List<PdfPage>) {
        document.isAllSecurityToBeRemoved = true
        val old = document.pages.toList()
        for (page in pages) if (page.turn != 0) old[page.number - 1].run { rotation = (rotation + page.turn).mod(360) }
        if (pages.indices.all { pages[it].number == it + 1 }) return
        val root = document.pages.cosObject
        val list = COSArray()
        for (page in pages) {
            val dictionary = old[page.number - 1].cosObject
            // Pages can be in groups that share these. Now there is only one group.
            for (key in listOf(COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE)) {
                PDPageTree.getInheritableAttribute(dictionary, key)?.let { dictionary.setItem(key, it) }
            }
            list.add(dictionary)
        }
        for (page in old) page.cosObject.setItem(COSName.PARENT, root)
        for (key in listOf(COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE)) root.removeItem(key)
        root.setItem(COSName.KIDS, list)
        root.setInt(COSName.COUNT, pages.size)
        // The numbers a PDF gives its own pages go by position.
        document.documentCatalog.cosObject.removeItem(COSName.PAGE_LABELS)
    }

    fun save(document: PDDocument, to: File) = try {
        document.save(to)
    } catch (e: IOException) {
        throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE, e)
    }

    /** Leaves nothing behind when it can't finish. */
    fun <T> writing(files: List<File>, work: () -> T): T {
        var isDone = false
        try {
            return work().also { isDone = true }
        } catch (e: PdfProblem) {
            throw e
        } catch (e: ImageProblem) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw PdfProblem(PdfProblem.Kind.TOO_BIG, e)
        } catch (e: StackOverflowError) {
            throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
        } catch (e: Exception) { // Damaged files can break PdfBox in many ways.
            throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
        } finally {
            if (!isDone) files.forEach { it.delete() }
        }
    }

    /** The first page, on white, for a list or a result. Drawn by Android. */
    fun firstPage(file: File, width: Int): Bitmap = PdfPages(file).use { it.draw(0, width) }

    fun isSigned(document: PDDocument) = try { document.signatureDictionaries.isNotEmpty() } catch (_: Exception) { false }

    /** Opens it with a password. If it needs another one, that is `PROTECTED`. */
    fun load(file: File, password: String = "", scratch: File = file): PDDocument = try {
        PDDocument.load(file, password, onDisk(scratch))
    } catch (e: InvalidPasswordException) {
        throw PdfProblem(PdfProblem.Kind.PROTECTED, e)
    } catch (e: OutOfMemoryError) {
        throw PdfProblem(PdfProblem.Kind.TOO_BIG, e)
    } catch (e: StackOverflowError) {
        throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
    } catch (e: Exception) { // Damaged files can break PdfBox in many ways.
        throw PdfProblem(PdfProblem.Kind.UNREADABLE, e)
    }

    /** Opens one whose pages may be changed. */
    fun open(file: File, scratch: File = file): PDDocument {
        val document = load(file, scratch = scratch)
        val problem = when {
            document.isEncrypted && !document.currentAccessPermission.canAssembleDocument() -> PdfProblem.Kind.PROTECTED
            document.numberOfPages == 0 -> PdfProblem.Kind.EMPTY
            else -> return document
        }
        document.close()
        throw PdfProblem(problem)
    }

    /** Big files would not fit in memory. Next to [file], so it goes when the job does. */
    fun onDisk(file: File) = MemoryUsageSetting.setupTempFileOnly().setTempDir(file.parentFile)
}

/** The pages of a PDF as pictures, with Android's own reader. It can only do one thing at a time, so calls wait. */
class PdfPages(file: File, password: String? = null) : AutoCloseable {
    private val open = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val reader = try {
        if (password == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) PdfRenderer(open)
        else PdfRenderer(open, LoadParams.Builder().setPassword(password).build())
    } catch (e: Exception) { open.close(); throw e }
    private var isClosed = false
    val count = reader.pageCount

    /** Width and height as people see it, in points. */
    @Synchronized fun size(number: Int): Pair<Float, Float> = page(number) { it.width.toFloat() to it.height.toFloat() }

    /** Height for a width of 1. */
    @Synchronized fun shape(number: Int): Float = page(number) { it.height.toFloat() / it.width.coerceAtLeast(1) }

    @Synchronized fun draw(number: Int, width: Int): Bitmap = page(number) { page ->
        val height = (width.toLong() * page.height / page.width.coerceAtLeast(1)).coerceIn(1, MOST_HEIGHT).toInt()
        createBitmap(width, height).also {
            it.eraseColor(Color.WHITE)
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    class Picture(val bitmap: Bitmap, val dotsPerInch: Double)

    /** A page to keep, on white. A huge one gets fewer dots per inch, and one that [memory] has no room for throws. */
    @Synchronized fun picture(number: Int, dotsPerInch: Int, memory: Long): Picture = page(number) { page ->
        val wanted = dotsPerInch / 72.0
        val scale = minOf(
            wanted, Math.sqrt(MOST_PIXELS / page.width.coerceAtLeast(1) / page.height.coerceAtLeast(1)), LONGEST / maxOf(page.width, page.height, 1),
        )
        val width = (page.width * scale).roundToInt().coerceAtLeast(1)
        val height = (page.height * scale).roundToInt().coerceAtLeast(1)
        // Twice the picture, as a scan on the page is unpacked too, and it is packed again to be saved.
        if (width.toLong() * height * 8 + 40_000_000 > memory) throw PdfProblem(PdfProblem.Kind.TOO_BIG)
        val picture = createBitmap(width, height)
        picture.eraseColor(Color.WHITE)
        page.render(picture, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        picture.setHasAlpha(false)
        Picture(picture, if (scale < wanted) scale * 72 else dotsPerInch.toDouble())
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

    private companion object {
        const val MOST_HEIGHT = 6000L
        /** About A2 at 300 dots per inch. In memory it takes 160 MB. */
        const val MOST_PIXELS = 40_000_000.0
        /** Longer than this, some formats and apps give up. */
        const val LONGEST = 30_000.0
    }
}
