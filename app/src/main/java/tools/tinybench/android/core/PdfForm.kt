package tools.tinybench.android.core

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import java.util.IdentityHashMap
import tools.tinybench.android.core.FormField.Kind
import tools.tinybench.android.core.FormField.Option
import tools.tinybench.android.core.FormField.Value

fun COSDictionary.entry(name: String): COSBase? = getDictionaryObject(COSName.getPDFName(name))
fun COSDictionary.dictionary(name: String) = entry(name) as? COSDictionary
fun COSDictionary.list(name: String): List<COSBase?> = (entry(name) as? COSArray)?.items().orEmpty()
fun COSDictionary.drop(vararg names: String) = names.forEach { removeItem(COSName.getPDFName(it)) }
fun COSArray.items(): List<COSBase?> = (0 until size()).map(::getObject)
fun COSDictionary.box(name: String) = (entry(name) as? COSArray)?.takeIf { it.size() >= 4 }?.let { runCatching { PDRectangle(it) }.getOrNull() }

/** The form in a PDF, as it is stored: fields that can be in groups, and that can show in more than one place. */
class PdfForm private constructor(val value: COSDictionary, private val document: PDDocument) {
    /** A place on a page that shows a field. */
    class Widget(
        val value: COSDictionary, /** Its index. */ val page: Int, val area: PDRectangle,
        /** For a checkbox or a radio button: what it is called when it is on. */
        val state: String?,
        val isHidden: Boolean,
    )

    class Field(
        val value: COSDictionary, val id: Int, val type: String, private val flags: Int, val now: Value, val options: List<Option>,
        val longest: Int?, val paint: FieldPaint, val widgets: List<Widget>, val isSigned: Boolean,
        /** Null for what can't be filled in here: buttons, passwords, read-only fields and hidden ones. */
        val offered: FormField?,
    ) {
        /** Whether a flag is on, counted from 0. */
        fun has(flag: Int) = flags shr flag and 1 == 1
    }

    /** What a field gets from the group it is in. */
    private data class Inherited(
        val type: String? = null, val flags: Int = 0, val value: COSBase? = null, val look: String? = null, val side: Int = 0,
        val longest: Int? = null, val options: List<COSBase?>? = null, val name: String = "", val title: String? = null,
    ) {
        fun has(flag: Int) = flags shr flag and 1 == 1
    }

    private class Spot(val page: Int, val order: Int)

    /** In the order of the pages, and on a page in the order of the form. */
    val fields: List<Field>
    /** Readers have to draw all values themselves, as what is in the file can be out of date. */
    val isUndrawn = value.getBoolean(COSName.getPDFName("NeedAppearances"), false)
    /** It works out some fields from others, which only happens in the app it was made for. */
    val addsUp = value.list("CO").isNotEmpty()
    /** It has a second form inside for one maker's apps, and possibly no fields that others can use. */
    val isDouble = value.containsKey("XFA")

    private val read = mutableListOf<Field>()
    private val fonts = value.dictionary("DR")?.dictionary("Font")?.let { all ->
        all.keySet().associate { it.name to (all.dictionary(it.name)?.getNameAsString(COSName.BASE_FONT) ?: it.name) }
    }.orEmpty()
    private val seen = IdentityHashMap<COSDictionary, Unit>()
    private val spots = IdentityHashMap<COSDictionary, Spot>()
    private val spaces = HashMap<Int, PageSpace>()

    init {
        val onPages = mutableListOf<COSDictionary>()
        document.pages.forEachIndexed { index, page ->
            page.cosObject.list("Annots").forEachIndexed { order, note ->
                if (note is COSDictionary && note.getNameAsString(COSName.SUBTYPE) == "Widget" && note !in spots) {
                    spots[note] = Spot(index, order)
                    onPages += note
                }
            }
        }
        val top = Inherited(look = value.getString(COSName.DA), side = value.getInt(COSName.Q, 0))
        for (field in value.list("Fields")) read(field, top, 0)
        // Some forms forget to list a few.
        for (widget in onPages) if (widget !in seen && !widget.containsKey("Parent")) read(widget, top, 0)
        fields = read.sortedWith(compareBy({ first(it)?.page ?: Int.MAX_VALUE }, { first(it)?.order ?: 0 }))
    }

    private fun first(field: Field) = field.widgets.mapNotNull { spots[it.value] }.minWithOrNull(compareBy({ it.page }, { it.order }))

    private fun read(item: COSBase?, group: Inherited, depth: Int) {
        val node = item as? COSDictionary ?: return
        if (depth >= 50 || node in seen) return
        seen[node] = Unit
        fun number(name: String) = COSName.getPDFName(name).let { if (node.containsKey(it)) node.getInt(it) else null }
        val own = Inherited(
            node.getNameAsString(COSName.FT) ?: group.type, number("Ff") ?: group.flags, node.entry("V") ?: group.value,
            node.getString(COSName.DA) ?: group.look, number("Q") ?: group.side, number("MaxLen") ?: group.longest,
            (node.entry("Opt") as? COSArray)?.items() ?: group.options, node.getString(COSName.T) ?: group.name, node.getString(COSName.TU) ?: group.title,
        )
        val children = node.list("Kids").filterIsInstance<COSDictionary>()
        // What has a name is a field. What doesn't is only a place that shows this one.
        if (children.any { it.containsKey("T") }) return children.forEach { read(it, own, depth + 1) }
        children.forEach { seen[it] = Unit }
        add(node, own, children.ifEmpty { listOf(node) })
    }

    private fun add(node: COSDictionary, own: Inherited, shownBy: List<COSDictionary>) {
        val widgets = shownBy.mapNotNull { widget ->
            val spot = spots[widget] ?: return@mapNotNull null
            val area = widget.box("Rect") ?: return@mapNotNull null
            Widget(
                widget, spot.page, area, if (own.type == "Btn") state(widget) else null,
                widget.getInt(COSName.F, 0) and HIDDEN != 0 || area.width <= 0 || area.height <= 0,
            )
        }
        val (kind, now, options) = content(own, widgets)
        val isPassword = own.type == "Tx" && (own.has(13) || own.has(20))
        val name = own.name.replace(Regex("\\[[0-9]+]"), "").replace('_', ' ').trim()
        val places = widgets.filter { !it.isHidden }.map { widget ->
            val space = spaces.getOrPut(widget.page) { PageSpace(document.getPage(widget.page)) }
            FormField.Place(widget.page + 1, space.shown(widget.area), widget.state)
        }
        val offered = kind?.takeIf { places.isNotEmpty() && !own.has(0) && !isPassword }
            ?.let { FormField(read.size, own.title?.trim().orEmpty().ifEmpty { name }, it, now, own.has(1), places) }
        read += Field(
            node, read.size, own.type.orEmpty(), own.flags, now, options, own.longest?.takeIf { it > 0 }, FieldPaint(own.look, own.side, fonts), widgets,
            own.type == "Sig" && own.value is COSDictionary, offered,
        )
    }

    /** What kind it is, what it says now, and what there is to choose from. */
    private fun content(own: Inherited, widgets: List<Widget>): Triple<Kind?, Value, List<Option>> = when (own.type) {
        "Tx" -> Triple(Kind.Text(own.has(12), own.longest?.takeIf { it > 0 }), Value.Text(text(own.value).orEmpty()), emptyList())
        "Sig" -> Triple(Kind.Signature, Value.On(own.value is COSDictionary), emptyList())
        "Ch" -> {
            val options = own.options.orEmpty().mapNotNull { option ->
                if (option is COSArray) option.items().mapNotNull(::text).takeIf { it.size == 2 }?.let { Option(it[0], it[1]) } else text(option)?.let { Option(it, it) }
            }
            val values = (own.value as? COSArray)?.items()?.mapNotNull(::text) ?: listOfNotNull(text(own.value))
            val isMenu = own.has(17)
            Triple(Kind.Choice(options, !isMenu && own.has(21), isMenu && own.has(18)), Value.Chosen(values.filter { it.isNotEmpty() }), options)
        }
        "Btn" -> if (own.has(16)) Triple(null, Value.Text(""), emptyList()) else button(own, widgets)
        else -> Triple(null, Value.Text(""), emptyList())
    }

    private fun button(own: Inherited, widgets: List<Widget>): Triple<Kind?, Value, List<Option>> {
        val on = if (own.value != null) text(own.value) else widgets.firstNotNullOfOrNull { widget -> widget.value.getNameAsString(COSName.AS)?.takeIf { it != "Off" } }
        val chosen = on?.takeIf { it != "Off" && it.isNotEmpty() }
        if (!own.has(15) && widgets.mapNotNull { it.state }.distinct().size <= 1) return Triple(Kind.Checkbox, Value.On(chosen != null), emptyList())
        val options = widgets.mapIndexedNotNull { index, widget ->
            val state = widget.state ?: return@mapIndexedNotNull null
            Option(state, listOf(text(own.options?.getOrNull(index)), widget.value.getString(COSName.TU)).firstOrNull { !it.isNullOrEmpty() } ?: state)
        }.distinctBy { it.id }
        return Triple(Kind.Radio(options), Value.Chosen(listOfNotNull(chosen)), options)
    }

    /** The name of its picture that isn't "Off". */
    private fun state(widget: COSDictionary) =
        widget.dictionary("AP")?.dictionary("N")?.takeIf { it !is COSStream }?.keySet()?.map { it.name }?.firstOrNull { it != "Off" } ?: "Yes"

    private fun text(value: COSBase?) = when (value) {
        is COSString -> value.string
        is COSName -> value.name
        is COSStream -> value.toTextString()
        else -> null
    }

    companion object {
        /** The flags for "hidden" and "not on a screen". */
        const val HIDDEN = 0b100010

        /** Null if the PDF has no form. */
        fun of(document: PDDocument) = document.documentCatalog.cosObject.dictionary("AcroForm")?.let { PdfForm(it, document) }
    }
}
