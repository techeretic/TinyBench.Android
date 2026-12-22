package tools.tinybench.android.job

import androidx.annotation.StringRes
import kotlin.math.min
import tools.tinybench.android.R
import tools.tinybench.android.core.FormField
import tools.tinybench.android.core.FormField.Value
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageItems
import tools.tinybench.android.core.PageMark
import tools.tinybench.android.core.PageSize
import tools.tinybench.android.core.PlacedText
import tools.tinybench.android.core.SignablePdf
import tools.tinybench.android.core.Signature
import tools.tinybench.android.core.SigningInk

/**
 * What someone does to a PDF with Sign & Fill PDF. It is only kept in memory, with the job, and goes when the job does. Every
 * change gives a new one.
 */
data class Signing(
    val document: SignablePdf,
    val items: PageItems<PageMark> = PageItems(),
    /** Only what is different from the file. */
    val values: Map<Int, Value> = emptyMap(),
    val isPermanent: Boolean = false,
    /** The page being looked at, starting at 1. */
    val page: Int = 1,
    /** To put it in more places without drawing it again. */
    val last: Signature? = null,
    val ink: SigningInk = SigningInk.BLACK,
    /** Someone read what to know before anything is changed. */
    val isWarned: Boolean = false,
    /** What was filled in, to undo it. */
    private val filled: List<Filling> = emptyList(),
) {
    /** How many steps the items had, the field, and what it said. */
    data class Filling(val steps: Int, val field: Int, val old: Value?)

    val pages get() = document.pages
    val here get() = items.on(page)
    val selected get() = items.selected?.takeIf { it.page == page }
    val hasForm get() = document.fillable.isNotEmpty()
    val hasSignature get() = items.all.any { it.content is PageMark.Signed }
    val isChanged get() = items.all.isNotEmpty() || values.isNotEmpty() || (isPermanent && hasForm)
    val canUndo get() = items.canUndo || filled.isNotEmpty()
    /** The first field with a letter that no font here has, and that letter. */
    val undrawable by lazy { document.undrawable(values) }

    @get:StringRes val warning get() = when {
        document.isSigned -> R.string.already_signed
        document.hasUnknownForm -> R.string.unknown_form
        else -> null
    }

    fun value(field: FormField) = values[field.id] ?: field.value

    fun set(field: FormField, value: Value): Signing {
        if (value == value(field)) return this
        val new = if (value == field.value) values - field.id else values + (field.id to value)
        // Typing a word is one step.
        val isSameStep = value is Value.Text && filled.lastOrNull()?.let { it.field == field.id && it.steps == items.steps } == true
        return copy(values = new, filled = if (isSameStep) filled else filled + Filling(items.steps, field.id, values[field.id]))
    }

    fun show(number: Int) = if (number in 1..pages) copy(page = number, items = items.select(null)) else this
    fun edit(work: PageItems<PageMark>.() -> PageItems<PageMark>) = copy(items = items.work())

    /** Whatever came last, on any page. */
    fun undo(): Signing {
        val last = filled.lastOrNull()
        if (last != null && last.steps >= items.steps) {
            val field = document.fields.first { it.id == last.field }
            return copy(
                values = if (last.old == null) values - last.field else values + (last.field to last.old), filled = filled.dropLast(1),
                page = if (field.places.any { it.page == page }) page else field.places[0].page,
            )
        }
        val new = items.undo()
        // Show where it was.
        val changed = new.all.firstOrNull { it !in items.all } ?: items.all.firstOrNull { it !in new.all }
        return copy(items = new, page = changed?.page ?: page)
    }

    // Placing

    /** Puts a signature in a field that is meant for one, or else in the middle of what is in sight. */
    fun place(signature: Signature, field: Frame?, x: Float, y: Float, size: PageSize): Signing {
        val shape = signature.size.width / signature.size.height
        val width = if (field != null) min(field.width * 0.96f, field.height * 0.96f * shape) else min(size.width * 0.35f, size.height * 0.12f * shape)
        return copy(last = signature)
            .add(PageMark.Signed(signature), width, width / shape, field?.middleX ?: x, field?.middleY ?: y, field != null, size)
    }

    fun place(text: PlacedText, x: Float, y: Float, size: PageSize) =
        text.size(PlacedText.USUAL_SIZE).let { add(PageMark.Words(text), it.width, it.height, x, y, false, size) }

    private fun add(mark: PageMark, width: Float, height: Float, x: Float, y: Float, isExact: Boolean, size: PageSize): Signing {
        var frame = Frame(x - width / 2, y - height / 2, x + width / 2, y + height / 2)
        // Not on top of something else, where it would be hard to read.
        while (!isExact && frame.bottom + 14 < size.height && here.any { it.frame.overlaps(frame) }) {
            frame = frame.moved(0f, 14f)
        }
        return edit { add(mark, page, frame, size) }
    }

    /** A text that was corrected keeps the size of its letters. */
    fun correct(id: Int, text: PlacedText, size: PageSize): Signing {
        val item = items.all.find { it.id == id } ?: return this
        val old = (item.content as? PageMark.Words)?.text ?: return this
        val new = text.size(old.points(item.frame.height))
        return edit { replace(id, PageMark.Words(text), new.width, new.height, size) }
    }

    /** A place for a signature on this page that is still empty. */
    fun emptyField(): Frame? = document.fields.filter { it.kind == FormField.Kind.Signature && it.value.isEmpty }.flatMap { it.places }
        .firstOrNull { place -> place.page == page && here.none { it.frame.overlaps(place.frame) } }?.frame
}
