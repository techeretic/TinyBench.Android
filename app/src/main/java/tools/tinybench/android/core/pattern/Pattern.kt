package tools.tinybench.android.core.pattern

/**
 * A regular expression that works as on the website, in JavaScript. Android's own reads many patterns differently, and can't be stopped
 * when one takes forever. [isStrict] is JavaScript's "u" flag: characters are whole, and signs without a meaning are mistakes.
 */
class Pattern(source: String, ignoresCase: Boolean = false, eachLine: Boolean = false, dotIsAll: Boolean = false, private val isStrict: Boolean = true) {
    /** [groups] has where each group is, from and to, first that of the whole match. -1 is nowhere. */
    class Match(val groups: IntArray) {
        val start get() = groups[0]
        val end get() = groups[1]
        val count get() = groups.size / 2
        fun range(group: Int) = if (groups[group * 2] < 0) null else groups[group * 2] until groups[group * 2 + 1]
    }

    /** Of each group, if it has one. The first is the whole match. */
    val names: List<String?>
    private val code: IntArray
    private val sets: List<CharSet>
    private val lists: List<List<Int>>
    private val registers: Int

    init {
        val reader = PatternReader(source, isStrict, ignoresCase, eachLine, dotIsAll)
        val part = reader.read()
        names = reader.names
        val writer = Writer(names.size * 2)
        writer.write(part, true)
        writer.code += DONE
        code = writer.code.toIntArray()
        sets = writer.sets
        lists = writer.lists
        registers = writer.registers
    }

    /** Puts a pattern in steps for [Run]. Behind a place, everything is written and read backwards. */
    private class Writer(var registers: Int) {
        val code = mutableListOf<Int>()
        val sets = mutableListOf<CharSet>()
        val lists = mutableListOf<List<Int>>()

        fun write(part: Part, isAhead: Boolean) {
            val way = if (isAhead) 1 else 0
            when (part) {
                is Part.One -> code += listOf(ONE, way, part.point, if (part.ignoresCase) 1 else 0)
                is Part.Some -> { sets += part.set; code += listOf(SOME, way, sets.lastIndex) }
                is Part.Row -> (if (isAhead) part.parts else part.parts.reversed()).forEach { write(it, isAhead) }
                is Part.Either -> {
                    val ends = mutableListOf<Int>()
                    for ((index, choice) in part.parts.withIndex()) {
                        if (index == part.parts.lastIndex) { write(choice, isAhead); break }
                        code += listOf(TRY, 0)
                        val at = code.lastIndex
                        write(choice, isAhead)
                        code += listOf(GO, 0)
                        ends += code.lastIndex
                        code[at] = code.size
                    }
                    ends.forEach { code[it] = code.size }
                }
                is Part.Group -> {
                    val first = part.number * 2
                    code += listOf(KEEP, if (isAhead) first else first + 1)
                    write(part.part, isAhead)
                    code += listOf(KEEP, if (isAhead) first + 1 else first)
                }
                is Part.Repeat -> repeat(part, isAhead, way)
                is Part.Look -> {
                    code += listOf(LOOK, if (part.isNot) 1 else 0, 0)
                    val at = code.lastIndex
                    write(part.part, part.isAhead)
                    code += DONE
                    code[at] = code.size
                }
                is Part.Again -> { lists += part.groups; code += listOf(AGAIN, way, lists.lastIndex, if (part.ignoresCase) 1 else 0) }
                is Part.Edge -> code += listOf(EDGE, if (part.isNot) 1 else 0)
                is Part.Start -> code += listOf(START, if (part.eachLine) 1 else 0)
                is Part.End -> code += listOf(END, if (part.eachLine) 1 else 0)
            }
        }

        private fun repeat(part: Part.Repeat, isAhead: Boolean, way: Int) {
            if (part.most == 0) return
            val single = part.part
            if (single is Part.One || single is Part.Some) {
                // One character again and again, by far the most common, needs no memory for each time.
                if (single is Part.Some) sets += single.set
                else if (single is Part.One) sets += CharSet(intArrayOf(single.point, single.point), emptyList(), false, single.ignoresCase)
                code += listOf(MANY, way, sets.lastIndex, part.least, part.most, if (part.isGreedy) 1 else 0)
                return
            }
            val register = registers
            registers += 2
            code += listOf(ZERO, register)
            val start = code.size
            code += listOf(LOOP, register, part.least, part.most, if (part.isGreedy) 1 else 0, 0)
            val at = code.lastIndex
            code += listOf(ENTER, register, part.groups.first, part.groups.last + 1)
            write(single, isAhead)
            code += listOf(GO, start)
            code[at] = code.size
        }
    }

    /** Looks for matches in one text. [goOn] is called often, and stops the search by throwing. */
    inner class Run(private val text: CharSequence, private val goOn: () -> Unit = {}) {
        private val kept = IntArray(registers)
        private var stack = IntArray(1024)
        private var top = 0
        private var steps = 0

        /** The first match that starts at [from] or later. With [isSticky] only right there. */
        fun find(from: Int, isSticky: Boolean = false): Match? {
            var start = from
            while (start <= text.length) {
                kept.fill(-1)
                top = 0
                val end = match(0, start)
                if (end >= 0) {
                    kept[0] = start
                    kept[1] = end
                    return Match(kept.copyOf(names.size * 2))
                }
                if (isSticky) return null
                start += if (start < text.length) length(start) else 1
            }
            return null
        }

        /** All matches, one after the other, as in JavaScript's replaceAll. */
        fun each(isSticky: Boolean = false, use: (Match) -> Boolean) {
            var from = 0
            while (from <= text.length) {
                val match = find(from, isSticky) ?: return
                if (!use(match)) return
                from = if (match.end > match.start) match.end else match.end + (if (match.end < text.length) length(match.end) else 1)
            }
        }

        private fun length(at: Int) =
            if (isStrict && text[at].isHighSurrogate() && at + 1 < text.length && text[at + 1].isLowSurrogate()) 2 else 1

        private fun lengthBefore(at: Int) =
            if (isStrict && text[at - 1].isLowSurrogate() && at > 1 && text[at - 2].isHighSurrogate()) 2 else 1

        private fun point(at: Int) = if (length(at) == 2) Character.toCodePoint(text[at], text[at + 1]) else text[at].code
        private fun pointBefore(at: Int) = if (lengthBefore(at) == 2) Character.toCodePoint(text[at - 2], text[at - 1]) else text[at - 1].code

        private fun push(one: Int, two: Int, three: Int, kind: Int) {
            if (top + 4 > stack.size) {
                if (stack.size >= MOST_MEMORY) throw PatternProblem(PatternProblem.Kind.TOO_BIG)
                stack = stack.copyOf(stack.size * 2)
            }
            stack[top++] = one
            stack[top++] = two
            stack[top++] = three
            stack[top++] = kind
        }

        private fun keep(register: Int, value: Int) {
            push(register, kept[register], 0, UNDO)
            kept[register] = value
        }

        /** The place where the match ends, or -1. What it tried before is on the stack, above where the stack was. */
        private fun match(first: Int, from: Int): Int {
            val bottom = top
            var step = first
            var at = from
            while (true) {
                if (++steps and 1023 == 0) goOn()
                var worked = true
                when (code[step]) {
                    ONE, SOME -> {
                        val isAhead = code[step + 1] == 1
                        if (if (isAhead) at >= text.length else at <= 0) {
                            worked = false
                        } else {
                            val point = if (isAhead) point(at) else pointBefore(at)
                            val fits = if (code[step] == SOME) point in sets[code[step + 2]]
                            else point == code[step + 2] || (code[step + 3] == 1 && Letters.fold(point) == code[step + 2])
                            if (fits) {
                                at += if (isAhead) length(at) else -lengthBefore(at)
                                step += if (code[step] == SOME) 3 else 4
                            } else {
                                worked = false
                            }
                        }
                    }
                    MANY -> {
                        val isAhead = code[step + 1] == 1
                        val set = sets[code[step + 2]]
                        val least = code[step + 3]
                        val most = code[step + 4]
                        val isGreedy = code[step + 5] == 1
                        var count = 0
                        var nearest = at
                        while (count < (if (isGreedy) most else least) && (if (isAhead) at < text.length else at > 0)) {
                            if ((if (isAhead) point(at) else pointBefore(at)) !in set) break
                            at += if (isAhead) length(at) else -lengthBefore(at)
                            if (++count == least) nearest = at
                            if (++steps and 1023 == 0) goOn()
                        }
                        if (count < least) {
                            worked = false
                        } else {
                            if (isGreedy) { if (at != nearest) push(step, nearest, at, SHORTER) } else if (count < most) push(step, at, count, LONGER)
                            step += 6
                        }
                    }
                    TRY -> { push(code[step + 1], at, 0, OTHER); step += 2 }
                    GO -> step = code[step + 1]
                    KEEP -> { keep(code[step + 1], at); step += 2 }
                    ZERO -> { keep(code[step + 1], 0); keep(code[step + 1] + 1, -1); step += 2 }
                    LOOP -> {
                        val register = code[step + 1]
                        val count = kept[register]
                        val least = code[step + 2]
                        when {
                            count < least -> step += 6
                            // Once more for nothing would never end.
                            count > least && kept[register + 1] == at -> worked = false
                            count >= code[step + 3] -> step = code[step + 5]
                            code[step + 4] == 1 -> { push(code[step + 5], at, 0, OTHER); step += 6 }
                            else -> { push(step + 6, at, 0, OTHER); step = code[step + 5] }
                        }
                    }
                    ENTER -> {
                        val register = code[step + 1]
                        keep(register, kept[register] + 1)
                        keep(register + 1, at)
                        for (group in code[step + 2] * 2 until code[step + 3] * 2) if (kept[group] != -1) keep(group, -1)
                        step += 4
                    }
                    LOOK -> {
                        val isNot = code[step + 1] == 1
                        val before = top
                        val found = match(step + 3, at) >= 0
                        if (found) if (isNot) undo(before) else forget(before)
                        if (found == isNot) worked = false else step = code[step + 2]
                    }
                    AGAIN -> {
                        val group = lists[code[step + 2]].firstOrNull { kept[it * 2] >= 0 && kept[it * 2 + 1] >= 0 }
                        val length = if (group == null) 0 else kept[group * 2 + 1] - kept[group * 2]
                        val isAhead = code[step + 1] == 1
                        val start = if (isAhead) at else at - length
                        if (start < 0 || start + length > text.length || (group != null && !isSame(kept[group * 2], start, length, code[step + 3] == 1))) {
                            worked = false
                        } else {
                            at = if (isAhead) at + length else start
                            step += 4
                        }
                    }
                    EDGE -> {
                        val isEdge = (at > 0 && Letters.isWord(text[at - 1].code)) != (at < text.length && Letters.isWord(text[at].code))
                        if (isEdge == (code[step + 1] == 1)) worked = false else step += 2
                    }
                    START -> if (at == 0 || (code[step + 1] == 1 && Letters.isLineEnd(text[at - 1].code))) step += 2 else worked = false
                    END -> if (at == text.length || (code[step + 1] == 1 && Letters.isLineEnd(text[at].code))) step += 2 else worked = false
                    DONE -> return at
                }
                if (worked) continue
                // Back to the last place where there was another way.
                var isBack = false
                while (!isBack) {
                    if (top == bottom) return -1
                    top -= 4
                    val one = stack[top]
                    val two = stack[top + 1]
                    val three = stack[top + 2]
                    when (stack[top + 3]) {
                        UNDO -> kept[one] = two
                        OTHER -> { step = one; at = two; isBack = true }
                        SHORTER -> {
                            val shorter = if (code[one + 1] == 1) three - lengthBefore(three) else three + length(three)
                            if (shorter != two) push(one, two, shorter, SHORTER)
                            step = one + 6
                            at = shorter
                            isBack = true
                        }
                        LONGER -> {
                            val isAhead = code[one + 1] == 1
                            if ((if (isAhead) two < text.length else two > 0) && (if (isAhead) point(two) else pointBefore(two)) in sets[code[one + 2]]) {
                                at = if (isAhead) two + length(two) else two - lengthBefore(two)
                                if (three + 1 < code[one + 4]) push(one, at, three + 1, LONGER)
                                step = one + 6
                                isBack = true
                            }
                        }
                    }
                }
            }
        }

        private fun undo(to: Int) {
            while (top > to) {
                top -= 4
                if (stack[top + 3] == UNDO) kept[stack[top]] = stack[top + 1]
            }
        }

        /** What was found ahead stays, but no other way to find it is tried. */
        private fun forget(to: Int) {
            var end = to
            for (entry in to until top step 4) {
                if (stack[entry + 3] != UNDO) continue
                stack.copyInto(stack, end, entry, entry + 4)
                end += 4
            }
            top = end
        }

        private fun isSame(one: Int, other: Int, length: Int, ignoresCase: Boolean): Boolean {
            for (index in 0 until length) {
                if (index and 1023 == 1023) goOn()
                val first = text[one + index]
                val second = text[other + index]
                if (first != second && !(ignoresCase && !first.isSurrogate() && Letters.fold(first.code) == Letters.fold(second.code))) return false
            }
            return true
        }
    }

    companion object {
        /** Numbers in the memory of what was tried: 64 MB. */
        private const val MOST_MEMORY = 1 shl 24

        private const val ONE = 0
        private const val SOME = 1
        private const val MANY = 2
        private const val TRY = 3
        private const val GO = 4
        private const val KEEP = 5
        private const val ZERO = 6
        private const val LOOP = 7
        private const val ENTER = 8
        private const val LOOK = 9
        private const val AGAIN = 10
        private const val EDGE = 11
        private const val START = 12
        private const val END = 13
        private const val DONE = 14

        private const val UNDO = 0
        private const val OTHER = 1
        private const val SHORTER = 2
        private const val LONGER = 3

        /** Plain words as a pattern that finds just those. */
        fun plain(words: String) = buildString { for (sign in words) { if (sign in "^$\\.*+?()[]{}|/") append('\\'); append(sign) } }
    }
}
