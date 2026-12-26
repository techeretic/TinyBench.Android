package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import androidx.core.graphics.withClip
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import tools.tinybench.android.R

/**
 * A screenshot on a background, with room around it, round corners, a shadow and a window frame. Sizes are in points: a
 * screenshot of [density] 3, as from a phone, has 3 pixels to a point. Saved at the same [scale], it keeps every pixel.
 */
data class ScreenshotStyle(
    val density: Int = 1,
    val scale: Int = 1,
    val padding: Int = 64,
    val radius: Int = 12,
    val shadow: ShadowPreset? = ShadowPreset.SOFT,
    val ground: Ground = Ground.GRADIENT,
    val gradient: GradientPreset = GradientPreset.DUSK,
    val color: Int = 0xE8E9F3,
    /** Of a picture in the background. */
    val blur: Int = 12,
    val frame: Frame = Frame.NONE,
    val address: String = "",
    val shape: Shape = Shape.FIT,
    val watermark: String = "",
    val marks: List<Mark> = emptyList(),
) {
    enum class Ground(@param:StringRes val title: Int) { GRADIENT(R.string.ground_gradient), COLOR(R.string.color), IMAGE(R.string.ground_photo), NONE(R.string.none) }
    enum class Frame(@param:StringRes val title: Int) { NONE(R.string.none), LIGHT(R.string.frame_light), DARK(R.string.frame_dark) }
    /** Null shows words. */
    enum class Shape(val title: String?, /** Width by height. 0 is as large as needed. */ val ratio: Double) {
        FIT(null, 0.0), SQUARE("1:1", 1.0), PORTRAIT("4:5", 0.8), WIDE("16:9", 16.0 / 9), TALL("9:16", 9.0 / 16), CARD("1.91:1", 1.91), CLASSIC("4:3", 4.0 / 3)
    }

    /** Something on the screenshot, in its own pixels. A text only has a beginning. */
    data class Mark(val kind: Kind, val x: Int, val y: Int, val x2: Int, val y2: Int, val color: Int, val text: String = "") {
        enum class Kind(@param:StringRes val title: Int) {
            BOX(R.string.mark_box), ARROW(R.string.mark_arrow), TEXT(R.string.text), COVER(R.string.mark_cover), BLUR(R.string.mark_blur), PIXELATE(R.string.mark_pixelate)
        }
        val left get() = min(x, x2); val top get() = min(y, y2); val right get() = max(x, x2); val bottom get() = max(y, y2)
        val length get() = hypot((x2 - x).toDouble(), (y2 - y).toDouble())
    }

    /** All of it in points, and where the screenshot is with its frame. */
    data class Layout(val width: Int, val height: Int, val x: Int, val y: Int, val across: Double, val down: Double, val bar: Int)

    fun layout(width: Int, height: Int): Layout {
        val across = width.toDouble() / density; val down = height.toDouble() / density
        val bar = if (frame == Frame.NONE) 0 else BAR
        var w = across + 2 * padding; var h = down + bar + 2 * padding
        if (shape.ratio > 0) { if (w / h > shape.ratio) h = w / shape.ratio else w = h * shape.ratio }
        // Whole points, so the pixels of the screenshot stay whole.
        val (allW, allH) = ceil(w).toInt() to ceil(h).toInt()
        return Layout(allW, allH, ((allW - across) / 2).roundToInt(), ((allH - down - bar) / 2).roundToInt(), across, down, bar)
    }

    /** How many pixels a point gets when saved, so that no more than [MOST] are needed. */
    fun fittingScale(width: Int, height: Int) = layout(width, height).let { min(scale.toDouble(), sqrt(MOST.toDouble() / it.width / it.height)) }
    fun size(width: Int, height: Int, scale: Double) = layout(width, height).let { max(1, floor(it.width * scale + 1e-6).toInt()) to max(1, floor(it.height * scale + 1e-6).toInt()) }

    /** The picture, and where in it the screenshot is. */
    class Drawn(val picture: Bitmap, val place: RectF)

    /** [shot] has its marks already. [photo] is for the background. */
    fun draw(shot: Bitmap, photo: Bitmap?, scale: Double): Drawn {
        val plan = layout(shot.width, shot.height)
        val (width, height) = size(shot.width, shot.height, scale)
        val made = try { createBitmap(width, height) } catch (e: OutOfMemoryError) { throw ImageProblem(ImageProblem.Kind.TOO_BIG, e) }
        val canvas = Canvas(made)
        val s = scale.toFloat()
        paintGround(canvas, width, height, photo)
        val x = (plan.x * scale).roundToInt().toFloat(); val y = (plan.y * scale).roundToInt().toFloat()
        val w = (plan.across * scale).roundToInt(); val h = (plan.down * scale).roundToInt(); val bar = (plan.bar * scale).roundToInt()
        val card = RectF(x, y, x + w, y + h + bar)
        for (layer in shadow?.layers.orEmpty().filter { !it.isInset }) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = layer.color or ((layer.strength * 255).roundToInt() shl 24); blurred(layer.blur * s)?.let { maskFilter = it } }
            val grown = RectF(card).apply { inset(-layer.spread * s, -layer.spread * s); offset(layer.x * s, layer.y * s) }
            if (grown.width() > 0 && grown.height() > 0) round(grown, (radius + layer.spread) * s).let { canvas.drawPath(it, paint) }
        }
        val place = RectF(x, y + bar, x + w, y + bar + h)
        canvas.withClip(round(card, radius * s)) {
            if (bar > 0) paintBar(this, RectF(x, y, x + w, y + bar), s)
            val isExact = w == shot.width && h == shot.height
            // Made smaller in steps, or thin lines would go.
            val fitted = if (w < shot.width) ImageResizer.scaled(shot, max(1, w), max(1, h)) else shot
            drawBitmap(fitted, null, place, Paint(if (isExact) 0 else Paint.FILTER_BITMAP_FLAG))
            if (fitted !== shot) fitted.recycle()
        }
        if (watermark.isNotBlank()) {
            val paint = letters((plan.width / 60f).coerceIn(11f, 18f) * s, isBold = true).apply { textAlign = Paint.Align.RIGHT }
            val margin = (padding / 2f).coerceIn(8f, 24f) * s
            for ((color, off) in listOf(Color.argb(89, 0, 0, 0) to s, Color.argb(235, 255, 255, 255) to 0f)) {
                paint.color = color
                canvas.drawText(watermark.trim(), width - margin + off, height - margin - paint.fontMetrics.descent + off, paint)
            }
        }
        return Drawn(made, place)
    }

    private fun paintGround(canvas: Canvas, width: Int, height: Int, photo: Bitmap?) {
        when {
            ground == Ground.NONE -> Unit
            ground == Ground.GRADIENT -> canvas.drawPaint(Paint().apply { shader = gradient.gradient.shader(width.toFloat(), height.toFloat()); isDither = true })
            ground == Ground.IMAGE && photo != null -> {
                val zoom = max(width.toFloat() / photo.width, height.toFloat() / photo.height)
                val part = RectF(0f, 0f, photo.width * zoom, photo.height * zoom).apply { offset((width - this.width()) / 2, (height - this.height()) / 2) }
                val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
                if (blur < 1) canvas.drawBitmap(photo, null, part, smooth) else {
                    // Small and large again is as good as blurred.
                    val by = blur.toFloat()
                    val small = createBitmap(max(1, (width / by).roundToInt()), max(1, (height / by).roundToInt()))
                    val tiny = ImageResizer.scaled(photo, max(1, (part.width() / by).roundToInt()), max(1, (part.height() / by).roundToInt()))
                    Canvas(small).drawBitmap(tiny, null, RectF(part.left / by, part.top / by, part.right / by, part.bottom / by), smooth)
                    canvas.drawBitmap(small, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), smooth)
                }
            }
            else -> canvas.drawColor(color or (0xFF shl 24))
        }
    }

    private fun paintBar(canvas: Canvas, bar: RectF, s: Float) {
        val isDark = frame == Frame.DARK
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun paint(color: Long) = paint.apply { this.color = color.toInt() }
        canvas.drawRect(bar, paint(if (isDark) 0xFF2B2B31 else 0xFFECECF0))
        listOf(0xFFFF5F57, 0xFFFEBC2E, 0xFF28C840).forEachIndexed { index, color -> canvas.drawCircle(bar.left + (18 + index * 20) * s, bar.centerY(), 6 * s, paint(color)) }
        val typed = address.trim()
        if (typed.isEmpty()) return
        val width = min(bar.width() * 0.55f, 520 * s)
        val pill = RectF(bar.centerX() - width / 2, bar.centerY() - 11 * s, bar.centerX() + width / 2, bar.centerY() + 11 * s)
        canvas.drawPath(round(pill, 6 * s), paint(if (isDark) 0xFF1C1C21 else 0xFFFFFFFF))
        val letters = letters(12 * s, isBold = false).apply { textAlign = Paint.Align.CENTER; color = (if (isDark) 0xFFB8B8C4 else 0xFF5A5A66).toInt() }
        var text = typed
        while (text.length > 3 && letters.measureText(text) > width - 16 * s) text = text.dropLast(2)
        canvas.drawText(if (text == typed) text else "$text…", pill.centerX(), pill.centerY() - (letters.ascent() + letters.descent()) / 2, letters)
    }

    /** The screenshot with its marks, or itself if there are none. */
    fun marked(shot: Bitmap): Bitmap {
        if (marks.isEmpty()) return shot
        val made = try { shot.copy(Bitmap.Config.ARGB_8888, true) } catch (e: OutOfMemoryError) { throw ImageProblem(ImageProblem.Kind.TOO_BIG, e) }
        val canvas = Canvas(made)
        // What hides something is first, so the others can point at it.
        for (mark in marks) if (mark.kind == Mark.Kind.COVER || mark.kind == Mark.Kind.BLUR || mark.kind == Mark.Kind.PIXELATE) hide(made, canvas, mark)
        for (mark in marks) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark.color or (0xFF shl 24); strokeWidth = 3f * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            when (mark.kind) {
                Mark.Kind.BOX -> canvas.drawPath(round(RectF(mark.left.toFloat(), mark.top.toFloat(), mark.right.toFloat(), mark.bottom.toFloat()), 4f * density), paint.apply { style = Paint.Style.STROKE })
                Mark.Kind.ARROW -> {
                    val angle = atan2((mark.y2 - mark.y).toDouble(), (mark.x2 - mark.x).toDouble())
                    val head = min(18.0 * density, mark.length * 0.6)
                    fun from(length: Double, turn: Double) = (mark.x2 - length * cos(angle + turn)).toFloat() to (mark.y2 - length * sin(angle + turn)).toFloat()
                    from(head * 0.6, 0.0).let { (x, y) -> canvas.drawLine(mark.x.toFloat(), mark.y.toFloat(), x, y, paint) }
                    canvas.drawPath(Path().apply { moveTo(mark.x2.toFloat(), mark.y2.toFloat()); for (turn in listOf(-0.45, 0.45)) from(head, turn).let { (x, y) -> lineTo(x, y) }; close() }, paint)
                }
                Mark.Kind.TEXT -> {
                    val size = 20f * density; val room = 6f * density
                    val letters = letters(size, isBold = true).apply { color = mark.color or (0xFF shl 24) }
                    val width = letters.measureText(mark.text)
                    canvas.drawPath(round(RectF(mark.x - room, mark.y - size / 2 - room, mark.x + width + room, mark.y + size / 2 + room), 6f * density), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 255, 255, 255) })
                    canvas.drawText(mark.text, mark.x.toFloat(), mark.y - (letters.ascent() + letters.descent()) / 2, letters)
                }
                else -> Unit
            }
        }
        return made
    }

    /** A solid box leaves nothing of what was there. The others leave some of its light and dark, but no letters. */
    private fun hide(made: Bitmap, canvas: Canvas, mark: Mark) {
        val x = max(0, mark.left); val y = max(0, mark.top)
        val w = min(made.width, mark.right) - x; val h = min(made.height, mark.bottom) - y
        if (w < 1 || h < 1) return
        val place = RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        if (mark.kind == Mark.Kind.COVER) return canvas.drawRect(place, Paint().apply { color = mark.color or (0xFF shl 24) })
        val isBlurred = mark.kind == Mark.Kind.BLUR
        // As wide as a letter or wider. Larger text needs a larger area, so the steps grow with it.
        val cell = (min(48.0 * density, max(16.0 * density, min(w, h) / 2.0)) * if (isBlurred) 0.75 else 1.0).roundToInt()
        val across = max(1, (w.toDouble() / cell).roundToInt()); val down = max(1, (h.toDouble() / cell).roundToInt())
        val part = Bitmap.createBitmap(made, x, y, w, h)
        var small = averages(part, across, down)
        if (isBlurred) small = averages(small, max(1, across / 2), max(1, down / 2))
        canvas.drawBitmap(small, null, place, Paint(if (isBlurred) Paint.FILTER_BITMAP_FLAG else 0))
    }

    companion object {
        const val BAR = 36
        /** About the most that phones and websites show. */
        const val MOST = 16_000_000

        /** Where to start: a tall screenshot is from a phone, and a wide one from a computer with a sharp screen. */
        fun suiting(width: Int, height: Int): ScreenshotStyle {
            val density = if (width >= 900 && height > width * 1.5) 3 else if (width >= 1200) 2 else 1
            return ScreenshotStyle(density = density, scale = density)
        }

        /** Every pixel counts, so nothing sharp can come through. */
        internal fun averages(picture: Bitmap, across: Int, down: Int): Bitmap {
            val (w, h) = picture.width to picture.height
            val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
            val made = createBitmap(across, down)
            for (row in 0 until down) for (column in 0 until across) {
                val top = row * h / down; val left = column * w / across
                val bottom = max(top + 1, (row + 1) * h / down); val right = max(left + 1, (column + 1) * w / across)
                var a = 0L; var r = 0L; var g = 0L; var b = 0L
                for (y in top until min(h, bottom)) for (x in left until min(w, right)) pixels[y * w + x].let { a += it ushr 24; r += it shr 16 and 0xFF; g += it shr 8 and 0xFF; b += it and 0xFF }
                val count = ((min(h, bottom) - top) * (min(w, right) - left)).coerceAtLeast(1)
                made[column, row] = Color.argb((a / count).toInt(), (r / count).toInt(), (g / count).toInt(), (b / count).toInt())
            }
            return made
        }

        private fun round(box: RectF, radius: Float) = Path().apply { radius.coerceIn(0f, min(box.width(), box.height()) / 2).let { addRoundRect(box, it, it, Path.Direction.CW) } }
        private fun letters(size: Float, isBold: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = size; typeface = if (isBold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF }
        /** CSS counts a blur as two standard deviations, and Android as about 1.7 of them. */
        private fun blurred(blur: Float) = ((blur / 2 - 0.5f) / 0.57735f).takeIf { it > 0.1f }?.let { BlurMaskFilter(it, BlurMaskFilter.Blur.NORMAL) }
    }
}
