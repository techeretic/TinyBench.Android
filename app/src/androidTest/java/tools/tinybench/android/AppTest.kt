package tools.tinybench.android

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.job.ToolKind

@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>()
    private val folder by lazy { File(screen.activity.cacheDir, "app-test").apply { mkdirs() } }
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val workspaces get() = File(screen.activity.cacheDir, "workspaces").listFiles().orEmpty()

    @After fun clean() { folder.deleteRecursively() }

    private fun open(vararg files: File, kind: ToolKind = ToolKind.COMPRESS) {
        screen.runOnUiThread { model.open(kind, files.map(Uri::fromFile)) }
        screen.waitUntil(10_000) { model.job!!.items.none { it.state == tools.tinybench.android.job.ToolJob.State.Reading } }
    }

    private fun run() {
        screen.onNodeWithTag("run").assertIsEnabled().performClick()
        screen.waitUntil(20_000) { !model.job!!.isWorking && (model.job!!.isFinished || model.job!!.problem != null) }
    }

    private fun result(tag: String) = screen.onNodeWithTag(tag).also {
        screen.onNode(hasTestTag("result") and hasScrollToNodeAction()).performScrollToNode(hasTestTag(tag))
    }

    @Test fun opensAToolFromHomeAndGoesBack() {
        screen.onNodeWithTag("tool-image-compressor").performClick()
        screen.onNodeWithTag("run").assertIsNotEnabled()
        screen.onNodeWithContentDescription("Back").performClick()
        screen.onNodeWithText("Your toolbox").assertIsDisplayed()
    }

    @Test fun compressesRenamesAndShowsAPhoto() {
        open(Samples.photo(folder, "holiday.jpg"))
        run()
        result("result-facts").assertTextContains("smaller", substring = true)
        result("file-name").performTextReplacement("beach/day")
        result("view-result").performClick()
        screen.onNodeWithTag("viewer").assertIsDisplayed()
        assertEquals("beach-day.jpg", model.job!!.outputs.single().file.name)
        screen.onNodeWithTag("close-viewer").performClick()
        assertTrue(screen.onAllNodesWithTag("viewer").fetchSemanticsNodes().isEmpty())
    }

    @Test fun keepsTheResultAndTheOpenFileWhenTheScreenIsMadeAgain() {
        open(Samples.photo(folder, "a.jpg"))
        run()
        result("view-result").performClick()
        screen.activityRule.scenario.recreate()
        screen.onNodeWithTag("viewer").assertIsDisplayed()
        screen.onNodeWithTag("close-viewer").performClick()
        screen.onNodeWithTag("result").assertIsDisplayed()
    }

    @Test fun keepsBothResultsWhenNamesClash() {
        val other = File(folder, "other").apply { mkdirs() }
        open(Samples.photo(folder, "a.jpg"), Samples.photo(other, "a.jpg"))
        run()
        assertEquals(setOf("a.jpg", "a 2.jpg"), model.job!!.outputs.mapTo(HashSet()) { it.file.name })
    }

    @Test fun saysWhenAFileCannotBeReadAndGoesOnWithoutIt() {
        open(Samples.broken(folder, "bad.jpg"), Samples.photo(folder, "good.jpg"))
        assertTrue(screen.onAllNodesWithText("can’t be read", substring = true).fetchSemanticsNodes().isNotEmpty())
        screen.onNodeWithTag("run").assertIsNotEnabled()
        screen.onNodeWithContentDescription("Remove bad.jpg").performClick()
        run()
        assertEquals(1, model.job!!.outputs.size)
    }

    @Test fun mergesPdfsInTheChosenOrderAndShowsThem() {
        open(Samples.pdf(folder, "Lease.pdf", 2), Samples.pdf(folder, "Plan.pdf", 3), kind = ToolKind.MERGE)
        screen.onNodeWithContentDescription("Move Plan.pdf up").performClick()
        run()
        assertEquals("Plan, merged.pdf", model.job!!.outputs.single().file.name)
        result("result-facts").assertTextContains("5 pages", substring = true)
        assertTrue(screen.onAllNodesWithTag("save-to-photos").fetchSemanticsNodes().isEmpty())
        result("view-result").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithTag("page-count").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("page-count").assertTextContains("Page 1 of 5")
        screen.onNodeWithTag("all-pages").performClick()
        screen.onNodeWithTag("page-4").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithText("Page 4 of 5").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun zoomsAPdfWithTwoFingersAndADoubleTap() {
        open(Samples.pdf(folder, "Lease.pdf", 2), kind = ToolKind.MERGE)
        screen.onNodeWithText("Lease.pdf").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty() }
        fun width() = screen.onNodeWithContentDescription("Page 1").fetchSemanticsNode().size.width
        val normal = width()
        screen.onNodeWithTag("pages").performTouchInput { doubleClick(center) }
        screen.waitUntil(5_000) { width() > normal * 2 }
        screen.onNodeWithTag("pages").performTouchInput { doubleClick(center) }
        screen.waitUntil(5_000) { width() == normal }
        screen.onNodeWithTag("pages").performTouchInput {
            pinch(center - Offset(50f, 0f), center - Offset(150f, 0f), center + Offset(50f, 0f), center + Offset(150f, 0f))
        }
        screen.waitUntil(5_000) { width() > normal * 2 }
    }

    @Test fun needsTwoPdfsToMerge() {
        open(Samples.pdf(folder, "Lease.pdf", 2), kind = ToolKind.MERGE)
        screen.onNodeWithTag("run").assertIsNotEnabled()
    }

    @Test fun deletesItsCopiesWhenTheJobEnds() {
        val photo = Samples.photo(folder, "a.jpg")
        open(photo)
        run()
        assertTrue(workspaces.isNotEmpty())
        screen.runOnUiThread { model.closeJob() }
        screen.waitUntil(5_000) { workspaces.isEmpty() }
        assertTrue("the original must stay", photo.exists())
    }

    @Test fun cannotUseTheNetwork() = assertEquals(
        PackageManager.PERMISSION_DENIED, screen.activity.checkSelfPermission(Manifest.permission.INTERNET),
    )
}
