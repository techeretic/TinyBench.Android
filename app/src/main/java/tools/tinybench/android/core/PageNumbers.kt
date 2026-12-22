package tools.tinybench.android.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import java.io.File

/** Page numbers to put on a PDF: what they say, and where. */
data class PageNumbers(
    val edge: Edge = Edge.BOTTOM,
    val side: Side = Side.MIDDLE,
    val style: Style = Style.PLAIN,
    /** What the first page with a number gets. */
    val first: Int = 1,
    /** The first page is a cover, and gets none. The page after it gets the first number. */
    val skipsCover: Boolean = false,
) {
    enum class Edge { TOP, BOTTOM }
    enum class Side { LEFT, MIDDLE, RIGHT }

    enum class Style {
        PLAIN, PAGE, TOTAL;

        fun text(number: Int, last: Int) = when (this) { PLAIN -> "$number"; PAGE -> "Page $number"; TOTAL -> "$number of $last" }
    }

    private val cover get() = if (skipsCover) 1 else 0

    /** The pages that get a number, starting at 1. */
    fun pages(count: Int): List<Int> = (1 + cover..count).toList()

    /**
     * What a page says, or null if it gets no number. The total is the last number, not how many pages there are, so it never
     * says "12 of 10".
     */
    fun text(page: Int, count: Int): String? = if (page <= cover) null else style.text(first + page - 1 - cover, first + count - 1 - cover)

    /** Saves a copy of a PDF with numbers. If no page gets one, it is just a copy. */
    fun add(file: File, to: File, goOn: (Float) -> Unit = {}): PdfStamper.Result {
        val count = PdfFiles.inspect(file).pages
        val pages = pages(count)
        if (pages.isEmpty()) return PdfStamper.Result(PdfFiles.rotate(file, emptyList(), 0, to), false)
        return PdfStamper.stamp(file, pages, to, goOn) { canvas, page -> draw(canvas, page.number, count, page.width, page.height) }
    }

    /** Draws a page's number on a page of this size, as people see it. */
    fun draw(canvas: Canvas, page: Int, count: Int, width: Float, height: Float) {
        val text = text(page, count) ?: return
        val scale = scale(width, height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.SANS_SERIF
            textSize = 11 * scale
            color = Color.rgb(51, 51, 51)
        }.apart(text)
        val margin = 28 * scale
        val long = paint.measureText(text)
        val x = when (side) { Side.LEFT -> margin; Side.MIDDLE -> (width - long) / 2; Side.RIGHT -> width - margin - long }
        // How high a digit is.
        val high = Rect().also { paint.getTextBounds("0", 0, 1, it) }.height()
        canvas.drawText(text, x, if (edge == Edge.BOTTOM) height - margin else margin + high, paint)
    }

    companion object {
        /** From what someone typed: 1 to 6 digits, or null. */
        fun number(typed: String): Int? = typed.trim().takeIf { text -> text.length in 1..6 && text.all { it.isDigit() } }
            ?.fold(0) { all, digit -> all * 10 + digit.digitToInt() }

        /** Numbers are the same size on all paper up to A3. A photo as a page can be ten times as large, and a label tiny. */
        private fun scale(width: Float, height: Float): Float {
            val short = minOf(width, height)
            return if (short > 842) short / 842 else minOf(short / 200, 1f)
        }
    }
}
