package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.PageArrangement
import tools.tinybench.android.core.PageRanges
import tools.tinybench.android.core.PdfSummary
import tools.tinybench.android.core.RangeProblem
import tools.tinybench.android.core.SplitWay
import tools.tinybench.android.core.TurnWhich

/** Ported from the iOS app's PDFSplitterTests, PDFRotatorTests and PageArrangementTests. */
class PagesTest {
    @Test fun `reads ranges the way people type them`() {
        assertEquals(listOf(1..3, 5..5, 8..10), PageRanges.parse("1-3, 5, 8-10", 10))
        assertEquals(listOf(8..9, 1..2), PageRanges.parse(" 8 - ,-2,", 9))
        assertEquals(listOf(1..2, 3..4), PageRanges.parse("1–2; 3—4", 4))
        assertEquals(listOf(2..2, 2..2), PageRanges.parse("2, 2", 4))
    }

    @Test fun `says what is wrong with a range`() = mapOf(
        "" to RangeProblem.NothingTyped, " , " to RangeProblem.NothingTyped,
        "1-3, x" to RangeProblem.NotARange("x"), "-" to RangeProblem.NotARange("-"), "1-2-3" to RangeProblem.NotARange("1-2-3"),
        "1 2" to RangeProblem.NotARange("1 2"), "5-3" to RangeProblem.Backwards(5, 3), "0" to RangeProblem.NoSuchPage("0", 6),
        "4-12" to RangeProblem.NoSuchPage("12", 6), "7-" to RangeProblem.NoSuchPage("7", 6),
        "99999999999999999999" to RangeProblem.NoSuchPage("99999999999999999999", 6),
    ).forEach { (typed, problem) -> assertEquals(problem, assertThrows(RangeProblem::class.java) { PageRanges.parse(typed, 6) }) }

    @Test fun `divides pages every way`() {
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), SplitWay.EveryPage.parts(3))
        assertEquals(listOf(listOf(1, 2), listOf(3, 4), listOf(5)), SplitWay.Every(2).parts(5))
        assertEquals(listOf(listOf(1, 2)), SplitWay.Every(9).parts(2))
        assertEquals(listOf(listOf(4, 5), listOf(1)), SplitWay.Ranges("4-5, 1", false).parts(5))
        assertEquals(listOf(listOf(4, 5, 1)), SplitWay.Ranges("4-5, 1", true).parts(5))
    }

    @Test fun `chooses pages to turn`() {
        val summary = PdfSummary(6, 0, listOf(2, 5))
        assertEquals((1..6).toList(), TurnWhich.All.pages(summary))
        assertEquals(listOf(2, 5), TurnWhich.Sideways.pages(summary))
        assertEquals("twice is still one turn", listOf(1, 5, 6), TurnWhich.Chosen("5-, 1, 5").pages(summary))
    }

    @Test fun `names files by their pages`() {
        assertEquals("page 7", FileName.pages(listOf(7), 9))
        assertEquals("pages 001-003", FileName.pages(listOf(1, 2, 3), 120))
        assertEquals("selected pages", FileName.pages(listOf(4, 5, 1), 9))
    }

    private val PageArrangement.order get() = pages.map { it.number }

    @Test fun `selects, turns, deletes and undoes`() {
        var pages = PageArrangement(4).toggle(2).toggle(4).toggle(9)
        assertFalse(pages.canUndo)
        assertEquals(setOf(2, 4), pages.selection)
        pages = pages.turn(pages.selection).turn(pages.selection).turn(setOf(1), -90)
        assertEquals(listOf(270, 180, 0, 180), pages.pages.map { it.turn })
        pages = pages.delete(pages.selection)
        assertEquals(listOf(1, 3), pages.order)
        assertTrue(pages.selection.isEmpty())
        pages = pages.undo()
        assertEquals(listOf(1, 2, 3, 4), pages.order)
        assertEquals("ready to try something else with the same pages", setOf(2, 4), pages.selection)
        repeat(3) { pages = pages.undo() }
        assertTrue(pages.pages.all { it.turn == 0 })
        assertFalse(pages.canUndo)
    }

    @Test fun `the last page stays`() {
        var pages = PageArrangement(2).selectAll(true)
        assertTrue(pages.isAllSelected)
        assertFalse(pages.canDelete(pages.selection))
        assertEquals(listOf(1, 2), pages.delete(pages.selection).order)
        pages = pages.delete(setOf(1))
        assertFalse(pages.canDelete(setOf(2)))
        assertFalse(pages.canDelete(emptySet()))
    }

    @Test fun `moves without dragging`() {
        var pages = PageArrangement(5).move(setOf(1, 2, 4), -1)
        assertEquals("the first two are there already", listOf(1, 2, 4, 3, 5), pages.order)
        pages = pages.move(setOf(4, 3), 1)
        assertEquals(listOf(1, 2, 5, 4, 3), pages.order)
        pages = pages.moveToEnd(setOf(1, 5))
        assertEquals(listOf(2, 4, 3, 1, 5), pages.order)
        pages = pages.moveToStart(setOf(3, 5))
        assertEquals(listOf(3, 5, 2, 4, 1), pages.order)
        repeat(4) { pages = pages.undo() }
        assertEquals(listOf(1, 2, 3, 4, 5), pages.order)
        assertFalse("nothing happened, so there is nothing to undo", pages.move(setOf(1), -1).canUndo)
    }

    @Test fun `dropping a selected page takes the others along`() {
        assertEquals(listOf(1, 5, 2, 3, 4, 6), PageArrangement(6).drop(5, 1).order)
        val pages = PageArrangement(6).toggle(1).toggle(2).toggle(5)
        assertEquals(listOf(3, 1, 2, 5, 4, 6), pages.drop(5, 3).order)
        assertEquals(listOf(3, 4, 6, 1, 2, 5), pages.drop(1, 5).order)
        assertEquals("each drop is one step", (1..6).toList(), pages.drop(1, 5).undo().order)
    }
}
