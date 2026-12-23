package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import tools.tinybench.android.R

/**
 * A text or logo on a photo, or captions at the top and bottom. All sizes depend on the photo, so it looks the same on a small
 * copy as on the photo itself.
 */
data class PhotoMark(
    val kind: Kind = Kind.TEXT,
    val text: String = "",
    val second: String = "",
    val top: String = "",
    val bottom: String = "",
    val face: Face = Face.BOLD,
    val color: Int = Color.WHITE,
    /** In half percents: the height of a line by the shorter side, or a third of a logo's width by the width of the photo. */
    val size: Int = 10,
    /** In percent. */
    val opacity: Int = 70,
    val turn: Int = 0,
    val place: Place = Place.BOTTOM_RIGHT,
    val isTiled: Boolean = false,
    /** In half percents of the shorter side. */
    val margin: Int = 6,
    val hasShadow: Boolean = true,
    /** Between tiles, in tenths of the height of the mark. */
    val spacing: Int = 12,
) {
    enum class Kind(@param:StringRes val title: Int, val largest: Int) { TEXT(R.string.text, 40), LOGO(R.string.logo, 60), CAPTIONS(R.string.captions, 40) }

    enum class Face(@param:StringRes val title: Int) {
        SANS(R.string.face_sans), BOLD(R.string.face_bold), SCRIPT(R.string.face_script), SERIF(R.string.face_serif), MONO(R.string.face_mono);
        /** The phone's own fonts, which can draw every script it knows. */
        val typeface: Typeface get() = when (this) {
            SANS -> Typeface.SANS_SERIF
            BOLD -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            SCRIPT -> Typeface.create("cursive", Typeface.NORMAL)
            SERIF -> Typeface.SERIF
            MONO -> Typeface.MONOSPACE
        }
    }

    enum class Place(@param:StringRes val title: Int) {
        TOP_LEFT(R.string.place_top_left), TOP(R.string.place_top), TOP_RIGHT(R.string.place_top_right),
        LEFT(R.string.place_left), MIDDLE(R.string.place_middle), RIGHT(R.string.place_right),
        BOTTOM_LEFT(R.string.place_bottom_left), BOTTOM(R.string.place_bottom), BOTTOM_RIGHT(R.string.place_bottom_right);

        /** 0, 1 or 2 from the left, and from the top. */
        val column get() = ordinal % 3
        val row get() = ordinal / 3

        /** The corner of something of this size, as x and y. */
        fun corner(width: Double, height: Double, w: Double, h: Double, margin: Double): Pair<Double, Double> {
            fun at(step: Int, all: Double, own: Double) = when (step) { 0 -> margin; 1 -> (all - own) / 2; else -> all - margin - own }
            return at(column, width, w) to at(row, height, h)
        }
    }

    /** Another kind starts with what suits it. */
    fun turnedInto(new: Kind) = copy(
        kind = new, size = min(size, new.largest), margin = if (new == Kind.CAPTIONS) min(margin, 30) else margin,
        opacity = if (new == Kind.CAPTIONS) 100 else if (kind == Kind.CAPTIONS && opacity == 100) 70 else opacity,
    )

    fun isEmpty(hasLogo: Boolean) = when (kind) { Kind.TEXT -> text.isBlank() && second.isBlank(); Kind.LOGO -> !hasLogo; Kind.CAPTIONS -> top.isBlank() && bottom.isBlank() }

    fun draw(canvas: Canvas, width: Int, height: Int, logo: Bitmap?) {
        if (isEmpty(logo != null)) return
        when (kind) {
            Kind.CAPTIONS -> captions(canvas, width, height)
            Kind.TEXT -> stamp(canvas, width, height, lines(width, height))
            Kind.LOGO -> if (logo != null) stamp(canvas, width, height, badge(width, height, logo))
        }
    }

    /** What is stamped once or many times, drawn with its corner at 0, 0. */
    private class Block(val width: Double, val height: Double, /** The size of its letters, or its height. */ val unit: Double, val draw: (Canvas) -> Unit)

    private fun shadow(share: Double) = Color.argb((255 * 0.55 * share).roundToInt(), 0, 0, 0)

    private fun lines(width: Int, height: Int): Block {
        val letter = max(4.0, min(width, height) * size / 200.0)
        val step = letter * 1.2
        val lines = listOf(text, second).filter { it.isNotBlank() }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face.typeface; textSize = letter.toFloat(); color = this@PhotoMark.color; alpha = 255 * opacity / 100
            if (hasShadow) (letter * 0.05).coerceAtLeast(1.0).toFloat().let { setShadowLayer((letter * 0.1).coerceAtLeast(1.0).toFloat(), it, it, shadow(opacity / 100.0)) }
        }
        val wide = lines.maxOf { paint.measureText(it) }
        val align = if (isTiled) 1 else place.column
        return Block(wide.toDouble(), step * (lines.size - 1) + letter * 1.1, letter) { canvas ->
            lines.forEachIndexed { index, line -> canvas.drawText(line, (wide - paint.measureText(line)) * align / 2, (index * step + letter * 0.85).toFloat(), paint) }
        }
    }

    private fun badge(width: Int, height: Int, logo: Bitmap): Block {
        val w = max(4.0, width * size * 3 / 200.0)
        val h = w * logo.height / logo.width
        val picture = ImageResizer.scaled(logo, w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1))
        val soft = Paint().apply { maskFilter = BlurMaskFilter((min(w, h) * 0.04).coerceAtLeast(1.0).toFloat(), BlurMaskFilter.Blur.NORMAL) }
        val at = IntArray(2)
        val dark = if (hasShadow) picture.extractAlpha(soft, at) else null
        val below = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = shadow(opacity / 100.0) }
        val plain = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { alpha = 255 * opacity / 100 }
        val aside = (min(w, h) * 0.02).coerceAtLeast(1.0).toFloat()
        return Block(w, h, min(h, min(width, height).toDouble())) { canvas ->
            if (dark != null) canvas.drawBitmap(dark, at[0] + aside, at[1] + aside, below)
            canvas.drawBitmap(picture, 0f, 0f, plain)
        }
    }

    private fun stamp(canvas: Canvas, width: Int, height: Int, block: Block) {
        fun put(x: Double, y: Double) = canvas.withTranslation(x.toFloat(), y.toFloat()) { block.draw(this) }
        canvas.withSave {
            if (isTiled) {
                // Up to the corners, whichever way it is turned.
                val gap = max(block.height, block.unit) * spacing / 5.0
                val stepX = block.width + gap
                val stepY = block.height + gap
                val reach = hypot(width.toDouble(), height.toDouble()) / 2
                canvas.translate(width / 2f, height / 2f)
                canvas.rotate(turn.toFloat())
                var y = -reach
                var row = 0
                while (y <= reach + stepY) {
                    var x = -reach + if (row % 2 == 1) stepX / 2 else 0.0
                    while (x <= reach + stepX) { put(x - block.width / 2, y - block.height / 2); x += stepX }
                    y += stepY
                    row++
                }
            } else {
                // Its outline when turned decides where it is, so it never leaves the photo.
                val angle = Math.toRadians(turn.toDouble())
                val w = block.width * abs(cos(angle)) + block.height * abs(sin(angle))
                val h = block.width * abs(sin(angle)) + block.height * abs(cos(angle))
                val (x, y) = place.corner(width.toDouble(), height.toDouble(), w, h, min(width, height) * margin / 200.0)
                canvas.translate((x + w / 2).toFloat(), (y + h / 2).toFloat())
                canvas.rotate(turn.toFloat())
                put(-block.width / 2, -block.height / 2)
            }
        }
    }

    /** Capitals with an outline, on at most three lines. */
    private fun captions(canvas: Canvas, width: Int, height: Int) {
        val short = min(width, height)
        val edge = short * margin / 200.0
        val room = width - 2 * edge
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = face.typeface; textAlign = Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND }
        for ((typed, isTop) in listOf(top to true, bottom to false)) {
            val words = typed.trim().uppercase(Locale.getDefault())
            if (words.isEmpty()) continue
            var letter = max(8.0, short * size / 100.0)
            var lines: List<String>
            while (true) {
                paint.textSize = letter.toFloat()
                lines = wrap(words, room) { paint.measureText(it).toDouble() }
                if (letter <= 8 || (lines.size <= 3 && lines.maxOf { paint.measureText(it) } <= room)) break
                letter *= 0.9
            }
            paint.strokeWidth = max(2.0, letter * 0.12).toFloat()
            lines.forEachIndexed { index, line ->
                val y = if (isTop) edge + letter * 0.9 + index * letter * 1.1 else height - edge - (lines.size - 1 - index) * letter * 1.1 - letter * 0.15
                paint.style = Paint.Style.STROKE; paint.color = Color.BLACK; paint.alpha = 255 * opacity / 100
                canvas.drawText(line, width / 2f, y.toFloat(), paint)
                paint.style = Paint.Style.FILL; paint.color = color; paint.alpha = 255 * opacity / 100
                canvas.drawText(line, width / 2f, y.toFloat(), paint)
            }
        }
    }

    companion object {
        /** At spaces. A word that is too long stays whole. */
        fun wrap(text: String, most: Double, measure: (String) -> Double): List<String> = text.split('\n').flatMap { part ->
            val lines = mutableListOf<String>()
            var line = ""
            for (word in part.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                val longer = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && measure(longer) > most) { lines += line; line = word } else line = longer
            }
            lines + line
        }
    }
}
