package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.PageNumbers
import tools.tinybench.android.core.PdfLocks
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
        assertEquals(listOf(ToolKind.MERGE, ToolKind.SPLIT, ToolKind.ROTATE, ToolKind.NUMBERS, ToolKind.WATERMARK, ToolKind.COMPRESS_PDF, ToolKind.PROTECT, ToolKind.PDF_TO_IMAGES), ToolKind.fitting(listOf("application/pdf", "application/pdf")))
        assertTrue(ToolKind.ORGANIZE in ToolKind.fitting(listOf("application/pdf")))
        assertEquals(listOf(ToolKind.IMAGES_TO_PDF, ToolKind.COMPRESS, ToolKind.DETAILS, ToolKind.CONVERT), ToolKind.fitting(listOf("image/png", "image/jpeg")))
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
}
