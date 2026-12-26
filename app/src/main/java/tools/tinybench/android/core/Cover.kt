package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.annotation.StringRes
import androidx.core.graphics.scale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import tools.tinybench.android.R

/** What comes over a face. A blur keeps so few pixels that nothing can bring the face back. */
data class Cover(val way: Way = Way.BLUR, /** In percent. */ val strength: Int = 70, val color: Int = Color.BLACK) {
    enum class Way(@param:StringRes val title: Int) { BLUR(R.string.cover_blur), PIXELATE(R.string.cover_pixelate), FILL(R.string.cover_fill) }

    /** How many pixels are left across something that was [longest] pixels. */
    fun cells(longest: Int) = min((12 - strength / 100f * 9).roundToInt(), longest / 3).coerceAtLeast(1)

    /** Covers [spots] of a photo that is shown at [scale]. */
    fun draw(on: Bitmap, spots: List<Spot>, scale: Float = 1f) {
        val canvas = Canvas(on)
        for (spot in spots) {
            val area = around(spot, on.width / scale, on.height / scale)
            val left = (area.x * scale).toInt().coerceIn(0, on.width - 1); val top = (area.y * scale).toInt().coerceIn(0, on.height - 1)
            val width = min(ceil(area.width * scale).toInt(), on.width - left); val height = min(ceil(area.height * scale).toInt(), on.height - top)
            if (width < 1 || height < 1) continue
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            if (way == Way.FILL) paint.color = color or (0xFF shl 24)
            else paint.shader = BitmapShader(patch(on, left, top, width, height), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setTranslate(left.toFloat(), top.toFloat()) }) }
            val (l, t) = left.toFloat() to top.toFloat()
            if (spot.kind == Spot.Kind.FACE) canvas.drawOval(l, t, l + width, t + height, paint) else canvas.drawRect(l, t, l + width, t + height, paint)
        }
    }

    private fun patch(from: Bitmap, left: Int, top: Int, width: Int, height: Int): Bitmap = try {
        val part = Bitmap.createBitmap(from, left, top, width, height)
        val cells = cells(max(width, height)).toFloat() / max(width, height)
        val (wide, tall) = (width * cells).roundToInt().coerceAtLeast(1) to (height * cells).roundToInt().coerceAtLeast(1)
        val tiny = ImageResizer.scaled(part, wide, tall)
        if (way == Way.PIXELATE) tiny.scale(width, height, filter = false)
        // Twice, or the few pixels would show as blocks.
        else tiny.scale(width, height).let { ImageResizer.scaled(it, min(width, wide * 2), min(height, tall * 2)) }.scale(width, height)
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    companion object {
        /** A face with its hair, ears and chin. A plate with its edge. What someone drew is covered as drawn. */
        fun around(spot: Spot, wide: Float, tall: Float): Spot {
            val more = when (spot.kind) { Spot.Kind.FACE -> 0.18f; Spot.Kind.PLATE -> 0.08f; Spot.Kind.OWN -> 0f }
            return spot.copy(x = spot.x - spot.width * more, y = spot.y - spot.height * more, width = spot.width * (1 + 2 * more), height = spot.height * (1 + 2 * more)).within(wide, tall)
        }
    }
}
