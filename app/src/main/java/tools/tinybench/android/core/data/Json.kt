package tools.tinybench.android.core.data

/** What is in a JSON text. Members keep their order, and numbers how they are written, so nothing changes that nobody asked for. */
sealed interface Json {
    data class Object(val members: Map<String, Json>) : Json
    data class Array(val items: List<Json>) : Json
    data class Text(val value: String) : Json
    data class Number(val written: String) : Json {
        val value get() = written.toDouble()
        /** To compare: every digit counts. One with a huge exponent would need too much memory, so that is only as exact as a Double. */
        val exact: java.math.BigDecimal get() = if ((written.substringAfter('e', "").ifEmpty { written.substringAfter('E', "0") }.toIntOrNull() ?: Int.MAX_VALUE) in -400..400) written.toBigDecimal() else java.math.BigDecimal(value.takeIf { it.isFinite() } ?: (Double.MAX_VALUE * if (value < 0) -1 else 1))
        val isWhole get() = exact.let { it.signum() == 0 || it.stripTrailingZeros().scale() <= 0 }
    }
    data class Bool(val value: Boolean) : Json
    data object Null : Json

    operator fun get(name: String): Json? = (this as? Object)?.members?.get(name)
    val text get() = (this as? Text)?.value
    val number get() = (this as? Number)?.value

    /** 1 and 1.0 are the same, and so are objects with their members in another order. */
    fun isSame(other: Json): Boolean = when (this) {
        is Number -> other is Number && (written == other.written || exact.compareTo(other.exact) == 0)
        is Array -> other is Array && items.size == other.items.size && items.indices.all { items[it].isSame(other.items[it]) }
        is Object -> other is Object && members.size == other.members.size && members.all { (name, value) -> other.members[name]?.isSame(value) == true }
        else -> this == other
    }

    /** [indent] is what each level starts with. Null is all on one line. */
    fun write(indent: String? = null, sortsKeys: Boolean = false): String = StringBuilder().also { add(it, indent, sortsKeys, 0) }.toString()

    private fun add(to: StringBuilder, indent: String?, sortsKeys: Boolean, depth: Int) {
        fun line(depth: Int) { if (indent != null) { to.append('\n'); repeat(depth) { to.append(indent) } } }
        when (this) {
            is Object -> {
                if (members.isEmpty()) { to.append("{}"); return }
                to.append('{')
                var isFirst = true
                for ((name, value) in if (sortsKeys) members.toSortedMap() else members) {
                    if (!isFirst) to.append(',')
                    isFirst = false
                    line(depth + 1)
                    quote(name, to)
                    to.append(if (indent == null) ":" else ": ")
                    value.add(to, indent, sortsKeys, depth + 1)
                }
                line(depth)
                to.append('}')
            }
            is Array -> {
                if (items.isEmpty()) { to.append("[]"); return }
                to.append('[')
                for ((index, item) in items.withIndex()) {
                    if (index > 0) to.append(',')
                    line(depth + 1)
                    item.add(to, indent, sortsKeys, depth + 1)
                }
                line(depth)
                to.append(']')
            }
            is Text -> quote(value, to)
            is Number -> to.append(written)
            is Bool -> to.append(value)
            Null -> to.append("null")
        }
    }

    /** Lines and columns start at 1. */
    class Problem(val kind: Kind, val line: Int, val column: Int, val found: String = "") : Exception("$kind at $line:$column $found") {
        enum class Kind { EMPTY, ENDS_EARLY, UNEXPECTED, TRAILING_COMMA, SINGLE_QUOTES, NAME_WITHOUT_QUOTES, OPEN_TEXT, BAD_ESCAPE, LINE_IN_TEXT, BAD_NUMBER, MORE_AFTER_END, COMMENT, TOO_DEEP }
    }

    companion object {
        /** Deeper than any real file, and shallow enough for the stack of a phone. */
        const val DEEPEST = 200

        fun read(text: String): Json = Reader(text).read()

        /** A number as short as it can be, and as JavaScript writes it: 100 and not 100.0. */
    fun written(value: Double): String {
        if (value == 0.0) return "0"
        val size = kotlin.math.abs(value)
        val exact = java.math.BigDecimal(value.toString()).stripTrailingZeros()
        if (size >= 1e-6 && size < 1e21) return exact.toPlainString()
        val digits = exact.unscaledValue().abs().toString(); val power = digits.length - 1 - exact.scale()
        return (if (value < 0) "-" else "") + digits[0] + (if (digits.length > 1) "." + digits.drop(1) else "") + "e" + (if (power < 0) "-" else "+") + kotlin.math.abs(power)
    }

    fun quote(value: String) = StringBuilder().also { quote(value, it) }.toString()

        private fun quote(value: String, to: StringBuilder) {
            to.append('"')
            for ((index, sign) in value.withIndex()) when {
                sign == '"' -> to.append("\\\"")
                sign == '\\' -> to.append("\\\\")
                sign == '\n' -> to.append("\\n")
                sign == '\r' -> to.append("\\r")
                sign == '\t' -> to.append("\\t")
                sign == '\b' -> to.append("\\b")
                sign == '\u000C' -> to.append("\\f")
                sign < ' ' || (sign.isHighSurrogate() && value.getOrNull(index + 1)?.isLowSurrogate() != true) ||
                    (sign.isLowSurrogate() && value.getOrNull(index - 1)?.isHighSurrogate() != true) -> to.append("\\u").append(sign.code.toString(16).padStart(4, '0'))
                else -> to.append(sign)
            }
            to.append('"')
        }
    }

    private class Reader(private val text: String) {
        private var place = if (text.startsWith('\uFEFF')) 1 else 0
        private val sign get() = text.getOrNull(place)

        fun read(): Json {
            space()
            if (sign == null) fail(Problem.Kind.EMPTY)
            val made = value(0)
            space()
            if (sign != null) fail(Problem.Kind.MORE_AFTER_END)
            return made
        }

        private fun fail(kind: Problem.Kind, at: Int = place): Nothing {
            val before = text.substring(0, minOf(at, text.length))
            val found = if (at < text.length) String(Character.toChars(text.codePointAt(at))) else ""
            throw Problem(kind, before.count { it == '\n' } + 1, before.length - before.lastIndexOf('\n'), found)
        }

        private fun space() {
            while (sign == ' ' || sign == '\n' || sign == '\r' || sign == '\t') place++
            if (sign == '/' && (text.getOrNull(place + 1) == '/' || text.getOrNull(place + 1) == '*')) fail(Problem.Kind.COMMENT)
        }

        private fun value(depth: Int): Json {
            if (depth > DEEPEST) fail(Problem.Kind.TOO_DEEP)
            return when (sign) {
                null -> fail(Problem.Kind.ENDS_EARLY)
                '{' -> members(depth)
                '[' -> items(depth)
                '"' -> Text(string())
                '\'' -> fail(Problem.Kind.SINGLE_QUOTES)
                '-', in '0'..'9' -> number()
                else -> word("true", Bool(true)) ?: word("false", Bool(false)) ?: word("null", Null) ?: fail(Problem.Kind.UNEXPECTED)
            }
        }

        private fun word(word: String, value: Json): Json? {
            if (!text.startsWith(word, place) || text.getOrNull(place + word.length)?.isLetterOrDigit() == true) return null
            place += word.length
            return value
        }

        private fun members(depth: Int): Json {
            place++
            val members = LinkedHashMap<String, Json>()
            space()
            if (sign == '}') { place++; return Object(members) }
            while (true) {
                when (sign) {
                    '"' -> Unit
                    null -> fail(Problem.Kind.ENDS_EARLY)
                    '\'' -> fail(Problem.Kind.SINGLE_QUOTES)
                    else -> fail(if (sign!!.isLetterOrDigit() || sign == '_' || sign == '$') Problem.Kind.NAME_WITHOUT_QUOTES else Problem.Kind.UNEXPECTED)
                }
                val name = string()
                space()
                if (sign == null) fail(Problem.Kind.ENDS_EARLY)
                if (sign != ':') fail(Problem.Kind.UNEXPECTED)
                place++
                space()
                members[name] = value(depth + 1)
                if (isAtEnd('}')) return Object(members)
            }
        }

        private fun items(depth: Int): Json {
            place++
            val items = mutableListOf<Json>()
            space()
            if (sign == ']') { place++; return Array(items) }
            while (true) {
                items += value(depth + 1)
                if (isAtEnd(']')) return Array(items)
            }
        }

        private fun isAtEnd(end: Char): Boolean {
            space()
            if (sign == end) { place++; return true }
            if (sign == null) fail(Problem.Kind.ENDS_EARLY)
            if (sign != ',') fail(Problem.Kind.UNEXPECTED)
            val comma = place++
            space()
            if (sign == end) fail(Problem.Kind.TRAILING_COMMA, comma)
            return false
        }

        private fun number(): Json {
            val start = place
            fun digits(): Boolean { val from = place; while (sign in '0'..'9') place++; return place > from }
            if (sign == '-') place++
            if (sign == '0') { place++; if (sign in '0'..'9') fail(Problem.Kind.BAD_NUMBER, start) } else if (!digits()) fail(Problem.Kind.BAD_NUMBER, start)
            if (sign == '.') { place++; if (!digits()) fail(Problem.Kind.BAD_NUMBER, start) }
            if (sign == 'e' || sign == 'E') {
                place++
                if (sign == '+' || sign == '-') place++
                if (!digits()) fail(Problem.Kind.BAD_NUMBER, start)
            }
            return Number(text.substring(start, place))
        }

        private operator fun CharRange.contains(sign: Char?) = sign != null && sign in this

        private fun string(): String {
            val start = place++
            val made = StringBuilder()
            while (true) {
                when (val sign = sign) {
                    null -> fail(Problem.Kind.OPEN_TEXT, start)
                    '"' -> { place++; return made.toString() }
                    '\\' -> {
                        val escaped = text.getOrNull(place + 1) ?: fail(Problem.Kind.OPEN_TEXT, start)
                        val plain = "\"\\/bfnrt".indexOf(escaped)
                        if (plain >= 0) {
                            made.append("\"\\/\b\u000C\n\r\t"[plain])
                            place += 2
                        } else {
                            val code = text.substring(minOf(place + 2, text.length), minOf(place + 6, text.length))
                            if (escaped != 'u' || code.length != 4 || !code.all { it.code < 128 && Character.digit(it, 16) >= 0 }) fail(Problem.Kind.BAD_ESCAPE)
                            made.append(code.toInt(16).toChar())
                            place += 6
                        }
                    }
                    '\n', '\r' -> fail(Problem.Kind.LINE_IN_TEXT)
                    else -> { if (sign < ' ') fail(Problem.Kind.UNEXPECTED); made.append(sign); place++ }
                }
            }
        }
    }
}
