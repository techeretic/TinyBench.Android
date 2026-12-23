package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.StringRes
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import tools.tinybench.android.R

/**
 * Lays photos out in a frame. A layout is a list of cells, as parts of the frame from 0 to 1, so each works in every shape.
 * Photos fill their cell, and can be zoomed and moved in it.
 */
object Collage {
    const val MOST = 12

    data class Cell(val x: Double, val y: Double, val width: Double, val height: Double) {
        val right get() = x + width
        val bottom get() = y + height
        fun contains(px: Double, py: Double) = px in x..right && py in y..bottom
    }

    enum class Layout(@param:StringRes val title: Int, /** How many photos it is for. Null is any number. */ val count: Int?, private val cells: (List<Double>, Double) -> List<Cell>) {
        COLUMNS_2(R.string.layout_side_by_side, 2, { _, _ -> columns(listOf(1, 1)) }),
        ROWS_2(R.string.layout_stacked, 2, { _, _ -> rows(listOf(1, 1)) }),
        FEATURE_2(R.string.layout_big_small, 2, { _, _ -> listOf(Cell(0.0, 0.0, 2 / 3.0, 1.0), Cell(2 / 3.0, 0.0, 1 / 3.0, 1.0)) }),
        COLUMNS_3(R.string.layout_columns_3, 3, { _, _ -> rows(listOf(3)) }),
        ROWS_3(R.string.layout_rows_3, 3, { _, _ -> rows(listOf(1, 1, 1)) }),
        LEFT_3(R.string.layout_left_3, 3, { _, _ -> feature(3, true, 0.6) }),
        TOP_3(R.string.layout_top_3, 3, { _, _ -> feature(3, false, 0.6) }),
        GRID_4(R.string.layout_grid_4, 4, { _, _ -> rows(listOf(2, 2)) }),
        LEFT_4(R.string.layout_left_4, 4, { _, _ -> feature(4, true, 2 / 3.0) }),
        TOP_4(R.string.layout_top_4, 4, { _, _ -> feature(4, false, 2 / 3.0) }),
        ROWS_5(R.string.layout_rows_5, 5, { _, _ -> rows(listOf(2, 3), listOf(1.2, 1.0)) }),
        LEFT_5(R.string.layout_left_5, 5, { _, _ -> listOf(Cell(0.0, 0.0, 0.5, 1.0)) + listOf(0.0, 0.5).flatMap { y -> listOf(0.5, 0.75).map { x -> Cell(x, y, 0.25, 0.5) } } }),
        GRID_6(R.string.layout_grid_6, 6, { _, _ -> rows(listOf(3, 3)) }),
        FEATURE_6(R.string.layout_feature_6, 6, { _, _ -> (1 / 3.0).let { t -> listOf(Cell(0.0, 0.0, 2 * t, 2 * t), Cell(2 * t, 0.0, t, t), Cell(2 * t, t, t, t), Cell(0.0, 2 * t, t, t), Cell(t, 2 * t, t, t), Cell(2 * t, 2 * t, t, t)) } }),
        ROWS_7(R.string.layout_rows_7, 7, { _, _ -> rows(listOf(3, 1, 3), listOf(1.0, 1.6, 1.0)) }),
        ROWS_8(R.string.layout_rows_8, 8, { _, _ -> rows(listOf(4, 4)) }),
        GRID_9(R.string.layout_grid_9, 9, { _, _ -> rows(listOf(3, 3, 3)) }),
        GRID(R.string.grid, null, { photos, frame -> grid(photos.size, frame) }),
        MOSAIC(R.string.layout_mosaic, null, { photos, frame -> mosaic(photos, frame) }),
        ACROSS(R.string.layout_across, null, { photos, _ -> rows(listOf(photos.size)) }),
        DOWN(R.string.layout_down, null, { photos, _ -> rows(photos.map { 1 }) });

        /** [photos] are their shapes, as width by height, and [frame] is that of the collage. */
        fun cells(photos: List<Double>, frame: Double) = cells.invoke(photos, frame)

        companion object { fun fitting(count: Int) = entries.filter { it.count == null || it.count == count } }
    }

    enum class Shape(@param:StringRes val title: Int, val ratio: Double) {
        SQUARE(R.string.shape_square, 1.0), PORTRAIT(R.string.shape_portrait, 4 / 5.0), STORY(R.string.shape_story, 9 / 16.0), WIDE(R.string.shape_wide, 16 / 9.0);
        /** The longer side has this many pixels. */
        fun size(longest: Int) = if (ratio >= 1) ImageResizer.Size(longest, (longest / ratio).roundToInt()) else ImageResizer.Size((longest * ratio).roundToInt(), longest)
    }

    private fun rows(counts: List<Int>, heights: List<Double> = counts.map { 1.0 }): List<Cell> {
        var y = 0.0
        return counts.flatMapIndexed { row, count ->
            val height = heights[row] / heights.sum()
            List(count) { Cell(it.toDouble() / count, y, 1.0 / count, height) }.also { y += height }
        }
    }

    private fun columns(counts: List<Int>) = rows(counts).map { Cell(it.y, it.x, it.height, it.width) }

    /** A big one, and the others in a line next to it or below it. */
    private fun feature(count: Int, isLeft: Boolean, share: Double): List<Cell> {
        val others = count - 1
        return if (isLeft) listOf(Cell(0.0, 0.0, share, 1.0)) + List(others) { Cell(share, it.toDouble() / others, 1 - share, 1.0 / others) }
        else listOf(Cell(0.0, 0.0, 1.0, share)) + List(others) { Cell(it.toDouble() / others, share, 1.0 / others, 1 - share) }
    }

    /** As square as possible. The last row shares its width among the photos that are left. */
    private fun grid(count: Int, frame: Double): List<Cell> {
        val columns = (1..count).minByOrNull { columns ->
            val rows = ceil(count / columns.toDouble()).toInt()
            abs(ln(frame / columns * rows)) + (columns * rows - count) * 0.15
        } ?: return emptyList()
        val rows = ceil(count / columns.toDouble()).toInt()
        return rows(List(rows) { if (it < rows - 1) columns else count - columns * (rows - 1) })
    }

    /** Rows of photos in their own shapes, with as many rows as fill the frame with the least cut off. */
    fun mosaic(photos: List<Double>, frame: Double): List<Cell> {
        val count = photos.size
        return (1..count).map { rows ->
            val ends = (0..rows).map { it * count / rows }
            val parts = ends.zipWithNext { from, to -> photos.subList(from, to) }
            parts to parts.map { 1 / it.sum() }
        }.minByOrNull { (_, heights) -> abs(ln(heights.sum() * frame)) }?.let { (parts, heights) ->
            var y = 0.0
            parts.flatMapIndexed { row, shapes ->
                val height = heights[row] / heights.sum()
                var x = 0.0
                shapes.map { shape -> Cell(x, y, shape / shapes.sum(), height).also { x += it.width } }.also { y += height }
            }
        }.orEmpty()
    }

    /** In pixels, with a gap between them and the same around them. */
    fun place(cells: List<Cell>, width: Double, height: Double, gap: Double): List<Cell> {
        val w = width - 2 * gap
        val h = height - 2 * gap
        return cells.map {
            // Cells that touch each other each give half of the gap.
            val left = gap + it.x * w + if (it.x > TINY) gap / 2 else 0.0
            val top = gap + it.y * h + if (it.y > TINY) gap / 2 else 0.0
            val right = gap + it.right * w - if (it.right < 1 - TINY) gap / 2 else 0.0
            val bottom = gap + it.bottom * h - if (it.bottom < 1 - TINY) gap / 2 else 0.0
            Cell(left, top, max(1.0, right - left), max(1.0, bottom - top))
        }
    }

    /** How a photo sits in its cell. At zoom 1 it just fills it, and across and down go from -1 to 1. */
    data class Look(val zoom: Double = 1.0, val across: Double = 0.0, val down: Double = 0.0) {
        /** After dragging it by [x] and [y] in a cell of this size. */
        fun moved(photoWidth: Int, photoHeight: Int, cell: Cell, x: Double, y: Double): Look {
            val scale = max(cell.width / photoWidth, cell.height / photoHeight) * zoom
            val roomX = photoWidth * scale - cell.width
            val roomY = photoHeight * scale - cell.height
            return copy(
                across = if (roomX > 0.5) (across - 2 * x / roomX).coerceIn(-1.0, 1.0) else 0.0,
                down = if (roomY > 0.5) (down - 2 * y / roomY).coerceIn(-1.0, 1.0) else 0.0,
            )
        }

        fun zoomed(to: Double) = copy(zoom = to.coerceIn(1.0, 4.0))

        /** The part of the photo that is seen. */
        fun part(photoWidth: Int, photoHeight: Int, width: Double, height: Double): Cell {
            val scale = max(width / photoWidth, height / photoHeight) * zoom
            val w = width / scale
            val h = height / scale
            return Cell((photoWidth - w) / 2 + across * (photoWidth - w) / 2, (photoHeight - h) / 2 + down * (photoHeight - h) / 2, w, h)
        }
    }

    /** Gap and corners are parts of the shorter side. */
    data class Style(val gap: Double, val corner: Double, val background: Int)

    /** A cell, the size of its photo and how it sits in there. */
    data class Piece(val width: Int, val height: Int, val look: Look)

    /**
     * [photo] gives the photo for a cell with at least that many pixels on its longer side, if it has them, and [done] is called
     * when it is drawn. [behind] is what is seen in the gaps instead of the color.
     */
    fun draw(canvas: Canvas, width: Int, height: Int, cells: List<Cell>, pieces: List<Piece>, style: Style, behind: Bitmap?, photo: (Int, Int) -> Bitmap?, done: (Bitmap) -> Unit = {}) {
        val short = min(width, height)
        canvas.drawColor(style.background or (0xFF shl 24))
        if (behind != null) canvas.drawBitmap(behind, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        for ((index, cell) in place(cells, width.toDouble(), height.toDouble(), style.gap * short).withIndex()) {
            val piece = pieces[index]
            // On whole pixels, or a line shows between cells without a gap.
            val area = RectF(cell.x.roundToInt().toFloat(), cell.y.roundToInt().toFloat(), cell.right.roundToInt().toFloat(), cell.bottom.roundToInt().toFloat())
            val (w, h) = area.width().toDouble() to area.height().toDouble()
            val needed = max(w / piece.width, h / piece.height) * piece.look.zoom * max(piece.width, piece.height)
            val picture = photo(index, ceil(needed).toInt().coerceIn(1, MOST_SIDE)) ?: continue
            val scale = (max(w / picture.width, h / picture.height) * piece.look.zoom).toFloat()
            val part = piece.look.part(picture.width, picture.height, w, h)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            paint.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(area.left - part.x.toFloat() * scale, area.top - part.y.toFloat() * scale) })
            }
            val round = min(style.corner * short, min(w, h) / 2).toFloat()
            canvas.drawRoundRect(area, round, round, paint)
            done(picture)
        }
    }

    /** A photo made very small, so that it gets soft when it is drawn large. */
    fun blurred(photo: Bitmap, width: Int, height: Int): Bitmap {
        val part = Look().part(photo.width, photo.height, width.toDouble(), height.toDouble())
        val cut = Bitmap.createBitmap(photo, part.x.toInt().coerceIn(0, photo.width - 1), part.y.toInt().coerceIn(0, photo.height - 1), part.width.toInt().coerceIn(1, photo.width - part.x.toInt()), part.height.toInt().coerceIn(1, photo.height - part.y.toInt()))
        val small = ImageResizer.scaled(cut, max(1, 24 * width / max(width, height)), max(1, 24 * height / max(width, height)))
        // Once more in between: from very small straight to large would show squares.
        return small.scale(small.width * 8, small.height * 8).also { if (small !== it) small.recycle(); if (cut !== photo && cut !== small) cut.recycle() }
    }

    fun write(size: ImageResizer.Size, cells: List<Cell>, pieces: List<Piece>, style: Style, isBlurred: Boolean, photo: (Int, Int) -> Bitmap): Bitmap = try {
        val behind = if (isBlurred) photo(0, 256).let { first -> blurred(first, size.width, size.height).also { first.recycle() } } else null
        createBitmap(size.width, size.height).also {
            draw(Canvas(it), size.width, size.height, cells, pieces, style, behind, photo) { used -> used.recycle() }
            it.setHasAlpha(false)
            behind?.recycle()
        }
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    private const val TINY = 1e-6
    /** A long panorama in a square cell would need far more. */
    private const val MOST_SIDE = 8192
}
