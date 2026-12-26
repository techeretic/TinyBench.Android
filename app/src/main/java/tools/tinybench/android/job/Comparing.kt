package tools.tinybench.android.job

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.createBitmap
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageComparison
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem

/** Two photos next to each other, and the numbers about them. */
@Stable
class Comparing(private val scope: CoroutineScope, first: Shot, second: Shot, private val failed: (ImageProblem) -> Unit) {
    data class Shot(val file: File, val name: String, val width: Int, val height: Int)

    enum class View(@param:StringRes val title: Int) { SLIDER(R.string.slider), SIDE(R.string.side_by_side), ONION(R.string.onion_skin), DIFFERENCE(R.string.difference) }
    enum class Style(@param:StringRes val title: Int) { HEAT(R.string.heat_map), MARKED(R.string.marked_pixels) }

    /** How photos of different sizes are laid on each other. */
    enum class Alignment(@param:StringRes val title: Int) { FIT(R.string.scale_second), TOP_LEFT(R.string.top_left) }

    /** Both in one frame of the same size. */
    class Framed(val first: Bitmap, val second: Bitmap, val isSmaller: Boolean) {
        /** Kept, as it is large and needed for every number. */
        val comparison by lazy {
            val (w, h) = first.width to first.height
            fun pixels(picture: Bitmap) = IntArray(w * h).also { picture.getPixels(it, 0, w, 0, 0, w, h) }
            ImageComparison(pixels(first), pixels(second), w, h)
        }
    }
    class Found(val difference: ImageComparison.Difference, val marked: Bitmap, val heat: Bitmap)

    var first by mutableStateOf(first); private set
    var second by mutableStateOf(second); private set
    var view by mutableStateOf(View.SLIDER)
    var style by mutableStateOf(Style.HEAT)
    /** Where the slider is, from 0 to 1. */
    var split by mutableStateOf(0.5f)
    /** How much of the second photo is seen on the first, in percent. */
    var onion by mutableStateOf(50)
    var alignment by mutableStateOf(Alignment.FIT); private set
    /** In hundredths. */
    var threshold by mutableStateOf(10); private set
    var countsEdges by mutableStateOf(false); private set
    var framed by mutableStateOf<Framed?>(null); private set
    var found by mutableStateOf<Found?>(null); private set
    var ssim by mutableStateOf<Double?>(null); private set
    val areSizesDifferent get() = first.width != second.width || first.height != second.height

    private var framing: Job? = null
    private var counting: Job? = null

    init { frame() }

    fun swap() { first = second.also { second = first }; frame() }
    fun align(to: Alignment) { alignment = to; frame() }
    fun count(threshold: Int = this.threshold, edges: Boolean = countsEdges) {
        this.threshold = threshold
        countsEdges = edges
        framed?.let { count(it, wait = 150) }
    }

    private fun frame() {
        framing?.cancel(); counting?.cancel()
        framed = null; found = null; ssim = null
        val (one, two, way) = Triple(first, second, alignment)
        framing = scope.launch {
            try {
                val made = withContext(Dispatchers.Default) { framed(one, two, way) }
                framed = made
                count(made, wait = 0)
                ssim = withContext(Dispatchers.Default) {
                    val comparison = made.comparison
                    // One part for each processor.
                    val parts = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
                    val rows = (comparison.height + parts - 1) / parts
                    comparison.ssim((0 until parts).map { part -> async { comparison.likeness(part * rows until minOf((part + 1) * rows, comparison.height)) { ensureActive() } } }.awaitAll())
                }
            } catch (e: ImageProblem) {
                failed(e)
            } catch (e: OutOfMemoryError) {
                failed(ImageProblem(ImageProblem.Kind.TOO_BIG, e))
            }
        }
    }

    private fun count(on: Framed, wait: Long) {
        counting?.cancel()
        val (least, edges) = threshold / 100.0 to countsEdges
        counting = scope.launch {
            delay(wait)
            try {
                found = withContext(Dispatchers.Default) {
                    val comparison = on.comparison
                    val marked = createBitmap(comparison.width, comparison.height)
                    val heat = createBitmap(comparison.width, comparison.height)
                    val difference = comparison.difference(least, edges, { ensureActive() }) { y, marks, warm ->
                        marked.setPixels(marks, 0, comparison.width, 0, y, comparison.width, 1)
                        heat.setPixels(warm, 0, comparison.width, 0, y, comparison.width, 1)
                    }
                    Found(difference, marked, heat)
                }
            } catch (e: OutOfMemoryError) {
                failed(ImageProblem(ImageProblem.Kind.TOO_BIG, e))
            }
        }
    }

    companion object {
        /** As many pixels as a 4K screen. More would take long, and too much memory on small phones. */
        const val MOST = 3840 * 2160

        fun framed(one: Shot, two: Shot, way: Alignment): Framed {
            val w = if (way == Alignment.FIT) one.width else max(one.width, two.width)
            val h = if (way == Alignment.FIT) one.height else max(one.height, two.height)
            val by = if (w.toLong() * h > MOST) sqrt(MOST.toDouble() / (w.toLong() * h)) else 1.0
            val wide = (w * by).toInt().coerceAtLeast(1)
            val tall = (h * by).toInt().coerceAtLeast(1)
            fun drawn(shot: Shot, width: Double, height: Double): Bitmap {
                val photo = ImageFiles.picture(shot.file, max(width, height).roundToInt().coerceAtLeast(1))
                if (photo.width == wide && photo.height == tall && width.roundToInt() == wide && height.roundToInt() == tall) return photo
                return createBitmap(wide, tall).also {
                    Canvas(it).drawBitmap(photo, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                    photo.recycle()
                }
            }
            val second = if (way == Alignment.FIT) drawn(two, wide.toDouble(), tall.toDouble()) else drawn(two, two.width * by, two.height * by)
            return Framed(if (way == Alignment.FIT) drawn(one, wide.toDouble(), tall.toDouble()) else drawn(one, one.width * by, one.height * by), second, by < 1)
        }

        /** Both photos in one picture, with their names below. */
        fun sideBySide(on: Framed, first: String, second: String): Bitmap = try {
            val (w, h) = on.first.width to on.first.height
            val gap = (w * 0.02).roundToInt()
            val line = max(24, (w * 0.035).roundToInt())
            createBitmap(w * 2 + gap, h + line * 2).also { made ->
                Canvas(made).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(on.first, null, Rect(0, 0, w, h), null)
                    drawBitmap(on.second, null, Rect(w + gap, 0, w * 2 + gap, h), null)
                    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF222222.toInt(); textSize = line * 0.8f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
                    val y = h + line - (paint.ascent() + paint.descent()) / 2
                    fun name(text: String, x: Float) { val short = TextUtils.ellipsize(text, paint, w * 0.95f, TextUtils.TruncateAt.MIDDLE); drawText(short, 0, short.length, x, y, paint) }
                    name(first, w / 2f)
                    name(second, w * 1.5f + gap)
                }
                made.setHasAlpha(false)
            }
        } catch (e: OutOfMemoryError) {
            throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
        }
    }
}
