package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.BreakIterator
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.json.JSONObject
import tools.tinybench.android.R

/** The small picture of a website, with letters or a [picture] on a shape. */
class Favicon(
    private val text: String, private val picture: Bitmap?, private val face: Face, private val isBold: Boolean,
    private val shape: Shape, private val ink: Int, private val ground: Int, /** On each side, in percent. */ private val padding: Int,
) {
    enum class Face(@param:StringRes val title: Int) {
        SANS(R.string.face_sans), SERIF(R.string.face_serif), MONO(R.string.face_mono);
        val typeface: Typeface get() = when (this) { SANS -> Typeface.SANS_SERIF; SERIF -> Typeface.SERIF; MONO -> Typeface.MONOSPACE }
    }
    enum class Shape(@param:StringRes val title: Int) { ROUNDED(R.string.shape_rounded), CIRCLE(R.string.shape_circle), SQUARE(R.string.shape_square), NONE(R.string.none) }

    /** Apple cuts the corners itself and shows see-through parts black, so for that it is [isSolid]. */
    fun draw(side: Int, isSolid: Boolean = false): Bitmap {
        val made = createBitmap(side, side)
        val canvas = Canvas(made)
        val size = side.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ground }
        when (if (isSolid) Shape.SQUARE else shape) {
            Shape.ROUNDED -> canvas.drawRoundRect(RectF(0f, 0f, size, size), size * 0.22f, size * 0.22f, paint)
            Shape.CIRCLE -> canvas.drawCircle(size / 2, size / 2, size / 2, paint)
            Shape.SQUARE -> canvas.drawRect(0f, 0f, size, size, paint)
            Shape.NONE -> Unit
        }
        val room = size * (1 - padding / 50f)
        if (picture != null) {
            val zoom = min(room / picture.width, room / picture.height)
            val (w, h) = picture.width * zoom to picture.height * zoom
            val fitted = ImageResizer.scaled(picture, max(1, w.roundToInt()), max(1, h.roundToInt()))
            canvas.drawBitmap(fitted, null, RectF((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        } else if (text.isNotEmpty()) {
            val letters = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = ink; typeface = Typeface.create(face.typeface, if (isBold) 800 else 500, false); textSize = 200f }
            val box = Rect().also { letters.getTextBounds(text, 0, text.length, it) }
            letters.textSize = 200f * room / max(letters.measureText(text), box.height().toFloat()).coerceAtLeast(1f)
            letters.getTextBounds(text, 0, text.length, box)
            canvas.drawText(text, (size - letters.measureText(text)) / 2, size / 2 - box.exactCenterY(), letters)
        }
        return made
    }

    private fun png(side: Int, isSolid: Boolean = false) = ByteArrayOutputStream().also { out -> draw(side, isSolid).let { it.compress(Bitmap.CompressFormat.PNG, 100, out); it.recycle() } }.toByteArray()

    /** Each file by its name. */
    fun files(site: String): Map<String, ByteArray> = linkedMapOf(
        "favicon.ico" to ico(listOf(16, 32, 48).associateWith { png(it) }),
        "favicon-16x16.png" to png(16), "favicon-32x32.png" to png(32), "icon-192.png" to png(192), "icon-512.png" to png(512),
        "apple-touch-icon.png" to png(180, isSolid = true),
        "site.webmanifest" to manifest(site).toByteArray(),
        "README.txt" to "Put these files at the root of your site and add to <head>:\n\n$HTML\n".toByteArray(),
    )

    private fun manifest(site: String): String {
        val color = JSONObject.quote(ColorCode.hex(ground))
        fun icon(side: Int) = "    {\n      \"src\": \"/icon-$side.png\",\n      \"sizes\": \"${side}x$side\",\n      \"type\": \"image/png\"\n    }"
        return "{\n  \"name\": ${quoted(site)},\n  \"short_name\": ${quoted(site.take(12))},\n  \"icons\": [\n${icon(192)},\n${icon(512)}\n  ],\n  \"theme_color\": $color,\n  \"background_color\": $color,\n  \"display\": \"standalone\"\n}"
    }
    private fun quoted(text: String) = JSONObject.quote(text).replace("\\/", "/")

    companion object {
        val HTML = """
            <link rel="icon" href="/favicon.ico" sizes="32x32">
            <link rel="icon" type="image/png" sizes="16x16" href="/favicon-16x16.png">
            <link rel="icon" type="image/png" sizes="32x32" href="/favicon-32x32.png">
            <link rel="apple-touch-icon" href="/apple-touch-icon.png">
            <link rel="manifest" href="/site.webmanifest">
        """.trimIndent()

        /** The first three letters. One emoji can be made of several characters. */
        fun shortened(text: String): String {
            val parts = BreakIterator.getCharacterInstance().apply { setText(text.trim()) }
            var end = 0
            repeat(3) { parts.next().let { if (it != BreakIterator.DONE) end = it } }
            return text.trim().take(end)
        }

        /** An .ico file with PNG pictures inside, by their size. */
        fun ico(pictures: Map<Int, ByteArray>): ByteArray {
            var at = 6 + 16 * pictures.size
            val out = ByteBuffer.allocate(at + pictures.values.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
            out.putShort(0).putShort(1).putShort(pictures.size.toShort())
            for ((side, data) in pictures) {
                val short = (if (side >= 256) 0 else side).toByte()
                out.put(short).put(short).putShort(0).putShort(1).putShort(32).putInt(data.size).putInt(at)
                at += data.size
            }
            pictures.values.forEach(out::put)
            return out.array()
        }
    }
}
