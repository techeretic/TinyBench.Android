package tools.tinybench.android.core.pattern

/**
 * What a match becomes. In a regular expression, $1 is what the first group found, $<name> what the group with that name found, $& all of
 * the match, $` and $' what is before and after it, and $$ a "$". Anything else stays as it is typed.
 */
class Replacement private constructor(private val parts: List<Part>) {
    private sealed interface Part {
        data class Words(val words: String) : Part
        data class Group(val numbers: List<Int>) : Part
        data object Before : Part
        data object After : Part
    }

    /** Throws once the result gets longer than [most]. */
    fun add(made: StringBuilder, match: Pattern.Match, text: CharSequence, most: Int = Int.MAX_VALUE) {
        for (part in parts) {
            val (from, to) = when (part) {
                is Part.Words -> 0 to part.words.length
                Part.Before -> 0 to match.start
                Part.After -> match.end to text.length
                is Part.Group -> part.numbers.firstNotNullOfOrNull(match::range)?.let { it.first to it.last + 1 } ?: (0 to 0)
            }
            if (made.length.toLong() + to - from > most) throw PatternProblem(PatternProblem.Kind.RESULT_TOO_LONG)
            if (part is Part.Words) made.append(part.words) else made.append(text, from, to)
        }
    }

    companion object {
        fun plain(words: String) = Replacement(listOf(Part.Words(words)))

        fun of(words: String, names: List<String?>): Replacement {
            val parts = mutableListOf<Part>()
            val plain = StringBuilder()
            var place = 0
            fun digit(at: Int) = words.getOrNull(at)?.takeIf { it in '0'..'9' }?.minus('0')
            while (place < words.length) {
                var part: Part? = null
                var length = 1
                if (words[place] == '$') when (words.getOrNull(place + 1)) {
                    '$' -> { part = Part.Words("$"); length = 2 }
                    '&' -> { part = Part.Group(listOf(0)); length = 2 }
                    '`' -> { part = Part.Before; length = 2 }
                    '\'' -> { part = Part.After; length = 2 }
                    '<' -> if (names.any { it != null }) {
                        val end = words.indexOf('>', place)
                        if (end > 0) {
                            val name = words.substring(place + 2, end)
                            part = Part.Group(names.indices.filter { names[it] == name })
                            length = end + 1 - place
                        }
                    }
                    else -> digit(place + 1)?.let { first ->
                        // Two digits if there are that many groups. Otherwise "$10" is $1 and a 0.
                        val both = digit(place + 2)?.let { first * 10 + it }
                        if (both != null && both in 1 until names.size) { part = Part.Group(listOf(both)); length = 3 }
                        else if (first in 1 until names.size) { part = Part.Group(listOf(first)); length = 2 }
                    }
                }
                val found = part
                if (found == null) {
                    plain.append(words[place])
                } else {
                    if (plain.isNotEmpty()) parts += Part.Words(plain.toString())
                    plain.clear()
                    parts += found
                }
                place += length
            }
            if (plain.isNotEmpty()) parts += Part.Words(plain.toString())
            return Replacement(parts)
        }
    }
}
