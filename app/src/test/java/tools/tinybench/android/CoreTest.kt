package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.PageNumbers
import tools.tinybench.android.core.LineOrder
import tools.tinybench.android.core.PageText
import tools.tinybench.android.core.PdfLocks
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.core.TextSummary
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.ImageCompressor
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageSummary
import tools.tinybench.android.job.ToolKind
import tools.tinybench.android.ui.tileRows

class CoreTest {
    @Test fun `makes typed names safe`() {
        assertEquals("a-b-c", FileName.clean("a/b:c", "jpg"))
        assertEquals("photo", FileName.clean("photo.JPG", "jpg"))
        assertEquals("hidden", FileName.clean("..hidden", "jpg"))
        assertEquals("-etc-passwd", FileName.clean("../etc/passwd", "jpg"))
        assertEquals("Untitled", FileName.clean("   ", "jpg"))
        assertEquals("Untitled", FileName.clean(".jpg".repeat(1).drop(4), "jpg"))
    }

    @Test fun `shortens long names without breaking a letter`() {
        val name = FileName.clean("😀".repeat(100), "jpg")
        assertEquals(200, name.encodeToByteArray().size)
        assertEquals(name, name.encodeToByteArray().decodeToString())
    }

    @Test fun `numbers names that are taken`() {
        assertEquals("a.jpg", FileName.unique("a", "jpg", emptySet()))
        assertEquals("a 3.jpg", FileName.unique("a", "jpg", setOf("A.jpg", "a 2.jpg")))
    }

    @Test fun `picks a format that suits the file`() {
        assertEquals(ImageFormat.JPEG, ImageCompressor.automaticFormat("image/jpeg", false))
        assertEquals(ImageFormat.WEBP, ImageCompressor.automaticFormat("image/webp", false))
        assertEquals(ImageFormat.JPEG, ImageCompressor.automaticFormat("image/png", false))
        assertEquals(ImageFormat.WEBP, ImageCompressor.automaticFormat("image/png", true))
        assertEquals(ImageFormat.JPEG, ImageCompressor.automaticFormat("image/heif", false))
    }

    @Test fun `refuses work that would run out of memory`() {
        val photo = ImageSummary(4000, 3000, 1, "image/jpeg")
        assertTrue(ImageFiles.fits(photo, null, 200_000_000))
        assertFalse(ImageFiles.fits(photo, null, 100_000_000))
        assertTrue(ImageFiles.fits(photo, 1200, 100_000_000))
    }

    @Test fun `every tool is in the site's list`() = ToolKind.entries.forEach { assertEquals(it.slug, it.tool.slug) }

    @Test fun `tiles always fill a whole block`() {
        assertEquals(listOf(listOf(1)), tileRows(listOf(1), 2))
        assertEquals(listOf(listOf(1), listOf(2, 3)), tileRows(listOf(1, 2, 3), 2))
        assertEquals(listOf(listOf(1, 2), listOf(3, 4, 5)), tileRows(listOf(1, 2, 3, 4, 5), 3))
    }

    @Test fun addsAWordToAName() {
        assertEquals("Lease, merged", FileName.adding("merged", "Lease.pdf"))
        assertTrue(FileName.adding("merged", "é".repeat(300) + ".pdf").encodeToByteArray().size <= 200)
    }

    @Test fun offersOnlyToolsThatFitTheFiles() {
        assertEquals(listOf(ToolKind.MERGE, ToolKind.SPLIT, ToolKind.ROTATE, ToolKind.NUMBERS, ToolKind.WATERMARK, ToolKind.COMPRESS_PDF, ToolKind.PROTECT, ToolKind.PDF_TO_IMAGES, ToolKind.SEARCHABLE), ToolKind.fitting(listOf("application/pdf", "application/pdf")))
        assertTrue(ToolKind.ORGANIZE in ToolKind.fitting(listOf("application/pdf")))
        assertEquals(listOf(ToolKind.IMAGES_TO_PDF, ToolKind.RESIZE, ToolKind.COMPRESS, ToolKind.DETAILS, ToolKind.CONVERT_IMAGE, ToolKind.FIT, ToolKind.COMPARE, ToolKind.TILES, ToolKind.COLLAGE, ToolKind.MARK, ToolKind.EDIT_PHOTO, ToolKind.COVER_FACES, ToolKind.UPSCALE, ToolKind.REMOVE_NOISE, ToolKind.CONVERT, ToolKind.CUT_OUT), ToolKind.fitting(listOf("image/png", "image/jpeg")))
        assertEquals(emptyList<ToolKind>(), ToolKind.fitting(listOf("image/png", "application/pdf")))
        assertEquals(emptyList<ToolKind>(), ToolKind.fitting(listOf(null)))
    }

    @Test fun pageNumbersSayWhatPeopleChose() {
        fun all(numbers: PageNumbers, count: Int = 3) = (1..count).map { numbers.text(it, count) }
        assertEquals(listOf("1", "2", "3"), all(PageNumbers()))
        assertEquals(listOf("Page 7", "Page 8", "Page 9"), all(PageNumbers(style = PageNumbers.Style.PAGE, first = 7)))
        assertEquals(listOf("1 of 3", "2 of 3", "3 of 3"), all(PageNumbers(style = PageNumbers.Style.TOTAL)))
        assertEquals(listOf(null, "5 of 6", "6 of 6"), all(PageNumbers(style = PageNumbers.Style.TOTAL, first = 5, skipsCover = true)))
        assertEquals(listOf(2, 3), PageNumbers(skipsCover = true).pages(3))
        assertEquals(emptyList<Int>(), PageNumbers(skipsCover = true).pages(1))
    }

    @Test fun knowsAFirstNumberAndAPassword() {
        assertEquals(listOf(1, 0, 42, 42, null, null, null, null), listOf("1", "0", " 42 ", "٤٢", "", "-1", "1.5", "1234567").map(PageNumbers::number))
        assertEquals(
            listOf(true, true, false, false, false, false),
            listOf("a", "p@ss word~", "", "é", "密码", "a".repeat(128)).map(PdfLocks::accepts),
        )
    }

    @Test fun tidiesWhatPdfsDoToText() {
        assertEquals("office fire\n\nnext", PageText.tidy("o\uFB03ce \uFB01re  \r\n\n\n\nnext\u0000\uFFFC\n\n"))
        assertEquals("مرحبا", PageText.tidy("\uFEE3\uFEAE\uFEA3\uFE92\uFE8E"))
        // Turned brackets are put right only where that makes them fit.
        assertEquals("שורה (עם סוגריים).", PageText.tidy("שורה )עם סוגריים(."))
        assertEquals("שורה (עם סוגריים).", PageText.tidy("שורה (עם סוגריים)."))
        assertEquals("a) one", PageText.tidy("a) one"))
        assertEquals(")a(", PageText.tidy(")a("))
        // A font that doesn't say what its shapes are.
        assertEquals("", PageText.tidy("\uE001\uE002 \uFFFDa"))
        assertEquals("", PageText.tidy(" \n "))
    }

    @Test fun sumsUpATextAndPutsPageNumbersIn() {
        assertEquals(3, TextSummary.of("Two words, 3.").words)
        assertEquals("", TextSummary.of("").beginning)
        val long = TextSummary.of("word ".repeat(500)).beginning
        assertTrue(long, long.endsWith("word…") && long.length <= 601)
        assertTrue(TextSummary.of((1..40).joinToString("\n") { "Line $it" }).beginning.endsWith("Line 12…"))
        assertEquals("3, 5-7, 9", PdfText.words(listOf(3, 5, 6, 7, 9)))
        assertEquals("1, 3, 5…", PdfText.words(listOf(1, 3, 5, 7), most = 3))
        val text = PdfText(listOf(PdfText.Page(1, "Café", PdfText.Source.FILE), PdfText.Page(2, "", PdfText.Source.SCAN), PdfText.Page(3, "End", PdfText.Source.FILE)))
        assertEquals("Café\n\nEnd", text.joined(false))
        assertEquals("--- Page 1 ---\nCafé\n\n--- Page 2 ---\n\n--- Page 3 ---\nEnd", text.joined(true))
        assertEquals(listOf(2), text.scans)
    }

    @Test fun readsTheWordsOfALineTheWayPeopleDo() {
        fun read(vararg words: String) = LineOrder.read(words.mapIndexed { index, word -> LineOrder.Word(word, index * 10f) }).joinToString(" ") { it.text }
        assertEquals("one two 3", read("one", "two", "3"))
        assertEquals("שלום עולם ועוד", read("ועוד", "עולם", "שלום"))
        assertEquals("שלום Tiny Bench 5 עולם", read("עולם", "5", "Tiny", "Bench", "שלום"))
        assertEquals("the words שלום עולם are here", read("the", "words", "עולם", "שלום", "are", "here"))
        // Written in reading order already.
        assertEquals("שלום עולם", LineOrder.read(listOf(LineOrder.Word("שלום", 50f), LineOrder.Word("עולם", 10f))).joinToString(" ") { it.text })
        assertEquals("日", PageText.tidy("\u2F47"))
    }
}
