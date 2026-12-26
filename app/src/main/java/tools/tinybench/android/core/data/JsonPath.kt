package tools.tinybench.android.core.data

import java.util.IdentityHashMap
import tools.tinybench.android.core.pattern.Pattern
import tools.tinybench.android.core.pattern.PatternProblem

/** A question to a JSON document, as RFC 9535 writes it. The parts are those of the website's. */
class JsonPath(query: String) {
    /** [at] is where in the query, from 0. */
    class Problem(val kind: Kind, val at: Int, val part: String = "") : Exception("$kind at $at $part") {
        enum class Kind {
            NO_START, SPACE_AT_START, SPACE_AT_END, UNEXPECTED, EXPECTED, NAME_AFTER_DOT, NO_SELECTOR, BAD_INDEX, OPEN_TEXT, BAD_ESCAPE, LINE_IN_TEXT, NOT_COMPARISON, NOT_LITERAL, RETURNS_VALUE, LONE_LITERAL,
            NOT_SINGULAR, IS_TEST, BAD_NUMBER, UNKNOWN_FUNCTION, TAKES_QUERY, ARGUMENTS, ENDS_EARLY, TOO_DEEP,
        }
    }

    /** [path] has a name or a number for each step. */
    class Match(val value: Json, private val parent: Match? = null, private val step: Any? = null) {
        val path: List<Any> get() = generateSequence(this) { it.parent }.mapNotNull { it.step }.toList().asReversed()
        /** "$['store']['book'][0]" */
        val written get() = "$" + path.joinToString("") { if (it is Int) "[$it]" else "['${escaped(it as String)}']" }
    }

    private sealed interface Selector {
        class Name(val name: String) : Selector
        object All : Selector
        class Index(val index: Long) : Selector
        class Slice(val start: Long?, val end: Long?, val step: Long?) : Selector
        class Filter(val test: Test) : Selector
    }
    private class Segment(val isDeep: Boolean, val selectors: List<Selector>)
    private class Query(val isRoot: Boolean, val segments: List<Segment>) { val isSingular get() = segments.all { !it.isDeep && it.selectors.size == 1 && (it.selectors[0] is Selector.Name || it.selectors[0] is Selector.Index) } }
    private enum class Function(val takes: List<Boolean>, val isTest: Boolean) { LENGTH(listOf(false), false), COUNT(listOf(true), false), MATCH(listOf(false, false), true), SEARCH(listOf(false, false), true), VALUE(listOf(true), false); val title get() = name.lowercase() }
    private sealed interface Value {
        class Literal(val value: Json) : Value
        class Found(val query: Query) : Value
        class Call(val function: Function, val arguments: List<Value>) : Value
    }
    private sealed interface Test {
        class Any(val tests: List<Test>) : Test
        class All(val tests: List<Test>) : Test
        class Not(val test: Test) : Test
        class Compare(val sign: String, val left: Value, val right: Value) : Test
        class Exists(val query: Query) : Test
        class Calls(val call: Value.Call) : Test
    }

    private val query = Reader(query).read()

    /** [goOn] is called often, and stops the search by throwing. */
    fun find(document: Json, goOn: () -> Unit = {}): List<Match> = Run(document, goOn).find(query, document)

    private class Reader(private val text: String) {
        private var place = 0
        private var depth = 0
        private val sign get() = text.getOrNull(place)
        private fun fail(kind: Problem.Kind, at: Int = place, part: String = ""): Nothing = throw Problem(kind, at, part)
        private fun eat(words: String) = text.startsWith(words, place).also { if (it) place += words.length }
        private fun isSpace(sign: Char?) = sign == ' ' || sign == '\t' || sign == '\n' || sign == '\r'
        private fun space() { while (isSpace(sign)) place++ }
        private fun expect(sign: String, words: String = "“$sign”") { if (!eat(sign)) fail(Problem.Kind.EXPECTED, part = words) }
        private fun found(regex: Regex) = regex.matchAt(text, place)?.value

        fun read(): Query {
            if (!eat("$")) fail(if (isSpace(sign)) Problem.Kind.SPACE_AT_START else Problem.Kind.NO_START)
            val query = segments(true)
            if (place < text.length) { if (text.substring(place).all(::isSpace)) fail(Problem.Kind.SPACE_AT_END) else fail(Problem.Kind.UNEXPECTED, part = "$sign") }
            return query
        }

        private fun segments(isRoot: Boolean): Query {
            val made = mutableListOf<Segment>()
            while (true) {
                val before = place
                space()
                made += when {
                    eat("..") -> Segment(true, afterDot(true))
                    eat(".") -> Segment(false, afterDot(false))
                    sign == '[' -> Segment(false, bracket())
                    else -> { place = before; return Query(isRoot, made) }
                }
            }
        }

        private fun afterDot(isDeep: Boolean): List<Selector> {
            if (eat("*")) return listOf(Selector.All)
            if (isDeep && sign == '[') return bracket()
            val name = found(NAME) ?: fail(Problem.Kind.NAME_AFTER_DOT)
            place += name.length
            return listOf(Selector.Name(name))
        }

        private fun bracket(): List<Selector> {
            expect("[")
            val made = mutableListOf<Selector>()
            while (true) {
                space()
                made += selector()
                space()
                if (eat("]")) return made
                expect(",", "“,” or “]”")
            }
        }

        private fun selector(): Selector {
            if (sign == '\'' || sign == '"') return Selector.Name(string())
            if (eat("*")) return Selector.All
            if (eat("?")) { space(); return Selector.Filter(any()) }
            val start = index()
            space()
            if (sign != ':') return Selector.Index(start ?: fail(Problem.Kind.NO_SELECTOR))
            place++; space()
            val end = index()
            space()
            val step = if (eat(":")) { space(); index() } else null
            return Selector.Slice(start, end, step)
        }

        private fun index(): Long? {
            val written = found(INDEX)
            if (written == null || (written == "0" && text.getOrNull(place + 1) in '0'..'9')) { if (found(BAD_INDEX) != null) fail(Problem.Kind.BAD_INDEX); return null }
            val value = written.toLongOrNull()?.takeIf { it in -MOST..MOST } ?: fail(Problem.Kind.BAD_INDEX)
            place += written.length
            return value
        }
        private operator fun CharRange.contains(sign: Char?) = sign != null && sign in this

        private fun string(): String {
            val quote = sign; val start = place++
            val made = StringBuilder()
            while (true) {
                val sign = sign ?: fail(Problem.Kind.OPEN_TEXT, start)
                place++
                when {
                    sign == quote -> return made.toString()
                    sign == '\\' -> {
                        val escaped = this.sign ?: fail(Problem.Kind.OPEN_TEXT, start)
                        place++
                        val plain = "bfnrt/\\".indexOf(escaped)
                        if (plain >= 0) made.append("\b\u000C\n\r\t/\\"[plain])
                        else if (escaped == quote) made.append(quote)
                        else if (escaped == 'u') {
                            val high = hex()
                            made.append(high)
                            if (high.isLowSurrogate()) fail(Problem.Kind.BAD_ESCAPE)
                            if (high.isHighSurrogate()) { if (!eat("\\u")) fail(Problem.Kind.BAD_ESCAPE); val low = hex(); if (!low.isLowSurrogate()) fail(Problem.Kind.BAD_ESCAPE); made.append(low) }
                        } else fail(Problem.Kind.BAD_ESCAPE, place - 2)
                    }
                    sign < ' ' -> fail(Problem.Kind.LINE_IN_TEXT, place - 1)
                    else -> made.append(sign)
                }
            }
        }
        private fun hex(): Char { val code = found(HEX) ?: fail(Problem.Kind.BAD_ESCAPE); place += 4; return code.toInt(16).toChar() }

        private fun any(): Test = joined("||", ::all) { Test.Any(it) }
        private fun all(): Test = joined("&&", ::basic) { Test.All(it) }
        private fun joined(sign: String, next: () -> Test, make: (List<Test>) -> Test): Test {
            val made = mutableListOf(next())
            while (true) {
                val before = place
                space()
                if (eat(sign)) { space(); made += next() } else { place = before; return made.singleOrNull() ?: make(made) }
            }
        }

        private fun group(): Test {
            if (++depth > 100) fail(Problem.Kind.TOO_DEEP)
            space(); val made = any(); space(); expect(")")
            depth--
            return made
        }

        private fun basic(): Test {
            val at = place
            if (eat("!")) {
                space()
                if (eat("(")) return Test.Not(group())
                val value = value()
                if (value is Value.Literal) fail(Problem.Kind.NOT_LITERAL, at)
                val before = place
                space()
                if (found(COMPARES) != null) fail(Problem.Kind.NOT_COMPARISON, at)
                place = before
                return Test.Not(test(value, at))
            }
            if (eat("(")) return group()
            val left = value()
            val before = place
            space()
            val sign = found(COMPARES) ?: run { place = before; return test(left, at) }
            place += sign.length
            space()
            val rightAt = place
            val right = value()
            return Test.Compare(sign, comparable(left, at), comparable(right, rightAt))
        }

        private fun test(value: Value, at: Int): Test = when (value) {
            is Value.Found -> Test.Exists(value.query)
            is Value.Call -> if (value.function.isTest) Test.Calls(value) else fail(Problem.Kind.RETURNS_VALUE, at, value.function.title)
            is Value.Literal -> fail(Problem.Kind.LONE_LITERAL, at)
        }

        private fun comparable(value: Value, at: Int): Value {
            if (value is Value.Found && !value.query.isSingular) fail(Problem.Kind.NOT_SINGULAR, at)
            if (value is Value.Call && value.function.isTest) fail(Problem.Kind.IS_TEST, at, value.function.title)
            return value
        }

        private fun value(): Value {
            val sign = sign ?: fail(Problem.Kind.ENDS_EARLY)
            if (sign == '@' || sign == '$') {
                if (++depth > 100) fail(Problem.Kind.TOO_DEEP)
                place++
                return Value.Found(segments(sign == '$')).also { depth-- }
            }
            if (sign == '\'' || sign == '"') return Value.Literal(Json.Text(string()))
            if (sign == '-' || sign in '0'..'9') {
                if (found(LEADING_ZERO) != null) fail(Problem.Kind.BAD_NUMBER)
                val number = found(NUMBER) ?: fail(Problem.Kind.UNEXPECTED, part = "$sign")
                place += number.length
                return Value.Literal(Json.Number(number))
            }
            val word = found(WORD)
            if (word != null && text.getOrNull(place + word.length) == '(') {
                val at = place
                val function = Function.entries.firstOrNull { it.title == word } ?: fail(Problem.Kind.UNKNOWN_FUNCTION, part = word)
                place += word.length + 1
                val arguments = mutableListOf<Value>()
                space()
                if (!eat(")")) while (true) {
                    space()
                    val from = place
                    val takesQuery = function.takes.getOrNull(arguments.size)
                    val one = value()
                    arguments += when (takesQuery) {
                        null -> fail(Problem.Kind.ARGUMENTS, from, function.title)
                        true -> one as? Value.Found ?: fail(Problem.Kind.TAKES_QUERY, from, function.title)
                        false -> comparable(one, from)
                    }
                    space()
                    if (eat(")")) break
                    expect(",", "“,” or “)”")
                }
                if (arguments.size != function.takes.size) fail(Problem.Kind.ARGUMENTS, at, function.title)
                return Value.Call(function, arguments)
            }
            val literal = when (word) { "true" -> Json.Bool(true); "false" -> Json.Bool(false); "null" -> Json.Null; else -> fail(Problem.Kind.UNEXPECTED, part = "$sign") }
            place += word.length
            return Value.Literal(literal)
        }
    }

    private class Run(private val root: Json, private val goOn: () -> Unit) {
        private var steps = 0
        private val patterns = HashMap<Pair<String, Boolean>, Pattern?>()
        /** What a query for the whole document finds is the same for each item. */
        private val known = IdentityHashMap<Query, List<Match>>()

        fun find(query: Query, current: Json): List<Match> = if (query.isRoot) known.getOrPut(query) { search(query, root) } else search(query, current)

        private fun search(query: Query, from: Json): List<Match> {
            var nodes = listOf(Match(from))
            for (segment in query.segments) {
                val next = ArrayList<Match>()
                for (node in nodes) {
                    if (!segment.isDeep) for (selector in segment.selectors) select(selector, node, next)
                    else each(node) { below -> for (selector in segment.selectors) select(selector, below, next) }
                }
                nodes = next
            }
            return nodes
        }

        private fun each(node: Match, use: (Match) -> Unit) { use(node); for (child in children(node)) each(child, use) }

        private fun children(node: Match): List<Match> {
            if (++steps % 1000 == 0) goOn()
            return when (val value = node.value) {
                is Json.Array -> value.items.mapIndexed { index, it -> Match(it, node, index) }
                is Json.Object -> value.members.map { (name, it) -> Match(it, node, name) }
                else -> emptyList()
            }
        }

        private fun select(selector: Selector, node: Match, to: MutableList<Match>) {
            val items = (node.value as? Json.Array)?.items
            when (selector) {
                is Selector.Name -> node.value[selector.name]?.let { to += Match(it, node, selector.name) }
                is Selector.All -> to += children(node)
                is Selector.Index -> if (items != null) {
                    val index = if (selector.index < 0) items.size + selector.index else selector.index
                    if (index in items.indices) to += Match(items[index.toInt()], node, index.toInt())
                }
                is Selector.Slice -> if (items != null) {
                    val size = items.size.toLong(); val step = selector.step ?: 1
                    fun place(index: Long) = if (index >= 0) index else size + index
                    if (step > 0) {
                        var at = place(selector.start ?: 0).coerceIn(0, size); val end = place(selector.end ?: size).coerceIn(0, size)
                        while (at < end) { to += Match(items[at.toInt()], node, at.toInt()); at += step }
                    } else if (step < 0) {
                        var at = place(selector.start ?: (size - 1)).coerceIn(-1, maxOf(size - 1, -1)); val end = place(selector.end ?: (-size - 1)).coerceIn(-1, maxOf(size - 1, -1))
                        while (at > end) { to += Match(items[at.toInt()], node, at.toInt()); at += step }
                    }
                }
                is Selector.Filter -> for (child in children(node)) if (passes(selector.test, child.value)) to += child
            }
        }

        private fun passes(test: Test, current: Json): Boolean = when (test) {
            is Test.Any -> test.tests.any { passes(it, current) }
            is Test.All -> test.tests.all { passes(it, current) }
            is Test.Not -> !passes(test.test, current)
            is Test.Exists -> find(test.query, current).isNotEmpty()
            is Test.Calls -> matches(test.call, current)
            is Test.Compare -> {
                val left = value(test.left, current); val right = value(test.right, current)
                when (test.sign) {
                    "==" -> isSame(left, right); "!=" -> !isSame(left, right)
                    "<" -> isLess(left, right); "<=" -> isLess(left, right) || isSame(left, right)
                    ">" -> isLess(right, left); else -> isLess(right, left) || isSame(left, right)
                }
            }
        }

        /** Null is nothing at all, and not JSON's null. */
        private fun value(of: Value, current: Json): Json? = when (of) {
            is Value.Literal -> of.value
            is Value.Found -> find(of.query, current).singleOrNull()?.value
            is Value.Call -> when (of.function) {
                Function.LENGTH -> when (val it = value(of.arguments[0], current)) {
                    is Json.Text -> it.value.codePointCount(0, it.value.length); is Json.Array -> it.items.size; is Json.Object -> it.members.size; else -> null
                }?.let { Json.Number("$it") }
                Function.COUNT -> Json.Number("${find((of.arguments[0] as Value.Found).query, current).size}")
                Function.VALUE -> value(of.arguments[0], current)
                else -> null
            }
        }

        private fun matches(call: Value.Call, current: Json): Boolean {
            val text = value(call.arguments[0], current)?.text ?: return false
            val source = value(call.arguments[1], current)?.text ?: return false
            val isWhole = call.function == Function.MATCH
            val pattern = patterns.getOrPut(source to isWhole) { try { Pattern(simple(source).let { if (isWhole) "^(?:$it)$" else it }) } catch (_: PatternProblem) { null } } ?: return false
            return try { pattern.Run(text, goOn).find(0) != null } catch (_: PatternProblem) { false }
        }

        private fun isSame(one: Json?, other: Json?) = if (one == null || other == null) one == null && other == null else one.isSame(other)
        private fun isLess(one: Json?, other: Json?) = when {
            one is Json.Number && other is Json.Number -> one.exact < other.exact
            one is Json.Text && other is Json.Text -> {
                val a = one.value.codePoints().toArray(); val b = other.value.codePoints().toArray()
                val at = (0 until minOf(a.size, b.size)).firstOrNull { a[it] != b[it] }
                if (at != null) a[at] < b[at] else a.size < b.size
            }
            else -> false
        }

        /** In these patterns, a dot is any sign but a line end. */
        private fun simple(source: String) = buildString {
            var isInSet = false; var at = 0
            while (at < source.length) {
                val sign = source[at++]
                when {
                    sign == '\\' -> { append(sign); source.getOrNull(at++)?.let(::append) }
                    sign == '.' && !isInSet -> append("[^\\n\\r]")
                    else -> { if (sign == '[') isInSet = true else if (sign == ']') isInSet = false; append(sign) }
                }
            }
        }
    }

    private companion object {
        const val MOST = (1L shl 53) - 1
        val NAME = Regex("[A-Za-z_\\u0080-\\uffff][A-Za-z0-9_\\u0080-\\uffff]*")
        val INDEX = Regex("0|-?[1-9][0-9]*")
        val BAD_INDEX = Regex("-?0[0-9]|-0")
        val HEX = Regex("[0-9a-fA-F]{4}")
        val COMPARES = Regex("==|!=|<=|>=|<|>")
        val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][-+]?[0-9]+)?")
        val LEADING_ZERO = Regex("-?0[0-9]")
        val WORD = Regex("[a-z][a-z0-9_]*")
        fun escaped(name: String) = buildString {
            for (sign in name) {
                val at = "\b\u000C\n\r\t'\\".indexOf(sign)
                if (at >= 0) append('\\').append("bfnrt'\\"[at]) else if (sign < ' ') append("\\u").append(sign.code.toString(16).padStart(4, '0')) else append(sign)
            }
        }
    }
}
