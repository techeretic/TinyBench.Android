package tools.tinybench.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfPage
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.SplitWay
import tools.tinybench.android.core.TurnWhich

/** Ported from the iOS app's PDFSplitterTests, PDFRotatorTests and PDFOrganizerTests. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 35)
class PagesPdfTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir, "pages-test").apply { mkdirs() }
    private var made = 0

    init { PdfFiles.start(app) }

    @After fun clean() { folder.deleteRecursively() }

    private fun new() = File(folder, "out${made++}.pdf")
    private fun split(file: File, way: SplitWay) = PdfFiles.split(file, way.parts(PdfFiles.inspect(file).pages), { new() })
    private fun rotate(file: File, which: TurnWhich, by: Int) =
        new().let { PdfFiles.rotate(file, which.pages(PdfFiles.inspect(file)), by, it); Look(it) }
    private fun organize(file: File, vararg pages: PdfPage) = new().let { PdfFiles.organize(file, pages.toList(), it); Look(it) }

    /** Opens without a password, but its owner limits copying. */
    private fun limited(plain: File) = new().also { file ->
        PDDocument.load(plain.readBytes()).use {
            it.protect(StandardProtectionPolicy("owner", "", AccessPermission().apply { setCanExtractContent(false) }).apply { encryptionKeyLength = 128 })
            it.save(file)
        }
        assertTrue(Look(file).isEncrypted)
    }

    // Split

    @Test fun writesEachPartWithItsOwnPagesAndText() {
        val source = Samples.pdf(folder, "Lease.pdf", 5, "Lease")
        val before = source.readBytes()
        val parts = split(source, SplitWay.Ranges("4-5, 1", false))
        assertEquals(listOf(2, 1), parts.map { it.second.pages })
        assertEquals(listOf(listOf("Lease 4", "Lease 5"), listOf("Lease 1")), parts.map { Look(it.first).words })
        assertEquals(listOf("Lease 4", "Lease 5", "Lease 1"), Look(split(source, SplitWay.Ranges("4-5, 1", true)).single().first).words)
        assertEquals("a page can be in it twice", listOf("Lease 1", "Lease 1"), Look(split(source, SplitWay.Ranges("1, 1", true)).single().first).words)
        assertArrayEquals(before, source.readBytes())
    }

    @Test fun keepsRotationSizeAndLinksButNotLinksToPagesThatAreGone() {
        // The first page is in every part, so each copy must have its links.
        val parts = split(PdfSamples.links(folder), SplitWay.Ranges("1-2, 1-3, 1, 1-3", false)).map { Look(it.first) }
        val site = "https://example.com/"
        assertEquals(listOf(listOf("1", site), listOf("1", "2", site), listOf(site), listOf("1", "2", site)), parts.map { it.links[0] })
        parts.forEach { assertEquals(90, it.rotations[0]); assertEquals(300 to 700, it.shapes[0]) }
    }

    @Test fun linksGoToTheRightPageOfAPartThatStartsFurtherOn() {
        val parts = split(PdfSamples.turned(folder), SplitWay.Ranges("2-3, 2-5", false)).map { Look(it.first).links.toList() }
        assertEquals(listOf(listOf(listOf("1"), listOf()), listOf(listOf("1"), listOf(), listOf(), listOf())), parts)
    }

    @Test fun aPagesFileDoesNotHideTheOthers() {
        val source = Samples.pdf(folder, "Big.pdf", 200, "Big")
        val parts = split(source, SplitWay.EveryPage)
        assertEquals(200, parts.size)
        assertEquals(listOf("Big 150"), Look(parts[149].first).words)
        parts.forEach { assertFalse(Look.everything(it.first).contains("Count: 200")) }
    }

    // Rotate

    @Test fun sidewaysMeansWiderThanTallAsPeopleSeeIt() {
        assertEquals(listOf(3, 4), PdfFiles.inspect(PdfSamples.turned(folder)).sideways)
        assertEquals(emptyList<Int>(), PdfFiles.inspect(Samples.pdf(folder, "Square.pdf", 1, width = 300, height = 300)).sideways)
    }

    @Test fun addsToTheRotationAPageHas() {
        val source = PdfSamples.turned(folder)
        val before = Look(source)
        for ((turn, expected) in mapOf(90 to listOf(0, 180, 90, 180, 90), 180 to listOf(90, 270, 180, 270, 180), 270 to listOf(180, 0, 270, 0, 270))) {
            val result = rotate(source, TurnWhich.All, turn)
            assertEquals(expected, result.rotations)
            sameContent(before, result)
        }
    }

    @Test fun leavesTheOtherPagesAlone() {
        val source = PdfSamples.turned(folder)
        val sideways = rotate(source, TurnWhich.Sideways, 90)
        assertEquals(listOf(270, 90, 90, 180, 0), sideways.rotations)
        assertEquals("the sideways ones are upright", emptyList<Int>(), PdfFiles.inspect(sideways.file).sideways)
        assertEquals(listOf(0, 90, 0, 90, 90), rotate(source, TurnWhich.Chosen("1, 5"), 90).rotations)
    }

    @Test fun aPdfWithLimitsComesOutWithoutThem() {
        val plain = PdfSamples.turned(folder)
        val result = rotate(limited(plain), TurnWhich.Chosen("1-2"), 90)
        assertEquals(listOf(0, 180, 0, 90, 0), result.rotations)
        assertFalse(result.isEncrypted)
        sameContent(Look(plain), result)
    }

    @Test fun withoutPagesToTurnItIsTheSameFile() {
        val source = Samples.pdf(folder, "A.pdf", 2)
        assertArrayEquals(source.readBytes(), rotate(source, TurnWhich.Sideways, 90).file.readBytes())
    }

    private fun sameContent(before: Look, after: Look) {
        assertEquals(PdfSamples.WORDS, before.words)
        assertEquals(before.words, after.words)
        assertEquals(listOf(listOf("1", "2"), listOf("0", "2"), listOf(), listOf(), listOf()), after.links)
        assertEquals("Start 0, Later 2", after.bookmarks)
    }

    // Organize

    @Test fun movesTurnsAndLeavesOutPagesAndLinksStillGoToTheRightOne() {
        val plain = PdfSamples.turned(folder)
        for (source in listOf(plain, limited(plain))) {
            val result = organize(source, PdfPage(5), PdfPage(3, 90), PdfPage(1, 90), PdfPage(2))
            assertEquals(listOf("Five", "Three", "One", "Two"), result.words)
            assertEquals(listOf(0, 90, 0, 90), result.rotations)
            assertEquals(listOf(listOf(), listOf(), listOf("3", "1"), listOf("2", "1")), result.links)
            assertEquals("Start 2, Later 1", result.bookmarks)
            assertFalse(result.isEncrypted)
        }
    }

    @Test fun movesAllPagesAndKeepsWhatTheyShared() {
        val result = organize(PdfSamples.turned(folder), PdfPage(4), PdfPage(5), PdfPage(1), PdfPage(2, 180), PdfPage(3))
        assertEquals(listOf("Four", "Five", "One", "Two", "Three"), result.words)
        assertEquals(listOf(90, 0, 270, 270, 0), result.rotations)
        assertEquals(listOf(listOf(), listOf(), listOf("3", "4"), listOf("2", "4"), listOf()), result.links)
        assertEquals("Start 2, Later 4", result.bookmarks)
    }

    @Test fun aDeletedPageIsReallyGone() {
        val plain = PdfSamples.turned(folder)
        for (source in listOf(plain, limited(plain))) {
            val result = organize(source, PdfPage(1), PdfPage(2), PdfPage(4), PdfPage(5))
            assertEquals(listOf("One", "Two", "Four", "Five"), result.words)
            assertEquals(listOf(listOf("1"), listOf("0"), listOf(), listOf()), result.links)
            assertEquals("Start 0", result.bookmarks)
            val everything = Look.everything(result.file)
            assertTrue(everything.contains("(One)"))
            assertFalse(everything.contains("(Three)"))
            assertFalse(everything.contains("Later"))
        }
    }

    @Test fun nothingElseLeadsToADeletedPage() {
        val source = PdfSamples.tangled(folder)
        assertTrue("the test can see it", Look.everything(source).contains("(Secret)"))
        val files = listOf(organize(source, PdfPage(1)).file, split(source, SplitWay.EveryPage)[0].first)
        for (file in files) {
            val look = Look(file)
            assertEquals(listOf("name: Jane"), look.fields)
            assertEquals(listOf(listOf("https://example.com/")), look.links)
            assertFalse(Look.everything(file).contains("(Secret)"))
        }
    }

    @Test fun bookmarksInsideADeletedPagesBookmarkMoveUp() {
        val source = PdfSamples.chapters(folder)
        assertEquals("Part 0 (One 0, Two 1 (Two and a half 2)), Empty -", Look(source).bookmarks)
        assertEquals("Part 1 (One 1, Two and a half 0), Empty -", organize(source, PdfPage(3), PdfPage(1)).bookmarks)
        assertEquals("Two and a half 0, Empty -", organize(source, PdfPage(3)).bookmarks)
    }

    @Test fun leavesNothingBehindWhenItCannotFinish() {
        val source = Samples.pdf(folder, "A.pdf", 2)
        fun fails(kind: PdfProblem.Kind, work: () -> Unit) = assertEquals(kind, assertThrows(PdfProblem::class.java, work).kind)
        fails(PdfProblem.Kind.UNREADABLE) { PdfFiles.organize(source, listOf(PdfPage(6)), new()) }
        fails(PdfProblem.Kind.EMPTY) { PdfFiles.organize(source, emptyList(), new()) }
        fails(PdfProblem.Kind.UNREADABLE) { PdfFiles.split(source, listOf(listOf(1), listOf(9)), { new() }) }
        var asked = 0
        assertThrows(CancellationException::class.java) {
            PdfFiles.split(source, listOf(listOf(1), listOf(2)), { new() }) { if (++asked == 2) throw CancellationException() }
        }
        assertEquals(listOf("A.pdf"), folder.list()!!.toList())
    }
}
