package tools.tinybench.android.core.text

import java.util.Locale

/** Tidies up lines of text. The steps always run in the order they have here, as on the site, whatever is switched on first. */
data class TextCleaner(
    val stripsTags: Boolean = false,
    val straightensQuotes: Boolean = false,
    val collapsesSpaces: Boolean = true,
    val trims: Boolean = true,
    val dropsEmptyLines: Boolean = true,
    val dropsDuplicates: Boolean = true,
    /** Only means something for duplicates. */
    val ignoresCapitals: Boolean = false,
    val order: Order = Order.AS_IS,
    val reverses: Boolean = false,
    val numbers: Boolean = false,
) {
    enum class Order { AS_IS, A_TO_Z, Z_TO_A }

    data class Clean(val text: String = "", val linesIn: Int = 0, val linesOut: Int = 0)

    /** [compare] sorts as people who read a language expect. */
    fun clean(text: String, compare: Comparator<String>, goOn: () -> Unit = {}): Clean {
        if (text.isEmpty()) return Clean()
        val plain = plain(text, false, false, goOn)
        var lines = (if (stripsTags || straightensQuotes) plain(plain, stripsTags, straightensQuotes, goOn) else plain).split('\n')
        fun each(change: (String) -> String?) {
            lines = lines.mapIndexedNotNull { index, line -> if (index % 1000 == 0) goOn(); change(line) }
        }
        if (collapsesSpaces) each(::collapse)
        if (trims) each { it.trim(::isGap) }
        if (dropsEmptyLines) each { line -> line.takeUnless { it.all(::isGap) } }
        if (dropsDuplicates) {
            val seen = HashSet<String>()
            each { line -> line.takeIf { line.all(::isGap) || seen.add(same(line)) } }
        }
        if (order != Order.AS_IS) {
            var compared = 0
            val watched = Comparator<String> { one, other -> if (++compared % 1000 == 0) goOn(); compare.compare(one, other) }
            // Lines that only differ in capitals stay in the order they had, both ways.
            lines = lines.sortedWith(if (order == Order.Z_TO_A) Comparator { one, other -> watched.compare(other, one) } else watched)
        }
        if (reverses) lines = lines.reversed()
        if (numbers) {
            val width = lines.size.toString().length
            var number = 0
            each { "${(++number).toString().padStart(width)}. $it" }
        }
        val result = lines.joinToString("\n")
        return Clean(result, plain.count { it == '\n' } + 1, if (result.isEmpty()) 0 else lines.size)
    }

    /** Two ways to store the same letter look the same, so they are. A Greek word ends in another small letter than it has inside. */
    private fun same(line: String): String {
        val plain = if (line.all { it.code < 128 }) line else java.text.Normalizer.normalize(line, java.text.Normalizer.Form.NFC)
        return if (ignoresCapitals) plain.lowercase(Locale.ROOT).replace('ς', 'σ') else plain
    }

    private companion object {
        /** The site also counts the invisible mark that some files start with. */
        fun isGap(sign: Char) = TextCounts.isSpace(sign.code) || sign == '\uFEFF'

        /** Two or more spaces or tabs become one space. A single tab stays. */
        fun collapse(line: String): String {
            var made: StringBuilder? = null
            for (place in line.indices) {
                val sign = line[place]
                val isRepeated = (sign == ' ' || sign == '\t') && place > 0 && (line[place - 1] == ' ' || line[place - 1] == '\t')
                if (isRepeated) {
                    val so = made ?: StringBuilder(line.length).append(line, 0, place).also { made = it }
                    so.setCharAt(so.length - 1, ' ')
                } else {
                    made?.append(sign)
                }
            }
            return made?.toString() ?: line
        }

        /**
         * Every line ends with "\n". If asked, tags go and curly quotes become straight ones. A tag goes from "<" to the next ">". The
         * site repeats that until no tag is left, but once is enough: after it, no ">" comes after a "<" any more. The search for ">"
         * isn't repeated for each "<" either, so a text full of them takes no longer.
         */
        fun plain(text: String, stripsTags: Boolean, straightensQuotes: Boolean, goOn: () -> Unit): String {
            val made = StringBuilder(text.length)
            val lastEnd = if (stripsTags) text.lastIndexOf('>') else -1
            var place = 0
            var checked = 0
            while (place < text.length) {
                if (place - checked > 50_000) { checked = place; goOn() }
                val sign = text[place]
                when {
                    sign == '\r' -> { made.append('\n'); if (text.getOrNull(place + 1) == '\n') place++ }
                    sign == '<' && place < lastEnd -> while (text[place] != '>') place++
                    straightensQuotes && sign in '\u2018'..'\u201B' -> made.append('\'')
                    straightensQuotes && sign in '\u201C'..'\u201F' -> made.append('"')
                    else -> made.append(sign)
                }
                place++
            }
            return made.toString()
        }
    }
}
