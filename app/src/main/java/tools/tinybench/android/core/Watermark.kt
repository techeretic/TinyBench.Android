package tools.tinybench.android.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.icu.text.BreakIterator
import androidx.core.graphics.withTranslation
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Text to put across a PDF's pages, such as "DRAFT", and how it looks. */
data class Watermark(
    val text: String = "CONFIDENTIAL",
    val direction: Direction = Direction.DIAGONAL,
    val size: Size = Size.MEDIUM,
    val strength: Strength = Strength.MEDIUM,
    val ink: Ink = Ink.RED,
) {
    /** From the bottom left corner to the top right one, or level. */
    enum class Direction { DIAGONAL, STRAIGHT }

    /** In points, on A4 or Letter. */
    enum class Size(val points: Float) { SMALL(36f), MEDIUM(60f), LARGE(96f) }
    enum class Strength(val alpha: Float) { LIGHT(0.12f), MEDIUM(0.25f), STRONG(0.5f) }
    enum class Ink(val color: Int) { RED(Color.rgb(214, 48, 48)), GRAY(Color.rgb(89, 89, 89)), BLUE(Color.rgb(26, 77, 204)), BLACK(Color.BLACK) }

    /** What is wrong with the text. */
    sealed interface Problem {
        data object NothingToSee : Problem
        data object TooLong : Problem
        /** The system has no letters for this. */
        data class CannotDraw(val text: String) : Problem
    }

    /** The text without needless spaces. Where it breaks into lines depends on the page. */
    val line: String get() = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    /** Null if the text can be used. */
    val problem: Problem? get() {
        val line = line
        return when {
            line.codePoints().noneMatch(::canBeSeen) -> Problem.NothingToSee
            pieces(line, BreakIterator.getCharacterInstance()).size > MOST_CHARACTERS -> Problem.TooLong
            else -> WatermarkDrawing.missing(line)?.let(Problem::CannotDraw)
        }
    }

    /** Saves a copy of a PDF with the text on every page. */
    fun add(file: File, to: File, goOn: (Float) -> Unit = {}): PdfStamper.Result {
        val drawing = WatermarkDrawing(this)
        return PdfStamper.stamp(file, (1..PdfFiles.inspect(file).pages).toList(), to, goOn, { it.width to it.height }) { canvas, page ->
            drawing.draw(canvas, page.width, page.height)
        }
    }

    companion object {
        const val MOST_CHARACTERS = 200

        private fun canBeSeen(letter: Int) = when (Character.getType(letter).toByte()) {
            Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.UNASSIGNED, Character.LINE_SEPARATOR,
            Character.PARAGRAPH_SEPARATOR, Character.SPACE_SEPARATOR -> false
            else -> !UCharacter.hasBinaryProperty(letter, UProperty.DEFAULT_IGNORABLE_CODE_POINT) && letter != 0x2800
        }

        fun pieces(text: String, breaks: BreakIterator): List<String> {
            breaks.setText(text)
            val found = mutableListOf<String>()
            var start = breaks.first()
            while (true) {
                val end = breaks.next()
                if (end == BreakIterator.DONE) return found
                found += text.substring(start, end)
                start = end
            }
        }
    }
}

/** A watermark's text, ready to be drawn on pages of any size. The text must have no problem. */
class WatermarkDrawing(private val watermark: Watermark) {
    /** The text on one or more lines, at [FONT_SIZE], and where each starts, with 0, 0 in the middle. */
    private class Block(val lines: List<Triple<String, Float, Float>>, val width: Float, val height: Float)

    private val paint = paint(watermark.line).apply { color = watermark.ink.color }

    /** From one line to many. */
    private val blocks = blocks(watermark.line)

    /** Whether the text is smaller on this page than people chose, as it wouldn't fit. */
    fun isShrunk(width: Float, height: Float) = layout(width, height).second < wanted(width, height) * 0.99f

    /** Draws the text in the middle of a page of this size, as people see it. */
    fun draw(canvas: Canvas, width: Float, height: Float) {
        val (block, scale) = layout(width, height)
        canvas.withTranslation(width / 2, height / 2) {
            rotate(-Math.toDegrees(angle(width, height)).toFloat())
            scale(scale, scale)
            // As one see-through layer: in some languages letters overlap, and would be darker there.
            val room = RectF(-block.width / 2, -block.height / 2, block.width / 2, block.height / 2).apply { inset(-FONT_SIZE / 2, -FONT_SIZE / 2) }
            saveLayerAlpha(room, (watermark.strength.alpha * 255).toInt())
            for ((line, x, y) in block.lines) drawText(line, x, y, paint)
            restore()
        }
    }

    private fun angle(width: Float, height: Float) =
        if (watermark.direction == Watermark.Direction.DIAGONAL) atan2(height.toDouble(), width.toDouble()) else 0.0

    /** In proportion to the page: a photo as a page can be ten times as large as A4. */
    private fun wanted(width: Float, height: Float) = watermark.size.points * minOf(width, height) / 595 / FONT_SIZE

    /** More lines are only better if the text gets clearly larger that way. */
    private fun layout(width: Float, height: Float): Pair<Block, Float> {
        val angle = angle(width, height)
        val margin = minOf(width, height) * 0.05f
        var best = blocks[0] to 0f
        for (block in blocks) {
            val wide = (block.width * cos(angle) + block.height * sin(angle)).toFloat()
            val high = (block.width * sin(angle) + block.height * cos(angle)).toFloat()
            val scale = minOf(wanted(width, height), (width - 2 * margin) / wide, (height - 2 * margin) / high)
            if (scale > best.second * 1.15f) best = block to scale
        }
        return best
    }

    private fun blocks(text: String): List<Block> {
        val words = Watermark.pieces(text, BreakIterator.getLineInstance())
        val whole = paint.measureText(text)
        val blocks = mutableListOf(block(listOf(text)))
        for (count in 2..MOST_LINES) {
            // Lines are rarely all as long, so they get a little more room.
            for (room in listOf(1.05f, 1.2f, 1.4f)) {
                val lines = lines(words, whole / count * room) ?: continue
                if (lines.size == count) { blocks += block(lines); break }
            }
        }
        return blocks
    }

    /** Null if a word doesn't fit, as lines never end in the middle of one. */
    private fun lines(words: List<String>, room: Float): List<String>? {
        val lines = mutableListOf<String>()
        var line = ""
        for (word in words) {
            if (paint.measureText((line + word).trimEnd()) <= room) { line += word; continue }
            if (paint.measureText(word.trimEnd()) > room) return null
            lines += line.trimEnd()
            line = word
        }
        return lines + line.trimEnd()
    }

    /** Puts lines below each other, each in the middle, as far apart as their ink needs: some languages are much higher than Latin. */
    private fun block(lines: List<String>): Block {
        val inks = lines.map { line -> Rect().also { paint.getTextBounds(line, 0, line.length, it) } }
        val step = maxOf(FONT_SIZE * 1.05f, inks.zipWithNext { above, below -> above.bottom - below.top + FONT_SIZE * 0.2f }.maxOrNull() ?: 0f)
        val top = inks.indices.minOf { inks[it].top + it * step }
        val bottom = inks.indices.maxOf { inks[it].bottom + it * step }
        val placed = lines.mapIndexed { index, line -> Triple(line, -inks[index].exactCenterX(), index * step - (top + bottom) / 2) }
        // Something always has a size, so that nothing is divided by 0.
        return Block(placed, maxOf(inks.maxOf { it.width() }.toFloat(), FONT_SIZE / 2), maxOf(bottom - top, FONT_SIZE / 2))
    }

    companion object {
        private const val FONT_SIZE = 100f
        private const val MOST_LINES = 8

        private fun paint(text: String) = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = FONT_SIZE }.apart(text)

        /** Goes with the letter before it, or is a space. */
        private fun isJoined(letter: Int) = Character.isWhitespace(letter) || UCharacter.hasBinaryProperty(letter, UProperty.DEFAULT_IGNORABLE_CODE_POINT) ||
            Character.getType(letter).toByte() in listOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK)

        /** The first part that no font has letters for. It would be drawn as boxes. */
        fun missing(text: String): String? = paint(text).let { paint ->
            Watermark.pieces(text, BreakIterator.getCharacterInstance()).find { letter ->
                // One at a time: put together, some languages take more than one glyph, which counts as none.
                letter.codePoints().anyMatch { !isJoined(it) && !paint.hasGlyph(String(Character.toChars(it))) }
            }
        }
    }
}
