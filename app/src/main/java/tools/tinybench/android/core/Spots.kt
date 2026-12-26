package tools.tinybench.android.core

import android.graphics.Bitmap
import java.io.Closeable
import java.io.File
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A face, a plate, or what someone boxed by hand. */
data class Spot(
    val x: Float, val y: Float, val width: Float, val height: Float, val kind: Kind, val score: Float = 1f,
    /** Of a face: the eyes, the tip of the nose and the corners of the mouth, each as x and y. */
    val points: List<Float> = emptyList(),
) {
    enum class Kind { FACE, PLATE, OWN }

    val right get() = x + width
    val bottom get() = y + height

    private fun shared(other: Spot) = max(0f, min(right, other.right) - max(x, other.x)) * max(0f, min(bottom, other.bottom) - max(y, other.y))
    /** How much two are the same, from 0 to 1. */
    fun overlap(other: Spot) = shared(other).let { it / (width * height + other.width * other.height - it).coerceAtLeast(1e-6f) }
    fun partIn(other: Spot) = shared(other) / (width * height).coerceAtLeast(1e-6f)

    fun within(wide: Float, tall: Float): Spot {
        val (left, top) = max(0f, x) to max(0f, y)
        return copy(x = left, y = top, width = min(wide, right) - left, height = min(tall, bottom) - top)
    }

    fun moved(scale: Float, across: Float, down: Float) = copy(
        x = x * scale + across, y = y * scale + down, width = width * scale, height = height * scale,
        points = points.mapIndexed { index, it -> it * scale + if (index % 2 == 0) across else down },
    )

    companion object {
        /**
         * Two that found the same thing become one around both, as when a part of the photo has only half a face.
         * For covering faces, too large is the safe side.
         */
        fun merged(all: List<Spot>): List<Spot> {
            val kept = mutableListOf<Spot>()
            for (one in all.sortedByDescending { it.score }) {
                val index = kept.indexOfFirst { it.overlap(one) >= 0.3f || one.partIn(it) > 0.6f || it.partIn(one) > 0.6f }
                if (index < 0) { kept += one; continue }
                val old = kept[index]
                val (left, top) = min(old.x, one.x) to min(old.y, one.y)
                kept[index] = old.copy(x = left, y = top, width = max(old.right, one.right) - left, height = max(old.bottom, one.bottom) - top)
            }
            return kept
        }
    }
}

/** Finds faces or plates in photos with a small model. That sees little at once, so it looks at the whole photo and then at parts of it. */
class SpotFinder(file: File, private val kind: Spot.Kind) : Closeable {
    private val network = Network(file)

    /** In a photo that is at most [LONGEST], but was [wide] pixels wide. */
    fun find(photo: Bitmap, wide: Int, goOn: (Float) -> Unit): List<Spot> {
        val isFace = kind == Spot.Kind.FACE
        val (width, height) = if (isFace) FACE_SIDE to FACE_SIDE else PLATE_WIDE to PLATE_TALL
        val looks = looks(photo.width, photo.height, width, height, if (isFace) LONGEST else 1280)
        val found = mutableListOf<Spot>()
        var sized = 0f to photo
        for ((index, look) in looks.withIndex()) {
            goOn(index.toFloat() / looks.size)
            if (sized.first != look.scale) {
                sized = look.scale to ImageResizer.scaled(photo, (photo.width * look.scale).roundToInt().coerceAtLeast(1), (photo.height * look.scale).roundToInt().coerceAtLeast(1))
            }
            val made = network.run(pixels(sized.second, (look.x * look.scale).roundToInt(), (look.y * look.scale).roundToInt(), width, height), width, height)
            for (spot in if (isFace) faces(made) else plates(made)) found += spot.moved(1 / look.scale, look.x, look.y)
        }
        val scale = wide.toFloat() / photo.width
        return Spot.merged(found).map { it.within(photo.width.toFloat(), photo.height.toFloat()) }.filter { it.width > 2 && it.height > 2 }.map { it.moved(scale, 0f, 0f) }
    }

    override fun close() = network.close()

    /** Blue, green and red, from 0 to 255. Past the edges it is black. */
    private fun pixels(from: Bitmap, left: Int, top: Int, width: Int, height: Int): FloatArray {
        val made = FloatArray(3 * width * height)
        val (wide, tall) = min(width, from.width - left) to min(height, from.height - top)
        if (wide <= 0 || tall <= 0) return made
        val colors = IntArray(wide * tall).also { from.getPixels(it, 0, wide, left, top, wide, tall) }
        for (y in 0 until tall) for (x in 0 until wide) {
            val color = colors[y * wide + x]; val at = y * width + x
            made[at] = (color and 0xFF).toFloat()
            made[width * height + at] = (color shr 8 and 0xFF).toFloat()
            made[2 * width * height + at] = (color shr 16 and 0xFF).toFloat()
        }
        return made
    }

    /** One time that the model runs: from where in the photo, and how much smaller than the photo. */
    data class Look(val x: Float, val y: Float, val scale: Float)

    companion object {
        /** Larger photos are made this size first. */
        const val LONGEST = 2400
        const val FACE_SIDE = 640
        const val PLATE_WIDE = 320
        const val PLATE_TALL = 240

        /** All of the photo, and then parts of it that overlap, for what is small in it. */
        fun looks(wide: Int, tall: Int, width: Int, height: Int, longest: Int): List<Look> {
            val whole = Look(0f, 0f, min(width.toFloat() / wide, height.toFloat() / tall))
            val scale = min(1f, longest.toFloat() / max(wide, tall))
            if (scale <= whole.scale * 1.25f) return listOf(whole)
            fun starts(all: Int, part: Float) = buildList {
                var at = 0f
                while (true) {
                    add(min(at, max(0f, all - part)))
                    if (at + part >= all) break
                    at += part * 0.75f
                }
            }
            return listOf(whole) + starts(tall, height / scale).flatMap { y -> starts(wide, width / scale).map { x -> Look(x, y, scale) } }
        }

        /** The model says for each cell of three grids whether a face is around it, and where that begins and ends. */
        fun faces(made: Map<String, FloatArray>, side: Int = FACE_SIDE, least: Float = 0.7f) = buildList {
            for (cell in listOf(8, 16, 32)) {
                val isFace = made.getValue("cls_$cell"); val isThing = made.getValue("obj_$cell"); val box = made.getValue("bbox_$cell"); val points = made.getValue("kps_$cell")
                val columns = side / cell
                for (i in isFace.indices) {
                    val score = sqrt(isFace[i].coerceIn(0f, 1f) * isThing[i].coerceIn(0f, 1f))
                    if (score < least) continue
                    val (column, row) = i % columns to i / columns
                    val (width, height) = exp(box[i * 4 + 2]) * cell to exp(box[i * 4 + 3]) * cell
                    add(
                        Spot(
                            (column + box[i * 4]) * cell - width / 2, (row + box[i * 4 + 1]) * cell - height / 2, width, height, Spot.Kind.FACE, score,
                            List(10) { ((if (it % 2 == 0) column else row) + points[i * 10 + it]) * cell },
                        ),
                    )
                }
            }
        }

        /** The boxes that the plate model starts from: middle, width and height, from 0 to 1. */
        val starts: FloatArray by lazy {
            val sizes = listOf(listOf(10, 16, 24), listOf(32, 48), listOf(64, 96), listOf(128, 192, 256))
            var (tall, wide) = PLATE_TALL / 8 to PLATE_WIDE / 8
            buildList {
                for ((index, all) in sizes.withIndex()) {
                    val cell = 8 shl index
                    for (row in 0 until tall) for (column in 0 until wide) for (size in all) {
                        add((column + 0.5f) * cell / PLATE_WIDE); add((row + 0.5f) * cell / PLATE_TALL); add(size.toFloat() / PLATE_WIDE); add(size.toFloat() / PLATE_TALL)
                    }
                    tall = floor(tall / 2f).toInt(); wide = floor(wide / 2f).toInt()
                }
            }.toFloatArray()
        }

        /** The model gives the four corners of a plate, which can be at an angle. */
        fun plates(made: Map<String, FloatArray>, least: Float = 0.55f) = buildList {
            val place = made.getValue("loc"); val isPlate = made.getValue("conf"); val fit = made.getValue("iou")
            for (n in 0 until starts.size / 4) {
                val score = sqrt(max(0f, isPlate[n * 2 + 1]) * fit[n].coerceIn(0f, 1f))
                if (score < least) continue
                val corners = listOf(4, 6, 10, 12)
                val x = corners.map { (starts[n * 4] + place[n * 14 + it] * 0.1f * starts[n * 4 + 2]) * PLATE_WIDE }
                val y = corners.map { (starts[n * 4 + 1] + place[n * 14 + it + 1] * 0.1f * starts[n * 4 + 3]) * PLATE_TALL }
                val (width, height) = x.max() - x.min() to y.max() - y.min()
                // Where there is nothing at all, it can see plates much larger than what it looks at.
                if (width > 2 && height > 2 && width < PLATE_WIDE * 1.25f && height < PLATE_TALL * 1.25f) add(Spot(x.min(), y.min(), width, height, Spot.Kind.PLATE, score))
            }
        }
    }
}
