package tools.tinybench.android.core

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageTree
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.util.IdentityHashMap

private fun name(text: String) = COSName.getPDFName(text)
private fun COSDictionary.dictionary(key: String) = getDictionaryObject(name(key)) as? COSDictionary

/**
 * Copies some pages of [source] into a new PDF. Anything in a PDF can point at a page, and a page that is pointed at gets
 * saved too. So only what is known to be safe comes along: a page that was left out must really be gone.
 *
 * Copies still read from [source], so it has to stay open until they are saved.
 */
internal class PageCopy(private val source: PDDocument) {
    private val all: List<COSDictionary> = source.pages.map { it.cosObject }
    private val numbers = IdentityHashMap<COSDictionary, Int>().apply { all.forEachIndexed { index, page -> put(page, index + 1) } }

    fun make(pages: List<PdfPage>, withBookmarks: Boolean, memory: MemoryUsageSetting): PDDocument {
        val new = PDDocument(memory)
        try {
            val made = pages.map { copy(all[it.number - 1], it.turn) }
            val places = HashMap<Int, COSDictionary>()
            pages.forEachIndexed { index, page -> places.putIfAbsent(page.number, made[index]) }
            made.forEach { new.addPage(PDPage(it)) }

            val fields = COSArray()
            pages.forEachIndexed { index, page -> annotations(all[page.number - 1], made[index], places, fields) }
            catalog(new, fields)
            if (withBookmarks) source.documentCatalog.documentOutline?.let { old ->
                val outline = PDDocumentOutline()
                bookmarks(old, outline, places, IdentityHashMap(), 0)
                if (outline.hasChildren()) new.documentCatalog.documentOutline = outline
            }
            return new
        } catch (e: Throwable) {
            new.close()
            throw e
        }
    }

    private fun copy(old: COSDictionary, turn: Int) = COSDictionary().apply {
        setItem(COSName.TYPE, COSName.PAGE)
        for (key in PAGE) old.getItem(name(key))?.let { setItem(name(key), it) }
        // These can come from a group of pages.
        for (key in INHERITED) PDPageTree.getInheritableAttribute(old, name(key))?.let { setItem(name(key), it) }
        val page = PDPage(this)
        page.rotation = (page.rotation + turn).mod(360)
    }

    private fun catalog(new: PDDocument, fields: COSArray) {
        val from = source.documentCatalog.cosObject
        val to = new.documentCatalog.cosObject
        // Without the layers, hidden ones would show.
        for (key in listOf("OCProperties", "Lang", "ViewerPreferences", "PageLayout")) from.getItem(name(key))?.let { to.setItem(name(key), it) }
        source.documentInformation?.let { new.documentInformation = it }
        if (source.version > new.version) new.version = source.version
        if (fields.size() == 0) return
        val form = COSDictionary()
        from.dictionary("AcroForm")?.let { old ->
            for (key in listOf("DR", "DA", "Q", "NeedAppearances")) old.getItem(name(key))?.let { form.setItem(name(key), it) }
        }
        form.setItem(name("Fields"), fields)
        to.setItem(name("AcroForm"), form)
    }

    /** Links, notes and form fields. Links to pages that are gone go too. */
    private fun annotations(old: COSDictionary, page: COSDictionary, places: Map<Int, COSDictionary>, fields: COSArray) {
        val list = old.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return
        val copies = IdentityHashMap<COSDictionary, COSDictionary>()
        val before = (0 until list.size()).mapNotNull { list.getObject(it) as? COSDictionary }
        before.forEach { copies[it] = COSDictionary(it) }
        val kept = COSArray()
        for (was in before) {
            val now = copies.getValue(was)
            val kind = was.getNameAsString(COSName.SUBTYPE)
            for (key in listOf("StructParent", "AA", "PA", "A", "Dest", "Parent", "Popup", "IRT")) now.removeItem(name(key))
            now.setItem(COSName.P, page)
            for (key in if (kind == "Widget") listOf() else listOf("Parent", "Popup", "IRT")) {
                was.dictionary(key)?.let(copies::get)?.let { now.setItem(name(key), it) }
            }
            if (kind == "Widget") {
                field(was, now)
                fields.add(now)
            }
            val dest = was.getDictionaryObject(COSName.DEST)
            val action = was.dictionary("A")
            if (dest != null) moved(dest, places)?.let { now.setItem(COSName.DEST, it) }
            if (action != null) copyAction(action, places)?.let { now.setItem(COSName.A, it) }
            val isDead = (dest != null || action != null) && !now.containsKey(COSName.DEST) && !now.containsKey(COSName.A)
            if (kind != "Link" || !isDead) kept.add(now)
        }
        if (kept.size() > 0) page.setItem(COSName.ANNOTS, kept)
    }

    /** A field's parents lead to its other boxes, and those to their pages. So each box becomes a field of its own. */
    private fun field(was: COSDictionary, now: COSDictionary) {
        val line = generateSequence(was) { it.dictionary("Parent") }.take(DEEPEST).toList()
        for (key in FIELD) line.firstNotNullOfOrNull { it.getItem(name(key)) }?.let { now.setItem(name(key), it) }
        val names = line.asReversed().mapNotNull { it.getString(COSName.T) }
        if (names.isNotEmpty()) now.setString(COSName.T, names.joinToString("."))
        // A signature is for the whole file as it was.
        if (now.getNameAsString(name("FT")) == "Sig") now.removeItem(COSName.V)
    }

    private fun copyAction(old: COSDictionary, places: Map<Int, COSDictionary>): COSDictionary? {
        val new = COSDictionary(old).apply { removeItem(name("Next")) }
        return when (old.getNameAsString(COSName.S)) {
            "GoTo" -> moved(old.getDictionaryObject(COSName.D), places)?.let { new.setItem(COSName.D, it); new }
            "URI", "Named", "GoToR", "Launch" -> new
            else -> null // Others can point at fields anywhere in the file.
        }
    }

    /** The same place in the new file, or null if its page is gone. */
    private fun moved(old: COSBase?, places: Map<Int, COSDictionary>): COSArray? {
        val place = resolved(old) ?: return null
        val page = places[number(place)] ?: return null
        return COSArray().apply {
            add(page)
            for (index in 1 until place.size()) add(place.get(index))
        }
    }

    private fun resolved(place: COSBase?): COSArray? = when (place) {
        is COSArray -> place.takeIf { it.size() > 0 }
        is COSName -> named(PDNamedDestination(place))
        is COSString -> named(PDNamedDestination(place))
        else -> null
    }

    private fun named(place: PDNamedDestination) =
        runCatching { source.documentCatalog.findNamedDestinationPage(place)?.cosObject }.getOrNull()?.takeIf { it.size() > 0 }

    private fun number(place: COSArray): Int? = when (val page = place.getObject(0)) {
        is COSDictionary -> numbers[page]
        is COSNumber -> page.intValue() + 1
        else -> null
    }

    /** Bookmarks inside one that goes move up to its place. */
    private fun bookmarks(
        old: PDOutlineNode, new: PDOutlineNode, places: Map<Int, COSDictionary>, seen: IdentityHashMap<COSDictionary, Unit>, depth: Int,
    ) {
        if (depth > DEEPEST) return
        for (item in old.children()) {
            val was = item.cosObject
            if (seen.put(was, Unit) != null) return // Damaged files can have them in a circle.
            val dest = was.getDictionaryObject(COSName.DEST)
            val action = was.dictionary("A")
            val newDest = dest?.let { moved(it, places) }
            val newAction = action?.let { copyAction(it, places) }
            if ((dest != null || action != null) && newDest == null && newAction == null) {
                bookmarks(item, new, places, seen, depth + 1)
                continue
            }
            val copy = PDOutlineItem()
            copy.title = item.title
            for (key in listOf("C", "F")) was.getItem(name(key))?.let { copy.cosObject.setItem(name(key), it) }
            newDest?.let { copy.cosObject.setItem(COSName.DEST, it) }
            newAction?.let { copy.cosObject.setItem(COSName.A, it) }
            new.addLast(copy)
            bookmarks(item, copy, places, seen, depth + 1)
            if (item.isNodeOpen && copy.hasChildren()) copy.openNode()
        }
    }

    private companion object {
        const val DEEPEST = 32
        val INHERITED = listOf("Resources", "MediaBox", "CropBox", "Rotate")
        val PAGE = listOf("Contents", "BleedBox", "TrimBox", "ArtBox", "Group", "UserUnit")
        val FIELD = listOf("FT", "Ff", "V", "DV", "DA", "Q", "MaxLen", "Opt", "TI", "I", "DS", "RV")
    }
}
