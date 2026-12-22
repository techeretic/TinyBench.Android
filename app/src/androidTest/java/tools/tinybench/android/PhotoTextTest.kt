package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.core.PhotoText
import tools.tinybench.android.core.PhotoText.Language
import tools.tinybench.android.core.apart

class PhotoTextTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext.also { PdfFiles.start(it) }

    private fun picture(lines: List<String>, size: Float = 48f, ink: Int = Color.BLACK, paper: Int = Color.WHITE, turn: Float = 0f): Bitmap {
        val picture = createBitmap(1600, 1200)
        val canvas = Canvas(picture)
        canvas.drawColor(paper)
        canvas.rotate(turn, 800f, 600f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = size; typeface = Typeface.SERIF }
        lines.forEachIndexed { index, line -> canvas.drawText(line, 120f, 200 + index * size * 1.6f, paint) }
        return picture
    }

    private fun read(picture: Bitmap, language: Language = Language.ENGLISH): String {
        val start = SystemClock.elapsedRealtime()
        return PhotoText(context, language).use { it.read(picture) }.also { Log.i("PhotoText", "${SystemClock.elapsedRealtime() - start} ms: $it") }
    }

    @Test fun readsPlainText() {
        val lines = listOf("The quick brown fox jumps", "over the lazy dog, 14 times.", "Total: $51.25 (paid)")
        assertEquals(lines, read(picture(lines)).lines().filter { it.isNotEmpty() })
    }

    @Test fun readsSmallLightAndTiltedText() {
        val lines = listOf("Meeting notes from Tuesday", "Please bring your own laptop")
        for (picture in listOf(picture(lines, size = 24f), picture(lines, ink = Color.WHITE, paper = Color.rgb(20, 60, 90)), picture(lines, turn = 3f))) {
            assertEquals(lines, read(picture).lines().filter { it.isNotEmpty() })
        }
    }

    @Test fun readsOtherLanguages() {
        assertEquals("Größe und Übergabe für Müller", read(picture(listOf("Größe und Übergabe für Müller")), Language.GERMAN))
        assertEquals("Le café était fermé à Noël", read(picture(listOf("Le café était fermé à Noël")), Language.FRENCH))
        assertEquals("El niño comió una piña mañana", read(picture(listOf("El niño comió una piña mañana")), Language.SPANISH))
    }

    @Test fun findsNothingInAPictureWithoutText() {
        assertEquals("", read(picture(emptyList())))
        val noise = createBitmap(800, 600).also { picture ->
            val random = java.util.Random(1)
            picture.setPixels(IntArray(800 * 600) { Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }, 0, 800, 0, 0, 800, 600)
        }
        assertEquals("", read(noise))
    }

    @Test fun tellsHowFarItIs() {
        val told = mutableListOf<Float>()
        PhotoText(context, Language.ENGLISH) { told += it }.use { it.read(picture(List(12) { "Line number $it of this page" })) }
        assertTrue("$told", told.size > 2 && told.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test fun stopsWhenAskedTo() {
        class Stop : Exception()
        PhotoText(context, Language.ENGLISH) { if (it > 0.2f) throw Stop() }.use { reader ->
            assertThrows(Stop::class.java) { reader.read(picture(List(12) { "Line number $it of this page" })) }
        }
    }

    @Test fun readsTheScansInAPdf() {
        val folder = java.io.File(context.cacheDir, "photo-text-test").apply { mkdirs() }
        val file = java.io.File(folder, "scans.pdf")
        val document = PdfDocument()
        for (number in 1..3) {
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create())
            if (number == 1) page.canvas.drawText("This page is text", 60f, 80f, Paint().apply { textSize = 14f }.apart("This page is text"))
            else page.canvas.drawBitmap(picture(if (number == 2) listOf("This page is a scan") else emptyList(), size = 90f, paper = Color.rgb(235, 230, 220)), null, Rect(0, 0, 595, 842), null)
            document.finishPage(page)
        }
        file.outputStream().use(document::writeTo)
        document.close()
        val first = PdfText.read(file)
        assertEquals(listOf(2, 3), first.scans)
        val told = mutableListOf<Float>()
        val all = PhotoText(context, Language.ENGLISH).use { first.readingScans(file, { told += it }, it::read) }
        assertEquals("This page is text\n\nThis page is a scan", all.joined(false))
        assertEquals(listOf(3), all.scans)
        assertEquals(listOf(0f, 0.5f), told)
        folder.deleteRecursively()
    }
}
