package tools.tinybench.android.core.text

import java.util.Locale

/**
 * The ways Case Converter can write a text. [title] is its name, written in itself. It never depends on the device's language, so a
 * name in code is the same everywhere.
 */
enum class LetterCase(val title: String) {
    UPPER("UPPER CASE"), LOWER("lower case"), TITLE("Title Case"), SENTENCE("Sentence case"), CAMEL("camelCase"), PASCAL("PascalCase"),
    SNAKE("snake_case"), KEBAB("kebab-case"), CONSTANT("CONSTANT_CASE"), DOT("dot.case"), ALTERNATING("aLtErNaTiNg");

    /** Each line is a title or a name of its own, so a list stays a list. */
    fun convert(text: String, goOn: () -> Unit = {}): String {
        fun joined(separator: String, change: (String, Int) -> String) =
            eachLine(text, goOn) { line -> words(line).mapIndexed { index, word -> change(word, index) }.joinToString(separator) }
        return when (this) {
            UPPER -> upper(text)
            LOWER -> lower(text)
            TITLE -> eachLine(text, goOn, ::title)
            SENTENCE -> sentences(text, goOn)
            CAMEL -> joined("") { word, index -> if (index == 0) lower(word) else capital(word) }
            PASCAL -> joined("") { word, _ -> capital(word) }
            SNAKE -> joined("_") { word, _ -> lower(word) }
            KEBAB -> joined("-") { word, _ -> lower(word) }
            CONSTANT -> joined("_") { word, _ -> upper(word) }
            DOT -> joined(".") { word, _ -> lower(word) }
            ALTERNATING -> alternate(text, goOn)
        }
    }

    /** The first three lines of what [convert] makes, or about 100 characters, without converting the rest. */
    fun beginning(text: String): String {
        val first = text.indices.firstOrNull { !TextCounts.isSpace(text[it].code) } ?: return ""
        var end = minOf(first + 100, text.length)
        if (end < text.length && text[end].isLowSurrogate()) end--
        val lines = text.substring(first, end).split('\n', limit = 4)
        if (lines.size > 3) {
            end = first + lines[0].length + lines[1].length + lines[2].length + 2
        } else if (end < text.length) {
            // Not in the middle of a word, where words have spaces.
            val space = (end - 1 downTo first).firstOrNull { TextCounts.isSpace(text[it].code) }
            if (space != null) end = space
        }
        val isAll = (end until text.length).all { TextCounts.isSpace(text[it].code) }
        return convert(text.substring(0, end)).trim { TextCounts.isSpace(it.code) } + if (isAll) "" else "…"
    }

    companion object {
        fun lower(text: String): String {
            val small = text.lowercase(Locale.ROOT)
            if ('Σ' !in text || small.length != text.length) return small
            // A sigma at the end of a word is another letter. Java and Android don't agree on where words end, so this decides.
            val fixed = StringBuilder(small)
            for (place in text.indices) if (text[place] == 'Σ') fixed[place] = if (isLast(text, place)) 'ς' else 'σ'
            return fixed.toString()
        }

        /** A letter right before it and none right after it, apart from marks and signs such as an apostrophe. */
        private fun isLast(text: String, place: Int): Boolean {
            var before = place
            while (before > 0) { val point = text.codePointBefore(before); if (!isIgnored(point)) break; before -= Character.charCount(point) }
            var after = place + 1
            while (after < text.length) { val point = text.codePointAt(after); if (!isIgnored(point)) break; after += Character.charCount(point) }
            return before > 0 && isCased(text.codePointBefore(before)) && !(after < text.length && isCased(text.codePointAt(after)))
        }

        private fun isCased(point: Int) = Character.isUpperCase(point) || Character.isLowerCase(point) || Character.isTitleCase(point)
        private fun isIgnored(point: Int) = point == '\''.code || point == '’'.code || point == '.'.code || point == ':'.code || point == '·'.code || when (Character.getType(point).toByte()) {
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT, Character.MODIFIER_SYMBOL -> true
            Character.MODIFIER_LETTER -> !isCased(point)
            else -> false
        }

        private fun upper(text: String) = text.uppercase(Locale.ROOT)

        /** The first letter large and the others small. "ß" becomes "Ss" there, not "SS". */
        private fun capital(word: String) = capitalFirst(lower(word))

        private fun capitalFirst(small: String): String {
            if (small.isEmpty()) return ""
            val length = Character.charCount(small.codePointAt(0))
            return titled(small.codePointAt(0)) + small.substring(length)
        }

        private fun titled(point: Int): String =
            if (point <= 0xFFFF) point.toChar().titlecase(Locale.ROOT) else String(Character.toChars(Character.toTitleCase(point)))

        fun isLetterOrNumber(point: Int): Boolean = when (Character.getType(point).toByte()) {
            Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER, Character.OTHER_LETTER,
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER,
            -> true
            else -> false
        }

        fun isMark(point: Int) = when (Character.getType(point).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }

        /** Accents and vowels that sit on the letter before them, and the invisible signs inside Persian and Indian words. */
        private fun goesOnWord(point: Int) = isMark(point) || point == 0x200C || point == 0x200D

        private inline fun eachPoint(text: String, use: (Int) -> Unit) {
            var place = 0
            while (place < text.length) {
                val point = text.codePointAt(place)
                use(point)
                place += Character.charCount(point)
            }
        }

        private fun eachLine(text: String, goOn: () -> Unit, change: (String) -> String) =
            text.lineSequence().map { goOn(); change(it) }.joinToString("\n")

        /** Also divides names that are written together: "parseHTTPResponse" has three words. */
        fun words(line: String): List<String> {
            val words = mutableListOf<String>()
            val word = StringBuilder()
            fun end() { if (word.isNotEmpty()) words += word.toString(); word.clear() }
            val points = line.codePoints().toArray()
            var before = -1
            for ((index, point) in points.withIndex()) {
                if (isLetterOrNumber(point)) {
                    if (before >= 0 && Character.isUpperCase(point)) {
                        val next = points.getOrNull(index + 1)
                        if (!Character.isUpperCase(before)) {
                            if (Character.isLowerCase(before) || !Character.isLetter(before)) end()
                        } else if (next != null && Character.isLowerCase(next)) {
                            end()
                        }
                    }
                    word.appendCodePoint(point)
                    before = point
                } else if (word.isNotEmpty() && goesOnWord(point)) {
                    word.appendCodePoint(point)
                } else {
                    end()
                    before = -1
                }
            }
            end()
            return words
        }

        private val smallWords = setOf("a", "an", "and", "as", "at", "but", "by", "for", "in", "of", "on", "or", "the", "to", "via", "vs")
        private fun isApostrophe(sign: Char) = sign == '\'' || sign == '’'

        private fun title(line: String): String {
            val made = StringBuilder()
            val word = StringBuilder()
            var isFirst = true
            fun end() {
                if (word.isEmpty()) return
                // "'tis" and "'quoted'" have their first letter after the sign.
                val signs = word.takeWhile(::isApostrophe)
                val rest = word.substring(signs.length)
                val plain = rest.trim(::isApostrophe)
                made.append(signs).append(if (!isFirst && plain in smallWords) rest else capitalFirst(rest))
                if (plain.isNotEmpty()) isFirst = false
                word.clear()
            }
            eachPoint(lower(line)) { point ->
                val isPart = isLetterOrNumber(point) || point == '\''.code || point == '’'.code || (word.isNotEmpty() && goesOnWord(point))
                if (isPart) word.appendCodePoint(point) else { end(); made.appendCodePoint(point) }
            }
            end()
            return made.toString()
        }

        /**
         * A sentence starts after a full stop and a space, or after a blank line. The end of a line isn't enough: text from a PDF or an
         * email has one at the edge of the page.
         */
        private fun sentences(text: String, goOn: () -> Unit): String {
            val made = StringBuilder(text.length)
            var starts = true
            var hasEnded = false
            var lineIsBlank = false
            var seen = 0
            eachPoint(lower(text)) { point ->
                if (++seen % 10_000 == 0) goOn()
                if (isLetterOrNumber(point)) {
                    if (starts) made.append(titled(point)) else made.appendCodePoint(point)
                    starts = false; hasEnded = false; lineIsBlank = false
                } else {
                    made.appendCodePoint(point)
                    if (point == '\n'.code) {
                        if (lineIsBlank || hasEnded) starts = true
                        lineIsBlank = true
                    } else if (TextCounts.isSpace(point)) {
                        if (hasEnded) starts = true
                    } else {
                        lineIsBlank = false
                        if (point == '.'.code || point == '!'.code || point == '?'.code) hasEnded = true
                        else if (point > 0xFFFF || point.toChar() !in "\"'”’»)]") hasEnded = false
                    }
                }
            }
            return made.toString()
        }

        /** Every second character is large, and spaces count too, as on the site. */
        private fun alternate(text: String, goOn: () -> Unit): String {
            val made = StringBuilder(text.length)
            val breaks = java.text.BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
            var start = breaks.first()
            var end = breaks.next()
            var count = 0
            while (end != java.text.BreakIterator.DONE) {
                if (count % 10_000 == 0) goOn()
                val character = text.substring(start, end)
                made.append(if (count++ % 2 == 1) upper(character) else lower(character))
                start = end
                end = breaks.next()
            }
            return made.toString()
        }
    }
}
