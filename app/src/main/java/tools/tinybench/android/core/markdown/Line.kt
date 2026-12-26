package tools.tinybench.android.core.markdown

/** Where the parser is in one line. A tab goes on to the next column that divides by four, so a part of one can belong to a list and the rest to its text. */
internal class Line(private val bytes: ByteArray, var place: Int, val end: Int) {
    var column = 0
        private set
    private var isInTab = false
    /** The first sign that isn't a space, and how far it is from here. */
    var next = place
        private set
    var indent = 0
        private set
    val isBlank get() = next >= end
    /** Columns of a tab that are left. */
    val partOfTab get() = if (isInTab) 4 - column % 4 else 0

    fun copy() = Line(bytes, place, end).also { it.column = column; it.isInTab = isInTab; it.next = next; it.indent = indent }

    fun look() {
        var column = column
        next = place
        while (next < end) {
            val byte = bytes.at(next)
            column += if (byte == SPACE) 1 else if (byte == TAB) 4 - column % 4 else break
            next++
        }
        indent = column - this.column
    }

    fun toFirst() {
        if (next <= place) return
        place = next
        column += indent
        isInTab = false
        indent = 0
    }

    fun advance(count: Int, columns: Boolean) {
        var left = count
        while (left > 0 && place < end) {
            if (bytes.at(place) == TAB) {
                val room = 4 - column % 4
                isInTab = columns && room > left
                val step = if (columns) minOf(left, room) else room
                column += step
                if (!isInTab) place++
                left -= if (columns) step else 1
            } else {
                isInTab = false
                place++
                column++
                left--
            }
        }
    }

    val first get() = if (next < end) bytes.at(next) else 0
    val isAtSpace get() = place < end && (bytes.at(place) == SPACE || bytes.at(place) == TAB)

    fun isRestBlank(start: Int): Boolean {
        var index = start
        while (index < end && (bytes.at(index) == SPACE || bytes.at(index) == TAB)) index++
        return index >= end
    }

    /** Where a row of the same sign ends. */
    fun run(): Int {
        var index = next
        while (index < end && bytes[index] == bytes[next]) index++
        return index
    }

    fun heading(): Int? {
        val last = run()
        return if (last - next <= 6 && (last == end || bytes.at(last) == SPACE || bytes.at(last) == TAB)) last - next else null
    }

    /** Without the # that can be at the end too. */
    fun headingText(): ByteArray {
        var last = end
        fun skipSpaces() { while (last > next && (bytes.at(last - 1) == SPACE || bytes.at(last - 1) == TAB)) last-- }
        skipSpaces()
        val all = last
        while (last > next && bytes.is_(last - 1, '#')) last--
        if (last < all && last > next && bytes.at(last - 1) != SPACE && bytes.at(last - 1) != TAB) last = all
        skipSpaces()
        return bytes.copyOfRange(next, maxOf(next, last))
    }

    /** How many signs open a piece of code, and its language. */
    fun fence(): Pair<Int, String?>? {
        val last = run()
        if (last - next < 3) return null
        if (first == '`'.code && (last until end).any { bytes.is_(it, '`') }) return null
        return last - next to Scan.plain(bytes, last, end).split(' ', '\t').firstOrNull { it.isNotEmpty() }
    }

    /** = or - under a heading. */
    fun underline(): Int? = if (!first.isIn("=-") || !isRestBlank(run())) null else if (first == '='.code) 1 else 2

    val isRule: Boolean get() {
        val sign = first
        if (!sign.isIn("*-_")) return false
        var count = 0
        for (index in next until end) {
            val byte = bytes.at(index)
            if (byte == sign) count++ else if (byte != SPACE && byte != TAB) return false
        }
        return count >= 3
    }

    /** [interrupts]: right under a paragraph, only a list that starts with 1 and isn't empty counts. */
    fun marker(interrupts: Boolean): Pair<ListStyle, Int>? {
        var index = next
        var start: Int? = null
        while (index < end && index - next < 9 && bytes.at(index).isDigit) start = (start ?: 0) * 10 + bytes.at(index++) - 0x30
        if (index >= end || !bytes.at(index).isIn(if (start == null) "*+-" else ".)")) return null
        val last = index + 1
        if (last != end && bytes.at(last) != SPACE && bytes.at(last) != TAB) return null
        if (interrupts && ((start ?: 1) != 1 || isRestBlank(last))) return null
        return ListStyle(bytes.at(index), start) to last - next
    }

    /** What ends HTML. Null is an empty line. */
    class HtmlStart(val end: String?)

    /** Whether HTML starts here that has the lines to itself. */
    fun html(interrupts: Boolean): HtmlStart? {
        for ((start, last) in STARTS) if (bytes.has(start, next)) return if (next + start.length <= end) HtmlStart(last) else null
        if (next + 1 >= end) return null
        if (bytes.is_(next + 1, '!')) return if (next + 2 < end && bytes.at(next + 2).isLetter) HtmlStart(">") else null
        val isClosing = bytes.is_(next + 1, '/')
        val start = next + if (isClosing) 2 else 1
        var after = start
        while (after < end && after - start < 12 && bytes.at(after).isLetterOrDigit) after++
        val name = bytes.words(start, after).lowercase(java.util.Locale.ROOT)
        val isWhole = after >= end || bytes.at(after).isSpace || bytes.is_(after, '>')
        if (!isClosing && isWhole && name in VERBATIM) return HtmlStart("</$name>")
        if (name in TAGS && (isWhole || bytes.has("/>", after))) return HtmlStart(null)
        if (interrupts) return null
        val last = Scan.tag(bytes, next, end) ?: return null
        return if (isRestBlank(last)) HtmlStart(null) else null
    }

    fun has(words: String) = (place..end - words.length).any { bytes.has(words, it, anyCase = true) }

    /** The sides of the columns, if this is the line under their names. */
    fun sides(): List<Markdown.Side?>? {
        if (!first.isIn("|:-")) return null
        var hasDash = false
        var hasOther = false
        for (index in next until end) {
            val byte = bytes.at(index)
            if (!byte.isIn("|:- \t")) return null
            if (byte == '-'.code) hasDash = true
            if (byte == '|'.code || byte == ':'.code) hasOther = true
        }
        if (!hasDash || !hasOther) return null
        return cells(bytes, next, end).map { cell ->
            val isLeft = cell.is_(0, ':')
            val isRight = cell.is_(cell.size - 1, ':')
            val dashes = cell.drop(if (isLeft) 1 else 0).dropLast(if (isRight) 1 else 0)
            if (dashes.isEmpty() || dashes.any { it.toInt() != '-'.code }) return null
            if (isLeft) if (isRight) Markdown.Side.CENTER else Markdown.Side.LEFT else if (isRight) Markdown.Side.RIGHT else null
        }
    }

    companion object {
        private val STARTS = listOf("<!--" to "-->", "<?" to "?>", "<![CDATA[" to "]]>")
        private val VERBATIM = setOf("script", "pre", "style", "textarea")
        private val TAGS = ("address article aside base basefont blockquote body caption center col colgroup dd details dialog dir div dl dt fieldset figcaption figure " +
            "footer form frame frameset h1 h2 h3 h4 h5 h6 head header hr html iframe legend li link main menu menuitem meta nav noframes ol optgroup option p param " +
            "search section summary table tbody td tfoot th thead title tr track ul").split(" ").toSet()

        /** The parts between the |, without those at both ends. A | after a \ is part of a cell. */
        fun cells(line: ByteArray, from: Int, to: Int): List<ByteArray> {
            fun trimmed(start: Int, end: Int): ByteArray {
                var first = start
                var last = end
                while (last > first && line.at(last - 1).isSpace) last--
                while (first < last && line.at(first).isSpace) first++
                return line.copyOfRange(first, last)
            }
            val cells = mutableListOf<ByteArray>()
            var start = from
            var slashes = 0
            for (index in from until to) {
                if (line.is_(index, '|') && slashes % 2 == 0) { cells += trimmed(start, index); start = index + 1 }
                slashes = if (line.at(index) == BACKSLASH) slashes + 1 else 0
            }
            cells += trimmed(start, to)
            if (cells.first().isEmpty()) cells.removeAt(0)
            if (cells.lastOrNull()?.isEmpty() == true) cells.removeAt(cells.size - 1)
            return cells
        }
    }
}

/** -, + or *, or what comes after a number. */
internal data class ListStyle(val sign: Int, val start: Int?) {
    fun isSame(other: ListStyle) = sign == other.sign && (start == null) == (other.start == null)
}
