package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

class ImageProblem(val kind: Kind, cause: Throwable? = null) : Exception(kind.name, cause) {
    enum class Kind { UNREADABLE, TOO_BIG, COULD_NOT_SAVE, NO_TEXT, NO_SUBJECT, LIMIT_TOO_LOW, NO_TILES, ALL_EMPTY, NO_GRAPHICS, NO_FACE, MODEL_FAILED, ALREADY_LARGE }
}

enum class ImageFormat(val mime: String, val extension: String, val title: String) {
    JPEG("image/jpeg", "jpg", "JPEG"), PNG("image/png", "png", "PNG"), WEBP("image/webp", "webp", "WebP")
}

/** Width and height are as the picture is shown, so already turned upright. */
data class ImageSummary(val width: Int, val height: Int, val bytes: Long, val mime: String)

/** Reads and writes image files. Everything works on copies. */
object ImageFiles {
    fun inspect(file: File): ImageSummary {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val mime = bounds.outMimeType
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || mime == null) throw ImageProblem(ImageProblem.Kind.UNREADABLE)
        var size = bounds.outWidth to bounds.outHeight
        // The decoder knows which way is up in every format, but not every phone's can open every file.
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                size = info.size.width to info.size.height
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSize(1, 1)
            }
        }
        return ImageSummary(size.first, size.second, file.length(), mime)
    }

    /** An upright picture, at most [longest] on its longer side. Never made bigger. */
    fun picture(file: File, longest: Int? = null, colors: ColorSpace? = null): Bitmap = picture(ImageDecoder.createSource(file), longest, colors)

    fun picture(source: ImageDecoder.Source, longest: Int? = null, colors: ColorSpace? = null): Bitmap = try {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (colors != null) decoder.setTargetColorSpace(colors)
            val side = max(info.size.width, info.size.height)
            if (longest != null && side > longest) {
                val scale = longest.toDouble() / side
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    } catch (e: IOException) {
        throw ImageProblem(ImageProblem.Kind.UNREADABLE, e)
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    /** Saves a picture with the date, camera and location of the photo it came from, or with only these [tags]. */
    fun save(picture: Bitmap, from: File, to: File, format: ImageFormat, quality: Int, tags: List<String> = KEPT) {
        write(picture, to, format, quality)
        try { copyDetails(from, to, tags) } catch (e: IOException) { throw ImageProblem(ImageProblem.Kind.COULD_NOT_SAVE, e) }
    }

    /** Saves only the picture. */
    fun write(picture: Bitmap, to: File, format: ImageFormat, quality: Int) {
        // JPEG has no see-through pixels; they would turn black.
        val solid = if (format == ImageFormat.JPEG && picture.hasAlpha()) flatten(picture) else picture
        try {
            if (!to.outputStream().use { solid.compress(encoder(format), quality, it) }) throw ImageProblem(ImageProblem.Kind.COULD_NOT_SAVE)
        } catch (e: IOException) {
            throw ImageProblem(ImageProblem.Kind.COULD_NOT_SAVE, e)
        } finally {
            if (solid !== picture) solid.recycle()
        }
    }

    /** Saves a photo as another kind, with its date, camera and location. */
    fun convert(file: File, to: File, format: ImageFormat, quality: Int) {
        val picture = picture(file)
        try { save(picture, file, to, format, quality) } finally { picture.recycle() }
    }

    /** Whether a photo can be held in memory whole, with room for a second copy while it is saved. */
    fun fits(image: ImageSummary, longest: Int?, available: Long): Boolean {
        val side = max(image.width, image.height)
        val scale = if (longest != null && side > longest) longest.toDouble() / side else 1.0
        return image.width * scale * image.height * scale * 9 + 25_000_000 <= available
    }

    /** Many PNGs have room for see-through pixels without having any, so this looks at them. */
    fun isSeeThrough(picture: Bitmap): Boolean {
        if (!picture.hasAlpha()) return false
        val row = IntArray(picture.width)
        return (0 until picture.height).any { y ->
            picture.getPixels(row, 0, row.size, 0, y, row.size, 1)
            row.any { it ushr 24 != 0xFF }
        }
    }

    /** On white. */
    fun flatten(picture: Bitmap): Bitmap = try {
        createBitmap(picture.width, picture.height).also {
            Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(picture, 0f, 0f, null) }
            it.setHasAlpha(false)
        }
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    @Suppress("DEPRECATION") // The only WebP there is before Android 11. Under quality 100 it is the lossy one.
    fun encoder(format: ImageFormat) = when {
        format == ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
        format == ImageFormat.PNG -> Bitmap.CompressFormat.PNG
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Bitmap.CompressFormat.WEBP_LOSSY
        else -> Bitmap.CompressFormat.WEBP
    }

    /** The picture in [to] must be upright, or say itself which way is up. */
    fun copyDetails(from: File, to: File, tags: List<String>) {
        val old = try { ExifInterface(from) } catch (_: IOException) { return }
        val found = tags.mapNotNull { tag -> old.getAttribute(tag)?.let { tag to it } }
        if (found.isEmpty()) return
        val new = ExifInterface(to)
        for ((tag, value) in found) new.setAttribute(tag, value)
        new.saveAttributes()
    }

    val KEPT = listOf(
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
    )
}
