package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import tools.tinybench.android.core.Cover
import tools.tinybench.android.core.IdPhoto
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.Model
import tools.tinybench.android.core.Spot
import tools.tinybench.android.core.Upscaler
import tools.tinybench.android.job.ModelShelf
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind

/** The tools whose models people download. Here the models come from build/models: scripts/get-models.ps1. */
class ModelToolsTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    private val folder by lazy { File(screen.activity.cacheDir, "model-test").apply { mkdirs() } }
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val shelf get() = ModelShelf.of(screen.activity)
    private val job get() = model.job!!

    @Before fun start() = empty()
    @After fun clean() { empty(); folder.deleteRecursively() }
    private fun empty() = screen.runOnUiThread { Model.entries.forEach(shelf::remove) }

    private fun asset(name: String, to: String = name) = File(folder, to).also { file -> assets.open(name).use { from -> file.outputStream().use(from::copyTo) } }
    private fun take(file: File) = screen.runOnUiThread { runBlocking { shelf.take(Uri.fromFile(file), screen.activity.contentResolver) } }
    private fun add(vararg all: Model) = all.forEach { take(asset(it.fileName)) }
    private fun save(picture: Bitmap, name: String) = File(folder, name).also { file ->
        file.outputStream().use { picture.compress(if (name.endsWith("png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it) }
    }

    private fun open(kind: ToolKind, vararg files: File) {
        screen.runOnUiThread { model.open(kind, files.map(Uri::fromFile)) }
        screen.waitUntil(60_000) { job.items.none { it.state == ToolJob.State.Reading } && (kind != ToolKind.COVER_FACES || job.covering != null) }
    }

    private fun run() {
        screen.onNodeWithTag("run").assertIsEnabled().performClick()
        finish()
    }
    private fun finish() {
        screen.waitUntil(240_000) { !job.isWorking && (job.isFinished || job.problem != null) }
        assertEquals(null, job.problem)
    }

    private fun results() = job.outputs.map { it.file }
    private fun picture(file: File) = BitmapFactory.decodeFile(file.path)!!

    /** How far apart two pictures are, on average, from 0 to 255. */
    private fun difference(one: Bitmap, other: Bitmap, x: IntRange = 0 until one.width, y: IntRange = 0 until one.height): Double {
        var sum = 0L; var count = 0
        for (row in y step 2) for (column in x step 2) {
            val a = one.getPixel(column, row); val b = other.getPixel(column, row)
            sum += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)); count += 3
        }
        return sum.toDouble() / count
    }

    @Test fun keepsOnlyTheRealModels() {
        val file = asset(Model.FACES.fileName, "renamed (1).bin")
        assertEquals(Model.FACES, screen.runOnUiThread<Model> { runBlocking { shelf.take(Uri.fromFile(file), screen.activity.contentResolver) } })
        assertEquals(setOf(Model.FACES), shelf.ready)
        val cut = File(folder, "cut.onnx").apply { writeBytes(asset(Model.PLATES.fileName).readBytes().copyOf(1_000_000)) }
        val large = File(folder, "large.onnx").apply { writeBytes(ByteArray(9_000_000)) }
        for ((bad, kind) in listOf(cut to ModelShelf.Problem.Kind.WRONG_FILE, large to ModelShelf.Problem.Kind.WRONG_FILE, File(folder, "none") to ModelShelf.Problem.Kind.UNREADABLE)) {
            val problem = assertThrows(ModelShelf.Problem::class.java) { runBlocking { shelf.take(Uri.fromFile(bad), screen.activity.contentResolver) } }
            assertEquals(kind, problem.kind)
        }
        assertEquals(listOf(Model.FACES.fileName), File(screen.activity.filesDir, "models").list()!!.toList())
        screen.runOnUiThread { shelf.remove(Model.FACES) }
        assertEquals(emptySet<Model>(), shelf.ready)
    }

    @Test fun findsAFaceByItselfAndCoversIt() {
        val portrait = asset("portrait.jpg")
        ExifInterface(portrait).apply { setLatLong(52.37, 4.89); saveAttributes() }
        open(ToolKind.COVER_FACES, portrait)
        screen.onNodeWithTag("model-FACES").assertExists()
        assertEquals(0, job.covering!!.photo.marks.size)
        add(Model.FACES)
        screen.runOnUiThread { job.covering!!.look() }
        screen.waitUntil(60_000) { Spot.Kind.FACE in job.covering!!.photo.checked }
        screen.onNodeWithTag("model-FACES").assertDoesNotExist()
        val face = job.covering!!.photo.marks.single().spot
        assertTrue("$face", 620f in face.x..face.right && 420f in face.y..face.bottom)
        run()
        val (before, after) = picture(portrait) to picture(results().single())
        assertEquals(before.width to before.height, after.width to after.height)
        val inside = face.x.toInt() + 20..face.right.toInt() - 20 to (face.y.toInt() + 20..face.bottom.toInt() - 20)
        assertTrue(difference(before, after, inside.first, inside.second) > 8)
        assertTrue(difference(before, after, 0..150, 0..150) < 3)
        assertEquals(null, ExifInterface(results().single()).latLong)
    }

    @Test fun coversByHandWithoutAModel() {
        val photo = Samples.photo(folder, "street.jpg")
        open(ToolKind.COVER_FACES, photo)
        // Nobody looked at it yet, so it asks first.
        screen.onNodeWithTag("run").performClick()
        screen.onNodeWithTag("not-checked").assertExists()
        assertFalse(job.isWorking)
        screen.onNodeWithText(screen.activity.getString(R.string.go_back)).performClick()
        screen.waitUntil(10_000) { job.covering!!.shown != null }
        screen.onNodeWithTag("cover-stage").performTouchInput { down(center); moveBy(Offset(40f, 40f)); moveBy(Offset(60f, 60f)); up() }
        val mark = screen.runOnIdle { job.covering!!.photo.marks.single() }
        assertEquals(Spot.Kind.OWN, mark.spot.kind)
        // The middle of the photo is where the drag began.
        assertEquals(600f, mark.spot.x, 12f); assertEquals(400f, mark.spot.y, 12f)
        screen.runOnUiThread { job.covering!!.set(Cover(Cover.Way.FILL, color = Color.GREEN)) }
        run()
        val made = picture(results().single())
        val middle = made.getPixel((mark.spot.x + mark.spot.width / 2).toInt(), (mark.spot.y + mark.spot.height / 2).toInt())
        assertTrue(Color.green(middle) > 240 && Color.red(middle) < 15)
    }

    @Test fun aTapOnABoxTakesItAway() {
        open(ToolKind.COVER_FACES, Samples.photo(folder, "street.jpg"))
        screen.runOnUiThread { job.covering!!.drawInTheMiddle() }
        screen.onNodeWithTag("cover-stage").performTouchInput { click(center) }
        assertEquals(0, screen.runOnIdle { job.covering!!.photo.marks.size })
    }

    /** What the plate model learned from: white signs on blue. */
    @Test fun findsALicensePlate() {
        add(Model.FACES, Model.PLATES)
        val street = createBitmap(960, 720).also { picture ->
            Canvas(picture).apply {
                drawColor(Color.rgb(120, 125, 130))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.color = Color.rgb(30, 30, 34); drawRect(230f, 200f, 730f, 620f, paint)
                paint.color = Color.rgb(20, 70, 180); drawRoundRect(380f, 480f, 580f, 544f, 8f, 8f, paint)
                paint.color = Color.WHITE; paint.textSize = 46f; paint.isFakeBoldText = true; paint.textAlign = Paint.Align.CENTER
                drawText("京A·12345", 480f, 529f, paint)
            }
        }
        open(ToolKind.COVER_FACES, save(street, "car.png"))
        screen.runOnUiThread { job.covering!!.findPlates(true) }
        screen.waitUntil(60_000) { job.covering!!.photo.checked.size == 2 }
        val plates = job.covering!!.photo.marks.filter { it.spot.kind == Spot.Kind.PLATE }.map { it.spot }
        assertTrue("$plates", plates.any { 480f in it.x..it.right && 512f in it.y..it.bottom && it.width < 320 })
        screen.runOnUiThread { job.covering!!.findPlates(false) }
        assertTrue(job.covering!!.photo.marks.none { it.spot.kind == Spot.Kind.PLATE })
    }

    private fun drawing(width: Int, height: Int, isClear: Boolean) = createBitmap(width, height).also { picture ->
        Canvas(picture).apply {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            if (!isClear) for (x in 0 until width) { paint.color = Color.rgb(43 + 189 * x / width, 93 + 99 * x / width, 138 - 16 * x / width); drawRect(x.toFloat(), 0f, x + 1f, height.toFloat(), paint) }
            paint.color = Color.WHITE; paint.textSize = height / 6f; drawText("Upscale 42", width * 0.08f, height * 0.35f, paint)
            paint.color = Color.rgb(17, 17, 17); paint.strokeWidth = 1f
            for (x in 10 until width step 9) drawLine(x.toFloat(), height * 0.5f, x + 20f, height * 0.9f, paint)
            paint.color = Color.rgb(192, 57, 43); drawCircle(width * 0.8f, height * 0.7f, height * 0.15f, paint)
        }
    }

    @Test fun enlargesAPhotoFourTimes() {
        // Two tiles wide, so a line between them would be found too.
        val small = drawing(300, 200, false)
        open(ToolKind.UPSCALE, save(small, "pic.png"))
        screen.onNodeWithTag("run").assertIsNotEnabled()
        screen.onNodeWithTag("model-UPSCALE_PHOTO").assertExists()
        add(Model.UPSCALE_PHOTO)
        run()
        val file = results().single()
        val made = picture(file)
        assertEquals("pic, 4x.png", file.name)
        assertEquals(1200 to 800, made.width to made.height)
        val back = ImageResizer.scaled(made, 300, 200)
        assertTrue("${difference(small, back)}", difference(small, back) < 6)
        // Where the tiles meet, it is as good as elsewhere.
        assertTrue(difference(small, back, 220..228) < 9)
    }

    @Test fun enlargesADrawingTwiceAndKeepsItSeeThrough() {
        add(Model.UPSCALE_ART)
        open(ToolKind.UPSCALE, save(drawing(200, 140, true), "art.png"))
        screen.runOnUiThread { job.options = job.options.copy(upscaler = Upscaler.Kind.ART, times = 2) }
        run()
        val made = picture(results().single())
        assertEquals(400 to 280, made.width to made.height)
        assertEquals(0, Color.alpha(made.getPixel(3, 3)))
        assertEquals(255, Color.alpha(made.getPixel(320, 196)))
        assertTrue(Color.red(made.getPixel(320, 196)) > 150)
    }

    @Test fun makesAPassportPhotoAndASheet() {
        val portrait = asset("portrait.jpg")
        // Chosen before the model is there.
        open(ToolKind.ID_PHOTO, portrait)
        screen.onNodeWithTag("run").assertIsNotEnabled()
        screen.onNodeWithTag("model-FACES").assertExists()
        val file = asset(Model.FACES.fileName)
        screen.runOnUiThread { runBlocking { job.takeModel(Uri.fromFile(file), Model.FACES) } }
        screen.waitUntil(90_000) { job.posing != null || job.problem != null }
        screen.waitUntil(60_000) { job.posing != null }
        val now = job.posing!!
        // As on the website: this head leans by about 5 degrees, and the rest is right.
        assertTrue("${Math.toDegrees(now.found.face.angle)}", abs(Math.toDegrees(now.found.face.angle)) in 3.0..8.0)
        assertTrue(now.checks.take(2).all { it.isRight == true })
        screen.onNodeWithTag("id-checks").performScrollTo().assertExists()
        run()
        val (photo, sheet) = results()
        assertEquals(listOf("us-passport-photo.jpg", "us-passport-sheet-4x6.jpg"), listOf(photo.name, sheet.name))
        val made = picture(photo)
        assertEquals(600 to 600, made.width to made.height)
        for (x in listOf(18, 582)) assertTrue(Color.red(made.getPixel(x, 18)) > 245 && Color.blue(made.getPixel(x, 18)) > 245)
        assertTrue(Color.blue(made.getPixel(300, 300)) < 245)
        picture(sheet).let { assertEquals(1800 to 1200, it.width to it.height) }
        for (one in listOf(photo, sheet)) assertEquals(listOf<Byte>(1, 1, 44, 1, 44), one.readBytes().slice(13..17))
    }

    @Test fun everyDocumentFitsThePortrait() {
        add(Model.FACES)
        open(ToolKind.ID_PHOTO, asset("portrait.jpg"))
        screen.waitUntil(60_000) { job.posing != null }
        val now = job.posing!!
        for (document in IdPhoto.Document.entries) {
            screen.runOnUiThread { now.document = document }
            screen.waitForIdle()
            assertTrue(document.slug, now.checks.first().isRight == true)
            now.make().let { assertEquals(document.slug, document.wide to document.tall, it.width to it.height); assertEquals(document.background, it.getPixel(4, 4)) }
        }
    }

    @Test fun saysWhenThereIsNoFace() {
        add(Model.FACES)
        open(ToolKind.ID_PHOTO, save(createBitmap(800, 1000).apply { eraseColor(Color.rgb(136, 136, 170)) }, "wall.jpg"))
        assertEquals(ToolJob.State.Failed(R.string.no_face), job.items.single().state)
        open(ToolKind.ID_PHOTO, Samples.broken(folder, "broken.jpg"))
        assertEquals(ToolJob.State.Failed(R.string.cant_read), job.items.single().state)
    }
}
