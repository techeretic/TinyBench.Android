package tools.tinybench.android.core

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNull
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import java.util.IdentityHashMap

/**
 * Copies pages into a new PDF with only what they need to look the same. Many apps give all pages one list of fonts and
 * pictures, so what a page doesn't use itself stays behind: it can be from a page that is redacted.
 */
class PageKeeper(source: PDDocument, private val target: PDDocument) {
    private val copies = IdentityHashMap<COSBase, COSBase>()
    private val catalog: COSDictionary = source.documentCatalog.cosObject
    private val layers = mutableListOf<Pair<COSDictionary, COSDictionary>>()

    /** The page without its notes. */
    fun page(old: PDPage): PDPage {
        val new = COSDictionary()
        new.setItem(COSName.TYPE, COSName.PAGE)
        new.setItem(COSName.MEDIA_BOX, old.mediaBox.cosArray)
        if (old.cropBox.width > 0 && old.cropBox.height > 0) new.setItem(COSName.CROP_BOX, old.cropBox.cosArray)
        if (old.rotation != 0) new.setInt(COSName.ROTATE, old.rotation)
        for (key in listOf("BleedBox", "TrimBox", "ArtBox", "UserUnit", "Group")) put(new, old.cosObject, key)
        val parts = when (val contents = old.cosObject.getDictionaryObject(COSName.CONTENTS)) {
            is COSStream -> listOf(contents)
            is COSArray -> (0 until contents.size()).mapNotNull { contents.getObject(it) as? COSStream }
            else -> emptyList()
        }
        new.setItem(COSName.CONTENTS, COSArray().apply { parts.forEach { add(stream(it, DATA)) } })
        val names = Names()
        names.read(old.contents.use { it.readBytes() })
        new.setItem(COSName.RESOURCES, resources(old.resources?.cosObject, names))
        return PDPage(new)
    }

    /** Copies a value and all it needs. Whatever leads to other pages or says something about the file is left out. */
    fun copy(value: COSBase?): COSBase? = when (value) {
        null, is COSNull -> null
        is COSObject -> copy(value.`object`)
        is COSStream -> copies[value] ?: when {
            value.getNameAsString(COSName.SUBTYPE) == "Form" || value.containsKey("PatternType") -> drawing(value)
            value.getNameAsString(COSName.SUBTYPE) == "Image" -> stream(value, IMAGE)
            else -> stream(value, null)
        }
        is COSDictionary -> copies[value] ?: when (value.getNameAsString(COSName.TYPE)) {
            "Page", "Pages", "Catalog" -> null
            "OCG" -> layer(value)
            "OCMD" -> pick(value, listOf("Type", "OCGs", "P", "VE"))
            else -> if (value.getNameAsString(COSName.SUBTYPE) == "Type3") drawnFont(value) else COSDictionary().also { new ->
                copies[value] = new
                for (key in value.keySet()) if (key.name !in LEFT_OUT) put(new, value, key.name)
            }
        }
        is COSArray -> copies[value] ?: COSArray().also { new ->
            copies[value] = new
            for (index in 0 until value.size()) new.add(copy(value.get(index)) ?: COSNull.NULL)
        }
        is COSString -> COSString(value.bytes)
        else -> value
    }

    fun put(new: COSDictionary, old: COSDictionary, key: String) {
        val name = COSName.getPDFName(key)
        copy(old.getDictionaryObject(name))?.let { new.setItem(name, it) }
    }

    fun pick(old: COSDictionary, keys: List<String>) = COSDictionary().also { new -> keys.forEach { put(new, old, it) } }

    /** Its bytes stay packed as they are. [keys] are what may come along, or null for all that is harmless. */
    private fun stream(old: COSStream, keys: List<String>?): COSStream {
        copies[old]?.let { return it as COSStream }
        val new = target.document.createCOSStream()
        copies[old] = new
        for (key in keys ?: old.keySet().map { it.name }.filter { it !in LEFT_OUT && it != "Length" && it != "F" }) put(new, old, key)
        old.createRawInputStream().use { from -> new.createRawOutputStream().use { from.copyTo(it) } }
        return new
    }

    /** A drawing that a page or another drawing uses, with its own list of fonts and pictures. */
    private fun drawing(old: COSStream): COSStream {
        val new = stream(old, FORM)
        val own = old.getDictionaryObject(COSName.RESOURCES) as? COSDictionary ?: return new
        val names = Names()
        names.read(old.createInputStream().use { it.readBytes() })
        new.setItem(COSName.RESOURCES, resources(own, names))
        return new
    }

    /** A font whose letters are drawings. */
    private fun drawnFont(old: COSDictionary): COSDictionary {
        val new = COSDictionary()
        copies[old] = new
        for (key in listOf("Type", "Subtype", "Name", "FontBBox", "FontMatrix", "Encoding", "FirstChar", "LastChar", "Widths", "ToUnicode")) put(new, old, key)
        val names = Names()
        val letters = COSDictionary()
        (old.getDictionaryObject("CharProcs") as? COSDictionary)?.let { all ->
            for (key in all.keySet()) (all.getDictionaryObject(key) as? COSStream)?.let { letter ->
                letters.setItem(key, stream(letter, DATA))
                names.read(letter.createInputStream().use { it.readBytes() })
            }
        }
        new.setItem(COSName.getPDFName("CharProcs"), letters)
        new.setItem(COSName.RESOURCES, resources(old.getDictionaryObject(COSName.RESOURCES) as? COSDictionary, names))
        return new
    }

    private fun resources(old: COSDictionary?, names: Names): COSDictionary {
        val new = COSDictionary()
        if (old == null) return new
        // Drawings without a list of their own use the page's.
        val drawings = old.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
        val read = HashSet<String>()
        while (true) {
            val next = names.of("XObject").firstOrNull { read.add(it) } ?: break
            val drawing = drawings?.getDictionaryObject(COSName.getPDFName(next)) as? COSStream ?: continue
            if (drawing.getNameAsString(COSName.SUBTYPE) == "Form" && !drawing.containsKey(COSName.RESOURCES)) {
                names.read(drawing.createInputStream().use { it.readBytes() })
            }
        }
        for (kind in listOf("Font", "XObject", "ExtGState", "ColorSpace", "Pattern", "Shading", "Properties")) {
            val all = old.getDictionaryObject(COSName.getPDFName(kind)) as? COSDictionary ?: continue
            val kept = COSDictionary()
            for (key in all.keySet()) {
                if (key.name !in names.of(kind) && !(kind == "ColorSpace" && key.name.startsWith("Default"))) continue
                val value = all.getDictionaryObject(key)
                // Other marks only describe what is drawn.
                if (kind == "Properties" && (value as? COSDictionary)?.getNameAsString(COSName.TYPE) !in listOf("OCG", "OCMD")) kept.setItem(key, COSDictionary())
                else copy(value)?.let { kept.setItem(key, it) }
            }
            if (kept.size() > 0) new.setItem(COSName.getPDFName(kind), kept)
        }
        return new
    }

    /** Its name can say anything, so it gets a new one. */
    private fun layer(old: COSDictionary) = COSDictionary().also { new ->
        copies[old] = new
        new.setItem(COSName.TYPE, COSName.getPDFName("OCG"))
        new.setString(COSName.NAME, "Layer ${layers.size + 1}")
        layers += old to new
    }

    /** Which layers show, for the file as a whole. Null without layers. */
    fun layerSettings(): COSDictionary? {
        if (layers.isEmpty()) return null
        val old = (catalog.getDictionaryObject("OCProperties") as? COSDictionary)?.getDictionaryObject(COSName.D) as? COSDictionary
        fun listed(key: String): List<COSBase> = (old?.getDictionaryObject(key) as? COSArray)?.let { list -> (0 until list.size()).map { list.getObject(it) } }.orEmpty()
        val on = listed("ON")
        val off = listed("OFF")
        val startsOff = old?.getNameAsString("BaseState") == "OFF"
        val shown = COSArray()
        val hidden = COSArray()
        for ((was, now) in layers) {
            val isOff = if (startsOff) on.none { it === was } else off.any { it === was }
            (if (isOff) hidden else shown).add(now)
        }
        return COSDictionary().apply {
            setItem(COSName.getPDFName("OCGs"), COSArray().apply { layers.forEach { add(it.second) } })
            setItem(COSName.D, COSDictionary().apply { setItem(COSName.getPDFName("ON"), shown); setItem(COSName.getPDFName("OFF"), hidden) })
        }
    }

    /** What a drawing uses, by kind. */
    private class Names {
        private val found = HashMap<String, MutableSet<String>>()
        fun of(kind: String): Set<String> = found[kind] ?: emptySet()

        fun read(drawing: ByteArray) {
            val parser = PDFStreamParser(drawing)
            var before = mutableListOf<COSBase>()
            while (true) {
                val token = parser.parseNextToken() ?: break
                if (token is COSBase) { before += token; continue }
                val operator = token as? Operator ?: continue
                val kind = when (operator.name) {
                    "Do" -> "XObject"
                    "Tf" -> "Font"
                    "gs" -> "ExtGState"
                    "cs", "CS" -> "ColorSpace"
                    "scn", "SCN" -> "Pattern"
                    "sh" -> "Shading"
                    "BDC", "DP" -> "Properties"
                    else -> null
                }
                if (kind != null) before.lastOrNull { it is COSName }?.let { add(kind, it) }
                // The first font is the size's neighbour, and pictures inside a drawing name their colours.
                operator.imageParameters?.let { about -> listOf("CS", "ColorSpace").forEach { key -> about.getDictionaryObject(key)?.let { add("ColorSpace", it) } } }
                before = mutableListOf()
            }
        }

        private fun add(kind: String, name: COSBase) { if (name is COSName) found.getOrPut(kind) { HashSet() } += name.name }
    }

    private companion object {
        val DATA = listOf("Filter", "DecodeParms")
        val IMAGE = DATA + listOf(
            "Type", "Subtype", "Width", "Height", "BitsPerComponent", "ColorSpace", "Decode", "ImageMask", "Mask", "SMask", "SMaskInData", "Interpolate",
            "Intent", "Matte", "OC",
        )
        val FORM = DATA + listOf(
            "Type", "Subtype", "FormType", "BBox", "Matrix", "Group", "OC", "PatternType", "PaintType", "TilingType", "XStep", "YStep", "Shading", "ExtGState",
            // Shadings are streams too.
            "ShadingType", "ColorSpace", "Background", "Function", "BitsPerCoordinate", "BitsPerComponent", "BitsPerFlag", "Decode", "VerticesPerRow",
        )
        val LEFT_OUT = setOf(
            "Metadata", "PieceInfo", "LastModified", "StructParent", "StructParents", "Parent", "P", "AA", "A", "Dest", "Thumb", "B", "Alternates",
            "OPI", "Names", "Annots", "PZ", "Private", "FFilter", "FDecodeParms", "Info", "Creator", "Author", "Title",
        )
    }
}
