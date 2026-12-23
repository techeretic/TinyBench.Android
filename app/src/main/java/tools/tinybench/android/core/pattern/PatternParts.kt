package tools.tinybench.android.core.pattern

/** A pattern as it was read. */
internal sealed interface Part {
    data class One(val point: Int, val ignoresCase: Boolean) : Part
    data class Some(val set: CharSet) : Part
    data class Row(val parts: List<Part>) : Part
    data class Either(val parts: List<Part>) : Part
    data class Group(val number: Int, val part: Part) : Part
    /** [groups] are those inside it, from the first up to but not including the last: they forget what they found each time round. */
    data class Repeat(val part: Part, val least: Int, val most: Int, val isGreedy: Boolean, val groups: IntRange) : Part
    data class Look(val part: Part, val isAhead: Boolean, val isNot: Boolean) : Part
    data class Again(val groups: List<Int>, val ignoresCase: Boolean) : Part
    data class Edge(val isNot: Boolean) : Part
    data class Start(val eachLine: Boolean) : Part
    data class End(val eachLine: Boolean) : Part
}

/** Reads a pattern by the rules of JavaScript. [isStrict] is with its "u" flag, where a sign without a meaning is a mistake. */
internal class PatternReader(source: String, private val isStrict: Boolean, ignoresCase: Boolean, eachLine: Boolean, dotIsAll: Boolean) {
    private data class Flags(val ignoresCase: Boolean, val eachLine: Boolean, val dotIsAll: Boolean)

    private val signs: IntArray = if (isStrict) source.codePoints().toArray() else IntArray(source.length) { source[it].code }
    private var place = 0
    private var flags = Flags(ignoresCase, eachLine, dotIsAll)
    /** Of each group, if it has one. The first is the whole match. */
    val names = mutableListOf<String?>(null)
    private var groups = 1
    /** The choices ("|") around each named group, as the number of the list and of the choice in it. */
    private val path = mutableListOf<Pair<Int, Int>>()
    private val paths = HashMap<Int, List<Pair<Int, Int>>>()
    private var lists = 0

    fun read(): Part {
        outline()
        val made = choices()
        if (place < signs.size) throw PatternProblem(PatternProblem.Kind.STRAY_CLOSING)
        return made
    }

    /** The groups, found before the rest is read, as a pattern can point to one that comes later. */
    private fun outline() {
        var isInSet = false
        var at = 0
        while (at < signs.size) {
            when (signs[at]) {
                '\\'.code -> at++
                '['.code -> isInSet = true
                ']'.code -> isInSet = false
                '('.code -> if (!isInSet) {
                    if (signs.getOrNull(at + 1) != '?'.code) names += null
                    else if (signs.getOrNull(at + 2) == '<'.code && signs.getOrNull(at + 3) != '='.code && signs.getOrNull(at + 3) != '!'.code) names += name(at + 3)
                }
            }
            at++
        }
    }

    private fun name(at: Int): String? {
        val end = (at until signs.size).firstOrNull { signs[it] == '>'.code } ?: return null
        if (end == at || !Letters.startsName(signs[at]) || !(at until end).all { Letters.isInName(signs[it]) }) return null
        return string(at, end)
    }

    private fun string(from: Int, to: Int) = buildString { for (at in from until minOf(to, signs.size)) appendCodePoint(signs[at]) }
    private fun fail(kind: PatternProblem.Kind, part: String = ""): Nothing = throw PatternProblem(kind, part)
    private val next get() = if (place < signs.size) signs[place].let { if (it < 0xFFFF) it.toChar() else '\uFFFF' } else null
    private fun follows(words: String) = words.indices.all { signs.getOrNull(place + it) == words[it].code }
    private fun skip(words: String) = follows(words).also { if (it) place += words.length }
    private fun digits(): String {
        val start = place
        while (place < signs.size && signs[place] in 48..57) place++
        return string(start, place)
    }

    private fun choices(): Part {
        val list = lists++
        var choice = 0
        path += list to choice
        val all = mutableListOf<Part>()
        var row = mutableListOf<Part>()
        while (place < signs.size && signs[place] != ')'.code) {
            if (skip("|")) {
                all += Part.Row(row)
                row = mutableListOf()
                path[path.lastIndex] = list to ++choice
            } else {
                row += term()
            }
        }
        path.removeAt(path.lastIndex)
        all += Part.Row(row)
        return all.singleOrNull() ?: Part.Either(all)
    }

    private fun term(): Part {
        val before = groups
        val point = signs[place++]
        var canRepeat = true
        val made: Part = when (if (point < 128) point.toChar() else 'a') {
            '^' -> Part.Start(flags.eachLine).also { canRepeat = false }
            '$' -> Part.End(flags.eachLine).also { canRepeat = false }
            '.' -> Part.Some(if (flags.dotIsAll) CharSet(intArrayOf(), emptyList(), true, false) else CharSet(intArrayOf(), listOf(Letters::isLineEnd), true, false))
            '[' -> set()
            '\\' -> escape().also { canRepeat = it !is Part.Edge }
            '(' -> group().also { canRepeat = it !is Part.Look || (!isStrict && it.isAhead) }
            '*', '+', '?' -> fail(PatternProblem.Kind.NOTHING_TO_REPEAT, point.toChar().toString())
            '{' -> {
                if (isStrict) fail(PatternProblem.Kind.BARE_SIGN, "{")
                val start = --place
                if (times() != null) fail(PatternProblem.Kind.NOTHING_TO_REPEAT, string(start, place))
                place = start + 1
                one(point)
            }
            '}', ']' -> if (isStrict) fail(PatternProblem.Kind.BARE_SIGN, point.toChar().toString()) else one(point)
            else -> one(point)
        }
        val end = place
        val (least, most) = times() ?: return made
        val isGreedy = !skip("?")
        if (!canRepeat) fail(PatternProblem.Kind.NOTHING_TO_REPEAT, string(end, place))
        return Part.Repeat(made, least, most, isGreedy, before until groups)
    }

    private fun one(point: Int) = Part.One(if (flags.ignoresCase) Letters.fold(point) else point, flags.ignoresCase)

    private fun times(): Pair<Int, Int>? {
        if (skip("*")) return 0 to Int.MAX_VALUE
        if (skip("+")) return 1 to Int.MAX_VALUE
        if (skip("?")) return 0 to 1
        val start = place
        if (!skip("{")) return null
        val least = digits()
        val hasMost = skip(",")
        val most = if (hasMost) digits() else least
        if (least.isEmpty() || !skip("}")) {
            if (isStrict) fail(PatternProblem.Kind.BARE_SIGN, "{")
            place = start
            return null
        }
        val low = least.toLongOrNull()?.coerceAtMost(Int.MAX_VALUE.toLong()) ?: Int.MAX_VALUE.toLong()
        val high = if (most.isEmpty()) Int.MAX_VALUE.toLong() else most.toLongOrNull()?.coerceAtMost(Int.MAX_VALUE.toLong()) ?: Int.MAX_VALUE.toLong()
        if (high < low) fail(PatternProblem.Kind.BACKWARDS)
        return low.toInt() to high.toInt()
    }

    private fun inside(): Part {
        val before = flags
        val made = choices()
        flags = before
        if (!skip(")")) fail(PatternProblem.Kind.OPEN_GROUP)
        return made
    }

    private fun group(): Part {
        val start = place - 1
        if (skip("?:")) return inside()
        if (skip("?=")) return Part.Look(inside(), isAhead = true, isNot = false)
        if (skip("?!")) return Part.Look(inside(), isAhead = true, isNot = true)
        if (skip("?<=")) return Part.Look(inside(), isAhead = false, isNot = false)
        if (skip("?<!")) return Part.Look(inside(), isAhead = false, isNot = true)
        if (skip("?<")) {
            val name = name(place) ?: fail(PatternProblem.Kind.BAD_NAME)
            place += name.codePointCount(0, name.length).let { if (isStrict) it else name.length } + 1
            // Two groups can have one name if only one of them can match.
            for ((other, way) in paths) if (names[other] == name && !areApart(way, path)) fail(PatternProblem.Kind.SAME_NAME, name)
            paths[groups] = path.toList()
        } else if (follows("?")) {
            return switched(start)
        }
        val number = groups++
        return Part.Group(number, inside())
    }

    private fun areApart(one: List<Pair<Int, Int>>, other: List<Pair<Int, Int>>) =
        one.zip(other).firstOrNull { it.first != it.second }?.let { it.first.first == it.second.first } ?: false

    /** Options for a part of the pattern, as in "(?i-s:…)". */
    private fun switched(start: Int): Part {
        place++
        val before = flags
        var isOn = true
        val seen = mutableSetOf<Char>()
        while (next != null && next != ':') {
            val sign = next!!
            place++
            if (!seen.add(sign)) fail(PatternProblem.Kind.OTHER_KIND, string(start, place))
            when (sign) {
                '-' -> isOn = false
                'i' -> flags = flags.copy(ignoresCase = isOn)
                'm' -> flags = flags.copy(eachLine = isOn)
                's' -> flags = flags.copy(dotIsAll = isOn)
                else -> fail(PatternProblem.Kind.OTHER_KIND, string(start, place))
            }
        }
        if (!skip(":") || seen == setOf('-')) fail(PatternProblem.Kind.OTHER_KIND, string(start, place))
        return inside().also { flags = before }
    }

    private fun escape(): Part {
        if (skip("b")) return Part.Edge(false)
        if (skip("B")) return Part.Edge(true)
        kind()?.let { return Part.Some(CharSet(intArrayOf(), listOf(it), false, flags.ignoresCase)) }
        if (next in '1'..'9') {
            val start = place
            val number = digits()
            val group = number.toIntOrNull()
            if (group != null && group < names.size) return Part.Again(listOf(group), flags.ignoresCase)
            if (isStrict) fail(PatternProblem.Kind.UNKNOWN_GROUP, "\\$number")
            place = start
            return one(octal() ?: signs[place++])
        }
        if (follows("k") && (isStrict || names.any { it != null })) {
            place++
            val name = if (skip("<")) name(place) else null
            if (name == null) fail(PatternProblem.Kind.UNKNOWN_ESCAPE, "\\k")
            place += (if (isStrict) name.codePointCount(0, name.length) else name.length) + 1
            if (name !in names) fail(PatternProblem.Kind.UNKNOWN_GROUP, "\\k<$name>")
            return Part.Again(names.indices.filter { names[it] == name }, flags.ignoresCase)
        }
        return one(character(false))
    }

    /** Characters of a kind. */
    private fun kind(): ((Int) -> Boolean)? {
        val made: (Int) -> Boolean = when (next) {
            'd' -> { point -> point in 48..57 }
            'D' -> { point -> point !in 48..57 }
            'w' -> Letters::isWord
            'W' -> if (isStrict && flags.ignoresCase) { point -> Letters.families[Letters.fold(point)]?.any(Letters::isWord) != true && !Letters.isWord(point) } else { point -> !Letters.isWord(point) }
            's' -> Letters::isSpace
            'S' -> { point -> !Letters.isSpace(point) }
            'p', 'P' -> {
                if (!isStrict) return null
                val start = place - 1
                val isNot = next == 'P'
                place++
                if (!skip("{")) fail(PatternProblem.Kind.UNKNOWN_ESCAPE, string(start, place))
                val end = (place until signs.size).firstOrNull { signs[it] == '}'.code } ?: fail(PatternProblem.Kind.UNKNOWN_ESCAPE, string(start, place))
                val name = string(place, end)
                place = end + 1
                val has = Letters.property(name) ?: fail(PatternProblem.Kind.UNKNOWN_PROPERTY, string(start, place))
                return if (isNot) { point -> !has(point) } else has
            }
            else -> return null
        }
        place++
        return made
    }

    private fun octal(): Int? {
        val start = place
        var value = 0
        while (place < signs.size && place - start < 3 && signs[place] in 48..55 && value * 8 + signs[place] - 48 < 256) value = value * 8 + signs[place++] - 48
        return value.takeIf { place > start }
    }

    /** One character that is written with a backslash. */
    private fun character(isInSet: Boolean): Int {
        if (place >= signs.size) fail(PatternProblem.Kind.ENDS_IN_BACKSLASH)
        val start = place - 1
        val point = signs[place++]
        val sign = if (point < 128) point.toChar() else '\uFFFF'
        fun unknown(): Int = if (isStrict) fail(PatternProblem.Kind.UNKNOWN_ESCAPE, string(start, place)) else point
        return when (sign) {
            'n' -> 10
            'r' -> 13
            't' -> 9
            'v' -> 11
            'f' -> 12
            'b' -> if (isInSet) 8 else unknown()
            '-' -> if (isInSet || !isStrict) point else unknown()
            in '0'..'7' -> {
                if (!isStrict) { place--; return octal()!! }
                if (sign != '0') return unknown()
                if (next in '0'..'9') { place++; unknown() } else 0
            }
            'c' -> {
                val letter = next
                if (letter != null && letter in 'a'..'z' || letter != null && letter in 'A'..'Z') { place++; letter!!.code % 32 }
                else if (isStrict) fail(PatternProblem.Kind.UNKNOWN_ESCAPE, "\\c") else { place--; '\\'.code }
            }
            'x' -> hex(2) ?: if (isStrict) fail(PatternProblem.Kind.UNKNOWN_ESCAPE, "\\x") else point
            'u' -> unicode() ?: if (isStrict) fail(PatternProblem.Kind.UNKNOWN_ESCAPE, "\\u") else point
            '^', '$', '\\', '.', '*', '+', '?', '(', ')', '[', ']', '{', '}', '|', '/' -> point
            else -> unknown()
        }
    }

    private fun hex(length: Int): Int? {
        val digits = string(place, place + length)
        if (digits.length != length || !digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        place += length
        return digits.toInt(16)
    }

    private fun unicode(): Int? {
        if (isStrict && skip("{")) {
            val end = (place until signs.size).firstOrNull { signs[it] == '}'.code } ?: return null
            val digits = string(place, end)
            if (digits.isEmpty() || !digits.all { Character.digit(it, 16) >= 0 && it.code < 128 }) return null
            val value = digits.trimStart('0').ifEmpty { "0" }.takeIf { it.length <= 6 }?.toInt(16) ?: return null
            place = end + 1
            return value.takeIf { it <= 0x10FFFF }
        }
        val first = hex(4) ?: return null
        // Two halves of one character, such as an emoji.
        val after = place
        if (isStrict && first in 0xD800..0xDBFF && skip("\\u")) {
            val second = hex(4)
            if (second != null && second in 0xDC00..0xDFFF) return Character.toCodePoint(first.toChar(), second.toChar())
        }
        place = after
        return first
    }

    private fun set(): Part {
        val isInverted = skip("^")
        val ranges = mutableListOf<Int>()
        val kinds = mutableListOf<(Int) -> Boolean>()
        fun member(): Pair<Int, ((Int) -> Boolean)?> {
            val point = signs[place++]
            if (point != '\\'.code) return point to null
            kind()?.let { return 0 to it }
            return character(true) to null
        }
        while (true) {
            if (place >= signs.size) fail(PatternProblem.Kind.OPEN_SET)
            if (skip("]")) break
            val start = place
            val (low, kind) = member()
            if (next == '-' && place + 1 < signs.size && signs[place + 1] != ']'.code) {
                place++
                val (high, other) = member()
                if (kind != null || other != null) {
                    if (isStrict) fail(PatternProblem.Kind.UNKNOWN_ESCAPE, string(start, place))
                    ranges += listOf('-'.code, '-'.code)
                    if (kind != null) kinds += kind else ranges += listOf(low, low)
                    if (other != null) kinds += other else ranges += listOf(high, high)
                } else {
                    if (low > high) fail(PatternProblem.Kind.BACKWARDS)
                    ranges += listOf(low, high)
                }
            } else if (kind != null) {
                kinds += kind
            } else {
                ranges += listOf(low, low)
            }
        }
        return Part.Some(CharSet(ranges.toIntArray(), kinds, isInverted, flags.ignoresCase))
    }
}
