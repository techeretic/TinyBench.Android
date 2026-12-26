package tools.tinybench.android.core.text

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

/** Turns titles into slugs for web addresses, one for each line. It never depends on the device's language. */
data class SlugMaker(
    val separator: Separator = Separator.HYPHEN,
    val lowercases: Boolean = true,
    val dropsSmallWords: Boolean = false,
    /** In whole characters. 0 is no limit. */
    val longest: Int = 0,
) {
    enum class Separator(val sign: String) { HYPHEN("-"), UNDERSCORE("_"), DOT(".") }

    /**
     * [text] has all of them. An empty line stays one, so they can go next to their titles in a table. [skipped] are lines with something
     * on them, but no letters or numbers.
     */
    data class Slugs(val text: String = "", val count: Int = 0, val skipped: Int = 0, val first: List<String> = emptyList())

    fun slugs(text: String, goOn: () -> Unit = {}): Slugs {
        val lines = mutableListOf<String>()
        val first = mutableListOf<String>()
        var count = 0
        var skipped = 0
        for (line in text.split('\n', '\r')) {
            goOn()
            val slug = slug(line, goOn)
            lines += slug
            if (slug.isNotEmpty()) {
                count++
                if (first.size < MOST) first += slug
            } else if (!line.all { it == ' ' || it == '\t' }) {
                skipped++
            }
        }
        return Slugs(if (first.isEmpty()) "" else lines.joinToString("\n"), count, skipped, first)
    }

    fun slug(title: String, goOn: () -> Unit = {}): String {
        var words = words(title, goOn)
        if (dropsSmallWords && words.size > 2) words.filter { it.lowercase(Locale.ROOT) !in smallWords }.let { if (it.isNotEmpty()) words = it }
        var slug = words.joinToString(separator.sign)
        if (lowercases) slug = LetterCase.lower(slug)
        // Back to how people type them: "が" is one sign again, not two.
        slug = Normalizer.normalize(slug, Normalizer.Form.NFC)
        return if (longest > 0) cut(slug) else slug
    }

    /** At a separator, unless that would lose half of what fits. Then in a word, but never in a character. */
    private fun cut(slug: String): String {
        val breaks = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(slug) }
        val places = mutableListOf(0)
        while (places.size <= longest) places += breaks.next().takeIf { it != BreakIterator.DONE } ?: return slug
        if (places.last() == slug.length) return slug
        val start = slug.substring(0, places[longest])
        val last = start.lastIndexOf(separator.sign)
        return if (last >= 0 && places.indexOf(last) * 2 > longest) start.substring(0, last) else start
    }

    companion object {
        /** How many are in `first`, as a screen can't show thousands. */
        const val MOST = 20

        private val smallWords = ("a an and are as at be but by for from how in into is it of on or the this to was what when where who why " +
            "with your").split(" ").toSet()

        private val special = mapOf(
            'ß' to "ss", 'æ' to "ae", 'Æ' to "AE", 'ø' to "o", 'Ø' to "O", 'œ' to "oe", 'Œ' to "OE", 'đ' to "d", 'ð' to "d", 'Đ' to "D",
            'ł' to "l", 'Ł' to "L", 'þ' to "th", '&' to " and ", '@' to " at ", '%' to " percent ", '+' to " plus ",
        )

        /**
         * Without accents. The site also ends a word at the vowel signs of Hindi, Thai and others, and at the marks on "が" and "أ". Here
         * they belong to the letter before them.
         */
        private fun words(title: String, goOn: () -> Unit): List<String> {
            val plain = StringBuilder(title.length)
            for (sign in title) special[sign]?.let(plain::append) ?: plain.append(sign)
            val parts = Normalizer.normalize(plain, Normalizer.Form.NFKD)
            val words = mutableListOf<String>()
            val word = StringBuilder()
            var before = 0
            var place = 0
            var seen = 0
            while (place < parts.length) {
                if (++seen % 10_000 == 0) goOn()
                val point = parts.codePointAt(place)
                place += Character.charCount(point)
                when {
                    point in 0x300..0x36F || point == '\''.code || point == '’'.code -> Unit
                    LetterCase.isLetterOrNumber(point) || (word.isNotEmpty() && isVowelSign(point) && !isVariant(point)) -> {
                        word.appendCodePoint(point)
                        before = point
                    }
                    word.isNotEmpty() && isInvisible(point, before) -> Unit
                    word.isNotEmpty() -> { words += word.toString(); word.clear() }
                }
            }
            if (word.isNotEmpty()) words += word.toString()
            return words
        }

        /** Nonspacing and spacing marks. The ring around "1️⃣" isn't part of the digit. */
        private fun isVowelSign(point: Int) = Character.getType(point).toByte().let { it == Character.NON_SPACING_MARK || it == Character.COMBINING_SPACING_MARK }

        private fun isVariant(point: Int) = point in 0xFE00..0xFE0F || point in 0xE0100..0xE01EF || point in 0x180B..0x180D || point == 0x180F

        /** The signs that take the vowel off a letter in the scripts of India and its neighbours. */
        private val viramas = setOf(
            0x94D, 0x9CD, 0xA4D, 0xACD, 0xB4D, 0xBCD, 0xC4D, 0xCCD, 0xD3B, 0xD3C, 0xD4D, 0xDCA, 0xE3A, 0xEBA, 0xF84, 0x1039, 0x103A, 0x1714, 0x1734,
            0x17D2, 0x1A60, 0x1B44, 0x1BAA, 0x1BAB, 0x1BF2, 0x1BF3, 0xA806, 0xA8C4, 0xA953, 0xA9C0, 0xAAF6, 0xABED,
        )

        /**
         * Says how the sign before it looks, inside a word: left out, as nobody could type it in an address. After other letters, as in
         * Persian, a joiner divides words.
         */
        private fun isInvisible(point: Int, before: Int) = if (point == 0x200C || point == 0x200D) before in viramas else isVariant(point)
    }
}
