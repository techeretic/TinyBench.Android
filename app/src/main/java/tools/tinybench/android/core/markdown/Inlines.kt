package tools.tinybench.android.core.markdown

import java.net.URLDecoder
import tools.tinybench.android.core.markdown.Markdown.Inline

/**
 * Reads one paragraph, heading or table cell. It goes through the text once and notes where something could start or end. Then [Tree]
 * puts the parts into each other.
 */
internal class Inlines private constructor(val bytes: ByteArray, private val names: Names, private val goOn: () -> Unit) {
    enum class Style { EMPHASIS, STRONG, STRIKETHROUGH }

    sealed interface Piece {
        class Text(val start: Int, val end: Int) : Piece
        class Words(val words: String) : Piece
        class Code(val code: String) : Piece
        data object Newline : Piece
        data object LineBreak : Piece
        /** A row of *, _ or ~, by its number in `marks`. */
        class Row(val index: Int) : Piece
        class Bare(val address: String, val start: Int, val end: Int) : Piece
        class Link(val target: Scan.Target) : Piece
        class Picture(val target: Scan.Target) : Piece
        data object End : Piece
    }

    /** A row of *, _ or ~, which can start and end styles. [left] are those still without a partner. They are text in the end. */
    class Marks(val sign: Int, val count: Int, val canOpen: Boolean, val canClose: Boolean, var before: Int) {
        var left = count
        var after = -1
        val opens = ArrayList<Style>(1)
        val closes = ArrayList<Style>(1)
    }

    /** [marks] is the last row of marks before it. [hasInner]: another one follows, so its text can't be a name. */
    private class Bracket(val piece: Int, val start: Int, val isPicture: Boolean, val marks: Int) { var hasInner = false }

    val pieces = ArrayList<Piece>()
    val marks = ArrayList<Marks>()
    private var last = -1
    private val brackets = ArrayList<Bracket>()
    /** Brackets before this piece can't become links, as links can't be in each other. */
    private var barrier = 0
    /** Where the rows of ` are, by how many there are in each. The last ones first. */
    private var ticks: HashMap<Int, ArrayList<Int>>? = null
    private var noComments = false
    private var place = 0

    private fun read() {
        val links = BareLinks(bytes)
        val bare = links.starts
        var next = 0
        var steps = 0
        while (place < bytes.size) {
            if (++steps and 1023 == 0) goOn()
            while (next < bare.size && bare[next].at < place) next++
            if (next < bare.size && bare[next].at == place) {
                val found = links.find(bare[next].kind, place, brackets.isNotEmpty())
                if (found != null) {
                    pieces += Piece.Bare(found.first, place, found.second)
                    place = found.second
                    continue
                }
            }
            val limit = if (next < bare.size) maxOf(bare[next].at, place + 1) else bytes.size
            if (isSpecial(bytes.at(place))) special() else {
                val start = place
                while (place < limit && !isSpecial(bytes.at(place))) place++
                pieces += Piece.Text(start, place)
            }
        }
        pair(-1)
    }

    private fun isSpecial(byte: Int) = byte.isIn("\n\\`*_~[]!<&")

    private fun special() {
        when (bytes.at(place)) {
            NEWLINE -> newline()
            BACKSLASH -> {
                val next = if (place + 1 < bytes.size) bytes.at(place + 1) else 0
                if (next == NEWLINE) {
                    pieces += Piece.LineBreak
                    skipLineStart(place + 1)
                } else {
                    val isEscape = Scan.isSign(next)
                    pieces += if (isEscape) Piece.Text(place + 1, place + 2) else Piece.Text(place, place + 1)
                    place += if (isEscape) 2 else 1
                }
            }
            '`'.code -> code()
            '*'.code, '_'.code, '~'.code -> row()
            '['.code -> open(false)
            '!'.code -> if (bytes.has("![", place)) open(true) else plain(place + 1)
            ']'.code -> close()
            '<'.code -> angle()
            else -> {
                val sign = Scan.named(bytes, place) ?: return plain(place + 1)
                pieces += Piece.Words(sign.first)
                place = sign.second
            }
        }
    }

    private fun plain(end: Int) {
        pieces += Piece.Text(place, end)
        place = end
    }

    private fun newline() {
        // Spaces at the end of the line, of which two make a line break.
        var spaces = 0
        val text = pieces.lastOrNull() as? Piece.Text
        if (text != null && text.end == place) {
            var end = text.end
            while (end > text.start && (bytes.at(end - 1) == SPACE || bytes.at(end - 1) == TAB)) end--
            var back = text.end
            while (back > end && bytes.at(back - 1) == SPACE) { back--; spaces++ }
            pieces[pieces.size - 1] = Piece.Text(text.start, end)
        }
        pieces += if (spaces >= 2) Piece.LineBreak else Piece.Newline
        skipLineStart(place)
    }

    private fun skipLineStart(newline: Int) {
        place = newline + 1
        while (place < bytes.size && (bytes.at(place) == SPACE || bytes.at(place) == TAB)) place++
    }

    private fun code() {
        var end = place
        while (bytes.is_(end, '`')) end++
        val count = end - place
        val rows = (ticks ?: ticks(place).also { ticks = it })[count]
        // The nearest row that is as long. Those before it are done with.
        while (rows != null && rows.isNotEmpty() && rows.last() < end) rows.removeAt(rows.size - 1)
        val close = rows?.lastOrNull() ?: return plain(end)
        var words = bytes.words(end, close).replace('\n', ' ')
        if (words.length > 1 && words.first() == ' ' && words.last() == ' ' && words.any { it != ' ' }) words = words.substring(1, words.length - 1)
        pieces += Piece.Code(words)
        place = close + count
    }

    private fun ticks(start: Int): HashMap<Int, ArrayList<Int>> {
        val rows = HashMap<Int, ArrayList<Int>>()
        var index = bytes.size
        while (index > start) {
            if (!bytes.is_(--index, '`')) continue
            val end = index + 1
            while (index > start && bytes.is_(index - 1, '`')) index--
            rows.getOrPut(end - index) { ArrayList() } += index
        }
        return rows
    }

    /** An address in <>, or HTML, which is text. */
    private fun angle() {
        var end = place + 1
        while (end < bytes.size && !bytes.at(end).isSpace && !bytes.at(end).isIn("<>")) end++
        if (bytes.is_(end, '>') && end > place + 1) {
            var scheme = place + 1
            while (scheme < end && (bytes.at(scheme).isLetterOrDigit || bytes.at(scheme).isIn("+.-"))) scheme++
            val isWeb = scheme - place - 1 in 2..32 && bytes.at(place + 1).isLetter && bytes.is_(scheme, ':')
            val words = bytes.words(place + 1, end)
            if (isWeb || isMail(words)) {
                pieces += Piece.Bare((if (isWeb) "" else "mailto:") + words, place + 1, end)
                place = end + 1
                return
            }
        }
        if (bytes.has("<!--", place)) return plain(commentEnd() ?: (place + 1))
        plain(Scan.tag(bytes, place) ?: (place + 1))
    }

    private fun isMail(words: String): Boolean {
        val parts = words.split('@')
        if (parts.size != 2 || parts[0].isEmpty()) return false
        val names = parts[1].split('.')
        return parts[0].all { it.code.isLetterOrDigit || it in ".!#$%&'*+/=?^_`{|}~-" } && names.size > 1 && names.all { name ->
            name.length in 1..63 && name.first() != '-' && name.last() != '-' && name.all { it.code.isLetterOrDigit || it == '-' }
        }
    }

    private fun commentEnd(): Int? {
        if (noComments) return null
        for (index in place + 2 until bytes.size) if (bytes.has("-->", index)) return index + 3
        noComments = true
        return null
    }

    private fun open(isPicture: Boolean) {
        brackets.lastOrNull()?.hasInner = true
        val end = place + if (isPicture) 2 else 1
        brackets += Bracket(pieces.size, end, isPicture, last)
        plain(end)
    }

    private fun close() {
        val start = place
        plain(place + 1)
        val bracket = brackets.let { if (it.isEmpty()) null else it.removeAt(it.size - 1) } ?: return
        if (!bracket.isPicture && bracket.piece < barrier) return
        var found = if (bytes.is_(place, '(')) Scan.target(bytes, place) else null
        if (found == null && names.targets.isNotEmpty()) {
            val label = Scan.label(bytes, place)
            val key = if (label != null && label.stop > label.start) Scan.key(bytes, label.start, label.stop) else if (bracket.hasInner) null else Scan.key(bytes, bracket.start, start)
            val target = key?.let { names.targets[it] }
            if (target != null && target.length <= names.room) {
                names.room -= target.length
                found = target to (label?.end ?: place)
            }
        }
        if (found == null) return
        pair(bracket.marks)
        pieces[bracket.piece] = if (bracket.isPicture) Piece.Picture(found.first) else Piece.Link(found.first)
        pieces[pieces.size - 1] = Piece.End
        if (!bracket.isPicture) barrier = bracket.piece
        place = found.second
    }

    // The rows of *, _ and ~, and which of them belong together.

    private fun row() {
        val sign = bytes.at(place)
        var end = place
        while (end < bytes.size && bytes.at(end) == sign) end++
        val count = end - place
        if (sign == '~'.code && count >= 3) return plain(end)
        val before = sideBefore(place)
        val after = side(end)
        val opens = after != Side.SPACE && (after == Side.LETTER || before != Side.LETTER)
        val closes = before != Side.SPACE && (before == Side.LETTER || after != Side.LETTER)
        val isWord = sign == '_'.code
        pieces += Piece.Row(marks.size)
        marks += Marks(sign, count, opens && (!isWord || !closes || before == Side.SIGN), closes && (!isWord || !opens || after == Side.SIGN), last)
        if (last >= 0) marks[last].after = marks.size - 1
        last = marks.size - 1
        place = end
    }

    private enum class Side { SPACE, SIGN, LETTER }

    private fun sideBefore(end: Int): Side {
        var start = end - 1
        if (start < 0) return Side.SPACE
        while (start > 0 && bytes.at(start) and 0xC0 == 0x80) start--
        return side(start)
    }

    private fun side(start: Int): Side {
        if (start >= bytes.size) return Side.SPACE
        val byte = bytes.at(start)
        if (byte < 0x80) return if (byte.isSpace) Side.SPACE else if (Scan.isSign(byte)) Side.SIGN else Side.LETTER
        val point = bytes.words(start, minOf(start + 4, bytes.size)).codePointAt(0)
        return when (Character.getType(point).toByte()) {
            Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> Side.SPACE
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION, Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION,
            Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL, Character.MODIFIER_SYMBOL,
            Character.OTHER_SYMBOL -> Side.SIGN
            else -> Side.LETTER
        }
    }

    /**
     * Finds the partners of the rows after [bottom], as CommonMark describes it. `floor` remembers how far back there was none for each
     * kind of row, or this would take quadratic time.
     */
    private fun pair(bottom: Int) {
        val floor = IntArray(14) { bottom }
        var closer = last
        while (closer > bottom && marks[closer].before > bottom) closer = marks[closer].before
        if (closer <= bottom) closer = -1
        while (closer >= 0) {
            val end = marks[closer]
            if (!end.canClose) { closer = end.after; continue }
            val kind = kind(end)
            var opener = end.before
            while (opener > floor[kind] && !fits(marks[opener], end)) opener = marks[opener].before
            if (opener <= floor[kind]) {
                floor[kind] = maxOf(bottom, end.before)
                val next = end.after
                if (!end.canOpen) remove(closer)
                closer = next
                continue
            }
            // Those in between have no partner.
            val start = marks[opener]
            start.after = closer
            end.before = opener
            val isTilde = end.sign == '~'.code
            val used = if (isTilde) end.left else if (start.left > 1 && end.left > 1) 2 else 1
            val style = if (isTilde) Style.STRIKETHROUGH else if (used == 2) Style.STRONG else Style.EMPHASIS
            start.opens += style
            end.closes += style
            start.left -= used
            end.left -= used
            if (start.left == 0) remove(opener)
            if (end.left == 0) {
                val next = end.after
                remove(closer)
                closer = next
            }
        }
        last = bottom
        if (bottom >= 0) marks[bottom].after = -1
    }

    private fun kind(marks: Marks) = when (marks.sign) {
        '~'.code -> 11 + marks.count
        '*'.code -> marks.count % 3 + if (marks.canOpen) 3 else 0
        else -> 6 + marks.count % 3 + if (marks.canOpen) 3 else 0
    }

    private fun fits(first: Marks, second: Marks): Boolean {
        if (!first.canOpen || first.sign != second.sign) return false
        if (first.sign == '~'.code) return first.left == second.left
        return !(first.canClose || second.canOpen) || second.count % 3 == 0 || (first.count + second.count) % 3 != 0
    }

    private fun remove(index: Int) {
        val (before, after) = marks[index].before to marks[index].after
        if (before >= 0) marks[before].after = after
        if (after >= 0) marks[after].before = before
        if (last == index) last = before
    }

    companion object {
        fun parse(bytes: ByteArray, names: Names, goOn: () -> Unit): List<Inline> {
            var end = bytes.size
            while (end > 0 && bytes.at(end - 1).isSpace) end--
            var start = 0
            while (start < end && bytes.at(start).isSpace) start++
            if (start >= end) return emptyList()
            val source = Inlines(if (start == 0 && end == bytes.size) bytes else bytes.copyOfRange(start, end), names, goOn)
            source.read()
            return Tree(source).inlines
        }
    }
}

/** Puts the parts of a paragraph into each other. Every end belongs to the last start, so one pass is enough. */
private class Tree(private val source: Inlines) {
    private sealed interface Holder {
        data object Root : Holder
        class Styled(val style: Inlines.Style) : Holder
        class Link(val target: Scan.Target) : Holder
        class Picture(val target: Scan.Target) : Holder
    }

    private val open = ArrayList<Pair<Holder, MutableList<Inline>>>().apply { add(Holder.Root to mutableListOf()) }
    private val text = Bytes()
    /** Starts that are too deep to have a place. */
    private var tooDeep = 0
    private var links = 0
    val inlines: List<Inline>

    init {
        for (piece in source.pieces) add(piece)
        flush()
        // Every end has its start, so only the root is left.
        inlines = open[0].second
    }

    private fun add(piece: Inlines.Piece) {
        when (piece) {
            is Inlines.Piece.Text -> text.add(source.bytes, piece.start, piece.end)
            is Inlines.Piece.Words -> text.add(piece.words)
            Inlines.Piece.Newline -> text.add(NEWLINE)
            Inlines.Piece.LineBreak -> put(Inline.LineBreak)
            is Inlines.Piece.Code -> put(Inline.Code(piece.code))
            is Inlines.Piece.Row -> {
                val marks = source.marks[piece.index]
                repeat(marks.closes.size) { end() }
                repeat(marks.left) { text.add(marks.sign) }
                for (style in marks.opens.asReversed()) start(Holder.Styled(style))
            }
            is Inlines.Piece.Bare -> {
                val address = if (links == 0) Markdown.safe(piece.address) else null
                if (address == null) text.add(source.bytes, piece.start, piece.end)
                else put(Inline.Link(address, null, listOf(Inline.Text(source.bytes.words(piece.start, piece.end)))))
            }
            is Inlines.Piece.Link -> start(Holder.Link(piece.target))
            is Inlines.Piece.Picture -> start(Holder.Picture(piece.target))
            Inlines.Piece.End -> end()
        }
    }

    private fun put(part: Inline) {
        flush()
        open.last().second += part
    }

    private fun flush() {
        if (text.size == 0) return
        open.last().second += Inline.Text(text.toString())
        text.clear()
    }

    private fun start(holder: Holder) {
        flush()
        if (tooDeep > 0 || open.size > Markdown.MOST_STYLES) { tooDeep++; return }
        if (holder is Holder.Link) links++
        open += holder to mutableListOf()
    }

    private fun end() {
        flush()
        if (tooDeep > 0) { tooDeep--; return }
        if (open.size <= 1) return
        val (holder, parts) = open.removeAt(open.size - 1)
        when (holder) {
            Holder.Root -> open.last().second += parts
            is Holder.Styled -> put(when (holder.style) {
                Inlines.Style.STRONG -> Inline.Strong(parts)
                Inlines.Style.EMPHASIS -> Inline.Emphasis(parts)
                Inlines.Style.STRIKETHROUGH -> Inline.Strikethrough(parts)
            })
            is Holder.Link -> {
                links--
                val address = if (links == 0) Markdown.safe(holder.target.address) else null
                if (address != null) put(Inline.Link(address, holder.target.title?.ifEmpty { null }, parts)) else open.last().second += parts
            }
            is Holder.Picture -> put(Inline.Picture(description(parts, holder.target)))
        }
    }

    /** Something that says what it is, also if nobody wrote a description. */
    private fun description(parts: List<Inline>, target: Scan.Target): String {
        val file = if (target.address.startsWith("data:")) "" else target.address.takeWhile { it != '?' && it != '#' }.split('/').lastOrNull { it.isNotEmpty() }.orEmpty()
        val decoded = runCatching { URLDecoder.decode(file.replace("+", "%2B"), "UTF-8") }.getOrDefault(file)
        return listOf(Markdown.plain(parts).replace('\n', ' '), target.title.orEmpty(), decoded).firstOrNull { it.isNotBlank() }.orEmpty()
    }
}

/** Bare addresses: `https://…`, `www.…` and mail addresses that nobody put in brackets. */
private class BareLinks(private val bytes: ByteArray) {
    enum class Kind { WEB, WWW, MAIL }
    class Start(val at: Int, val kind: Kind)

    /** Where one could start. If it really is one is only checked when the parser gets there. */
    val starts = ArrayList<Start>()
    private var nextStop = -1
    private var noPartnerBefore = -1

    init {
        var lastAt = 0
        for (index in bytes.indices) {
            when (bytes.at(index)) {
                ':'.code -> if (bytes.has("://", index)) {
                    for (scheme in listOf("https", "http")) if (bytes.has(scheme, index - scheme.length, anyCase = true)) { starts += Start(index - scheme.length, Kind.WEB); break }
                }
                'w'.code -> if (bytes.has("www.", index) && (index == 0 || bytes.at(index - 1).isSpace || bytes.at(index - 1).isIn("*_~("))) starts += Start(index, Kind.WWW)
                '@'.code -> {
                    var start = index
                    while (start > lastAt && isMailName(bytes.at(start - 1))) start--
                    lastAt = index + 1
                    // Those are more likely to be emphasis.
                    while (start < index && bytes.is_(start, '_')) start++
                    if (start >= index) continue
                    if (start >= 7 && bytes.has("mailto:", start - 7)) start -= 7
                    starts += Start(start, Kind.MAIL)
                }
            }
        }
        starts.sortBy { it.at }
    }

    private fun isMailName(byte: Int) = byte.isLetterOrDigit || byte.isIn("._+-")

    /** The address and where it ends. [inBrackets]: a bracket that was opened before it ends it. */
    fun find(kind: Kind, start: Int, inBrackets: Boolean): Pair<String, Int>? {
        val end = (if (kind == Kind.MAIL) mailEnd(start) else webEnd(start, kind, inBrackets)) ?: return null
        val words = bytes.words(start, end)
        return (if (kind == Kind.WWW) "http://" else if (kind == Kind.MAIL && !words.startsWith("mailto:")) "mailto:" else "") + words to end
    }

    private fun mailEnd(start: Int): Int? {
        var index = start
        while (index < bytes.size && !bytes.is_(index, '@')) index++
        if (index >= bytes.size) return null
        val first = ++index
        var end: Int? = null
        var dots = 0
        while (index < bytes.size && (bytes.at(index).isLetterOrDigit || bytes.at(index).isIn("-_."))) {
            if (bytes.is_(index, '.')) {
                if (index == first || index + 1 == bytes.size || !isMailName(bytes.at(index + 1))) break
                dots++
            } else if (dots > 0 && bytes.at(index).isLetterOrDigit) end = index + 1
            index++
        }
        return end?.takeIf { it == bytes.size || !bytes.at(it).isIn("-_") }
    }

    private fun webEnd(start: Int, kind: Kind, inBrackets: Boolean): Int? {
        var index = start + if (kind == Kind.WWW) 4 else if (bytes.has("https", start, anyCase = true)) 8 else 7
        if (index >= bytes.size || !(bytes.at(index).isLetterOrDigit || bytes.is_(index, '-') || bytes.at(index) >= 0x80)) return null
        val first = index
        // A round bracket is only part of it with its partner. `whole` is the end of the last pair.
        var brackets = 0
        var whole = first
        var opened = -1
        while (index < bytes.size && !bytes.at(index).isSpace && !bytes.is_(index, '<')) {
            when (bytes.at(index)) {
                '['.code -> brackets++
                ']'.code -> brackets--
                '('.code -> if (opened < 0) {
                    if (!hasPartner(index, inBrackets)) return withoutEnd(first, whole, index)
                    opened = index
                }
                ')'.code -> if (opened >= 0) { opened = -1; whole = index + 1 }
            }
            if (inBrackets && brackets < 0) {
                if (opened >= 0) { noPartnerBefore = index; index = opened }
                break
            }
            index++
        }
        return withoutEnd(first, whole, index)
    }

    /** Whether the round bracket is closed before the next space. Remembers where it looked, so that thousands of them are quick. */
    private fun hasPartner(start: Int, inBrackets: Boolean): Boolean {
        if (nextStop < start) {
            nextStop = start
            while (nextStop < bytes.size && !bytes.at(nextStop).isSpace && !bytes.at(nextStop).isIn("<)")) nextStop++
        }
        if (!bytes.is_(nextStop, ')')) return false
        return !inBrackets || start > noPartnerBefore || nextStop < noPartnerBefore
    }

    private fun withoutEnd(first: Int, whole: Int, end: Int): Int? {
        var index = end
        // The dot at the end of a sentence isn't part of it, nor is a bracket around it.
        while (index > whole && bytes.at(index - 1).isIn("?!.,:;*_~'\")")) {
            if (bytes.is_(index - 1, ';')) {
                var name = index - 1
                while (name > whole && bytes.at(name - 1).isLetterOrDigit) name--
                if (name < index - 1 && name > whole && bytes.is_(name - 1, '&')) index = name
            }
            index--
        }
        return index.takeIf { it > first }
    }
}
