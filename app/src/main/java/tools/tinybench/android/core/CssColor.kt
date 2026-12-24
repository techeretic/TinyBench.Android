package tools.tinybench.android.core

import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/** A color as CSS writes it. [color] is a number such as 0xFF4D2E, and [alpha] is from 0 to 1. */
data class CssColor(val color: Int, val alpha: Double = 1.0) {
    val hex get() = ColorCode.hex(color) + if (alpha < 1) (alpha * 255).roundToInt().toString(16).padStart(2, '0') else ""
    val rgb get() = if (alpha < 1) "rgb(${ColorCode.red(color)} ${ColorCode.green(color)} ${ColorCode.blue(color)} / ${short(alpha)})" else ColorCode.rgb(color)
    /** As the site has them, these two leave out how clear it is. */
    val hsl get() = ColorCode.hsl(color)
    val oklch get() = ColorCode.oklch(color)

    /** From dark to light at the same hue: nine steps, the lightest first. */
    val tints: List<Int> get() {
        val hsl = ColorCode.toHsl(color)
        return listOf(95, 85, 75, 65, 55, 45, 35, 25, 15).map { ColorCode.fromHsl(hsl.hue.roundToInt().toDouble(), (hsl.saturation * 100).roundToInt() / 100.0, it / 100.0) and 0xFFFFFF }
    }

    companion object {
        /** Up to three places, without zeros at the end. */
        fun short(value: Double) = "%.3f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.')

        /** Any color that CSS knows, apart from those that depend on the page or the system. Null if it isn't one. */
        fun read(text: String): CssColor? {
            val code = text.trim().lowercase(Locale.ROOT)
            if (code.startsWith('#')) return fromHex(code.drop(1))
            if (code == "transparent") return CssColor(0, 0.0)
            NAMES[code]?.let { return CssColor(it) }
            val open = code.indexOf('(')
            if (open <= 0 || !code.endsWith(')') || code.length > 200) return null
            return fromFunction(code.take(open), code.substring(open + 1, code.length - 1))
        }

        fun nameOf(color: Int) = SHORT_NAMES[color and 0xFFFFFF]

        private fun fromHex(code: String): CssColor? {
            if (code.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
            val long = when (code.length) { 3, 4 -> code.map { "$it$it" }.joinToString(""); 6, 8 -> code; else -> return null }
            return CssColor(long.take(6).toInt(16), if (long.length == 8) rounded(long.drop(6).toInt(16) / 255.0) else 1.0)
        }

        private fun rounded(alpha: Double) = (alpha.coerceIn(0.0, 1.0) * 255).roundToInt().let { (it / 255.0 * 1000).roundToInt() / 1000.0 }

        private val NUMBER = Regex("""([+-]?(?:\d+\.?\d*|\.\d+)(?:e[+-]?\d+)?)(%|deg|grad|rad|turn)?""")

        /** A number with its unit. "none" is zero. */
        private class Part(val value: Double, val unit: String) {
            fun of(whole: Double): Double? = when (unit) { "" -> value; "%" -> value / 100 * whole; else -> null }
            val degrees: Double? get() = when (unit) { "", "deg" -> value; "grad" -> value * 0.9; "rad" -> value * 180 / PI; "turn" -> value * 360; else -> null }?.let { (it % 360 + 360) % 360 }
        }

        private fun fromFunction(name: String, inside: String): CssColor? {
            val hasCommas = ',' in inside
            if (hasCommas && ('/' in inside || name !in setOf("rgb", "rgba", "hsl", "hsla"))) return null
            var words = if (hasCommas) inside.split(',').map { it.trim() } else {
                val halves = inside.split('/')
                if (halves.size > 2) return null
                val colors = halves[0].trim().split(Regex("""\s+"""))
                if (halves.size == 2) colors + halves[1].trim() else colors
            }
            var space = ""
            if (name == "color") { space = words[0]; words = words.drop(1) }
            // Without commas, how clear it is has to come after a slash.
            if (words.size !in 3..4 || (!hasCommas && (words.size == 4) != ('/' in inside))) return null
            val parts = words.map { word ->
                if (word == "none") { if (hasCommas) return null; Part(0.0, "") } else {
                    val found = NUMBER.matchEntire(word) ?: return null
                    Part(found.groupValues[1].toDouble(), found.groupValues[2])
                }
            }
            val alpha = if (parts.size == 4) rounded(parts[3].of(1.0) ?: return null) else 1.0
            val (a, b, c) = parts
            // The old way of writing allows only numbers or only parts of a hundred.
            if (hasCommas && name.startsWith("rgb") && parts.take(3).map { it.unit }.toSet().size > 1) return null
            if (hasCommas && name.startsWith("hsl") && (b.unit != "%" || c.unit != "%")) return null
            val color = when (name) {
                "rgb", "rgba" -> byParts((a.of(255.0) ?: return null) / 255, (b.of(255.0) ?: return null) / 255, (c.of(255.0) ?: return null) / 255)
                "hsl", "hsla" -> ColorCode.fromHsl(a.degrees ?: return null, hundred(b) ?: return null, hundred(c) ?: return null)
                "hwb" -> {
                    val white = hundred(b) ?: return null; val black = hundred(c) ?: return null
                    if (white + black >= 1) (white / (white + black)).let { byParts(it, it, it) } else {
                        val pure = ColorCode.fromHsl(a.degrees ?: return null, 1.0, 0.5)
                        fun mixed(part: Int) = part / 255.0 * (1 - white - black) + white
                        byParts(mixed(ColorCode.red(pure)), mixed(ColorCode.green(pure)), mixed(ColorCode.blue(pure)))
                    }
                }
                "oklab" -> fromOklab((a.of(1.0) ?: return null).coerceIn(0.0, 1.0), b.of(0.4) ?: return null, c.of(0.4) ?: return null)
                "oklch" -> {
                    val (x, y) = polar((b.of(0.4) ?: return null).coerceAtLeast(0.0), c.degrees ?: return null)
                    fromOklab((a.of(1.0) ?: return null).coerceIn(0.0, 1.0), x, y)
                }
                "lab" -> fromLab((a.of(100.0) ?: return null).coerceIn(0.0, 100.0), b.of(125.0) ?: return null, c.of(125.0) ?: return null)
                "lch" -> {
                    val (x, y) = polar((b.of(150.0) ?: return null).coerceAtLeast(0.0), c.degrees ?: return null)
                    fromLab((a.of(100.0) ?: return null).coerceIn(0.0, 100.0), x, y)
                }
                "color" -> if (space == "srgb") byParts(a.of(1.0) ?: return null, b.of(1.0) ?: return null, c.of(1.0) ?: return null) else return null
                else -> return null
            }
            return CssColor(color and 0xFFFFFF, alpha)
        }

        private fun hundred(part: Part) = if (part.unit == "%" || part.unit == "") (part.value / 100).coerceIn(0.0, 1.0) else null
        private fun polar(far: Double, degrees: Double) = far * kotlin.math.cos(Math.toRadians(degrees)) to far * kotlin.math.sin(Math.toRadians(degrees))
        private fun byParts(red: Double, green: Double, blue: Double): Int {
            fun part(of: Double) = (of.coerceIn(0.0, 1.0) * 255).roundToInt()
            return ColorCode.of(part(red), part(green), part(blue))
        }
        private fun byLight(red: Double, green: Double, blue: Double): Int {
            fun curved(part: Double) = part.coerceIn(0.0, 1.0).let { if (it <= 0.0031308) 12.92 * it else 1.055 * it.pow(1 / 2.4) - 0.055 }
            return byParts(curved(red), curved(green), curved(blue))
        }

        /** What a screen can't show is cut off, as browsers do. */
        private fun fromOklab(light: Double, a: Double, b: Double): Int {
            val l = (light + 0.3963377774 * a + 0.2158037573 * b).pow(3)
            val m = (light - 0.1055613458 * a - 0.0638541728 * b).pow(3)
            val s = (light - 0.0894841775 * a - 1.291485548 * b).pow(3)
            return byLight(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s, -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s)
        }

        private fun fromLab(light: Double, a: Double, b: Double): Int {
            val y = (light + 16) / 116
            fun part(f: Double) = if (f.pow(3) > 216.0 / 24389) f.pow(3) else (116 * f - 16) / (24389.0 / 27)
            // The white of paper (D50), and from there to that of screens (D65).
            val x50 = part(y + a / 500) * 0.3457 / 0.3585
            val y50 = if (light > 8) y.pow(3) else light / (24389.0 / 27)
            val z50 = part(y - b / 200) * (1 - 0.3457 - 0.3585) / 0.3585
            val x = 0.955473421488075 * x50 - 0.02309845494876471 * y50 + 0.06325924320057072 * z50
            val yy = -0.0283697093338637 * x50 + 1.0099953980813041 * y50 + 0.021041441191917323 * z50
            val z = 0.012314014864481998 * x50 - 0.020507649298898964 * y50 + 1.330365926242124 * z50
            return byLight(3.2409699419045226 * x - 1.537383177570094 * yy - 0.4986107602930034 * z, -0.9692436362808796 * x + 1.8759675015077202 * yy + 0.04155505740717559 * z, 0.05563007969699366 * x - 0.20397695888897652 * yy + 1.0569715142428786 * z)
        }

        private val NAMES: Map<String, Int> by lazy {
            ("aliceblue f0f8ff antiquewhite faebd7 aqua 00ffff aquamarine 7fffd4 azure f0ffff beige f5f5dc bisque ffe4c4 black 000000 blanchedalmond ffebcd blue 0000ff blueviolet 8a2be2 brown a52a2a " +
                "burlywood deb887 cadetblue 5f9ea0 chartreuse 7fff00 chocolate d2691e coral ff7f50 cornflowerblue 6495ed cornsilk fff8dc crimson dc143c cyan 00ffff darkblue 00008b darkcyan 008b8b " +
                "darkgoldenrod b8860b darkgray a9a9a9 darkgreen 006400 darkgrey a9a9a9 darkkhaki bdb76b darkmagenta 8b008b darkolivegreen 556b2f darkorange ff8c00 darkorchid 9932cc darkred 8b0000 " +
                "darksalmon e9967a darkseagreen 8fbc8f darkslateblue 483d8b darkslategray 2f4f4f darkslategrey 2f4f4f darkturquoise 00ced1 darkviolet 9400d3 deeppink ff1493 deepskyblue 00bfff " +
                "dimgray 696969 dimgrey 696969 dodgerblue 1e90ff firebrick b22222 floralwhite fffaf0 forestgreen 228b22 fuchsia ff00ff gainsboro dcdcdc ghostwhite f8f8ff gold ffd700 goldenrod daa520 " +
                "gray 808080 green 008000 greenyellow adff2f grey 808080 honeydew f0fff0 hotpink ff69b4 indianred cd5c5c indigo 4b0082 ivory fffff0 khaki f0e68c lavender e6e6fa lavenderblush fff0f5 " +
                "lawngreen 7cfc00 lemonchiffon fffacd lightblue add8e6 lightcoral f08080 lightcyan e0ffff lightgoldenrodyellow fafad2 lightgray d3d3d3 lightgreen 90ee90 lightgrey d3d3d3 lightpink ffb6c1 " +
                "lightsalmon ffa07a lightseagreen 20b2aa lightskyblue 87cefa lightslategray 778899 lightslategrey 778899 lightsteelblue b0c4de lightyellow ffffe0 lime 00ff00 limegreen 32cd32 linen faf0e6 " +
                "magenta ff00ff maroon 800000 mediumaquamarine 66cdaa mediumblue 0000cd mediumorchid ba55d3 mediumpurple 9370db mediumseagreen 3cb371 mediumslateblue 7b68ee mediumspringgreen 00fa9a " +
                "mediumturquoise 48d1cc mediumvioletred c71585 midnightblue 191970 mintcream f5fffa mistyrose ffe4e1 moccasin ffe4b5 navajowhite ffdead navy 000080 oldlace fdf5e6 olive 808000 " +
                "olivedrab 6b8e23 orange ffa500 orangered ff4500 orchid da70d6 palegoldenrod eee8aa palegreen 98fb98 paleturquoise afeeee palevioletred db7093 papayawhip ffefd5 peachpuff ffdab9 peru cd853f " +
                "pink ffc0cb plum dda0dd powderblue b0e0e6 purple 800080 rebeccapurple 663399 red ff0000 rosybrown bc8f8f royalblue 4169e1 saddlebrown 8b4513 salmon fa8072 sandybrown f4a460 seagreen 2e8b57 " +
                "seashell fff5ee sienna a0522d silver c0c0c0 skyblue 87ceeb slateblue 6a5acd slategray 708090 slategrey 708090 snow fffafa springgreen 00ff7f steelblue 4682b4 tan d2b48c teal 008080 " +
                "thistle d8bfd8 tomato ff6347 turquoise 40e0d0 violet ee82ee wheat f5deb3 white ffffff whitesmoke f5f5f5 yellow ffff00 yellowgreen 9acd32")
                .split(' ').chunked(2).associate { it[0] to it[1].toInt(16) }
        }
        private val SHORT_NAMES by lazy { NAMES.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.key.length }.thenByDescending { it.key }).associate { it.value to it.key } }
    }
}
