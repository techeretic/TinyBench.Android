package tools.tinybench.android.core.text

import tools.tinybench.android.core.pattern.Pattern
import tools.tinybench.android.core.pattern.PatternProblem
import tools.tinybench.android.core.pattern.Replacement

/** Replaces words in a text, with rules that run from top to bottom, each on the result of the one before. The results are the site's. */
data class FindReplace(
    /** Never empty. */
    val rules: List<Rule> = listOf(Rule()),
    /** "\n" and "\t" stand for a new line and a tab. */
    val readsEscapes: Boolean = false,
    /** The rule that someone is working on, by its place. The result has its matches. */
    val shown: Int = 0,
) {
    data class Rule(
        val id: Int = 0, val find: String = "", val replace: String = "",
        /** A regular expression, not plain words. */
        val isPattern: Boolean = false,
        val matchesCase: Boolean = false, val wholeWords: Boolean = false, val isOn: Boolean = true,
    )

    /** What one rule did. [problem] is why it was left out. The other rules still run. */
    data class Step(val count: Int = 0, val problem: PatternProblem? = null)

    /** Where the rule that is shown matches, in the text it was given: the first ones only, if there are many. */
    data class Matches(val text: String = "", val ranges: List<IntRange> = emptyList()) {
        data class Piece(val words: String, val isMatch: Boolean = false)

        /** A few lines around one match, in parts to mark the matches. One of nothing gets a sign, and so does a line end. */
        fun beginning(lines: Int = 8, characters: Int = 400, at: Int = 0): List<Piece> {
            val first = ranges.getOrNull(at) ?: return emptyList()
            // The line it starts in, or a part of that if it is a long one.
            val nearest = maxOf(0, first.first - characters / 4)
            var start = text.lastIndexOf('\n', first.first - 1).let { if (first.first > 0 && it >= nearest) it + 1 else nearest }
            if (start > 0 && text.getOrNull(start)?.isLowSurrogate() == true) start++
            var end = start
            repeat(lines) { if (end < text.length) end = text.indexOf('\n', end).let { if (it < 0) text.length else it + 1 } }
            end = minOf(end, start + characters, text.length)
            if (end < text.length && text[end].isLowSurrogate()) end++
            val made = mutableListOf<Piece>()
            if (start > 0 && text[start - 1] != '\n') made += Piece("…")
            var place = start
            for (range in ranges) {
                if (range.first < start) continue
                if (range.first >= end && !(range.isEmpty() && range.first == end)) break
                if (range.first > place) made += Piece(text.substring(place, range.first))
                val words = text.substring(range.first, minOf(range.last + 1, end))
                made += Piece(if (words.isEmpty()) "∅" else words.replace("\n", "↵\n"), true)
                place = maxOf(range.first, minOf(range.last + 1, end))
            }
            if (place < end) made += Piece(text.substring(place, end))
            if (end < text.length) made += Piece("…")
            return made
        }
    }

    data class Result(val text: String = "", val steps: List<Step> = emptyList(), val matches: Matches = Matches()) {
        /** How often something was replaced. */
        val count get() = steps.sumOf { it.count }
        val skipped get() = steps.count { it.problem != null }
    }

    val current get() = rules[minOf(shown, rules.lastIndex)]

    /** A rule that is off goes on once someone changes it. */
    fun changing(rule: Rule): FindReplace {
        val old = current
        val new = if (rule != old && rule.isOn == old.isOn) rule.copy(isOn = true) else rule
        return copy(rules = rules.map { if (it.id == old.id) new else it })
    }

    private val nextId get() = rules.maxOf { it.id } + 1
    fun adding() = copy(rules = rules + Rule(nextId), shown = rules.size)

    /** Without the current rule. The last one becomes an empty one. */
    fun removing(): FindReplace {
        val left = rules - current
        return copy(rules = left.ifEmpty { listOf(Rule(nextId)) }, shown = minOf(shown, maxOf(0, left.lastIndex)))
    }

    /** For a text that is the result already. */
    fun turnedOff() = copy(rules = rules.map { if (it.find.isEmpty()) it else it.copy(isOn = false) })

    /** A rule that works for more than [seconds] is left out. */
    fun run(text: String, seconds: Double = 5.0, goOn: () -> Unit = {}): Result {
        var now = text
        val steps = mutableListOf<Step>()
        var given = ""
        var ranges = emptyList<IntRange>()
        for ((index, rule) in rules.withIndex()) {
            goOn()
            val isShown = index == minOf(shown, rules.lastIndex)
            if (isShown) given = now
            if (!rule.isOn || rule.find.isEmpty()) { steps += Step(); continue }
            try {
                val places = mutableListOf<IntRange>()
                val (made, count) = apply(rule, now, seconds, places, goOn)
                steps += Step(count)
                if (isShown) ranges = places
                now = made
            } catch (e: PatternProblem) {
                steps += Step(problem = e)
            }
        }
        return Result(now, steps, Matches(given, ranges))
    }

    private fun apply(rule: Rule, text: String, seconds: Double, places: MutableList<IntRange>, goOn: () -> Unit): Pair<String, Int> {
        val find = if (rule.isPattern) rule.find else Pattern.plain(if (readsEscapes) unescape(rule.find) else rule.find)
        // What someone typed has to be right by itself, not only inside the rest.
        if (rule.isPattern && rule.wholeWords) Pattern(find, !rule.matchesCase)
        // As on the site, but a letter's accents and vowel signs belong to the word too, also if they are stored apart from it. Marks
        // that only say how an emoji looks don't.
        val word = "(?![\\uFE00-\\uFE0F])[\\p{L}\\p{N}\\p{Mn}\\p{Mc}_]"
        val pattern = Pattern(if (rule.wholeWords) "(?<!$word)(?:$find)(?!$word)" else find, !rule.matchesCase)
        val typed = if (readsEscapes) unescape(rule.replace) else rule.replace
        val replacement = if (rule.isPattern) Replacement.of(typed, pattern.names) else Replacement.plain(typed)
        val made = StringBuilder(text.length)
        var end = 0
        var count = 0
        val deadline = System.nanoTime() + (seconds * 1e9).toLong()
        val run = pattern.Run(text) {
            goOn()
            if (System.nanoTime() > deadline) throw PatternProblem(PatternProblem.Kind.TOO_SLOW)
        }
        run.each { match ->
            if (made.length.toLong() + match.start - end > LONGEST) throw PatternProblem(PatternProblem.Kind.RESULT_TOO_LONG)
            made.append(text, end, match.start)
            replacement.add(made, match, text, LONGEST)
            end = match.end
            // The rest would only take memory: every place in a long text can match.
            if (++count <= MOST_SHOWN) places += match.start until match.end
            true
        }
        if (count == 0) return text to 0
        if (made.length.toLong() + text.length - end > LONGEST) throw PatternProblem(PatternProblem.Kind.RESULT_TOO_LONG)
        return made.append(text, end, text.length).toString() to count
    }

    companion object {
        const val MOST_SHOWN = 2000

        /** A short text can become endless if each match is replaced with all that comes before it. */
        private const val LONGEST = 20_000_000

        /** Turns \n, \t, \r and \\ into what they stand for. */
        fun unescape(words: String) = buildString {
            var place = 0
            while (place < words.length) {
                val meant = if (words[place] == '\\') when (words.getOrNull(place + 1)) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; '\\' -> '\\'; else -> null } else null
                append(meant ?: words[place])
                place += if (meant == null) 1 else 2
            }
        }
    }
}
