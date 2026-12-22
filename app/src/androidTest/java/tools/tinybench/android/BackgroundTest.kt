package tools.tinybench.android

import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.BackgroundRemover
import tools.tinybench.android.core.ImageProblem

class BackgroundTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val portrait = InstrumentationRegistry.getInstrumentation().context.assets.open("portrait.jpg").use { BitmapFactory.decodeStream(it) }

    @Test fun cutsOutAPerson() = BackgroundRemover(context).use { remover ->
        val made = remover.remove(portrait, null)
        assertEquals(portrait.width to portrait.height, made.width to made.height)
        fun alpha(x: Int, y: Int) = Color.alpha(made.getPixel(x, y))
        // The face, the chest, and an arm.
        for ((x, y) in listOf(620 to 420, 560 to 950, 250 to 1150)) assertEquals("$x, $y", 255, alpha(x, y))
        for ((x, y) in listOf(30 to 30, 1170 to 30, 100 to 500, 1100 to 400)) assertEquals("$x, $y", 0, alpha(x, y))
        assertEquals(portrait.getPixel(620, 420), made.getPixel(620, 420))
    }

    @Test fun putsAColorBehindIt() = BackgroundRemover(context).use { remover ->
        val made = remover.remove(portrait, Color.WHITE)
        assertEquals(Color.WHITE, made.getPixel(30, 30))
        assertEquals(portrait.getPixel(620, 420), made.getPixel(620, 420))
        // The same one can do more photos.
        assertEquals(Color.BLACK, remover.remove(portrait, Color.BLACK).getPixel(30, 30))
    }

    @Test fun saysWhenNothingStandsOut() {
        val plain = createBitmap(600, 400).apply { eraseColor(Color.rgb(120, 140, 160)) }
        val problem = assertThrows(ImageProblem::class.java) { BackgroundRemover(context).use { it.remove(plain, null) } }
        assertEquals(ImageProblem.Kind.NO_SUBJECT, problem.kind)
        assertTrue(BackgroundRemover(context).use { it.remove(portrait, null) }.hasAlpha())
    }
}
