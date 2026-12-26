package tools.tinybench.android

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.BoxShadow
import tools.tinybench.android.core.ColorCode
import tools.tinybench.android.core.ColorGradient
import tools.tinybench.android.core.CssColor
import tools.tinybench.android.core.GradientPreset
import tools.tinybench.android.core.Palette
import tools.tinybench.android.core.ShadowPreset
import tools.tinybench.android.core.data.SvgOptimizer
import tools.tinybench.android.core.data.SvgOptimizer.Options
import tools.tinybench.android.core.data.SvgOptimizer.Step
import tools.tinybench.android.core.data.SvgPath
import tools.tinybench.android.core.data.Xml
import tools.tinybench.android.core.data.XmlProblem

class DesignTest {
    /** What Chrome makes of each. */
    @Test fun readsColorsAsABrowserDoes() {
        val known = """
            #fff = 255 255 255|#4f46e5 = 79 70 229|#abcd = 170 187 204 221|#11223344 = 17 34 51 68|tomato = 255 99 71|RebeccaPurple = 102 51 153|rgb(79, 70, 229) = 79 70 229|rgb(79 70 229) = 79 70 229
            rgb(79 70 229 / 50%) = 79 70 229 128|rgba(10,20,30,.4) = 10 20 30 102|rgb(10%,20%,30%) = 26 51 77|rgb(10% 20 30) = 26 20 30|rgb(300 -5 12.6) = 255 0 13|rgb(none 20 30) = 0 20 30
            hsl(243, 75%, 59%) = 80 72 229|hsl(243 75% 59%) = 80 72 229|hsl(243 75 59) = 80 72 229|hsl(0.5turn 100% 50%) = 0 255 255|hsl(-120deg 50% 50%) = 64 64 191|hsla(200grad,40%,60%,0.25) = 112 194 194 64
            hwb(120 20% 30%) = 51 179 51|hwb(120 60% 80%) = 109 109 109|lab(50% 40 -60) = 140 94 223|lab(50 40 -60) = 140 94 223|lch(52 72 50) = 204 85 26|lch(52% 40% 50deg) = 194 94 45|oklab(0.6 0.1 -0.1) = 159 99 186
            oklch(60% 0.15 250) = 39 132 213|oklch(0.6 40% 250 / .5) = 26 131 219 128|oklch(70% 0.2 145) = 48 189 68|color(srgb 1 0.5 0) = 255 128 0|color(srgb 100% 50% 0%) = 255 128 0|hsl(1rad 50% 50%) = 191 186 64
            rgb(1e2 0 0) = 100 0 0|lch(50 -20 40) = 119 119 119|oklch(150% 0 0) = 255 255 255|lab(5 3 -9) = 17 15 29
        """.trimIndent().split('|', '\n')
        for (line in known) {
            val (written, parts) = line.split(" = ")
            val color = CssColor.read(written) ?: throw AssertionError(written)
            val found = listOf(ColorCode.red(color.color), ColorCode.green(color.color), ColorCode.blue(color.color), Math.round(color.alpha * 255).toInt())
            val wanted = parts.split(' ').map { it.toInt() }.let { if (it.size == 3) it + 255 else it }
            assertTrue("$written: $found, not $wanted", found.zip(wanted).all { (one, other) -> Math.abs(one - other) <= 1 })
        }
        for (wrong in listOf("", "#12345", "#GGG", "rgb(10%,20,30)", "rgb(1,2)", "rgb(1 2 3 4)", "rgb(none,20,30)", "hsl(243, 75, 59)", "not-a-color", "rgb()", "hsl(120 50%)", "rgb(1 2 3 / 1 / 2)", "currentColor", "url(#a)")) assertNull(wrong, CssColor.read(wrong))
        assertEquals(0.0, CssColor.read("transparent")!!.alpha, 0.0)
    }

    @Test fun writesColorsInEachWay() {
        val color = CssColor.read("#4f46e5")!!
        assertEquals(listOf("#4f46e5", "rgb(79, 70, 229)", "hsl(243, 75%, 59%)", "oklch(51.1% 0.230 277.0)"), listOf(color.hex, color.rgb, color.hsl, color.oklch))
        assertEquals("rgb(79 70 229 / 0.502)", CssColor.read("#4f46e580")!!.rgb)
        assertEquals("#4f46e580", CssColor.read("#4f46e580")!!.hex)
        assertEquals(listOf("#eae9fc", "#0c0a43"), color.tints.let { listOf(it.first(), it.last()) }.map(ColorCode::hex).map { it.lowercase() })
        assertEquals("tan", CssColor.nameOf(0xD2B48C))
    }

    @Test fun makesPalettes() {
        val palette = Palette(0x0E7490, Palette.Harmony.TRIADIC)
        assertEquals(3, palette.colors.size)
        assertEquals(0x0E7490, palette.colors[0])
        assertEquals(listOf("brand", "accent", "support"), palette.scales.map { it.name })
        assertTrue(palette.scales.all { it.colors.size == 11 && it.colors.map(ColorCode::luminance).zipWithNext().all { (light, dark) -> light > dark } })
        assertTrue(palette.css.startsWith(":root {\n  --brand-50: #"))
        assertTrue("\n\n  --accent-50: #" in palette.css)
        assertTrue(palette.tailwind.startsWith("colors: {\n  \"brand\": {\n    50: '#"))
        val mono = Palette(0x0E7490, Palette.Harmony.MONO, "sea")
        assertEquals(5, mono.colors.size)
        assertEquals(listOf("sea"), mono.scales.map { it.name })
        assertEquals("a-b_c", Palette.nameFrom("a-b_c{}"))
        assertEquals("brand", Palette.nameFrom("{}"))
        repeat(50) { assertTrue(CssColor.read(ColorCode.hex(Palette.random(Random(it)))) != null) }
    }

    @Test fun writesGradientsAndShadows() {
        assertEquals("linear-gradient(135deg, #4f46e5 0%, #db2777 100%)", GradientPreset.DUSK.gradient.css)
        assertEquals("conic-gradient(from 0deg at center, #ef4444 0%, #f59e0b 25%, #10b981 50%, #6366f1 75%, #ef4444 100%)", GradientPreset.PRISM.gradient.css)
        assertEquals("radial-gradient(ellipse at center, #000000 0%, #ffffff 100%)", ColorGradient(ColorGradient.Kind.RADIAL, 0, listOf(0xFFFFFF to 100, 0 to 0), isOval = true).css)
        assertEquals("linear-gradient(135deg, #4f46e5 0%, #9537ae 50%, #db2777 100%)", GradientPreset.DUSK.gradient.withAnother().css)
        assertEquals("0px 2px 4px 0px rgb(0 0 0 / 0.04)", ShadowPreset.SOFT.layers[0].css)
        assertEquals("inset 1px -2px 3px 4px rgb(79 70 229 / 1)", BoxShadow(1, -2, 3, 4, 1.0, 0x4F46E5, true).css)
    }

    // XML

    private fun formatted(xml: String, indent: String? = "  ") = Xml.write(Xml.read(xml).children, indent)
    private fun problem(xml: String) = assertThrows(XmlProblem::class.java) { Xml.read(xml) }

    @Test fun readsAndWritesXml() {
        assertEquals("<a x=\"1 &lt; 2 &amp; &quot;q&quot;\">\n  <b>&lt;tag&gt; &amp; text</b>\n  <c><![CDATA[<raw> & ]]></c>\n</a>\n", formatted("<a x=\"1 &lt; 2 &amp; &quot;q&quot;\"><b>&lt;tag&gt; &amp; text</b><c><![CDATA[<raw> & ]]></c></a>"))
        assertEquals("<n>A <em>dark</em> tale.</n>\n", formatted("<n>A <em>dark</em> tale.</n>"))
        assertEquals("<a><b/><c> x </c></a>", formatted("<a>\n  <b></b>\n  <c> x </c>\n</a>", null))
        assertEquals("é😀\"", (Xml.read("<!DOCTYPE a [<!ENTITY q '&#34;'>]><a>&#xe9;&#128512;&q;</a>").root.children[0] as tools.tinybench.android.core.data.XmlText).text)
    }

    @Test fun saysWhereXmlIsWrong() {
        val wrong = problem("<root>\n  <item>one</item>\n  <item>two</itm>\n</root>")
        assertEquals(listOf(XmlProblem.Kind.WRONG_END, 3, 12, "itm", "item"), listOf(wrong.kind, wrong.line, wrong.column, wrong.found, wrong.expected))
        val cases = mapOf(
            "" to "EMPTY", "hello" to "NO_TAG", "<a><b></b>" to "NOT_CLOSED", "<a b></a>" to "NO_EQUALS", "<a b=c/>" to "NO_QUOTES", "<a b='1'c='2'/>" to "NO_SPACE", "<a b='<'/>" to "LESS_IN_VALUE", "<a b='1' b='2'/>" to "TWICE",
            "<a>x & y</a>" to "BAD_AMPERSAND", "<a>&nbsp;</a>" to "UNKNOWN_ENTITY", "<a/>x" to "TEXT_OUTSIDE", "<a/><b/>" to "SECOND_ROOT", "<x:a/>" to "UNKNOWN_PREFIX", "<a><!-- a -- b --></a>" to "BAD_COMMENT", "<a>&#0;</a>" to "BAD_SIGN",
            "<a><1></a>" to "BAD_NAME", "<a" to "ENDS_EARLY", "<a><!-- x" to "ENDS_EARLY", "</a>" to "WRONG_END", "<a>".repeat(300) to "TOO_DEEP",
        )
        for ((xml, kind) in cases) assertEquals(xml, kind, problem(xml).kind.name)
    }

    /** Ten names, each of ten times the one before: a few lines that would fill the memory. */
    @Test fun stopsAtTextsThatGrowWithoutEnd() {
        val names = (1..9).joinToString("") { "<!ENTITY n$it \"${"&n${it - 1};".repeat(10)}\">" }
        val kind = problem("<!DOCTYPE a [<!ENTITY n0 \"lol lol lol\">$names]><a>&n7;</a>").kind
        assertTrue("$kind", kind == XmlProblem.Kind.TOO_LARGE || kind == XmlProblem.Kind.TOO_DEEP)
        assertEquals(XmlProblem.Kind.TOO_DEEP, problem("<!DOCTYPE a [<!ENTITY n \"&n;\">]><a>&n;</a>").kind)
    }

    // SVG

    private fun optimized(svg: String, options: Options = Options()) = SvgOptimizer(options).run(svg)
    private fun drawing(inside: String) = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\">$inside</svg>"
    private fun inside(svg: String, options: Options = Options()) = optimized(drawing(svg), options).substringAfter("viewBox=\"0 0 10 10\">", "").removeSuffix("</svg>")

    @Test fun shrinksTheSample() {
        val made = optimized(SvgOptimizer.SAMPLE)
        assertTrue(made, made.startsWith("<svg"))
        for (gone in listOf("<!--", "metadata", "60.000000", "unusedGradient", "xlink", "<rect", "<g><", "version")) assertFalse("$gone in $made", gone in made)
        assertTrue("<title>Sun</title>" in made)
        assertTrue("${made.length} of ${SvgOptimizer.SAMPLE.length}: $made", made.length < 330)
        val more = optimized(SvgOptimizer.SAMPLE, Options(SvgOptimizer.DEFAULTS + Step.TITLE + Step.DIMENSIONS))
        assertFalse("<title>" in more || "width=\"120" in more)
        assertTrue("<!--" in optimized(SvgOptimizer.SAMPLE, Options(SvgOptimizer.DEFAULTS - Step.COMMENTS)))
        assertEquals(made, optimized(made))
    }

    @Test fun roundsAndPrintsPretty() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\"><g><path d=\"M1.123456 1.123456L5.987654 5.987654\"/></g></svg>"
        assertTrue(optimized(svg), "M1.123 1.123" in optimized(svg))
        assertTrue("M1.1 1.1" in optimized(svg, Options(places = 1)))
        assertTrue("\n  <path" in optimized(svg, Options(isPretty = true)))
        assertThrows(XmlProblem::class.java) { optimized("<svg><g></svg") }
        assertThrows(SvgOptimizer.NoSvg::class.java) { optimized("<html/>") }
    }

    @Test fun writesPathsShort() {
        fun short(path: String, isPlain: Boolean = true) = SvgPath.write(SvgPath.read(path)!!, 3, isPlain, false)
        assertEquals("M0 0H10V10H0z", short("M 0,0 L 10,0 L 10,10 L 0,10 L 0,0 Z"))
        assertEquals("M10 10l5 5-2 3", short("M10 10 L15 15 L13 18"))
        assertEquals("M.5-.5.25 3", short("M0.500 -0.500 L0.25 3.0"))
        assertEquals("M0 0A5 5 0 1 0 10 0", short("M0 0a5 5 0 1010 0"))
        assertEquals("M0 0C1 2 3 4 5 6s7 8 9 10", short("M0 0C1 2 3 4 5 6C7 8 12 14 14 16"))
        assertEquals("M0 0H9", short("M0 0C3 0 6 0 9 0"))
        assertNull(SvgPath.read("M0 0 L 5"))
        assertNull(SvgPath.read("L5 5"))
        assertEquals("M1 1H1", short("M1 1h0", false))
        // Rounding each step on its own would end a third too far.
        val many = short("M0 0" + "l0.0004 0.3".repeat(1000), false)
        assertEquals(0.4, SvgPath.read(many)!!.last().x, 0.001)
    }

    @Test fun keepsWhatCouldBeSeen() {
        assertEquals("<path d=\"M1 1H9V3H1z\"/>", inside("<rect x=\"1\" y=\"1\" width=\"8\" height=\"2\"/>"))
        assertEquals("<rect width=\"8\" height=\"2\" rx=\"1\"/>", inside("<rect x=\"0\" width=\"8\" height=\"2\" rx=\"1\"/>"))
        assertEquals("<circle cx=\"5\" cy=\"5\" r=\"4\" fill=\"red\"/>", inside("<ellipse cx=\"5\" cy=\"5\" rx=\"4\" ry=\"4\" fill=\"#ff0000\"/>"))
        // Black on a group that is red is no default.
        assertTrue("#000" in inside("<g fill=\"red\"><path d=\"M0 0h5v5z\" fill=\"#000\"/><path d=\"M5 5h5v5z\"/></g>"))
        // A style sheet can find anything by its name or place.
        for (kept in listOf("<ellipse", "id=\"dot\"", "<g>")) assertTrue(kept, kept in inside("<style>#dot{fill:red} g>ellipse{stroke:blue}</style><g><ellipse id=\"dot\" cx=\"5\" cy=\"5\" rx=\"4\" ry=\"4\"/></g>"))
        // A dot is a line without a length and with round ends.
        assertTrue("M5 5" in inside("<path d=\"M5 5L5 5\" stroke=\"red\" stroke-width=\"3\" stroke-linecap=\"round\"/>"))
        // Names in use get shorter, and links follow.
        val linked = inside("<defs><linearGradient id=\"myGradient\"><stop stop-color=\"#ff0000\"/></linearGradient></defs><circle r=\"5\" fill=\"url( '#myGradient' )\"/>")
        assertTrue(linked, "id=\"a\"" in linked && "url(#a)" in linked)
        assertTrue("translate" !in inside("<g transform=\"translate(0,0)\"><circle r=\"5\"/></g>"))
        assertEquals("<circle r=\"5\" transform=\"translate(3 4)\"/>", inside("<g transform=\"translate(1 2)\"><circle r=\"5\" transform=\"translate(2,2)\"/></g>"))
        assertTrue("<tspan>a</tspan> <tspan>b</tspan>" in inside("<text><tspan>a</tspan> <tspan>b</tspan></text>", Options(isPretty = true)))
        assertFalse("script" in inside("<script>alert(1)</script><circle r=\"5\" onclick=\"go()\"/>", Options(SvgOptimizer.DEFAULTS + Step.SCRIPTS)))
    }

    @Test fun writesDataAddresses() {
        assertEquals("data:image/svg+xml,%3Csvg xmlns='x' fill='%23fff'/%3E", SvgOptimizer.address("<svg xmlns=\"x\"\n  fill=\"#fff\"/>"))
        assertEquals("data:image/svg+xml,%3Ca b=%22it's%22/%3E", SvgOptimizer.address("<a b=\"it's\"/>"))
        assertEquals("data:image/svg+xml;base64,PGEvPg==", SvgOptimizer.base64Address("<a/>"))
    }
}
