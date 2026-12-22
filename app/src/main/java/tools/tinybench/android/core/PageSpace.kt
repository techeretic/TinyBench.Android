package tools.tinybench.android.core

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import kotlin.math.abs

/** A page the way people see it, turned and cropped, whatever it is like in the file. */
class PageSpace(page: PDPage) {
    private val box: PDRectangle = page.cropBox.takeIf { it.width > 0 && it.height > 0 } ?: page.mediaBox
    private val turn = page.rotation.mod(360)
    val size = if (turn % 180 == 0) PageSize(box.width, box.height) else PageSize(box.height, box.width)

    /** A point that counts from the bottom left of the crop. */
    private fun cropped(x: Float, y: Float) = when (turn) {
        90 -> y to x
        180 -> box.width - x to y
        270 -> box.height - y to box.width - x
        else -> x to box.height - y
    }

    /** Where something in the page's own coordinates is. */
    fun shown(own: PDRectangle) = around(
        listOf(own.lowerLeftX to own.lowerLeftY, own.upperRightX to own.upperRightY).map { cropped(it.first - box.lowerLeftX, it.second - box.lowerLeftY) },
    )

    /** From the page as people see it, counted from the bottom left, to the page's own coordinates. */
    val toPage = when (turn) {
        90 -> Matrix(0f, 1f, -1f, 0f, box.upperRightX, box.lowerLeftY)
        180 -> Matrix(-1f, 0f, 0f, -1f, box.upperRightX, box.upperRightY)
        270 -> Matrix(0f, -1f, 1f, 0f, box.lowerLeftX, box.upperRightY)
        else -> Matrix(1f, 0f, 0f, 1f, box.lowerLeftX, box.lowerLeftY)
    }
    /** Only how it is turned. */
    val turned get() = Matrix(toPage.scaleX, toPage.shearY, toPage.shearX, toPage.scaleY, 0f, 0f)

    /** The page's own coordinates of a place that people see. */
    fun own(shown: Frame): PDRectangle {
        val from = toPage.transformPoint(shown.left, size.height - shown.bottom)
        val to = toPage.transformPoint(shown.right, size.height - shown.top)
        return PDRectangle(minOf(from.x, to.x), minOf(from.y, to.y), abs(to.x - from.x), abs(to.y - from.y))
    }

    /** Where a letter is, with room for what sticks out. */
    fun shown(letter: TextPosition): Frame {
        val at = letter.textMatrix
        val points = listOf(at.translateX to at.translateY, letter.endX to letter.endY).flatMap { (x, y) ->
            listOf(-0.3f, 1f).map { cropped(x + at.shearX * it, y + at.scaleY * it) }
        }
        return around(points)
    }

    private fun around(points: List<Pair<Float, Float>>) =
        Frame(points.minOf { it.first }, points.minOf { it.second }, points.maxOf { it.first }, points.maxOf { it.second })
}

/** The text of a page, with the place of every letter. */
class PageLetters(document: PDDocument, number: Int) {
    val space = PageSpace(document.getPage(number - 1))
    val text = StringBuilder()
    /** For each letter of [text]. Nothing for spaces and line breaks that aren't in the file. */
    private val frames = ArrayList<Frame?>()

    init {
        object : PageReader(number) {
            override fun onLine(words: List<LineOrder.Word>) {
                if (text.isNotEmpty()) add("\n", null)
                words.forEachIndexed { index, word ->
                    if (index > 0) add(" ", null)
                    val places = word.positions.map { space.shown(it) }
                    if (word.positions.joinToString("") { it.unicode } == word.text) {
                        word.positions.forEachIndexed { letter, position -> add(position.unicode, places[letter]) }
                    } else {
                        // Its letters were put in another order, so each stands for the whole word.
                        add(word.text, places.reduceOrNull(Frame::with))
                    }
                }
            }
        }.getText(document)
    }

    private fun add(letters: String, frame: Frame?) {
        text.append(letters)
        repeat(letters.length) { frames += frame }
    }

    /** One for each line these letters are on. */
    fun frames(range: IntRange): List<Frame> {
        val lines = mutableListOf<MutableList<Frame>>(mutableListOf())
        for (index in range) if (text[index] == '\n') lines += mutableListOf<Frame>() else frames[index]?.let { lines.last() += it }
        return lines.mapNotNull { it.reduceOrNull(Frame::with) }
    }

    /** The text that has its middle in this place, line by line. */
    fun under(area: Frame): List<String> = buildString {
        for (index in frames.indices) {
            val frame = frames[index]
            if (text[index] == '\n') append('\n') else if (frame == null) append(' ') else if (area.contains(frame.middleX, frame.middleY)) append(text[index])
        }
    }.lines().map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }
}
