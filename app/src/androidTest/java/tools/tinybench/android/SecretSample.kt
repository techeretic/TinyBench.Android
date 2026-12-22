package tools.tinybench.android

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.DeflaterOutputStream
import tools.tinybench.android.core.PageReader

/**
 * Three pages and a secret word that can be in many places, as in the iOS app's tests. It all belongs to the first page or to
 * the whole file, and the other two pages have words and things of their own. Written by hand, as no app would write all of this.
 */
class SecretSample private constructor(private val place: String?) {
    private val objects = sortedMapOf<Int, ByteArray>()
    private var last = 0

    private fun say(here: String): String {
        check(here in PLACES) { here }
        return if (place == null || place == here) WORD else "Nothing"
    }

    private fun add(value: String): Int { objects[++last] = value.toByteArray(Charsets.ISO_8859_1); return last }
    private fun add(about: String, stream: ByteArray): Int {
        objects[++last] = "<< $about /Length ${stream.size} >>\nstream\n".toByteArray() + stream + "\nendstream".toByteArray()
        return last
    }
    private fun add(about: String, stream: String) = add(about, stream.toByteArray())
    private fun pack(text: String) = ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()
    private fun hex(text: String) = text.toByteArray().joinToString("") { "%02X".format(it) }
    private fun wide(text: String) = "<FEFF" + text.map { "%04X".format(it.code) }.joinToString("") + ">"
    private fun octal(text: String) = "(" + text.map { "\\%03o".format(it.code) }.joinToString("") + ")"
    private fun list(vararg numbers: Int) = numbers.joinToString(" ", "[", "]") { "$it 0 R" }

    private fun write(file: File): File {
        val box = "/Type /XObject /Subtype /Form /BBox [0 0 300 40]"
        last = 5
        val font = add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        val ownFont = add("<< /Type /Font /Subtype /Type1 /BaseFont /${say("font")} >>")
        val shared = add("$box /Resources << /Font << /F $font 0 R >> >>", "BT /F 12 Tf (${say("sharedDrawing")}) Tj ET")
        val picture = add(
            "/Type /XObject /Subtype /Image /Width 10 /Height 10 /BitsPerComponent 8 /ColorSpace /DeviceGray", say("sharedPicture").padEnd(100, 'x'),
        )
        val blue = add(box, "0 0 1 rg 0 0 100 20 re f")
        val layer = add("<< /Type /OCG /Name (${say("layer")}) >>")
        // One list for all pages, as many apps write it.
        val resources = add(
            "<< /Font << /F $font 0 R /G $ownFont 0 R >> /XObject << /Shared $shared 0 R /Picture $picture 0 R /Blue $blue 0 R >> " +
                "/Properties << /Layer $layer 0 R >> >>",
        )
        val contents = intArrayOf(
            add("", "BT /F 24 Tf 40 340 Td (First ${say("text")} page) Tj ET BT /F 12 Tf 40 320 Td <${hex(say("hexText"))}> Tj ET "),
            add("", "BT /F 12 Tf 40 300 Td [${say("spacedText").map { "($it) -20" }.joinToString(" ")}] TJ ET "),
            add("/Filter /FlateDecode", pack("BT /F 12 Tf 40 260 Td (${say("packedText")}) Tj ET ")),
            add("/Filter /ASCIIHexDecode", hex("BT /F 12 Tf 40 240 Td (${say("oddlyPackedText")}) Tj ET ") + ">"),
            add("", "/Span << /ActualText (${say("inlineDescription")}) >> BDC /Shared Do /Picture Do EMC BT /G 9 Tf (own) Tj ET"),
        )
        val note = add("<< /Type /Annot /Subtype /Text /Rect [10 10 30 30] /Contents (${say("note")}) /T (${say("author")}) /Popup ${last + 2} 0 R >>")
        val popup = add("<< /Type /Annot /Subtype /Popup /Rect [40 10 90 60] /Parent $note 0 R /Contents (${say("popup")}) >>")
        val wideNote = add("<< /Type /Annot /Subtype /Text /Rect [10 40 30 60] /Contents ${wide(say("wideNote"))} >>")
        val escaped = add("<< /Type /Annot /Subtype /Text /Rect [10 60 30 80] /Contents ${octal(say("escapedNote"))} >>")
        val link = add("<< /Type /Annot /Subtype /Link /Rect [40 330 90 360] /A << /S /URI /URI (https://example.com/${say("link")}) >> >>")
        val look = add("$box /Resources << /Font << /F $font 0 R >> >>", "BT /F 12 Tf 2 5 Td (${say("appearance")}) Tj ET")
        val widget = "/Type /Annot /Subtype /Widget /F 4 /DA (/F 12 Tf 0 g)"
        val field = add(
            "<< $widget /FT /Tx /T (${say("fieldName")}) /V (${say("fieldValue")}) /DV (${say("fieldDefault")}) /Rect [40 200 200 220] /AP << /N $look 0 R >> >>",
        )
        // One field that shows on the first and the third page.
        val both = last + 3
        val here = add("<< $widget /Parent $both 0 R /Rect [40 170 200 190] >>")
        val there = add("<< $widget /Parent $both 0 R /Rect [40 170 200 190] >>")
        add("<< /FT /Tx /T (both) /V (${say("sharedField")}) /Kids [$here 0 R $there 0 R] >>")
        // Two fields with the same name are one too.
        val same = add("<< $widget /FT /Tx /T (same) /V (${say("namesakeField")}) /Rect [40 140 200 160] >>")
        val alike = add("<< $widget /FT /Tx /T (same) /V (${say("namesakeField")}) /Rect [40 140 200 160] >>")
        // The value is with the group.
        val group = last + 3
        val inside = add("<< $widget /FT /Tx /Parent $group 0 R /T (one) /Rect [40 110 200 130] >>")
        val outside = add("<< $widget /FT /Tx /Parent $group 0 R /T (two) /Rect [40 110 200 130] >>")
        add("<< /T (group) /V (${say("groupValue")}) /Kids [$inside 0 R $outside 0 R] >>")
        val own = add("<< $widget /FT /Tx /T (own) /V (Kept value) /Rect [40 80 200 100] >>")
        val attached = add("/Type /EmbeddedFile", say("attachment"))
        val pageFile = add("/Type /EmbeddedFile /Filter /FlateDecode", pack(say("pageAttachment")))
        val clip = add("<< /Type /Annot /Subtype /FileAttachment /Rect [250 10 270 30] /FS << /F (a.txt) /EF << /F $pageFile 0 R >> >> >>")
        val toFirst = add("<< /Type /Annot /Subtype /Link /Rect [40 330 90 360] /Dest (${say("namedPlace")}) >>")
        val toFirstToo = add("<< /Type /Annot /Subtype /Link /Rect [90 330 140 360] /A << /S /GoTo /D /${say("oldNamedPlace")} >> >>")
        val web = add("<< /Type /Annot /Subtype /Link /Rect [140 330 190 360] /A << /S /URI /URI (https://example.com/public) >> >>")
        val marks = add("<< /Type /Outlines /First ${last + 2} 0 R /Last ${last + 2} 0 R /Count 1 >>")
        add("<< /Title (${say("bookmark")}) /Parent $marks 0 R /Dest [3 0 R /Fit] >>")
        val structure = add("<< /Type /StructTreeRoot /K ${last + 2} 0 R >>")
        add("<< /Type /StructElem /S /P /P $structure 0 R /Pg 3 0 R /ActualText (${say("structure")}) /K 0 >>")
        val xmp = add("/Type /Metadata /Subtype /XML", "<x:xmpmeta>${say("metadata")}</x:xmpmeta>")
        val pageXmp = add("/Type /Metadata /Subtype /XML", "<x:xmpmeta>${say("pageMetadata")}</x:xmpmeta>")
        val info = add("<< /Title (${say("title")}) >>")
        val small = add("/Width 10 /Height 10 /BitsPerComponent 8 /ColorSpace /DeviceGray", say("thumbnail").padEnd(100, 'x'))
        val thread = add("<< /Type /Thread /I << /Title (${say("thread")}) >> /F ${last + 2} 0 R >>")
        val bead = add("<< /Type /Bead /T $thread 0 R /N ${last + 1} 0 R /V ${last + 1} 0 R /P 3 0 R /R [0 0 9 9] >>")
        add("<< /Hidden (${say("unused")}) >>")
        val words = add("", "BT /F 24 Tf 40 340 Td (Second page) Tj ET /OC /Layer BDC /Blue Do EMC")
        val more = add("", "BT /F 24 Tf 40 340 Td (Third page) Tj ET")

        val page = "/Type /Page /Parent 2 0 R /StructParents 0"
        fun put(number: Int, value: String) { objects[number] = value.toByteArray(Charsets.ISO_8859_1) }
        put(
            1,
            "<< /Type /Catalog /Pages 2 0 R /Outlines $marks 0 R /StructTreeRoot $structure 0 R /MarkInfo << /Marked true >> " +
                "/AcroForm << /Fields ${list(field, both, same, alike, group, own)} /DA (/F 12 Tf 0 g) " +
                "/DR << /Font << /F $font 0 R /G $ownFont 0 R >> >> /XFA (${say("formData")}) >> /Metadata $xmp 0 R " +
                "/Names << /Dests << /Names [(${say("namedPlace")}) [3 0 R /XYZ 0 300 0]] >> " +
                "/EmbeddedFiles << /Names [(a) << /F (a.txt) /EF << /F $attached 0 R >> >>] >> " +
                "/JavaScript << /Names [(b) << /S /JavaScript /JS (${say("script")}) >>] >> >> " +
                "/Dests << /${say("oldNamedPlace")} [3 0 R /Fit] >> /Lang (${say("language")}) " +
                "/OpenAction << /S /JavaScript /JS (${say("openAction")}) >> /Threads [$thread 0 R] " +
                "/PageLabels << /Nums [0 << /P (${say("pageLabel")}) >>] >> /OCProperties << /OCGs [$layer 0 R] /D << /ON [$layer 0 R] >> >> >>",
        )
        put(2, "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R] /Count 3 /MediaBox [0 0 300 400] /Resources $resources 0 R >>")
        put(
            3,
            "<< $page /Contents ${list(*contents)} /Metadata $pageXmp 0 R /Thumb $small 0 R /B [$bead 0 R] " +
                "/PieceInfo << /App << /Private (${say("appData")}) >> >> /AA << /O << /S /JavaScript /JS (${say("pageScript")}) >> >> " +
                "/Annots ${list(note, popup, wideNote, escaped, link, field, here, same, inside, clip)} >>",
        )
        put(4, "<< $page /Contents $words 0 R /Annots ${list(toFirst, toFirstToo, web, own)} >>")
        put(5, "<< $page /Contents $more 0 R /Annots ${list(there, alike, outside)} >>")

        val id = "<${hex(say("fileID"))}>"
        val out = ByteArrayOutputStream()
        fun put(text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))
        fun table(places: Map<Int, Int>, before: String) {
            val at = out.size()
            put("xref\n0 1\n0000000000 65535 f \n")
            places.forEach { (number, place) -> put("$number 1\n${"%010d".format(place)} 00000 n \n") }
            put("trailer\n<< /Size ${last + 1} /Root 1 0 R /Info $info 0 R /ID [$id $id]$before >>\nstartxref\n$at\n%%EOF\n")
        }
        fun thing(number: Int, value: ByteArray) = out.size().also { put("$number 0 obj\n"); out.write(value); put("\nendobj\n") }
        put("%PDF-1.7\n")
        // An app that only adds its changes leaves the old version of the page in the file.
        val was = "BT /F 24 Tf 40 340 Td (${say("earlierVersion")} page) Tj ET"
        val places = objects.map { (number, value) -> number to thing(number, if (number == more) "<< /Length ${was.length} >>\nstream\n$was\nendstream".toByteArray() else value) }.toMap()
        val first = out.size()
        table(places, "")
        put("% ${say("comment")}\n")
        table(mapOf(more to thing(more, objects.getValue(more))), " /Prev $first")
        return file.apply { writeBytes(out.toByteArray()) }
    }

    companion object {
        const val WORD = "Zorblax"
        val PLACES = (
            "text hexText spacedText packedText oddlyPackedText sharedDrawing sharedPicture font inlineDescription note wideNote escapedNote author popup link " +
                "fieldValue fieldName fieldDefault sharedField namesakeField groupValue appearance formData title metadata pageMetadata fileID bookmark " +
                "namedPlace oldNamedPlace attachment pageAttachment script openAction pageScript structure pageLabel layer thumbnail appData thread unused " +
                "earlierVersion comment language"
            ).split(" ")

        /** Without a [place] it is in all of them. */
        fun write(folder: File, place: String? = null) = SecretSample(place).write(File(folder, "secret ${place ?: "everywhere"}.pdf"))

        /** Where a word is, the way someone would look who wants to find it: in all bytes, everything unpacked, used or not. */
        fun find(file: File, word: String = WORD): List<String> {
            val found = mutableListOf<String>()
            fun has(bytes: ByteArray) = word.lowercase() in String(bytes.filter { it.toInt() != 0 }.toByteArray(), Charsets.ISO_8859_1).lowercase()
            if (has(file.readBytes())) found += "bytes of the file"
            PDDocument.load(file).use { document ->
                val seen = Collections.newSetFromMap(IdentityHashMap<COSBase, Boolean>())
                fun look(value: COSBase?, name: String) {
                    when (value) {
                        is COSObject -> look(value.`object`, name)
                        is COSString -> if (has(value.bytes) || value.string.contains(word, true)) found += "$name: string"
                        is COSName -> if (value.name.contains(word, true)) found += "$name: name"
                        is COSArray -> if (seen.add(value)) for (index in 0 until value.size()) look(value.get(index), name)
                        is COSDictionary -> if (seen.add(value)) {
                            for (key in value.keySet()) { look(key, name); look(value.getItem(key), "$name/${key.name}") }
                            if (value is COSStream) {
                                val bytes = value.createInputStream().use { it.readBytes() }
                                if (has(bytes)) found += "$name: stream"
                                val text = String(bytes, Charsets.ISO_8859_1)
                                // Letters are often shown one by one, or as numbers.
                                if (word in Regex("\\(([^)]*)\\)").findAll(text).joinToString("") { it.groupValues[1] }) found += "$name: strings in a row"
                                if (hex(text, word)) found += "$name: numbers"
                            }
                        }
                    }
                }
                look(document.document.trailer, "trailer")
                document.document.objects.forEach { look(it, "${it.objectNumber}") }
                for (number in 1..document.numberOfPages) if (word.lowercase() in PageReader(number).getText(document).lowercase()) found += "text of page $number"
            }
            return found
        }

        private fun hex(text: String, word: String) = word.toByteArray().joinToString("") { "%02X".format(it) } in text.uppercase()
    }
}
