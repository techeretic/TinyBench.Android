package tools.tinybench.android.job

import tools.tinybench.android.core.BlackBox
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageItems
import tools.tinybench.android.core.PageSize
import tools.tinybench.android.core.PdfSearch

/** What someone does to a PDF with Redact PDF. It is only kept in memory, with the job. Every change gives a new one. */
data class Redacting(
    val pages: Int,
    val items: PageItems<BlackBox> = PageItems(),
    /** The page being looked at, starting at 1. */
    val page: Int = 1,
    /** One finger draws a box. Otherwise it moves the page. */
    val isDrawing: Boolean = true,
    /** What was searched for, to say later where it still is. */
    val words: List<String> = emptyList(),
    /** Pages whose boxes were on the screen. */
    private val seen: Set<Int> = emptySet(),
) {
    data class Boxed(val page: Int, val count: Int, val isSeen: Boolean)

    val here get() = items.on(page)
    val selected get() = items.selected?.takeIf { it.page == page }
    val boxed get() = items.all.groupBy { it.page }.map { (page, boxes) -> Boxed(page, boxes.size, page in seen) }.sortedBy { it.page }
    val unseen get() = boxed.count { !it.isSeen }

    private fun look() = if (items.on(page).isEmpty()) this else copy(seen = seen + page)

    fun show(number: Int) = if (number in 1..pages) copy(page = number, items = items.select(null)).look() else this
    fun edit(work: PageItems<BlackBox>.() -> PageItems<BlackBox>) = copy(items = items.work()).look()

    fun undo(): Redacting {
        val new = items.undo()
        // Show where it was, unless that was on several pages at once.
        val changed = (new.all.filter { it !in items.all } + items.all.filter { it !in new.all }).map { it.page }.distinct()
        return copy(items = new, page = changed.singleOrNull() ?: page, seen = seen.filterTo(HashSet()) { new.on(it).isNotEmpty() }).look()
    }

    /** Where a finger went. Not selected, so that the next one can start right beside it. */
    fun draw(area: Frame, size: PageSize) = edit { addCut(BlackBox, listOf(PageItems.Cut(page, area, size))) }

    /** One to move into place without drawing. */
    fun add(x: Float, y: Float, size: PageSize): Redacting {
        val width = size.width * 0.35f
        val height = size.width * 0.05f
        var frame = Frame(x - width / 2, y - height / 2, x + width / 2, y + height / 2)
        // Not right on top of the last one, where nobody would see it.
        while (frame.bottom + height < size.height && here.any { kotlin.math.abs(it.frame.middleX - frame.middleX) < 8 && kotlin.math.abs(it.frame.middleY - frame.middleY) < 8 }) {
            frame = frame.moved(0f, height * 1.2f)
        }
        return edit { add(BlackBox, page, frame, size) }
    }

    /** Boxes what was found, and remembers what it was. What is under a box already doesn't need another one. */
    fun add(found: PdfSearch.Found, typed: String) = add(found, listOf(typed))

    fun add(found: PdfSearch.Found, typed: List<String>): Redacting {
        val new = found.places.filter { place -> items.on(place.page).none { it.frame.contains(place.frame) } }
        return copy(items = items.addCut(BlackBox, new), words = (words + typed.map(String::trim)).distinct(), seen = seen - new.map { it.page }.toSet()).look()
    }
}
