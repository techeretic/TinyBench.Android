package tools.tinybench.android.core

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The links, notes and form fields of the pages that are kept. A form field can show in several places. If one of those is on
 * a page with a box, the field stays behind: its value belongs to that page too.
 */
class KeptNotes(private val source: PDDocument, private val keeper: PageKeeper, private val new: List<PDPage>, boxed: Set<Int>) {
    private val numbers = IdentityHashMap<COSDictionary, Int>().apply { source.pages.forEachIndexed { index, page -> put(page.cosObject, index + 1) } }
    private val shared: MutableSet<COSDictionary> = Collections.newSetFromMap(IdentityHashMap())
    private val sharedNames = HashSet<String>()
    private class Field(val new: COSDictionary, val widgets: MutableList<COSDictionary>)
    private val fields = LinkedHashMap<COSDictionaryKey, Field>()
    private val form = source.documentCatalog.cosObject.getDictionaryObject("AcroForm") as? COSDictionary

    /** Pages that lost a field which a page with a box has too. */
    val lostFields = sortedSetOf<Int>()
    /** Attached files, sounds and films were left out. */
    var lostMedia = false
        private set
    /** Pages where something that people could see is gone. */
    val changed = HashSet<Int>()

    private class COSDictionaryKey(val value: COSDictionary) {
        override fun equals(other: Any?) = other is COSDictionaryKey && other.value === value
        override fun hashCode() = System.identityHashCode(value)
    }

    init {
        for (number in boxed) for (note in notes(source.getPage(number - 1))) if (kind(note) == "Widget") {
            val chain = chain(note)
            shared += owners(chain)
            name(chain)?.let { sharedNames += it }
        }
    }

    private fun notes(page: PDPage): List<COSDictionary> {
        val list = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return emptyList()
        return (0 until list.size()).mapNotNull { list.getObject(it) as? COSDictionary }
    }

    private fun kind(note: COSDictionary) = note.getNameAsString(COSName.SUBTYPE)
    private fun chain(note: COSDictionary) = generateSequence(note) { it.getDictionaryObject(COSName.PARENT) as? COSDictionary }.take(32).toList()

    /** The field itself, and those above it that have something to say. */
    private fun owners(chain: List<COSDictionary>) = listOf(field(chain)) + chain.filter { node -> OWN.any(node::containsKey) }
    private fun field(chain: List<COSDictionary>) = chain.firstOrNull { it.containsKey(COSName.T) } ?: chain[0]
    private fun name(chain: List<COSDictionary>) = chain.asReversed().mapNotNull { it.getString(COSName.T) }.takeIf { it.isNotEmpty() }?.joinToString(".")

    /** Adds what page [number] keeps to its copy. */
    fun add(number: Int) {
        val page = new[number - 1].cosObject
        val kept = COSArray()
        for (note in notes(source.getPage(number - 1))) {
            val copy = when (val kind = kind(note)) {
                "Link" -> link(note)
                "Widget" -> widget(note, number)
                in NOTES -> keeper.pick(note, LOOKS + SAYS)
                "Popup", "TrapNet", "PrinterMark", null -> null // Readers make their own.
                else -> { lostMedia = true; changed += number; null }
            } ?: continue
            copy.setItem(COSName.P, page)
            looks(note, copy)
            kept.add(copy)
        }
        if (kept.size() > 0) page.setItem(COSName.ANNOTS, kept)
    }

    /** How it looks when nobody touches it. */
    private fun looks(old: COSDictionary, copy: COSDictionary) {
        val now = (old.getDictionaryObject(COSName.AP) as? COSDictionary)?.getDictionaryObject(COSName.N) ?: return
        val looks = COSDictionary()
        keeper.copy(now)?.let { looks.setItem(COSName.N, it) }
        copy.setItem(COSName.AP, looks)
    }

    private fun link(note: COSDictionary): COSDictionary? {
        val copy = keeper.pick(note, LOOKS + "QuadPoints")
        val action = note.getDictionaryObject(COSName.A) as? COSDictionary
        val place = note.getDictionaryObject(COSName.DEST) ?: action?.takeIf { it.getNameAsString(COSName.S) == "GoTo" }?.getDictionaryObject(COSName.D)
        val address = action?.takeIf { it.getNameAsString(COSName.S) == "URI" }?.getDictionaryObject(COSName.URI) as? COSString
        when {
            address != null -> copy.setItem(COSName.A, COSDictionary().apply { setItem(COSName.S, COSName.URI); setItem(COSName.URI, COSString(address.bytes)) })
            place != null -> copy.setItem(COSName.DEST, moved(place) ?: return null)
            else -> return null
        }
        return copy
    }

    /** The same place in the new file. */
    private fun moved(place: COSBase): COSArray? {
        val old = when (place) {
            is COSArray -> place
            is COSName -> named(PDNamedDestination(place))
            is COSString -> named(PDNamedDestination(place))
            else -> null
        }?.takeIf { it.size() > 0 } ?: return null
        val number = when (val page = old.getObject(0)) { is COSDictionary -> numbers[page]; is COSNumber -> page.intValue() + 1; else -> null }
        val target = number?.let { new.getOrNull(it - 1) } ?: return null
        return COSArray().apply {
            add(target.cosObject)
            for (index in 1 until old.size()) old.getObject(index).let { if (it is COSName || it is COSNumber) add(it) else add(com.tom_roush.pdfbox.cos.COSNull.NULL) }
        }
    }

    private fun named(place: PDNamedDestination) = runCatching { source.documentCatalog.findNamedDestinationPage(place)?.cosObject }.getOrNull()

    private fun widget(note: COSDictionary, number: Int): COSDictionary? {
        val chain = chain(note)
        val type = chain.firstNotNullOfOrNull { it.getNameAsString("FT") }
        if (owners(chain).any { it in shared } || name(chain) in sharedNames) { lostFields += number; changed += number; return null }
        if (type == null || type == "Sig") { changed += number; return null }
        val copy = keeper.pick(note, LOOKS + listOf("MK", "H"))
        (copy.getDictionaryObject("MK") as? COSDictionary)?.let { about -> about.keySet().map { it.name }.filter { it !in listOf("R", "BC", "BG", "CA") }.forEach { about.removeItem(COSName.getPDFName(it)) } }
        val own = field(chain)
        fields.getOrPut(COSDictionaryKey(own)) {
            val field = COSDictionary()
            for (key in FIELD) chain.dropWhile { it !== own }.firstOrNull { it.containsKey(key) }?.let { keeper.put(field, it, key) }
            // Names are for scripts, and can say who it is about.
            field.setString(COSName.T, "Field ${fields.size + 1}")
            Field(field, mutableListOf())
        }.widgets += copy
        for (key in listOf("DA", "Q")) if (!copy.containsKey(key)) chain.firstOrNull { it.containsKey(key) }?.let { keeper.put(copy, it, key) }
        return copy
    }

    /** The form as a whole. Null without fields. */
    fun formSettings(): COSDictionary? {
        if (fields.isEmpty()) return null
        val new = COSDictionary()
        val list = COSArray()
        val fonts = HashSet<String>()
        for (field in fields.values) {
            for (widget in field.widgets) widget.setItem(COSName.PARENT, field.new)
            field.new.setItem(COSName.KIDS, COSArray().apply { field.widgets.forEach { add(it) } })
            list.add(field.new)
            (field.widgets + field.new).mapNotNull { it.getString("DA") }.forEach { fonts += fontNames(it) }
        }
        new.setItem(COSName.FIELDS, list)
        form?.getString("DA")?.let { new.setString("DA", it); fonts += fontNames(it) }
        for (key in listOf("Q", "NeedAppearances")) form?.let { keeper.put(new, it, key) }
        // Only the fonts that fields are written in.
        val all = (form?.getDictionaryObject(COSName.DR) as? COSDictionary)?.getDictionaryObject(COSName.FONT) as? COSDictionary
        val kept = COSDictionary()
        for (name in fonts) all?.let { keeper.put(kept, it, name) }
        new.setItem(COSName.DR, COSDictionary().apply { setItem(COSName.FONT, kept) })
        return new
    }

    private fun fontNames(look: String) = Regex("/([^\\s/]+)\\s+[-\\d.]+\\s+Tf").findAll(look).map { it.groupValues[1] }

    private companion object {
        val OWN = listOf("V", "DV", "Opt", "RV")
        val FIELD = listOf("FT", "Ff", "V", "DV", "DA", "Q", "MaxLen", "Opt", "TI", "I")
        val LOOKS = listOf("Type", "Subtype", "Rect", "F", "C", "Border", "BS", "AS", "OC")
        val SAYS = listOf(
            "Contents", "T", "Subj", "CreationDate", "M", "CA", "IC", "BE", "RD", "L", "LE", "LL", "LLE", "Vertices", "InkList", "QuadPoints",
            "DA", "DS", "RC", "Q", "CL", "IT", "Name", "Sy",
        )
        val NOTES = setOf(
            "Text", "FreeText", "Line", "Square", "Circle", "Polygon", "PolyLine", "Highlight", "Underline", "Squiggly", "StrikeOut", "Stamp", "Caret", "Ink",
        )
    }
}
