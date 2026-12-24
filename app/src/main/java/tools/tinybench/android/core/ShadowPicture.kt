package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import kotlin.math.max
import kotlin.math.roundToInt

/** A box with shadows, drawn as a browser would. */
object ShadowPicture {
    const val WIDTH = 320
    const val HEIGHT = 280

    /** CSS counts a blur as two standard deviations, and Android as about 1.7 of them. */
    private fun blurred(blur: Float) = ((blur / 2 - 0.5f) / 0.57735f).takeIf { it > 0.1f }?.let { BlurMaskFilter(it, BlurMaskFilter.Blur.NORMAL) }

    fun draw(layers: List<BoxShadow>, ground: Int, box: Int, radius: Int, scale: Float): Bitmap {
        val made = createBitmap((WIDTH * scale).roundToInt(), (HEIGHT * scale).roundToInt())
        val canvas = Canvas(made).apply { drawColor(ground); scale(scale, scale) }
        val place = RectF((WIDTH - 180) / 2f, (HEIGHT - 120) / 2f, (WIDTH + 180) / 2f, (HEIGHT + 120) / 2f)
        val round = minOf(radius.toFloat(), 60f)
        fun paint(layer: BoxShadow) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = layer.color or ((layer.strength * 255).roundToInt() shl 24); maskFilter = blurred(layer.blur.toFloat()) }
        // The first layer is on top.
        for (layer in layers.reversed().filter { !it.isInset }) {
            val spread = layer.spread.toFloat()
            val shape = RectF(place).apply { inset(-spread, -spread); offset(layer.x.toFloat(), layer.y.toFloat()) }
            if (shape.width() > 0 && shape.height() > 0) { val corner = if (round == 0f) 0f else max(0f, round + spread); canvas.drawRoundRect(shape, corner, corner, paint(layer)) }
        }
        canvas.drawRoundRect(place, round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = box })
        val inside = Path().apply { addRoundRect(place, round, round, Path.Direction.CW) }
        for (layer in layers.reversed().filter { it.isInset }) canvas.withClip(inside) {
            // Everything around a hole that is smaller than the box.
            val spread = layer.spread.toFloat()
            val hole = RectF(place).apply { inset(spread, spread); offset(layer.x.toFloat(), layer.y.toFloat()) }
            val around = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(place.left - 500, place.top - 500, place.right + 500, place.bottom + 500, Path.Direction.CW)
                if (hole.width() > 0 && hole.height() > 0) max(0f, round - spread).let { addRoundRect(hole, it, it, Path.Direction.CW) }
            }
            drawPath(around, paint(layer))
        }
        return made
    }
}
