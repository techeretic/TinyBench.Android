package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import androidx.annotation.StringRes
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import tools.tinybench.android.R

/** Makes pictures larger with a model that fills in edges and texture. It always makes them 4 times as large, in overlapping tiles. */
class Upscaler(val kind: Kind, file: File) : Closeable {
    enum class Kind(@param:StringRes val title: Int, @param:StringRes val note: Int, val model: Model) {
        PHOTO(R.string.upscale_photo, R.string.upscale_photo_note, Model.UPSCALE_PHOTO), ART(R.string.upscale_art, R.string.upscale_art_note, Model.UPSCALE_ART)
    }

    /** The model gets the picture at [from], and [to] is the result. */
    data class Plan(val from: ImageResizer.Size, val to: ImageResizer.Size, /** Smaller than asked. */ val isCapped: Boolean) {
        val tiles get() = ceil(from.width / STEP.toDouble()).toInt() * ceil(from.height / STEP.toDouble()).toInt()
    }

    private val network = Network(file)

    fun enlarge(photo: Bitmap, plan: Plan, goOn: (Float) -> Unit): Bitmap {
        val small = ImageResizer.scaled(photo, plan.from.width, plan.from.height)
        val (width, height) = small.width to small.height
        try {
            val colors = IntArray(width * height).also { small.getPixels(it, 0, width, 0, 0, width, height) }
            val made = createBitmap(plan.to.width, plan.to.height)
            val canvas = Canvas(made)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val (across, down) = plan.to.width / width.toDouble() to plan.to.height / height.toDouble()
            var done = 0
            for (top in 0 until height step STEP) for (left in 0 until width step STEP) {
                goOn(done++.toFloat() / plan.tiles)
                val out = network.run(tile(colors, width, height, left - EDGE, top - EDGE), TILE, TILE).values.first()
                val (wide, tall) = min(STEP, width - left) to min(STEP, height - top)
                val part = Bitmap.createBitmap(pixels(out, wide * 4, tall * 4), wide * 4, tall * 4, Bitmap.Config.ARGB_8888)
                canvas.drawBitmap(
                    part, null,
                    Rect((left * across).roundToInt(), (top * down).roundToInt(), ((left + wide) * across).roundToInt(), ((top + tall) * down).roundToInt()), paint,
                )
                part.recycle()
            }
            // The model knows no see-through pixels, so those come from the photo.
            if (ImageFiles.isSeeThrough(photo)) {
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                canvas.drawBitmap(photo, null, Rect(0, 0, made.width, made.height), paint)
            } else made.setHasAlpha(false)
            return made
        } catch (e: OutOfMemoryError) {
            throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
        } finally {
            if (small !== photo) small.recycle()
        }
    }

    override fun close() = network.close()

    companion object {
        const val TILE = 256
        /** What a tile sees of its neighbours, so that no lines show between them. */
        const val EDGE = 16
        const val STEP = TILE - 2 * EDGE
        /** In pixels, as on the website. More would take minutes, and more memory than many phones have. */
        const val MOST = 16_000_000

        fun plan(width: Int, height: Int, times: Int, most: Int = MOST): Plan {
            var to = ImageResizer.Size(width * times, height * times)
            val all = to.width.toLong() * to.height
            val isCapped = all > most
            if (isCapped) {
                val scale = sqrt(most.toDouble() / all)
                to = ImageResizer.Size(floor(to.width * scale).toInt().coerceAtLeast(1), floor(to.height * scale).toInt().coerceAtLeast(1))
            }
            // No more than it needs: what comes out is at most twice the result.
            val isMore = width * 4 > to.width * 2
            val from = if (isMore) ImageResizer.Size(ceil(to.width / 2.0).toInt(), ceil(to.height / 2.0).toInt()) else ImageResizer.Size(width, height)
            return Plan(from, to, isCapped)
        }

        /** Red, green and blue from 0 to 1. Past the edges, the last pixels go on. */
        fun tile(colors: IntArray, width: Int, height: Int, left: Int, top: Int): FloatArray {
            val made = FloatArray(3 * TILE * TILE)
            for (y in 0 until TILE) {
                val row = (top + y).coerceIn(0, height - 1) * width
                for (x in 0 until TILE) {
                    val color = colors[row + (left + x).coerceIn(0, width - 1)]; val at = y * TILE + x
                    made[at] = (color shr 16 and 0xFF) / 255f
                    made[TILE * TILE + at] = (color shr 8 and 0xFF) / 255f
                    made[2 * TILE * TILE + at] = (color and 0xFF) / 255f
                }
            }
            return made
        }

        /** The part of a finished tile that is its own. */
        fun pixels(made: FloatArray, width: Int, height: Int): IntArray {
            val side = TILE * 4
            fun value(at: Int) = min(255, max(0, (made[at] * 255 + 0.5f).toInt()))
            return IntArray(width * height) {
                val at = (EDGE * 4 + it / width) * side + EDGE * 4 + it % width
                0xFF shl 24 or (value(at) shl 16) or (value(side * side + at) shl 8) or value(2 * side * side + at)
            }
        }
    }
}
