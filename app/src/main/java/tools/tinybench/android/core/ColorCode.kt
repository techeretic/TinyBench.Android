package tools.tinybench.android.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Ways to write a color. A color is a number such as 0xFF4D2E, and anything above the lowest 24 bits is left out. */
object ColorCode {
    fun red(color: Int) = color shr 16 and 0xFF
    fun green(color: Int) = color shr 8 and 0xFF
    fun blue(color: Int) = color and 0xFF
    fun of(red: Int, green: Int, blue: Int) = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

    fun hex(color: Int) = "#" + (color and 0xFFFFFF).toString(16).padStart(6, '0')
    fun rgb(color: Int) = "rgb(${red(color)}, ${green(color)}, ${blue(color)})"

    data class Hsl(val hue: Double, val saturation: Double, val lightness: Double)

    /** The hue in degrees, the others from 0 to 1. */
    fun toHsl(color: Int): Hsl {
        val (r, g, b) = listOf(red(color), green(color), blue(color)).map { it / 255.0 }
        val most = max(r, max(g, b))
        val least = min(r, min(g, b))
        val light = (most + least) / 2
        if (most == least) return Hsl(0.0, 0.0, light)
        val range = most - least
        val hue = when (most) { r -> (g - b) / range + if (g < b) 6 else 0; g -> (b - r) / range + 2; else -> (r - g) / range + 4 }
        return Hsl(hue * 60, if (light > 0.5) range / (2 - most - least) else range / (most + least), light)
    }

    fun hsl(color: Int) = toHsl(color).let { "hsl(${it.hue.roundToInt()}, ${(it.saturation * 100).roundToInt()}%, ${(it.lightness * 100).roundToInt()}%)" }

    /** Whether black is easier to see on it than white. */
    fun isLight(color: Int) = (red(color) * 299 + green(color) * 587 + blue(color) * 114) / 1000 > 140
}
