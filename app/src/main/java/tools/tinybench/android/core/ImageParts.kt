package tools.tinybench.android.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * Takes a JPEG, PNG or WebP file apart, and keeps only what is needed to draw it. So the picture isn't compressed again, and
 * anything unknown is left out: details, notes, small previews, other photos, or a video after the end.
 */
class ImageParts private constructor(
    /** The file without anything that isn't the picture. Which way is up is gone too: see [turned]. */
    val clean: ByteArray,
    private val mime: String,
    /** There was more than Exif, which people can't see in the list of details. */
    val hidesMore: Boolean,
    val jpeg: Jpeg? = null,
) {
    /** What a PDF needs to know to show a JPEG. The size is as stored, before turning. */
    class Jpeg(val width: Int, val height: Int, val colors: Int, val profile: ByteArray?, val isCommon: Boolean)

    /** The clean file, which only says which way is up, as Exif does with 1 to 8. */
    fun turned(orientation: Int): ByteArray {
        if (orientation !in 2..8) return clean
        val exif = byteArrayOf(0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0)
        return when (mime) {
            ImageFormat.JPEG.mime -> insert(2, byteArrayOf(-1, 0xE1.toByte(), 0, 34) + "Exif\u0000\u0000".toByteArray() + exif)
            ImageFormat.PNG.mime -> insert(PNG_HEADER, pngChunk("eXIf", exif))
            else -> {
                val file = clean + "EXIF".toByteArray() + little(exif.size) + exif
                file[WEBP_FLAGS] = (file[WEBP_FLAGS].toInt() or 0x08).toByte()
                little(file.size - 8).copyInto(file, 4)
                file
            }
        }
    }

    /** The clean JPEG or PNG, which says how big it is on paper. */
    fun sized(dotsPerInch: Int): ByteArray = when {
        mime == ImageFormat.PNG.mime -> {
            val perMeter = big(Math.round(dotsPerInch / 0.0254).toInt())
            insert(PNG_HEADER, pngChunk("pHYs", perMeter + perMeter + byteArrayOf(1)))
        }
        has(clean, 6, "JFIF\u0000") -> clean.copyOf().also {
            it[13] = 1
            for (at in listOf(14, 16)) { it[at] = (dotsPerInch shr 8).toByte(); it[at + 1] = dotsPerInch.toByte() }
        }
        else -> clean
    }

    private fun insert(at: Int, part: ByteArray) = clean.copyOfRange(0, at) + part + clean.copyOfRange(at, clean.size)

    companion object {
        /** After the signature and the first part, which is always the same size. */
        private const val PNG_HEADER = 33
        private const val WEBP_FLAGS = 20

        /** Null for other kinds, and for files that are damaged. */
        fun of(file: ByteArray): ImageParts? = try {
            when {
                has(file, 0, "\u00FF\u00D8") -> jpeg(file)
                has(file, 0, "\u0089PNG\r\n\u001A\n") -> png(file)
                has(file, 0, "RIFF") && has(file, 8, "WEBP") -> webp(file)
                else -> null
            }
        } catch (_: IndexOutOfBoundsException) {
            null
        }

        private fun jpeg(file: ByteArray): ImageParts? {
            val out = ByteArrayOutputStream(file.size).apply { write(file, 0, 2) }
            val profile = sortedMapOf<Int, ByteArray>()
            var hidesMore = false
            var frame: Jpeg? = null
            var at = 2
            while (true) {
                if (file.byte(at) != 0xFF) return null
                while (file.byte(at + 1) == 0xFF) at++
                val marker = file.byte(at + 1)
                if (marker == 0xD9) {
                    out.write(file, at, 2)
                    val shape = frame ?: return null
                    return ImageParts(
                        out.toByteArray(), ImageFormat.JPEG.mime, hidesMore || at + 2 < file.size,
                        Jpeg(shape.width, shape.height, shape.colors, joined(profile.values), shape.isCommon),
                    )
                }
                if (marker == 0x01 || marker in 0xD0..0xD7) { out.write(file, at, 2); at += 2; continue }
                val length = file.byte(at + 2) * 256 + file.byte(at + 3)
                var end = at + 2 + length
                if (length < 2 || end > file.size) return null
                val keeps = when (marker) {
                    0xE0 -> has(file, at + 4, "JFIF\u0000") && length == 16 // Longer has a small preview in it.
                    0xE2 -> has(file, at + 4, "ICC_PROFILE\u0000").also { if (it) profile[file.byte(at + 16)] = file.copyOfRange(at + 18, end) }
                    0xEE -> has(file, at + 4, "Adobe")
                    in 0xE1..0xEF, 0xFE -> false
                    else -> true
                }
                if (!keeps && !has(file, at + 4, "Exif\u0000") && marker != 0xE0) hidesMore = true
                if (marker in 0xC0..0xCF && marker !in listOf(0xC4, 0xC8, 0xCC)) {
                    frame = Jpeg(
                        file.byte(at + 7) * 256 + file.byte(at + 8), file.byte(at + 5) * 256 + file.byte(at + 6), file.byte(at + 9), null,
                        isCommon = marker <= 0xC2 && file.byte(at + 4) == 8,
                    )
                }
                if (marker == 0xDA) { // The picture itself follows, up to the next marker.
                    while (!(file.byte(end) == 0xFF && file.byte(end + 1).let { it != 0 && it !in 0xD0..0xD7 })) end++
                }
                if (keeps) out.write(file, at, end - at)
                at = end
            }
        }

        private fun joined(parts: Collection<ByteArray>) = if (parts.isEmpty()) null else parts.reduce { all, part -> all + part }

        private val PNG_KEPT = setOf(
            "IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "cICP", "mDCV", "cLLI", "sBIT", "bKGD", "acTL", "fcTL", "fdAT",
        )

        private fun png(file: ByteArray): ImageParts? {
            val out = ByteArrayOutputStream(file.size).apply { write(file, 0, 8) }
            var hidesMore = false
            var at = 8
            while (true) {
                val length = (0..3).fold(0L) { all, index -> all * 256 + file.byte(at + index) }
                val end = at + 12 + length
                if (end > file.size) return null
                val name = String(file, at + 4, 4, Charsets.ISO_8859_1)
                if (name in PNG_KEPT) out.write(file, at, (end - at).toInt()) else if (name !in listOf("eXIf", "pHYs", "hIST")) hidesMore = true
                at = end.toInt()
                if (name == "IEND") return ImageParts(out.toByteArray(), ImageFormat.PNG.mime, hidesMore || at < file.size)
            }
        }

        private val WEBP_KEPT = setOf("VP8 ", "VP8L", "VP8X", "ALPH", "ANIM", "ANMF", "ICCP")

        private fun webp(file: ByteArray): ImageParts {
            val out = ByteArrayOutputStream(file.size).apply { write(file, 0, 12) }
            var hidesMore = false
            var at = 12
            val last = minOf(file.size.toLong(), 8 + littleAt(file, 4))
            while (at + 8 <= last) {
                val name = String(file, at, 4, Charsets.ISO_8859_1)
                val length = littleAt(file, at + 4)
                val end = at + 8 + length + length % 2
                // Some apps leave out the byte that makes the last part even.
                if (end > file.size + 1L) throw IndexOutOfBoundsException()
                if (name in WEBP_KEPT) {
                    out.write(file, at, minOf(end, file.size.toLong()).toInt() - at)
                    if (end > file.size) out.write(0)
                } else if (name != "EXIF") {
                    hidesMore = true
                }
                at = end.toInt()
            }
            val clean = out.toByteArray()
            // It must not promise details that are gone.
            if (has(clean, 12, "VP8X")) clean[WEBP_FLAGS] = (clean[WEBP_FLAGS].toInt() and 0x0C.inv()).toByte()
            little(clean.size - 8).copyInto(clean, 4)
            return ImageParts(clean, ImageFormat.WEBP.mime, hidesMore || at < file.size)
        }

        private fun pngChunk(name: String, data: ByteArray): ByteArray {
            val body = name.toByteArray() + data
            return big(data.size) + body + big(CRC32().apply { update(body) }.value.toInt())
        }

        private fun ByteArray.byte(at: Int) = this[at].toInt() and 0xFF
        private fun has(file: ByteArray, at: Int, text: String) =
            at + text.length <= file.size && text.indices.all { file.byte(at + it) == text[it].code }
        private fun big(value: Int) = ByteArray(4) { (value ushr (24 - it * 8)).toByte() }
        private fun little(value: Int) = ByteArray(4) { (value ushr (it * 8)).toByte() }
        private fun littleAt(file: ByteArray, at: Int) = (3 downTo 0).fold(0L) { all, index -> all * 256 + file.byte(at + index) }
    }
}
