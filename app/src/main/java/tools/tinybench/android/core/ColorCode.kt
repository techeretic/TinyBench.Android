package tools.tinybench.android.core

import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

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

    private fun linear(part: Int) = (part / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    private fun curved(part: Double) = if (part <= 0.0031308) 12.92 * part else 1.055 * part.pow(1 / 2.4) - 0.055

    /** How bright it looks, from 0 to 1, as WCAG 2 has it. */
    fun luminance(color: Int) = 0.2126 * linear(red(color)) + 0.7152 * linear(green(color)) + 0.0722 * linear(blue(color))
    /** From 1 to 21. */
    fun contrast(one: Int, other: Int): Double {
        val (light, dark) = listOf(luminance(one), luminance(other)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    /** [hue] in degrees, the others from 0 to 1. */
    fun fromHsl(hue: Double, saturation: Double, lightness: Double): Int {
        val a = saturation * min(lightness, 1 - lightness)
        fun part(n: Int): Int { val k = ((n + hue / 30) % 12 + 12) % 12; return ((lightness - a * max(-1.0, min(k - 3, min(9 - k, 1.0)))) * 255).roundToInt() }
        return of(part(0), part(8), part(4))
    }

    /** Steps in this look equally large. The lightness is from 0 to 1, the chroma up to about 0.37, the hue in degrees. */
    data class Oklch(val lightness: Double, val chroma: Double, val hue: Double)

    fun toOklch(color: Int): Oklch {
        val (r, g, b) = listOf(red(color), green(color), blue(color)).map(::linear)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val across = 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s
        val down = 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s
        val chroma = hypot(across, down)
        return Oklch(0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s, chroma, if (chroma < 0.0001) 0.0 else (Math.toDegrees(atan2(down, across)) + 360) % 360)
    }

    fun oklch(color: Int) = toOklch(color).let { "oklch(%.1f%% %.3f %.1f)".format(Locale.ROOT, it.lightness * 100, it.chroma, it.hue) }

    /** With less chroma if a screen can't show it. */
    fun fromOklch(lightness: Double, chroma: Double, hue: Double): Int {
        fun parts(chroma: Double): List<Double> {
            val a = chroma * cos(Math.toRadians(hue)); val b = chroma * sin(Math.toRadians(hue))
            val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
            val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
            val s = (lightness - 0.0894841775 * a - 1.291485548 * b).pow(3)
            return listOf(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s, -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s)
        }
        var now = chroma
        var found = parts(now)
        for (i in 0 until 30) { if (found.all { it in -0.0005..1.0005 }) break; now *= 0.92; found = parts(now) }
        val (r, g, b) = found.map { (curved(it.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0) * 255).roundToInt() }
        return of(r, g, b)
    }

    /** Whether black is easier to see on it than white. */
    fun isLight(color: Int) = (red(color) * 299 + green(color) * 587 + blue(color) * 114) / 1000 > 140
}
