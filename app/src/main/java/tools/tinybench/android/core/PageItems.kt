package tools.tinybench.android.core

import kotlin.math.max
import kotlin.math.min

/** A place on a page as people see it, turned and cropped: in points from the top left. So it means the same on every screen. */
data class Frame(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val middleX get() = (left + right) / 2
    val middleY get() = (top + bottom) / 2
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun contains(other: Frame) = other.left >= left && other.right <= right && other.top >= top && other.bottom <= bottom
    fun overlaps(other: Frame) = left < other.right && other.left < right && top < other.bottom && other.top < bottom
    fun moved(x: Float, y: Float) = Frame(left + x, top + y, right + x, bottom + y)
    fun grown(x: Float, y: Float = x) = Frame(left - x, top - y, right + x, bottom + y)
    fun with(other: Frame) = Frame(min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom))
}

/** Width and height of a page as people see it, in points. */
data class PageSize(val width: Float, val height: Float) {
    val whole get() = Frame(0f, 0f, width, height)
}

/**
 * Things that someone puts on the pages of a PDF: where they are, which one is selected, and what was done, to undo it. What
 * they are is up to the tool. Every change gives a new one.
 */
@ConsistentCopyVisibility
data class PageItems<C> private constructor(
    val all: List<Item<C>>, val selection: Int?, private val past: List<List<Item<C>>>, private val nextId: Int, private val isDragging: Boolean,
) {
    constructor() : this(emptyList(), null, emptyList(), 1, false)

    /** [page] starts at 1. */
    data class Item<C>(val id: Int, val page: Int, val frame: Frame, val content: C)

    val canUndo get() = past.isNotEmpty()
    /** How many can be undone. */
    val steps get() = past.size
    val selected get() = all.find { it.id == selection }
    fun on(page: Int) = all.filter { it.page == page }

    fun select(id: Int?) = copy(selection = id)

    /** Puts something new on a page, above the rest, and selects it. */
    fun add(content: C, page: Int, frame: Frame, size: PageSize) =
        remember().copy(all = all + Item(nextId, page, inside(frame, size), content), selection = nextId, nextId = nextId + 1)

    data class Cut(val page: Int, val frame: Frame, val size: PageSize)

    /** Several things as one step to undo. What goes past a page's edge is cut off there, so each still covers all it did. */
    fun addCut(content: C, places: List<Cut>): PageItems<C> {
        if (places.isEmpty()) return this
        val new = places.mapIndexed { index, place -> Item(nextId + index, place.page, cut(place.frame, place.size), content) }
        return remember().copy(all = all + new, selection = null, nextId = nextId + new.size)
    }

    /** Everything until [endDrag] is one step to undo. */
    fun beginDrag() = remember().copy(isDragging = true)
    fun endDrag() = copy(isDragging = false, past = if (past.lastOrNull() == all) past.dropLast(1) else past)

    fun move(id: Int, x: Float, y: Float, size: PageSize) = change(id) { it.copy(frame = inside(it.frame.moved(x, y), size)) }

    /** Pulls the bottom right corner to a point. The top left one stays. With [keepsShape] it can't be stretched. */
    fun pull(id: Int, x: Float, y: Float, keepsShape: Boolean, size: PageSize) = change(id) { item ->
        val old = item.frame
        var width = (x - old.left).coerceAtLeast(SMALLEST).coerceAtMost(size.width - old.left)
        var height = (y - old.top).coerceAtLeast(SMALLEST).coerceAtMost(size.height - old.top)
        if (keepsShape && old.width > 0 && old.height > 0) {
            // As far as the finger went along the diagonal, but never past an edge.
            val wanted = ((x - old.left) * old.width + (y - old.top) * old.height) / (old.width * old.width + old.height * old.height)
            val most = min((size.width - old.left) / old.width, (size.height - old.top) / old.height)
            val scale = min(max(wanted, SMALLEST / max(old.width, old.height)), most)
            width = old.width * scale
            height = old.height * scale
        }
        item.copy(frame = Frame(old.left, old.top, old.left + width, old.top + height))
    }

    fun stretch(id: Int, x: Float, y: Float, size: PageSize): PageItems<C> {
        val frame = all.find { it.id == id }?.frame ?: return this
        return pull(id, frame.right + x, frame.bottom + y, keepsShape = false, size)
    }

    /** Larger or smaller around its middle. */
    fun scale(id: Int, by: Float, size: PageSize) = change(id) { item ->
        val old = item.frame
        val least = min(SMALLEST / max(old.width, old.height), 1f)
        val factor = by.coerceAtLeast(least).coerceAtMost(max(min(size.width / old.width, size.height / old.height), 0.01f))
        item.copy(frame = inside(old.grown(old.width * (factor - 1) / 2, old.height * (factor - 1) / 2), size))
    }

    /** Something else in the same place, such as a text that was corrected. It keeps its left side and its middle. */
    fun replace(id: Int, content: C, width: Float, height: Float, size: PageSize) = change(id) { item ->
        val top = item.frame.middleY - height / 2
        item.copy(content = content, frame = inside(Frame(item.frame.left, top, item.frame.left + width, top + height), size))
    }

    fun remove(id: Int) =
        if (all.none { it.id == id }) this else remember().copy(all = all.filter { it.id != id }, selection = selection.takeIf { it != id })

    fun undo(): PageItems<C> {
        val last = past.lastOrNull() ?: return this
        return copy(all = last, past = past.dropLast(1), isDragging = false, selection = selection.takeIf { id -> last.any { it.id == id } })
    }

    private fun change(id: Int, edit: (Item<C>) -> Item<C>): PageItems<C> {
        val new = all.map { if (it.id == id) edit(it) else it }
        return if (new == all) this else (if (isDragging) this else remember()).copy(all = new)
    }

    private fun remember() = copy(past = past + listOf(all))

    companion object {
        /** No side gets smaller than this. */
        const val SMALLEST = 6f

        private fun cut(frame: Frame, size: PageSize): Frame {
            fun side(low: Float, high: Float, most: Float): Pair<Float, Float> {
                val least = min(SMALLEST, most)
                val from = low.coerceIn(0f, most)
                val to = high.coerceIn(0f, most)
                if (to - from >= least) return from to to
                val start = ((from + to - least) / 2).coerceIn(0f, most - least)
                return start to start + least
            }
            val (left, right) = side(frame.left, frame.right, size.width)
            val (top, bottom) = side(frame.top, frame.bottom, size.height)
            return Frame(left, top, right, bottom)
        }

        /** Moved so that all of it is on the page, and only made smaller if it is larger than that. */
        private fun inside(frame: Frame, size: PageSize): Frame {
            val scale = minOf(1f, size.width / max(frame.width, 0.001f), size.height / max(frame.height, 0.001f))
            val width = frame.width * scale
            val height = frame.height * scale
            val left = frame.left.coerceIn(0f, max(size.width - width, 0f))
            val top = frame.top.coerceIn(0f, max(size.height - height, 0f))
            return Frame(left, top, left + width, top + height)
        }
    }
}
