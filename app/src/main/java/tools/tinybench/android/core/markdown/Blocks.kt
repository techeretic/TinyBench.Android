package tools.tinybench.android.core.markdown

import tools.tinybench.android.core.markdown.Markdown.Block
import tools.tinybench.android.core.markdown.Markdown.Inline

/**
 * Goes through the lines of a text once and finds out what each belongs to: which quotes and lists it is in, and which block. The words
 * in the blocks are read last, as a name for an address can come after its use. As CommonMark describes it, with GitHub's tables.
 */
internal class Blocks(private val bytes: ByteArray, private val goOn: () -> Unit) {
    private sealed interface Kind {
        data object Document : Kind
        data object Quote : Kind
        class Items(val style: ListStyle) : Kind
        /** How far its content is from the edge. */
        class Item(val indent: Int) : Kind
        data object Paragraph : Kind
        class Heading(val level: Int) : Kind
        data object Rule : Kind
        data object Indented : Kind
        class Fenced(val sign: Int, val count: Int, val indent: Int, val language: String?) : Kind
        /** HTML that ends with this, or with an empty line if it is null. */
        class Html(val end: String?) : Kind
        class Table(val sides: List<Markdown.Side?>) : Kind

        /** Can have other blocks in it. */
        val isContainer get() = this is Document || this is Quote || this is Items || this is Item
        /** Takes lines as they are. */
        val isVerbatim get() = this is Indented || this is Fenced || this is Html
    }

    private class Node(var kind: Kind, val line: Int = 0) {
        val children = mutableListOf<Node>()
        var content: Bytes? = null
        var rows = mutableListOf<List<ByteArray>>()
        /** An empty line came after it. */
        var endsBlank = false
        val size get() = content?.size ?: 0
        fun words() = content ?: Bytes().also { content = it }
    }

    private val document = Node(Kind.Document)
    /** The blocks that can still go on, from the document to the innermost. */
    private val open = mutableListOf(document)
    /** How many of those this line belongs to. */
    private var matched = 1
    private var line = Line(bytes, 0, 0)
    private var number = 0
    private val names = Names(1_000_000 + bytes.size)

    private val container get() = open[matched - 1]
    private val kind get() = container.kind
    private val tip get() = open.last().kind

    fun parse(): List<Block> {
        var start = 0
        while (start < bytes.size) {
            var end = start
            while (end < bytes.size && bytes.at(end) != NEWLINE) end++
            if (++number and 255 == 0) goOn()
            line = Line(bytes, start, end)
            line.look()
            read()
            start = end + 1
        }
        finish(0)
        return blocks(document.children)
    }

    private fun read() {
        matched = 1
        while (matched < open.size) {
            when (goesOn(open[matched])) {
                true -> matched++
                false -> break
                null -> { finish(matched); return }
            }
        }
        endNames()
        val before = matched
        val wasOpen = open.size
        openBlocks()
        // A line that forgot its > still belongs to the paragraph above it.
        if (matched == before && open.size == wasOpen && matched < open.size && !line.isBlank && tip is Kind.Paragraph) {
            append(open.last(), trimmed = true)
            return
        }
        finish(matched)
        write()
    }

    /** A paragraph that is only names for addresses is none, so whatever comes next doesn't interrupt it. Unless it is the title. */
    private fun endNames() {
        val node = container
        if (kind !is Kind.Paragraph || node.size == 0 || node.size >= 2000 || !node.words().all.is_(0, '[') || line.first.isIn("\"'(") || hasWords(node)) return
        finish(matched - 1)
        container.children.removeAt(container.children.size - 1)
    }

    /** Null if it ends with this line. */
    private fun goesOn(node: Node): Boolean? {
        when (val kind = node.kind) {
            is Kind.Document, is Kind.Items -> return true
            is Kind.Quote -> { if (line.indent >= 4 || line.first != '>'.code) return false; skipQuote() }
            is Kind.Item -> {
                if (line.indent >= kind.indent && !line.isBlank) line.advance(kind.indent, true) else {
                    if (!line.isBlank || node.children.isEmpty()) return false
                    line.toFirst()
                }
                line.look()
            }
            is Kind.Paragraph, is Kind.Table -> return !line.isBlank
            is Kind.Heading, is Kind.Rule -> return false
            is Kind.Indented -> {
                if (line.indent < 4 && !line.isBlank) return false
                if (line.indent >= 4) line.advance(4, true) else line.toFirst()
                line.look()
            }
            is Kind.Fenced -> {
                if (line.indent < 4 && line.first == kind.sign) {
                    val end = line.run()
                    if (end - line.next >= kind.count && line.isRestBlank(end)) return null
                }
                repeat(kind.indent) { if (line.isAtSpace) line.advance(1, true) }
                line.look()
            }
            is Kind.Html -> return !(kind.end == null && line.isBlank)
        }
        return true
    }

    private fun skipQuote() {
        line.toFirst()
        line.advance(1, false)
        if (line.isAtSpace) line.advance(1, true)
        line.look()
    }

    private fun openBlocks() {
        var isLazy = tip is Kind.Paragraph
        while (!kind.isVerbatim && !line.isBlank) {
            if (line.indent >= 4) {
                if (isLazy) return
                line.advance(4, true)
                add(Kind.Indented)
                return
            }
            if (!openContainer()) return openLeaf(isLazy)
            isLazy = false
        }
    }

    private fun openContainer(): Boolean {
        if (matched >= Markdown.MOST_CONTAINERS) return false
        if (line.first == '>'.code) {
            add(Kind.Quote)
            skipQuote()
            return true
        }
        if (isTableStart || line.isRule) return false
        val (style, length) = line.marker(kind is Kind.Paragraph || kind is Kind.Table) ?: return false
        val edge = line.indent
        line.toFirst()
        line.advance(length, false)
        val start = line.copy()
        while (line.column - start.column <= 5 && line.isAtSpace) line.advance(1, true)
        val room = line.column - start.column
        var indent = edge + length + room
        if (room >= 5 || room < 1 || line.isRestBlank(line.place)) {
            indent = edge + length + 1
            line = start
            if (room > 0) line.advance(1, true)
        }
        line.look()
        if ((kind as? Kind.Items)?.style?.isSame(style) != true) add(Kind.Items(style))
        add(Kind.Item(indent))
        return true
    }

    private fun openLeaf(isLazy: Boolean) {
        val first = line.first
        if (first == '#'.code) line.heading()?.let { level ->
            line.advance(line.next + level - line.place, false)
            line.look()
            val text = line.headingText()
            add(Kind.Heading(level)).words().add(text, 0, text.size)
            line.place = line.end
            return
        }
        if (first == '`'.code || first == '~'.code) line.fence()?.let { (count, language) ->
            add(Kind.Fenced(first, count, line.indent, language))
            line.place = line.end
            return
        }
        if (first == '<'.code) line.html(isLazy || kind is Kind.Paragraph || kind is Kind.Table)?.let { add(Kind.Html(it.end)); return }
        val level = if (kind is Kind.Paragraph) line.underline() else null
        if (level != null && hasWords(container)) {
            container.kind = Kind.Heading(level)
            line.place = line.end
        } else if (isTableStart) {
            startTable()
            line.place = line.end
        } else if (line.isRule) {
            add(Kind.Rule)
            line.place = line.end
        }
    }

    /** The line under the names of a table's columns, as `| --- | :-: |`. */
    private val isTableStart: Boolean get() {
        if (kind !is Kind.Paragraph) return false
        val sides = line.sides() ?: return false
        return lastLine(container).let { (start, end) -> Line.cells(container.words().all, start, end) }.size == sides.size
    }

    private fun lastLine(node: Node): Pair<Int, Int> {
        val content = node.words()
        val end = maxOf(0, content.size - 1)
        var start = end
        while (start > 0 && content.all.at(start - 1) != NEWLINE) start--
        return start to end
    }

    private fun startTable() {
        val sides = line.sides() ?: return
        val paragraph = container
        val (start, end) = lastLine(paragraph)
        val header = Line.cells(paragraph.words().all, start, end)
        paragraph.words().cut(start)
        add(Kind.Table(sides)).rows += header
    }

    /** False if a paragraph is only names for addresses, which are taken out. */
    private fun hasWords(node: Node): Boolean {
        takeNames(node)
        return node.size > 0
    }

    private fun add(kind: Kind): Node {
        finish(matched)
        while (!container.kind.isContainer || (container.kind is Kind.Items && kind !is Kind.Item)) finish(matched - 1)
        val node = Node(kind, number)
        container.children += node
        open += node
        matched = open.size
        return node
    }

    private fun write() {
        val node = container
        if (line.isBlank) node.children.lastOrNull()?.endsBlank = true
        val isEmptyItem = kind is Kind.Item && node.children.isEmpty() && node.line == number
        node.endsBlank = line.isBlank && !isEmptyItem && !(kind is Kind.Quote || kind is Kind.Heading || kind is Kind.Rule || kind is Kind.Fenced)
        for (index in 0 until open.size - 1) open[index].endsBlank = false
        when (val kind = kind) {
            is Kind.Indented, is Kind.Fenced -> if (node.line != number || line.place < line.end) append(node)
            is Kind.Html -> { append(node); if (kind.end != null && line.has(kind.end)) finish(matched - 1) }
            is Kind.Table -> if (node.line != number) node.rows += Line.cells(bytes, line.next, line.end)
            is Kind.Heading, is Kind.Rule -> Unit
            is Kind.Paragraph -> if (line.place < line.end) append(node, trimmed = true)
            else -> if (!line.isBlank && line.place < line.end) append(add(Kind.Paragraph), trimmed = true)
        }
    }

    private fun append(node: Node, trimmed: Boolean = false) {
        if (trimmed) line.toFirst()
        val content = node.words()
        repeat(line.partOfTab) { content.add(SPACE) }
        content.add(bytes, line.place, line.end)
        content.add(NEWLINE)
    }

    /** Closes the innermost blocks until this many are open. */
    private fun finish(count: Int) {
        while (open.size > count) {
            val node = open.removeAt(open.size - 1)
            if (node.kind is Kind.Paragraph) takeNames(node)
        }
        matched = minOf(matched, open.size)
    }

    private fun takeNames(node: Node) {
        val content = node.content ?: return
        if (content.size == 0 || !content.all.is_(0, '[')) return
        val all = content.toArray()
        var start = 0
        while (all.is_(start, '[')) {
            val found = Scan.definition(all, start) ?: break
            names.targets.putIfAbsent(found.key, found.target)
            start = found.end
        }
        if (start > 0) content.drop(start)
    }

    // From the lines each block has to the tree. Quotes and lists have a limited depth, so calling itself is safe here.

    private fun blocks(nodes: List<Node>): List<Block> {
        val blocks = ArrayList<Block>(nodes.size)
        for ((index, node) in nodes.withIndex()) {
            if (index and 63 == 0) goOn()
            block(node)?.let(blocks::add)
        }
        return blocks
    }

    private fun words(node: Node) = Inlines.parse(node.content?.toArray() ?: ByteArray(0), names, goOn)

    private fun block(node: Node): Block? = when (val kind = node.kind) {
        is Kind.Document, is Kind.Item -> null
        is Kind.Quote -> Block.Quote(blocks(node.children))
        is Kind.Items -> list(node, kind.style)
        is Kind.Paragraph -> words(node).takeIf { it.isNotEmpty() }?.let(Block::Paragraph)
        is Kind.Heading -> Block.Heading(kind.level, words(node))
        is Kind.Rule -> Block.Rule
        is Kind.Indented -> {
            // Without the empty lines at the end.
            val all = node.words().toArray()
            val last = all.indices.lastOrNull { !all.at(it).isSpace } ?: 0
            Block.Code(all.words(0, (last until all.size).firstOrNull { all.at(it) == NEWLINE } ?: all.size) + "\n", null)
        }
        is Kind.Fenced -> Block.Code(node.content?.toString().orEmpty(), kind.language)
        is Kind.Html -> Block.Paragraph(buildList {
            // HTML someone typed, line for line.
            for (line in node.words().toString().split('\n')) {
                val text = line.trim(' ', '\t')
                if (text.isEmpty()) continue
                if (isNotEmpty()) add(Inline.LineBreak)
                add(Inline.Text(text))
            }
        })
        is Kind.Table -> table(node, kind.sides)
    }.also { node.content = null }

    private fun list(node: Node, style: ListStyle): Block {
        var isTight = true
        val items = node.children.mapIndexed { place, item ->
            val isLast = place == node.children.size - 1
            if (!isLast && endsBlank(item)) isTight = false
            for ((part, child) in item.children.withIndex()) if (!(isLast && part == item.children.size - 1) && endsBlank(child)) isTight = false
            val isDone = item.children.firstOrNull()?.takeIf { it.kind is Kind.Paragraph }?.let(::takeTask)
            Markdown.Item(isDone, blocks(item.children))
        }
        return Block.Items(style.start, isTight, items)
    }

    private fun endsBlank(node: Node): Boolean {
        var last = node
        while ((last.kind is Kind.Items || last.kind is Kind.Item) && last.children.isNotEmpty()) last = last.children.last()
        return last.endsBlank
    }

    /** `[ ]` or `[x]` at the start of an item, with something after it. */
    private fun takeTask(node: Node): Boolean? {
        val all = node.words().all
        val size = node.size
        if (size <= 4 || !all.is_(0, '[') || !all.is_(2, ']') || !(all.at(3) == SPACE || all.at(3) == TAB) || !all.at(1).isIn(" xX")) return null
        val start = (3 until size).firstOrNull { all.at(it) != SPACE && all.at(it) != TAB } ?: return null
        if (all.at(start) == NEWLINE) return null
        val isDone = all.at(1) != SPACE
        node.words().drop(start)
        return isDone
    }

    private fun table(node: Node, sides: List<Markdown.Side?>): Block {
        val rows = node.rows.mapIndexed { number, row ->
            if (number and 63 == 0) goOn()
            val cells = row.take(sides.size).mapTo(ArrayList()) { Inlines.parse(cell(it), names, goOn) }
            // Many columns and many short rows would otherwise be far more than someone typed.
            while (cells.size < sides.size && names.room > 0) { cells += emptyList<Inline>(); names.room-- }
            cells as List<List<Inline>>
        }
        return Block.Table(sides, rows.firstOrNull().orEmpty(), rows.drop(1))
    }

    private fun cell(bytes: ByteArray): ByteArray {
        if (bytes.none { it.toInt() == BACKSLASH }) return bytes
        val cell = Bytes(bytes.size)
        for (index in bytes.indices) {
            if (bytes.is_(index, '|') && cell.size > 0 && cell.all.at(cell.size - 1) == BACKSLASH) cell.cut(cell.size - 1)
            cell.add(bytes.at(index))
        }
        return cell.toArray()
    }
}

/**
 * The addresses that `[name]: address` gave a name, and how much more may be written because of them. Without a limit, a short text that
 * uses one long address again and again would become gigabytes.
 */
internal class Names(var room: Int) { val targets = HashMap<String, Scan.Target>() }
