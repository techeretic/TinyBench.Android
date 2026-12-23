package tools.tinybench.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfInfo
import tools.tinybench.android.core.PdfProblem

@RunWith(AndroidJUnit4::class)
class PdfInfoTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "info-test").apply { mkdirs() }
    private val to = File(folder, "made.pdf")

    @After fun clean() { folder.deleteRecursively() }

    /** With details in all the places where apps put them. The words that must be gone afterwards start with "secret". */
    private fun talkative(): File {
        fun stream(text: String) = "<< /Type /Metadata /Subtype /XML /Length ${text.length} >>\nstream\n$text\nendstream"
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R /Metadata 5 0 R >>", "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 300] /Metadata 6 0 R /PieceInfo << /App << /Private (secret-piece) >> >> >>",
            "<< /Title (secret-title) /Author (secret-author) /Company (secret-company) /CreationDate (D:20240102030405+05'00') >>",
            stream("<x>secret-copy</x>"), stream("<x>secret-page</x>"),
        )
        return PdfSamples.write(objects, File(folder, "talkative.pdf")).apply { writeText(readText(Charsets.ISO_8859_1).replace("/Root 1 0 R", "/Root 1 0 R /Info 4 0 R"), Charsets.ISO_8859_1) }
    }

    @Test fun readsWhatItSays() {
        val found = PdfInfo.read(talkative())
        assertEquals(listOf("secret-title", "secret-author", "", ""), found.info.run { listOf(title, author, subject, keywords) })
        assertTrue(found.hasMore && found.hasCopy && !found.isEmpty)
        assertEquals(0, found.info.created!!.second)
    }

    @Test fun changesOnlyWhatSomeoneChanged() {
        val file = talkative()
        val new = PdfInfo.read(file).info.copy(title = "Ünïcode 計画 👍", author = " ", keywords = "a, b", modified = LocalDateTime.of(2025, 6, 7, 8, 9))
        PdfInfo.write(file, new, to)
        val made = PdfInfo.read(to)
        assertEquals(new.copy(author = ""), made.info)
        assertFalse(made.hasCopy)
        PdfFiles.open(to).use { document ->
            // Not touched, so still with its seconds and in its own time zone.
            assertEquals("D:20240102030405+05'00'", document.documentInformation.cosObject.getString("CreationDate"))
            assertEquals("secret-company", document.documentInformation.getCustomMetadataValue("Company"))
        }
        val bytes = to.readText(Charsets.ISO_8859_1)
        assertFalse("secret-author" in bytes || "secret-copy" in bytes)
    }

    @Test fun removesEverything() {
        PdfInfo.write(talkative(), null, to)
        assertTrue(PdfInfo.read(to).isEmpty)
        assertFalse("secret" in to.readText(Charsets.ISO_8859_1))
        assertEquals(1, PdfFiles.inspect(to).pages)
    }

    @Test fun badFilesAreRefusedAndLeaveNothing() {
        val broken = File(folder, "broken.pdf").apply { writeText("%PDF-1.7 nothing") }
        val locked = Samples.lockedPdf(folder, "locked.pdf", "secret")
        for ((file, kind) in listOf(broken to PdfProblem.Kind.UNREADABLE, locked to PdfProblem.Kind.PROTECTED)) {
            val problem = runCatching { PdfInfo.write(file, null, to) }.exceptionOrNull() as? PdfProblem
            assertEquals(kind, problem?.kind)
            assertFalse(to.exists())
        }
    }
}
