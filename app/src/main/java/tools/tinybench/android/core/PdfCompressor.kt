package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.ceil

/** Makes the pictures in a PDF smaller. Everything else stays as it is: text, links, forms, bookmarks and page sizes. */
object PdfCompressor {
    /** [density] is the most pixels an inch of paper gets. */
    enum class Level(val density: Int, val quality: Int) { SMALLEST(110, 45), BALANCED(150, 65), BEST(220, 80) }

    /** If it isn't smaller, the result is the original. */
    data class Result(val summary: PdfSummary, val isSmaller: Boolean, val brokeSignature: Boolean)

    /**
     * Saves a smaller copy, or a copy of the original if this level doesn't make it smaller. [memory] says how much may be
     * used. [goOn] is told how far it is, from 0 to 1, and throws to stop.
     */
    fun compress(file: File, to: File, level: Level, memory: () -> Long = { Long.MAX_VALUE }, goOn: (Float) -> Unit = {}): Result =
        PdfFiles.writing(listOf(to)) {
            val leaving = HashSet<String>()
            while (true) {
                val pass = Pass(level, leaving, memory, goOn)
                pass.run(file, to)
                // A reader sees something else in these than we did, so they stay as they were.
                val wrong = pass.changed.filterValues { page -> goOn(1f); !looksTheSame(file, to, page) }.keys
                if (wrong.isEmpty()) {
                    // Less than 1% isn't worth softer pictures.
                    if (to.length() < file.length() - file.length() / 100) return@writing Result(PdfFiles.inspect(to), true, pass.isSigned)
                    // With more memory it could be, so don't say that it's as small as it gets.
                    if (pass.wasShort) throw PdfProblem(PdfProblem.Kind.TOO_BIG)
                    break
                }
                leaving += wrong
            }
            file.copyTo(to, overwrite = true)
            Result(PdfFiles.inspect(to), isSmaller = false, brokeSignature = false)
        }

    /** Compares the colours of a page in small blocks. Paper grain and fine patterns differ a little. */
    private fun looksTheSame(old: File, new: File, page: Int): Boolean = try {
        blocks(old, page).zip(blocks(new, page)).all { (before, after) -> abs(before - after) < 48 }
    } catch (_: IOException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun blocks(file: File, page: Int): List<Int> {
        val picture = PdfPages(file).use { it.draw(page, 480) }
        val pixels = IntArray(picture.width * BLOCK)
        val sums = mutableListOf<Int>()
        for (top in 0..picture.height - BLOCK step BLOCK) {
            picture.getPixels(pixels, 0, picture.width, 0, top, picture.width, BLOCK)
            for (left in 0..picture.width - BLOCK step BLOCK) {
                val colors = IntArray(3)
                for (y in 0 until BLOCK) for (x in left until left + BLOCK) {
                    val pixel = pixels[y * picture.width + x]
                    colors[0] += Color.red(pixel); colors[1] += Color.green(pixel); colors[2] += Color.blue(pixel)
                }
                colors.mapTo(sums) { it / (BLOCK * BLOCK) }
            }
        }
        picture.recycle()
        return sums
    }

    private const val BLOCK = 20

    /** One go at the whole file. [leaving] are kinds of pictures that stay as they are. */
    private class Pass(private val level: Level, private val leaving: Set<String>, private val memory: () -> Long, private val goOn: (Float) -> Unit) {
        /** A page, by its index, for each kind of picture that was changed. */
        val changed = HashMap<String, Int>()
        var isSigned = false
            private set
        var wasShort = false
            private set

        fun run(file: File, to: File) = PdfFiles.open(file, scratch = to).use { document ->
            isSigned = PdfFiles.isSigned(document)
            val places = PicturePlaces(document) { goOn(0f) }
            val all = document.document.objects.mapNotNull { it.`object` }
            val streams = all.filterIsInstance<COSStream>()
            // Pictures that say how see-through others are, and which.
            val masked = streams.filter(::isPicture).groupBy { it.getDictionaryObject(COSName.SMASK) as? COSStream }
            val loose = usedElsewhere(all, places)
            streams.forEachIndexed { index, stream ->
                goOn(index.toFloat() / streams.size)
                if (isPicture(stream)) {
                    val users = masked[stream]
                    val owners = users ?: listOf(stream)
                    val shown = owners.mapNotNull { places.found[it] }
                    val isKnown = !places.gaveUp && shown.size == owners.size && (owners + stream).none { it in loose }
                    val dots = level.density / 72f
                    val size = if (isKnown) shown.maxOf { it.width } * dots to shown.maxOf { it.height } * dots else null
                    shrink(stream, users != null, size, shown.firstOrNull()?.page)
                } else {
                    pack(stream)
                }
            }
            document.isAllSecurityToBeRemoved = true
            PdfFiles.save(document, to)
        }

        private fun isPicture(stream: COSStream) = stream.getCOSName(COSName.SUBTYPE) == COSName.IMAGE

        /** Patterns, stamps and the like have pictures too, in sizes that weren't followed. */
        private fun usedElsewhere(all: List<COSBase>, places: PicturePlaces): Set<COSBase> = buildSet {
            for (holder in all) {
                if (holder !is COSDictionary || holder in places.followed || holder.getCOSName(COSName.TYPE) == COSName.PAGES) continue
                val drawings = (holder.getDictionaryObject(COSName.RESOURCES) as? COSDictionary)?.getDictionaryObject(COSName.XOBJECT)
                (drawings as? COSDictionary)?.keySet()?.forEach { name -> drawings.getDictionaryObject(name)?.let(::add) }
            }
        }

        /** What was stored as it is takes less room packed. */
        private fun pack(stream: COSStream) {
            if (stream.filters != null || stream.containsKey(COSName.F) || stream.getCOSName(COSName.TYPE) == COSName.METADATA) return
            if (stream.length !in 200..50_000_000) return
            val plain = stream.createRawInputStream().use { it.readBytes() }
            stream.createOutputStream(COSName.FLATE_DECODE).use { it.write(plain) }
        }

        /** [size] is what it needs in pixels, or null if that isn't known. */
        private fun shrink(stream: COSStream, isMask: Boolean, size: Pair<Float, Float>?, page: Int?) {
            val picture = PdfPicture.of(stream, isMask) ?: return
            if (picture.kind in leaving) return
            var part = if (size == null) 1f else maxOf(size.first / picture.width, size.second / picture.height)
            // A little smaller isn't worth making it softer.
            if (part > 0.85f) part = 1f
            if (isMask && part == 1f) return
            val width = ceil(picture.width * part).toInt().coerceAtLeast(1)
            val height = ceil(picture.height * part).toInt().coerceAtLeast(1)
            if (picture.needs(width, height) > memory() / 3 * 2) { wasShort = true; return }
            val new = try {
                picture.smaller(width, height, level.quality)
            } catch (_: OutOfMemoryError) {
                wasShort = true
                null
            } catch (_: IOException) { // It can't be read, so it stays.
                null
            } ?: return
            // Drawings and screenshots are stored without loss, and stay sharp unless there is a lot to gain.
            if (new.data.size >= stream.length * if (picture.isJpeg || isMask) 0.9 else 0.6) return
            new.putIn(stream)
            changed.putIfAbsent(picture.kind, page ?: return)
        }
    }
}

/**
 * A picture inside a PDF that can be made smaller. Its numbers are never converted to other colours, so the PDF's own colour
 * profile, masks and other settings for it stay right.
 */
private class PdfPicture private constructor(
    private val stream: COSStream, val width: Int, val height: Int, private val isGray: Boolean, val isJpeg: Boolean, private val isMask: Boolean,
) {
    /** Pictures of one kind are stored the same way, so checking one of them says enough about the others. */
    val kind = "$isGray $isJpeg $isMask ${stream.containsKey(COSName.SMASK)} ${stream.getDictionaryObject(COSName.DECODE)}"

    /** Jpegs can be read with pixels left out: half, a quarter or an eighth stay. */
    private fun skip(width: Int, height: Int) =
        if (!isJpeg) 1 else listOf(8, 4, 2).firstOrNull { this.width / it >= width && this.height / it >= height } ?: 1

    fun needs(width: Int, height: Int): Long = skip(width, height).let { this.width.toLong() / it * (this.height / it) * 4 } * 2

    class New(val data: ByteArray, private val width: Int, private val height: Int, private val filter: COSName) {
        fun putIn(stream: COSStream) {
            stream.createRawOutputStream().use { it.write(data) }
            stream.setItem(COSName.FILTER, filter)
            stream.removeItem(COSName.DECODE_PARMS)
            stream.setInt(COSName.WIDTH, width)
            stream.setInt(COSName.HEIGHT, height)
            stream.setInt(COSName.BITS_PER_COMPONENT, 8)
        }
    }

    /** Null if it can't be done without changing its colours. */
    fun smaller(width: Int, height: Int, quality: Int): New? {
        var picture = if (isJpeg) jpeg(skip(width, height)) ?: return null else plain()
        try {
            // Halves first: going down in one step would leave out pixels.
            while (picture.width > width || picture.height > height) {
                val next = picture.scale(maxOf(width, (picture.width + 1) / 2), maxOf(height, (picture.height + 1) / 2))
                if (next !== picture) picture.recycle()
                picture = next
            }
            if (isMask) return New(packed(picture), picture.width, picture.height, COSName.FLATE_DECODE)
            val data = if (isGray) GrayJpeg.write(greens(picture), picture.width, picture.height, quality)
            else ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            // The PDF says how many numbers a pixel has, and that must stay true.
            if (components(data) != if (isGray) 1 else 3) return null
            return New(data, picture.width, picture.height, COSName.DCT_DECODE)
        } finally {
            picture.recycle()
        }
    }

    private fun jpeg(skip: Int): Bitmap? {
        val data = PDStream(stream).createInputStream(listOf(COSName.DCT_DECODE.name, "DCT")).use { withoutProfile(it.readBytes()) }
        if (components(data) != if (isGray) 1 else 3) return null
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, size)
        if (size.outWidth != width || size.outHeight != height) return null
        return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = skip })
    }

    private fun plain(): Bitmap = createBitmap(width, height).also { picture ->
        val row = ByteArray(width * if (isGray) 1 else 3)
        val pixels = IntArray(width)
        stream.createInputStream().use { input ->
            for (y in 0 until height) {
                input.fill(row)
                for (x in 0 until width) {
                    pixels[x] = if (isGray) Color.rgb(row[x].toInt() and 255, row[x].toInt() and 255, row[x].toInt() and 255)
                    else Color.rgb(row[x * 3].toInt() and 255, row[x * 3 + 1].toInt() and 255, row[x * 3 + 2].toInt() and 255)
                }
                picture.setPixels(pixels, 0, width, 0, y, width, 1)
            }
        }
    }

    private fun InputStream.fill(row: ByteArray) {
        var done = 0
        while (done < row.size) {
            val read = read(row, done, row.size - done)
            if (read < 0) throw EOFException()
            done += read
        }
    }

    /** The one number that each pixel of a grey picture has. */
    private fun greens(picture: Bitmap): ByteArray {
        val bytes = ByteArray(picture.width * picture.height)
        val pixels = IntArray(picture.width)
        for (y in 0 until picture.height) {
            picture.getPixels(pixels, 0, picture.width, 0, y, picture.width, 1)
            for (x in pixels.indices) bytes[y * picture.width + x] = Color.green(pixels[x]).toByte()
        }
        return bytes
    }

    private fun packed(picture: Bitmap): ByteArray =
        ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(greens(picture)) } }.toByteArray()

    companion object {
        /**
         * Null for what is left as it is: pictures with 1, 2, 4 or 16 bits, with a palette, in CMYK or spot colours, or with a
         * colour that counts as see-through, and those in rarer formats. Most of those are small already.
         */
        fun of(stream: COSStream, isMask: Boolean): PdfPicture? {
            val width = stream.getInt(COSName.WIDTH)
            val height = stream.getInt(COSName.HEIGHT)
            if (width !in 1..65_000 || height !in 1..65_000 || stream.containsKey(COSName.F)) return null
            if (stream.getBoolean(COSName.IMAGE_MASK, false) || stream.getDictionaryObject(COSName.MASK) is COSArray) return null
            // Colours that are already mixed with their background need to keep matching it exactly.
            val mask = stream.getDictionaryObject(COSName.SMASK) as? COSStream
            if (stream.containsKey(COSName.MATTE) || mask?.containsKey(COSName.MATTE) == true || (mask != null && isMask)) return null
            val filters = when (val filters = stream.filters) {
                is COSName -> listOf(filters)
                is COSArray -> filters.map { it as? COSName ?: return null }
                else -> emptyList()
            }
            val isJpeg = filters.lastOrNull() == COSName.DCT_DECODE
            if ((if (isJpeg) filters.dropLast(1) else filters).any { it != COSName.FLATE_DECODE }) return null
            if (isJpeg && (isMask || stream.containsKey(COSName.DECODE_PARMS))) return null
            val bits = stream.getDictionaryObject(COSName.BITS_PER_COMPONENT) as? COSInteger
            if (bits?.intValue() != 8 && !(bits == null && isJpeg)) return null
            val numbers = numbers(stream.getDictionaryObject(COSName.COLORSPACE)) ?: return null
            return PdfPicture(stream, width, height, numbers == 1, isJpeg, isMask)
        }

        /** 1 for grey and 3 for RGB. */
        private fun numbers(space: COSBase?): Int? = when (((space as? COSArray)?.getObject(0) ?: space) as? COSName) {
            COSName.DEVICEGRAY, COSName.CALGRAY -> 1
            COSName.DEVICERGB, COSName.CALRGB -> 3
            COSName.ICCBASED -> ((space as COSArray).getObject(1) as? COSStream)?.getInt(COSName.N)?.takeIf { it == 1 || it == 3 }
            else -> null
        }

        /** Calls [use] with the kind, start and end of each part before the picture itself. */
        private fun parts(jpeg: ByteArray, use: (Int, Int, Int) -> Unit) {
            var at = 2
            while (at + 4 <= jpeg.size && jpeg[at].toInt() and 255 == 0xFF) {
                val kind = jpeg[at + 1].toInt() and 255
                if (kind == 0xFF) { at++; continue }
                val end = at + 2 + ((jpeg[at + 2].toInt() and 255) shl 8) + (jpeg[at + 3].toInt() and 255)
                if (kind == 0xDA || end > jpeg.size) return
                use(kind, at, end)
                at = end
            }
        }

        fun components(jpeg: ByteArray): Int? {
            var found: Int? = null
            parts(jpeg) { kind, start, end -> if (kind in 0xC0..0xCF && kind !in listOf(0xC4, 0xC8, 0xCC) && end - start > 9) found = jpeg[start + 9].toInt() }
            return found
        }

        /** Android would use a profile inside the JPEG to change its numbers. PDF readers go by the PDF. */
        fun withoutProfile(jpeg: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(jpeg.size)
            var from = 0
            parts(jpeg) { kind, start, end -> if (kind == 0xE2) { out.write(jpeg, from, start - from); from = end } }
            out.write(jpeg, from, jpeg.size - from)
            return out.toByteArray()
        }
    }
}
