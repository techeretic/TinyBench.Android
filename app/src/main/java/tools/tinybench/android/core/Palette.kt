package tools.tinybench.android.core

import androidx.annotation.StringRes
import kotlin.math.abs
import kotlin.random.Random
import tools.tinybench.android.R

/** Colors that go together, made from one, and each of them from light to dark. */
class Palette(val base: Int, val harmony: Harmony, val name: String = "brand") {
    enum class Harmony(@param:StringRes val title: Int, val turns: List<Int>) {
        COMPLEMENTARY(R.string.harmony_complementary, listOf(0, 180)), ANALOGOUS(R.string.harmony_analogous, listOf(-30, 0, 30)),
        TRIADIC(R.string.harmony_triadic, listOf(0, 120, 240)), SPLIT(R.string.harmony_split, listOf(0, 150, 210)),
        TETRADIC(R.string.harmony_tetradic, listOf(0, 90, 180, 270)), MONO(R.string.harmony_mono, listOf(0)),
    }

    /** A color with its steps from 50 to 950. */
    data class Scale(val name: String, val colors: List<Int>)

    val colors: List<Int> = ColorCode.toOklch(base).let { (light, chroma, hue) ->
        if (harmony == Harmony.MONO) listOf(0.3, 0.45, light, 0.75, 0.9).map { ColorCode.fromOklch(it, chroma * if (it > 0.85) 0.4 else 1.0, hue) }
        else harmony.turns.map { ColorCode.fromOklch(light, chroma, (hue + it + 360) % 360) }
    }.map { it and 0xFFFFFF }

    val scales: List<Scale> = (if (harmony == Harmony.MONO) colors.take(1) else colors).mapIndexed { index, color ->
        val (_, chroma, hue) = ColorCode.toOklch(color)
        Scale(if (index == 0) name else listOf("accent", "support", "extra")[index - 1], LIGHTNESS.mapIndexed { step, light ->
            // The lightest and the darkest have less color.
            ColorCode.fromOklch(light, chroma * (0.35 + 0.75 * (1 - abs(step - 5.5) / 7)), hue) and 0xFFFFFF
        })
    }

    val css get() = ":root {\n" + scales.joinToString("\n\n") { scale -> scale.colors.mapIndexed { step, color -> "  --${scale.name}-${STEPS[step]}: ${ColorCode.hex(color)};" }.joinToString("\n") } + "\n}"
    val tailwind get() = "colors: {\n" + scales.joinToString("\n") { scale -> "  \"${scale.name}\": {\n" + scale.colors.mapIndexed { step, color -> "    ${STEPS[step]}: '${ColorCode.hex(color)}'," }.joinToString("\n") + "\n  }," } + "\n}"

    companion object {
        val STEPS = listOf(50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 950)
        private val LIGHTNESS = listOf(0.97, 0.935, 0.88, 0.81, 0.71, 0.62, 0.53, 0.45, 0.38, 0.31, 0.24)

        /** Only what a name in CSS can have. */
        fun nameFrom(typed: String) = typed.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }.ifEmpty { "brand" }
        fun random(chance: Random = Random) = ColorCode.fromOklch(0.55, 0.12 + chance.nextDouble() * 0.08, chance.nextDouble() * 360) and 0xFFFFFF
        /** What can be read on a color. */
        fun ink(on: Int) = if (ColorCode.contrast(on, 0xFFFFFF) >= ColorCode.contrast(on, 0x111111)) 0xFFFFFF else 0x111111
    }
}
