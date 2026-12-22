package tools.tinybench.android.core

import java.text.BreakIterator
import java.text.Normalizer

/** Puts right what PDFs do to text, one page at a time. */
object PageText {
    fun tidy(raw: String): String {
        val text = StringBuilder()
        var known = 0
        var unknown = 0
        for (letter in raw.replace("\r\n", "\n").codePoints()) {
            when (letter) {
                0x0A, 0x0D, 0x0B, 0x0C, 0x85, 0x2028, 0x2029 -> text.append('\n')
                0x09 -> text.append('\t')
                // Places for pictures, and signs that mean nothing in text.
                in 0..0x1F, in 0x7F..0x9F, 0xFFFC, 0xFEFF -> unknown++
                // Letters without a meaning, from fonts that don't say what their shapes are.
                0xFFFD, in 0xE000..0xF8FF, in 0xF0000..0x10FFFF -> { unknown++; text.appendCodePoint(letter) }
                // Joined or positioned shapes of Latin and Arabic letters, which can't be searched for.
                // So are the parts of Chinese characters that some fonts give for the whole character.
                in 0x2E80..0x2FD5, in 0xFB00..0xFB06, in 0xFB50..0xFDCF, in 0xFE70..0xFEFC -> {
                    known++
                    text.append(Normalizer.normalize(String(Character.toChars(letter)), Normalizer.Form.NFKC))
                }
                else -> { if (!Character.isWhitespace(letter)) known++; text.appendCodePoint(letter) }
            }
        }
        // More riddles than text is as good as no text.
        if (known <= unknown) return ""
        val lines = mutableListOf<String>()
        for (line in text.split("\n")) {
            val tidy = facingBrackets(line.trimEnd())
            // At most one empty line in a row, and none at the start.
            if (tidy.isNotEmpty() || lines.lastOrNull()?.isNotEmpty() == true) lines += tidy
        }
        return lines.joinToString("\n").trimEnd()
    }

    private val turned = mapOf('(' to ')', ')' to '(', '[' to ']', ']' to '[', '{' to '}', '}' to '{')

    /**
     * Many PDFs say how brackets look, not what they mean. In a line that goes from right to left that turns them around, so
     * they are turned back, if they fit together then and didn't before.
     */
    private fun facingBrackets(line: String): String {
        if (line.none { it in turned } || line.none { it in '\u0590'..'\u08FF' } || fits(line)) return line
        val facing = line.map { turned[it] ?: it }.joinToString("")
        return if (fits(facing)) facing else line
    }

    private fun fits(line: String): Boolean {
        val open = ArrayDeque<Char>()
        for (letter in line) {
            val other = turned[letter] ?: continue
            if (letter in "([{") open += other else if (open.removeLastOrNull() != letter) return false
        }
        return open.isEmpty()
    }
}

/** What the app shows about a text without showing all of it. [beginning] is everything if it is short. */
data class TextSummary(val words: Int, val beginning: String) {
    companion object {
        fun of(text: String) = TextSummary(words(text), beginning(text))

        /** Also right for languages that don't put spaces between words. */
        private fun words(text: String): Int {
            val breaks = BreakIterator.getWordInstance().apply { setText(text) }
            var count = 0
            var start = breaks.first()
            var end = breaks.next()
            while (end != BreakIterator.DONE) {
                if ((start until end).any { Character.isLetterOrDigit(text.codePointAt(it)) }) count++
                start = end
                end = breaks.next()
            }
            return count
        }

        private fun beginning(text: String): String {
            val lines = text.take(600).split("\n")
            val short = lines.take(12).joinToString("\n")
            if (short.length == text.length) return text
            // Not in the middle of a word, where words have spaces.
            val space = if (lines.size <= 12) short.indexOfLast { it.isWhitespace() } else -1
            return (if (space > 0) short.take(space) else short).trim() + "…"
        }
    }
}
