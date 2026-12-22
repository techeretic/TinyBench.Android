package tools.tinybench.android

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import java.io.ByteArrayOutputStream
import java.io.File

/** Ported from the iOS app's Samples. Written out by hand, so that the test decides what is in the file. */
object PdfSamples {
    fun write(objects: List<String>, file: File): File {
        val out = StringBuilder("%PDF-1.7\n")
        val places = objects.mapIndexed { index, text -> out.length.also { out.append("${index + 1} 0 obj\n$text\nendobj\n") } }
        val table = out.length
        out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        places.forEach { out.append("%010d 00000 n \n".format(it)) }
        out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n")
        return file.apply { writeText(out.toString(), Charsets.ISO_8859_1) }
    }

    private fun content(text: String) = "<< /Length ${text.length} >>\nstream\n$text\nendstream"
    private const val FONT = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"

    /** The first page links to the second, the third, and a website. */
    fun links(folder: File): File {
        val page = "/Type /Page /Parent 2 0 R /MediaBox [0 0 700 300]"
        val link = "/Type /Annot /Subtype /Link /Rect"
        return write(
            listOf(
                "<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R] /Count 3 >>",
                "<< $page /Rotate 90 /Annots [6 0 R 7 0 R 8 0 R] >>", "<< $page >>", "<< $page >>",
                "<< $link [10 10 60 30] /Dest [4 0 R /XYZ 0 300 0] >>", "<< $link [10 40 60 60] /A << /S /GoTo /D [5 0 R /Fit] >> >>",
                "<< $link [10 70 60 90] /A << /S /URI /URI (https://example.com/) >> >>",
            ),
            File(folder, "links.pdf"),
        )
    }

    /**
     * Five pages with a word each, and a rotation of 90 for all that don't have their own. The first two link to each other
     * and to the third, and there are bookmarks for the first and the third. As people see them, pages 3 and 4 are wide.
     */
    fun turned(folder: File): File {
        val page = "/Type /Page /Parent 2 0 R /Resources << /Font << /F $FONT >> >>"
        val wide = "/MediaBox [0 0 700 300]"
        fun link(to: Int) = "<< /Type /Annot /Subtype /Link /Rect [10 10 60 30] /Dest [$to 0 R /XYZ 0 300 0] >>"
        return write(
            listOf(
                "<< /Type /Catalog /Pages 2 0 R /Outlines 13 0 R >>",
                "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R 6 0 R 7 0 R] /Count 5 /Rotate 90 >>",
                "<< $page $wide /Rotate 270 /Contents 8 0 R /Annots [${link(4)} ${link(5)}] >>",
                "<< $page $wide /Contents 9 0 R /Annots [${link(3)} ${link(5)}] >>", "<< $page $wide /Rotate 0 /Contents 10 0 R >>",
                "<< $page /MediaBox [0 0 300 700] /Contents 11 0 R >>",
                "<< $page $wide /CropBox [0 0 200 300] /Rotate 0 /Contents 12 0 R >>",
            ) + WORDS.map { content("BT /F 24 Tf 50 200 Td ($it) Tj ET") } + listOf(
                "<< /Type /Outlines /First 14 0 R /Last 15 0 R /Count 2 >>",
                "<< /Title (Start) /Parent 13 0 R /Next 15 0 R /Dest [3 0 R /Fit] >>",
                "<< /Title (Later) /Parent 13 0 R /Prev 14 0 R /Dest [5 0 R /Fit] >>",
            ),
            File(folder, "turned.pdf"),
        )
    }

    val WORDS = listOf("One", "Two", "Three", "Four", "Five")

    /** Three pages, with bookmarks inside bookmarks, and one that goes nowhere. */
    fun chapters(folder: File): File {
        val page = "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 300] >>"
        return write(
            listOf(
                "<< /Type /Catalog /Pages 2 0 R /Outlines 6 0 R >>", "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R] /Count 3 >>",
                page, page, page, "<< /Type /Outlines /First 7 0 R /Last 11 0 R /Count 2 >>",
                "<< /Title (Part) /Parent 6 0 R /Next 11 0 R /First 8 0 R /Last 9 0 R /Count 2 /Dest [3 0 R /Fit] >>",
                "<< /Title (One) /Parent 7 0 R /Next 9 0 R /Dest [3 0 R /Fit] >>",
                "<< /Title (Two) /Parent 7 0 R /Prev 8 0 R /First 10 0 R /Last 10 0 R /Count 1 /Dest [4 0 R /Fit] >>",
                "<< /Title (Two and a half) /Parent 9 0 R /A << /S /GoTo /D [5 0 R /Fit] >> >>",
                "<< /Title (Empty) /Parent 6 0 R /Prev 7 0 R >>",
            ),
            File(folder, "chapters.pdf"),
        )
    }

    /** Everything that can lead from the first page to the second: a field on both, a named place, a script, a tag, a thread. */
    fun tangled(folder: File): File {
        val page = "/Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Resources << /Font << /F $FONT >> >>"
        val box = "/Type /Annot /Subtype /Widget /Parent 7 0 R /F 4"
        return write(
            listOf(
                "<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [7 0 R] /DA (/F 12 Tf 0 g) >> /OpenAction [4 0 R /Fit] " +
                    "/Dests << /there [4 0 R /Fit] >> /StructTreeRoot 12 0 R /Threads [13 0 R] >>",
                "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>",
                "<< $page /Contents 5 0 R /Annots [8 0 R 10 0 R 11 0 R] /StructParents 0 /B [14 0 R] >>",
                "<< $page /Contents 6 0 R /Annots [9 0 R] >>",
                content("BT /F 24 Tf 50 200 Td (Keep) Tj ET"), content("BT /F 24 Tf 50 200 Td (Secret) Tj ET"),
                "<< /FT /Tx /T (name) /V (Jane) /Kids [8 0 R 9 0 R] >>",
                "<< $box /Rect [10 10 100 30] /P 3 0 R /AA << /F << /S /JavaScript /JS (1) /Next << /S /GoTo /D [4 0 R /Fit] >> >> >> >>",
                "<< $box /Rect [10 10 100 30] /P 4 0 R >>",
                "<< /Type /Annot /Subtype /Link /Rect [10 50 60 70] /Dest /there >>",
                "<< /Type /Annot /Subtype /Link /Rect [10 80 60 99] /A << /S /URI /URI (https://example.com/) " +
                    "/Next << /S /GoTo /D [4 0 R /Fit] >> >> >>",
                "<< /Type /StructTreeRoot /K << /S /P /Pg 4 0 R /K 0 >> >>", "<< /Type /Thread /F 14 0 R >>",
                "<< /T 13 0 R /N 15 0 R /V 15 0 R /P 3 0 R /R [0 0 9 9] >>", "<< /N 14 0 R /V 14 0 R /P 4 0 R /R [0 0 9 9] >>",
            ),
            File(folder, "tangled.pdf"),
        )
    }
}

/** What is in a PDF once it is opened again. Words and shapes come from Android's own reader. */
class Look(val file: File) {
    val rotations = mutableListOf<Int>()
    val words: List<String>
    /** Width and height as people see them. */
    val shapes: List<Pair<Int, Int>>
    /** Where each page's links and the bookmarks go: a page's position, or an address. */
    val links = mutableListOf<List<String>>()
    val bookmarks: String
    val fields = mutableListOf<String>()
    val isEncrypted: Boolean

    init {
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { reader ->
            val pages = List(reader.pageCount) { number ->
                reader.openPage(number).use { page -> page.textContents.joinToString("") { it.text }.trim() to (page.width to page.height) }
            }
            words = pages.map { it.first }
            shapes = pages.map { it.second }
        }
        PDDocument.load(file).use { document ->
            isEncrypted = document.isEncrypted
            for (page in document.pages) {
                rotations += page.rotation
                links += page.annotations.filterIsInstance<PDAnnotationLink>().map { link ->
                    (link.action as? PDActionURI)?.uri ?: position(document, link.cosObject)
                }
            }
            bookmarks = document.documentCatalog.documentOutline?.let { list(document, it) }.orEmpty()
            document.documentCatalog.acroForm?.fieldTree?.forEach {
                if (it is PDTerminalField) fields += "${it.fullyQualifiedName}: ${it.valueAsString}"
            }
        }
    }

    private fun position(document: PDDocument, item: COSDictionary): String {
        val names = COSName.DEST to COSName.A
        val place = item.getDictionaryObject(names.first)
            ?: (item.getDictionaryObject(names.second) as? COSDictionary)?.getDictionaryObject("D") ?: return "-"
        val page = (place as COSArray).getObject(0)
        return document.pages.indexOfFirst { it.cosObject === page }.toString()
    }

    /** "Name page (bookmarks in it)". */
    private fun list(document: PDDocument, node: PDOutlineNode): String = node.children().joinToString(", ") { item ->
        "${item.title} ${position(document, item.cosObject)}" + if (item.hasChildren()) " (${list(document, item)})" else ""
    }

    companion object {
        /** Everything the file holds, unpacked, whether a page uses it or not. */
        fun everything(file: File): String = PDDocument.load(file).use { document ->
            val all = ByteArrayOutputStream()
            for (part in document.document.objects) {
                val value = part.`object`
                all.write("$value\n".toByteArray())
                if (value is COSStream) value.createInputStream().use { it.copyTo(all) }
            }
            all.toString("ISO-8859-1")
        }
    }
}
