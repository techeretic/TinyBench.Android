package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.PageNumbers
import tools.tinybench.android.core.PageNumbers.Edge
import tools.tinybench.android.core.PageNumbers.Side
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfLocks
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.Watermark
import tools.tinybench.android.core.WatermarkDrawing

/** Ported from the iOS app's tests for page numbers, watermarks and passwords. Results are read with Android's own reader. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 35)
class StampTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir, "stamp-test").apply { mkdirs() }
    private val out = File(folder, "out.pdf")

    init { PdfFiles.start(app) }

    @After fun clean() { folder.deleteRecursively() }

    private class Paper(val box: PDRectangle, val crop: PDRectangle? = null, val turn: Int = 0)

    private fun box(left: Float, bottom: Float, right: Float, top: Float) = PDRectangle(left, bottom, right - left, top - bottom)

    /** Turned, cropped, away from the origin, and of mixed sizes. */
    private val papers = listOf(0, 90, 180, 270).flatMap { turn ->
        listOf(
            Paper(box(0f, 0f, 300f, 400f), turn = turn), Paper(box(100f, 150f, 400f, 550f), turn = turn),
            Paper(box(-100f, -150f, 200f, 250f), turn = turn), Paper(box(0f, 0f, 600f, 800f), box(100f, 150f, 400f, 450f), turn),
            Paper(box(0f, 0f, 842f, 1191f), turn = turn), Paper(box(0.5f, 0.25f, 612.5f, 792.75f), turn = turn),
        )
    }

    private fun source(papers: List<Paper>, content: String): File = File(folder, "source.pdf").also { file ->
        PDDocument().use { document ->
            for (paper in papers) {
                val page = PDPage(paper.box)
                paper.crop?.let { page.cropBox = it }
                page.rotation = paper.turn
                page.resources = PDResources().apply { put(com.tom_roush.pdfbox.cos.COSName.getPDFName("F"), PDType1Font.HELVETICA) }
                page.setContents(PDStream(document, content.byteInputStream()))
                document.addPage(page)
            }
            document.save(file)
        }
    }

    private fun <T> read(file: File, password: String? = null, use: (PdfRenderer.Page) -> T): List<T> {
        val open = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val reader = if (password == null) PdfRenderer(open) else PdfRenderer(open, LoadParams.Builder().setPassword(password).build())
        return reader.use { List(it.pageCount) { number -> it.openPage(number).use(use) } }
    }

    private fun words(file: File, password: String? = null) = read(file, password) { page -> page.textContents.joinToString(" ") { it.text }.trim() }

    private fun pictures(file: File) = read(file) { page ->
        Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    /** Where two pictures of the same page differ. */
    private fun changed(old: Bitmap, new: Bitmap): Rect {
        assertEquals(old.width to old.height, new.width to new.height)
        val area = Rect()
        val before = IntArray(old.width * old.height).also { old.getPixels(it, 0, old.width, 0, 0, old.width, old.height) }
        val after = IntArray(before.size).also { new.getPixels(it, 0, new.width, 0, 0, new.width, new.height) }
        for (place in before.indices) {
            if (before[place] != after[place] && Math.abs(Color.green(before[place]) - Color.green(after[place])) > 12) {
                area.union(place % old.width, place / old.width, place % old.width + 1, place / old.width + 1)
            }
        }
        return area
    }

    /** The number is in its corner, and all the rest looks the same as before. */
    private fun expectNumbers(source: File, edge: Edge, side: Side, what: String) {
        pictures(source).zip(pictures(out)).forEachIndexed { index, (old, new) ->
            val area = changed(old, new)
            val short = minOf(old.width, old.height)
            val margin = 28 * if (short > 842) short / 842f else minOf(short / 200f, 1f)
            val name = "$what, page ${index + 1}, $edge $side: $area on ${old.width} x ${old.height}"
            assertTrue(name, area.width() in 3..90 && area.height() in 5..20)
            assertEquals(name, margin, if (edge == Edge.TOP) area.top.toFloat() else (old.height - area.bottom).toFloat(), 4f)
            when (side) {
                Side.LEFT -> assertEquals(name, margin, area.left.toFloat(), 3f)
                Side.MIDDLE -> assertEquals(name, old.width / 2f, area.exactCenterX(), 3f)
                Side.RIGHT -> assertEquals(name, margin, (old.width - area.right).toFloat(), 3f)
            }
        }
    }

    @Test fun numbersAreUprightAndInTheRightCornerOfEveryPage() {
        val source = source(papers, "BT /F 24 Tf 210 260 Td (Words) Tj ET")
        for (edge in Edge.entries) for (side in Side.entries) {
            val made = PageNumbers(edge, side, PageNumbers.Style.PAGE, first = 47).add(source, out)
            assertEquals(papers.size, made.summary.pages)
            assertFalse(made.brokeSignature)
            expectNumbers(source, edge, side, "paper")
        }
        val words = words(out)
        assertTrue("$words", words.withIndex().all { (index, text) -> "Page ${index + 47}" in text })
        assertEquals("nothing else may stay behind", setOf("source.pdf", "out.pdf"), folder.list()!!.toSet())
    }

    /** What a page draws can leave everything after it moved, turned, flipped, clipped, see-through or hidden. */
    @Test fun numbersAreNotMovedByWhatAPageLeavesBehind() {
        val leftovers = listOf(
            "1 0 0 -1 0 400 cm", "q 0.1 0 0 0.1 50 50 cm", "q q q 0 1 -1 0 300 0 cm", "0.5 0 0 0.5 100 0 cm Q", "Q Q Q 2 0 0 2 0 0 cm Q",
            "q 0 0 10 10 re W n", "0 0 10 10 re W n", "BT /F 12 Tf 3 0 0 3 0 0 Tm", "BT /F 12 Tf 50 Tw 9 Tc 200 Tz 20 Ts 1 Tr",
            "BT /F 12 Tf 20 20 Td (never ends", "q q ET EMC EMC", "q 1 0 0 1 9 9 cm BI /W 4 /H 1 /BPC 8 /CS /G ID Q EI EI Q Q 1 0 0 1 9 9 cm",
            "% Q\n(Q) pop Q 1 0 0 1 30 30 cm Q", "] ) >> 1 0 0 1 40 40 cm",
        )
        for (content in leftovers) {
            val source = source(
                listOf(Paper(box(0f, 0f, 300f, 400f)), Paper(box(0f, 0f, 300f, 400f), turn = 90)), "BT /F 24 Tf 60 260 Td (Words) Tj ET $content",
            )
            PageNumbers(side = Side.RIGHT).add(source, out)
            expectNumbers(source, Edge.BOTTOM, Side.RIGHT, content)
        }
    }

    @Test fun numbersSkipTheCoverAndCopyWhenNothingIsLeft() {
        PageNumbers(skipsCover = true, style = PageNumbers.Style.TOTAL).add(Samples.pdf(folder, "a.pdf", 3, "A"), out)
        assertEquals(listOf("A 1", "A 2 1 of 2", "A 3 2 of 2"), words(out).map { it.replace(Regex("\\s+"), " ") })
        PageNumbers(skipsCover = true).add(Samples.pdf(folder, "b.pdf", 1, "B"), out)
        assertEquals(listOf("B 1"), words(out))
    }

    @Test fun watermarkIsInTheMiddleOfEveryPageAndFits() {
        val source = source(papers, "")
        for (direction in Watermark.Direction.entries) for (size in Watermark.Size.entries) {
            Watermark(direction = direction, size = size, strength = Watermark.Strength.STRONG).add(source, out)
            pictures(source).zip(pictures(out)).forEachIndexed { index, (old, new) ->
                val area = changed(old, new)
                val name = "$direction $size, page ${index + 1}: $area on ${old.width} x ${old.height}"
                assertEquals(name, old.width / 2f, area.exactCenterX(), old.width * 0.03f + 2)
                assertEquals(name, old.height / 2f, area.exactCenterY(), old.height * 0.03f + 2)
                assertTrue(name, area.left > old.width * 0.03 && area.top > old.height * 0.03)
                assertTrue(name, area.width() > old.width * 0.25)
            }
        }
    }

    @Test fun watermarkDrawsAnyLanguageAndCanBeFound() {
        for (text in listOf("DRAFT", "机密文件", "سري للغاية", "गोपनीय", "ความลับ", "Ünïcödé", "🔒 Draft")) {
            val mark = Watermark(text, strength = Watermark.Strength.STRONG)
            assertNull(text, mark.problem)
            val source = Samples.pdf(folder, "a.pdf", 1, "A")
            mark.add(source, out)
            assertTrue(text, changed(pictures(source)[0], pictures(out)[0]).width() > 60)
            assertTrue("the old text", words(out)[0].contains("A 1"))
        }
        Watermark("DRAFT").add(Samples.pdf(folder, "a.pdf", 1, "A"), out)
        assertTrue(words(out)[0], "DRAFT" in words(out)[0])
    }

    @Test fun watermarkIsAsStrongAndHasTheColorThatPeopleChose() {
        val source = source(listOf(Paper(box(0f, 0f, 600f, 800f))), "")
        for (ink in Watermark.Ink.entries) for (strength in Watermark.Strength.entries) {
            Watermark("███", ink = ink, strength = strength, direction = Watermark.Direction.STRAIGHT).add(source, out)
            val pixel = pictures(out)[0].getPixel(300, 400)
            fun mixed(part: (Int) -> Int) = 255 + (part(ink.color) - 255) * strength.alpha
            assertEquals("$ink $strength", mixed(Color::red), Color.red(pixel).toFloat(), 4f)
            assertEquals("$ink $strength", mixed(Color::blue), Color.blue(pixel).toFloat(), 4f)
        }
    }

    @Test fun watermarkSaysWhatIsWrongWithAText() {
        // Not one that phones use for a symbol of their own, as Samsung does with U+E123.
        val odd = String(Character.toChars(0x10FFF0))
        for (nothing in listOf("", "  \n", "\u200B\u200D", "\u2800")) assertEquals(Watermark.Problem.NothingToSee, Watermark(nothing).problem)
        assertEquals(Watermark.Problem.TooLong, Watermark("a".repeat(201)).problem)
        assertNull(Watermark("a".repeat(200)).problem)
        assertEquals(Watermark.Problem.CannotDraw(odd), Watermark("OK $odd").problem)
        assertFalse(WatermarkDrawing(Watermark("COPY")).isShrunk(595f, 842f))
        assertTrue(WatermarkDrawing(Watermark("one very long word: " + "a".repeat(150))).isShrunk(595f, 842f))
    }

    @Test fun stampsAddLittleToALongPdf() {
        val source = Samples.pdf(folder, "long.pdf", 200, "Long")
        Watermark("CONFIDENTIAL 机密").add(source, out)
        assertTrue("${out.length() - source.length()}", out.length() - source.length() < 200_000)
        PageNumbers().add(source, out)
        assertTrue("${out.length() - source.length()}", out.length() - source.length() < 300_000)
    }

    @Test fun stampsRefuseWhatTheOwnerForbids() {
        val locked = Samples.lockedPdf(folder, "locked.pdf", "")
        assertEquals(PdfProblem.Kind.PROTECTED, assertThrows(PdfProblem::class.java) { Watermark().add(locked, out) }.kind)
        assertFalse(out.exists())
    }

    @Test fun protectedNeedsThePasswordAndHasEveryPage() {
        val source = Samples.pdf(folder, "a.pdf", 3, "A")
        for (password in listOf("secret", "p@ss word~ \"\\()", "a".repeat(127))) {
            assertEquals(3, PdfLocks.protect(source, password, out).pages)
            assertThrows(SecurityException::class.java) { words(out) }
            assertThrows(SecurityException::class.java) { words(out, "wrong") }
            assertEquals(words(source), words(out, password))
            assertTrue("AES-256", "/AESV3" in out.readText(Charsets.ISO_8859_1))
            assertTrue(PdfLocks.inspect(out).isLocked)
            val open = File(folder, "open.pdf")
            assertFalse("our own lock is no limit", PdfLocks.unlock(out, password, open).hadLimits)
            assertEquals(words(source), words(open))
        }
    }

    @Test fun unlocksEveryKindWithEitherPasswordAndNothingElse() {
        val open = File(folder, "open.pdf")
        for ((bits, isAes) in listOf(40 to false, 128 to false, 128 to true, 256 to true)) {
            val locked = Samples.pdf(folder, "locked.pdf", 2, "L")
            PDDocument.load(locked.readBytes()).use {
                it.protect(StandardProtectionPolicy("owner", "user", AccessPermission()).apply { encryptionKeyLength = bits; isPreferAES = isAes })
                it.save(locked)
            }
            for (password in listOf("user", "owner")) {
                PdfLocks.unlock(locked, password, open)
                assertEquals("$bits $isAes $password", listOf("L 1", "L 2"), words(open))
                open.delete()
            }
            val wrong = assertThrows(PdfProblem::class.java) { PdfLocks.unlock(locked, "nope", open) }
            assertEquals(PdfProblem.Kind.WRONG_PASSWORD, wrong.kind)
            assertFalse(open.exists())
        }
    }

    @Test fun unlockRemovesLimitsAndKnowsOtherFiles() {
        val limited = Samples.lockedPdf(folder, "limited.pdf", "")
        PdfLocks.inspect(limited).let { assertTrue(it.isEncrypted && !it.isLocked) }
        assertTrue(PdfLocks.unlock(limited, "", out).hadLimits)
        assertFalse(PdfFiles.inspect(out).isEncrypted)
        assertFalse(PdfLocks.inspect(Samples.pdf(folder, "plain.pdf", 1)).isEncrypted)
        assertEquals(PdfProblem.Kind.UNREADABLE, assertThrows(PdfProblem::class.java) { PdfLocks.inspect(Samples.broken(folder, "bad.pdf")) }.kind)
        val other = Samples.lockedPdf(folder, "other.pdf", "x")
        other.writeText(other.readText(Charsets.ISO_8859_1).replace("/Standard", "/Adobe.PubSec"), Charsets.ISO_8859_1)
        assertEquals(PdfProblem.Kind.UNKNOWN_LOCK, assertThrows(PdfProblem::class.java) { PdfLocks.inspect(other) }.kind)
    }
}
