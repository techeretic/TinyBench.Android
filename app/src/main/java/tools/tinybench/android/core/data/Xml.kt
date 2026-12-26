package tools.tinybench.android.core.data

/** A part of an XML text. The parts can be changed, for tools that clean up a file. */
sealed class XmlNode { var parent: XmlElement? = null }

class XmlAttribute(val name: String, var value: String) : XmlNode()
class XmlText(val text: String, val isRaw: Boolean = false) : XmlNode() { val isBlank get() = !isRaw && text.all(Xml::isSpace) }
class XmlComment(val text: String) : XmlNode()
class XmlInstruction(val target: String, val text: String) : XmlNode()
class XmlDoctype(val name: String, val publicId: String?, val systemId: String?, /** What is between the brackets, as it was. */ val inside: String?) : XmlNode()

class XmlElement(var name: String) : XmlNode() {
    val attributes = mutableListOf<XmlAttribute>()
    val children = mutableListOf<XmlNode>()

    operator fun get(name: String) = attributes.find { it.name == name }?.value
    operator fun set(name: String, value: String?) {
        val old = attributes.find { it.name == name }
        if (value == null) attributes.remove(old) else if (old != null) old.value = value else attributes += XmlAttribute(name, value).also { it.parent = this }
    }
    fun add(child: XmlNode) { child.parent = this; children += child }
    val elements get() = children.filterIsInstance<XmlElement>()
    /** This one, and all in it. */
    fun all(): Sequence<XmlElement> = sequence {
        val waiting = ArrayDeque(listOf(this@XmlElement))
        while (waiting.isNotEmpty()) { val next = waiting.removeFirst(); yield(next); waiting.addAll(0, next.elements) }
    }
}

class XmlDocument(val children: MutableList<XmlNode>, /** `<?xml version="1.0"?>`, if it had one. */ val declaration: String) { val root get() = children.filterIsInstance<XmlElement>().first() }

/** Lines and columns start at 1. */
class XmlProblem(val kind: Kind, val line: Int, val column: Int, val found: String = "", val expected: String = "") : Exception("$kind at $line:$column $found $expected") {
    enum class Kind {
        EMPTY, NO_TAG, ENDS_EARLY, NOT_CLOSED, WRONG_END, BAD_NAME, NO_EQUALS, NO_QUOTES, NO_SPACE, LESS_IN_VALUE, TWICE, BAD_AMPERSAND, UNKNOWN_ENTITY, TEXT_OUTSIDE, SECOND_ROOT, UNKNOWN_PREFIX, BAD_COMMENT, BAD_SIGN, TOO_DEEP, TOO_LARGE
    }
}

/** Reads and writes XML. Nothing is ever fetched: what a file says about other files is left alone. */
object Xml {
    /** Deeper than any real file, and shallow enough for the stack of a phone. */
    const val DEEPEST = 250
    /** Short names for long texts can stand for each other, and so grow without end. */
    private const val MOST_REPLACED = 2_000_000

    fun read(text: String, needsPrefixes: Boolean = true, goOn: () -> Unit = {}) = Reader(text.removePrefix("\uFEFF"), needsPrefixes, goOn).read()

    fun isSpace(sign: Char) = sign == ' ' || sign == '\n' || sign == '\t' || sign == '\r'
    fun escaped(text: String) = replaced(text) { when (it) { '&' -> "&amp;"; '<' -> "&lt;"; '>' -> "&gt;"; else -> null } }
    fun escapedValue(text: String) = replaced(text) { when (it) { '&' -> "&amp;"; '<' -> "&lt;"; '"' -> "&quot;"; '\t' -> "&#9;"; '\n' -> "&#10;"; '\r' -> "&#13;"; else -> null } }
    private inline fun replaced(text: String, by: (Char) -> String?): String {
        var made: StringBuilder? = null
        for ((index, sign) in text.withIndex()) {
            val new = by(sign)
            if (new != null) { if (made == null) made = StringBuilder(text.length + 16).append(text, 0, index); made.append(new) } else made?.append(sign)
        }
        return made?.toString() ?: text
    }

    /**
     * [indent] is what each level starts with, or null for no line ends at all. An element that mixes text and other elements stays
     * as it is, as spaces would change its text. With [places], it notes where each part ends up.
     */
    fun write(children: List<XmlNode>, indent: String?, keepsComments: Boolean = true, wrapsAfter: Int = 0, places: MutableMap<XmlNode, IntRange>? = null, goOn: () -> Unit = {}): String {
        val to = StringBuilder()
        fun line(depth: Int) { if (indent != null) { to.append('\n'); repeat(depth) { to.append(indent) } } }
        fun add(node: XmlNode, depth: Int, isInline: Boolean) {
            val start = to.length
            when (node) {
                is XmlElement -> {
                    goOn()
                    val kept = if (keepsComments) node.children else node.children.filter { it !is XmlComment }
                    val full = kept.filter { !(it is XmlText && it.isBlank) }
                    val hasText = full.any { it is XmlText }
                    val isMixed = hasText && full.any { it is XmlElement }
                    to.append('<').append(node.name)
                    val isWrapped = indent != null && wrapsAfter > 0 && node.attributes.size > wrapsAfter
                    for (attribute in node.attributes) {
                        if (isWrapped) line(depth + 1) else to.append(' ')
                        val from = to.length
                        to.append(attribute.name).append("=\"").append(escapedValue(attribute.value)).append('"')
                        places?.put(attribute, from until to.length)
                    }
                    if (full.isEmpty()) to.append("/>") else {
                        to.append('>')
                        if (isInline || isMixed || full.all { it is XmlText }) for (child in if (isMixed || isInline) kept else full) add(child, depth + 1, true)
                        else { for (child in full) { line(depth + 1); add(child, depth + 1, false) }; line(depth) }
                        to.append("</").append(node.name).append('>')
                    }
                }
                is XmlText -> if (node.isRaw) to.append("<![CDATA[").append(node.text).append("]]>") else to.append(escaped(if (isInline) node.text else node.text.trim(::isSpace)))
                is XmlInstruction -> to.append("<?").append(node.target).append(if (node.text.isEmpty()) "" else " ").append(node.text).append("?>")
                is XmlComment -> to.append("<!--").append(node.text).append("-->")
                is XmlDoctype -> {
                    to.append("<!DOCTYPE ").append(node.name)
                    if (node.publicId != null) to.append(" PUBLIC \"").append(node.publicId).append('"') else if (node.systemId != null) to.append(" SYSTEM")
                    if (node.systemId != null) to.append(" \"").append(node.systemId).append('"')
                    if (node.inside != null) to.append(" [").append(node.inside).append(']')
                    to.append('>')
                }
                is XmlAttribute -> Unit
            }
            places?.put(node, start until to.length)
        }
        var isFirst = true
        for (child in children) {
            if (child is XmlComment && !keepsComments) continue
            if (!isFirst && indent != null) to.append('\n')
            isFirst = false
            add(child, 0, false)
        }
        if (indent != null) to.append('\n')
        return to.toString()
    }

    private class Reader(private val text: String, private val needsPrefixes: Boolean, private val goOn: () -> Unit) {
        private var at = 0
        private val names = mutableMapOf<String, String>()
        private var replaced = 0

        private fun fail(kind: XmlProblem.Kind, place: Int = at, found: String = "", expected: String = ""): Nothing {
            val end = place.coerceAtMost(text.length)
            val start = text.lastIndexOf('\n', end - 1) + 1
            throw XmlProblem(kind, text.substring(0, end).count { it == '\n' } + 1, end - start + 1, found.take(60), expected.take(60))
        }

        private fun starts(with: String) = text.startsWith(with, at)
        private fun skipSpaces(): Boolean { val from = at; while (at < text.length && isSpace(text[at])) at++; return at > from }
        private fun isStart(sign: Char) = sign in 'a'..'z' || sign in 'A'..'Z' || sign == '_' || sign == ':' || (sign.code >= 0xC0 && sign.code != 0xD7 && sign.code != 0xF7 && sign !in '\u2000'..'\u206F')
        private fun isInside(sign: Char) = isStart(sign) || sign in '0'..'9' || sign == '-' || sign == '.' || sign.code == 0xB7

        private fun name(): String {
            val from = at
            if (at >= text.length) fail(XmlProblem.Kind.ENDS_EARLY)
            if (!isStart(text[at])) fail(XmlProblem.Kind.BAD_NAME, found = text[at].toString())
            while (at < text.length && isInside(text[at])) at++
            return text.substring(from, at)
        }

        /** Up to [end], and past it. */
        private fun upTo(end: String, from: Int = at): String {
            val place = text.indexOf(end, at)
            if (place < 0) fail(XmlProblem.Kind.ENDS_EARLY, from)
            return text.substring(at, place).also { at = place + end.length }
        }

        fun read(): XmlDocument {
            if (text.isBlank()) fail(XmlProblem.Kind.EMPTY, 0)
            val top = mutableListOf<XmlNode>()
            var declaration = ""
            val open = ArrayDeque<XmlElement>()
            val starts = ArrayDeque<Int>()
            val prefixes = ArrayDeque<Set<String>>().apply { addLast(setOf("xml", "xmlns")) }
            var root: XmlElement? = null
            if (Regex("""\s*<\?xml\s""").matchesAt(text, 0)) { skipSpaces(); val from = at; upTo("?>"); declaration = text.substring(from, at) }
            fun put(node: XmlNode) { val parent = open.lastOrNull(); if (parent == null) top += node else parent.add(node) }
            var count = 0
            while (at < text.length) {
                if (++count % 2000 == 0) goOn()
                val from = at
                if (text[at] != '<') {
                    val end = text.indexOf('<', at).let { if (it < 0) text.length else it }
                    if (open.isEmpty()) { skipSpaces(); if (at < end) fail(if (root == null) XmlProblem.Kind.NO_TAG else XmlProblem.Kind.TEXT_OUTSIDE); continue }
                    val raw = text.substring(at, end)
                    raw.indexOf("]]>").let { if (it >= 0) fail(XmlProblem.Kind.BAD_SIGN, at + it, "]]>") }
                    put(XmlText(opened(raw, at, false)))
                    at = end
                } else if (starts("<!--")) {
                    at += 4
                    val said = upTo("-->", from)
                    if ("--" in said || said.endsWith('-')) fail(XmlProblem.Kind.BAD_COMMENT, from)
                    put(XmlComment(said))
                } else if (starts("<![CDATA[")) {
                    if (open.isEmpty()) fail(XmlProblem.Kind.TEXT_OUTSIDE)
                    at += 9
                    put(XmlText(upTo("]]>", from).replace("\r\n", "\n"), isRaw = true))
                } else if (starts("<?")) {
                    at += 2
                    val target = name()
                    if (target.equals("xml", ignoreCase = true)) fail(XmlProblem.Kind.BAD_NAME, from, "<?xml")
                    put(XmlInstruction(target, upTo("?>", from).trimStart()))
                } else if (starts("<!DOCTYPE")) {
                    if (root != null || top.any { it is XmlDoctype }) fail(XmlProblem.Kind.BAD_NAME, found = "<!DOCTYPE")
                    put(doctype())
                } else if (starts("</")) {
                    at += 2
                    val name = name()
                    skipSpaces()
                    if (at >= text.length) fail(XmlProblem.Kind.ENDS_EARLY)
                    if (text[at] != '>') fail(XmlProblem.Kind.BAD_NAME, found = text[at].toString())
                    val opened = open.lastOrNull() ?: fail(XmlProblem.Kind.WRONG_END, from, name)
                    if (opened.name != name) fail(XmlProblem.Kind.WRONG_END, from, name, opened.name)
                    at++
                    open.removeLast(); starts.removeLast(); prefixes.removeLast()
                } else {
                    if (open.isEmpty() && root != null) fail(XmlProblem.Kind.SECOND_ROOT)
                    at++
                    val element = XmlElement(name())
                    var isEmpty = false
                    val places = mutableListOf<Int>()
                    while (true) {
                        val hasSpace = skipSpaces()
                        if (at >= text.length) fail(XmlProblem.Kind.ENDS_EARLY, from)
                        if (text[at] == '>') { at++; break }
                        if (starts("/>")) { at += 2; isEmpty = true; break }
                        val place = at
                        val name = name()
                        if (!hasSpace) fail(XmlProblem.Kind.NO_SPACE, place, name)
                        skipSpaces()
                        if (at >= text.length || text[at] != '=') fail(XmlProblem.Kind.NO_EQUALS, place, name)
                        at++
                        skipSpaces()
                        val quote = text.getOrNull(at)
                        if (quote != '"' && quote != '\'') fail(XmlProblem.Kind.NO_QUOTES, place, name)
                        at++
                        val start = at
                        val end = text.indexOf(quote, at)
                        if (end < 0) fail(XmlProblem.Kind.ENDS_EARLY, place)
                        val raw = text.substring(start, end)
                        raw.indexOf('<').let { if (it >= 0) fail(XmlProblem.Kind.LESS_IN_VALUE, start + it, name) }
                        if (element.attributes.any { it.name == name }) fail(XmlProblem.Kind.TWICE, place, name)
                        element.attributes += XmlAttribute(name, opened(raw, start, true)).also { it.parent = element }
                        places += place
                        at = end + 1
                    }
                    val known = element.attributes.filter { it.name.startsWith("xmlns:") }.map { it.name.drop(6) }.let { if (it.isEmpty()) prefixes.last() else prefixes.last() + it }
                    if (needsPrefixes) {
                        prefix(element.name)?.let { if (it !in known) fail(XmlProblem.Kind.UNKNOWN_PREFIX, from, it) }
                        element.attributes.forEachIndexed { index, attribute -> prefix(attribute.name)?.let { if (it !in known) fail(XmlProblem.Kind.UNKNOWN_PREFIX, places[index], it) } }
                    }
                    put(element)
                    if (root == null) root = element
                    if (!isEmpty) {
                        if (open.size >= DEEPEST) fail(XmlProblem.Kind.TOO_DEEP, from)
                        open.addLast(element); starts.addLast(from); prefixes.addLast(known)
                    }
                }
            }
            if (open.isNotEmpty()) fail(XmlProblem.Kind.NOT_CLOSED, starts.last(), open.last().name)
            if (root == null) fail(XmlProblem.Kind.NO_TAG, 0)
            return XmlDocument(top, declaration)
        }

        private fun prefix(name: String) = name.indexOf(':').let { if (it > 0) name.substring(0, it) else null }

        private fun doctype(): XmlDoctype {
            val from = at
            at += 9
            skipSpaces()
            val name = name()
            skipSpaces()
            fun quoted(): String { skipSpaces(); val quote = text.getOrNull(at); if (quote != '"' && quote != '\'') fail(XmlProblem.Kind.NO_QUOTES, found = "DOCTYPE"); at++; return upTo(quote.toString(), from) }
            var publicId: String? = null; var systemId: String? = null; var inside: String? = null
            if (starts("PUBLIC")) { at += 6; publicId = quoted(); skipSpaces(); if (text.getOrNull(at).let { it == '"' || it == '\'' }) systemId = quoted() }
            else if (starts("SYSTEM")) { at += 6; systemId = quoted() }
            skipSpaces()
            if (starts("[")) {
                val start = ++at
                while (true) {
                    if (at >= text.length) fail(XmlProblem.Kind.ENDS_EARLY, from)
                    when {
                        text[at] == ']' -> break
                        text[at] == '"' || text[at] == '\'' -> { val quote = text[at].toString(); at++; upTo(quote, from) }
                        starts("<!--") -> { at += 4; upTo("-->", from) }
                        starts("<?") -> { at += 2; upTo("?>", from) }
                        else -> at++
                    }
                }
                inside = text.substring(start, at++)
                for (found in ENTITY.findAll(inside.replace(COMMENT, ""))) names.putIfAbsent(found.groupValues[1], found.groupValues[2].ifEmpty { found.groupValues[3] })
            }
            skipSpaces()
            if (!starts(">")) fail(if (at >= text.length) XmlProblem.Kind.ENDS_EARLY else XmlProblem.Kind.BAD_NAME, found = text.getOrNull(at)?.toString().orEmpty())
            at++
            return XmlDoctype(name, publicId, systemId, inside)
        }

        /** With what `&lt;` and the like stand for. */
        private fun opened(raw: String, place: Int, isValue: Boolean, depth: Int = 0): String {
            val bad = raw.indexOfFirst { it < ' ' && it != '\n' && it != '\r' && it != '\t' }
            if (bad >= 0) fail(XmlProblem.Kind.BAD_SIGN, place + if (depth == 0) bad else 0, "U+%04X".format(raw[bad].code))
            if ('&' !in raw && '\r' !in raw && !(isValue && (raw.contains('\n') || raw.contains('\t')))) return raw
            val made = StringBuilder(raw.length)
            var index = 0
            while (index < raw.length) {
                val sign = raw[index]
                if (sign == '\r') { made.append(if (isValue) ' ' else '\n'); index += if (raw.getOrNull(index + 1) == '\n') 2 else 1; continue }
                if (isValue && (sign == '\n' || sign == '\t')) { made.append(' '); index++; continue }
                if (sign != '&') { made.append(sign); index++; continue }
                val here = if (depth == 0) place + index else place
                val end = raw.indexOf(';', index)
                val name = if (end < 0) "" else raw.substring(index + 1, end)
                if (name.isEmpty() || !(name.startsWith('#') || name.all(::isInside))) fail(XmlProblem.Kind.BAD_AMPERSAND, here)
                when {
                    name.startsWith('#') -> {
                        val code = (if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull())
                        if (code == null || code !in 1..0x10FFFF || code in 0xD800..0xDFFF || (code < 32 && code != 9 && code != 10 && code != 13)) fail(XmlProblem.Kind.BAD_SIGN, here, "&$name;")
                        made.appendCodePoint(code)
                    }
                    name in BASIC -> made.append(BASIC[name])
                    name in names -> {
                        if (depth >= 8) fail(XmlProblem.Kind.TOO_DEEP, here)
                        val value = opened(names.getValue(name), here, isValue, depth + 1)
                        replaced += value.length
                        if (replaced > MOST_REPLACED) fail(XmlProblem.Kind.TOO_LARGE, here)
                        made.append(value)
                    }
                    else -> fail(XmlProblem.Kind.UNKNOWN_ENTITY, here, "&$name;")
                }
                index = end + 1
            }
            return made.toString()
        }
    }

    private val BASIC = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")
    private val ENTITY = Regex("""<!ENTITY\s+([^\s%"'>]+)\s+(?:"([^"]*)"|'([^']*)')\s*>""")
    private val COMMENT = Regex("""<!--[\s\S]*?-->""")
}
