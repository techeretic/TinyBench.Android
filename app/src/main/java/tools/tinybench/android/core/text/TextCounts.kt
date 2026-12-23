package tools.tinybench.android.core.text

import java.text.BreakIterator
import java.util.Locale

/** What Word Counter says about a text. [goOn] in what makes these throws once nobody waits for the result. */
data class TextCounts(
    val words: Int = 0,
    /** As people see them: an emoji or a letter with its accents is one. */
    val characters: Int = 0,
    val charactersWithoutSpaces: Int = 0,
    val sentences: Int = 0,
    /** Blank lines are what divides them. */
    val paragraphs: Int = 0,
    /** The words of 4 letters or more that are used most, at most 8. Of two used as often, the first in the text comes first. */
    val mostUsed: List<Used> = emptyList(),
) {
    /** [word] is in small letters, however it was written. */
    data class Used(val word: String, val times: Int)

    /** How long people take, on average, in seconds. The site's numbers. */
    val readingTime get() = seconds(238)
    val speakingTime get() = seconds(140)

    private fun seconds(wordsPerMinute: Int) = if (words == 0) 0 else maxOf(1, Math.round(words * 60.0 / wordsPerMinute).toInt())

    companion object {
        fun of(text: String, goOn: () -> Unit = {}): TextCounts {
            var characters = 0
            var visible = 0
            each(BreakIterator.getCharacterInstance(Locale.ROOT), text) { start, end ->
                if (++characters % 1000 == 0) goOn()
                if (!isSpace(text.codePointAt(start)) || (start + 1 until end).any { !isSpace(text[it].code) }) visible++
            }
            class Use(var times: Int, val first: Int)
            val used = HashMap<String, Use>()
            var words = 0
            eachWord(text, goOn) { start, end ->
                words++
                if (text.codePointCount(start, end) > 3) {
                    val word = text.substring(start, end)
                    if (word.codePoints().filter(Character::isLetter).count() > 3) used.getOrPut(word.lowercase(Locale.ROOT)) { Use(0, words) }.times++
                }
            }
            var sentences = 0
            val paragraphs = paragraphs(text)
            for (paragraph in paragraphs) { goOn(); sentences += sentences(paragraph) }
            return TextCounts(
                words, characters, visible, sentences, paragraphs.size,
                used.entries.sortedWith(compareBy({ -it.value.times }, { it.value.first })).take(8).map { Used(it.key, it.value.times) },
            )
        }

        fun isSpace(point: Int) = Character.isWhitespace(point) || Character.isSpaceChar(point) || point == 0x85

        private inline fun each(breaks: BreakIterator, text: String, use: (Int, Int) -> Unit) {
            breaks.setText(text)
            var start = breaks.first()
            var end = breaks.next()
            while (end != BreakIterator.DONE) {
                use(start, end)
                start = end
                end = breaks.next()
            }
        }

        /**
         * Every word, in order. The system finds them, so this is also right for languages that don't put spaces between words, and
         * "3.14" and "e.g." are one word. So is "well-known", as people count it. Emoji and signs are none.
         */
        fun eachWord(text: String, goOn: () -> Unit = {}, use: (Int, Int) -> Unit) {
            var from = -1
            var to = 0
            var seen = 0
            each(BreakIterator.getWordInstance(Locale.ROOT), text) { start, end ->
                if (++seen % 1000 == 0) goOn()
                if (isWord(text, start, end)) {
                    if (from >= 0 && start == to + 1 && text[to] in "-\u2010\u2011") {
                        to = end
                    } else {
                        if (from >= 0) use(from, to)
                        from = start
                        to = end
                    }
                }
            }
            if (from >= 0) use(from, to)
        }

        private fun isWord(text: String, start: Int, end: Int): Boolean {
            var place = start
            while (place < end) {
                val point = text.codePointAt(place)
                if (Character.isLetterOrDigit(point)) return true
                place += Character.charCount(point)
            }
            return false
        }

        fun words(text: String): Int {
            var count = 0
            eachWord(text) { _, _ -> count++ }
            return count
        }

        private fun paragraphs(text: String): List<String> {
            val paragraphs = mutableListOf<String>()
            val lines = mutableListOf<String>()
            fun end() {
                if (lines.isNotEmpty()) paragraphs += lines.joinToString(" ")
                lines.clear()
            }
            for (line in text.lineSequence()) if (line.all { isSpace(it.code) }) end() else lines += line
            end()
            return paragraphs
        }

        /** The end of a line isn't the end of a sentence: text from a PDF or an email has one at the edge of the page. */
        private fun sentences(paragraph: String): Int {
            var count = 0
            var from = 0
            each(BreakIterator.getSentenceInstance(Locale.ENGLISH), paragraph) { _, end ->
                // "Dr. Smith" goes on. The system only knows that from what comes after the full stop.
                if (end < paragraph.length && endsInShortForm(paragraph, from, end)) return@each
                if (isWord(paragraph, from, end)) count++
                from = end
            }
            if (from < paragraph.length && isWord(paragraph, from, paragraph.length)) count++
            return count
        }

        private val shortForms = setOf("dr", "mr", "mrs", "ms", "prof", "st", "jr", "sr", "vs", "no", "fig", "gen", "sgt", "capt", "rev", "hon")

        private fun endsInShortForm(text: String, start: Int, end: Int): Boolean {
            val said = text.substring(start, end).trimEnd()
            if (!said.endsWith('.')) return false
            return said.dropLast(1).takeLastWhile { it.isLetter() }.lowercase(Locale.ROOT) in shortForms
        }
    }
}
