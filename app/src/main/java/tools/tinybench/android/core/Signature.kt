package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.text.BreakIterator
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * A picture of someone's signature: lines drawn with a finger, a name in handwriting, or a photo of a real one. It is not a
 * digital signature with a certificate.
 *
 * It only exists in memory. It has no way to be saved or described, and it is gone once nothing on a page uses it.
 */
class Signature private constructor(private val shape: Path?, private val picture: Bitmap?, private val ink: SigningInk, /** Only its shape matters. */ val size: PageSize) {
    class Problem(val kind: Kind, val text: String = "") : Exception(kind.name)
    enum class Kind { NOTHING_THERE, /** The system has no letters for this. */ CANNOT_DRAW, /** Nothing in the photo is darker than its paper. */ NO_INK, UNREADABLE }

    /** So it can't end up in a log by accident. */
    override fun toString() = "Signature"

    fun draw(canvas: Canvas, area: RectF) = canvas.withSave {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (shape != null) {
            translate(area.left, area.top)
            scale(area.width() / size.width, area.height() / size.height)
            paint.color = ink.color
            drawPath(shape, paint)
        } else if (picture != null) drawBitmap(picture, null, area, paint)
    }

    companion object {
        /** [lines] are the points a finger went along. [width] is how thick the pen is. */
        fun drawn(lines: List<List<Pair<Float, Float>>>, width: Float, ink: SigningInk): Signature {
            val pen = pen(width)
            return filled(Path().also { pen.getFillPath(path(lines), it) }, ink)
        }

        fun pen(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }

        /** Smooth curves along the points. */
        fun path(lines: List<List<Pair<Float, Float>>>) = Path().apply {
            for (line in lines) {
                val (x, y) = line.firstOrNull() ?: continue
                moveTo(x, y)
                // A tap is a dot, as on an i.
                if (line.size == 1) { lineTo(x + 0.1f, y); continue }
                for (index in 1 until line.size - 1) {
                    val (a, b) = line[index]
                    val (c, d) = line[index + 1]
                    quadTo(a, b, (a + c) / 2, (b + d) / 2)
                }
                line.last().let { lineTo(it.first, it.second) }
            }
        }

        /**
         * A name in handwriting. Letters that the font lacks come from another one, in every language. They are saved as shapes,
         * so nobody can select or copy them as text.
         */
        fun typed(typed: String, ink: SigningInk): Signature {
            val name = typed.trim().replace(Regex("\\s+"), " ")
            if (name.isEmpty()) throw Problem(Kind.NOTHING_THERE)
            WatermarkDrawing.missing(name)?.let { throw Problem(Kind.CANNOT_DRAW, it) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("cursive", Typeface.BOLD); textSize = 100f }
            // Emoji are pictures, which have no shape.
            val area = RectF()
            for (letter in Watermark.pieces(name, BreakIterator.getCharacterInstance())) if (letter.isNotBlank()) {
                val shape = Path().also { paint.getTextPath(letter, 0, letter.length, 0f, 0f, it) }
                shape.computeBounds(area, true)
                if (area.isEmpty || letter.codePoints().anyMatch { android.icu.lang.UCharacter.hasBinaryProperty(it, android.icu.lang.UProperty.EMOJI_PRESENTATION) }) throw Problem(Kind.CANNOT_DRAW, letter)
            }
            return filled(Path().also { paint.getTextPath(name, 0, name.length, 0f, 0f, it) }, ink)
        }

        private fun filled(shape: Path, ink: SigningInk): Signature {
            val area = RectF().also { shape.computeBounds(it, true) }
            if (area.width() <= 0.5f && area.height() <= 0.5f) throw Problem(Kind.NOTHING_THERE)
            // A straight line still needs a shape that isn't endless.
            val size = PageSize(max(area.width(), area.height() / 20), max(area.height(), area.width() / 20))
            shape.transform(Matrix().apply { setTranslate(size.width / 2 - area.centerX(), size.height / 2 - area.centerY()) })
            return Signature(shape, null, ink, size)
        }

        /**
         * A photo of a signature on paper. With [clearing], the paper becomes see-through and the ink gets the chosen color, also
         * where a shadow falls on the paper. Without, it stays a photo.
         */
        fun photo(file: File, clearing: Boolean, ink: SigningInk): Signature {
            val photo = try { ImageFiles.picture(file, 1200) } catch (_: Exception) { throw Problem(Kind.UNREADABLE) }
            val picture = if (clearing) InkFinder(photo).cut(ink) ?: throw Problem(Kind.NO_INK) else photo
            return Signature(null, picture, ink, PageSize(picture.width.toFloat(), picture.height.toFloat()))
        }
    }
}

/** Tells ink from paper by how much darker it is than the paper around it. */
private class InkFinder(photo: Bitmap) {
    private val width = photo.width
    private val height = photo.height
    /** How much of each pixel is ink, from 0 to 255. */
    private val ink: IntArray

    init {
        // On white, so that a picture whose paper is see-through already works too.
        val whole = createBitmap(width, height)
        Canvas(whole).apply { drawColor(Color.WHITE); drawBitmap(if (photo.config == Bitmap.Config.HARDWARE) photo.copy(Bitmap.Config.ARGB_8888, false) else photo, 0f, 0f, null) }
        val light = IntArray(width * height).also { whole.getPixels(it, 0, width, 0, 0, width, height) }
        whole.recycle()
        for (index in light.indices) light[index] = light[index].let { (Color.red(it) * 299 + Color.green(it) * 587 + Color.blue(it) * 114) / 1000 }
        val paper = paper(light)
        // Paper is never quite even. Halfway between is the soft edge of a line.
        ink = IntArray(light.size) { (((0.82f - light[it] / max(paper[it], 1f)) / 0.27f).coerceIn(0f, 1f) * 255).toInt() }
    }

    /** How bright the paper is at every pixel: the bright part of what is around it. */
    private fun paper(light: IntArray): FloatArray {
        val side = max(max(width, height) / 12, 8)
        val columns = (width + side - 1) / side
        val rows = (height + side - 1) / side
        val tiles = FloatArray(columns * rows) { tile ->
            val counts = IntArray(256)
            var total = 0
            val left = tile % columns * side
            val top = tile / columns * side
            for (y in top until min(top + side, height) step 2) for (x in left until min(left + side, width) step 2) { counts[light[y * width + x]]++; total++ }
            var rest = total / 5
            var value = 255
            while (value > 0 && rest >= counts[value]) { rest -= counts[value]; value-- }
            value.toFloat()
        }
        // A tile that is all ink takes over the paper next to it.
        val brighter = FloatArray(tiles.size) { tile ->
            var most = 0f
            for (y in max(tile / columns - 1, 0)..min(tile / columns + 1, rows - 1)) for (x in max(tile % columns - 1, 0)..min(tile % columns + 1, columns - 1)) most = max(most, tiles[y * columns + x])
            max(tiles[tile], most * 0.8f)
        }
        val paper = FloatArray(width * height)
        for (y in 0 until height) {
            val row = (y.toFloat() / side - 0.5f).coerceIn(0f, rows - 1f)
            val top = row.toInt()
            val low = min(top + 1, rows - 1)
            for (x in 0 until width) {
                val column = (x.toFloat() / side - 0.5f).coerceIn(0f, columns - 1f)
                val left = column.toInt()
                val right = min(left + 1, columns - 1)
                val above = brighter[top * columns + left] * (1 - column + left) + brighter[top * columns + right] * (column - left)
                val below = brighter[low * columns + left] * (1 - column + left) + brighter[low * columns + right] * (column - left)
                paper[y * width + x] = above * (1 - row + top) + below * (row - top)
            }
        }
        return paper
    }

    /** A speck of dust doesn't count. */
    private fun isInk(x: Int, y: Int): Boolean {
        if (ink[y * width + x] <= 100) return false
        var near = 0
        for (row in max(y - 2, 0)..min(y + 2, height - 1)) for (column in max(x - 2, 0)..min(x + 2, width - 1)) if (ink[row * width + column] > 100) near++
        return near >= 6
    }

    /** Only the ink, in its color, on nothing. Null if there is none, or if it is everywhere. */
    fun cut(color: SigningInk): Bitmap? {
        var left = width
        var right = -1
        var top = height
        var bottom = -1
        var count = 0
        for (y in 0 until height) for (x in 0 until width) if (isInk(x, y)) {
            left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y); count++
        }
        if (count < 30 || count >= width * height * 6 / 10) return null
        left = max(left - 3, 0); top = max(top - 3, 0); right = min(right + 3, width - 1); bottom = min(bottom + 3, height - 1)
        val wide = right - left + 1
        val high = bottom - top + 1
        val pixels = IntArray(wide * high) { ink[(it / wide + top) * width + it % wide + left] shl 24 or (color.color and 0xFFFFFF) }
        return createBitmap(wide, high).also { it.setPixels(pixels, 0, wide, 0, 0, wide, high) }
    }
}
