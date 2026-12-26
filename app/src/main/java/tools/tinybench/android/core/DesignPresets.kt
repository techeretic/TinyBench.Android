package tools.tinybench.android.core

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.annotation.StringRes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import tools.tinybench.android.R

/** Colors that go over into each other, as in CSS. [stops] have a color and where it is, in percent. */
data class ColorGradient(val kind: Kind, val angle: Int, val stops: List<Pair<Int, Int>>, /** For a radial one: as wide as the place it fills. */ val isOval: Boolean = false) {
    enum class Kind(@param:StringRes val title: Int) { LINEAR(R.string.gradient_linear), RADIAL(R.string.gradient_radial), CONIC(R.string.gradient_conic) }

    fun shader(width: Float, height: Float): Shader {
        val sorted = stops.sortedBy { it.second }
        val colors = sorted.map { it.first or (0xFF shl 24) }.toIntArray()
        val places = sorted.map { it.second / 100f }.toFloatArray()
        return when (kind) {
            Kind.LINEAR -> {
                // In CSS, 0 degrees points up, and the line reaches to the corners.
                val across = sin(angle * PI / 180).toFloat(); val down = -cos(angle * PI / 180).toFloat()
                val half = (abs(width * across) + abs(height * down)) / 2
                LinearGradient(width / 2 - across * half, height / 2 - down * half, width / 2 + across * half, height / 2 + down * half, colors, places, Shader.TileMode.CLAMP)
            }
            Kind.RADIAL -> if (isOval) RadialGradient(0f, 0f, 1f, colors, places, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(width / 2 * sqrt(2f), height / 2 * sqrt(2f)); postTranslate(width / 2, height / 2) })
            } else RadialGradient(width / 2, height / 2, hypot(width, height) / 2, colors, places, Shader.TileMode.CLAMP)
            Kind.CONIC -> SweepGradient(width / 2, height / 2, colors, places).apply { setLocalMatrix(Matrix().apply { setRotate(angle - 90f, width / 2, height / 2) }) }
        }
    }

    val css: String get() {
        val list = stops.sortedBy { it.second }.joinToString(", ") { "${ColorCode.hex(it.first)} ${it.second}%" }
        return when (kind) {
            Kind.LINEAR -> "linear-gradient(${angle}deg, $list)"
            Kind.RADIAL -> "radial-gradient(${if (isOval) "ellipse" else "circle"} at center, $list)"
            Kind.CONIC -> "conic-gradient(from ${angle}deg at center, $list)"
        }
    }

    /** One more in the widest gap, with a color between those next to it. */
    fun withAnother(): ColorGradient {
        val sorted = stops.sortedBy { it.second }
        val (one, other) = sorted.zipWithNext().maxBy { (one, other) -> other.second - one.second }
        fun mixed(part: (Int) -> Int) = (part(one.first) + part(other.first) + 1) / 2
        return copy(stops = stops + ((ColorCode.of(mixed(ColorCode::red), mixed(ColorCode::green), mixed(ColorCode::blue)) and 0xFFFFFF) to (one.second + other.second + 1) / 2))
    }

    companion object { const val MOST_STOPS = 8 }
}

/** One shadow of a box, as in CSS. [strength] is from 0 to 1. */
data class BoxShadow(val x: Int, val y: Int, val blur: Int, val spread: Int, val strength: Double, val color: Int = 0x000000, val isInset: Boolean = false) {
    val css get() = (if (isInset) "inset " else "") + "${x}px ${y}px ${blur}px ${spread}px rgb(${ColorCode.red(color)} ${ColorCode.green(color)} ${ColorCode.blue(color)} / ${CssColor.short((strength * 100).roundToInt() / 100.0)})"

    companion object { const val MOST_LAYERS = 6 }
}

/** What Gradient Generator, Box Shadow Generator and Screenshot Beautifier start with. */
enum class GradientPreset(@param:StringRes val title: Int, val gradient: ColorGradient) {
    DUSK(R.string.gradient_dusk, ColorGradient(ColorGradient.Kind.LINEAR, 135, listOf(0x4F46E5 to 0, 0xDB2777 to 100))),
    LAGOON(R.string.gradient_lagoon, ColorGradient(ColorGradient.Kind.LINEAR, 160, listOf(0x0EA5E9 to 0, 0x14B8A6 to 55, 0xA3E635 to 100))),
    EMBER(R.string.gradient_ember, ColorGradient(ColorGradient.Kind.RADIAL, 0, listOf(0xFDE68A to 0, 0xF97316 to 45, 0x7C2D12 to 100))),
    PRISM(R.string.gradient_prism, ColorGradient(ColorGradient.Kind.CONIC, 0, listOf(0xEF4444 to 0, 0xF59E0B to 25, 0x10B981 to 50, 0x6366F1 to 75, 0xEF4444 to 100))),
    MIST(R.string.gradient_mist, ColorGradient(ColorGradient.Kind.LINEAR, 180, listOf(0xF8FAFC to 0, 0xCBD5E1 to 100))),
}

enum class ShadowPreset(@param:StringRes val title: Int, val layers: List<BoxShadow>) {
    SUBTLE(R.string.shadow_subtle, listOf(BoxShadow(0, 1, 2, 0, 0.06), BoxShadow(0, 1, 3, 0, 0.1))),
    CARD(R.string.shadow_card, listOf(BoxShadow(0, 1, 3, 0, 0.08), BoxShadow(0, 4, 12, -2, 0.1))),
    SOFT(R.string.shadow_soft, listOf(BoxShadow(0, 2, 4, 0, 0.04), BoxShadow(0, 8, 16, -4, 0.08), BoxShadow(0, 24, 48, -12, 0.14))),
    FLOATING(R.string.shadow_floating, listOf(BoxShadow(0, 30, 60, -12, 0.25), BoxShadow(0, 18, 36, -18, 0.3))),
    SHARP(R.string.shadow_sharp, listOf(BoxShadow(6, 6, 0, 0, 1.0, 0x16161D))),
    INSET(R.string.shadow_inset, listOf(BoxShadow(0, 2, 6, 0, 0.12, isInset = true))),
    GLOW(R.string.shadow_glow, listOf(BoxShadow(0, 0, 0, 3, 0.35, 0x4F46E5), BoxShadow(0, 0, 24, 4, 0.35, 0x4F46E5))),
}
