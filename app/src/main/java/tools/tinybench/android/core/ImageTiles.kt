package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Where to cut a photo into tiles, and how to join photos into one. Cuts are on whole pixels, so the tiles of a grid put back
 * together are the photo again.
 */
object ImageTiles {
    data class Tile(val area: PixelArea, val row: Int, val column: Int)
    data class Span(val start: Int, val size: Int)

    /** Fixed frames, as in the picture sheets of games. All in pixels. */
    data class Frames(val wide: Int, val tall: Int, val left: Int = 0, val top: Int = 0, val across: Int = 0, val down: Int = 0)

    /** More files than this are of no use on a phone. */
    const val MOST = 1000

    /** As much as a joined photo can have. More doesn't fit in the memory of many phones. */
    const val MOST_PIXELS = 16_000_000

    /** Divides a length into parts, and leaves out the gaps between them. Empty if there isn't room for that. */
    fun spans(length: Int, parts: Int, gap: Int = 0): List<Span> {
        val usable = length.toLong() - gap.toLong() * (parts - 1)
        if (parts < 1 || usable < parts) return emptyList()
        fun edge(part: Int) = (part * usable.toDouble() / parts).roundToInt()
        return List(parts) { Span(edge(it) + it * gap, edge(it + 1) - edge(it)) }
    }

    fun grid(width: Int, height: Int, rows: Int, columns: Int, gap: Int = 0): List<Tile> {
        val across = spans(width, columns, gap)
        return spans(height, rows, gap).flatMapIndexed { row, y -> across.mapIndexed { column, x -> Tile(PixelArea(x.start, y.start, x.size, y.size), row, column) } }
    }

    /** Only whole frames. One more than [MOST] says that there are too many. */
    fun frames(width: Int, height: Int, frames: Frames): List<Tile> {
        if (frames.wide < 1 || frames.tall < 1) return emptyList()
        val all = mutableListOf<Tile>()
        for ((row, y) in (frames.top..height - frames.tall step frames.tall + frames.down).withIndex()) {
            for ((column, x) in (frames.left..width - frames.wide step frames.wide + frames.across).withIndex()) {
                all += Tile(PixelArea(x, y, frames.wide, frames.tall), row, column)
                if (all.size > MOST) return all
            }
        }
        return all
    }

    /** "part 04", or "row 1, column 2". Numbers get zeros in front, so that files sort in order everywhere. */
    fun name(tile: Tile, number: Int, all: List<Tile>, byPlace: Boolean, say: Say = Say.English): String {
        fun padded(value: Int, most: Int) = value.toString().padStart(most.toString().length, '0')
        return if (byPlace) say.of("row %1\$s, column %2\$s", padded(tile.row + 1, all.maxOf { it.row } + 1), padded(tile.column + 1, all.maxOf { it.column } + 1)) else say.of("part %1\$s", padded(number, all.size))
    }

    fun cut(photo: Bitmap, tile: Tile): Bitmap = tile.area.let { Bitmap.createBitmap(photo, it.x, it.y, it.width, it.height) }

    fun isEmpty(picture: Bitmap): Boolean {
        if (!picture.hasAlpha()) return false
        val row = IntArray(picture.width)
        return (0 until picture.height).none { y -> picture.getPixels(row, 0, row.size, 0, y, row.size, 1); row.any { it ushr 24 != 0 } }
    }

    data class Joined(val width: Int, val height: Int, val places: List<PixelArea>) {
        /** Under 1 if it would have too many pixels. */
        val scale get() = (width.toDouble() * height).let { if (it > MOST_PIXELS) sqrt(MOST_PIXELS / it) else 1.0 }
        val madeWidth get() = (width * scale).toInt().coerceAtLeast(1)
        val madeHeight get() = (height * scale).toInt().coerceAtLeast(1)
    }

    /** In a column or a row. All get the width or height of the first one, or keep their size and are in the middle. */
    fun join(sizes: List<ImageResizer.Size>, isColumn: Boolean, keepsSizes: Boolean, gap: Int): Joined {
        if (sizes.isEmpty()) return Joined(0, 0, emptyList())
        val first = sizes[0]
        val made = sizes.map {
            when {
                keepsSizes -> it
                isColumn -> ImageResizer.Size(first.width, (it.height.toDouble() * first.width / it.width).roundToInt().coerceAtLeast(1))
                else -> ImageResizer.Size((it.width.toDouble() * first.height / it.height).roundToInt().coerceAtLeast(1), first.height)
            }
        }
        val across = made.maxOf { if (isColumn) it.width else it.height }
        var at = 0
        val places = made.map { size ->
            val aside = ((across - if (isColumn) size.width else size.height) / 2.0).roundToInt()
            val place = if (isColumn) PixelArea(aside, at, size.width, size.height) else PixelArea(at, aside, size.width, size.height)
            at += (if (isColumn) size.height else size.width) + gap
            place
        }
        return if (isColumn) Joined(across, at - gap, places) else Joined(at - gap, across, places)
    }

    /** One photo in memory at a time. [behind] is the color between and next to them. */
    fun write(files: List<File>, joined: Joined, behind: Int, goOn: () -> Unit): Bitmap = try {
        val scale = joined.scale
        createBitmap(joined.madeWidth, joined.madeHeight).also { made ->
            val canvas = Canvas(made)
            canvas.drawColor(behind or (0xFF shl 24))
            for ((file, place) in files.zip(joined.places)) {
                goOn()
                val area = RectF((place.x * scale).toFloat(), (place.y * scale).toFloat(), (place.right * scale).toFloat(), (place.bottom * scale).toFloat())
                val photo = ImageFiles.picture(file, max(area.width(), area.height()).roundToInt().coerceAtLeast(1))
                canvas.drawBitmap(photo, null, area, Paint(Paint.FILTER_BITMAP_FLAG))
                photo.recycle()
            }
            made.setHasAlpha(false)
        }
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }
}
