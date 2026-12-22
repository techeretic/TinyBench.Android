package tools.tinybench.android.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.icu.text.BreakIterator
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withTranslation
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws what a form field says, much the way the form wants it: its kind of font, size, color and side. Any language works. All
 * of it draws in a box from 0, 0 at the top left to `room`.
 */
class FieldPaint(look: String?, private val side: Int, fonts: Map<String, String>) {
    /** The box around a field. [sign] is the one for "on", from a font of signs. */
    class Box(val fill: Int?, val line: Int?, val width: Float, val isRound: Boolean, val sign: String)

    private var face: Typeface = Typeface.SANS_SERIF
    /** 0 means as large as fits. */
    private var size = 0f
    private var color = Color.BLACK

    init {
        // A bit of PDF, such as "/Helv 12 Tf 0 g".
        val numbers = mutableListOf<Float>()
        var name = ""
        for (word in Regex("/[^\\s/\\[\\]()<>]*|[^\\s/\\[\\]()<>]+").findAll(look.orEmpty()).map { it.value }) {
            if (word.startsWith("/")) { name = word.drop(1); continue }
            val number = word.toFloatOrNull()
            if (number != null) { numbers += number; continue }
            if (word == "Tf") {
                face = face(fonts[name] ?: name)
                size = numbers.lastOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 500f) ?: 0f
            } else if (word in listOf("g", "rg", "k")) color(numbers)?.let { color = it }
            numbers.clear()
        }
    }

    private fun paint(points: Float, text: String) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).also { it.typeface = face; it.color = color; it.textSize = points }.apart(text)

    fun draw(box: Box, room: PageSize, canvas: Canvas) {
        val inset = box.width / 2
        if (room.width <= box.width || room.height <= box.width) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = box.width }
        for ((ink, style) in listOf(box.fill to Paint.Style.FILL, box.line.takeIf { box.width > 0 } to Paint.Style.STROKE)) {
            paint.color = ink ?: continue
            paint.style = style
            if (box.isRound) canvas.drawOval(inset, inset, room.width - inset, room.height - inset, paint)
            else canvas.drawRect(inset, inset, room.width - inset, room.height - inset, paint)
        }
    }

    /** On one line in the middle. It gets smaller if it wouldn't fit, so that all of it can be read. */
    fun drawLine(text: String, room: PageSize, border: Float, canvas: Canvas) {
        val line = text.lines().joinToString(" ")
        val margin = 2 + border
        val space = room.width - 2 * margin
        val tall = room.height - 2 * border
        if (line.isEmpty() || space <= 0 || tall <= 0) return
        val paint = paint(if (size > 0) size else min(tall / 1.15f, 16f), line)
        val wide = paint.measureText(line)
        if (wide > space) paint.textSize *= space / wide * 0.995f
        val width = paint.measureText(line)
        put(line, when (side) { 1 -> (room.width - width) / 2; 2 -> room.width - margin - width; else -> margin }, paint, room, tall, canvas)
    }

    /** Each character in a box of its own, as for a date or a number. */
    fun drawCells(text: String, count: Int, room: PageSize, border: Float, canvas: Canvas) {
        val cell = room.width / count
        val tall = room.height - 2 * border
        val letters = Watermark.pieces(text, BreakIterator.getCharacterInstance()).take(count)
        val points = min(if (size > 0) size else tall / 1.15f, cell * 1.3f)
        if (points <= 0) return
        val start = when (side) { 1 -> (count - letters.size) / 2; 2 -> count - letters.size; else -> 0 }
        letters.forEachIndexed { index, letter ->
            val paint = paint(points, letter)
            put(letter, (start + index + 0.5f) * cell - paint.measureText(letter) / 2, paint, room, tall, canvas)
        }
    }

    /** On as many lines as it takes, from the top, and smaller if they wouldn't fit. */
    fun drawLines(text: String, room: PageSize, border: Float, canvas: Canvas) {
        val margin = 2 + border
        val width = room.width - 2 * margin
        val height = room.height - 2 * margin
        if (text.isEmpty() || width <= 4 || height <= 2) return
        var points = if (size > 0) size else 12f
        var layout = layout(text, width, points)
        while (layout.height > height * FINE && points > 1) {
            points *= 0.94f
            layout = layout(text, width, points)
        }
        canvas.withTranslation(margin, margin) { scale(1 / FINE, 1 / FINE); layout.draw(this) }
    }

    /** Lines are laid out in whole numbers, so larger ones are more exact. */
    private fun layout(text: String, width: Float, points: Float) =
        StaticLayout.Builder.obtain(text, 0, text.length, paint(points * FINE, text), (width * FINE).toInt()).setIncludePad(false).setUseLineSpacingFromFallbacks(true)
            .setAlignment(when (side) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }).build()

    /** All options of a list, from the first one that is chosen if they don't all fit. */
    fun drawList(names: List<String>, chosen: Set<Int>, room: PageSize, border: Float, canvas: Canvas) {
        val paint = paint(if (size > 0) size else 12f, names.joinToString(""))
        val step = paint.textSize * 1.2f
        val rows = max(((room.height - 2 * border) / step).toInt(), 1)
        val first = if (names.size <= rows) 0 else min(chosen.minOrNull() ?: 0, names.size - rows)
        val mark = Paint().apply { color = 0xFF99BFDB.toInt() }
        names.drop(first).take(rows).forEachIndexed { row, name ->
            val top = border + row * step
            if (first + row in chosen) canvas.drawRect(border, top, room.width - border, top + step, mark)
            canvas.drawText(name, 2 + border, top + paint.textSize * 0.95f, paint)
        }
    }

    /** The sign in a checkbox or a radio button that is on. */
    fun drawSign(sign: String, room: PageSize, canvas: Canvas) {
        val side = min(room.width, room.height)
        fun x(part: Float) = room.width / 2 + part * side
        fun y(part: Float) = room.height / 2 + part * side
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color; it.strokeWidth = side * 0.12f }
        fun line(vararg points: Pair<Float, Float>) = Path().apply { points.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x(x), y(y)) else lineTo(x(x), y(y)) } }
        when (sign) {
            "l" -> canvas.drawCircle(x(0f), y(0f), side / 4, paint)
            "n" -> canvas.drawRect(x(-0.25f), y(-0.25f), x(0.25f), y(0.25f), paint)
            "u" -> canvas.drawPath(line(0f to -0.32f, 0.32f to 0f, 0f to 0.32f, -0.32f to 0f), paint)
            else -> {
                paint.style = Paint.Style.STROKE
                val lines = if (sign == "8") listOf(line(-0.28f to -0.28f, 0.28f to 0.28f), line(-0.28f to 0.28f, 0.28f to -0.28f)) else listOf(line(-0.3f to 0f, -0.08f to 0.24f, 0.32f to -0.28f))
                for (one in lines) canvas.drawPath(one, paint)
            }
        }
    }

    /** In the middle between top and bottom, and smaller if its letters are taller than the field. */
    private fun put(line: String, x: Float, paint: Paint, room: PageSize, tall: Float, canvas: Canvas) {
        val ink = Rect()
        paint.getTextBounds(line, 0, line.length, ink)
        if (ink.height() > tall && ink.height() > 2) paint.textSize *= tall / ink.height()
        val font = paint.fontMetrics
        paint.getTextBounds(line, 0, line.length, ink)
        val base = (room.height - font.ascent - font.descent) / 2
        // Some languages go further up or down than the font says.
        val most = (room.height + tall) / 2 - ink.bottom
        val least = (room.height - tall) / 2 - ink.top
        canvas.drawText(line, x, if (least <= most) base.coerceIn(least, most) else base, paint)
    }

    companion object {
        private const val FINE = 10f

        private fun face(font: String): Typeface {
            val name = font.lowercase()
            val isBold = "bold" in name || "black" in name || name == "hebo"
            val isSlanted = "italic" in name || "oblique" in name
            val family = when {
                "cour" in name || "mono" in name -> Typeface.MONOSPACE
                "times" in name || ("serif" in name && "sans" !in name) || name.startsWith("ti") -> Typeface.SERIF
                else -> Typeface.SANS_SERIF
            }
            return Typeface.create(
                family,
                when { isBold && isSlanted -> Typeface.BOLD_ITALIC; isBold -> Typeface.BOLD; isSlanted -> Typeface.ITALIC; else -> Typeface.NORMAL },
            )
        }

        fun color(numbers: List<Float>): Int? {
            fun byte(part: Float) = (part.coerceIn(0f, 1f) * 255).roundToInt()
            return when (numbers.size) {
                1 -> byte(numbers[0]).let { Color.rgb(it, it, it) }
                3 -> Color.rgb(byte(numbers[0]), byte(numbers[1]), byte(numbers[2]))
                4 -> numbers.take(3).map { byte((1 - it) * (1 - numbers[3])) }.let { (r, g, b) -> Color.rgb(r, g, b) }
                else -> null
            }
        }
    }
}
