package tools.tinybench.android.core

import android.graphics.Canvas
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import tools.tinybench.android.core.FormField.Value

/**
 * Fills in the form of an open PDF. Every new value gets a picture of its own ("appearance"), drawn by Android: other apps show
 * that, and most can't draw languages that the form's font lacks. With [only], the index of a page, the rest isn't filled in.
 */
class FormFilling(private val document: PDDocument, private val form: PdfForm, values: Map<Int, Value>, private val drawings: Drawings, private val only: Int? = null) {
    /** The new values, as they are saved. */
    val changed = HashMap<Int, Value>()
    private val looks = mutableListOf<((Int, Matrix) -> PDFormXObject) -> Unit>()

    init {
        for (field in form.fields) {
            if (only != null && field.widgets.none { it.page == only }) continue
            val value = values[field.id]?.let { fitting(it, field) } ?: field.now
            if (value != field.now) { changed[field.id] = value; set(value, field) }
            for (widget in field.widgets) if (only == null || widget.page == only) draw(value, field, widget)
        }
    }

    /** Never more than the form has room for. */
    private fun fitting(value: Value, field: PdfForm.Field) = if (value is Value.Text && field.longest != null) Value.Text(value.text.take(field.longest)) else value

    private fun set(value: Value, field: PdfForm.Field) {
        val node = field.value
        node.drop("V", "RV", "I")
        val new: COSBase? = when {
            value is Value.Text -> COSString(value.text)
            value is Value.Chosen && field.type == "Ch" -> {
                val places = value.ids.mapNotNull { id -> field.options.indexOfFirst { it.id == id }.takeIf { it >= 0 } }.sorted()
                if (places.isNotEmpty() && !field.has(17)) node.setItem("I", COSArray().apply { places.forEach { add(COSInteger.get(it.toLong())) } })
                if (value.ids.size > 1) COSArray().apply { value.ids.forEach { add(COSString(it)) } } else value.ids.firstOrNull()?.let(::COSString)
            }
            else -> COSName.getPDFName(states(value, field).firstOrNull() ?: "Off")
        }
        if (new != null) node.setItem(COSName.V, new)
    }

    /** The names of the widgets that are on. */
    private fun states(value: Value, field: PdfForm.Field) = when (value) {
        is Value.On -> if (value.isOn) field.widgets.mapNotNull { it.state }.take(1) else emptyList()
        is Value.Chosen -> value.ids
        is Value.Text -> emptyList()
    }

    // Pictures

    private fun draw(value: Value, field: PdfForm.Field, widget: PdfForm.Widget) {
        val isNew = field.id in changed
        val there = widget.value.dictionary("AP")?.dictionary("N")
        val turn = widget.value.dictionary("MK")?.getInt(COSName.R, 0)?.mod(360) ?: 0
        val room = if (turn % 180 == 0) PageSize(widget.area.width, widget.area.height) else PageSize(widget.area.height, widget.area.width)
        if (room.width <= 0 || room.height <= 0) return
        val box = box(widget, field)
        // Forms on turned pages turn their fields back, to be upright.
        val turned = Matrix.getRotateInstance(Math.toRadians(turn.toDouble()), 0f, 0f)
        if (field.type == "Btn" && !field.has(16) && widget.state != null) {
            val isOn = widget.state in states(value, field)
            val state = COSName.getPDFName(if (isOn) widget.state else "Off")
            if (isNew) widget.value.setItem(COSName.AS, state)
            // Most forms have pictures of both.
            val hasPicture = there != null && there !is COSStream && there.containsKey(widget.state)
            if (hasPicture || (!isNew && value.isEmpty)) return
            widget.value.setItem(COSName.AS, state)
            val on = drawings.add(room) { field.paint.draw(box, room, it); field.paint.drawSign(box.sign, room, it) }
            val off = drawings.add(room) { field.paint.draw(box, room, it) }
            looks += { made ->
                val states = COSDictionary()
                states.setItem(widget.state, made(on, turned))
                states.setItem("Off", made(off, turned))
                show(widget, states)
            }
        } else if (field.type == "Tx" || field.type == "Ch") {
            if (!isNew && !form.isUndrawn && (there != null || value.isEmpty)) return
            val look = drawings.add(room) { field.paint.draw(box, room, it); write(value, field, room, box.width, it) }
            looks += { made ->
                widget.value.drop("AS")
                show(widget, made(look, turned).cosObject)
            }
        }
    }

    private fun show(widget: PdfForm.Widget, look: COSBase) = widget.value.setItem("AP", COSDictionary().apply { setItem("N", look) })

    private fun write(value: Value, field: PdfForm.Field, room: PageSize, border: Float, canvas: Canvas) {
        val paint = field.paint
        canvas.clipRect(border, border, room.width - border, room.height - border)
        when (value) {
            is Value.On -> Unit
            is Value.Text -> when {
                field.has(13) -> paint.drawLine("•".repeat(value.text.length), room, border, canvas)
                field.has(12) -> paint.drawLines(value.text, room, border, canvas)
                field.has(24) && field.longest != null && field.longest <= 1000 -> paint.drawCells(value.text, field.longest, room, border, canvas)
                else -> paint.drawLine(value.text, room, border, canvas)
            }
            is Value.Chosen ->
                if (field.has(17)) paint.drawLine(value.ids.firstOrNull()?.let { id -> field.options.find { it.id == id }?.name ?: id }.orEmpty(), room, border, canvas)
                else paint.drawList(field.options.map { it.name }, field.options.indices.filterTo(HashSet()) { field.options[it].id in value.ids }, room, border, canvas)
        }
    }

    private fun box(widget: PdfForm.Widget, field: PdfForm.Field): FieldPaint.Box {
        val look = widget.value.dictionary("MK")
        fun color(name: String) = FieldPaint.color(look?.list(name).orEmpty().filterIsInstance<COSNumber>().map { it.floatValue() })
        val line = color("BC")
        val own = widget.value.dictionary("BS")?.entry("W") ?: widget.value.list("Border").getOrNull(2)
        val isRadio = field.type == "Btn" && field.has(15)
        val sign = look?.getString("CA") ?: if (isRadio) "l" else "4"
        return FieldPaint.Box(color("BG"), line, if (line == null) 0f else ((own as? COSNumber)?.floatValue() ?: 1f).coerceIn(0f, 12f), isRadio && sign == "l", sign)
    }

    // Finishing

    /** Puts the pictures in. [permanent] makes all values part of the pages, and leaves no form. */
    fun finish(permanent: Boolean, drawn: (Int, Matrix) -> PDFormXObject) {
        looks.forEach { it(drawn) }
        val root = document.documentCatalog.cosObject
        // A maker's app complains about rights it gave to the original.
        root.drop("Perms")
        if (!permanent) {
            // The other form inside would still say what it did, and some apps would only show that one.
            form.value.drop("NeedAppearances", "XFA")
            val resources = form.value.dictionary("DR") ?: COSDictionary().also { form.value.setItem("DR", it) }
            val fonts = resources.dictionary("Font") ?: COSDictionary().also { resources.setItem("Font", it) }
            if (!form.value.containsKey("DA")) {
                if (!fonts.containsKey("Helv")) fonts.setItem("Helv", COSDictionary().apply { setItem(COSName.TYPE, COSName.FONT); setItem(COSName.SUBTYPE, COSName.TYPE1); setItem(COSName.BASE_FONT, COSName.getPDFName("Helvetica")) })
                form.value.setString(COSName.DA, "/Helv 0 Tf 0 g")
            }
            return
        }
        document.pages.forEachIndexed { index, page -> if (only == null || index == only) flatten(page) }
        root.drop("AcroForm")
        // Something else can point to a field, such as the reading order. Nothing of it stays.
        for (field in form.fields) { field.value.clear(); field.widgets.forEach { it.value.clear() } }
    }

    /** What its fields show becomes part of the page. */
    private fun flatten(page: PDPage) {
        val notes = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return
        val widgets = notes.items().filterIsInstance<COSDictionary>().filter { it.getNameAsString(COSName.SUBTYPE) == "Widget" }
        if (widgets.isEmpty()) return
        val kept = COSArray()
        for (index in 0 until notes.size()) if (widgets.none { it === notes.getObject(index) }) kept.add(notes.get(index))
        page.cosObject.setItem(COSName.ANNOTS, kept)
        val marks = widgets.mapNotNull(::mark)
        if (marks.isEmpty()) return
        PdfStamper.tidy(page, document)
        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
            for ((look, place) in marks) {
                content.saveGraphicsState()
                content.transform(place)
                content.drawForm(look)
                content.restoreGraphicsState()
            }
        }
    }

    /** What a widget shows, and how a reader puts that in its place: moved and stretched. */
    private fun mark(widget: COSDictionary): Pair<PDFormXObject, Matrix>? {
        val area = widget.box("Rect") ?: return null
        if (widget.getInt(COSName.F, 0) and PdfForm.HIDDEN != 0 || area.width <= 0 || area.height <= 0) return null
        val there = widget.dictionary("AP")?.dictionary("N") ?: return null
        val look = (if (there is COSStream) there else widget.getNameAsString(COSName.AS)?.let { there.entry(it) }) as? COSStream ?: return null
        val box = look.box("BBox") ?: return null
        look.setItem(COSName.SUBTYPE, COSName.FORM)
        if (!look.containsKey("Resources")) form.value.entry("DR")?.let { look.setItem("Resources", it) }
        val form = PDFormXObject(look)
        val turned = around(box, form.matrix)
        if (turned.width <= 0 || turned.height <= 0) return null
        val x = area.width / turned.width
        val y = area.height / turned.height
        return form to Matrix(x, 0f, 0f, y, area.lowerLeftX - turned.lowerLeftX * x, area.lowerLeftY - turned.lowerLeftY * y)
    }

    private fun around(box: PDRectangle, matrix: Matrix): PDRectangle {
        val points = listOf(box.lowerLeftX, box.upperRightX).flatMap { x -> listOf(box.lowerLeftY, box.upperRightY).map { y -> matrix.transformPoint(x, y) } }
        val left = points.minOf { it.x }
        val low = points.minOf { it.y }
        return PDRectangle(left, low, points.maxOf { it.x } - left, points.maxOf { it.y } - low)
    }
}
