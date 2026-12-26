package tools.tinybench.android

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.Collage
import tools.tinybench.android.core.Collage.Cell
import tools.tinybench.android.core.Collage.Layout
import tools.tinybench.android.core.Collage.Look
import tools.tinybench.android.core.ImageResizer.Size

/** The website's own cases. */
class CollageTest {
    @Test fun everyLayoutFillsTheFrameWithoutOverlap() {
        for (count in 2..Collage.MOST) for (layout in Layout.fitting(count)) for (frame in listOf(1.0, 0.8, 9 / 16.0, 16 / 9.0)) {
            val cells = layout.cells(List(count) { listOf(1.5, 0.67, 1.0, 1.78)[it % 4] }, frame)
            assertEquals("$layout $count", count, cells.size)
            assertEquals("$layout $count", 1.0, cells.sumOf { it.width * it.height }, 1e-9)
            for (cell in cells) assertTrue("$layout $count $cell", cell.x >= -1e-9 && cell.y >= -1e-9 && cell.right <= 1 + 1e-9 && cell.bottom <= 1 + 1e-9)
            for (a in cells.indices) for (b in 0 until a) {
                val across = min(cells[a].right, cells[b].right) - max(cells[a].x, cells[b].x)
                val down = min(cells[a].bottom, cells[b].bottom) - max(cells[a].y, cells[b].y)
                assertTrue("$layout $count $a $b", across < 1e-9 || down < 1e-9)
            }
        }
    }

    @Test fun offersTheLayoutsForThatManyPhotos() {
        assertEquals(listOf(Layout.COLUMNS_3, Layout.ROWS_3, Layout.LEFT_3, Layout.TOP_3, Layout.GRID, Layout.MOSAIC, Layout.ACROSS, Layout.DOWN), Layout.fitting(3))
    }

    @Test fun aMosaicSuitsTheFrame() {
        val photos = List(4) { 1.5 }
        assertEquals(1, Collage.mosaic(photos, 6.0).map { it.y }.toSet().size)
        assertTrue(Collage.mosaic(photos, 0.5).map { it.y }.toSet().size > 2)
    }

    @Test fun gapsAreTheSameBetweenAndAround() {
        assertEquals(listOf(Cell(10.0, 10.0, 35.0, 30.0), Cell(55.0, 10.0, 35.0, 30.0)), Collage.place(listOf(Cell(0.0, 0.0, 0.5, 1.0), Cell(0.5, 0.0, 0.5, 1.0)), 100.0, 50.0, 10.0))
    }

    @Test fun zoomsAndMovesWithoutShowingAnEdge() {
        assertEquals(Cell(100.0, 0.0, 200.0, 200.0), Look().part(400, 200, 100.0, 100.0))
        assertEquals(Cell(0.0, 100.0, 100.0, 100.0), Look(2.0, -1.0, 1.0).part(400, 200, 100.0, 100.0))
        val cell = Cell(0.0, 0.0, 100.0, 100.0)
        assertEquals(-1.0, Look().moved(400, 200, cell, 100.0, 0.0).across, 0.0)
        assertEquals(0.0, Look().moved(400, 200, cell, 0.0, 50.0).down, 0.0)
        assertTrue(abs(Look().zoomed(9.0).zoom - 4) < 1e-9)
    }

    @Test fun sizes() {
        assertEquals(Size(2304, 4096), Collage.Shape.STORY.size(4096))
        assertEquals(Size(1152, 2048), Collage.Shape.STORY.size(2048))
        assertEquals(Size(1080, 608), Collage.Shape.WIDE.size(1080))
    }
}
