package tools.tinybench.android.core.markdown

import tools.tinybench.android.core.markdown.Markdown.Block
import tools.tinybench.android.core.markdown.Markdown.Inline

/** Words that look the same. [link] goes only to where links may go. */
data class Run(
    val text: String, val isStrong: Boolean = false, val isEmphasis: Boolean = false, val isStruck: Boolean = false, val isCode: Boolean = false,
    /** The description of a picture, which isn't shown itself. */
    val isPicture: Boolean = false, val link: String? = null,
)

/**
 * One piece of the preview, small enough to be drawn at once. A long paragraph, a long piece of code and a long table are several of them.
 * So a screen only needs the ones that are in sight.
 */
data class Row(
    val id: Int,
    val edges: List<Edge>,
    /** How many of the innermost start with this row. */
    val newEdges: Int = 0,
    /** Of the innermost list. Only the first row of an item has it. */
    val marker: Marker? = null,
    val content: Content,
    /** Goes on right where the one before it ends. */
    val isContinued: Boolean = false,
    /** Close to the one before it, as in a list without room. */
    val isClose: Boolean = false,
) {
    sealed interface Marker {
        data object Bullet : Marker
        data class Number(val number: Int) : Marker
        data class Task(val isDone: Boolean) : Marker
    }

    /** What it is in, from the outside. */
    sealed interface Edge {
        data object Quote : Edge
        /** With room for the marker: this many digits. */
        data class Item(val digits: Int) : Edge
    }

    sealed interface Content {
        data class Heading(val level: Int, val runs: List<Run>) : Content
        data class Words(val runs: List<Run>) : Content
        data class Code(val code: String, val language: String?) : Content
        /** Some rows of a table, always with the names of its columns. [first] is the number of the first row, from 1. */
        data class Table(val sides: List<Markdown.Side?>, val header: List<List<Run>>, val rows: List<List<List<Run>>>, val first: Int, val rowCount: Int, val columnCount: Int) : Content
        data object Rule : Content
    }
}

internal class Rows private constructor(private val goOn: () -> Unit) {
    private val rows = ArrayList<Row>()
    private val edges = ArrayList<Row.Edge>()
    private var newEdges = 0
    private var marker: Row.Marker? = null
    private var isClose = false

    private fun add(content: Row.Content, isContinued: Boolean = false) {
        // Without some in the middle, if there are very many. The innermost has the marker.
        val shown = if (edges.size > MOST_EDGES) edges.take(MOST_EDGES - 1) + edges.last() else edges.toList()
        rows += Row(rows.size, shown, newEdges, marker, content, isContinued, isClose)
        marker = null
        isClose = false
        newEdges = 0
    }

    private fun add(blocks: List<Block>, isTight: Boolean = false) {
        for ((index, block) in blocks.withIndex()) {
            if (rows.size and 63 == 0) goOn()
            if (isTight && index > 0) isClose = true
            when (block) {
                is Block.Heading -> parts(runs(block.words)).forEachIndexed { part, runs -> add(Row.Content.Heading(block.level, runs), part > 0) }
                is Block.Paragraph -> parts(runs(block.words)).forEachIndexed { part, runs -> add(Row.Content.Words(runs), part > 0) }
                is Block.Code -> code(block)
                is Block.Quote -> {
                    addMarker()
                    edges += Row.Edge.Quote
                    newEdges++
                    add(block.blocks)
                    removeEdge()
                }
                is Block.Items -> { addMarker(); list(block, isTight) }
                is Block.Table -> { addMarker(); table(block) }
                Block.Rule -> add(Row.Content.Rule)
            }
        }
    }

    private fun removeEdge() {
        edges.removeAt(edges.size - 1)
        // An empty quote has no row.
        newEdges = maxOf(0, newEdges - 1)
    }

    /** On a line of its own, where what follows has none for it. */
    private fun addMarker() { if (marker != null) add(Row.Content.Words(emptyList())) }

    private fun list(list: Block.Items, isTight: Boolean) {
        edges += Row.Edge.Item(if (list.start == null) 0 else "${list.start.toLong() + list.items.size - 1}".length)
        newEdges++
        for ((index, item) in list.items.withIndex()) {
            marker = item.isDone?.let(Row.Marker::Task) ?: list.start?.let { Row.Marker.Number(it + index) } ?: Row.Marker.Bullet
            isClose = if (index > 0) list.isTight else isTight
            add(item.blocks, list.isTight)
            addMarker()
        }
        removeEdge()
    }

    private fun code(block: Block.Code) {
        // Lines that nobody can read to their end would stop the screen from scrolling.
        val lines = block.code.removeSuffix("\n").split('\n').map { if (it.length > MOST_LETTERS) it.take(MOST_LETTERS) + "…" else it }
        lines.chunked(MOST_LINES).forEachIndexed { index, part -> add(Row.Content.Code(part.joinToString("\n"), block.language.takeIf { index == 0 }), index > 0) }
    }

    private fun table(table: Block.Table) {
        val columns = minOf(table.header.size, MOST_COLUMNS)
        fun row(cells: List<List<Inline>>) = List(columns) { column -> cells.getOrNull(column)?.let { parts(runs(it), 1000).firstOrNull() }.orEmpty() }
        val step = maxOf(1, MOST_CELLS / maxOf(columns, 1))
        for (start in 0 until maxOf(table.rows.size, 1) step step) {
            goOn()
            add(Row.Content.Table(
                table.sides.take(columns), row(table.header), table.rows.subList(start, minOf(start + step, table.rows.size)).map(::row), start + 1, table.rows.size, table.header.size,
            ))
        }
    }

    companion object {
        const val MOST_EDGES = 6
        const val MOST_LETTERS = 3000
        const val MOST_LINES = 50
        const val MOST_COLUMNS = 30
        const val MOST_CELLS = 200

        fun all(markdown: Markdown, goOn: () -> Unit): List<Row> = Rows(goOn).also { it.add(markdown.blocks) }.rows

        fun runs(parts: List<Inline>) = ArrayList<Run>().also { add(parts, Run(""), it) }

        private fun add(parts: List<Inline>, look: Run, runs: MutableList<Run>) {
            for (part in parts) when (part) {
                // The end of a line is a space.
                is Inline.Text -> runs += look.copy(text = part.text.replace('\n', ' '))
                is Inline.Code -> runs += look.copy(text = part.code, isCode = true)
                is Inline.Emphasis -> add(part.parts, look.copy(isEmphasis = true), runs)
                is Inline.Strong -> add(part.parts, look.copy(isStrong = true), runs)
                is Inline.Strikethrough -> add(part.parts, look.copy(isStruck = true), runs)
                is Inline.Link -> add(part.parts, look.copy(link = part.address), runs)
                is Inline.Picture -> runs += look.copy(text = part.words, isPicture = true)
                Inline.LineBreak -> runs += look.copy(text = "\n")
            }
        }

        /** Parts that can be drawn at once, cut between words where there are any. */
        fun parts(runs: List<Run>, most: Int = MOST_LETTERS): List<List<Run>> {
            if (runs.sumOf { it.text.length } <= most) return listOf(runs)
            val parts = ArrayList<List<Run>>()
            var part = ArrayList<Run>()
            var room = most
            for (run in runs) {
                var start = 0
                while (run.text.length - start > room) {
                    val cut = if (part.isEmpty() || room > 200) cut(run.text, start, start + room) else start
                    if (cut > start) part += run.copy(text = run.text.substring(start, cut))
                    start = cut
                    if (part.isNotEmpty()) parts += part
                    part = ArrayList()
                    room = most
                }
                if (start == run.text.length) continue
                part += run.copy(text = run.text.substring(start))
                room -= run.text.length - start
            }
            if (part.isNotEmpty()) parts += part
            return parts
        }

        /** After a space, or else between two characters. One can be endless, so it only looks back a little. */
        private fun cut(text: String, start: Int, limit: Int): Int {
            var place = if (text[limit].isLowSurrogate()) limit - 1 else limit
            val end = place
            var whole = -1
            repeat(200) {
                if (place <= start) return@repeat
                val before = text.codePointBefore(place)
                if (before == SPACE) return place
                if (whole < 0 && !joins(text.codePointAt(place)) && before != 0x200D) whole = place
                place -= Character.charCount(before)
            }
            return if (whole > start) whole else maxOf(end, start + 1)
        }

        private fun joins(point: Int) = point == 0x200D || point in 0x1F3FB..0x1F3FF || when (Character.getType(point).toByte()) {
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
            else -> false
        }
    }
}
