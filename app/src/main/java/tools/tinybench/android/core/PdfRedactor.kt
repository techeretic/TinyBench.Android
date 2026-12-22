package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import java.util.zip.DeflaterOutputStream
import kotlin.math.ceil
import kotlin.math.floor

/** Hides what is under it. Where it is, is up to [PageItems]. */
data object BlackBox

/**
 * Takes things out of a PDF for good. Each page with a black box becomes a picture with the box painted in, so nothing that
 * was on it is left. The other pages go into the new file with only what they need themselves.
 */
object PdfRedactor {
    data class Left(val text: String, val pages: List<Int>)

    data class Result(
        val summary: PdfSummary,
        /** The numbers of the pages that are pictures now. */
        val pictures: List<Int>,
        /** What was looked for or boxed, and still is on pages without a box. */
        val left: List<Left>,
        /** Those that are in the name of the file. */
        val named: List<String>,
        val brokeSignature: Boolean,
        /** Pages without a box that lost a form field, as it is also on a page with one. */
        val lostFields: List<Int>,
        val lostMedia: Boolean,
    )

    /** Sharp enough to read and print. */
    const val DOTS_PER_INCH = 220
    val IMAGE: COSName = COSName.getPDFName("Page")

    /**
     * Saves a new PDF. [looked] is what someone searched for. Afterwards it is opened and checked. If anything about it isn't
     * certain, there is no file, and this throws `NOT_SAFE`. [beforeCheck] lets tests spoil it, to prove that.
     */
    fun save(
        file: File, boxes: List<PageItems.Item<BlackBox>>, looked: List<String>, to: File, memory: () -> Long, beforeCheck: (File) -> Unit = {},
        goOn: (Float) -> Unit = {},
    ): Result = PdfFiles.writing(listOf(to)) {
        val frames = boxes.groupBy({ it.page }, { it.frame }).toSortedMap()
        var isSigned = false
        var lostFields = emptyList<Int>()
        var lostMedia = false
        var changed = emptySet<Int>()
        val words = LinkedHashMap<List<Int>, String>()
        for (word in looked) words.putIfAbsent(FoldedText.pattern(word), word)
        PdfFiles.open(file, scratch = to).use { source ->
            if (source.isEncrypted && !source.currentAccessPermission.canModify()) throw PdfProblem(PdfProblem.Kind.PROTECTED)
            if (frames.isEmpty() || frames.keys.any { it !in 1..source.numberOfPages }) throw PdfProblem(PdfProblem.Kind.NOT_SAFE)
            isSigned = PdfFiles.isSigned(source)
            PDDocument(PdfFiles.onDisk(to)).use { target ->
                PdfPages(file).use { pictures ->
                    if (pictures.count != source.numberOfPages) throw PdfProblem(PdfProblem.Kind.UNREADABLE)
                    val keeper = PageKeeper(source, target)
                    val pages = source.pages.mapIndexed { index, page ->
                        goOn(0.6f * index / source.numberOfPages)
                        val areas = frames[index + 1]
                        val new = if (areas == null) keeper.page(page) else picture(pictures, index, PageSpace(page).size, areas, target, memory())
                        page.cosObject.getDictionaryObject("UserUnit")?.let { new.cosObject.setItem("UserUnit", it) }
                        new.also(target::addPage)
                    }
                    val notes = KeptNotes(source, keeper, pages, frames.keys)
                    for (number in 1..source.numberOfPages) if (number !in frames) notes.add(number)
                    val root = target.documentCatalog.cosObject
                    notes.formSettings()?.let { root.setItem("AcroForm", it) }
                    keeper.layerSettings()?.let { root.setItem("OCProperties", it) }
                    lostFields = notes.lostFields.toList()
                    lostMedia = notes.lostMedia
                    changed = notes.changed
                }
                target.version = maxOf(source.version, 1.5f)
                PdfFiles.save(target, to)
            }
            for (word in covered(source, frames)) words.putIfAbsent(FoldedText.pattern(word), word)
        }
        goOn(0.65f)
        beforeCheck(to)
        try {
            RedactionCheck(file, to, frames, changed, memory).run { goOn(0.65f + it * 0.25f) }
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: PdfProblem) {
            throw if (e.kind == PdfProblem.Kind.TOO_BIG) e else PdfProblem(PdfProblem.Kind.NOT_SAFE, e)
        } catch (e: Exception) {
            throw PdfProblem(PdfProblem.Kind.NOT_SAFE, e)
        }
        val left = PdfSearch.pagesWith(words.values.toList(), to) { goOn(0.9f + it * 0.1f) }
        val name = FoldedText(to.nameWithoutExtension)
        Result(
            PdfFiles.inspect(to), frames.keys.toList(), left.map { Left(it.key, it.value) }, words.filterKeys(name::has).values.toList(),
            isSigned, lostFields, lostMedia,
        )
    }

    /**
     * Whole pixels, so none that a box touches is left. Never outside the picture. Android's reader rounds the size of a page, and
     * since Android 17 that moves what is on it by up to the part that was rounded off. So a box is that much larger, and a pixel.
     */
    fun pixels(frame: Frame, size: PageSize, width: Int, height: Int): Rect {
        val across = (size.width - floor(size.width)) / size.width * width + 1
        val down = (size.height - floor(size.height)) / size.height * height + 1
        return Rect(
            floor(frame.left / size.width * width - across).toInt().coerceIn(0, width), floor(frame.top / size.height * height - down).toInt().coerceIn(0, height),
            ceil(frame.right / size.width * width + across).toInt().coerceIn(0, width), ceil(frame.bottom / size.height * height + down).toInt().coerceIn(0, height),
        )
    }

    /** A page with nothing but a picture of what was there, upright, with the boxes painted in. */
    private fun picture(pages: PdfPages, index: Int, size: PageSize, boxes: List<Frame>, target: PDDocument, memory: Long): PDPage {
        val picture = pages.picture(index, DOTS_PER_INCH, memory).bitmap
        try {
            val canvas = Canvas(picture)
            val black = Paint().apply { color = Color.BLACK; isAntiAlias = false }
            for (box in boxes) canvas.drawRect(pixels(box, size, picture.width, picture.height), black)
            val image = target.document.createCOSStream()
            for ((key, name) in listOf("Type" to "XObject", "Subtype" to "Image", "Filter" to "FlateDecode")) image.setItem(COSName.getPDFName(key), COSName.getPDFName(name))
            image.setInt(COSName.WIDTH, picture.width)
            image.setInt(COSName.HEIGHT, picture.height)
            image.setInt(COSName.BITS_PER_COMPONENT, 8)
            val colors = pack(picture, image)
            image.setItem(COSName.COLORSPACE, if (colors == 1) COSName.DEVICEGRAY else COSName.DEVICERGB)
            image.setItem(
                COSName.DECODE_PARMS,
                COSDictionary().apply {
                    for ((key, value) in listOf("Predictor" to 15, "Colors" to colors, "BitsPerComponent" to 8, "Columns" to picture.width)) {
                        setItem(COSName.getPDFName(key), COSInteger.get(value.toLong()))
                    }
                },
            )
            val drawing = target.document.createCOSStream()
            drawing.createOutputStream().use { it.write("q ${size.width.toBigDecimal().toPlainString()} 0 0 ${size.height.toBigDecimal().toPlainString()} 0 0 cm /${IMAGE.name} Do Q".toByteArray()) }
            return PDPage(PDRectangle(size.width, size.height)).apply {
                cosObject.setItem(COSName.CONTENTS, drawing)
                cosObject.setItem(COSName.RESOURCES, COSDictionary().apply { setItem(COSName.XOBJECT, COSDictionary().apply { setItem(IMAGE, image) }) })
            }
        } finally {
            picture.recycle()
        }
    }

    /** Without losing any. A page without colours gets one byte for each pixel instead of three. Returns how many. */
    private fun pack(picture: Bitmap, to: COSStream): Int {
        val width = picture.width
        val row = IntArray(width)
        var isGray = true
        for (y in 0 until picture.height) {
            picture.getPixels(row, 0, width, 0, y, width, 1)
            if (row.any { it and 255 != it shr 8 and 255 || it and 255 != it shr 16 and 255 }) { isGray = false; break }
        }
        val colors = if (isGray) 1 else 3
        // Each line is saved as its difference from the one above, which packs better. Its first byte says so.
        val line = ByteArray(1 + width * colors).also { it[0] = 2 }
        var above = ByteArray(width * colors)
        var here = ByteArray(width * colors)
        DeflaterOutputStream(to.createRawOutputStream().buffered()).use { out ->
            for (y in 0 until picture.height) {
                picture.getPixels(row, 0, width, 0, y, width, 1)
                for (x in 0 until width) {
                    if (isGray) here[x] = row[x].toByte() else {
                        here[x * 3] = (row[x] shr 16).toByte(); here[x * 3 + 1] = (row[x] shr 8).toByte(); here[x * 3 + 2] = row[x].toByte()
                    }
                }
                for (index in here.indices) line[index + 1] = (here[index] - above[index]).toByte()
                out.write(line)
                val old = above; above = here; here = old
            }
        }
        return colors
    }

    /** The text that boxes cover, to find out where else it is. Very short pieces are everywhere. */
    private fun covered(source: PDDocument, frames: Map<Int, List<Frame>>): List<String> {
        val found = LinkedHashSet<String>()
        for ((number, boxes) in frames) {
            if (found.size >= 60) break
            val letters = PageLetters(source, number)
            for (box in boxes) found += letters.under(box).filter { line -> line.count(Char::isLetterOrDigit) >= 4 }
        }
        return found.take(60)
    }
}
