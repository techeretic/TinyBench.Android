package tools.tinybench.android.core

import android.graphics.RectF
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.UUID
import tools.tinybench.android.core.FormField.Value

/** A PDF to sign and to fill in. */
class SignablePdf private constructor(
    val file: File, val pages: Int, val fields: List<FormField>,
    /** Someone put a digital signature in it, which stops being valid with any change. */
    val isSigned: Boolean,
    /** The form adds things up by itself, but only in the app it was made for. */
    val addsUp: Boolean,
    /** It has a form that only works in one maker's app, and nothing that can be filled in here. */
    val hasUnknownForm: Boolean,
) {
    /** What can be filled in. Signature fields are only places. */
    val fillable = fields.filter { it.kind != FormField.Kind.Signature }

    /** The first field that uses a character no font has, and the character. */
    fun undrawable(values: Map<Int, Value>): Pair<FormField, String>? = fields.firstNotNullOfOrNull { field ->
        (values[field.id] as? Value.Text)?.let { WatermarkDrawing.missing(it.text) }?.let { field to it }
    }

    /** Saves one page the way it will look with these values, without what is put on it. The number starts at 1. */
    fun preview(page: Int, values: Map<Int, Value>, to: File) = PdfFiles.writing(listOf(to)) {
        PdfFiles.open(file, scratch = to).use { document ->
            val drawings = Drawings(File(to.parentFile, "${to.name}.drawings"))
            val filling = PdfForm.of(document)?.let { FormFilling(document, it, values, drawings, only = page - 1) }
            drawings.with(document, {}) { drawn ->
                filling?.finish(permanent = true, drawn)
                PDDocument(PdfFiles.onDisk(to)).use { alone ->
                    val old = document.getPage(page - 1)
                    val new = alone.importPage(old)
                    new.resources = old.resources
                    // Nothing that leads to the rest of the file.
                    new.cosObject.drop("B", "AA", "StructParents")
                    val notes = COSArray()
                    for (note in old.cosObject.list("Annots")) if (note is COSDictionary) notes.add(COSDictionary(note).apply { drop("A", "AA", "Dest", "Parent", "P", "Popup", "IRT", "StructParent") })
                    new.cosObject.setItem(COSName.ANNOTS, notes)
                    PdfFiles.save(alone, to)
                }
            }
        }
    }

    /**
     * Saves a copy with everything. [permanent] makes the form's values part of the pages. [goOn] is told how far it is, from 0
     * to 1, and throws to stop.
     */
    fun save(items: List<PageItems.Item<PageMark>>, values: Map<Int, Value>, permanent: Boolean, to: File, goOn: (Float) -> Unit = {}): PdfSummary = PdfFiles.writing(listOf(to)) {
        goOn(0f)
        var changed: Map<Int, Value> = emptyMap()
        PdfFiles.open(file, scratch = to).use { document ->
            if (document.isEncrypted && !document.currentAccessPermission.canModify()) throw PdfProblem(PdfProblem.Kind.PROTECTED)
            val drawings = Drawings(File(to.parentFile, "${to.name}.drawings"))
            val form = if (permanent || values.isNotEmpty()) PdfForm.of(document) else null
            val filling = form?.let { FormFilling(document, it, values, drawings) }
            val sheets = items.groupBy { it.page }.map { (number, items) -> Sheet(document.getPage(number - 1), items, permanent, drawings) }
            goOn(0.2f)
            drawings.with(document, { goOn(0.3f) }) { drawn ->
                filling?.finish(permanent, drawn)
                goOn(0.5f)
                for (sheet in sheets) sheet.add(document, drawn)
                document.isAllSecurityToBeRemoved = true
                goOn(0.6f)
                PdfFiles.save(document, to)
            }
            changed = filling?.changed.orEmpty()
        }
        goOn(0.8f)
        check(to, changed, permanent)
        PdfFiles.inspect(to)
    }

    /** Opens the result again: all pages are there, and the form says what it should, or is gone. */
    private fun check(made: File, changed: Map<Int, Value>, permanent: Boolean) = PdfFiles.load(made).use { document ->
        val form = PdfForm.of(document)
        val isRight = document.numberOfPages == pages &&
            if (permanent) form == null else changed.isEmpty() || form != null && form.fields.associate { it.id to it.now }.let { now -> changed.all { now[it.key] == it.value } }
        if (!isRight) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
    }

    /**
     * What goes on one page. Fields and notes are drawn above the page itself, so what is put on those can't be part of the page
     * alone. Android and apps that use its reader show fields but no other notes. So on a field it becomes a field too, a button
     * that does nothing. On another note it becomes a stamp, and is on the page as well, for apps that show no notes.
     */
    private class Sheet(private val page: PDPage, items: List<PageItems.Item<PageMark>>, permanent: Boolean, drawings: Drawings) {
        private val space = PageSpace(page)
        private val below = mutableListOf<PageItems.Item<PageMark>>()
        private class Above(val frame: Frame, val drawing: Int, val isField: Boolean)
        private val above = mutableListOf<Above>()
        private val whole: Int?

        init {
            val covers = page.cosObject.list("Annots").filterIsInstance<COSDictionary>().filter { hides(it, permanent) }
                .mapNotNullTo(mutableListOf()) { note -> note.box("Rect")?.let { space.shown(it) to (note.getNameAsString(COSName.SUBTYPE) == "Widget") } }
            for (item in items) {
                val under = covers.filter { it.first.overlaps(item.frame) }
                if (under.none { it.second }) below += item
                if (under.isEmpty()) continue
                // Once one is above the notes, those that are over it have to be too.
                val isField = under.any { it.second }
                covers += item.frame to isField
                val size = PageSize(item.frame.width, item.frame.height)
                above += Above(item.frame, drawings.add(size) { item.content.draw(it, RectF(0f, 0f, size.width, size.height)) }, isField)
            }
            whole = if (below.isEmpty()) null else drawings.add(space.size) { canvas -> for (item in below) item.content.draw(canvas, item.frame.run { RectF(left, top, right, bottom) }) }
        }

        /** Links and empty signature fields are only places to tap. */
        private fun hides(note: COSDictionary, permanent: Boolean) = when (note.getNameAsString(COSName.SUBTYPE)) {
            "Link", "Popup" -> false
            "Widget" -> !permanent && !isHidden(note) && (note.containsKey("AP") || generateSequence(note) { it.dictionary("Parent") }.take(50).firstNotNullOfOrNull { it.getNameAsString(COSName.FT) } != "Sig")
            else -> !isHidden(note)
        }

        private fun isHidden(note: COSDictionary) = note.getInt(COSName.F, 0) and PdfForm.HIDDEN != 0

        fun add(document: PDDocument, drawn: (Int, Matrix) -> PDFormXObject) {
            if (whole != null) {
                PdfStamper.tidy(page, document)
                PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
                    content.saveGraphicsState()
                    content.transform(space.toPage)
                    content.drawForm(drawn(whole, Matrix()))
                    content.restoreGraphicsState()
                }
            }
            if (above.isEmpty()) return
            val fields = document.documentCatalog.cosObject.dictionary("AcroForm")?.let { form -> form.entry("Fields") as? COSArray ?: COSArray().also { form.setItem("Fields", it) } }
            val notes = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: COSArray()
            // The list can belong to other pages too.
            page.cosObject.setItem(COSName.ANNOTS, COSArray().apply {
                addAll(notes)
                for (one in above) add(COSDictionary().apply {
                    setItem(COSName.TYPE, COSName.ANNOT)
                    if (one.isField) {
                        setItem(COSName.SUBTYPE, COSName.WIDGET)
                        setItem(COSName.FT, COSName.BTN)
                        // A button that can't be pressed.
                        setInt(COSName.FF, (1 shl 16) or 1)
                        setString(COSName.T, "added-${UUID.randomUUID()}")
                        fields?.add(this)
                    } else setItem(COSName.SUBTYPE, COSName.getPDFName("Stamp"))
                    setItem(COSName.RECT, space.own(one.frame).cosArray)
                    // Also on paper, and locked.
                    setInt(COSName.F, 4 or 128)
                    setItem(COSName.P, page.cosObject)
                    setItem("AP", COSDictionary().apply { setItem("N", drawn(one.drawing, space.turned)) })
                })
            })
        }
    }

    companion object {
        fun open(file: File): SignablePdf = PdfFiles.writing(emptyList()) {
            PdfFiles.open(file).use { document ->
                if (document.isEncrypted && !document.currentAccessPermission.canModify()) throw PdfProblem(PdfProblem.Kind.PROTECTED)
                val form = PdfForm.of(document)
                val fields = form?.fields?.mapNotNull { it.offered }.orEmpty()
                SignablePdf(
                    file, document.numberOfPages, fields, form?.fields?.any { it.isSigned } == true || PdfFiles.isSigned(document), form?.addsUp == true,
                    form?.isDouble == true && fields.isEmpty(),
                )
            }
        }
    }
}
