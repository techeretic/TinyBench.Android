package tools.tinybench.android

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.PhotoCrop
import tools.tinybench.android.core.PhotoCrop.Corner
import tools.tinybench.android.core.PhotoShape
import tools.tinybench.android.core.PhotoTurn
import tools.tinybench.android.core.PixelArea

class CropTest {
    private val whole = PhotoCrop(1200, 800)

    @Test fun startsWithTheLargestAreaOfAShape() {
        assertTrue(whole.isWhole)
        assertFalse(whole.isChanged)
        assertEquals(PixelArea(200, 0, 800, 800), whole.shaped(PhotoShape.SQUARE).area)
        assertEquals(PixelArea(0, 63, 1200, 675), whole.shaped(PhotoShape.WIDE).area)
        assertEquals(PixelArea(0, 200, 800, 800), whole.turned(PhotoTurn(90)).shaped(PhotoShape.SQUARE).area)
    }

    @Test fun aCornerGoesWhereItIsPulledAndTheOppositeOneStays() {
        assertEquals(PixelArea(100, 50, 1100, 750), whole.pulled(Corner.TOP_LEFT, 100.0, 50.0).area)
        assertEquals(PixelArea(0, 0, 700, 300), whole.pulled(Corner.BOTTOM_RIGHT, 700.0, 300.0).area)
        assertEquals(PixelArea(0, 0, 1200, 800), whole.pulled(Corner.BOTTOM_RIGHT, 5000.0, 5000.0).area)
        assertEquals(PixelArea(1192, 792, 8, 8), whole.pulled(Corner.TOP_LEFT, 5000.0, 5000.0).area)
    }

    @Test fun movesWithoutLeavingThePhoto() {
        val small = whole.pulled(Corner.BOTTOM_RIGHT, 300.0, 200.0)
        assertEquals(PixelArea(50, 60, 300, 200), small.moved(50.0, 60.0).area)
        assertEquals(PixelArea(900, 0, 300, 200), small.moved(9999.0, -9999.0).area)
    }

    @Test fun mirrorsWhatIsSeen() {
        assertEquals(PhotoTurn(0, mirrorsAcross = true), PhotoTurn().mirrored(across = true))
        assertEquals(PhotoTurn(90, mirrorsDown = true), PhotoTurn(90).mirrored(across = true))
        assertEquals(PhotoTurn(), PhotoTurn().right().right().left().left())
    }

    /** Whatever someone does, the area stays inside, keeps its shape, and is something. */
    @Test fun staysInsideWhateverHappens() {
        for (seed in 1..60) for ((w, h) in listOf(1200 to 800, 3 to 2000, 1 to 1, 4000 to 9)) {
            val random = Random(seed)
            var crop = PhotoCrop(w, h)
            repeat(1000) { step ->
                fun far(size: Int) = random.nextDouble(-0.5, 1.5) * size
                crop = when (random.nextInt(7)) {
                    0 -> crop.shaped(PhotoShape.entries.random(random))
                    1 -> crop.turned(crop.turn.right())
                    2 -> crop.turned(crop.turn.mirrored(random.nextBoolean()))
                    3 -> crop.moved(far(w), far(h))
                    4 -> crop.scaled(random.nextDouble(0.3, 3.0))
                    else -> crop.pulled(Corner.entries.random(random), far(crop.width), far(crop.height))
                }
                val area = crop.area
                assertTrue("$seed $step $crop", area.x >= 0 && area.y >= 0 && area.width >= 1 && area.height >= 1 && area.right <= crop.width && area.bottom <= crop.height)
                crop.source.let { assertTrue("$seed $step $crop $it", it.x >= 0 && it.y >= 0 && it.right <= w && it.bottom <= h) }
                val ratio = crop.shape.ratio
                if (ratio != null && w == 1200) assertTrue("$seed $step $crop", abs(area.width - area.height * ratio) <= 1 + ratio)
            }
        }
    }
}
