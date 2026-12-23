package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.ImageResizer.Size
import tools.tinybench.android.core.ImageTiles
import tools.tinybench.android.core.ImageTiles.Frames
import tools.tinybench.android.core.ImageTiles.Span
import tools.tinybench.android.core.ImageTiles.Tile
import tools.tinybench.android.core.PixelArea

/** The website's own cases, and some more. */
class TilesTest {
    @Test fun dividesALength() {
        assertEquals(listOf(Span(0, 3), Span(3, 4), Span(7, 3)), ImageTiles.spans(10, 3))
        assertEquals(listOf(Span(0, 45), Span(55, 45)), ImageTiles.spans(100, 2, 10))
        assertEquals(emptyList<Span>(), ImageTiles.spans(5, 3, 2))
        assertEquals(emptyList<Span>(), ImageTiles.spans(5, 20, 2000))
    }

    @Test fun aGridCoversEveryPixelOnce() {
        val grid = ImageTiles.grid(4000, 4000, 3, 3)
        assertEquals(16_000_000, grid.sumOf { it.area.width * it.area.height })
        assertEquals(listOf(0, 1333, 2667, 0, 1333, 2667, 0, 1333, 2667), grid.map { it.area.x })
        for ((w, h) in listOf(7 to 5, 101 to 33, 20 to 20)) for (rows in 1..5) for (columns in 1..7) {
            val seen = IntArray(w * h)
            for (tile in ImageTiles.grid(w, h, rows, columns)) for (y in tile.area.y until tile.area.bottom) for (x in tile.area.x until tile.area.right) seen[y * w + x]++
            assertTrue("$w $h $rows $columns", seen.all { it == 1 })
        }
    }

    @Test fun findsFrames() {
        assertEquals(listOf(5, 37, 69), ImageTiles.frames(100, 50, Frames(30, 50, left = 5, across = 2)).map { it.area.x })
        assertEquals(emptyList<Tile>(), ImageTiles.frames(100, 50, Frames(101, 50)))
        assertEquals(emptyList<Tile>(), ImageTiles.frames(100, 50, Frames(10, 10, left = 10_000)))
        assertEquals(ImageTiles.MOST + 1, ImageTiles.frames(5000, 5000, Frames(1, 1)).size)
    }

    @Test fun namesSortInOrder() {
        val grid = ImageTiles.grid(100, 100, 10, 3)
        assertEquals("part 04", ImageTiles.name(grid[3], 4, grid, false))
        assertEquals("row 10, column 3", ImageTiles.name(grid.last(), 30, grid, true))
        val names = grid.mapIndexed { index, tile -> ImageTiles.name(tile, index + 1, grid, true) }
        assertEquals(names, names.sorted())
    }

    @Test fun joinsInARowOrAColumn() {
        val sizes = listOf(Size(800, 400), Size(400, 400))
        assertEquals(ImageTiles.Joined(1210, 400, listOf(PixelArea(0, 0, 800, 400), PixelArea(810, 0, 400, 400))), ImageTiles.join(sizes, false, false, 10))
        assertEquals(ImageTiles.Joined(800, 1200, listOf(PixelArea(0, 0, 800, 400), PixelArea(0, 400, 800, 800))), ImageTiles.join(sizes, true, false, 0))
        assertEquals(PixelArea(200, 400, 400, 200), ImageTiles.join(listOf(Size(800, 400), Size(400, 200)), true, true, 0).places[1])
        val large = ImageTiles.join(listOf(Size(4000, 4000), Size(4000, 4000)), true, false, 0)
        assertTrue(large.madeWidth * large.madeHeight in 15_900_000..ImageTiles.MOST_PIXELS)
    }
}
