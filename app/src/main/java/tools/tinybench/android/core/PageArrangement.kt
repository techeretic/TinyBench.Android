package tools.tinybench.android.core

/** A page of a new file: its [number] in the original, and how far to [turn] it clockwise, on top of what it has. */
data class PdfPage(val number: Int, val turn: Int = 0)

/**
 * The pages of a PDF while someone rearranges them: their order, how far they are turned, which are selected, and
 * everything that can be undone. Every change gives a new one.
 */
@ConsistentCopyVisibility
data class PageArrangement private constructor(
    val pages: List<PdfPage>,
    /** The numbers the selected pages have in the original. */
    val selection: Set<Int>,
    private val before: PageArrangement?,
) {
    constructor(count: Int) : this((1..count).map { PdfPage(it) }, emptySet(), null)

    val canUndo get() = before != null
    val selected get() = pages.filter { it.number in selection }
    val isAllSelected get() = selection.size == pages.size

    /** At least one page has to stay. */
    fun canDelete(numbers: Set<Int>) = numbers.isNotEmpty() && pages.any { it.number !in numbers }

    // Selecting isn't a step to undo.
    fun toggle(number: Int) = when {
        number in selection -> copy(selection = selection - number)
        pages.any { it.number == number } -> copy(selection = selection + number)
        else -> this
    }

    fun selectAll(all: Boolean) = copy(selection = if (all) pages.mapTo(HashSet()) { it.number } else emptySet())

    fun turn(numbers: Set<Int>, by: Int = 90) =
        change(pages.map { if (it.number in numbers) it.copy(turn = (it.turn + by).mod(360)) else it })

    fun delete(numbers: Set<Int>) =
        if (canDelete(numbers)) change(pages.filter { it.number !in numbers }).copy(selection = selection - numbers) else this

    /** One place earlier (-1) or later (1). Pages that are already at that end stay where they are. */
    fun move(numbers: Set<Int>, by: Int): PageArrangement {
        val moved = pages.toMutableList()
        for (index in if (by < 0) moved.indices else moved.indices.reversed()) {
            val next = index + by
            if (moved[index].number in numbers && next in moved.indices && moved[next].number !in numbers) {
                moved[index] = moved.set(next, moved[index])
            }
        }
        return change(moved)
    }

    fun moveToStart(numbers: Set<Int>) = gather(numbers, 0)
    fun moveToEnd(numbers: Set<Int>) = gather(numbers, pages.count { it.number !in numbers })

    /** Someone dragged a page to a new position. If it is one of several selected pages, the others come along. */
    fun drop(number: Int, at: Int): PageArrangement {
        val from = pages.indexOfFirst { it.number == number }
        if (from < 0 || from == at) return this
        val moving = if (number in selection) selection else setOf(number)
        val rest = pages.toMutableList()
        val dragged = rest.removeAt(from)
        rest.add(at.coerceIn(0, rest.size), dragged)
        return gather(moving, rest.takeWhile { it.number != number }.count { it.number !in moving })
    }

    fun undo() = before ?: this

    /** Puts pages together, in the order they have now, after this many of the others. */
    private fun gather(numbers: Set<Int>, after: Int): PageArrangement {
        val (moving, rest) = pages.partition { it.number in numbers }
        return change(rest.take(after) + moving + rest.drop(after))
    }

    private fun change(new: List<PdfPage>) = if (new == pages) this else PageArrangement(new, selection, this)
}
