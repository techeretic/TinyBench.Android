package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Test
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.ImageResizer.Size
import tools.tinybench.android.core.Resizing

class ResizeTest {
    private fun size(how: Resizing, wide: Int = 0, tall: Int = 0, percent: Int = 0, enlarges: Boolean = false) = ImageResizer.target(800, 600, how, wide, tall, percent, enlarges)

    @Test fun sizesAsOnTheSite() {
        assertEquals(Size(400, 300), size(Resizing.WIDTH, wide = 400))
        assertEquals(Size(200, 150), size(Resizing.HEIGHT, tall = 150))
        assertEquals(Size(133, 100), size(Resizing.FIT, wide = 400, tall = 100))
        assertEquals(Size(200, 150), size(Resizing.PERCENT, percent = 25))
        assertEquals(Size(50, 700), size(Resizing.STRETCH, wide = 50, tall = 700))
        assertEquals(Size(1, 1), ImageResizer.target(3000, 2, Resizing.WIDTH, 1, 0, 0, false))
    }

    @Test fun smallOnesGrowOnlyIfAllowed() {
        assertEquals(Size(800, 600), size(Resizing.WIDTH, wide = 1600))
        assertEquals(Size(1600, 1200), size(Resizing.WIDTH, wide = 1600, enlarges = true))
        assertEquals(Size(1600, 1200), size(Resizing.PERCENT, percent = 200, enlarges = true))
        assertEquals(Size(1600, 100), size(Resizing.STRETCH, wide = 1600, tall = 100))
    }

    @Test fun formatsStayIfTheyCan() {
        assertEquals(ImageFormat.PNG, ImageResizer.sameFormat("image/png") { error("not needed") })
        assertEquals(ImageFormat.JPEG, ImageResizer.sameFormat("image/heif") { false })
        assertEquals(ImageFormat.PNG, ImageResizer.sameFormat("image/gif") { true })
    }
}
