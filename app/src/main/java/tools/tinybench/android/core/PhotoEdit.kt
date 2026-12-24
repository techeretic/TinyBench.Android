package tools.tinybench.android.core

import android.graphics.Bitmap
import androidx.annotation.StringRes
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import tools.tinybench.android.R

/** What can be changed about a photo. Each goes from [least] to 100, and 0 changes nothing. [code] is its name in the shader. */
enum class Adjustment(@param:StringRes val title: Int, val group: Group, val code: String, val least: Int = -100) {
    EXPOSURE(R.string.exposure, Group.LIGHT, "ex"), BRIGHTNESS(R.string.brightness, Group.LIGHT, "br"), CONTRAST(R.string.contrast, Group.LIGHT, "ct"),
    HIGHLIGHTS(R.string.highlights, Group.LIGHT, "hi"), SHADOWS(R.string.shadows, Group.LIGHT, "sh"), WHITES(R.string.whites, Group.LIGHT, "wh"), BLACKS(R.string.blacks, Group.LIGHT, "bk"),
    TEMPERATURE(R.string.temperature, Group.COLOR, "tp"), TINT(R.string.tint, Group.COLOR, "tn"), SATURATION(R.string.saturation, Group.COLOR, "sa"), VIBRANCE(R.string.vibrance, Group.COLOR, "vi"),
    SHARPNESS(R.string.sharpness, Group.EFFECTS, "sp", 0), CLARITY(R.string.clarity, Group.EFFECTS, "cl"), VIGNETTE(R.string.vignette, Group.EFFECTS, "vg"), GRAIN(R.string.grain, Group.EFFECTS, "gr", 0);

    enum class Group(@param:StringRes val title: Int) { LIGHT(R.string.group_light), COLOR(R.string.color), EFFECTS(R.string.group_effects) }
}

/** Only what isn't 0 is in here. */
data class PhotoEdit(val values: Map<Adjustment, Int> = emptyMap()) {
    operator fun get(what: Adjustment) = values[what] ?: 0
    fun with(what: Adjustment, value: Int) = PhotoEdit(if (value == 0) values - what else values + (what to value.coerceIn(what.least, 100)))
    val isNeutral get() = values.isEmpty()

    /** To keep it, such as "CONTRAST=8 SHADOWS=12". */
    fun written() = values.entries.sortedBy { it.key }.joinToString(" ") { "${it.key.name}=${it.value}" }

    companion object {
        /** What it doesn't know is left out. */
        fun read(text: String) = text.split(' ').fold(PhotoEdit()) { edit, part ->
            val what = Adjustment.entries.find { it.name == part.substringBefore('=') }
            val value = part.substringAfter('=', "").toIntOrNull()
            if (what == null || value == null) edit else edit.with(what, value)
        }
    }
}

/** The website's looks. Each is only a set of values, so it can be changed afterwards. */
enum class PhotoLook(@param:StringRes val title: Int, private val written: String) {
    NATURAL(R.string.look_natural, "CONTRAST=8 SHADOWS=12 HIGHLIGHTS=-10 VIBRANCE=15 SHARPNESS=15"),
    VIVID(R.string.look_vivid, "CONTRAST=20 SATURATION=18 VIBRANCE=30 CLARITY=15 SHARPNESS=20"),
    WARM(R.string.look_warm, "TEMPERATURE=30 TINT=5 VIBRANCE=10 SHADOWS=8"),
    COOL(R.string.look_cool, "TEMPERATURE=-28 TINT=-4 CONTRAST=6 HIGHLIGHTS=-8"),
    MATTE(R.string.look_matte, "CONTRAST=-18 BLACKS=30 HIGHLIGHTS=-15 SATURATION=-10"),
    FADED(R.string.look_faded, "CONTRAST=-25 BLACKS=40 WHITES=-15 SATURATION=-25 TEMPERATURE=8"),
    FILM(R.string.look_film, "CONTRAST=12 BLACKS=18 TEMPERATURE=12 SATURATION=-8 GRAIN=30 VIGNETTE=-20"),
    GOLDEN(R.string.look_golden, "TEMPERATURE=45 TINT=10 EXPOSURE=6 SHADOWS=15 VIBRANCE=20 VIGNETTE=-15"),
    DRAMATIC(R.string.look_dramatic, "CONTRAST=35 CLARITY=40 HIGHLIGHTS=-35 SHADOWS=25 SATURATION=-10 VIGNETTE=-35"),
    SOFT(R.string.look_soft, "CONTRAST=-15 CLARITY=-30 HIGHLIGHTS=-10 BRIGHTNESS=8"),
    BLACK_AND_WHITE(R.string.look_black_and_white, "SATURATION=-100 CONTRAST=15 CLARITY=10"),
    NOIR(R.string.look_noir, "SATURATION=-100 CONTRAST=45 BLACKS=-20 CLARITY=30 VIGNETTE=-40 GRAIN=20");

    val edit by lazy { PhotoEdit.read(written) }
}

/** A table of colors for color grading, as other photo and video apps make them. [colors] has red, green, blue and 1 for each entry, red first. */
class ColorTable(val name: String, val size: Int, val colors: FloatArray) {
    class Problem(@param:StringRes val text: Int) : Exception()

    companion object {
        /** Reads a .cube file. */
        fun read(lines: Sequence<String>, name: String): ColorTable {
            var size = 0
            var least = listOf(0f, 0f, 0f)
            var most = listOf(1f, 1f, 1f)
            var rows = FloatArray(0)
            var count = 0
            fun numbers(words: List<String>) = words.map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: throw Problem(R.string.table_broken) }.also { if (it.size < 3) throw Problem(R.string.table_broken) }
            for (raw in lines) {
                val words = raw.substringBefore('#').trim().split(SPACES).filter { it.isNotEmpty() }
                if (words.isEmpty()) continue
                val rest = words.drop(1)
                when (words[0].uppercase()) {
                    "TITLE" -> Unit
                    "LUT_1D_SIZE" -> throw Problem(R.string.table_1d)
                    "LUT_3D_SIZE" -> {
                        size = rest.firstOrNull()?.toIntOrNull()?.takeIf { it in 2..128 } ?: throw Problem(R.string.table_no_size)
                        rows = FloatArray(size * size * size * 4)
                        count = 0
                    }
                    "DOMAIN_MIN" -> least = numbers(rest)
                    "DOMAIN_MAX" -> most = numbers(rest)
                    "LUT_3D_INPUT_RANGE" -> numbers(rest + rest.takeLast(1)).let { (from, to) -> least = List(3) { from }; most = List(3) { to } }
                    else -> if (words[0][0].let { it.isDigit() || it in "+-." }) {
                        if (size == 0) throw Problem(R.string.table_no_size)
                        if (count >= size * size * size) throw Problem(R.string.table_broken)
                        numbers(words.take(3)).forEachIndexed { channel, value -> rows[count * 4 + channel] = value }
                        rows[count * 4 + 3] = 1f
                        count++
                    }
                }
            }
            if (size == 0) throw Problem(R.string.table_no_size)
            if (count != size * size * size) throw Problem(R.string.table_broken)
            for (at in 0 until count) for (channel in 0..2) {
                val range = (most[channel] - least[channel]).let { if (it == 0f) 1f else it }
                rows[at * 4 + channel] = (rows[at * 4 + channel] - least[channel]) / range
            }
            return ColorTable(name, size, rows)
        }

        private val SPACES = Regex("\\s+")
    }
}

/** How many pixels are how bright, in 64 steps, for red, green, blue and all together. */
class Histogram(val counts: List<IntArray>) {
    /** Pure black and white can be very many, and would make the rest flat. */
    val most = max(1, counts.maxOf { it.slice(1..62).max() })

    companion object {
        fun of(picture: Bitmap): Histogram {
            val counts = List(4) { IntArray(64) }
            val step = max(1, max(picture.width, picture.height) / 256)
            val row = IntArray(picture.width)
            for (y in 0 until picture.height step step) {
                picture.getPixels(row, 0, row.size, 0, y, row.size, 1)
                for (x in row.indices step step) {
                    val (r, g, b) = Triple(row[x] shr 16 and 0xFF, row[x] shr 8 and 0xFF, row[x] and 0xFF)
                    counts[0][r shr 2]++; counts[1][g shr 2]++; counts[2][b shr 2]++
                    counts[3][min(255, (0.2126 * r + 0.7152 * g + 0.0722 * b).roundToInt()) shr 2]++
                }
            }
            return Histogram(counts)
        }
    }
}
