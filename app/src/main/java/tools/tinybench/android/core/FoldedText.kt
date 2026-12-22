package tools.tinybench.android.core

import java.text.Normalizer

/** Text without what a search should overlook, such as capitals and accents. It still knows where in the original each letter was. */
class FoldedText(text: String) {
    private val letters = ArrayList<Int>()
    private val starts = ArrayList<Int>()
    private val ends = ArrayList<Int>()

    init {
        var place = 0
        while (place < text.length) {
            val letter = text.codePointAt(place)
            val end = place + Character.charCount(letter)
            for (plain in fold(letter)) { letters += plain; starts += place; ends += end }
            place = end
        }
    }

    fun has(pattern: List<Int>) = matches(pattern).isNotEmpty()

    /** Where it is in the original. Matches don't overlap, and can go on in the next line, also after a hyphen. */
    fun matches(pattern: List<Int>): List<IntRange> {
        val first = pattern.firstOrNull() ?: return emptyList()
        // Some PDFs have spaces between letters, or none between words. Anything this long isn't there by accident.
        val isLoose = pattern.count { it != SPACE } >= 8
        val found = mutableListOf<IntRange>()
        var start = 0
        while (start < letters.size) {
            val end = if (letters[start] == first) end(pattern, start, isLoose) else null
            if (end != null) { found += starts[start] until ends[end - 1]; start = end } else start++
        }
        return found
    }

    private fun isSpace(index: Int) = index < letters.size && (letters[index] == SPACE || letters[index] == BREAK)

    private fun afterBreak(index: Int): Int? {
        var next = index
        var isBreak = false
        if (next < letters.size && letters[next] == '-'.code) next++
        while (isSpace(next)) isBreak = isBreak || letters[next++] == BREAK
        return next.takeIf { isBreak }
    }

    private fun end(pattern: List<Int>, start: Int, isLoose: Boolean): Int? {
        var here = start
        for ((index, letter) in pattern.withIndex()) {
            if (letter == SPACE) {
                val before = here
                while (isSpace(here)) here++
                if (here == before && !isLoose) return null
                continue
            }
            if (here < letters.size && letters[here] == letter) { here++; continue }
            if (index == 0) return null
            val next = afterBreak(here)
            if (next != null) here = next else if (isLoose) while (isSpace(here)) here++
            if (here >= letters.size || letters[here] != letter) return null
            here++
        }
        return here
    }

    companion object {
        private const val SPACE = 32
        private const val BREAK = 10
        private val ALIKE = mapOf(
            'ø' to "o", 'ł' to "l", 'đ' to "d", 'ı' to "i", 'æ' to "ae", 'œ' to "oe", 'ð' to "d", 'þ' to "th", 'ß' to "ss", 'ſ' to "s",
            '‘' to "'", '’' to "'", '‚' to "'", '‛' to "'", '′' to "'", '“' to "\"", '”' to "\"", '„' to "\"", '″' to "\"",
            '‐' to "-", '‑' to "-", '‒' to "-", '–' to "-", '—' to "-", '―' to "-", '−' to "-", '⁄' to "/",
        ).entries.associate { (from, to) -> from.code to to.map { it.code } }

        /** Something to look for: without spaces around it, and with one between words. */
        fun pattern(words: String): List<Int> {
            val letters = FoldedText(words).letters.map { if (it == BREAK) SPACE else it }
            return letters.filterIndexed { index, letter -> letter != SPACE || (index > 0 && letters[index - 1] != SPACE) }.dropLastWhile { it == SPACE }
        }

        private fun fold(letter: Int): List<Int> = when (letter) {
            in 65..90 -> listOf(letter + 32)
            9, 32 -> listOf(SPACE)
            in 10..13, 0x85, 0x2028, 0x2029 -> listOf(BREAK)
            in 33..126 -> listOf(letter)
            in 0..127 -> emptyList()
            else -> {
                val whole = Normalizer.normalize(String(Character.toChars(letter)), Normalizer.Form.NFKD).lowercase()
                Normalizer.normalize(whole, Normalizer.Form.NFKD).codePoints().toArray().flatMap { plain ->
                    when (Character.getType(plain).toByte()) {
                        // Accents, and signs that nobody sees, such as a hyphen that is only used at the end of a line.
                        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT, Character.CONTROL -> emptyList()
                        Character.SPACE_SEPARATOR -> listOf(SPACE)
                        else -> ALIKE[plain] ?: listOf(plain)
                    }
                }
            }
        }
    }
}
