package tools.tinybench.android

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.Invoice
import tools.tinybench.android.core.InvoicePdf
import tools.tinybench.android.desk.Block
import tools.tinybench.android.desk.Field
import tools.tinybench.android.job.ToolKind

/** The utilities, on the screen for typed text. */
@RunWith(AndroidJUnit4::class)
class UtilityDeskTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val job get() = model.desk!!
    private fun kept(slug: String) = File(screen.activity.noBackupFilesDir, "$slug.txt")

    @Before fun nothingKept() { screen.activity.noBackupFilesDir.listFiles()?.filter { it.name.endsWith(".txt") }?.forEach { it.delete() } }
    @After fun close() { screen.runOnUiThread { model.closeJob() }; screen.waitForIdle(); nothingKept() }

    private fun open(kind: ToolKind, text: String = "") { screen.runOnUiThread { model.open(kind, text = text) }; settle() }
    private fun settle(last: Int = -1) = try { screen.waitUntil(10_000) { job.number > maxOf(last, 0) && !job.isUpdating } } catch (e: ComposeTimeoutException) {
        throw AssertionError("Still result ${job.number} after $last, updating: ${job.isUpdating}, settled: ${job.isSettled}", e)
    }
    private fun change(work: () -> Unit) { val last = job.number; work(); settle(last) }
    private fun type(tag: String, text: String) = change { screen.onNodeWithTag(tag).performScrollTo().performTextReplacement(text) }
    /** Not by a place on the screen: after typing, the keyboard can still be on its way, and moves the button from under a tap. */
    private fun tap(tag: String) = change { screen.onNode(hasClickAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) }
    private fun choose(tag: String, name: String) = change { screen.onNodeWithTag(tag).performScrollTo().performClick(); screen.onNodeWithText(name).performClick() }
    @Suppress("UNCHECKED_CAST")
    private fun <T> set(id: String, value: T) = change { screen.runOnUiThread { job.set(job.desk.parts(job.answers).first { (it as? Field<*>)?.id == id } as Field<T>, value) } }
    private fun rows() = job.made.blocks.filterIsInstance<Block.Rows>().flatMap { it.rows }.associate { it.id to it.value }

    @Test fun convertsUnits() {
        open(ToolKind.UNITS)
        assertEquals("6.213711922 Mile", job.made.fact)
        type("value", "1,5")
        assertEquals("0.9320567884 Mile", job.made.fact)
        tap("swap")
        assertEquals("2.414016 Kilometer", job.made.fact)
        choose("measure", "Temperature")
        type("value", "-40")
        assertEquals("-40 Fahrenheit", job.made.fact)
        assertEquals("233.15", rows()["k"])
        type("value", "ten")
        screen.onNodeWithTag("trouble").performScrollTo().assertIsDisplayed()
    }

    @Test fun countsAndAddsDays() {
        open(ToolKind.DATES)
        set("start", LocalDate.of(2026, 12, 1)); set("end", LocalDate.of(2027, 1, 1))
        assertEquals("31 days apart", job.made.fact)
        assertEquals(mapOf("calendar" to "1 month, 0 days", "weeks" to "4 weeks, 3 days", "working" to "23", "hours" to "744"), rows())
        tap("swap")
        assertEquals("31 days before", job.made.fact)
        change { screen.onNodeWithText("Add or subtract").performClick() }
        set("start", LocalDate.of(2027, 1, 31))
        type("days", "0"); type("months", "1")
        assertEquals("2027-02-28", rows()["iso"])
        type("months", "999999999")
        screen.onNodeWithTag("trouble").performScrollTo().assertIsDisplayed()
    }

    @Test fun comparesZonesAndKeepsTheCities() {
        open(ToolKind.ZONES)
        set("day", LocalDate.of(2026, 7, 1)); set("time", LocalTime.of(16, 0)); set("zone", "America/New_York")
        change { screen.onNodeWithTag("add-city").performScrollTo().performClick(); screen.onNodeWithTag("seek").performTextReplacement("kathm"); screen.onNodeWithText("Kathmandu · Asia/Kathmandu").performClick() }
        assertTrue(job.made.words!!, Regex("Kathmandu: .*Jul 2, 2026.*1:45.*\\(UTC\\+05:45\\)").containsMatchIn(job.made.words!!))
        change { screen.onNodeWithContentDescription("Remove Tokyo").performScrollTo().performClick() }
        // From there, it is still the same moment.
        val moment = job.made.words
        change { screen.onNodeWithContentDescription("Go by the time in Kathmandu").performScrollTo().performClick() }
        assertEquals(moment, job.made.words)
        screen.onNodeWithTag("hour-1").performScrollTo()
        screen.waitUntil(5_000) { kept("time-zone-converter").let { it.exists() && "Kathmandu" in it.readText() } }
        screen.runOnUiThread { model.closeJob() }
        open(ToolKind.ZONES)
        assertTrue("Kathmandu" in job.made.words!! && "Tokyo" !in job.made.words!!)
        change { screen.onNodeWithTag("start-over").performClick() }
        assertTrue("Kathmandu" !in job.made.words!! && "Tokyo" in job.made.words!!)
    }

    @Test fun makesCodes() {
        open(ToolKind.QR_CODE, "https://tinybench.tools")
        fun texts() = job.made.files.map { file -> file.name to ByteArrayOutputStream().also(file.write).size() }
        assertEquals(listOf("qr-code.png", "qr-code.svg"), texts().map { it.first })
        assertTrue(texts().all { it.second > 300 })
        change { screen.onNodeWithText("Wi-Fi").performClick() }
        assertTrue(job.made.files.isEmpty())
        type("network", "Home")
        assertEquals(2, job.made.files.size)
        type("network", "x".repeat(3000))
        screen.onNodeWithTag("trouble").performScrollTo().assertIsDisplayed()
    }

    @Test fun makesBarcodes() {
        open(ToolKind.BARCODE)
        choose("kind", "EAN-13")
        assertEquals("barcode-ean13-5901234123457.png", job.made.files[0].name)
        assertTrue(ByteArrayOutputStream().also(job.made.files[1].write).toString().contains("5901234123457</text>"))
        type("value-EAN13", "123")
        screen.onNodeWithTag("trouble").performScrollTo().assertIsDisplayed()
        assertTrue(job.made.files.isEmpty())
    }

    private fun words(tag: String) = screen.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }

    @Test fun keepsTimeAfterTheAppWasClosed() {
        // As it was left two hours and ten minutes ago, with everything starting by itself.
        val now = System.currentTimeMillis()
        kept("focus-timer").writeText("""{"preset": 0, "starts-next": true, "sound": false, "phase": 0, "done": 0, "ends-at": ${now - 95 * 60_000L}}""")
        open(ToolKind.FOCUS)
        assertEquals("Long break", words("focus-phase"))
        assertEquals("Round 4 of 4 · 4 sessions done", words("focus-round"))
        assertTrue(words("focus-time"), words("focus-time") in listOf("10:00", "09:59", "09:58", "09:57"))
        tap("focus-pause")
        val time = words("focus-time")
        screen.runOnUiThread { job.saveNow() }
        open(ToolKind.FOCUS)
        assertEquals(time, words("focus-time"))
        tap("focus-reset")
        assertEquals("25:00", words("focus-time"))
        tap("focus-start"); tap("focus-skip")
        assertEquals("Short break", words("focus-phase"))
        tap("focus-reset")
        screen.onNodeWithText("Your own").performScrollTo()
        change { screen.onNodeWithText("Your own").performClick() }
        set("work", 90)
        assertEquals("1:30:00", words("focus-time"))
    }

    @Test fun makesAnInvoice() {
        open(ToolKind.INVOICE)
        set("currency", "USD"); set("issued", LocalDate.of(2026, 12, 1))
        type("number", "INV-0041"); type("from-name", "Mira Studio"); type("to-name", "Acme Widgets, Ltd. 株式会社")
        type("item-0", "Website design"); type("count-0", "3"); type("price-0", "120.5")
        tap("add-item")
        type("item-1", "Hosting"); type("price-1", "99.99")
        type("tax-name", "VAT"); type("tax-rate", "20"); type("discount", "10")
        assertEquals(mapOf("subtotal" to "$461.49", "discount" to "-$46.15", "tax" to "$83.07", "total" to "$498.41"), rows())
        val file = job.made.files.single()
        assertEquals("invoice-INV-0041-Acme-Widgets-Ltd.-株式会社.pdf", file.name)
        PDDocument.load(ByteArrayOutputStream().also { file.write(it) }.toByteArray()).use { made ->
            assertEquals("Invoice INV-0041", made.documentInformation.title)
            assertEquals(1, made.numberOfPages)
            val text = PDFTextStripper().getText(made)
            for (part in listOf("INVOICE", "Mira Studio", "株式会社", "Website design", "$361.50", "Discount (10%)", "VAT (20%)", "$498.41", "Dec 15, 2026")) assertTrue("$part in $text", part in text)
        }
        type("price-1", "a lot")
        screen.onNodeWithTag("trouble").performScrollTo().assertIsDisplayed()
        tap("remove-1")
        assertEquals("$390.42", rows()["total"])
        change { screen.onNodeWithTag("start-over").performClick() }
        assertEquals(listOf("INV-0042", "Mira Studio", "", "VAT"), listOf("number", "from-name", "to-name", "tax-name").map { id -> job.answers[job.desk.parts(job.answers).first { (it as? Field<*>)?.id == id } as Field<*>] })
    }

    @Test fun putsLongInvoicesOnMorePages() {
        val paper = InvoicePdf(
            Invoice("7", LocalDate.of(2026, 12, 1), null, "EUR", Invoice.Party("A"), Invoice.Party("B"), List(60) { Invoice.Item("Line $it", 1.toBigDecimal(), 2.toBigDecimal()) }, notes = "Thanks. ".repeat(900)),
            screen.activity.resources,
        )
        assertTrue("${paper.count}", paper.count >= 4)
        PDDocument.load(ByteArrayOutputStream().also(paper::write).toByteArray()).use { made ->
            assertEquals(paper.count, made.numberOfPages)
            for (page in 1..2) assertTrue("Description" in PDFTextStripper().apply { startPage = page; endPage = page }.getText(made))
            val all = PDFTextStripper().getText(made)
            for (index in 0 until 60) assertTrue("Line $index", "Line $index" in all)
        }
    }
}
