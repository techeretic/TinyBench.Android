package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.io.File
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How large a photo gets. Everything but [STRETCH] keeps its shape. */
enum class Resizing { WIDTH, HEIGHT, FIT, PERCENT, STRETCH }

object ImageResizer {
    /** The longest side a photo can get. */
    const val LONGEST = 20_000

    data class Size(val width: Int, val height: Int)

    fun target(width: Int, height: Int, how: Resizing, wide: Int, tall: Int, percent: Int, enlarges: Boolean): Size {
        var w = width.toDouble()
        var h = height.toDouble()
        when (how) {
            Resizing.PERCENT -> { w = w * percent / 100; h = h * percent / 100 }
            Resizing.WIDTH -> { h = h * wide / w; w = wide.toDouble() }
            Resizing.HEIGHT -> { w = w * tall / h; h = tall.toDouble() }
            Resizing.FIT -> min(wide / w, tall / h).let { w *= it; h *= it }
            Resizing.STRETCH -> { w = wide.toDouble(); h = tall.toDouble() }
        }
        if (!enlarges && how != Resizing.STRETCH && w > width) { w = width.toDouble(); h = height.toDouble() }
        return Size(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1))
    }

    /** JPEG, PNG and WebP stay what they are. Others become JPEG, or PNG if they have see-through parts. */
    fun sameFormat(mime: String, isSeeThrough: () -> Boolean): ImageFormat =
        ImageFormat.entries.find { it.mime == mime } ?: if (isSeeThrough()) ImageFormat.PNG else ImageFormat.JPEG

    /** Reads a photo no larger than needed for this size, which saves memory, and makes it exactly this size. */
    fun picture(file: File, size: Size): Bitmap {
        val photo = ImageFiles.inspect(file)
        val needed = max(size.width.toDouble() / photo.width, size.height.toDouble() / photo.height)
        val longest = if (needed < 0.5) (max(photo.width, photo.height) * needed * 2).roundToInt() + 1 else null
        val picture = ImageFiles.picture(file, longest)
        return scaled(picture, size.width, size.height).also { if (it !== picture) picture.recycle() }
    }

    /** Halves it as long as possible: in one big step, fine lines would break up. */
    fun scaled(picture: Bitmap, width: Int, height: Int): Bitmap = try {
        var now = picture
        fun step(w: Int, h: Int) { val next = now.scale(w, h); if (now !== picture && now !== next) now.recycle(); now = next }
        while (now.width / 2 >= width && now.height / 2 >= height) step((now.width / 2.0).roundToInt(), (now.height / 2.0).roundToInt())
        if (now.width != width || now.height != height) step(width, height)
        now
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    /** [picture] on a color, for formats without see-through parts. */
    fun on(color: Int, picture: Bitmap): Bitmap = try {
        createBitmap(picture.width, picture.height).also {
            Canvas(it).apply { drawColor(color or (0xFF shl 24)); drawBitmap(picture, 0f, 0f, null) }
            it.setHasAlpha(false)
        }
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    /** [bytes] is what the file must stay under. Null [tall] is any height. */
    data class Limits(val wide: Int, val tall: Int?, val bytes: Double)
    data class Fitted(val file: File, val hasLocation: Boolean)

    /** Makes a JPEG that stays within [limits]: first with less quality, then smaller. The finished file is read again to be sure. */
    fun fit(file: File, limits: Limits, keepsDetails: Boolean, to: File, goOn: () -> Unit = {}): Fitted {
        val photo = ImageFiles.inspect(file)
        var scale = minOf(1.0, limits.wide.toDouble() / photo.width, (limits.tall ?: Int.MAX_VALUE).toDouble() / photo.height)
        while (true) {
            val size = Size(floor(photo.width * scale).toInt().coerceAtLeast(1), floor(photo.height * scale).toInt().coerceAtLeast(1))
            val picture = picture(file, size)
            try {
                for (quality in listOf(92, 82, 70, 55)) {
                    goOn()
                    ImageFiles.save(picture, file, to, ImageFormat.JPEG, quality, if (keepsDetails) ImageFiles.KEPT else emptyList())
                    if (to.length() >= limits.bytes) continue
                    val made = ImageFiles.inspect(to)
                    val hasLocation = ImageDetails.read(to).hasLocation
                    if (made.mime != ImageFormat.JPEG.mime || made.width > limits.wide || made.height > (limits.tall ?: Int.MAX_VALUE) || (hasLocation && !keepsDetails)) {
                        throw ImageProblem(ImageProblem.Kind.COULD_NOT_SAVE)
                    }
                    return Fitted(to, hasLocation)
                }
            } finally { picture.recycle() }
            if (size.width == 1 && size.height == 1) { to.delete(); throw ImageProblem(ImageProblem.Kind.LIMIT_TOO_LOW) }
            scale *= 0.7
        }
    }
}
