package tools.tinybench.android.core

import android.graphics.ColorSpace
import androidx.exifinterface.media.ExifInterface
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Puts photos in a PDF. */
object ImagesToPdf {
    enum class Paper(val width: Float, val height: Float) {
        /** Each page has its photo's shape. */
        FIT(595f, 0f), A4(595f, 842f), LETTER(612f, 792f)
    }

    /** A picture in the PDF, and which way is up in it, as Exif says it. */
    private class Placed(val image: PDImageXObject, val turn: Int) {
        val width = (if (turn > 4) image.height else image.width).toFloat()
        val height = (if (turn > 4) image.width else image.height).toFloat()
    }

    /**
     * One photo per page. Paper turns sideways for wide photos. JPEGs go in as they are, without their hidden details, and PNGs
     * without loss. A PDF can't hold the other kinds, so those become JPEGs. [fits] says if a photo can be held in memory, and
     * [goOn] is asked before each photo, and throws to stop.
     */
    fun write(
        photos: List<File>, to: File, paper: Paper = Paper.FIT, margin: Float = 0f, fits: (ImageSummary) -> Boolean = { true }, goOn: () -> Unit = {},
    ): PdfSummary = PdfFiles.writing(listOf(to)) {
        if (photos.isEmpty()) throw PdfProblem(PdfProblem.Kind.EMPTY)
        PDDocument(PdfFiles.onDisk(to)).use { document ->
            for (photo in photos) {
                goOn()
                draw(place(photo, document, fits), document, paper, margin)
            }
            goOn()
            PdfFiles.save(document, to)
        }
        PdfSummary(photos.size, to.length())
    }

    private fun draw(photo: Placed, document: PDDocument, paper: Paper, margin: Float) {
        var width = paper.width
        var height = paper.height
        val shape = photo.height / photo.width
        if (paper == Paper.FIT) height = (width - margin * 2) * shape + margin * 2
        else if (photo.width > photo.height) width = height.also { height = width }
        val scale = minOf((width - margin * 2) / photo.width, (height - margin * 2) / photo.height)
        val w = photo.width * scale
        val h = photo.height * scale
        val x = (width - w) / 2
        val y = (height - h) / 2
        // Where the picture's own right and up go, and where its bottom left corner ends up.
        val place = when (photo.turn) {
            2 -> Matrix(-w, 0f, 0f, h, x + w, y)
            3 -> Matrix(-w, 0f, 0f, -h, x + w, y + h)
            4 -> Matrix(w, 0f, 0f, -h, x, y + h)
            5 -> Matrix(0f, -h, -w, 0f, x + w, y + h)
            6 -> Matrix(0f, -h, w, 0f, x, y + h)
            7 -> Matrix(0f, h, w, 0f, x, y)
            8 -> Matrix(0f, h, -w, 0f, x + w, y)
            else -> Matrix(w, 0f, 0f, h, x, y)
        }
        val page = PDPage(PDRectangle(width, height)).also(document::addPage)
        PDPageContentStream(document, page).use { it.drawImage(photo.image, place) }
    }

    private fun place(photo: File, document: PDDocument, fits: (ImageSummary) -> Boolean): Placed {
        val image = ImageFiles.inspect(photo)
        if (image.mime == ImageFormat.JPEG.mime) {
            val parts = ImageParts.of(photo.readBytes())
            parts?.let { jpeg(it, document) }?.let { return Placed(it, turn(photo)) }
        }
        if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
        if (image.mime == ImageFormat.PNG.mime) {
            val picture = ImageFiles.picture(photo, colors = ColorSpace.get(ColorSpace.Named.SRGB))
            try { return Placed(LosslessFactory.createFromImage(document, picture), 1) } finally { picture.recycle() }
        }
        val picture = ImageFiles.picture(photo)
        val solid = if (picture.hasAlpha()) ImageFiles.flatten(picture) else picture
        try {
            val out = ByteArrayOutputStream()
            solid.compress(ImageFiles.encoder(ImageFormat.JPEG), 85, out)
            val made = ImageParts.of(out.toByteArray())?.let { jpeg(it, document) } ?: throw ImageProblem(ImageProblem.Kind.COULD_NOT_SAVE)
            return Placed(made, 1)
        } finally {
            picture.recycle()
            solid.recycle()
        }
    }

    /** Null if PDF readers might not show it right. */
    private fun jpeg(parts: ImageParts, document: PDDocument): PDImageXObject? {
        val jpeg = parts.jpeg?.takeIf { it.isCommon && it.width > 0 && it.height > 0 } ?: return null
        val (colors, kind) = when (jpeg.colors) { 1 -> PDDeviceGray.INSTANCE to "GRAY"; 3 -> PDDeviceRGB.INSTANCE to "RGB "; else -> return null }
        val image = PDImageXObject(document, parts.clean.inputStream(), COSName.DCT_DECODE, jpeg.width, jpeg.height, 8, colors)
        // Readers don't look for the colour profile in the JPEG, and photos from many phones would turn out dull.
        val profile = jpeg.profile?.takeIf { it.size > 128 && String(it, 16, 4, Charsets.ISO_8859_1) == kind } ?: return image
        val stream = document.document.createCOSStream()
        stream.createOutputStream(COSName.FLATE_DECODE).use { it.write(profile) }
        stream.setInt(COSName.N, jpeg.colors)
        image.cosObject.setItem(COSName.COLORSPACE, COSArray().apply { add(COSName.ICCBASED); add(stream) })
        return image
    }

    private fun turn(photo: File) = try {
        ExifInterface(photo).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1).takeIf { it in 1..8 } ?: 1
    } catch (_: IOException) {
        1
    }
}
