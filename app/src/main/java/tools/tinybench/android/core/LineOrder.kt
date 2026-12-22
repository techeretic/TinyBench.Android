package tools.tinybench.android.core

import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition

/** Puts the words of a line in the order people read them. PdfBox does that for letters only. */
object LineOrder {
    class Word(val text: String, val left: Float)

    /** [words] are of one line. Lines without right-to-left words stay as they are. */
    fun read(words: List<Word>): List<String> {
        val ways = words.map { way(it.text) }
        val rightToLeft = ways.count { it == RIGHT_TO_LEFT }
        if (rightToLeft == 0) return words.map { it.text }
        val main = if (rightToLeft >= ways.count { it == LEFT_TO_RIGHT }) RIGHT_TO_LEFT else LEFT_TO_RIGHT
        val order = words.indices.sortedBy { if (main == RIGHT_TO_LEFT) -words[it].left else words[it].left }
        // Words that go the other way are read the other way, with numbers between them.
        val result = mutableListOf<Int>()
        var index = 0
        while (index < order.size) {
            if (ways[order[index]] != -main) { result += order[index++]; continue }
            var end = index
            for (next in index until order.size) {
                if (ways[order[next]] == main) break
                if (ways[order[next]] == -main) end = next
            }
            result += order.subList(index, end + 1).reversed()
            index = end + 1
        }
        return result.map { words[it].text }
    }

    private const val LEFT_TO_RIGHT = 1
    private const val RIGHT_TO_LEFT = -1

    /** The way of the first letter that has one, or 0, as for numbers. */
    private fun way(word: String): Int {
        for (letter in word.codePoints()) when (Character.getDirectionality(letter)) {
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return LEFT_TO_RIGHT
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return RIGHT_TO_LEFT
        }
        return 0
    }
}

/** PdfBox's reader of text, with the words of each line in reading order. */
class PageReader(page: Int) : PDFTextStripper() {
    private val line = mutableListOf<LineOrder.Word>()

    init { startPage = page; endPage = page }

    override fun writeString(text: String, positions: List<TextPosition>) {
        line += LineOrder.Word(spaced(text, positions), positions.minOfOrNull { it.xDirAdj } ?: 0f)
    }

    /** Korean has spaces, but its letters are so wide that PdfBox takes them for nothing. Many files only leave a gap there. */
    private fun spaced(text: String, positions: List<TextPosition>): String {
        if (text.none(::isKorean) || positions.joinToString("") { it.unicode } != text) return text
        return positions.indices.joinToString("") { index ->
            val letter = positions[index]
            val before = positions.getOrNull(index - 1)
            val isApart = before != null && (letter.unicode + before.unicode).any(::isKorean) && !(letter.unicode + before.unicode).any { it.isWhitespace() } &&
                letter.xDirAdj - before.xDirAdj - before.widthDirAdj > letter.fontSizeInPt * 0.17f
            if (isApart) " ${letter.unicode}" else letter.unicode
        }
    }

    private fun isKorean(letter: Char) = letter in '\uAC00'..'\uD7A3'

    /** The words are put together once the line is complete. */
    override fun writeWordSeparator() = Unit

    override fun writeLineSeparator() { writeLine(); super.writeLineSeparator() }
    override fun writeParagraphEnd() { writeLine(); super.writeParagraphEnd() }
    override fun writePageEnd() { writeLine(); super.writePageEnd() }

    private fun writeLine() {
        if (line.isEmpty()) return
        output.write(LineOrder.read(line).joinToString(wordSeparator))
        line.clear()
    }
}
