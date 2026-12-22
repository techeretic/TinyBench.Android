package tools.tinybench.android

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.PdfProblem

/** Ported from the iOS app's PDFMergerTests. Results are read with Android's own reader, not with PdfBox. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 35)
class PdfTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir, "pdf-test").apply { mkdirs() }
    private val out = File(folder, "out.pdf")

    init { PdfFiles.start(app) }

    @After fun clean() { folder.deleteRecursively() }

    private fun words(file: File): List<String> =
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { reader ->
            List(reader.pageCount) { number -> reader.openPage(number).use { page -> page.textContents.joinToString("") { it.text }.trim() } }
        }

    private fun fails(kind: PdfProblem.Kind, work: () -> Unit) = assertEquals(kind, assertThrows(PdfProblem::class.java, work).kind)

    @Test fun joinsFilesInTheOrderGivenAndKeepsTheirText() {
        val lease = Samples.pdf(folder, "Lease.pdf", 2, "Lease")
        val plan = Samples.pdf(folder, "Plan.pdf", 1, "Plan")
        val summary = PdfFiles.merge(listOf(plan, lease), out)
        assertEquals(3, summary.pages)
        assertEquals(out.length(), summary.bytes)
        assertEquals(listOf("Plan 1", "Lease 1", "Lease 2"), words(out))
        assertEquals("nothing else may stay behind", setOf("Lease.pdf", "Plan.pdf", "out.pdf"), folder.list()!!.toSet())
    }

    @Test fun keepsPageSizesRotationAndLinks() {
        val wide = Samples.pdf(folder, "Wide.pdf", 2, width = 1000, height = 300)
        PDDocument.load(wide.readBytes()).use { document ->
            val page = document.getPage(0)
            page.rotation = 90
            page.annotations = listOf(
                PDAnnotationLink().apply {
                    rectangle = PDRectangle(10f, 10f, 50f, 20f)
                    action = PDActionURI().apply { uri = "https://example.com/" }
                },
                PDAnnotationLink().apply {
                    rectangle = PDRectangle(10f, 50f, 50f, 20f)
                    destination = PDPageFitDestination().also { it.page = document.getPage(1) }
                },
            )
            document.save(wide)
        }
        PdfFiles.merge(listOf(Samples.pdf(folder, "A.pdf", 1), wide), out)
        PDDocument.load(out).use { document ->
            val page = document.getPage(1)
            assertEquals(90, page.rotation)
            assertEquals(1000f to 300f, page.mediaBox.width to page.mediaBox.height)
            val (web, inside) = page.annotations.map { it as PDAnnotationLink }
            assertEquals("https://example.com/", (web.action as PDActionURI).uri)
            assertEquals(2, document.pages.indexOf((inside.destination as PDPageFitDestination).page))
        }
        PdfPages(out).use { assertEquals("turned on screen", 1000f / 300f, it.shape(1), 0.01f) }
    }

    @Test fun canUseTheSameFileTwice() {
        val file = Samples.pdf(folder, "A.pdf", 2, "A")
        PdfFiles.merge(listOf(file, file), out)
        assertEquals(listOf("A 1", "A 2", "A 1", "A 2"), words(out))
    }

    @Test fun saysWhenAFileIsNotAPdf() {
        fails(PdfProblem.Kind.UNREADABLE) { PdfFiles.inspect(Samples.broken(folder, "fake.pdf")) }
        fails(PdfProblem.Kind.UNREADABLE) { PdfFiles.inspect(File(folder, "nothing.pdf").apply { writeText("") }) }
    }

    @Test fun saysWhenAFileIsProtected() {
        for (password in listOf("open", "")) {
            val locked = Samples.lockedPdf(folder, "Locked.pdf", password)
            fails(PdfProblem.Kind.PROTECTED) { PdfFiles.inspect(locked) }
            fails(PdfProblem.Kind.PROTECTED) { PdfFiles.merge(listOf(locked), out) }
        }
    }

    @Test fun needsAtLeastOnePage() = fails(PdfProblem.Kind.EMPTY) { PdfFiles.merge(emptyList(), out) }

    @Test fun stopsWhenAsked() {
        val file = Samples.pdf(folder, "A.pdf", 2)
        var asked = 0
        assertThrows(CancellationException::class.java) {
            PdfFiles.merge(listOf(file, file, file), out) { if (++asked == 2) throw CancellationException() }
        }
        assertEquals(setOf("A.pdf"), folder.list()!!.toSet())
    }
}
