package tools.tinybench.android.core

import android.graphics.BitmapFactory
import android.webkit.MimeTypeMap
import androidx.annotation.StringRes
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.text.NumberFormat
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import tools.tinybench.android.R

/** What a photo says about itself: where, when and with what it was taken. */
data class ImageDetails(val sections: List<Section>, val hasLocation: Boolean) {
    /** Without a [value], it is only known to be there. */
    data class Field(@param:StringRes val name: Int, val value: String?)
    data class Section(@param:StringRes val name: Int, val fields: List<Field>)

    enum class Removal { EVERYTHING, LOCATION }
    data class Cleaned(val file: File, val format: ImageFormat, val isSameKind: Boolean)

    /** Nothing but the picture's own size and colours. */
    val isEmpty get() = !hasLocation && sections.all { it.name == R.string.picture }

    companion object {
        fun read(file: File): ImageDetails {
            val image = ImageFiles.inspect(file)
            val exif = try { ExifInterface(file) } catch (_: IOException) { null }
            fun text(tag: String) = exif?.getAttribute(tag)?.trim { it.isWhitespace() || it == '\u0000' }?.ifEmpty { null }
            fun number(tag: String) = exif?.getAttributeDouble(tag, Double.NaN)?.takeIf { it.isFinite() }
            val place = exif?.latLong
            val altitude = exif?.getAltitude(Double.NaN)?.takeIf { it.isFinite() }
            val more = exif?.getAttributeBytes(ExifInterface.TAG_XMP)
            val sections = listOf(
                section(
                    R.string.location,
                    R.string.coordinates to place?.let { (north, east) ->
                        "${digits(Math.abs(north), 5, 5)}° ${if (north < 0) "S" else "N"}, ${digits(Math.abs(east), 5, 5)}° ${if (east < 0) "W" else "E"}"
                    },
                    R.string.altitude to altitude?.let { "${digits(it, 0)} m" },
                    R.string.direction to number(ExifInterface.TAG_GPS_IMG_DIRECTION)?.let { "${digits(it, 0)}°" },
                    R.string.date to text(ExifInterface.TAG_GPS_DATESTAMP),
                ),
                section(
                    R.string.date,
                    R.string.taken to text(ExifInterface.TAG_DATETIME_ORIGINAL)?.let(::date),
                    R.string.time_zone to text(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                    // Without a date of its own, this gives the one it was taken.
                    R.string.changed to text(ExifInterface.TAG_DATETIME)?.takeIf { it != text(ExifInterface.TAG_DATETIME_ORIGINAL) }?.let(::date),
                ),
                section(
                    R.string.camera,
                    R.string.make to text(ExifInterface.TAG_MAKE), R.string.model to text(ExifInterface.TAG_MODEL),
                    R.string.lens to text(ExifInterface.TAG_LENS_MODEL), R.string.serial_number to text(ExifInterface.TAG_BODY_SERIAL_NUMBER),
                    R.string.shutter to number(ExifInterface.TAG_EXPOSURE_TIME)?.takeIf { it > 0 }?.let(::shutter),
                    R.string.aperture to number(ExifInterface.TAG_F_NUMBER)?.takeIf { it > 0 }?.let { "f/${digits(it, 1)}" },
                    R.string.iso to text(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.substringBefore(',')?.takeIf { it != "0" },
                    R.string.focal_length to number(ExifInterface.TAG_FOCAL_LENGTH)?.takeIf { it > 0 }?.let { "${digits(it, 1)} mm" },
                ),
                section(
                    R.string.notes,
                    R.string.software to text(ExifInterface.TAG_SOFTWARE), R.string.author to text(ExifInterface.TAG_ARTIST),
                    R.string.copyright to text(ExifInterface.TAG_COPYRIGHT), R.string.description to text(ExifInterface.TAG_IMAGE_DESCRIPTION),
                    R.string.comment to text(ExifInterface.TAG_USER_COMMENT),
                )?.fields.orEmpty().let { fields ->
                    val hidden = listOfNotNull(
                        Field(R.string.makers_notes, null).takeIf { exif?.getAttributeBytes(ExifInterface.TAG_MAKER_NOTE)?.isNotEmpty() == true },
                        // Said here, because this can't list what is in there, and it may well be private.
                        Field(R.string.other_hidden, null).takeIf { more?.isNotEmpty() == true || partsOf(file, image)?.hidesMore == true },
                    )
                    Section(R.string.notes, fields + hidden).takeIf { it.fields.isNotEmpty() }
                },
                section(
                    R.string.picture,
                    R.string.size to "${image.width} × ${image.height}",
                    R.string.type to (MimeTypeMap.getSingleton().getExtensionFromMimeType(image.mime) ?: image.mime.substringAfter('/')).uppercase(),
                    R.string.colors to colors(file),
                ),
            )
            val hasLocation = GPS.any { exif?.getAttribute(it) != null } ||
                more?.toString(Charsets.ISO_8859_1)?.contains("GPS", ignoreCase = true) == true
            return ImageDetails(sections.filterNotNull(), hasLocation)
        }

        /**
         * Saves a copy without the details. The picture isn't compressed again if the file can be taken apart. The copy is
         * read back: if anything private is still there, the picture is saved again from its pixels. [place] makes a file
         * for an extension, and [fits] says if a photo can be held in memory.
         */
        fun remove(removal: Removal, file: File, fits: (ImageSummary) -> Boolean, place: (String) -> File): Cleaned {
            val image = ImageFiles.inspect(file)
            val tags = if (removal == Removal.LOCATION) KEPT_WITHOUT_LOCATION else emptyList()
            fun isClean(copy: File) = runCatching {
                val left = read(copy)
                val now = ImageFiles.inspect(copy)
                now.width == image.width && now.height == image.height && if (removal == Removal.LOCATION) !left.hasLocation else left.isEmpty
            }.getOrDefault(false)

            val format = ImageFormat.entries.find { it.mime == image.mime }
            val parts = partsOf(file, image)
            if (format != null && parts != null) {
                val copy = place(format.extension)
                val isDone = try {
                    val turn = ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                    copy.writeBytes(parts.turned(turn))
                    ImageFiles.copyDetails(file, copy, tags)
                    isClean(copy)
                } catch (_: IOException) {
                    false
                }
                if (isDone) return Cleaned(copy, format, true)
                copy.delete()
            }
            if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
            val picture = ImageFiles.picture(file)
            try {
                val chosen = format ?: if (ImageFiles.isSeeThrough(picture)) ImageFormat.PNG else ImageFormat.JPEG
                val copy = place(chosen.extension)
                ImageFiles.save(picture, file, copy, chosen, 95, tags)
                if (isClean(copy)) return Cleaned(copy, chosen, chosen == format)
                copy.delete()
                throw ImageProblem(ImageProblem.Kind.COULD_NOT_SAVE)
            } finally {
                picture.recycle()
            }
        }

        private fun partsOf(file: File, image: ImageSummary): ImageParts? = try {
            if (ImageFormat.entries.any { it.mime == image.mime }) ImageParts.of(file.readBytes()) else null
        } catch (_: OutOfMemoryError) {
            null
        }

        private fun section(@StringRes name: Int, vararg fields: Pair<Int, String?>) =
            fields.mapNotNull { (field, value) -> value?.let { Field(field, it) } }.ifEmpty { null }?.let { Section(name, it) }

        private fun digits(value: Double, most: Int, least: Int = 0): String =
            NumberFormat.getNumberInstance().apply { maximumFractionDigits = most; minimumFractionDigits = least }.format(value)

        private fun shutter(seconds: Double) = if (seconds < 0.5) "1/${Math.round(1 / seconds)} s" else "${digits(seconds, 1)} s"

        /** "2026:05:01 10:30:00" as a date people read. */
        private fun date(text: String): String =
            SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply { isLenient = false }.parse(text, ParsePosition(0))
                ?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it) } ?: text

        private fun colors(file: File) = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            .also { BitmapFactory.decodeFile(file.path, it) }.outColorSpace?.name?.substringBefore(" IEC")

        private val GPS = listOf(
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
        )
        private val KEPT_WITHOUT_LOCATION = ImageFiles.KEPT.filterNot { it.startsWith("GPS") } +
            listOf(ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_LENS_SERIAL_NUMBER)
    }
}
