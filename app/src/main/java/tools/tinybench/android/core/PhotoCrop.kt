package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** Turned to the right by [degrees], after it was mirrored. */
data class PhotoTurn(val degrees: Int = 0, val mirrorsAcross: Boolean = false, val mirrorsDown: Boolean = false) {
    val isSideways get() = degrees % 180 != 0
    fun right() = copy(degrees = (degrees + 90) % 360)
    fun left() = copy(degrees = (degrees + 270) % 360)
    /** Mirrors what is seen, so on a sideways photo the other way round. */
    fun mirrored(across: Boolean) = if (across != isSideways) copy(mirrorsAcross = !mirrorsAcross) else copy(mirrorsDown = !mirrorsDown)
}

/** In pixels of the turned photo. */
data class PixelArea(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height
}

enum class PhotoShape(val across: Int, val down: Int) {
    FREE(0, 0), SQUARE(1, 1), FOUR_THREE(4, 3), THREE_TWO(3, 2), WIDE(16, 9), FOUR_FIVE(4, 5), TALL(9, 16);
    /** Width by height, or null for any. */
    val ratio get() = if (this == FREE) null else across.toDouble() / down
}

/** What is cut from a photo, and how it is turned. Every change gives a new one. */
data class PhotoCrop(val photoWidth: Int, val photoHeight: Int, val turn: PhotoTurn = PhotoTurn(), val shape: PhotoShape = PhotoShape.FREE, val area: PixelArea = PixelArea(0, 0, photoWidth, photoHeight)) {
    enum class Corner(val isLeft: Boolean, val isTop: Boolean) { TOP_LEFT(true, true), TOP_RIGHT(false, true), BOTTOM_LEFT(true, false), BOTTOM_RIGHT(false, false) }

    val width get() = if (turn.isSideways) photoHeight else photoWidth
    val height get() = if (turn.isSideways) photoWidth else photoHeight
    val isWhole get() = area == PixelArea(0, 0, width, height)
    val isChanged get() = !isWhole || turn != PhotoTurn()

    /** The largest area of this shape, in the middle. */
    fun reset(): PhotoCrop {
        val ratio = shape.ratio ?: return copy(area = PixelArea(0, 0, width, height))
        var w = width.toDouble()
        var h = w / ratio
        if (h > height) { h = height.toDouble(); w = h * ratio }
        return copy(area = area(((width - w) / 2), ((height - h) / 2), w, h))
    }

    fun shaped(new: PhotoShape) = copy(shape = new).reset()
    fun turned(new: PhotoTurn) = copy(turn = new).let { if (new.isSideways == turn.isSideways && new.degrees == turn.degrees) it else it.reset() }

    fun moved(x: Double, y: Double) = copy(
        area = area.copy(x = (area.x + x).roundToInt().coerceIn(0, width - area.width), y = (area.y + y).roundToInt().coerceIn(0, height - area.height)),
    )

    /** Puts one corner there. The opposite one stays where it is. */
    fun pulled(corner: Corner, toX: Double, toY: Double): PhotoCrop {
        val fixedX = (if (corner.isLeft) area.right else area.x).toDouble()
        val fixedY = (if (corner.isTop) area.bottom else area.y).toDouble()
        val roomX = if (corner.isLeft) fixedX else width - fixedX
        val roomY = if (corner.isTop) fixedY else height - fixedY
        // Past the opposite corner it stops, and doesn't turn over.
        var w = (if (corner.isLeft) fixedX - toX else toX - fixedX).coerceIn(minOf(SMALLEST, roomX), roomX)
        var h = (if (corner.isTop) fixedY - toY else toY - fixedY).coerceIn(minOf(SMALLEST, roomY), roomY)
        shape.ratio?.let { ratio ->
            if (w / h > ratio) w = h * ratio else h = w / ratio
            // The short side of a long shape still has to be something.
            if (minOf(w, h) < SMALLEST) { if (ratio > 1) { h = SMALLEST; w = h * ratio } else { w = SMALLEST; h = w / ratio } }
            if (w > roomX) { w = roomX; h = w / ratio }
            if (h > roomY) { h = roomY; w = h * ratio }
        }
        return copy(area = area(if (corner.isLeft) fixedX - w else fixedX, if (corner.isTop) fixedY - h else fixedY, w, h))
    }

    /** Larger or smaller around its middle, for people who can't pull a corner. */
    fun scaled(by: Double): PhotoCrop {
        // Both sides by the same, or it would lose its shape.
        val least = SMALLEST / minOf(area.width, area.height)
        val most = minOf(width.toDouble() / area.width, height.toDouble() / area.height)
        val fit = by.coerceAtLeast(least).coerceAtMost(most)
        val w = area.width * fit
        // From the shape itself, or rounding would change it a little every time.
        val h = (shape.ratio?.let { w / it } ?: (area.height * fit)).coerceAtMost(height.toDouble())
        val middleX = area.x + area.width / 2.0
        val middleY = area.y + area.height / 2.0
        return copy(area = area((middleX - w / 2).coerceIn(0.0, (width - w).coerceAtLeast(0.0)), (middleY - h / 2).coerceIn(0.0, (height - h).coerceAtLeast(0.0)), w, h))
    }

    private fun area(x: Double, y: Double, w: Double, h: Double): PixelArea {
        val wide = w.roundToInt().coerceIn(1, width)
        val tall = h.roundToInt().coerceIn(1, height)
        return PixelArea(x.roundToInt().coerceIn(0, width - wide), y.roundToInt().coerceIn(0, height - tall), wide, tall)
    }

    /** The same area on the photo before it was turned. */
    val source: PixelArea get() {
        val (x, y, w, h) = area
        val back = when (turn.degrees) {
            90 -> PixelArea(y, photoHeight - x - w, h, w)
            180 -> PixelArea(photoWidth - x - w, photoHeight - y - h, w, h)
            270 -> PixelArea(photoWidth - y - h, x, h, w)
            else -> area
        }
        return back.copy(x = if (turn.mirrorsAcross) photoWidth - back.right else back.x, y = if (turn.mirrorsDown) photoHeight - back.bottom else back.y)
    }

    /** Cuts it from the file. Only whole pixels move, so nothing gets less sharp. */
    fun cut(file: File): Bitmap = try {
        val from = source
        val part = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.crop = Rect(from.x, from.y, from.right, from.bottom)
        }
        turned(part, turn).also { if (it !== part) part.recycle() }
    } catch (e: IOException) {
        throw ImageProblem(ImageProblem.Kind.UNREADABLE, e)
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    companion object {
        const val SMALLEST = 8.0

        fun turned(picture: Bitmap, turn: PhotoTurn): Bitmap {
            if (turn == PhotoTurn()) return picture
            val matrix = Matrix().apply {
                postScale(if (turn.mirrorsAcross) -1f else 1f, if (turn.mirrorsDown) -1f else 1f)
                postRotate(turn.degrees.toFloat())
            }
            return Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, matrix, false)
        }
    }
}
