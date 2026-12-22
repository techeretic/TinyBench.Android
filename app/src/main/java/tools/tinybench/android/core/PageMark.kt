package tools.tinybench.android.core

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextDirectionHeuristics
import androidx.core.graphics.withSave

/** The colors to sign with. */
enum class SigningInk(val color: Int) { BLACK(0xFF111111.toInt()), BLUE(0xFF1A3FB5.toInt()) }

/** What goes on a page. Its text or signature isn't saved anywhere else. */
sealed interface PageMark {
    fun draw(canvas: Canvas, area: RectF)

    data class Signed(val signature: Signature) : PageMark { override fun draw(canvas: Canvas, area: RectF) = signature.draw(canvas, area) }
    data class Words(val text: PlacedText) : PageMark { override fun draw(canvas: Canvas, area: RectF) = text.draw(canvas, area) }
}

/** A date, a name or another text to put on a page, on one or more lines. It stays text: it can be selected and found. */
class PlacedText(typed: String, val ink: SigningInk) {
    val text = typed.trim()

    override fun equals(other: Any?) = other is PlacedText && other.text == text && other.ink == ink
    override fun hashCode() = text.hashCode() * 31 + ink.hashCode()

    sealed interface Problem {
        data object NothingToSee : Problem
        data object TooLong : Problem
        data class CannotDraw(val text: String) : Problem
    }

    /** Null if it can be used. */
    val problem: Problem? get() = when {
        text.isEmpty() -> Problem.NothingToSee
        text.length > MOST_CHARACTERS -> Problem.TooLong
        else -> WatermarkDrawing.missing(text)?.let(Problem::CannotDraw)
    }

    private class Line(val text: String, val x: Float, val y: Float)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { typeface = Typeface.SANS_SERIF; textSize = FONT_SIZE; color = ink.color }.apart(text)
    private val lines: List<Line>
    private val width: Float
    private val height: Float

    init {
        val typed = text.lines()
        val wide = typed.maxOf { paint.measureText(it) }.coerceAtLeast(1f)
        val font = paint.fontMetrics
        val ink = Rect()
        var top = 0f
        lines = typed.map { line ->
            paint.getTextBounds(line, 0, line.length, ink)
            // Some letters reach outside of what their font says.
            val base = top + maxOf(-font.ascent, -ink.top.toFloat())
            top = base + maxOf(font.descent, ink.bottom.toFloat()) + FONT_SIZE * 0.1f
            // Languages that go from right to left start there.
            val isRight = TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(line, 0, line.length)
            Line(line, if (isRight) wide - paint.measureText(line) else 0f, base)
        }
        width = wide
        height = top
    }

    /** How large it is with letters of this size. */
    fun size(points: Float) = PageSize(width * points / FONT_SIZE, height * points / FONT_SIZE)

    /** How large its letters are in a box of this height. */
    fun points(height: Float) = height / this.height * FONT_SIZE

    /** Fills the area, which has the shape that [size] says. */
    fun draw(canvas: Canvas, area: RectF) = canvas.withSave {
        translate(area.left, area.top)
        scale(area.width() / width, area.height() / height)
        for (line in lines) drawText(line.text, line.x, line.y, paint)
    }

    companion object {
        const val MOST_CHARACTERS = 2000
        /** In points, for something new. */
        const val USUAL_SIZE = 12f
        private const val FONT_SIZE = 100f
    }
}
