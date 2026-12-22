package tools.tinybench.android.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Cuts out what stands out in a photo, on the device, with the small U2-Net model. That sees 320 by 320 pixels, so the edges it
 * finds are put right with the photo itself. Close it when there are no more photos.
 */
class BackgroundRemover(context: Context) : AutoCloseable {
    private val system = OrtEnvironment.getEnvironment()
    private val model = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(min(4, Runtime.getRuntime().availableProcessors()))
        system.createSession(context.assets.open("u2net/u2netp.onnx").use { it.readBytes() }, options)
    }

    /** A new picture. Without a [backdrop] it is see-through. */
    fun remove(photo: Bitmap, backdrop: Int?): Bitmap {
        val found = refine(photo, find(photo))
        val made = try { createBitmap(photo.width, photo.height) } catch (e: OutOfMemoryError) { throw ImageProblem(ImageProblem.Kind.TOO_BIG, e) }
        val row = IntArray(photo.width)
        for (y in 0 until photo.height) {
            photo.getPixels(row, 0, row.size, 0, y, row.size, 1)
            for (x in row.indices) {
                // Steeper than what was found, so that no faint shadow of the background stays.
                val part = (found.at((x + 0.5f) / photo.width, (y + 0.5f) / photo.height) * 2.5f - 0.75f).coerceIn(0f, 1f)
                val color = row[x]
                row[x] = if (backdrop == null) {
                    ((color ushr 24) * part).roundToInt() shl 24 or (color and 0xFFFFFF)
                } else {
                    // What was see-through already is background too.
                    val top = part * (color ushr 24) / 255f
                    fun mix(one: Int, other: Int) = (one * top + other * (1 - top)).roundToInt()
                    Color.rgb(mix(Color.red(color), Color.red(backdrop)), mix(Color.green(color), Color.green(backdrop)), mix(Color.blue(color), Color.blue(backdrop)))
                }
            }
            made.setPixels(row, 0, row.size, 0, y, row.size, 1)
        }
        return made
    }

    override fun close() = model.close()

    /** How much each spot belongs to the subject, from 0 to 1. */
    private class Mask(val width: Int, val height: Int, val values: FloatArray) {
        /** Between the spots around it. [x] and [y] go from 0 to 1. */
        fun at(x: Float, y: Float): Float {
            val left = (x * width - 0.5f).coerceIn(0f, width - 1f)
            val top = (y * height - 0.5f).coerceIn(0f, height - 1f)
            val (column, row) = left.toInt() to top.toInt()
            val (right, below) = min(column + 1, width - 1) to min(row + 1, height - 1)
            val (across, down) = left - column to top - row
            val above = values[row * width + column] * (1 - across) + values[row * width + right] * across
            val under = values[below * width + column] * (1 - across) + values[below * width + right] * across
            return above * (1 - down) + under * down
        }
    }

    private fun find(photo: Bitmap): Mask {
        val small = photo.scale(SIDE, SIDE)
        val pixels = IntArray(SIDE * SIDE).also { small.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
        if (small !== photo) small.recycle()
        // As it was trained: by the brightest value, and then by what is usual for each color.
        val most = pixels.maxOf { max(Color.red(it), max(Color.green(it), Color.blue(it))) }.coerceAtLeast(1).toFloat()
        val input = FloatBuffer.allocate(3 * SIDE * SIDE)
        for (pixel in pixels) input.put((Color.red(pixel) / most - 0.485f) / 0.229f)
        for (pixel in pixels) input.put((Color.green(pixel) / most - 0.456f) / 0.224f)
        for (pixel in pixels) input.put((Color.blue(pixel) / most - 0.406f) / 0.225f)
        input.rewind()
        val values = FloatArray(SIDE * SIDE)
        OnnxTensor.createTensor(system, input, longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { tensor ->
            model.run(mapOf(model.inputNames.first() to tensor)).use { (it[0] as OnnxTensor).floatBuffer.get(values) }
        }
        if (values.count { it > 0.5f } < values.size * LEAST) throw ImageProblem(ImageProblem.Kind.NO_SUBJECT)
        return Mask(SIDE, SIDE, values)
    }

    /** Moves soft edges to where the photo has its edges: a guided filter, with how bright the photo is as the guide. */
    private fun refine(photo: Bitmap, rough: Mask): Mask {
        val scale = min(1f, EDGE_SIDE.toFloat() / max(photo.width, photo.height))
        val (width, height) = max(1, (photo.width * scale).roundToInt()) to max(1, (photo.height * scale).roundToInt())
        val small = photo.scale(width, height)
        val pixels = IntArray(width * height).also { small.getPixels(it, 0, width, 0, 0, width, height) }
        if (small !== photo) small.recycle()
        val guide = FloatArray(pixels.size) { (Color.red(pixels[it]) * 0.3f + Color.green(pixels[it]) * 0.59f + Color.blue(pixels[it]) * 0.11f) / 255 }
        val mask = FloatArray(pixels.size) { rough.at((it % width + 0.5f) / width, (it / width + 0.5f) / height) }
        val reach = max(2, max(width, height) / 100)
        fun mean(values: FloatArray) = blur(values, width, height, reach)
        val guides = mean(guide)
        val masks = mean(mask)
        val both = mean(FloatArray(guide.size) { guide[it] * mask[it] })
        val squares = mean(FloatArray(guide.size) { guide[it] * guide[it] })
        val slope = FloatArray(guide.size) { (both[it] - guides[it] * masks[it]) / (squares[it] - guides[it] * guides[it] + 1e-4f) }
        val base = mean(FloatArray(guide.size) { masks[it] - slope[it] * guides[it] })
        val slopes = mean(slope)
        return Mask(width, height, FloatArray(guide.size) { (slopes[it] * guide[it] + base[it]).coerceIn(0f, 1f) })
    }

    /** The mean of the square around each spot, in the same time for any size. */
    private fun blur(values: FloatArray, width: Int, height: Int, reach: Int): FloatArray {
        fun lines(from: FloatArray, to: FloatArray, count: Int, length: Int, next: Int, step: Int) {
            for (line in 0 until count) {
                val start = line * next
                var sum = 0.0
                for (i in 0..min(reach, length - 1)) sum += from[start + i * step]
                for (i in 0 until length) {
                    to[start + i * step] = (sum / (min(i + reach, length - 1) - max(i - reach, 0) + 1)).toFloat()
                    if (i + reach + 1 < length) sum += from[start + (i + reach + 1) * step]
                    if (i - reach >= 0) sum -= from[start + (i - reach) * step]
                }
            }
        }
        val across = FloatArray(values.size).also { lines(values, it, height, width, width, 1) }
        return FloatArray(values.size).also { lines(across, it, width, height, 1, width) }
    }

    companion object {
        private const val SIDE = 320
        private const val EDGE_SIDE = 1280
        /** Less than this part of the photo is noise and not a subject. */
        private const val LEAST = 0.005f
        /** Larger photos are made this size first, like on iOS. */
        const val LONGEST = 4096
    }
}
