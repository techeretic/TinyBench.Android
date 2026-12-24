package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.Adjustment
import tools.tinybench.android.core.ColorTable
import tools.tinybench.android.core.NoiseMix
import tools.tinybench.android.core.PhotoEdit
import tools.tinybench.android.core.PhotoLook

class PhotoEditTest {
    @Test fun looksAreAllDifferentAndInRange() {
        assertEquals(12, PhotoLook.entries.map { it.edit }.toSet().size)
        for (look in PhotoLook.entries) for ((what, value) in look.edit.values) assertTrue("${look.name} $what", value in what.least..100 && value != 0)
        assertEquals(mapOf(Adjustment.TEMPERATURE to 30, Adjustment.TINT to 5, Adjustment.VIBRANCE to 10, Adjustment.SHADOWS to 8), PhotoLook.WARM.edit.values)
    }

    @Test fun writesAndReadsChanges() {
        val edit = PhotoEdit().with(Adjustment.GRAIN, 40).with(Adjustment.EXPOSURE, -20).with(Adjustment.TINT, 5).with(Adjustment.TINT, 0)
        assertEquals("EXPOSURE=-20 GRAIN=40", edit.written())
        assertEquals(edit, PhotoEdit.read(edit.written()))
        assertEquals(PhotoEdit().with(Adjustment.CONTRAST, 100), PhotoEdit.read("CONTRAST=900 GLITTER=3 TINT=much"))
        assertEquals(0, PhotoEdit().with(Adjustment.SHARPNESS, -30)[Adjustment.SHARPNESS])
    }

    @Test fun readsColorTables() {
        val inverted = (0..7).joinToString("\n") { "${2 - 2 * (it and 1)} ${2 - (it and 2)} ${2 - (it shr 2) * 2}" }
        val table = ColorTable.read("# comment\nTITLE \"x\"\nLUT_3D_SIZE 2\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 2 2 2\n$inverted\n".lineSequence(), "invert")
        assertEquals(2, table.size)
        assertEquals(listOf(1f, 1f, 1f, 1f, 0f, 1f, 1f, 1f), table.colors.take(8))
        assertEquals(listOf(0f, 0f, 0f, 1f), table.colors.takeLast(4))
    }

    @Test fun saysWhatIsWrongWithAColorTable() {
        fun wrong(text: String) = assertThrows(ColorTable.Problem::class.java) { ColorTable.read(text.lineSequence(), "") }.text
        assertEquals(R.string.table_broken, wrong("LUT_3D_SIZE 3\n0 0 0\n"))
        assertEquals(R.string.table_broken, wrong("LUT_3D_SIZE 2\n" + "0 0 0\n".repeat(9)))
        assertEquals(R.string.table_broken, wrong("LUT_3D_SIZE 2\n" + "0 0\n".repeat(8)))
        assertEquals(R.string.table_1d, wrong("LUT_1D_SIZE 16\n0 0 0\n"))
        for (text in listOf("hello", "", "LUT_3D_SIZE 900\n0 0 0", "0 0 0")) assertEquals(R.string.table_no_size, wrong(text))
    }

    @Test fun noiseStrengthFollowsTheIso() {
        assertEquals(NoiseMix(60, 80, 30), NoiseMix.forIso(null))
        val some = listOf(100, 800, 6400).map { NoiseMix.forIso(it) }
        assertEquals(some.map { it.grain }.sorted(), some.map { it.grain })
        assertEquals(3, some.map { it.grain }.toSet().size)
        assertTrue(some.all { it.color >= it.grain })
        assertEquals(NoiseMix(90, 100, 25), NoiseMix.forIso(102_400))
    }
}
