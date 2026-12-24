package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.BoxShadow
import tools.tinybench.android.core.ShadowPicture
import tools.tinybench.android.core.data.SvgOptimizer
import tools.tinybench.android.desk.Block
import tools.tinybench.android.desk.Field
import tools.tinybench.android.desk.GradientMaker
import tools.tinybench.android.desk.ShadowMaker
import tools.tinybench.android.job.ToolKind

/** The design tools. */
@RunWith(AndroidJUnit4::class)
class DesignDeskTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val job get() = model.desk!!

    @After fun close() { screen.runOnUiThread { model.closeJob() }; screen.waitForIdle() }

    private fun open(kind: ToolKind, text: String = "") { screen.runOnUiThread { model.open(kind, emptyList(), text) }; settle() }
    private fun settle() = screen.waitUntil(60_000) { screen.runOnIdle { job.isSettled } }
    private fun change(work: () -> Unit) { work(); settle() }
    private fun type(tag: String, text: String) = change { screen.onNodeWithTag(tag).performScrollTo().performTextReplacement(text) }
    /** Not by a place on the screen: after typing, the keyboard can still be on its way, and moves the button from under a tap. */
    private fun tap(tag: String) = change { screen.onNode(hasClickAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) }
    @Suppress("UNCHECKED_CAST")
    private fun <T> set(id: String, value: T) = change { screen.runOnUiThread { job.set((job.desk.parts(job.answers) + job.desk.options(job.answers)).first { (it as? Field<*>)?.id == id } as Field<T>, value) } }
    private fun rows() = job.made.blocks.filterIsInstance<Block.Rows>().flatMap { it.rows }.associate { it.id to it.value }
    private fun says(tag: String) = screen.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()

    @Test fun convertsColors() {
        open(ToolKind.COLORS)
        assertEquals("rgb(79, 70, 229)", rows()["rgb"])
        type("color", "tomato")
        assertEquals("#ff6347", rows()["hex"])
        tap("tint-0")
        assertNotEquals("#ff6347", rows()["hex"])
        type("color", "tomatoe")
        says("trouble")
        tap("color-pick")
        change { screen.onNodeWithTag("color-code").performTextReplacement("00FF00") }
        assertEquals("rgb(0, 255, 0)", rows()["rgb"])
    }

    @Test fun checksContrast() {
        open(ToolKind.CONTRAST)
        assertEquals(setOf("Pass"), rows().values.toSet())
        type("text-color", "#777")
        type("background-color", "white")
        // 4.478 is not enough, however it is rounded.
        assertEquals("4.47:1", job.made.fact)
        assertEquals("Fail", rows()["aa"]); assertEquals("Pass", rows()["aa-large"])
        tap("swap")
        assertEquals("4.47:1", job.made.fact)
        type("text-color", "nothing")
        says("trouble")
    }

    @Test fun makesPalettes() {
        open(ToolKind.PALETTE)
        assertTrue(job.made.words!!.startsWith(":root {\n  --brand-50"))
        val first = job.made.words
        tap("random")
        assertNotEquals(first, job.made.words)
        set("format", true); set("name", "sea")
        assertTrue(job.made.words!!.startsWith("colors: {\n  \"sea\""))
        tap("scale-1")
        screen.onNodeWithTag("copy-step-500").performScrollTo().performClick()
    }

    @Test fun makesGradients() {
        open(ToolKind.GRADIENT)
        assertEquals("background: linear-gradient(135deg, #4f46e5 0%, #db2777 100%);", job.made.words)
        tap("add-stop")
        assertEquals(3, job.answers[GradientMaker.Stops].all.size)
        change { screen.onNodeWithTag("stops-bar").performScrollTo().performTouchInput { swipe(Offset(width * 0.5f, centerY), Offset(width * 0.8f, centerY)) } }
        assertEquals(80, job.answers[GradientMaker.Stops].current.second)
        tap("remove-stop")
        screen.onNodeWithTag("remove-stop").assertIsNotEnabled()
        tap("reverse")
        assertEquals("background: linear-gradient(135deg, #db2777 0%, #4f46e5 100%);", job.made.words)
    }

    @Test fun makesShadows() {
        open(ToolKind.SHADOW)
        assertEquals(3, job.answers[ShadowMaker.Layers].all.size)
        tap("layer-1"); tap("remove-layer"); tap("add-layer")
        assertEquals("box-shadow: 0px 2px 4px 0px rgb(0 0 0 / 0.04),\n    0px 24px 48px -12px rgb(0 0 0 / 0.14),\n    0px 4px 8px 0px rgb(0 0 0 / 0.04);", job.made.words)
    }

    /** As a browser has them: outside, inside, and under the box. */
    @Test fun drawsShadows() {
        val white = Color.WHITE
        fun at(picture: Bitmap, x: Int, y: Int) = Color.red(picture[x, y])
        val sharp = ShadowPicture.draw(listOf(BoxShadow(20, 10, 0, 0, 1.0)), white, white, 0, 1f)
        assertEquals(listOf(255, 255, 0, 255), listOf(at(sharp, 160, 140), at(sharp, 60, 100), at(sharp, 260, 140), at(sharp, 275, 140)))
        val inside = ShadowPicture.draw(listOf(BoxShadow(0, 10, 0, 0, 1.0, isInset = true)), white, white, 0, 1f)
        assertEquals(listOf(255, 0, 255, 255), listOf(at(inside, 160, 75), at(inside, 160, 85), at(inside, 160, 95), at(inside, 160, 195)))
        val soft = ShadowPicture.draw(listOf(BoxShadow(0, 0, 40, 0, 1.0)), white, white, 0, 1f)
        // Half as dark at the edge, and nothing one blur further.
        assertTrue("${at(soft, 68, 140)}", at(soft, 68, 140) in 105..150)
        assertTrue(at(soft, 25, 140) > 245)
    }

    @Test fun optimizesSvg() {
        open(ToolKind.SVG)
        tap("sample")
        assertTrue(job.made.words!!.startsWith("<svg"))
        says("svg-After")
        for (name in listOf("Before", "After")) screen.waitUntil(20_000) { orange(name) > 200 }
        val svg = job.made.words!!
        set("copied", tools.tinybench.android.desk.SvgMaker.Copied.ADDRESS)
        assertTrue(job.made.words!!.startsWith("data:image/svg+xml,%3Csvg"))
        assertEquals(svg, ByteArrayOutputStream().also(job.files.single().write).toString())
        assertTrue(job.files.single().name.endsWith(".svg"))
        screen.runOnUiThread { job.replace("<svg><g></svg") }
        settle()
        says("trouble")
    }

    /** How much of the sun there is in the preview. */
    private fun orange(name: String): Int {
        val picture = screen.onNodeWithTag("svg-$name").captureToImage().toPixelMap()
        return (0 until picture.width).sumOf { x -> (0 until picture.height).count { y -> picture[x, y].let { it.red > 0.9f && it.blue < 0.2f } } }
    }

    /** The drawing before and after, in Android's own browser. */
    @Test fun keepsDrawingsTheSame() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val drawings = assets.open("svg/drawings.txt").reader().readLines().filter { it.isNotBlank() }.map { "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 100 100\" width=\"200\" height=\"200\">$it</svg>" } +
            listOf("favicon", "banner").map { assets.open("svg/$it.svg").reader().readText() } + SvgOptimizer.SAMPLE
        lateinit var page: WebView
        screen.runOnUiThread { page = WebView(screen.activity).apply { setLayerType(View.LAYER_TYPE_SOFTWARE, null); settings.useWideViewPort = false }; screen.activity.addContentView(page, ViewGroup.LayoutParams(300, 300)) }
        fun picture(svg: String): Bitmap {
            val isLoaded = CountDownLatch(1)
            screen.runOnUiThread {
                page.webViewClient = object : WebViewClient() { override fun onPageFinished(view: WebView, url: String?) { view.postVisualStateCallback(1, object : WebView.VisualStateCallback() { override fun onComplete(id: Long) = isLoaded.countDown() }) } }
                page.loadDataWithBaseURL(null, "<style>html,body{margin:0;height:100%;background:#fff}img{width:100%;height:100%}</style><img src=\"${SvgOptimizer.base64Address(svg)}\">", "text/html", "utf-8", null)
            }
            assertTrue("The page loads", isLoaded.await(20, TimeUnit.SECONDS))
            val made = createBitmap(300, 300)
            screen.runOnUiThread { page.draw(Canvas(made)) }
            return made
        }
        val wrong = mutableListOf<String>()
        for ((index, svg) in drawings.withIndex()) {
            val short = SvgOptimizer(SvgOptimizer.Options()).run(svg)
            assertTrue("$index is not shorter", short.length <= svg.length)
            val before = picture(svg); val after = picture(short)
            val one = IntArray(90_000).also { before.getPixels(it, 0, 300, 0, 0, 300, 300) }; val other = IntArray(90_000).also { after.getPixels(it, 0, 300, 0, 0, 300, 300) }
            if (one.toSet().size < 2) wrong += "$index draws nothing"
            fun far(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
            val different = one.indices.count { far(one[it], other[it]) > 24 }
            if (different > 20) wrong += "$index: $different pixels differ in $short"
        }
        screen.runOnUiThread { (page.parent as ViewGroup).removeView(page); page.destroy() }
        assertEquals("", wrong.joinToString("\n"))
    }
}
