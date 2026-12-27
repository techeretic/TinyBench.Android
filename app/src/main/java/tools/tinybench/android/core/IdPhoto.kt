package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.annotation.StringRes
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import tools.tinybench.android.R

/** Where the head goes in a passport, visa or ID photo. All sizes are in millimetres, and a head is measured from chin to crown. */
object IdPhoto {
    const val DPI = 300
    private const val INCH = 25.4

    fun pixels(mm: Double) = (mm / INCH * DPI).roundToInt()

    /** The same as on the website, which took them from what each country published (checked there in December 2026). */
    enum class Document(
        val slug: String, @param:StringRes val title: Int, @param:StringRes val note: Int, val width: Double, val height: Double, val head: ClosedFloatingPointRange<Double>,
        /** The eyes, from the bottom. */
        val eyes: ClosedFloatingPointRange<Double>? = null,
        /** Room above the head. */
        val top: ClosedFloatingPointRange<Double>? = null,
        val background: Int = Color.WHITE,
    ) {
        US("us-passport", R.string.id_us, R.string.id_us_note, 2 * INCH, 2 * INCH, INCH..1.375 * INCH, eyes = 1.125 * INCH..1.375 * INCH),
        UK("uk-passport", R.string.id_uk, R.string.id_uk_note, 35.0, 45.0, 29.0..34.0, top = 3.0..6.0, background = 0xFFE9E9E7.toInt()),
        EU("eu-passport", R.string.id_eu, R.string.id_eu_note, 35.0, 45.0, 32.0..36.0, top = 3.0..5.0, background = 0xFFF2F2F2.toInt()),
        INDIA("in-passport", R.string.id_in, R.string.id_in_note, 35.0, 45.0, 32.0..36.0, top = 3.0..5.0),
        INDIA_VISA("in-visa", R.string.id_in_visa, R.string.id_in_visa_note, 2 * INCH, 2 * INCH, INCH..1.375 * INCH, eyes = 1.125 * INCH..1.375 * INCH),
        CANADA("ca-passport", R.string.id_ca, R.string.id_ca_note, 50.0, 70.0, 31.0..36.0, top = 9.0..15.0),
        CHINA("cn-visa", R.string.id_cn, R.string.id_cn_note, 33.0, 48.0, 28.0..33.0, top = 3.0..5.0);

        val wide get() = pixels(width)
        val tall get() = pixels(height)
    }

    /** Null [color] is the one that the document asks for. */
    enum class Background(@param:StringRes val title: Int, val color: Int?) {
        AS_ASKED(R.string.id_as_asked, null), WHITE(R.string.white, Color.WHITE), OFF_WHITE(R.string.id_off_white, 0xFFF5F4EF.toInt()), GREY(R.string.id_grey, 0xFFE9E9E7.toInt())
    }

    enum class Sheet(val slug: String, @param:StringRes val title: Int, val width: Double, val height: Double) {
        NONE("", R.string.none, 0.0, 0.0), INCHES("4x6", R.string.sheet_inches, 6 * INCH, 4 * INCH), METRIC("10x15", R.string.sheet_metric, 150.0, 100.0)
    }

    /** In pixels of the photo. [angle] is how far the eyes are from level, in radians. */
    data class Face(val eyeX: Double, val eyeY: Double, val angle: Double, val chin: Double, val crown: Double)

    data class Eyes(val x: Double, val y: Double, val angle: Double, val apart: Double)

    fun eyes(of: Spot): Eyes {
        val p = of.points
        if (p.size < 4) return Eyes(of.x + of.width / 2.0, of.y + of.height * 0.4, 0.0, of.width * 0.4)
        val (left, right) = listOf(p[0].toDouble() to p[1].toDouble(), p[2].toDouble() to p[3].toDouble()).sortedBy { it.first }
        val (x, y) = right.first - left.first to right.second - left.second
        return Eyes((left.first + right.first) / 2, (left.second + right.second) / 2, atan2(y, x), hypot(x, y))
    }

    /**
     * The row where the head begins, in a cut-out that is [width] wide: the first with some solid pixels between two columns.
     * One hair that stands up doesn't count. Null if there is none above [last].
     */
    fun crown(alpha: (Int, Int) -> Int, from: Int, to: Int, last: Int): Int? {
        val needed = max(2, ((to - from + 1) * 0.08).roundToInt())
        return (0..last).firstOrNull { row -> (from..to).count { alpha(it, row) > 127 } >= needed }
    }

    /** [headMm], [eyesMm] and [topMm] are what is measured in the result. */
    data class Placement(val scale: Double, val rotate: Double, val eyeX: Double, val eyeY: Double, val headMm: Double, val eyesMm: Double, val topMm: Double)

    private val ClosedFloatingPointRange<Double>.middle get() = (start + endInclusive) / 2

    /** The head in the middle of what is allowed, or [size] percent of that, and moved [down] by some millimetres. */
    fun place(face: Face, document: Document, size: Int = 100, down: Double = 0.0): Placement {
        val head = document.head.middle * size / 100
        val scale = head / INCH * DPI / (face.chin - face.crown).coerceAtLeast(1.0)
        val above = (face.eyeY - face.crown) * scale
        val tall = document.tall
        val eyeY = (document.eyes?.let { tall - it.middle / INCH * DPI } ?: (document.top!!.middle / INCH * DPI + above)) + down / INCH * DPI
        return Placement(scale, -face.angle, document.wide / 2.0, eyeY, head, (tall - eyeY) / DPI * INCH, (eyeY - above) / DPI * INCH)
    }

    /** Null [isRight] is for the person to look at. */
    class Check(val isRight: Boolean?, @param:StringRes val text: Int, vararg val values: Any)

    /** What else is known about the photo. [yaw] and [shade] go from 0, and are how far the face is turned and how much darker one side is. */
    data class Facts(val yaw: Double, val shade: Double, val isCrownCut: Boolean)

    fun checks(placed: Placement, document: Document, face: Face, facts: Facts): List<Check> {
        fun fits(value: Double, range: ClosedFloatingPointRange<Double>) = value >= range.start - 0.25 && value <= range.endInclusive + 0.25
        fun measured(value: Double, range: ClosedFloatingPointRange<Double>, text: Int) = Check(fits(value, range), text, value, range.start, range.endInclusive)
        val tilt = abs(face.angle * 180 / PI)
        return listOfNotNull(
            measured(placed.headMm, document.head, R.string.check_head),
            document.eyes?.let { measured(placed.eyesMm, it, R.string.check_eyes) },
            document.top?.let { measured(placed.topMm, it, R.string.check_top) },
            if (tilt < 0.5) Check(true, R.string.check_level) else if (tilt <= 8) Check(true, R.string.check_straightened, tilt) else Check(false, R.string.check_tilted, tilt),
            if (facts.yaw < 0.12) Check(true, R.string.check_facing) else Check(false, R.string.check_turned),
            if (facts.shade < 0.25) Check(true, R.string.check_light) else Check(false, R.string.check_shadow),
            if (placed.scale <= 1.6) Check(true, R.string.check_detail) else Check(false, R.string.check_small),
            if (facts.isCrownCut) Check(false, R.string.check_crown) else null,
            Check(null, R.string.check_open_eyes), Check(null, R.string.check_neutral), Check(null, R.string.check_no_hat),
        )
    }

    /** What was found in a photo. [cut] is the head and shoulders without what was behind them, and shows this part of the photo. */
    class Found(val face: Face, val facts: Facts, val cut: Bitmap, val x: Int, val y: Int, val width: Int, val height: Int, val faces: Int)

    fun find(photo: Bitmap, finder: SpotFinder, remover: BackgroundRemover, goOn: () -> Unit): Found {
        val small = max(photo.width, photo.height).let { if (it <= SpotFinder.LONGEST) photo else ImageResizer.scaled(photo, max(1, photo.width * SpotFinder.LONGEST / it), max(1, photo.height * SpotFinder.LONGEST / it)) }
        val faces = finder.find(small, photo.width) { goOn() }
        val box = faces.maxByOrNull { it.width * it.height } ?: throw ImageProblem(ImageProblem.Kind.NO_FACE)
        val eyes = eyes(box)
        // The head and shoulders, or the model that cuts them out could choose something else.
        val x = max(0.0, eyes.x - box.height * 2.2).toInt(); val y = max(0.0, box.y - box.height * 1.1).toInt()
        val width = min(photo.width - x, ceil(box.height * 4.4).toInt()); val height = min(photo.height - y, ceil(box.height * 4.0).toInt())
        val part = Bitmap.createBitmap(photo, x, y, width, height)
        val scale = min(1.0, 1600.0 / max(width, height))
        val sized = ImageResizer.scaled(part, max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
        goOn()
        val cut = remover.remove(sized, null)
        fun column(at: Float) = ((at - x) * scale).roundToInt().coerceIn(0, cut.width - 1)
        val crown = crown({ column, row -> Color.alpha(cut[column, row]) }, column(box.x + box.width * 0.15f), column(box.x + box.width * 0.85f), ((eyes.y - y) * scale).toInt().coerceIn(0, cut.height - 1))
        val nose = box.points.getOrNull(4)?.toDouble() ?: eyes.x
        val (one, other) = listOf(0.15f, 0.55f).map { brightness(photo, box.x + box.width * it, box.y + box.height * 0.3f, box.width * 0.3f, box.height * 0.5f) }
        return Found(
            Face(eyes.x, eyes.y, eyes.angle, box.bottom.toDouble(), crown?.let { y + it / scale } ?: (box.y - box.height * 0.3)),
            Facts(abs(nose - eyes.x) / max(1.0, eyes.apart), abs(one - other) / maxOf(1.0, one, other), crown != null && crown <= 1 && y == 0),
            cut, x, y, width, height, faces.size,
        )
    }

    private fun brightness(photo: Bitmap, x: Float, y: Float, width: Float, height: Float): Double {
        val left = x.toInt().coerceIn(0, photo.width - 1); val top = y.toInt().coerceIn(0, photo.height - 1)
        val (wide, tall) = width.toInt().coerceIn(1, photo.width - left) to height.toInt().coerceIn(1, photo.height - top)
        var sum = 0.0
        for (row in 0 until 32) for (column in 0 until 32) {
            val color = photo[left + column * wide / 32, top + row * tall / 32]
            sum += 0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color)
        }
        return sum / (32 * 32)
    }

    fun draw(found: Found, placed: Placement, document: Document, background: Int): Bitmap {
        val made = createBitmap(document.wide, document.tall)
        val scale = found.width.toFloat() / found.cut.width
        val matrix = Matrix().apply {
            setScale(scale, found.height.toFloat() / found.cut.height)
            postTranslate(found.x - found.face.eyeX.toFloat(), found.y - found.face.eyeY.toFloat())
            postScale(placed.scale.toFloat(), placed.scale.toFloat())
            postRotate((placed.rotate * 180 / PI).toFloat())
            postTranslate(placed.eyeX.toFloat(), placed.eyeY.toFloat())
        }
        Canvas(made).apply { drawColor(background); drawBitmap(found.cut, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        made.setHasAlpha(false)
        return made
    }

    /** Where copies go on a sheet, in pixels, and how much room is between them. */
    data class Layout(val places: List<Pair<Int, Int>>, val gap: Int)

    /** Less room between them only if more fit then. */
    fun layout(width: Int, height: Int, wide: Int, tall: Int, gaps: List<Int>): Layout = gaps.map { gap ->
        val columns = max(0, (width - gap) / (wide + gap)); val rows = max(0, (height - gap) / (tall + gap))
        val left = (width - (columns * wide + (columns - 1) * gap)) / 2.0; val top = (height - (rows * tall + (rows - 1) * gap)) / 2.0
        Layout((0 until rows).flatMap { row -> (0 until columns).map { (left + it * (wide + gap)).roundToInt() to (top + row * (tall + gap)).roundToInt() } }, gap)
    }.let { all -> all.first { one -> one.places.size == all.maxOf { it.places.size } } }

    fun sheet(photo: Bitmap, sheet: Sheet): Pair<Bitmap, Int> {
        val made = createBitmap(pixels(sheet.width), pixels(sheet.height))
        val (wide, tall) = photo.width.toFloat() to photo.height.toFloat()
        val layout = layout(made.width, made.height, photo.width, photo.height, listOf(4.0, 2.0, 0.0).map(::pixels))
        val canvas = Canvas(made).apply { drawColor(Color.WHITE) }
        for ((x, y) in layout.places) canvas.drawBitmap(photo, x.toFloat(), y.toFloat(), null)
        val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = Color.rgb(0x55, 0x55, 0x55) }
        for ((x, y) in layout.places.map { it.first.toFloat() to it.second.toFloat() }) {
            if (layout.gap == 0) { canvas.drawRect(x, y, x + wide, y + tall, line.apply { strokeWidth = 1f; color = Color.rgb(0x9A, 0x9A, 0x9A) }); continue }
            // Short lines in the room between them, to cut along.
            val off = layout.gap * 0.15f; val mark = max(4f, layout.gap / 2f - off)
            for (edge in listOf(x, x + wide)) { canvas.drawLine(edge, y - off, edge, y - off - mark, line); canvas.drawLine(edge, y + tall + off, edge, y + tall + off + mark, line) }
            for (edge in listOf(y, y + tall)) { canvas.drawLine(x - off, edge, x - off - mark, edge, line); canvas.drawLine(x + wide + off, edge, x + wide + off + mark, edge, line) }
        }
        made.setHasAlpha(false)
        return made to layout.places.size
    }

    /** Writes in a JPEG how large it is on paper, which Android leaves out. */
    fun withDensity(jpeg: ByteArray, dpi: Int = DPI): ByteArray {
        val density = byteArrayOf(1, (dpi shr 8).toByte(), dpi.toByte(), (dpi shr 8).toByte(), dpi.toByte())
        val hasHeader = jpeg.size > 20 && jpeg[2] == 0xFF.toByte() && jpeg[3] == 0xE0.toByte() && String(jpeg, 6, 4, Charsets.US_ASCII) == "JFIF"
        if (hasHeader) return jpeg.copyOf().also { density.copyInto(it, 13) }
        val header = byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0, 1, 1) + density + byteArrayOf(0, 0)
        return jpeg.copyOfRange(0, 2) + header + jpeg.copyOfRange(2, jpeg.size)
    }
}
