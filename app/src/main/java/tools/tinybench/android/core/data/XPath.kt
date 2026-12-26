package tools.tinybench.android.core.data

import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.floor

/** A question to an XML document, in XPath 1.0. Names without a prefix have no namespace, and "d" stands for the first one that is given without a prefix. */
class XPath(expression: String, document: XmlDocument, private val goOn: () -> Unit = {}) {
    /** [at] is where in the expression, from 0. */
    class Problem(val kind: Kind, val at: Int, val part: String = "") : Exception("$kind at $at $part") { enum class Kind { UNEXPECTED, ENDS_EARLY, OPEN_TEXT, UNKNOWN_PREFIX, UNKNOWN_FUNCTION, ARGUMENTS, NOT_NODES, VARIABLE, TOO_DEEP } }

    sealed interface Value {
        class Nodes(val nodes: List<XmlNode>) : Value
        class Number(val value: Double) : Value
        class Text(val value: String) : Value
        class Bool(val value: Boolean) : Value
    }

    // The document. It is an element without a name, so that the root has something around it.

    private val top = XmlElement("")
    private val children = document.children
    private val order = IdentityHashMap<XmlNode, Int>()
    /** Every namespace that has a prefix somewhere. */
    val spaces = LinkedHashMap<String, String>()

    init {
        fun number(node: XmlNode) {
            order[node] = order.size
            if (node is XmlElement) {
                if (order.size % 1000 == 0) goOn()
                for (one in node.attributes) { order[one] = order.size; if (one.name == "xmlns") spaces.putIfAbsent("d", one.value) else if (one.name.startsWith("xmlns:")) spaces.putIfAbsent(one.name.substring(6), one.value) }
                node.children.forEach(::number)
            }
        }
        order[top] = 0
        children.forEach(::number)
        spaces.putIfAbsent("xml", "http://www.w3.org/XML/1998/namespace")
    }

    private fun below(node: XmlNode): List<XmlNode> = if (node === top) children.filter { it !is XmlDoctype } else (node as? XmlElement)?.children ?: emptyList()
    private fun above(node: XmlNode): XmlNode? = if (node === top) null else node.parent ?: top
    private fun isSpaceName(node: XmlNode) = node is XmlAttribute && (node.name == "xmlns" || node.name.startsWith("xmlns:"))
    private fun space(node: XmlNode): String {
        val name = (node as? XmlElement)?.name ?: (node as? XmlAttribute)?.name ?: return ""
        val prefix = name.substringBefore(':', "")
        if (prefix == "xml") return spaces.getValue("xml")
        if (prefix.isEmpty() && node is XmlAttribute) return ""
        val wanted = if (prefix.isEmpty()) "xmlns" else "xmlns:$prefix"
        return generateSequence(if (node is XmlElement) node else node.parent) { it.parent }.firstNotNullOfOrNull { it[wanted] } ?: ""
    }
    private fun nameOf(node: XmlNode) = when (node) { is XmlElement -> node.name; is XmlAttribute -> node.name; is XmlInstruction -> node.target; else -> "" }

    /** The text of a node, as it counts for comparing. */
    fun text(node: XmlNode): String = when (node) {
        is XmlAttribute -> node.value; is XmlText -> node.text; is XmlComment -> node.text; is XmlInstruction -> node.text; is XmlDoctype -> ""
        is XmlElement -> buildString { fun add(node: XmlNode) { if (node is XmlText) append(node.text) else if (node is XmlElement) below(node).forEach(::add) }; add(node) }
    }

    // Reading the expression

    private class Token(val kind: Char, val text: String, val at: Int)
    private enum class Axis(val title: String, val isBack: Boolean = false) {
        CHILD("child"), DESCENDANT("descendant"), PARENT("parent"), ANCESTOR("ancestor", true), FOLLOWING_SIBLING("following-sibling"), PRECEDING_SIBLING("preceding-sibling", true),
        FOLLOWING("following"), PRECEDING("preceding", true), ATTRIBUTE("attribute"), NAMESPACE("namespace"), SELF("self"), DESCENDANT_OR_SELF("descendant-or-self"), ANCESTOR_OR_SELF("ancestor-or-self", true),
    }
    private sealed interface Part {
        class Literal(val value: Value) : Part
        class Sign(val sign: String, val left: Part, val right: Part) : Part
        class Minus(val of: Part) : Part
        class Call(val name: String, val given: List<Part>, val at: Int) : Part
        class Filter(val of: Part, val tests: List<Part>, val at: Int) : Part
        /** From [start], or the root, or where it is. */
        class Path(val start: Part?, val isRoot: Boolean, val steps: List<Step>, val at: Int) : Part
    }
    /** [name] is null for any, and [space] too. */
    private class Step(val axis: Axis, val type: String?, val space: String?, val name: String?, val isAnyName: Boolean, val tests: List<Part>)

    private val expression = Reader(expression).read()

    private inner class Reader(private val text: String) {
        private val tokens = mutableListOf<Token>()
        private var place = 0
        private var depth = 0
        private val now get() = tokens[place]
        private fun fail(kind: Problem.Kind, at: Int, part: String = ""): Nothing = throw Problem(kind, at, part)
        private fun unexpected(): Nothing = if (now.kind == 'e') fail(Problem.Kind.ENDS_EARLY, now.at) else fail(Problem.Kind.UNEXPECTED, now.at, now.text)

        private fun isName(sign: Char?) = sign != null && (sign.isLetterOrDigit() || sign in "_-." || sign.code > 0xB7)
        /** n: name, o: name that is a sign, t: text, 0: number, s: sign, e: end */
        private fun split() {
            var at = 0
            while (true) {
                while (at < text.length && Xml.isSpace(text[at])) at++
                if (at >= text.length) { tokens += Token('e', "", at); return }
                val start = at; val sign = text[at]
                val before = tokens.lastOrNull()
                // After a value, * and the words are signs.
                val isAfterValue = before != null && !(before.kind == 'o' || (before.kind == 's' && before.text !in listOf(")", "]", ".", "..")))
                when {
                    sign == '"' || sign == '\'' -> { val end = text.indexOf(sign, at + 1); if (end < 0) fail(Problem.Kind.OPEN_TEXT, at); at = end + 1; tokens += Token('t', text.substring(start + 1, end), start) }
                    sign in '0'..'9' || (sign == '.' && text.getOrNull(at + 1)?.let { it in '0'..'9' } == true) -> { while (at < text.length && text[at] in '0'..'9') at++; if (text.getOrNull(at) == '.') { at++; while (at < text.length && text[at] in '0'..'9') at++ }; tokens += Token('0', text.substring(start, at), start) }
                    sign.isLetter() || sign == '_' -> {
                        while (isName(text.getOrNull(at))) at++
                        val word = text.substring(start, at)
                        if (isAfterValue && word in listOf("and", "or", "div", "mod")) { tokens += Token('o', word, start); continue }
                        if (text.getOrNull(at) == ':' && text.getOrNull(at + 1).let { it != ':' && (it == '*' || it == '_' || it?.isLetter() == true) }) { at++; if (text[at] == '*') at++ else while (isName(text.getOrNull(at))) at++ }
                        tokens += Token('n', text.substring(start, at), start)
                    }
                    sign == '*' && isAfterValue -> { at++; tokens += Token('o', "*", start) }
                    else -> {
                        val long = listOf("//", "::", "..", "!=", "<=", ">=").firstOrNull { text.startsWith(it, at) }
                        if (sign == '$') fail(Problem.Kind.VARIABLE, at)
                        if (long == null && sign !in "/.@()[],|+-=<>*") fail(Problem.Kind.UNEXPECTED, at, String(Character.toChars(text.codePointAt(at))))
                        at += long?.length ?: 1
                        tokens += Token('s', long ?: "$sign", start)
                    }
                }
            }
        }

        private fun isSign(sign: String) = (now.kind == 's' || now.kind == 'o') && now.text == sign
        private fun eat(sign: String) = isSign(sign).also { if (it) place++ }
        private fun need(sign: String) { if (!eat(sign)) unexpected() }

        fun read(): Part { split(); val made = whole(); if (now.kind != 'e') unexpected(); return made }

        private fun whole(): Part { if (++depth > 100) fail(Problem.Kind.TOO_DEEP, now.at); return level(0).also { depth-- } }
        private val levels = listOf(listOf("or"), listOf("and"), listOf("=", "!="), listOf("<", ">", "<=", ">="), listOf("+", "-"), listOf("*", "div", "mod"))
        private fun level(index: Int): Part {
            if (index == levels.size) { var isMinus = false; while (eat("-")) isMinus = !isMinus; val of = union(); return if (isMinus) Part.Minus(of) else of }
            var left = level(index + 1)
            while (true) { val sign = levels[index].firstOrNull(::isSign) ?: return left; place++; left = Part.Sign(sign, left, level(index + 1)) }
        }
        private fun union(): Part { var left = path(); while (eat("|")) left = Part.Sign("|", left, path()); return left }

        private fun path(): Part {
            val at = now.at
            if (isSign("/") || isSign("//")) {
                val isDeep = now.text == "//"; place++
                if (!isDeep && !isStep()) return Part.Path(null, true, emptyList(), at)
                return Part.Path(null, true, steps(isDeep), at)
            }
            val next = tokens.getOrNull(place + 1)
            val isCall = now.kind == 'n' && next?.kind == 's' && next.text == "(" && now.text !in TYPES
            if (now.kind != 't' && now.kind != '0' && !isSign("(") && !isCall) return Part.Path(null, false, steps(false), at)
            val value: Part = when {
                now.kind == 't' -> Part.Literal(Value.Text(tokens[place++].text))
                now.kind == '0' -> Part.Literal(Value.Number(tokens[place++].text.toDouble()))
                eat("(") -> whole().also { need(")") }
                else -> call()
            }
            val tests = tests()
            val start = if (tests.isEmpty()) value else Part.Filter(value, tests, at)
            if (!isSign("/") && !isSign("//")) return start
            return Part.Path(start, false, steps(tokens[place++].text == "//"), at)
        }

        private fun call(): Part {
            val name = tokens[place++]
            val range = FUNCTIONS[name.text] ?: fail(Problem.Kind.UNKNOWN_FUNCTION, name.at, name.text)
            need("(")
            val given = mutableListOf<Part>()
            if (!eat(")")) while (true) { given += whole(); if (eat(")")) break; need(",") }
            if (given.size !in range) fail(Problem.Kind.ARGUMENTS, name.at, name.text)
            return Part.Call(name.text, given, name.at)
        }

        private fun tests(): List<Part> { val made = mutableListOf<Part>(); while (eat("[")) { made += whole(); need("]") }; return made }
        private fun isStep() = now.kind == 'n' || isSign("*") || isSign("@") || isSign(".") || isSign("..")
        private val everywhere = Step(Axis.DESCENDANT_OR_SELF, "node", null, null, false, emptyList())
        private fun steps(isDeep: Boolean): List<Step> {
            val made = mutableListOf<Step>()
            if (isDeep) made += everywhere
            while (true) { made += step(); if (eat("//")) made += everywhere else if (!eat("/")) return made }
        }
        private fun step(): Step {
            if (eat(".")) return Step(Axis.SELF, "node", null, null, false, emptyList())
            if (eat("..")) return Step(Axis.PARENT, "node", null, null, false, emptyList())
            var axis = Axis.CHILD
            if (eat("@")) axis = Axis.ATTRIBUTE else if (now.kind == 'n' && tokens[place + 1].let { it.kind == 's' && it.text == "::" }) { axis = Axis.entries.firstOrNull { it.title == now.text } ?: unexpected(); place += 2 }
            // After "::" and "@", the star is a name.
            if (isSign("*")) { place++; return Step(axis, null, null, null, true, tests()) }
            if (now.kind != 'n') unexpected()
            val name = tokens[place++]
            if (name.text in TYPES && eat("(")) { val target = if (name.text == "processing-instruction" && now.kind == 't') tokens[place++].text else null; need(")"); return Step(axis, name.text, null, target, false, tests()) }
            val prefix = name.text.substringBefore(':', "")
            val space = if (prefix.isEmpty()) "" else spaces[prefix] ?: fail(Problem.Kind.UNKNOWN_PREFIX, name.at, prefix)
            return Step(axis, null, space, name.text.substringAfter(':').takeIf { it != "*" }, name.text.endsWith(":*"), tests())
        }
    }

    // Answers

    fun find(): Value = value(expression, top, 1, 1).let { if (it is Value.Nodes) Value.Nodes(it.nodes.map { node -> node }) else it }

    private var steps = 0
    private fun nodes(part: Part, node: XmlNode, place: Int, size: Int, at: Int): List<XmlNode> = (value(part, node, place, size) as? Value.Nodes)?.nodes ?: throw Problem(Problem.Kind.NOT_NODES, at)

    private fun value(part: Part, node: XmlNode, place: Int, size: Int): Value = when (part) {
        is Part.Literal -> part.value
        is Part.Minus -> Value.Number(-number(value(part.of, node, place, size)))
        is Part.Sign -> sign(part, node, place, size)
        is Part.Call -> call(part, node, place, size)
        is Part.Filter -> { var left = nodes(part.of, node, place, size, part.at); for (test in part.tests) left = kept(left, test); Value.Nodes(left) }
        is Part.Path -> {
            var now = if (part.start != null) nodes(part.start, node, place, size, part.at) else listOf(if (part.isRoot) top else node)
            for (step in part.steps) {
                val made = ArrayList<XmlNode>()
                for (one in now) { var next = along(step, one); for (test in step.tests) next = kept(next, test); made += next }
                now = if (now.size > 1 || step.axis.isBack) sorted(made) else made
            }
            Value.Nodes(now)
        }
    }

    private fun sorted(nodes: List<XmlNode>): List<XmlNode> {
        if (nodes.size < 2) return nodes
        val numbers = IntArray(nodes.size) { order.getValue(nodes[it]) }
        if ((1 until numbers.size).all { numbers[it] > numbers[it - 1] }) return nodes
        val made = nodes.sortedBy { order.getValue(it) }
        return made.filterIndexed { index, node -> index == 0 || made[index - 1] !== node }
    }

    private fun kept(nodes: List<XmlNode>, test: Part) = nodes.filterIndexed { index, node -> when (val value = value(test, node, index + 1, nodes.size)) { is Value.Number -> value.value == index + 1.0; else -> isTrue(value) } }

    private fun along(step: Step, node: XmlNode): List<XmlNode> {
        if (++steps % 1000 == 0) goOn()
        val made = ArrayList<XmlNode>()
        fun add(one: XmlNode) { if (fits(step, one)) made += one }
        fun deep(one: XmlNode) { for (child in below(one)) { add(child); deep(child) } }
        fun deepBack(one: XmlNode) { for (child in below(one).asReversed()) deepBack(child); add(one) }
        fun besides(isBefore: Boolean): List<XmlNode> { if (node is XmlAttribute) return emptyList(); val all = above(node)?.let(::below) ?: return emptyList(); val at = all.indexOfFirst { it === node }; return if (isBefore) all.subList(0, at).asReversed() else all.subList(at + 1, all.size) }
        when (step.axis) {
            Axis.CHILD -> below(node).forEach(::add)
            Axis.DESCENDANT -> deep(node)
            Axis.DESCENDANT_OR_SELF -> { add(node); deep(node) }
            Axis.SELF -> add(node)
            Axis.PARENT -> above(node)?.let(::add)
            Axis.ANCESTOR -> generateSequence(above(node), ::above).forEach(::add)
            Axis.ANCESTOR_OR_SELF -> generateSequence(node, ::above).forEach(::add)
            Axis.ATTRIBUTE -> (node as? XmlElement)?.attributes?.forEach { if (!isSpaceName(it)) add(it) }
            Axis.NAMESPACE -> Unit
            Axis.FOLLOWING_SIBLING -> besides(false).forEach(::add)
            Axis.PRECEDING_SIBLING -> besides(true).forEach(::add)
            Axis.FOLLOWING, Axis.PRECEDING -> {
                val isBefore = step.axis == Axis.PRECEDING
                if (node is XmlAttribute && !isBefore) deep(node.parent!!)
                var one: XmlNode? = if (node is XmlAttribute) node.parent else node
                while (one != null && one !== top) {
                    val around = below(above(one)!!); val at = around.indexOfFirst { it === one }
                    if (isBefore) for (other in around.subList(0, at).asReversed()) deepBack(other) else for (other in around.subList(at + 1, around.size)) { add(other); deep(other) }
                    one = above(one)
                }
            }
        }
        return made
    }

    private fun fits(step: Step, node: XmlNode): Boolean {
        when (step.type) {
            "node" -> return true
            "text" -> return node is XmlText
            "comment" -> return node is XmlComment
            "processing-instruction" -> return node is XmlInstruction && (step.name == null || step.name == node.target)
        }
        if (node === top || (if (step.axis == Axis.ATTRIBUTE) node !is XmlAttribute else node !is XmlElement)) return false
        if (step.isAnyName && step.space == null) return true
        return (step.isAnyName || nameOf(node).substringAfter(':') == step.name) && space(node) == step.space
    }

    private fun words(value: Value): String = when (value) { is Value.Text -> value.value; is Value.Bool -> "${value.value}"; is Value.Number -> written(value.value); is Value.Nodes -> value.nodes.firstOrNull()?.let(::text) ?: "" }
    private fun number(text: String): Double = text.trim(Xml::isSpace).let { if (NUMBER.matches(it)) it.toDouble() else Double.NaN }
    private fun number(value: Value): Double = when (value) { is Value.Number -> value.value; is Value.Bool -> if (value.value) 1.0 else 0.0; else -> number(words(value)) }
    private fun isTrue(value: Value) = when (value) { is Value.Bool -> value.value; is Value.Number -> value.value != 0.0 && !value.value.isNaN(); is Value.Text -> value.value.isNotEmpty(); is Value.Nodes -> value.nodes.isNotEmpty() }

    private fun sign(part: Part.Sign, node: XmlNode, place: Int, size: Int): Value {
        fun left() = value(part.left, node, place, size)
        fun right() = value(part.right, node, place, size)
        return when (part.sign) {
            "or" -> Value.Bool(isTrue(left()) || isTrue(right()))
            "and" -> Value.Bool(isTrue(left()) && isTrue(right()))
            "|" -> { val a = left() as? Value.Nodes; val b = right() as? Value.Nodes; if (a == null || b == null) throw Problem(Problem.Kind.NOT_NODES, 0); Value.Nodes(sorted(a.nodes + b.nodes)) }
            "+" -> Value.Number(number(left()) + number(right())); "-" -> Value.Number(number(left()) - number(right())); "*" -> Value.Number(number(left()) * number(right()))
            "div" -> Value.Number(number(left()) / number(right())); "mod" -> Value.Number(number(left()) % number(right()))
            else -> Value.Bool(compares(part.sign, left(), right()))
        }
    }

    private fun compares(sign: String, a: Value, b: Value): Boolean {
        fun numbers(x: Double, y: Double) = when (sign) { "=" -> x == y; "!=" -> x != y; "<" -> x < y; "<=" -> x <= y; ">" -> x > y; else -> x >= y }
        val isEqual = sign == "=" || sign == "!="
        if (a is Value.Nodes && b is Value.Bool || a is Value.Bool && b is Value.Nodes) return numbers(if (isTrue(a)) 1.0 else 0.0, if (isTrue(b)) 1.0 else 0.0)
        if (a is Value.Nodes && b is Value.Nodes) {
            val others = b.nodes.map(::text)
            if (sign == "=") { val known = others.toHashSet(); return a.nodes.any { text(it) in known } }
            if (sign == "!=") return a.nodes.any { one -> val own = text(one); others.any { it != own } }
            val known = others.map(::number)
            return a.nodes.any { one -> val own = number(text(one)); known.any { numbers(own, it) } }
        }
        if (a is Value.Nodes) return a.nodes.any { compares(sign, Value.Text(text(it)), b) }
        if (b is Value.Nodes) return b.nodes.any { compares(sign, a, Value.Text(text(it))) }
        if (isEqual && (a is Value.Bool || b is Value.Bool)) return (isTrue(a) == isTrue(b)) == (sign == "=")
        if (isEqual && a is Value.Text && b is Value.Text) return (a.value == b.value) == (sign == "=")
        return numbers(number(a), number(b))
    }

    private fun call(part: Part.Call, node: XmlNode, place: Int, size: Int): Value {
        fun given(index: Int) = value(part.given[index], node, place, size)
        fun words(index: Int = 0) = if (index in part.given.indices) words(given(index)) else text(node)
        fun numbers(index: Int = 0) = if (index in part.given.indices) number(given(index)) else number(text(node))
        fun one() = if (part.given.isEmpty()) node else nodes(part.given[0], node, place, size, part.at).firstOrNull()
        return when (part.name) {
            "last" -> Value.Number(size.toDouble())
            "position" -> Value.Number(place.toDouble())
            "count" -> Value.Number(nodes(part.given[0], node, place, size, part.at).size.toDouble())
            "sum" -> Value.Number(nodes(part.given[0], node, place, size, part.at).sumOf { number(text(it)) })
            "id" -> { val wanted = given(0).let { if (it is Value.Nodes) it.nodes.flatMap { one -> text(one).split(' ') } else words(it).split(' ') }.toSet(); Value.Nodes(children.filterIsInstance<XmlElement>().flatMap { it.all() }.filter { it["xml:id"]?.let { id -> id in wanted } == true }) }
            "local-name" -> Value.Text(one()?.let { nameOf(it).substringAfter(':') } ?: "")
            "name" -> Value.Text(one()?.let(::nameOf) ?: "")
            "namespace-uri" -> Value.Text(one()?.let(::space) ?: "")
            "string" -> Value.Text(words())
            "concat" -> Value.Text(part.given.indices.joinToString("") { words(it) })
            "starts-with" -> Value.Bool(words(0).startsWith(words(1)))
            "contains" -> Value.Bool(words(1) in words(0))
            "substring-before" -> Value.Text(words(0).substringBefore(words(1), ""))
            "substring-after" -> Value.Text(words(0).substringAfter(words(1), ""))
            "substring" -> {
                val text = words(0); val signs = text.codePoints().toArray()
                val from = rounded(numbers(1)); val until = if (part.given.size > 2) from + rounded(numbers(2)) else Double.POSITIVE_INFINITY
                Value.Text(signs.filterIndexed { index, _ -> index + 1 >= from && index + 1 < until }.joinToString("") { String(Character.toChars(it)) })
            }
            "string-length" -> Value.Number(words().let { it.codePointCount(0, it.length) }.toDouble())
            "normalize-space" -> Value.Text(words().split(' ', '\n', '\t', '\r').filter { it.isNotEmpty() }.joinToString(" "))
            "translate" -> { val from = words(1); val to = words(2); Value.Text(words(0).mapNotNull { sign -> val at = from.indexOf(sign); if (at < 0) sign else to.getOrNull(at) }.joinToString("")) }
            "boolean" -> Value.Bool(isTrue(given(0)))
            "not" -> Value.Bool(!isTrue(given(0)))
            "true" -> Value.Bool(true)
            "false" -> Value.Bool(false)
            "lang" -> { val wanted = words(0).lowercase(); val own = generateSequence(node as? XmlElement ?: node.parent) { it.parent }.firstNotNullOfOrNull { it["xml:lang"] }?.lowercase(); Value.Bool(own == wanted || own?.startsWith("$wanted-") == true) }
            "number" -> Value.Number(numbers())
            "floor" -> Value.Number(floor(numbers()))
            "ceiling" -> Value.Number(ceil(numbers()))
            else -> Value.Number(rounded(numbers()))
        }
    }
    private fun rounded(value: Double) = if (value.isNaN() || value.isInfinite()) value else floor(value + 0.5)

    /** "/catalog/book[2]/@id" */
    fun path(node: XmlNode): String {
        if (node === top) return "/"
        return generateSequence(node) { above(it)?.takeIf { up -> up !== top } }.map { one ->
            when (one) {
                is XmlAttribute -> "@${one.name}"; is XmlText -> "text()"; is XmlComment -> "comment()"; is XmlInstruction -> "processing-instruction()"; is XmlDoctype -> ""
                is XmlElement -> { val same = below(above(one)!!).filter { it is XmlElement && it.name == one.name }; if (same.size > 1) "${one.name}[${same.indexOfFirst { it === one } + 1}]" else one.name }
            }
        }.toList().asReversed().joinToString("/", "/")
    }
    fun isWhole(node: XmlNode) = node === top

    companion object {
        private val NUMBER = Regex("-?([0-9]+(\\.[0-9]*)?|\\.[0-9]+)")
        private val TYPES = setOf("node", "text", "comment", "processing-instruction")
        private val FUNCTIONS = mapOf(
            "last" to 0..0, "position" to 0..0, "count" to 1..1, "id" to 1..1, "local-name" to 0..1, "namespace-uri" to 0..1, "name" to 0..1, "string" to 0..1, "concat" to 2..99, "starts-with" to 2..2, "contains" to 2..2,
            "substring-before" to 2..2, "substring-after" to 2..2, "substring" to 2..3, "string-length" to 0..1, "normalize-space" to 0..1, "translate" to 3..3, "boolean" to 1..1, "not" to 1..1, "true" to 0..0, "false" to 0..0,
            "lang" to 1..1, "number" to 0..1, "sum" to 1..1, "floor" to 1..1, "ceiling" to 1..1, "round" to 1..1,
        )
        fun written(value: Double) = if (value.isNaN()) "NaN" else if (value.isInfinite()) (if (value < 0) "-Infinity" else "Infinity") else if (value == 0.0) "0" else java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
    }
}
