package tools.tinybench.android.core.markdown

/** The small parts that both halves of the Markdown parser read. All of them work on bytes, as every sign that means something is a plain one. */
internal class Bytes(room: Int = 16) {
    var all = ByteArray(room)
        private set
    var size = 0
        private set

    fun add(byte: Int) {
        if (size == all.size) all = all.copyOf(maxOf(16, size * 2))
        all[size++] = byte.toByte()
    }

    fun add(from: ByteArray, start: Int, end: Int) {
        val count = end - start
        if (count <= 0) return
        if (size + count > all.size) all = all.copyOf(maxOf(size + count, all.size * 2))
        from.copyInto(all, size, start, end)
        size += count
    }

    fun add(text: String) = text.encodeToByteArray().let { add(it, 0, it.size) }
    fun cut(end: Int) { size = end }
    fun drop(count: Int) { all.copyInto(all, 0, count, size); size -= count }
    fun toArray() = all.copyOf(size)
    fun clear() { size = 0 }
    override fun toString() = all.decodeToString(0, size)
}

internal const val NEWLINE = 10
internal const val SPACE = 32
internal const val TAB = 9
internal const val BACKSLASH = 92

internal val Int.isDigit get() = this in 0x30..0x39
internal val Int.isLetter get() = this in 0x41..0x5A || this in 0x61..0x7A
internal val Int.isLetterOrDigit get() = isLetter || isDigit
internal val Int.isSpace get() = this == SPACE || this in 9..13
internal fun Int.isIn(signs: String) = this in 1..127 && signs.indexOf(toChar()) >= 0
internal fun ByteArray.at(index: Int) = this[index].toInt() and 0xFF
internal fun ByteArray.is_(index: Int, sign: Char) = index in indices && this[index].toInt() == sign.code
internal fun ByteArray.words(start: Int, end: Int) = if (end <= start) "" else decodeToString(start, end)

internal fun ByteArray.has(words: String, start: Int, anyCase: Boolean = false): Boolean {
    if (start < 0 || start + words.length > size) return false
    for (offset in words.indices) {
        val own = at(start + offset)
        val wanted = words[offset].code
        if (own != wanted && !(anyCase && own.isLetter && own or 0x20 == wanted or 0x20)) return false
    }
    return true
}

internal object Scan {
    /** What the site leaves as it is in an address: `encodeURI`, and % for what is encoded already. */
    fun isAddress(byte: Int) = byte.isLetterOrDigit || byte.isIn(";,/?:@&=+$-_.!~*'()#%")
    fun isSign(byte: Int) = byte in 0x21..0x2F || byte in 0x3A..0x40 || byte in 0x5B..0x60 || byte in 0x7B..0x7E

    class Target(val address: String, val title: String?) { val length get() = address.length + (title?.length ?: 0) }
    /** Some words, and the place after them and what they are in. */
    class Part(val start: Int, val stop: Int, val end: Int)

    /** Spaces, tabs and at most one line end. */
    fun spaces(bytes: ByteArray, start: Int): Int {
        var index = start
        var lines = 0
        while (index < bytes.size) {
            val byte = bytes.at(index)
            if (byte == NEWLINE) { if (++lines > 1) break } else if (byte != SPACE && byte != TAB) break
            index++
        }
        return index
    }

    /** An address in <> or without them. */
    private fun address(bytes: ByteArray, start: Int): Part? {
        var index = start
        if (bytes.is_(index, '<')) {
            index++
            while (index < bytes.size) {
                when (bytes.at(index)) {
                    '>'.code -> return Part(start + 1, index, index + 1)
                    '<'.code, NEWLINE -> return null
                    BACKSLASH -> index += 2
                    else -> index++
                }
            }
            return null
        }
        var depth = 0
        while (index < bytes.size && bytes.at(index) > 0x20 && bytes.at(index) != 0x7F) {
            val byte = bytes.at(index)
            if (byte == BACKSLASH && index + 1 < bytes.size && isSign(bytes.at(index + 1))) index++
            else if (byte == '('.code) { if (++depth > 32) return null }
            else if (byte == ')'.code) { if (depth == 0) return Part(start, index, index); depth-- }
            index++
        }
        return if (depth == 0) Part(start, index, index) else null
    }

    /** In "", '' or (). */
    private fun title(bytes: ByteArray, start: Int): Part? {
        if (start >= bytes.size || !bytes.at(start).isIn("\"'(")) return null
        val isRound = bytes.is_(start, '(')
        val last = if (isRound) ')'.code else bytes.at(start)
        var index = start + 1
        while (index < bytes.size) {
            val byte = bytes.at(index)
            if (byte == last) return Part(start + 1, index, index + 1)
            if (isRound && byte == '('.code) return null
            index += if (byte == BACKSLASH) 2 else 1
        }
        return null
    }

    /** `(address "title")` after a link's text. */
    fun target(bytes: ByteArray, start: Int): Pair<Target, Int>? {
        val address = address(bytes, spaces(bytes, start + 1)) ?: return null
        var index = spaces(bytes, address.end)
        var title: Part? = null
        if (index > address.end) title(bytes, index)?.let { title = it; index = spaces(bytes, it.end) }
        if (!bytes.is_(index, ')')) return null
        return Target(plain(bytes, address.start, address.stop), title?.let { plain(bytes, it.start, it.stop) }) to index + 1
    }

    /** The name in `[name]`, which points to an address elsewhere in the text. */
    fun label(bytes: ByteArray, start: Int): Part? {
        if (!bytes.is_(start, '[')) return null
        var index = start + 1
        while (index < bytes.size && index - start <= 1000) {
            when (bytes.at(index)) {
                ']'.code -> return Part(start + 1, index, index + 1)
                '['.code -> return null
                BACKSLASH -> index += 2
                else -> index++
            }
        }
        return null
    }

    /** Names match whatever their case and spaces. Null if there is nothing in it. */
    fun key(bytes: ByteArray, start: Int, end: Int): String? {
        if (end - start >= 1000) return null
        val words = bytes.words(start, end).split(' ', '\n', '\t').filter { it.isNotEmpty() }.joinToString(" ")
        return words.lowercase(java.util.Locale.ROOT).uppercase(java.util.Locale.ROOT).ifEmpty { null }
    }

    class Definition(val key: String, val target: Target, val end: Int)

    /** `[name]: address "title"` at the start of a paragraph. */
    fun definition(bytes: ByteArray, start: Int): Definition? {
        val label = label(bytes, start) ?: return null
        val key = key(bytes, label.start, label.stop) ?: return null
        if (!bytes.is_(label.end, ':')) return null
        val address = address(bytes, spaces(bytes, label.end + 1)) ?: return null
        if (address.end <= address.start) return null
        val words = plain(bytes, address.start, address.stop)
        val place = spaces(bytes, address.end)
        if (place > address.end) {
            title(bytes, place)?.let { title -> lineEnd(bytes, title.end)?.let { return Definition(key, Target(words, plain(bytes, title.start, title.stop)), it) } }
        }
        return lineEnd(bytes, address.end)?.let { Definition(key, Target(words, null), it) }
    }

    /** The start of the next line, if there is nothing more on this one. */
    private fun lineEnd(bytes: ByteArray, start: Int): Int? {
        var index = start
        while (index < bytes.size && (bytes.at(index) == SPACE || bytes.at(index) == TAB)) index++
        return if (index >= bytes.size) bytes.size else if (bytes.at(index) == NEWLINE) index + 1 else null
    }

    /** The text with `\*` as * and `&amp;` as &. */
    fun plain(bytes: ByteArray, start: Int, end: Int): String {
        if ((start until end).none { bytes.at(it) == BACKSLASH || bytes.is_(it, '&') }) return bytes.words(start, end)
        val out = Bytes(end - start)
        var index = start
        while (index < end) {
            if (bytes.at(index) == BACKSLASH && index + 1 < end && isSign(bytes.at(index + 1))) {
                out.add(bytes.at(index + 1))
                index += 2
                continue
            }
            val sign = if (bytes.is_(index, '&')) named(bytes, index) else null
            if (sign != null && sign.second <= end) { out.add(sign.first); index = sign.second } else out.add(bytes.at(index++))
        }
        return out.toString()
    }

    /** `&eacute;`, `&#233;` or `&#xE9;`. */
    fun named(bytes: ByteArray, start: Int): Pair<String, Int>? {
        val most = minOf(bytes.size, start + HtmlNames.LONGEST + 2)
        val end = (start until most).firstOrNull { bytes.is_(it, ';') } ?: return null
        if (end <= start + 1) return null
        val name = bytes.words(start + 1, end)
        if (!name.startsWith("#")) return HtmlNames.text(name)?.let { it to end + 1 }
        val isHex = name.length > 1 && name[1] in "xX"
        val digits = name.drop(if (isHex) 2 else 1)
        if (digits.length !in 1..(if (isHex) 6 else 7) || !digits.all { it in '0'..'9' || (isHex && it.lowercaseChar() in 'a'..'f') }) return null
        val code = digits.toInt(if (isHex) 16 else 10)
        val isGood = code in 1..0x10FFFF && code !in 0xD800..0xDFFF
        return (if (isGood) String(Character.toChars(code)) else "\uFFFD") to end + 1
    }

    /** The end of an HTML tag, so nothing in it is taken for Markdown. Its text is shown as it is. */
    fun tag(bytes: ByteArray, start: Int, limit: Int = bytes.size): Int? {
        fun at(index: Int) = if (index < limit) bytes.at(index) else 0
        fun gap(from: Int) = minOf(spaces(bytes, from), limit)
        var index = start + 1
        val isClosing = at(index) == '/'.code
        if (isClosing) index++
        if (!at(index).isLetter) return null
        while (at(index).isLetterOrDigit || at(index) == '-'.code) index++
        while (!isClosing) {
            val next = gap(index)
            if (next <= index || !(at(next).isLetter || at(next).isIn("_:"))) break
            index = next + 1
            while (at(index).isLetterOrDigit || at(index).isIn("_.:-")) index++
            val equals = gap(index)
            if (at(equals) != '='.code) continue
            val value = gap(equals + 1)
            if (value >= limit) return null
            index = if (at(value).isIn("\"'")) {
                var end = value + 1
                while (end < limit && at(end) != at(value)) end++
                if (end >= limit) return null
                end + 1
            } else {
                var end = value
                while (end < limit && !at(end).isSpace && !at(end).isIn("\"'=<>`")) end++
                if (end == value) return null
                end
            }
        }
        index = gap(index)
        if (!isClosing && at(index) == '/'.code) index++
        return if (at(index) == '>'.code) index + 1 else null
    }
}
