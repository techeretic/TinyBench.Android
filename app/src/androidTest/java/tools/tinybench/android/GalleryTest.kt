package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.DocumentsContract.Document
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.job.Gallery
import tools.tinybench.android.job.Gallery.Access.Inside
import tools.tinybench.android.job.Gallery.Access.Kept
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind

/** The gallery, with a stand-in for what Android remembers. The real pickers are for trying by hand. */
class GalleryTest {
    @get:Rule val screen = createEmptyComposeRule(StandardTestDispatcher())
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "gallery-test")
    private val android = Pretend()
    private val gallery = Gallery(android)
    private lateinit var app: ActivityScenario<MainActivity>
    private lateinit var model: AppModel

    /** Keeps [most] photos and folders, and forgets the oldest, as Android does. */
    private class Pretend(var most: Int = 100) : Gallery.Access {
        val all = mutableListOf<Kept>()
        val refused = mutableSetOf<Uri>()
        /** By folder: null is the chosen one itself. */
        val folders = mutableMapOf<Uri, Map<String?, List<Inside>>>()
        private var clock = 0L

        override fun kept() = all.toList()
        override fun keep(uri: Uri): Boolean {
            if (uri in refused) return false
            all.removeAll { it.uri == uri }
            all += Kept(uri, uri in folders, ++clock)
            while (all.size > most) all.removeAt(0)
            return true
        }
        override fun letGo(uri: Uri) { all.removeAll { it.uri == uri } }
        override fun inside(tree: Uri, folder: String?) = folders[tree]?.get(folder) ?: throw IOException("gone")
        override fun nameOf(tree: Uri) = if (folders[tree].isNullOrEmpty()) throw IOException("gone") else tree.lastPathSegment
        override fun thumbnail(uri: Uri) = picture(uri, 100)
        override fun picture(uri: Uri, longest: Int) = try { ImageFiles.picture(ImageDecoder.createSource(File(uri.path!!)), longest) } catch (_: Exception) { null }
    }

    @Before fun start() { folder.mkdirs(); Gallery.one = gallery }
    @After fun clean() { if (::app.isInitialized) app.close(); Gallery.one = null; folder.deleteRecursively() }

    private fun photo(name: String, color: Int = Color.RED) = File(folder, name).also { file ->
        file.outputStream().use { out -> createBitmap(300, 200).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, out) }
    }.toUri()
    private fun inside(name: String, mime: String = "image/jpeg", date: Long = 0) = Inside(name, File(folder, name).toUri(), name, mime, date)
    private fun camera(vararg all: Pair<String?, List<Inside>>) = "content://test/tree/Camera".toUri().also { android.folders[it] = mapOf(*all); android.keep(it) }
    private fun look() = InstrumentationRegistry.getInstrumentation().runOnMainSync { runBlocking { gallery.look() } }
    private fun add(vararg uris: Uri): Gallery.Added {
        var added: Gallery.Added? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { added = runBlocking { gallery.add(uris.toList()) } }
        return added!!
    }

    private fun open(kind: ToolKind? = null) {
        app = ActivityScenario.launch(MainActivity::class.java)
        app.onActivity { model = ViewModelProvider(it)[AppModel::class.java]; if (kind == null) model.place = Place.GALLERY else model.open(kind) }
        screen.waitUntil(20_000) { gallery.isReady || kind != null }
    }
    private fun photos() = screen.onAllNodesWithTag("gallery-photo")
    private fun waitForPhotos(count: Int) { screen.waitUntil(20_000) { photos().fetchSemanticsNodes().size == count } }

    @Test fun newestPhotosComeFirstAlsoFromFoldersInFolders() {
        camera(
            null to listOf(inside("old.jpg", date = 1), inside("deep", Document.MIME_TYPE_DIR), inside(".thumbnails", Document.MIME_TYPE_DIR), inside("film.mp4", "video/mp4"), inside("logo.svg", "image/svg+xml"), inside(".hidden.jpg")),
            "deep" to listOf(inside("new.png", "image/png", 9), inside("deep", Document.MIME_TYPE_DIR), inside("locked", Document.MIME_TYPE_DIR)),
            ".thumbnails" to listOf(inside("small.jpg", date = 5)),
        )
        add(photo("one.jpg"))
        assertEquals(listOf("new.png", null, "old.jpg"), gallery.photos.map { it.name })
        assertEquals("Camera", gallery.folders.single().name)
        assertFalse(gallery.isCut)
    }

    @Test fun aHugeFolderIsCutAndSaysSo() {
        camera(null to List(Gallery.MOST_PHOTOS + 1) { inside("$it.jpg", date = it.toLong()) })
        look()
        assertEquals(Gallery.MOST_PHOTOS, gallery.photos.size)
        assertTrue(gallery.isCut)
    }

    @Test fun saysWhatAndroidDidNotKeep() {
        android.most = 2
        val all = List(4) { photo("$it.jpg") }
        android.refused += all[3]
        assertEquals(Gallery.Added(0, 0), add(all[0], all[1]))
        assertEquals(Gallery.Added(1, 1), add(all[2], all[3]))
        assertEquals(setOf(all[1], all[2]), gallery.photos.map { it.uri }.toSet())
    }

    @Test fun countsWhatFallsOutOfOneLargeAdd() {
        android.most = 2
        assertEquals(Gallery.Added(0, 3), add(*Array(5) { photo("$it.jpg") }))
    }

    @Test fun removingForgetsThePhotoButKeepsTheFile() {
        val uri = photo("one.jpg"); add(uri)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { runBlocking { gallery.remove(listOf(uri)) } }
        assertTrue(gallery.isEmpty)
        assertTrue(File(uri.path!!).exists())
    }

    @Test fun aLostFolderStaysAndCanBeRemoved() {
        val lost = "content://test/tree/Lost".toUri()
        android.folders[lost] = emptyMap(); android.keep(lost)
        open()
        screen.onNodeWithTag("gallery-problem").performScrollTo().assertExists()
        screen.onNodeWithText("Lost").performScrollTo().performClick()
        screen.onNodeWithTag("remove-folder").performScrollTo().performClick()
        screen.waitUntil(10_000) { gallery.isEmpty }
        screen.onNodeWithTag("gallery-empty").performScrollTo().assertExists()
    }

    @Test fun lookAtPhotosAndSwipeUnlessZoomedIn() {
        repeat(3) { add(photo("$it.jpg")) }
        open()
        waitForPhotos(3)
        screen.onNodeWithContentDescription("Photo 1").performClick()
        screen.onNodeWithTag("photo-of").assertTextEquals("1 of 3")
        screen.onNodeWithTag("gallery-viewer").performTouchInput { swipeLeft() }
        screen.waitForIdle()
        screen.onNodeWithTag("photo-of").assertTextEquals("2 of 3")
        screen.waitUntil(10_000) { screen.onAllNodesWithContent("Photo 2") }
        screen.onNodeWithTag("gallery-viewer").performTouchInput { doubleClick() }
        screen.waitForIdle()
        screen.onNodeWithTag("gallery-viewer").performTouchInput { swipeLeft() }
        screen.waitForIdle()
        screen.onNodeWithTag("photo-of").assertTextEquals("2 of 3")
        screen.onNodeWithContentDescription("Next photo").performClick()
        screen.waitForIdle()
        screen.onNodeWithTag("photo-of").assertTextEquals("3 of 3")
        screen.onNodeWithContentDescription("Next photo").assertIsNotEnabled()
        screen.onNodeWithTag("remove-photos").performClick()
        screen.waitUntil(10_000) { gallery.photos.size == 2 }
        screen.onNodeWithTag("photo-of").assertTextEquals("2 of 2")
    }
    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithContent(name: String) =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()

    @Test fun aDeletedPhotoSaysSoAndGoes() {
        val uri = photo("one.jpg"); add(uri); File(uri.path!!).delete()
        open()
        waitForPhotos(1)
        photos()[0].performClick()
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("photo-gone").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("remove-photos").performClick()
        screen.waitUntil(10_000) { model.galleryView.opened == null && gallery.isEmpty }
        assertNull(model.job)
    }

    @Test fun chosenPhotosStartAToolInTheOrderTheyWereTapped() {
        val all = List(3) { photo("$it.jpg") }
        all.forEach { add(it) }
        open()
        waitForPhotos(3)
        photos()[2].performTouchInput { longClick() }
        photos()[0].performClick()
        screen.onNodeWithTag("chosen-count").assertTextEquals("2 selected")
        screen.onNodeWithTag("use-photos").performClick()
        assertEquals(listOf(all[0], all[2]), model.picked)
        assertFalse(model.galleryView.isChoosing)
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("choose-image-compressor").fetchSemanticsNodes().isNotEmpty() }
        screen.onNodeWithTag("choose-image-compressor").performScrollTo().performClick()
        screen.waitUntil(20_000) { model.job!!.items.map { it.name } == listOf("0.jpg", "2.jpg") && model.job!!.canRun }
    }

    @Test fun aToolTakesSeveralPhotosFromTheGallery() {
        repeat(3) { add(photo("$it.jpg")) }
        open(ToolKind.COMPRESS)
        screen.onNodeWithTag("add-gallery").performScrollTo().performClick()
        waitForPhotos(3)
        screen.onNodeWithTag("add-chosen").assertIsNotEnabled()
        photos()[1].performClick(); photos()[0].performClick()
        app.recreate()
        waitForPhotos(3)
        screen.onNodeWithTag("add-chosen").assertTextEquals("Add 2 photos").assertIsEnabled().performClick()
        screen.waitUntil(20_000) { model.job!!.items.map { it.name } == listOf("1.jpg", "2.jpg") && model.job!!.items.all { it.state is ToolJob.State.Photo } }
        photos().assertCountEquals(0)
    }

    @Test fun aToolForOnePhotoTakesTheFirstTap() {
        add(photo("one.jpg"))
        open(ToolKind.CROP)
        screen.onNodeWithTag("add-gallery").performScrollTo().performClick()
        waitForPhotos(1)
        screen.onAllNodesWithTag("add-chosen").assertCountEquals(0)
        photos()[0].performClick()
        screen.waitUntil(20_000) { model.job!!.crop != null }
    }
}
