package tools.tinybench.android

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.ColorCode
import tools.tinybench.android.core.MainColors

class ColorTest {
    @Test fun writesCodes() {
        assertEquals("#ff4d2e", ColorCode.hex(0xFF4D2E))
        assertEquals("#00000a", ColorCode.hex(0xFF00000A.toInt()))
        assertEquals("rgb(255, 77, 46)", ColorCode.rgb(0xFF4D2E))
        val known = mapOf(0xFF0000 to "hsl(0, 100%, 50%)", 0x00FF00 to "hsl(120, 100%, 50%)", 0x0000FF to "hsl(240, 100%, 50%)", 0x808080 to "hsl(0, 0%, 50%)", 0x4F46E5 to "hsl(243, 75%, 59%)", 0xFF0080 to "hsl(330, 100%, 50%)", 0xFFFFFF to "hsl(0, 0%, 100%)")
        for ((color, words) in known) assertEquals(words, ColorCode.hsl(color))
    }

    @Test fun findsHowMuchThereIsOfEachColor() {
        val pixels = (List(600) { 0xFFCC0000.toInt() } + List(300) { 0xFF00CC00.toInt() } + List(100) { 0xFF0000CC.toInt() } + List(500) { 0x00FFFFFF }).shuffled(Random(1)).toIntArray()
        assertEquals(listOf("#cc0000" to 0.6, "#00cc00" to 0.3, "#0000cc" to 0.1), MainColors.of(pixels, 6).map { ColorCode.hex(it.color) to it.share })
    }

    @Test fun sharesAddUp() {
        val random = Random(7)
        val pixels = IntArray(20_000) { random.nextInt() or (0xFF shl 24) }
        for (count in listOf(3, 6, 10)) MainColors.of(pixels, count).let { found ->
            assertEquals(count, found.size)
            assertEquals(1.0, found.sumOf { it.share }, 1e-9)
            assertEquals(found.map { it.share }.sortedDescending(), found.map { it.share })
        }
        assertEquals(1, MainColors.of(IntArray(9) { -1 }, 6).size)
        assertEquals(emptyList<MainColors.Found>(), MainColors.of(IntArray(9), 6))
    }

    @Test fun writesThemDown() {
        val found = listOf(MainColors.Found(0xCC0000, 0.75), MainColors.Found(0x0000CC, 0.25))
        assertEquals(":root {\n  --color-1: #cc0000;\n  --color-2: #0000cc;\n}\n", MainColors.css(found))
        assertEquals("[\n  { \"hex\": \"#cc0000\", \"rgb\": [204, 0, 0], \"share\": 0.75 },\n  { \"hex\": \"#0000cc\", \"rgb\": [0, 0, 204], \"share\": 0.25 }\n]\n", MainColors.json(found))
    }
}
