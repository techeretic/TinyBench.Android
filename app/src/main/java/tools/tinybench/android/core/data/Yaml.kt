package tools.tinybench.android.core.data

import java.math.BigDecimal
import java.math.BigInteger

/** Reads YAML 1.2 as JSON values, and writes them as YAML. */
object Yaml {
    /** Lines and columns start at 1. */
    class Problem(val kind: Kind, val line: Int, val column: Int, val found: String = "") : Exception("$kind at $line:$column $found") {
        enum class Kind { TAB, OPEN_QUOTE, OPEN_LIST, UNEXPECTED, NO_COLON, INDENT, NAME_IN_LINE, SAME_NAME, NO_ANCHOR, BAD_ESCAPE, BAD_HEAD, TOO_LARGE, TOO_DEEP }
    }

    /** Every document in the text. An empty text has one, which is null. */
    fun read(text: String, goOn: () -> Unit = {}): List<Json> = Reader(text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n'), goOn).documents()

    private const val DEEPEST = 200
    /** Short names for long lists can stand for each other, and so grow without end. */
    private const val MOST = 2_000_000
    private val WHOLE = Regex("[-+]?[0-9]+")
    private val OCTAL = Regex("0o[0-7]+")
    private val HEX = Regex("0x[0-9a-fA-F]+")
    private val DECIMAL = Regex("[-+]?(\\.[0-9]+|[0-9]+(\\.[0-9]*)?)([eE][-+]?[0-9]+)?")
    private val ENDLESS = Regex("[-+]?\\.(inf|Inf|INF)|\\.(nan|NaN|NAN)")

    /** What a word without quotes means. */
    private fun plain(text: String): Json = when {
        text.isEmpty() || text == "~" || text == "null" || text == "Null" || text == "NULL" -> Json.Null
        text == "true" || text == "True" || text == "TRUE" -> Json.Bool(true)
        text == "false" || text == "False" || text == "FALSE" -> Json.Bool(false)
        text[0] !in "+-.0123456789" || text.length > 400 -> Json.Text(text)
        WHOLE.matches(text) -> Json.Number("${BigInteger(text.removePrefix("+"))}")
        OCTAL.matches(text) -> Json.Number("${BigInteger(text.drop(2), 8)}")
        HEX.matches(text) -> Json.Number("${BigInteger(text.drop(2), 16)}")
        DECIMAL.matches(text) -> text.toDouble().let { if (it.isInfinite()) Json.Null else Json.Number(Json.written(it)) }
        // JSON has no such numbers.
        ENDLESS.matches(text) -> Json.Null
        else -> Json.Text(text)
    }

    private class Reader(private val text: String, private val goOn: () -> Unit) {
        private var place = 0
        private var depth = 0
        private var count = 0
        private val anchors = HashMap<String, Pair<Json, Int>>()
        private val sign get() = text.getOrNull(place)
        private val column get() = if (place == 0) 0 else place - 1 - text.lastIndexOf('\n', place - 1)

        private fun fail(kind: Problem.Kind, at: Int = place): Nothing {
            val before = text.substring(0, minOf(at, text.length))
            val found = if (at < text.length) String(Character.toChars(text.codePointAt(at))) else ""
            throw Problem(kind, before.count { it == '\n' } + 1, before.length - before.lastIndexOf('\n'), found)
        }

        private fun isGap(at: Int) = at >= text.length || text[at] == ' ' || text[at] == '\t' || text[at] == '\n'
        private fun isMark(at: Int = place) = (text.startsWith("---", at) || text.startsWith("...", at)) && isGap(at + 3) && (at == 0 || text[at - 1] == '\n')

        /** Over spaces, comments and line ends. True if there was a line end. */
        private fun blank(inBlock: Boolean = true): Boolean {
            var isCrossed = place == 0 || text[place - 1] == '\n'
            var tab = -1
            while (true) when (sign) {
                ' ' -> place++
                '\t' -> { if (isCrossed && tab < 0) tab = place; place++ }
                '\n' -> { place++; isCrossed = true; tab = -1 }
                '#' -> if (place == 0 || isGap(place - 1)) { while (sign != null && sign != '\n') place++ } else return isCrossed
                else -> { if (inBlock && tab >= 0 && sign != null) fail(Problem.Kind.TAB, tab); return isCrossed }
            }
        }

        fun documents(): List<Json> {
            val made = mutableListOf<Json>()
            while (true) {
                blank()
                while (sign == '%' && column == 0) { while (sign != null && sign != '\n') place++; blank() }
                if (place >= text.length && made.isNotEmpty()) return made
                if (isMark() && sign == '.') { place += 3; if (made.isEmpty()) made += Json.Null; continue }
                val isMarked = isMark()
                if (isMarked) place += 3
                anchors.clear()
                made += node(-1, isInline = false)
                blank()
                if (sign == null) return made
                if (!isMark()) fail(if (column > 0) Problem.Kind.INDENT else Problem.Kind.UNEXPECTED)
                if (sign == '.') { place += 3; blank(); if (sign == null) return made }
            }
        }

        private fun isDash() = sign == '-' && isGap(place + 1)
        private fun counted() { if (++count % 1000 == 0) goOn(); if (count > MOST) fail(Problem.Kind.TOO_LARGE) }

        /** What is deeper than [parent]. [isInline] is right after a name and its colon, where no list or name can start. */
        private fun node(parent: Int, isInline: Boolean): Json {
            if (++depth > DEEPEST) fail(Problem.Kind.TOO_DEEP)
            val countBefore = count
            counted()
            var inline = isInline
            var anchor: String? = null; var tag: String? = null
            var propertiesAt = -1
            fun keep(value: Json): Json { depth--; return tagged(value, tag).also { made -> anchor?.let { anchors[it] = made to count - countBefore } } }
            while (true) {
                val isCrossed = blank()
                if (isCrossed && (place > 0 || parent >= 0)) { if (propertiesAt >= 0) propertiesAt = -1; inline = false }
                if (sign == null || (isCrossed && isMark()) || (isCrossed && column <= parent && !(isInline && column == parent && isDash()))) return keep(if (tag == "!!str") Json.Text("") else Json.Null)
                if (sign != '&' && sign != '!') break
                if (propertiesAt < 0) propertiesAt = place
                val start = place
                while (!isGap(place)) place++
                val word = text.substring(start, place)
                if (word[0] == '&') anchor = word.drop(1) else tag = word
            }
            val isOwn = propertiesAt < 0
            if (isDash()) { if (inline || !isOwn) fail(Problem.Kind.UNEXPECTED); return keep(list(column)) }
            if (isKey()) {
                if (inline) fail(Problem.Kind.NAME_IN_LINE)
                // On the same line, these belong to the first name.
                if (!isOwn) { place = propertiesAt; anchor = null; tag = null }
                return keep(map(column))
            }
            val isText = tag == "!!str"
            val value = when (sign) {
                '|', '>' -> Json.Text(block(parent))
                '[', '{' -> flow().also { rest() }
                '"', '\'' -> Json.Text(quoted()).also { rest() }
                '*' -> alias().also { rest() }
                ',', ']', '}', '%', '@', '`' -> fail(Problem.Kind.UNEXPECTED)
                else -> { val words = words(parent, false); rest(); if (isText) Json.Text(words) else plain(words) }
            }
            return keep(value)
        }

        private fun tagged(value: Json, tag: String?): Json = when (tag) {
            "!!str" -> if (value is Json.Text) value else Json.Text(if (value is Json.Number) value.written else if (value is Json.Null) "" else value.write())
            "!!int", "!!float", "!!bool", "!!null" -> value.text?.let(::plain) ?: value
            else -> value
        }

        /** Nothing else may come on this line. */
        private fun rest() {
            while (sign == ' ' || sign == '\t') place++
            if (sign == null || sign == '\n' || (sign == '#' && isGap(place - 1))) return
            fail(if (sign == ':') Problem.Kind.NAME_IN_LINE else Problem.Kind.UNEXPECTED)
        }

        /** If a name and a colon are on this line. */
        private fun isKey(): Boolean {
            if (sign == '?' && isGap(place + 1)) return true
            var at = place
            when (sign) {
                '"', '\'' -> at = quoteEnd(at) ?: return false
                '[', '{' -> {
                    var open = 0
                    do {
                        when (text.getOrNull(at)) { null, '\n' -> return false; '[', '{' -> open++; ']', '}' -> open--; '"', '\'' -> if (text[at - 1] in "[{, :") at = (quoteEnd(at) ?: return false) - 1 }
                        at++
                    } while (open > 0)
                }
                '|', '>', ',', ']', '}', '%', '@', '`', '#' -> return false
                else -> {
                    while (at < text.length && text[at] != '\n') { if (text[at] == ':' && isGap(at + 1)) return true; if (text[at] == '#' && isGap(at - 1)) return false; at++ }
                    return false
                }
            }
            while (text.getOrNull(at) == ' ' || text.getOrNull(at) == '\t') at++
            return text.getOrNull(at) == ':' && isGap(at + 1)
        }
        private fun quoteEnd(from: Int): Int? {
            var at = from + 1
            while (true) when (val sign = text.getOrNull(at)) {
                null, '\n' -> return null
                text[from] -> if (sign == '\'' && text.getOrNull(at + 1) == '\'') at += 2 else return at + 1
                '\\' -> at += if (text[from] == '"') 2 else 1
                else -> at++
            }
        }

        private fun map(own: Int): Json {
            val members = LinkedHashMap<String, Json>()
            while (true) {
                val start = place
                val name: String
                val value: Json
                if (sign == '?' && isGap(place + 1)) {
                    place++
                    name = name(node(own, isInline = false))
                    blank()
                    value = if (column == own && sign == ':' && isGap(place + 1)) { place++; node(own, isInline = false) } else Json.Null
                } else {
                    if (!isKeyWithProperties()) fail(if (isDash()) Problem.Kind.UNEXPECTED else Problem.Kind.NO_COLON)
                    name = name(key())
                    while (sign == ' ' || sign == '\t') place++
                    if (sign != ':') fail(Problem.Kind.NO_COLON)
                    place++
                    value = node(own, isInline = true)
                }
                if (name in members) fail(Problem.Kind.SAME_NAME, start)
                members[name] = value
                if (isOver(own)) return Json.Object(members)
            }
        }

        private fun list(own: Int): Json {
            val items = mutableListOf<Json>()
            while (true) {
                place++
                items += node(own, isInline = false)
                if (isOver(own) || !isDash()) return Json.Array(items)
            }
        }

        private fun isOver(own: Int): Boolean {
            blank()
            if (sign == null || isMark() || column < own) return true
            if (column > own) fail(Problem.Kind.INDENT)
            return false
        }

        private fun isKeyWithProperties(): Boolean {
            val start = place
            properties()
            return isKey().also { place = start }
        }
        private fun properties(): Pair<String?, String?> {
            var anchor: String? = null; var tag: String? = null
            while (sign == '&' || sign == '!') {
                val from = place
                while (!isGap(place) && text[place] !in ",]}") place++
                val word = text.substring(from, place)
                if (word[0] == '&') anchor = word.drop(1) else tag = word
                while (sign == ' ' || sign == '\t') place++
            }
            return anchor to tag
        }

        private fun key(): Json {
            val (anchor, tag) = properties()
            val value = when (sign) {
                '"', '\'' -> Json.Text(quoted())
                '[', '{' -> flow()
                '*' -> alias()
                else -> { val start = place; while (!(sign == ':' && isGap(place + 1))) place++; plain(text.substring(start, place).trimEnd()) }
            }
            return tagged(value, tag).also { if (anchor != null) anchors[anchor] = it to 1 }
        }

        private fun name(key: Json) = when (key) { is Json.Text -> key.value; is Json.Null -> ""; is Json.Number -> key.written; else -> key.write() }

        private fun alias(): Json {
            val start = place++
            while (!isGap(place) && text[place] !in ",]}") place++
            // "*a:" is the name a and a colon, if a value follows.
            val name = text.substring(start + 1, place).let { if (it.endsWith(":") && it !in anchors) { place--; it.dropLast(1) } else it }
            val (value, size) = anchors[name] ?: fail(Problem.Kind.NO_ANCHOR, start)
            count += size
            if (count > MOST) fail(Problem.Kind.TOO_LARGE, start)
            return value
        }

        // Text

        private fun words(parent: Int, inFlow: Boolean): String {
            val made = StringBuilder()
            while (true) {
                val start = place
                while (true) {
                    val sign = sign ?: break
                    if (sign == '\n' || (sign == '#' && place > start && isGap(place - 1))) break
                    if (sign == ':' && (isGap(place + 1) || (inFlow && text[place + 1] in ",[]{}"))) break
                    if (inFlow && sign in ",[]{}") break
                    place++
                }
                made.append(text.substring(start, place).trimEnd(' ', '\t'))
                if (sign != '\n') return made.toString()
                // The text goes on if the next line that isn't empty is deeper.
                val end = place; var lines = 0
                while (sign == '\n' || sign == ' ' || sign == '\t') { if (sign == '\n') lines++; place++ }
                if (!inFlow && sign != null && sign != '#') { val from = place - column; val tab = text.indexOf('\t', from); if (tab in from until minOf(place, from + parent + 1)) fail(Problem.Kind.TAB, tab) }
                if (sign == null || sign == '#' || isMark() || (!inFlow && column <= parent) || (inFlow && sign!! in ",[]{}:")) { place = end; return made.toString() }
                if (lines == 1) made.append(' ') else repeat(lines - 1) { made.append('\n') }
            }
        }

        private fun quoted(): String {
            val quote = sign; val start = place++
            val made = StringBuilder()
            /** Spaces up to here were written with a backslash, and stay. */
            var kept = 0
            while (true) {
                val sign = sign ?: fail(Problem.Kind.OPEN_QUOTE, start)
                when {
                    sign == quote -> { place++; if (quote == '\'' && this.sign == '\'') { made.append('\''); place++ } else return made.toString() }
                    sign == '\n' -> {
                        while (made.length > kept && (made.last() == ' ' || made.last() == '\t')) made.setLength(made.length - 1)
                        var lines = 0
                        while (this.sign == '\n' || this.sign == ' ' || this.sign == '\t') { if (this.sign == '\n') { lines++; if (isMark(place + 1)) fail(Problem.Kind.OPEN_QUOTE, start) }; place++ }
                        if (lines == 1) made.append(' ') else repeat(lines - 1) { made.append('\n') }
                    }
                    sign == '\\' && quote == '"' -> { escape(made, start); kept = made.length }
                    else -> { made.append(sign); place++ }
                }
            }
        }

        private fun escape(to: StringBuilder, start: Int) {
            val at = place++
            val sign = sign ?: fail(Problem.Kind.OPEN_QUOTE, start)
            place++
            val plain = "0abtnvfre \"/\\N_LP\t".indexOf(sign)
            val digits = when (sign) { 'x' -> 2; 'u' -> 4; 'U' -> 8; else -> 0 }
            if (plain >= 0) to.append("\u0000\u0007\b\t\n\u000B\u000C\r\u001B \"/\\\u0085\u00A0\u2028\u2029\t"[plain])
            else if (sign == '\n') while (this.sign == ' ' || this.sign == '\t') place++
            else if (digits > 0) {
                val code = text.substring(minOf(place, text.length), minOf(place + digits, text.length))
                val value = if (code.length == digits && code.all { it.code < 128 && Character.digit(it, 16) >= 0 }) code.toLong(16) else -1
                if (value !in 0..0x10FFFF) fail(Problem.Kind.BAD_ESCAPE, at)
                to.appendCodePoint(value.toInt()); place += digits
            } else fail(Problem.Kind.BAD_ESCAPE, at)
        }

        /** A text over lines, after | or >. */
        private fun block(parent: Int): String {
            val isFolded = sign == '>'
            place++
            var ending = ' '; var given = 0
            while (!isGap(place)) { if (sign!! in "+-" && ending == ' ') ending = sign!! else if (sign!! in '1'..'9' && given == 0) given = sign!!.digitToInt() else fail(Problem.Kind.BAD_HEAD); place++ }
            while (sign == ' ' || sign == '\t') place++
            if (sign == '#') while (sign != null && sign != '\n') place++
            if (sign != null && sign != '\n') fail(Problem.Kind.BAD_HEAD)
            place++
            var own = if (given > 0) maxOf(parent, 0) + given else -1
            val lines = mutableListOf<String>()
            while (place < text.length) {
                val end = text.indexOf('\n', place).let { if (it < 0) text.length else it }
                val line = text.substring(place, end)
                val spaces = line.indexOfFirst { it != ' ' }.let { if (it < 0) line.length else it }
                val isEmpty = spaces == line.length
                if (!isEmpty) {
                    if (own < 0) { if (spaces <= parent) break; if (line[spaces] == '\t' && spaces == 0 && parent >= 0) fail(Problem.Kind.TAB); own = spaces }
                    if (spaces < own || isMark()) break
                }
                lines += if (own >= 0) line.drop(own) else ""
                place = end + 1
            }
            // The next one looks for a line end before it.
            if (place > text.length) place = text.length
            val last = lines.indexOfLast { it.isNotEmpty() }
            val body = lines.subList(0, last + 1)
            val made = StringBuilder()
            if (!isFolded) body.joinTo(made, "\n") else {
                fun isPlain(line: String) = line.isNotEmpty() && line[0] != ' ' && line[0] != '\t'
                var before: String? = null; var empty = 0
                for (line in body) {
                    if (line.isEmpty()) { empty++; continue }
                    if (before == null) repeat(empty) { made.append('\n') }
                    else if (isPlain(before) && isPlain(line)) { if (empty == 0) made.append(' ') else repeat(empty) { made.append('\n') } } else repeat(empty + 1) { made.append('\n') }
                    made.append(line); before = line; empty = 0
                }
            }
            val after = lines.size - 1 - last
            if (ending == '+') repeat(after + if (last >= 0) 1 else 0) { made.append('\n') } else if (ending == ' ' && last >= 0) made.append('\n')
            return made.toString()
        }

        // Lists and names in brackets

        private fun gap(start: Int) { blank(inBlock = false); if (sign == null || isMark()) fail(Problem.Kind.OPEN_LIST, start) }

        private fun flow(): Json {
            if (++depth > DEEPEST) fail(Problem.Kind.TOO_DEEP)
            val start = place; val isMap = sign == '{'; val end = if (isMap) '}' else ']'
            place++
            val items = mutableListOf<Json>(); val members = LinkedHashMap<String, Json>()
            while (true) {
                gap(start)
                if (sign == end) break
                if (sign == ',') fail(Problem.Kind.UNEXPECTED)
                val at = place
                val isAsked = sign == '?' && isGap(place + 1)
                if (isAsked) { place++; gap(start) }
                val isQuoted = sign == '"' || sign == '\'' || sign == '[' || sign == '{'
                val first = if (sign == ':' && isGap(place + 1)) Json.Null else flowNode(start)
                gap(start)
                val hasValue = sign == ':' && (isQuoted || isGap(place + 1) || text[place + 1] in ",[]{}")
                var value: Json = Json.Null
                if (hasValue) { place++; gap(start); if (sign != ',' && sign != end) value = flowNode(start) }
                if (isMap) { val name = name(first); if (name in members) fail(Problem.Kind.SAME_NAME, at); members[name] = value }
                else items += if (hasValue || isAsked) Json.Object(linkedMapOf(name(first) to value)) else first
                gap(start)
                if (sign == ',') place++ else if (sign != end) fail(if (sign == ':') Problem.Kind.NAME_IN_LINE else Problem.Kind.UNEXPECTED)
            }
            place++
            depth--
            return if (isMap) Json.Object(members) else Json.Array(items)
        }

        private fun flowNode(start: Int): Json {
            counted()
            val before = count
            val (anchor, tag) = properties()
            gap(start)
            val value = when (sign) {
                '[', '{' -> flow()
                '"', '\'' -> Json.Text(quoted())
                '*' -> alias()
                ',', ']', '}' -> Json.Null
                '|', '>', '%', '@', '`' -> fail(Problem.Kind.UNEXPECTED)
                else -> { val words = words(-1, true); if (tag == "!!str") Json.Text(words) else plain(words) }
            }
            return tagged(value, tag).also { if (anchor != null) anchors[anchor] = it to count - before + 1 }
        }
    }

    // Writing

    private val NEEDS_QUOTES = Regex("^[\\n\\t ,\\[\\]{}#&*!|>'\"%@`]|^[?-]$|^[?-][ \\t]|[\\n:][ \\t]|[ \\t]\\n|[\\n\\t ]#|[\\n\\t :-]$|^---|^\\.\\.\\.")

    /** [indent] is how many spaces each level has. */
    fun write(value: Json, indent: Int = 2): String {
        val to = StringBuilder()
        fun text(text: String, spaces: Int, isName: Boolean = false) {
            val isOdd = text.any { (it < ' ' && it != '\n') || it in '\u007F'..'\u009F' || it == '\u2028' || it == '\u2029' || it == '\uFEFF' }
            if ('\n' in text && !isName && !isOdd && text.isNotBlank() && text.first() != ' ' && text.first() != '\n') {
                val body = text.trimEnd('\n'); val ends = text.length - body.length
                to.append(when (ends) { 0 -> "|-"; 1 -> "|"; else -> "|+" })
                for (line in (if (ends > 1) text.dropLast(1) else body).split('\n')) { to.append('\n'); if (line.isNotEmpty()) { repeat(spaces) { to.append(' ') }; to.append(line) } }
            } else if (isOdd || '\n' in text || text.isEmpty() || NEEDS_QUOTES.containsMatchIn(text) || plain(text) !is Json.Text) {
                if ('"' in text && '\'' !in text && !isOdd && '\n' !in text) to.append('\'').append(text).append('\'')
                else for (sign in Json.quote(text)) if (sign in '\u007F'..'\u009F' || sign == '\u2028' || sign == '\u2029' || sign == '\uFEFF') to.append("\\u").append(sign.code.toString(16).padStart(4, '0')) else to.append(sign)
            } else to.append(text)
        }
        /** [spaces] is where this level starts. What it writes first goes on the line that is there. */
        fun add(value: Json, spaces: Int) {
            fun line(to: StringBuilder) { to.append('\n'); repeat(spaces) { to.append(' ') } }
            when (value) {
                is Json.Object -> if (value.members.isEmpty()) to.append("{}") else value.members.entries.forEachIndexed { index, (name, member) ->
                    if (index > 0) line(to)
                    text(name, spaces, isName = true)
                    to.append(':')
                    val isDeeper = (member is Json.Object && member.members.isNotEmpty()) || (member is Json.Array && member.items.isNotEmpty())
                    if (isDeeper) { to.append('\n'); repeat(spaces + indent) { to.append(' ') } } else to.append(' ')
                    add(member, spaces + indent)
                }
                is Json.Array -> if (value.items.isEmpty()) to.append("[]") else value.items.forEachIndexed { index, item -> if (index > 0) line(to); to.append("- "); add(item, spaces + 2) }
                is Json.Text -> text(value.value, maxOf(spaces, 2))
                else -> to.append(value.write())
            }
        }
        add(value, 0)
        // With + every line end counts.
        return to.append('\n').toString()
    }
}
