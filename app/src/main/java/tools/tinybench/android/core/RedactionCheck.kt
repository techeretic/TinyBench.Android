package tools.tinybench.android.core

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.DataInputStream
import java.io.File
import kotlin.math.abs

/**
 * Looks at a new PDF as if someone else made it, before anyone gets it. Whatever isn't as it should be throws. [boxes] are by
 * page number, and [changed] are pages where something was left out on purpose.
 */
class RedactionCheck(
    private val old: File, private val new: File, private val boxes: Map<Int, List<Frame>>, private val changed: Set<Int>, private val memory: () -> Long,
) {
    fun run(goOn: (Float) -> Unit) = PdfFiles.load(old, scratch = new).use { before ->
        PdfFiles.load(new).use { after ->
            val count = before.numberOfPages
            need(after.numberOfPages == count && !after.isEncrypted)
            need(after.document.trailer.keySet().map { it.name }.none { it in listOf("Info", "Prev", "Encrypt") })
            need(names(after.documentCatalog.cosObject).all { it in listOf("Type", "Pages", "AcroForm", "OCProperties", "Version") })
            PdfPages(old).use { oldPages ->
                PdfPages(new).use { newPages ->
                    need(newPages.count == count)
                    // Pages without a box are compared by eye too, but not all of a very long PDF.
                    val step = maxOf(count / 40, 1)
                    for (number in 1..count) {
                        goOn((number - 1f) / count)
                        val size = PageSpace(before.getPage(number - 1)).size
                        val newSize = PageSpace(after.getPage(number - 1)).size
                        need(abs(size.width - newSize.width) < 0.01f && abs(size.height - newSize.height) < 0.01f)
                        val areas = boxes[number]
                        if (areas != null) checkPicture(after, number, size, areas, newPages)
                        else checkKept(before, after, number, if (number % step == 0 && number !in changed) oldPages to newPages else null)
                    }
                }
            }
        }
    }

    private fun need(isRight: Boolean) { if (!isRight) throw PdfProblem(PdfProblem.Kind.NOT_SAFE) }
    private fun names(value: COSDictionary?) = value?.keySet()?.map { it.name }.orEmpty()

    /** One picture and nothing else, whose own numbers are black under each box. Then the way a reader shows it. */
    private fun checkPicture(document: PDDocument, number: Int, size: PageSize, areas: List<Frame>, pages: PdfPages) {
        val page = document.getPage(number - 1)
        need(names(page.cosObject).all { it in listOf("Type", "Parent", "MediaBox", "Resources", "Contents", "UserUnit") } && page.rotation == 0)
        val resources = page.cosObject.getDictionaryObject(COSName.RESOURCES) as? COSDictionary
        val pictures = resources?.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
        need(names(resources) == listOf("XObject") && names(pictures) == listOf(PdfRedactor.IMAGE.name))
        val drawing = String(page.contents.use { it.readBytes() }).trim()
        need(Regex("q [\\d.]+ 0 0 [\\d.]+ 0 0 cm /Page Do Q").matches(drawing))
        val image = pictures?.getDictionaryObject(PdfRedactor.IMAGE) as? COSStream ?: return need(false)
        need(names(image).all { it in listOf("Type", "Subtype", "Width", "Height", "BitsPerComponent", "ColorSpace", "Filter", "DecodeParms", "Length") })
        val width = image.getInt(COSName.WIDTH)
        val height = image.getInt(COSName.HEIGHT)
        val colors = if (image.getCOSName(COSName.COLORSPACE) == COSName.DEVICEGRAY) 1 else 3
        val places = areas.map { PdfRedactor.pixels(it, size, width, height) }
        need(places.none { it.isEmpty })
        DataInputStream(image.createInputStream().buffered(1 shl 16)).use { data ->
            val line = ByteArray(width * colors)
            for (y in 0 until height) {
                data.readFully(line)
                for (place in places) if (y in place.top until place.bottom) for (x in place.left * colors until place.right * colors) need(line[x].toInt() == 0)
            }
            need(data.read() == -1)
        }
        // Half as sharp takes a quarter of the memory.
        val shown = pages.picture(number - 1, PdfRedactor.DOTS_PER_INCH / 2, memory()).bitmap
        try {
            for (area in areas) {
                // Readers blend the outermost pixels with those next to them.
                val place = PdfRedactor.pixels(area, size, shown.width, shown.height).apply { inset(2, 2) }
                if (place.width() < 1 || place.height() < 1) continue
                val pixels = IntArray(place.width() * place.height())
                shown.getPixels(pixels, 0, place.width(), place.left, place.top, place.width(), place.height())
                need(pixels.all { it and 0xFFFFFF == 0 })
            }
        } finally { shown.recycle() }
    }

    /** Looks the same, and still has all of its text. */
    private fun checkKept(before: PDDocument, after: PDDocument, number: Int, looks: Pair<PdfPages, PdfPages>?) {
        need(before.getPage(number - 1).rotation == after.getPage(number - 1).rotation)
        need(letters(before, number) == letters(after, number))
        if (looks == null) return
        val (old, new) = looks.toList().map { pages ->
            val picture = pages.draw(number - 1, 300)
            IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height); picture.recycle() }
        }
        need(old.size == new.size)
        fun light(color: Int) = ((color and 255) + (color shr 8 and 255) + (color shr 16 and 255)) / 3
        need(old.indices.count { abs(light(old[it]) - light(new[it])) > 40 } * 200L <= old.size)
    }

    /** How often each letter is there. */
    private fun letters(document: PDDocument, number: Int) = PageReader(number).getText(document).filter { !it.isWhitespace() }.groupingBy { it }.eachCount()
}
