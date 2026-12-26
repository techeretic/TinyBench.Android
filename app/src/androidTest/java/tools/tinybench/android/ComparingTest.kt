package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.job.Comparing

@RunWith(AndroidJUnit4::class)
class ComparingTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "compare-test").apply { mkdirs() }
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var problem: ImageProblem? = null

    @After fun clean() { scope.cancel(); folder.deleteRecursively() }

    private fun flat(name: String, w: Int, h: Int, color: String, box: Boolean = false) = File(folder, name).let { file ->
        val picture = createBitmap(w, h)
        Canvas(picture).apply {
            drawColor(Color.parseColor(color))
            if (box) drawRect(50f, 60f, 150f, 110f, Paint().apply { this.color = Color.RED })
        }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Comparing.Shot(file, name, w, h)
    }

    private fun compared(first: Comparing.Shot, second: Comparing.Shot, change: Comparing.() -> Unit = {}): Comparing = runBlocking {
        withContext(Dispatchers.Main) {
            Comparing(scope, first, second) { problem = it }.also { now ->
                now.change()
                withTimeout(30_000) { while (problem == null && (now.found == null || now.ssim == null)) delay(20) }
            }
        }
    }

    @Test fun countsARedBox() {
        val now = compared(flat("a.png", 400, 300, "#2050a0"), flat("b.png", 400, 300, "#2050a0", box = true))
        assertEquals(5000, now.found!!.difference.differing)
        val both = Comparing.sideBySide(now.framed!!, "a.png", "b.png")
        assertEquals(808 to 348, both.width to both.height)
    }

    @Test fun linesUpDifferentSizesTwoWays() {
        val wide = flat("a.png", 400, 300, "#336699")
        val narrow = flat("b.png", 300, 300, "#336699")
        assertEquals(0, compared(wide, narrow).found!!.difference.differing)
        val atCorner = compared(wide, narrow) { align(Comparing.Alignment.TOP_LEFT) }
        assertEquals(30_000, atCorner.found!!.difference.differing)
        assertEquals("b.png", compared(wide, narrow) { swap() }.first.name)
    }

    @Test fun bigPhotosAreMadeSmallerAndDontTakeForever() {
        val (a, b) = flat("a.png", 6000, 4000, "#336699") to flat("b.png", 6000, 4000, "#336699", box = true)
        val start = System.nanoTime()
        val now = compared(a, b)
        val seconds = (System.nanoTime() - start) / 1e9
        assertEquals(null, problem)
        assertTrue(now.framed!!.isSmaller && now.framed!!.first.width * now.framed!!.first.height in 8_200_000..Comparing.MOST)
        assertTrue(now.found!!.difference.differing > 1000)
        println("compared 24 megapixels in $seconds s")
        assertTrue("$seconds s", seconds < 25)
    }

    @Test fun saysWhenAPhotoCantBeRead() {
        val broken = File(folder, "c.png").apply { writeText("no") }
        compared(flat("a.png", 40, 30, "#336699"), Comparing.Shot(broken, "c.png", 40, 30))
        assertEquals(ImageProblem.Kind.UNREADABLE, problem!!.kind)
    }
}
