package tools.tinybench.android.desk

import android.content.res.Resources
import java.util.Locale
import tools.tinybench.android.R
import tools.tinybench.android.core.BoxShadow
import tools.tinybench.android.core.ColorCode
import tools.tinybench.android.core.ColorGradient
import tools.tinybench.android.core.CssColor
import tools.tinybench.android.core.GradientPreset
import tools.tinybench.android.core.Palette
import tools.tinybench.android.core.ShadowPreset
import tools.tinybench.android.core.data.SvgOptimizer
import tools.tinybench.android.core.data.XmlProblem
import tools.tinybench.android.ui.ColorBand
import tools.tinybench.android.ui.ContrastSample
import tools.tinybench.android.ui.GradientEditor
import tools.tinybench.android.ui.PaletteView
import tools.tinybench.android.ui.ShadowEditor
import tools.tinybench.android.ui.SvgPreview
import tools.tinybench.android.ui.TintSteps

object ColorConverter : Desk() {
    val color = Line("color", R.string.color, "#4f46e5", "#4f46e5", isColor = true)

    override fun parts(answers: Answers) = listOf(color, Hint(R.string.any_css_color))
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        if (answers[color].isBlank()) return Made()
        val read = CssColor.read(answers[color]) ?: return Made(listOf(Block.Trouble(say.getString(R.string.no_color))))
        val rows = listOf("HEX" to read.hex, "RGB" to read.rgb, "HSL" to read.hsl, "OKLCH" to read.oklch).map { (name, value) -> Block.Row(name, value, name.lowercase()) }
        return Made(
            listOf(
                Block.Drawn { ColorBand(read) }, Block.Rows(say.getString(R.string.color_codes), rows, say.getString(R.string.clear_left_out).takeIf { read.alpha < 1 }, canCopy = true),
                Block.Drawn { TintSteps(it, read.tints) },
            ),
            rows.joinToString("\n") { "${it.name}: ${it.value}" }, fact = read.hex, copyWords = R.string.copy_all,
        )
    }
}

object ContrastChecker : Desk() {
    val text = Line("text-color", R.string.text_color, "#1f2937", isColor = true)
    val ground = Line("background-color", R.string.background_color, "#f9fafb", isColor = true)

    override fun parts(answers: Answers) = listOf(text, ground, Act("swap", R.string.swap_colors, R.drawable.ic_swap) { it.with(text, it[ground]).with(ground, it[text]) })
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val one = CssColor.read(answers[text]); val other = CssColor.read(answers[ground])
        if (one == null || other == null) return Made(listOf(Block.Trouble(say.getString(R.string.two_colors))))
        val contrast = ColorCode.contrast(one.color, other.color)
        // Not rounded up to a pass.
        val ratio = "%.2f:1".format(Locale.ROOT, kotlin.math.floor(contrast * 100 + 1e-9) / 100)
        val rows = listOf(R.string.aa_normal to 4.5, R.string.aa_large to 3.0, R.string.aaa_normal to 7.0, R.string.aaa_large to 4.5, R.string.aa_parts to 3.0)
            .mapIndexed { index, (name, least) -> Block.Row(say.getString(name), say.getString(if (contrast >= least) R.string.passes else R.string.fails), listOf("aa", "aa-large", "aaa", "aaa-large", "parts")[index]) }
        return Made(
            listOf(Block.Drawn { ContrastSample(one.color, other.color) }, Block.Big(listOf(say.getString(R.string.contrast_ratio) to ratio)), Block.Rows(say.getString(R.string.wcag), rows, say.getString(R.string.about_contrast))),
            say.getString(R.string.contrast_of, one.hex, other.hex, ratio) + "\n" + rows.joinToString("\n") { "${it.name}: ${it.value}" }, fact = ratio, fileWord = "contrast",
        )
    }
}

object PaletteMaker : Desk() {
    val base = Line("base", R.string.base_color, "#0e7490", isColor = true)
    private val harmony = Choice("harmony", R.string.harmony, Palette.Harmony.entries, Palette.Harmony.TRIADIC) { getString(it.title) }
    private val name = Line("name", R.string.palette_name, "brand", isCode = true)
    private val isTailwind = Choice("format", R.string.write_as, listOf(false, true), false) { if (it) "Tailwind" else getString(R.string.css_variables) }

    override fun parts(answers: Answers) = listOf(base, Act("random", R.string.random_color, R.drawable.ic_again) { it.with(base, ColorCode.hex(Palette.random())) }, harmony)
    override fun options(answers: Answers) = listOf(isTailwind, name)
    override fun summary(answers: Answers, say: Resources) = isTailwind.name(say, answers[isTailwind]) + ", " + Palette.nameFrom(answers[name])
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val read = CssColor.read(answers[base]) ?: return Made(listOf(Block.Trouble(say.getString(R.string.no_color))))
        val palette = Palette(read.color, answers[harmony], Palette.nameFrom(answers[name]))
        val code = if (answers[isTailwind]) palette.tailwind else palette.css
        return Made(
            listOf(Block.Drawn { PaletteView(it, palette) }, Block.Long(isTailwind.name(say, answers[isTailwind]), code, "", isCode = true)),
            code, fileWord = "palette", ending = if (answers[isTailwind]) "js" else "css", extra = palette,
        )
    }
}

/** A list of which one is open, for gradients and shadows. */
data class OneOf<T>(val all: List<T>, val chosen: Int = 0) {
    val current get() = all[chosen.coerceIn(all.indices)]
    fun changed(new: T) = copy(all = all.mapIndexed { index, it -> if (index == chosen) new else it })
    fun without() = OneOf(all.filterIndexed { index, _ -> index != chosen })
}

object GradientMaker : Desk() {
    object Stops : Hidden<OneOf<Pair<Int, Int>>>("stops", OneOf(GradientPreset.DUSK.gradient.stops))
    private val kind = Choice("kind", R.string.kind, ColorGradient.Kind.entries, ColorGradient.Kind.LINEAR) { getString(it.title) }
    private val angle = Amount("angle", R.string.angle, 0..360, 135) { "$it°" }
    private val isOval = Choice("shape", R.string.shape, listOf(false, true), false) { getString(if (it) R.string.shape_ellipse else R.string.shape_circle) }

    fun gradient(answers: Answers) = ColorGradient(answers[kind], answers[angle], answers[Stops].all, answers[isOval])
    fun start(from: GradientPreset): (Answers) -> Answers = { it.with(kind, from.gradient.kind).with(angle, from.gradient.angle).with(isOval, false).with(Stops, OneOf(from.gradient.stops)) }
    fun reversed(answers: Answers) = answers.with(Stops, answers[Stops].let { stops -> stops.copy(all = stops.all.map { it.first to 100 - it.second }) })

    override fun parts(answers: Answers) = listOf(Stops, Drawn { GradientEditor(it) }, kind, if (answers[kind] == ColorGradient.Kind.RADIAL) isOval else angle)
    override fun make(answers: Answers, work: Work): Made {
        val code = "background: ${gradient(answers).css};"
        return Made(listOf(Block.Long("CSS", code, "", isCode = true)), code, fileWord = "gradient", ending = "css")
    }
}

object ShadowMaker : Desk() {
    object Layers : Hidden<OneOf<BoxShadow>>("layers", OneOf(ShadowPreset.SOFT.layers))
    val ground = Tint("ground", R.string.page_color, 0xFFF1F2F6.toInt())
    val box = Tint("box", R.string.box_color, 0xFFFFFFFF.toInt())
    val radius = Amount("radius", R.string.corner_radius, 0..70, 16) { "$it px" }

    override fun parts(answers: Answers) = listOf(Layers, Drawn { ShadowEditor(it) }, Section(R.string.preview), ground, box, radius)
    override fun make(answers: Answers, work: Work): Made {
        val code = "box-shadow: " + answers[Layers].all.joinToString(",\n    ") { it.css } + ";"
        return Made(listOf(Block.Long("CSS", code, "", isCode = true)), code, fileWord = "shadow", ending = "css")
    }
}

object SvgMaker : Desk() {
    /** What Copy gives. The file is always an SVG. */
    enum class Copied { SVG, ADDRESS, BASE64 }
    override val words = Words(label = R.string.svg_code, hint = R.string.svg_hint, isCode = true)
    private val places = Amount("places", R.string.number_places, 0..8, 3)
    private val copied = Choice("copied", R.string.write_as, Copied.entries, Copied.SVG) { getString(when (it) { Copied.SVG -> R.string.svg_as_code; Copied.ADDRESS -> R.string.data_address; Copied.BASE64 -> R.string.base64_address }) }
    private val isRepeated = Switch("repeated", R.string.svg_repeat, true)
    private val isPretty = Switch("pretty", R.string.svg_pretty)
    private val steps = SvgOptimizer.Step.entries.associateWith { Switch("step-${it.name.lowercase()}", it.title, !it.isExtra) }

    override val suitsAnyText get() = false
    override fun parts(answers: Answers) = listOfNotNull(
        Act("sample", R.string.try_sample, R.drawable.tool_svg) { it.with(words, SvgOptimizer.SAMPLE) }.takeIf { answers[words].isEmpty() }, places, copied,
    )
    override fun options(answers: Answers) = listOf(isRepeated, isPretty, Section(R.string.svg_usual)) + steps.filterKeys { !it.isExtra }.values + Section(R.string.svg_extra) + steps.filterKeys { it.isExtra }.values
    override fun summary(answers: Answers, say: Resources): String {
        val changed = steps.count { (step, switch) -> answers[switch] == step.isExtra } + listOf(!answers[isRepeated], answers[isPretty]).count { it }
        return if (changed == 0) say.getString(R.string.safe_defaults) else say.getQuantityString(R.plurals.changes_count, changed, changed)
    }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val text = answers[words]
        if (text.isBlank()) return Made()
        val made = try {
            SvgOptimizer(SvgOptimizer.Options(steps.filter { answers[it.value] }.keys, answers[places], answers[isRepeated], answers[isPretty]), work.goOn).run(text)
        } catch (e: XmlProblem) { return Made(listOf(Block.Trouble(say.getString(R.string.not_svg, e.words(say))))) }
        catch (_: SvgOptimizer.NoSvg) { return Made(listOf(Block.Trouble(say.getString(R.string.xml_no_svg)))) }
        val before = text.toByteArray().size.toLong(); val after = made.toByteArray().size.toLong()
        val sizes = say.getString(R.string.size_change, say.size(before), say.size(after))
        val change = if (after < before) say.getString(R.string.smaller_by, ((before - after) * 100 / before).toInt()) else say.getString(R.string.not_smaller)
        val shown = when (answers[copied]) { Copied.SVG -> made; Copied.ADDRESS -> SvgOptimizer.address(made); Copied.BASE64 -> SvgOptimizer.base64Address(made) }
        return Made(
            listOfNotNull(
                Block.Good("$change: $sizes").takeIf { after < before } ?: Block.Note("$change: $sizes"), Block.Drawn { SvgPreview(text, made) },
                Block.Long(say.getString(R.string.optimized_svg), shown, "", isCode = true), Block.Note(say.getString(R.string.about_addresses)).takeIf { answers[copied] != Copied.SVG },
            ),
            shown, saved = made, text = made, fact = change, fileWord = "optimized", ending = "svg",
        )
    }
}
