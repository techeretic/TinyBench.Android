package tools.tinybench.android.core

/** What is wrong with the pages someone typed. */
sealed class RangeProblem : Exception() {
    data object NothingTyped : RangeProblem() { private fun readResolve(): Any = NothingTyped }
    data class NotARange(val text: String) : RangeProblem()
    data class Backwards(val first: Int, val last: Int) : RangeProblem()
    data class NoSuchPage(val page: String, val pages: Int) : RangeProblem()
}

/** Pages someone typed, such as "1-3, 5, 8-". Page numbers start at 1. */
object PageRanges {
    private val parts = Regex("[,;\n]")
    // The keyboard can turn two hyphens into a long one.
    private val dash = Regex("[-–—−]")

    /** The ranges in the order they were typed. "8-" goes on to the last page, and "-3" starts at the first. */
    fun parse(typed: String, pages: Int): List<IntRange> {
        val ranges = typed.split(parts).map { it.trim() }.filter { it.isNotEmpty() }.map { text ->
            val ends = text.split(dash).map { it.trim() }
            if (ends.size > 2 || ends.all { it.isEmpty() } || ends.any { end -> end.any { it !in '0'..'9' } }) {
                throw RangeProblem.NotARange(text)
            }
            val first = page(ends[0], 1, pages)
            val last = if (ends.size == 1) first else page(ends[1], pages, pages)
            if (first > last) throw RangeProblem.Backwards(first, last)
            first..last
        }
        return ranges.ifEmpty { throw RangeProblem.NothingTyped }
    }

    private fun page(digits: String, open: Int, pages: Int): Int {
        if (digits.isEmpty()) return open
        // Too many digits for a number is no page either.
        return digits.toIntOrNull()?.takeIf { it in 1..pages } ?: throw RangeProblem.NoSuchPage(digits, pages)
    }
}

/** How to divide a PDF. */
sealed interface SplitWay {
    data object EveryPage : SplitWay
    data class Every(val size: Int) : SplitWay
    /** Pages someone typed: a file for each range, or one file with all of them. */
    data class Ranges(val typed: String, val together: Boolean) : SplitWay

    /** The page numbers of each new file. */
    fun parts(pages: Int): List<List<Int>> = when (this) {
        EveryPage -> (1..pages).map { listOf(it) }
        is Every -> (1..pages).chunked(size.coerceAtLeast(1))
        is Ranges -> PageRanges.parse(typed, pages).map { it.toList() }.let { if (together) listOf(it.flatten()) else it }
    }
}

sealed interface TurnWhich {
    data object All : TurnWhich
    /** Pages that are wider than tall as people see them. */
    data object Sideways : TurnWhich
    data class Chosen(val typed: String) : TurnWhich

    /** The numbers of the pages to turn. A page typed twice is still turned once. */
    fun pages(of: PdfSummary): List<Int> = when (this) {
        All -> (1..of.pages).toList()
        Sideways -> of.sideways
        is Chosen -> PageRanges.parse(typed, of.pages).flatten().distinct().sorted()
    }
}
