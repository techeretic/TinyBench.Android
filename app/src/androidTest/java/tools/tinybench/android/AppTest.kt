package tools.tinybench.android

import android.Manifest
import android.app.Instrumentation.ActivityMonitor
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.PatternMatcher
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.FormField
import tools.tinybench.android.core.FormField.Value
import tools.tinybench.android.core.PageMark
import tools.tinybench.android.core.SignablePdf
import tools.tinybench.android.core.Adjustment
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.PhotoEdit
import tools.tinybench.android.core.PhotoLook
import tools.tinybench.android.job.Editing
import tools.tinybench.android.core.PdfInfo
import tools.tinybench.android.core.PixelArea
import tools.tinybench.android.core.PhotoMark
import tools.tinybench.android.job.ToolCategory
import tools.tinybench.android.job.Tiling
import tools.tinybench.android.job.ToolKind
import tools.tinybench.android.core.PdfText

@RunWith(AndroidJUnit4::class)
class AppTest {
    // The dispatcher it has by itself goes on in background threads, where the app never does, and then layout can crash.
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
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

    /** The keyboard makes the page smaller, so a button could move just as it is tapped. */
    private fun rename(name: String) = type(result("file-name"), name)
    private fun type(field: SemanticsNodeInteraction, text: String) {
        field.performTextReplacement(text)
        fun hasKeyboard() = ViewCompat.getRootWindowInsets(screen.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        // A device with its own keys may never show one.
        runCatching { screen.waitUntil(3_000) { hasKeyboard() } }
        field.performImeAction()
        screen.waitUntil(5_000) { !hasKeyboard() }
        // It is still sliding away then.
        do { val before = field.fetchSemanticsNode().boundsInRoot; Thread.sleep(250); screen.waitForIdle() } while (field.fetchSemanticsNode().boundsInRoot != before)
    }

    private fun editor(tag: String) = screen.onNodeWithTag(tag).also {
        screen.onNode(hasTestTag("editor") and hasScrollToNodeAction()).performScrollToNode(hasTestTag(tag))
    }

    private fun sheet(page: Int) = screen.onNodeWithTag("sheet-$page").also {
        screen.waitUntil(5_000) { model.job!!.arrangement != null }
        screen.onNodeWithTag("organizer").performScrollToNode(hasTestTag("sheet-$page"))
    }

    /** All groups are on the screen at once, and what was unfolded still is after coming back. */
    @Test fun settingsLeadToThePrivacyPolicy() {
        val page = IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("https"); addDataAuthority("tinybench.tools", null); addDataPath("/privacy/android/", PatternMatcher.PATTERN_LITERAL) }
        // Catches the way out, so no browser opens.
        val out = ActivityMonitor(page, null, true)
        InstrumentationRegistry.getInstrumentation().addMonitor(out)
        try {
            screen.runOnUiThread { model.place = Place.SETTINGS }
            screen.onNodeWithTag("privacy-policy").performScrollTo().performClick()
            screen.waitForIdle()
            assertEquals(1, out.hits)
        } finally { InstrumentationRegistry.getInstrumentation().removeMonitor(out) }
    }

    @Test fun groupsUnfoldAndStayThatWay() {
        for (group in listOf("pdf", "images", "text")) screen.onNodeWithTag("group-$group").assertIsDisplayed()
        assertTrue(screen.onAllNodesWithTag("tool-image-to-text").fetchSemanticsNodes().isEmpty())
        screen.onNodeWithTag("group-text").performClick()
        screen.onNodeWithTag("tool-pdf-to-text").performScrollTo().assertIsDisplayed()
        screen.onNodeWithTag("tool-image-to-text").performScrollTo().performClick()
        assertEquals(ToolKind.READ_TEXT, model.job!!.kind)
        screen.onNodeWithContentDescription("Back").performClick()
        screen.onNodeWithTag("tool-image-to-text").performScrollTo().assertIsDisplayed()
        screen.onNodeWithTag("group-text").performScrollTo().performClick()
        assertTrue(screen.onAllNodesWithTag("tool-image-to-text").fetchSemanticsNodes().isEmpty())
        assertEquals(ToolKind.entries.toSet(), ToolCategory.entries.flatMap { it.tools }.toSet())
    }

    @Test fun opensAToolFromHomeAndGoesBack() {
        screen.onNodeWithTag("group-images").performClick()
        screen.onNodeWithTag("tool-image-compressor").performScrollTo().performClick()
        screen.onNodeWithTag("run").assertIsNotEnabled()
        screen.onNodeWithContentDescription("Back").performClick()
        screen.onNodeWithText("Your toolbox").assertIsDisplayed()
    }

    @Test fun compressesRenamesAndShowsAPhoto() {
        open(Samples.photo(folder, "holiday.jpg"))
        run()
        result("result-facts").assertTextContains("smaller", substring = true)
        rename("beach/day")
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

    @Test fun splitsByTypedRangesAndSaysWhatIsWrong() {
        open(Samples.pdf(folder, "Lease.pdf", 5), kind = ToolKind.SPLIT)
        screen.onNodeWithTag("outcome").assertTextContains("Makes 5 files.")
        screen.onNodeWithText("Custom ranges").performClick()
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("pages-typed").performTextReplacement("1-3, 9")
        editor("outcome").assertTextContains("There is no page 9 in Lease.pdf. It has 5 pages.")
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("pages-typed").performTextReplacement("1-3, 5")
        editor("outcome").assertTextContains("Makes 2 files.")
        run()
        assertEquals(listOf("Lease, pages 1-3.pdf", "Lease, page 5.pdf"), model.job!!.outputs.map { it.file.name })
    }

    @Test fun rotatesOnlySidewaysPages() {
        open(PdfSamples.turned(folder), kind = ToolKind.ROTATE)
        screen.onNodeWithText("Sideways ones").performClick()
        editor("outcome").assertTextContains("Turns 2 of 5 pages, the ones wider than tall.")
        run()
        assertEquals(listOf(270, 90, 90, 180, 0), Look(model.job!!.outputs.single().file).rotations)
    }

    private fun organized() = Look(model.job!!.outputs.single().file).words

    @Test fun organizesPages() {
        open(PdfSamples.turned(folder), kind = ToolKind.ORGANIZE)
        sheet(2).performClick()
        screen.onNodeWithTag("selected").assertTextContains("1 selected")
        screen.onNodeWithTag("action-delete").performClick()
        screen.onNodeWithContentDescription("Undo").performClick()
        screen.onNodeWithTag("action-move").performClick()
        screen.onNodeWithText("To the start").performClick()
        run()
        assertEquals(listOf("Two", "One", "Three", "Four", "Five"), organized())
        result("edit-again").performClick()
        screen.onNodeWithTag("action-extract").performClick()
        screen.waitUntil(10_000) { model.job!!.isFinished }
        assertEquals(listOf("Two"), organized())
        assertEquals("turned, extracted.pdf", model.job!!.outputs.single().file.name)
    }

    @Test fun movesAPageByDraggingIt() {
        open(PdfSamples.turned(folder), kind = ToolKind.ORGANIZE)
        sheet(3)
        fun middle(page: Int) = screen.onNodeWithTag("sheet-$page").fetchSemanticsNode().boundsInRoot.center
        fun drag(page: Int, onto: Int) {
            val origin = screen.onNodeWithTag("organizer").fetchSemanticsNode().boundsInRoot.topLeft
            val (from, to) = middle(page) - origin to middle(onto) - origin
            screen.onNodeWithTag("organizer").performTouchInput {
                down(from)
                advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
                for (step in 1..10) moveTo(from + (to - from) * (step / 10f))
                up()
            }
            screen.waitForIdle()
        }
        fun order() = model.job!!.arrangement!!.pages.map { it.number }
        drag(1, onto = 3)
        assertEquals(listOf(2, 3, 1, 4, 5), order())
        drag(2, onto = 1)
        assertEquals("goes by where the pages are now", listOf(3, 1, 2, 4, 5), order())
        assertTrue("dragging isn't selecting", model.job!!.arrangement!!.selection.isEmpty())
    }

    @Test fun showsAndRemovesDetails() {
        open(Samples.photo(folder, "holiday.jpg"), kind = ToolKind.DETAILS)
        screen.onNodeWithText("holiday.jpg").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithText("TestCam", substring = true).fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("details").performClick()
        assertTrue(screen.onAllNodesWithTag("details-list").fetchSemanticsNodes().isEmpty())
        screen.onNodeWithTag("close-viewer").performClick()
        run()
        result("view-result").performClick()
        val clean = "No location, date or camera details in this photo."
        screen.waitUntil(5_000) { screen.onAllNodesWithText(clean).fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("compare").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithText("TestCam", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun convertsPhotos() {
        open(Samples.photo(folder, "holiday.jpg"), kind = ToolKind.CONVERT)
        screen.onNodeWithText("PNG").performClick()
        run()
        assertEquals("holiday.png", model.job!!.outputs.single().file.name)
        result("save-to-photos").assertIsEnabled()
    }

    @Test fun makesAPdfOfPhotosInTheOrderShown() {
        open(Samples.photo(folder, "a.jpg"), Samples.photo(folder, "b.jpg", orientation = 6), kind = ToolKind.IMAGES_TO_PDF)
        screen.onNodeWithContentDescription("Move b.jpg up").performClick()
        run()
        val made = model.job!!.outputs.single()
        assertEquals("b.pdf" to 2, made.file.name to made.pages)
        assertTrue("b.jpg is tall", Look(made.file).shapes[0].run { second > first })
        assertTrue(screen.onAllNodesWithTag("save-to-photos").fetchSemanticsNodes().isEmpty())
    }

    @Test fun makesPicturesOfChosenPages() {
        open(Samples.pdf(folder, "Lease.pdf", 12), kind = ToolKind.PDF_TO_IMAGES)
        screen.onNodeWithTag("run").assertIsEnabled()
        editor("outcome").assertTextContains("Makes 12 images.")
        screen.onNodeWithText("Chosen pages").performClick()
        editor("pages-typed").performTextReplacement("11, 2-3")
        editor("outcome").assertTextContains("Makes 3 images.")
        run()
        assertEquals(listOf("Lease, page 02.jpg", "Lease, page 03.jpg", "Lease, page 11.jpg"), model.job!!.outputs.map { it.file.name })
        result("save-to-photos").assertIsEnabled()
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

    @Test fun numbersPagesAndSaysWhenTheFirstNumberIsWrong() {
        open(Samples.pdf(folder, "Plan.pdf", 3), kind = ToolKind.NUMBERS)
        editor("first-number").performTextReplacement("x")
        editor("outcome").assertTextContains("whole number", substring = true)
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("first-number").performTextReplacement("7")
        editor("outcome").assertTextContains("Numbers 3 pages.")
        run()
        assertEquals("Plan, numbered.pdf", model.job!!.outputs.single().file.name)
    }

    @Test fun marksEveryFileAndSaysWhenThereIsNoText() {
        open(Samples.pdf(folder, "A.pdf", 2), Samples.pdf(folder, "B.pdf", 1), kind = ToolKind.WATERMARK)
        editor("watermark-text").performTextReplacement(" ")
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("watermark-text").performTextReplacement("DRAFT")
        editor("outcome").assertTextContains("Goes on 3 pages.")
        run()
        assertEquals(listOf("A, watermark.pdf", "B, watermark.pdf"), model.job!!.outputs.map { it.file.name })
    }

    @Test fun protectsAPdfAndShowsIt() {
        open(Samples.pdf(folder, "Plan.pdf", 1), kind = ToolKind.PROTECT)
        editor("password").performTextReplacement("secret")
        editor("password-again").performTextReplacement("other")
        editor("password-hint").assertTextContains("aren’t the same", substring = true)
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("password-again").performTextReplacement("secret")
        run()
        result("view-result").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithTag("page-count").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun splitsAPhotoAndJoinsTheTilesAgain() {
        val photo = File(folder, "Tree.png").also { file -> file.outputStream().use { ImageFiles.picture(Samples.photo(folder, "Tree.jpg"), 101).compress(Bitmap.CompressFormat.PNG, 100, it) } }
        open(photo, kind = ToolKind.TILES)
        editor("gutter").performTextReplacement("90")
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("gutter").performTextReplacement("0")
        screen.runOnUiThread { model.job!!.let { it.options = it.options.copy(tiling = it.options.tiling.copy(rows = 12, columns = 1)) } }
        run()
        // Copies, as the files of a job go with it.
        val tiles = model.job!!.outputs.map { it.file.copyTo(File(folder, it.file.name)) }
        assertEquals(12, tiles.size)
        assertEquals("Tree, part 01.png", tiles[0].name)
        open(*tiles.toTypedArray(), kind = ToolKind.TILES)
        screen.runOnUiThread { model.job!!.let { it.options = it.options.copy(tiling = it.options.tiling.copy(mode = Tiling.Mode.JOIN)) } }
        run()
        assertTrue(ImageFiles.picture(photo).sameAs(ImageFiles.picture(model.job!!.outputs.single().file)))
    }

    @Test fun leavesOutEmptyFrames() {
        val sheet = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).apply { setPixel(3, 3, Color.RED) }
        open(File(folder, "Hero.png").also { file -> file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) } }, kind = ToolKind.TILES)
        screen.onNodeWithText("Sprite sheet").performScrollTo().performClick()
        editor("frame-wide").performTextReplacement("32")
        editor("frame-tall").performTextReplacement("32")
        run()
        assertEquals("Hero, part 1.png", model.job!!.outputs.single().file.name)
    }

    @Test fun makesACollage() {
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE)
        val photos = colors.mapIndexed { index, color ->
            File(folder, "Photo $index.png").also { file -> createBitmap(300, 200).apply { eraseColor(color) }.let { file.outputStream().use { out -> it.compress(Bitmap.CompressFormat.PNG, 100, out) } } }
        }
        val bad = File(folder, "Bad.png").apply { writeText("not a photo") }
        open(*photos.toTypedArray(), bad, kind = ToolKind.COLLAGE)
        screen.waitUntil(20_000) { model.job!!.collage != null }
        assertEquals(R.string.some_left_out, model.job!!.problem?.text)
        screen.onNodeWithText("OK").performClick()
        screen.onNodeWithTag("layout-COLUMNS_3").performScrollTo().performClick()
        // The first photo is dropped on the last one.
        screen.onNodeWithTag("collage-stage").performTouchInput {
            val reach = minOf(width, height) / 3f
            down(center - Offset(reach, 0f)); moveTo(center); moveTo(center + Offset(reach, 0f)); up()
        }
        assertEquals(listOf("Photo 2.png", "Photo 1.png", "Photo 0.png"), model.job!!.collage!!.pieces.map { it.name })
        run()
        val output = model.job!!.outputs.single()
        assertEquals("Collage.jpg", output.file.name)
        val made = ImageFiles.picture(output.file)
        assertEquals(2048 to 2048, made.width to made.height)
        for ((x, color) in listOf(340 to Color.BLUE, 1024 to Color.GREEN, 1700 to Color.RED, 5 to Color.WHITE)) {
            val found = made.getPixel(x, 1024)
            assertTrue("$x", listOf(Color.red(found) - Color.red(color), Color.green(found) - Color.green(color), Color.blue(found) - Color.blue(color)).all { kotlin.math.abs(it) < 12 })
        }
        screen.onNodeWithTag("edit-again").performScrollTo().performClick()
        screen.onNodeWithTag("take-out").performScrollTo().performClick()
        screen.onNodeWithTag("take-out").performScrollTo().performClick()
        assertNull(model.job!!.collage)
        assertEquals(1, model.job!!.items.size)
    }

    @Test fun putsATextOnPhotos() {
        open(Samples.photo(folder, "Tree.jpg"), Samples.photo(folder, "Lake.jpg"), kind = ToolKind.MARK)
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("mark-text").performTextReplacement("© Someone")
        run()
        assertEquals(listOf("Tree, watermarked.jpg", "Lake, watermarked.jpg"), model.job!!.outputs.map { it.file.name })
        assertEquals(1200, model.job!!.outputs[0].image!!.width)
        assertFalse(ImageFiles.picture(model.job!!.outputs[0].file).sameAs(ImageFiles.picture(File(folder, "Tree.jpg"))))
        screen.runOnUiThread { model.job!!.let { it.editAgain(); it.options = it.options.copy(keepsNames = true, mark = it.options.mark.turnedInto(PhotoMark.Kind.LOGO)) } }
        screen.onNodeWithTag("run").assertIsNotEnabled()
        val job = model.job!!
        runBlocking(Dispatchers.Main) { job.pickLogo(Uri.fromFile(File(folder, "Lake.jpg"))) }
        run()
        assertEquals("Tree.jpg", job.outputs[0].file.name)
    }

    @Test fun picksColorsFromAPhoto() {
        val photo = createBitmap(400, 200).apply { for (y in 0 until 200) for (x in 0 until 400) setPixel(x, y, if (x < 300) Color.RED else Color.BLUE) }
        open(File(folder, "Flag.png").also { file -> file.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) } }, kind = ToolKind.PICK_COLORS)
        screen.waitUntil(20_000) { model.job!!.picking != null }
        screen.onNodeWithTag("pointed-color").assertTextContains("#ff0000")
        screen.onNodeWithTag("pick").performScrollTo().performClick()
        screen.onNodeWithTag("pick-stage").performTouchInput { down(center); moveTo(Offset(width * 0.9f, height / 2f)); up() }
        screen.onNodeWithTag("pointed-color").assertTextContains("#0000ff")
        screen.onNodeWithTag("pick").performScrollTo().performClick()
        assertEquals(listOf(Color.BLUE, Color.RED), model.job!!.picking!!.picks)
        run()
        val output = model.job!!.outputs.single()
        assertEquals("Flag, colors.css", output.file.name)
        assertEquals(":root {\n  --color-1: #ff0000;\n  --color-2: #0000ff;\n}\n", output.file.readText())
    }

    @Test fun editsPhotos() {
        File(screen.activity.filesDir, "looks.txt").delete()
        open(Samples.photo(folder, "One.jpg"), Samples.photo(folder, "Two.jpg"), kind = ToolKind.EDIT_PHOTO)
        screen.waitUntil(20_000) { model.job!!.editing?.shown != null }
        val now = model.job!!.editing!!
        assertEquals(2, now.photos.size)
        screen.onNodeWithText("Black and white").performScrollTo().performClick()
        assertEquals(PhotoLook.BLACK_AND_WHITE.edit, now.edit)
        screen.onNodeWithContentDescription("Next photo").performScrollTo().performClick()
        screen.onNodeWithTag("edited-photo").assertTextContains("Photo 2 of 2", substring = true)
        // Only this photo is turned.
        screen.waitUntil(10_000) { now.plain != null }
        screen.onNodeWithTag("open-crop").performScrollTo().performClick()
        screen.onNodeWithTag("rotate-right").performScrollTo().performClick()
        screen.onNodeWithTag("crop-done").performClick()
        run()
        val (one, two) = model.job!!.outputs.map { ImageFiles.picture(it.file) }
        assertEquals(listOf("One, edited.jpg", "Two, edited.jpg"), model.job!!.outputs.map { it.file.name })
        assertEquals(one.width to one.height, two.height to two.width)
        one.getPixel(one.width / 3, one.height / 3).let { assertTrue(maxOf(Color.red(it), Color.green(it), Color.blue(it)) - minOf(Color.red(it), Color.green(it), Color.blue(it)) < 12) }
    }

    @Test fun keepsALookAndGradesColors() {
        File(screen.activity.filesDir, "looks.txt").delete()
        open(Samples.photo(folder, "One.jpg"), kind = ToolKind.EDIT_PHOTO)
        screen.waitUntil(20_000) { model.job!!.editing?.shown != null }
        val now = model.job!!.editing!!
        screen.runOnIdle { now.set(PhotoEdit().with(Adjustment.EXPOSURE, 20)) }
        type(screen.onNodeWithTag("look-name").performScrollTo(), "Mine")
        screen.onNodeWithTag("keep-look").performScrollTo().performClick()
        assertEquals(listOf(Editing.OwnLook("Mine", now.edit)), now.ownLooks)
        screen.waitUntil(5_000) { File(screen.activity.filesDir, "looks.txt").let { it.exists() && it.readText() == "EXPOSURE=20\tMine" } }
        val table = File(folder, "invert.cube").apply { writeText("LUT_3D_SIZE 2\n" + (0..7).joinToString("\n") { "${1 - (it and 1)} ${1 - (it shr 1 and 1)} ${1 - (it shr 2)}" }) }
        val broken = File(folder, "broken.cube").apply { writeText("LUT_1D_SIZE 4\n") }
        runBlocking(Dispatchers.Main) { model.job!!.pickColors(Uri.fromFile(table)) }
        assertEquals("invert", now.table?.name)
        runBlocking(Dispatchers.Main) { model.job!!.pickColors(Uri.fromFile(broken)) }
        screen.onNodeWithTag("problem").assertTextContains("1D", substring = true)
        assertEquals("invert", now.table?.name)
        File(screen.activity.filesDir, "looks.txt").delete()
    }

    @Test fun removesNoise() {
        open(Samples.photo(folder, "Night.jpg"), kind = ToolKind.REMOVE_NOISE)
        screen.waitUntil(20_000) { model.job!!.cleaning?.shown != null }
        val now = model.job!!.cleaning!!
        assertTrue(now.isAutomatic)
        screen.runOnIdle { now.set(now.mix.copy(grain = 100)) }
        assertFalse(now.isAutomatic)
        run()
        assertEquals("Night, denoised.jpg", model.job!!.outputs.single().file.name)
        assertEquals(now.photo.width, model.job!!.outputs.single().image!!.width)
    }

    @Test fun stylesAScreenshot() {
        open(Samples.photo(folder, "Screen.png"), kind = ToolKind.BEAUTIFY)
        screen.waitUntil(20_000) { model.job!!.styling?.shown != null }
        val now = model.job!!.styling!!
        screen.onNodeWithText("Draw").performClick()
        screen.onNodeWithTag("beauty-stage").performTouchInput { down(center); moveTo(center + Offset(60f, 40f)); up() }
        screen.waitUntil(5_000) { now.style.marks.size == 1 }
        now.style.marks.single().let { assertTrue(it.x in 500..700 && it.x2 > it.x && it.y in 300..500) }
        run()
        val output = model.job!!.outputs.single()
        assertEquals("Screen, styled.png", output.file.name)
        assertEquals(now.size, output.image!!.width to output.image!!.height)
    }

    @Test fun comparesTwoPhotos() {
        open(Samples.photo(folder, "Before.jpg"), Samples.photo(folder, "After.jpg", quality = 20), Samples.photo(folder, "Third.jpg"), kind = ToolKind.COMPARE)
        assertEquals(R.string.too_many, model.job!!.problem?.text)
        screen.onNodeWithText("OK").performClick()
        assertEquals(2, model.job!!.items.size)
        screen.waitUntil(20_000) { model.job!!.canRun }
        screen.onNodeWithTag("compare-stage").performTouchInput { down(center); moveTo(Offset(width * 0.9f, height / 2f)); up() }
        assertTrue(model.job!!.comparing!!.split > 0.8f)
        screen.onNodeWithText("Difference").performScrollTo().performClick()
        run()
        assertEquals(listOf("Side by side.png", "Difference, heat map.png"), model.job!!.outputs.map { it.file.name })
        assertEquals(1200, model.job!!.outputs[1].image!!.width)
    }

    @Test fun cropsAndTurnsAPhoto() {
        open(Samples.photo(folder, "Tree.jpg"), kind = ToolKind.CROP)
        screen.onNodeWithTag("rotate-right").performScrollTo().performClick()
        screen.onNodeWithText("800 × 1200 of 800 × 1200").assertExists()
        screen.onNodeWithTag("rotate-left").performScrollTo().performClick()
        screen.onNodeWithText("1:1").performScrollTo().performClick()
        assertEquals(PixelArea(200, 0, 800, 800), model.job!!.crop!!.area)
        val stage = screen.onNodeWithTag("crop-stage")
        stage.performTouchInput { down(center); moveBy(Offset(-width * 0.05f, 0f)); moveBy(Offset(-width / 1f, 0f)); up() }
        assertEquals(PixelArea(0, 0, 800, 800), model.job!!.crop!!.area)
        run()
        model.job!!.outputs.single().let { assertEquals(listOf("Tree, cropped.jpg", 800, 800), listOf(it.file.name, it.image!!.width, it.image.height)) }
    }

    @Test fun resizesConvertsAndFitsAPhoto() {
        val photo = Samples.photo(folder, "Tree.jpg")
        val size = ImageFiles.inspect(photo)
        open(photo, kind = ToolKind.RESIZE)
        editor("wide").performTextReplacement("")
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("wide").performTextReplacement("100")
        run()
        model.job!!.outputs.single().let {
            assertEquals(100, it.image!!.width)
            assertEquals("Tree, 100x${it.image.height}.jpg", it.file.name)
        }
        open(photo, kind = ToolKind.CONVERT_IMAGE)
        run()
        model.job!!.outputs.single().let { assertEquals(listOf("Tree.webp", "image/webp", size.width), listOf(it.file.name, it.image!!.mime, it.image.width)) }
        open(photo, kind = ToolKind.FIT)
        editor("most-kilobytes").performTextReplacement("3")
        run()
        assertTrue(model.job!!.outputs.single().bytes < 3000)
        screen.onNodeWithText("There is no location in this file.").performScrollTo().assertIsDisplayed()
    }

    @Test fun changesAndRemovesWhatAPdfSaysAboutItself() {
        open(Samples.pdf(folder, "Plan.pdf", 1), kind = ToolKind.PDF_INFO)
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("info-title").performTextReplacement("The plan")
        run()
        assertEquals("Plan, edited.pdf", model.job!!.outputs.single().file.name)
        assertEquals("The plan", PdfInfo.read(model.job!!.outputs.single().file).info.title)
        screen.runOnUiThread { model.job!!.editAgain() }
        editor("info-wipe").performClick()
        screen.waitUntil(20_000) { model.job!!.isFinished }
        assertEquals("Plan, clean.pdf", model.job!!.outputs.single().file.name)
        assertTrue(PdfInfo.read(model.job!!.outputs.single().file).isEmpty)
    }

    @Test fun unlocksWithTheRightPasswordOnly() {
        open(Samples.lockedPdf(folder, "Locked.pdf", "secret"), kind = ToolKind.UNLOCK)
        screen.onNodeWithTag("run").assertIsNotEnabled()
        editor("password").performTextReplacement("wrong")
        screen.onNodeWithTag("run").performClick()
        screen.waitUntil(10_000) { model.job!!.isWrongPassword }
        editor("password-hint").assertTextContains("isn’t right", substring = true)
        editor("password").performTextReplacement("secret")
        run()
        assertEquals("Locked, unlocked.pdf", model.job!!.outputs.single().file.name)
        assertEquals("the password must be gone", "", model.job!!.options.password)
    }

    @Test fun givesTheOriginalPdfWhenItIsAlreadySmall() {
        open(Samples.pdf(folder, "Plan.pdf", 1), kind = ToolKind.COMPRESS_PDF)
        run()
        assertEquals("Plan.pdf", model.job!!.outputs.single().file.name)
        screen.onNodeWithText("Try Smallest.", substring = true).assertIsDisplayed()
    }

    @Test fun getsTheTextOfAPdfAndCopiesIt() {
        open(Samples.pdf(folder, "Plan.pdf", 2, "Plan"), kind = ToolKind.PDF_TO_TEXT)
        run()
        result("found-text").assertTextContains("Plan 1\n\nPlan 2")
        result("copy").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithText("Copied").fetchSemanticsNodes().isNotEmpty() }
        result("view-result").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithText("Plan 2").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("Plan.txt", model.job!!.outputs.single().file.name)
    }

    @Test fun drawsMovesAndSearchesBoxesThenRedacts() {
        open(Samples.pdf(folder, "Lease.pdf", 3, "Tenant Smith"), kind = ToolKind.REDACT)
        screen.waitUntil(5_000) { screen.onAllNodesWithTag("page-canvas").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("run").assertIsNotEnabled()
        screen.onNodeWithTag("page-canvas").performTouchInput { down(percentOffset(0.3f, 0.2f)); moveTo(percentOffset(0.5f, 0.3f)); moveTo(percentOffset(0.7f, 0.35f)); up() }
        val drawn = model.job!!.redacting!!.items.all.single()
        screen.onNodeWithTag("page-canvas").performTouchInput { click(percentOffset(0.5f, 0.28f)) }
        assertEquals(drawn.id, model.job!!.redacting!!.selected?.id)
        screen.onNodeWithTag("page-canvas").performTouchInput { down(percentOffset(0.5f, 0.28f)); moveBy(percentOffset(0f, 0.1f)); moveBy(percentOffset(0f, 0.1f)); up() }
        assertTrue(model.job!!.redacting!!.items.all.single().frame.top > drawn.frame.top + 20)
        screen.onNodeWithContentDescription("Undo").performClick()
        assertEquals(drawn.frame, model.job!!.redacting!!.items.all.single().frame)
        screen.onNodeWithTag("deselect").performClick()
        screen.onNodeWithTag("page-canvas").performTouchInput { pinch(center, center + Offset(0f, 60f), center, center + Offset(0f, 400f)) }
        assertEquals("two fingers draw nothing", 1, model.job!!.redacting!!.items.all.size)

        screen.onNodeWithTag("action-search").performClick()
        screen.onNodeWithTag("box-search").performTextReplacement("smith")
        screen.onNodeWithTag("box-matches").performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("search-outcome").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("search-outcome").assertTextContains("Boxed 3 matches", substring = true)
        screen.onNodeWithTag("close-sheet").performClick()
        screen.onNodeWithTag("redact-hint").assertTextContains("2 pages to go", substring = true)
        screen.onNodeWithTag("action-boxes").performClick()
        screen.onNodeWithTag("boxed-3").performClick()
        screen.onNodeWithTag("page-of").assertTextContains("Page 3 of 3")
        run()
        val made = model.job!!.outputs.single()
        assertEquals("Lease, redacted.pdf", made.file.name)
        assertEquals(listOf(1, 2, 3), made.redaction!!.pictures)
        assertEquals(emptyList<String>(), SecretSample.find(made.file, "Smith"))
        result("redaction-notes").assertIsDisplayed()
    }

    @Test fun signsWritesAndFillsInAForm() {
        open(FormSample.write(folder, name = "Lease.pdf"), kind = ToolKind.SIGN)
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("page-canvas").fetchSemanticsNodes().isNotEmpty() }
        val signing = { model.job!!.signing!! }
        fun value(title: String) = signing().run { value(document.fields.first { it.title == title }) }
        screen.onNodeWithTag("run").assertIsNotEnabled()
        // A checkbox on the page.
        screen.onNodeWithTag("spot-agree").performTouchInput { click() }
        assertEquals(Value.On(true), value("agree"))
        // A text, which opens the list.
        screen.onNodeWithTag("spot-Your name").performTouchInput { click() }
        screen.onNodeWithTag("field-Your name").performTextReplacement("Jane Doe")
        screen.onNodeWithTag("form-list").performScrollToNode(hasTestTag("field-country"))
        screen.onNodeWithTag("field-country").performClick()
        screen.onNodeWithText("日本").performClick()
        screen.onNodeWithTag("close-sheet").performClick()
        assertEquals(listOf(Value.Text("Jane Doe"), Value.Chosen(listOf("jp"))), listOf(value("Your name"), value("country")))

        // It goes in the field that is meant for it.
        screen.onNodeWithTag("action-signature").performClick()
        screen.onNodeWithTag("finish").assertIsNotEnabled()
        screen.onNodeWithTag("signature-pad").performTouchInput { down(percentOffset(0.2f, 0.7f)); moveTo(percentOffset(0.5f, 0.2f)); moveTo(percentOffset(0.8f, 0.7f)); up() }
        screen.onNodeWithTag("finish").performClick()
        val placed = signing().items.all.single()
        assertTrue(signing().document.fields.first { it.kind == FormField.Kind.Signature }.places[0].frame.contains(placed.frame))
        screen.onNodeWithTag("deselect").performClick()

        screen.onNodeWithTag("action-text").performClick()
        screen.onNodeWithTag("placed-text").performTextReplacement("Utrecht")
        screen.onNodeWithTag("finish").performClick()
        val text = signing().selected!!
        screen.onNodeWithTag("action-larger").performClick()
        assertTrue(signing().selected!!.frame.width > text.frame.width * 1.1)
        screen.onNodeWithTag("action-edit").performClick()
        screen.onNodeWithTag("placed-text").performTextReplacement("Leiden")
        screen.onNodeWithTag("finish").performClick()
        assertEquals("Leiden", (signing().selected!!.content as PageMark.Words).text.text)
        repeat(3) { screen.onNodeWithContentDescription("Undo").performClick() }
        assertEquals(listOf(placed), signing().items.all)

        run()
        val made = model.job!!.outputs.single()
        assertEquals("Lease, signed.pdf", made.file.name)
        assertEquals(R.string.is_a_picture, made.note)
        val saved = SignablePdf.open(made.file).fields.associate { it.title to it.value }
        assertEquals(listOf(Value.Text("Jane Doe"), Value.Chosen(listOf("jp")), Value.On(true)), listOf("Your name", "country", "agree").map { saved[it] })
    }

    @Test fun warnsAboutASignedPdfAndTypesASignature() {
        open(FormSample.write(folder, signed = true), kind = ToolKind.SIGN)
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("sign-warning").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithText("OK").performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("page-canvas").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("page-of").performClick()
        screen.waitUntil(5_000) { screen.onAllNodesWithTag("page-2").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("page-2").performClick()
        assertEquals(2, model.job!!.signing!!.page)
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("spot-turned field").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("action-signature").performClick()
        screen.onNodeWithText("Type").performClick()
        screen.onNodeWithTag("signature-name").performTextReplacement("Jo 😀")
        screen.onNodeWithTag("signature-problem").assertTextContains("😀", substring = true)
        screen.onNodeWithTag("signature-name").performTextReplacement("Jo Li")
        screen.onNodeWithTag("finish").performClick()
        // It is drawn in the background.
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("deselect").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("deselect").performClick()
        screen.onNodeWithTag("action-date").performClick()
        screen.onNodeWithTag("finish").performClick()
        run()
        assertEquals(R.string.broken_signature, model.job!!.outputs.single().warning)
        val (name, date) = model.job!!.signing!!.items.all
        assertFalse("The date is on top of the signature", name.frame.overlaps(date.frame))
    }

    @Test fun goesOnWithTheResultInOtherTools() {
        open(Samples.photo(folder, "holiday.jpg"))
        run()
        val first = model.job!!.outputs.single().file
        rename("Beach")
        result("use-elsewhere").performClick()
        screen.onNodeWithTag("use-in-image-compressor").assertDoesNotExist()
        screen.onNodeWithTag("use-in-merge-pdf").assertDoesNotExist()
        screen.onNodeWithTag("use-in-images-to-pdf").performClick()
        screen.waitUntil(10_000) { model.job!!.items.single().isReady }
        assertEquals(ToolKind.IMAGES_TO_PDF, model.job!!.kind)
        assertEquals("Beach", model.job!!.items.single().name.substringBeforeLast('.'))
        // Nothing is left of the first job.
        screen.waitUntil(10_000) { !first.parentFile!!.parentFile!!.exists() }
        run()
        result("use-elsewhere").performClick()
        screen.onNodeWithTag("use-in-rotate-pdf").performClick()
        screen.waitUntil(10_000) { model.job!!.items.single().isReady }
        run()
        assertEquals("Beach", model.job!!.outputs.single().file.name.substringBefore(',').substringBefore('.'))
    }

    @Test fun showsFilesNextToTheToolOnATablet() {
        fun shell(command: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
            .use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        try {
            shell("wm size 1600x2560")
            shell("wm density 320")
            screen.waitUntil(10_000) { screen.activity.resources.configuration.screenWidthDp >= 700 }
            open(Samples.photo(folder, "one.jpg"), Samples.photo(folder, "two.jpg"))
            screen.onNodeWithTag("viewer").assertIsDisplayed()
            screen.onNodeWithTag("close-viewer").assertDoesNotExist()
            assertEquals("one.jpg", model.job!!.viewedOrFirst!!.name)
            screen.onNodeWithText("two.jpg").performClick()
            assertEquals("two.jpg", model.job!!.viewedOrFirst!!.name)
            // The one that is shown goes, so the other one is.
            screen.onNodeWithContentDescription("Remove two.jpg").performClick()
            assertEquals("one.jpg", model.job!!.viewedOrFirst!!.name)
            run()
            assertEquals(model.job!!.outputs[0].file, model.job!!.viewedOrFirst!!.file)
            screen.onNodeWithTag("viewer").assertIsDisplayed()
            screen.onNodeWithTag("view-result").assertDoesNotExist()
        } finally {
            shell("wm size reset")
            shell("wm density reset")
        }
    }

    /** A real drag, from this app to itself. */
    private fun drag(file: File, type: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int, y: Float) = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, 500f, y, 0).let {
            it.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(it, true)
            it.recycle()
        }
        screen.waitUntil(10_000) { screen.activity.hasWindowFocus() }
        automation.waitForIdle(300, 5_000)
        touch(MotionEvent.ACTION_DOWN, 1500f)
        try {
            Thread.sleep(100)
            var isDragging = false
            screen.runOnUiThread {
                val view = screen.activity.window.decorView
                val uri = FileProvider.getUriForFile(view.context, "${view.context.packageName}.files", file)
                val clip = ClipData(ClipDescription("file", arrayOf(type)), ClipData.Item(uri))
                isDragging = view.startDragAndDrop(clip, View.DragShadowBuilder(view), null, View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ)
            }
            assertTrue(isDragging)
            for (y in 1450 downTo 1000 step 50) { touch(MotionEvent.ACTION_MOVE, y.toFloat()); Thread.sleep(20) }
        } finally {
            // Or the next test finds a finger on the screen.
            touch(MotionEvent.ACTION_UP, 1000f)
        }
        Thread.sleep(800)
        screen.waitForIdle()
    }

    @Test fun takesFilesThatAreDroppedOnIt() {
        val shared = File(screen.activity.cacheDir, "workspaces/drag").apply { mkdirs() }
        open(kind = ToolKind.COMPRESS)
        drag(FormSample.write(shared, name = "Lease.pdf"), "application/pdf")
        assertTrue("A PDF is not a photo", model.job!!.items.isEmpty())
        drag(Samples.photo(shared, "holiday.jpg"), "image/jpeg")
        screen.waitUntil(10_000) { model.job!!.items.singleOrNull()?.isReady == true }
        assertEquals("holiday.jpg", model.job!!.items.single().name)
    }

    @Test fun readsTheTextInAPhoto() {
        val picture = createBitmap(1200, 600)
        Canvas(picture).apply { drawColor(Color.WHITE); drawText("Gate 14 opens at noon", 80f, 300f, Paint().apply { textSize = 60f }) }
        val file = File(folder, "Sign.png").also { to -> to.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        open(file, kind = ToolKind.READ_TEXT)
        screen.onNodeWithText("English").assertIsDisplayed()
        run()
        assertEquals("Gate 14 opens at noon", model.job!!.outputs.single().file.readText())
        assertEquals("Sign.txt", model.job!!.outputs.single().file.name)
        result("copy").assertIsDisplayed()

        open(Samples.photo(folder, "empty.jpg"), kind = ToolKind.READ_TEXT)
        run()
        screen.onNodeWithTag("problem").assertIsDisplayed()
        assertEquals(R.string.no_text_in_photo, model.job!!.problem!!.text)
    }

    @Test fun makesAScanSearchable() {
        fun scan(name: String, words: String) = File(folder, name).also { file ->
            val picture = createBitmap(1240, 1754)
            Canvas(picture).apply { drawColor(Color.WHITE); drawText(words, 150f, 400f, Paint().apply { textSize = 60f }) }
            val document = PdfDocument()
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
            page.canvas.drawBitmap(picture, null, Rect(0, 0, 595, 842), null)
            document.finishPage(page)
            file.outputStream().use(document::writeTo)
            document.close()
        }
        open(scan("Letter.pdf", "Gate 14 opens at noon"), kind = ToolKind.SEARCHABLE)
        screen.onNodeWithText("English").assertIsDisplayed()
        run()
        result("reading-notes").assertIsDisplayed()
        screen.onNodeWithText("Read 1 page: 5 words.").assertExists()
        val made = model.job!!.outputs.single().file
        assertEquals("Letter, searchable.pdf", made.name)
        assertEquals("Gate 14 opens at noon", PdfText.read(made).pages.single().text)

        val copy = File(folder, "Again.pdf").also { made.copyTo(it, overwrite = true) }
        open(copy, kind = ToolKind.SEARCHABLE)
        run()
        assertEquals(R.string.all_have_text, model.job!!.problem!!.text)
        open(scan("Blank.pdf", ""), kind = ToolKind.SEARCHABLE)
        run()
        assertEquals(R.string.nothing_readable, model.job!!.problem!!.text)
    }

    @Test fun removesABackground() {
        val file = File(folder, "Me.jpg")
        InstrumentationRegistry.getInstrumentation().context.assets.open("portrait.jpg").use { from -> file.outputStream().use { from.copyTo(it) } }
        open(file, kind = ToolKind.CUT_OUT)
        run()
        assertEquals("image/png", model.job!!.outputs.single().mime)
        assertEquals("Me.png", model.job!!.outputs.single().file.name)
        result("edit-again").performClick()
        screen.onNodeWithText("White").performScrollTo().performClick()
        run()
        assertEquals("image/jpeg", model.job!!.outputs.single().mime)
    }
}
