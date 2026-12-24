package tools.tinybench.android

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.data.Cron
import tools.tinybench.android.core.data.Token
import tools.tinybench.android.desk.Block
import tools.tinybench.android.desk.CronWords
import tools.tinybench.android.desk.Field
import tools.tinybench.android.job.ToolKind

/** The developer tools for codes, numbers and patterns. */
@RunWith(AndroidJUnit4::class)
class DeveloperDeskTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val job get() = model.desk!!

    @After fun close() { screen.runOnUiThread { model.closeJob() }; screen.waitForIdle() }

    private fun open(kind: ToolKind, text: String = "") { screen.runOnUiThread { model.open(kind, emptyList(), text) }; settle() }
    private fun settle() = screen.waitUntil(60_000) { screen.runOnIdle { job.isSettled } }
    private fun change(work: () -> Unit) { work(); settle() }
    private fun type(tag: String, text: String) = change { screen.onNodeWithTag(tag).performScrollTo().performTextReplacement(text) }
    private fun write(text: String) = change { screen.runOnUiThread { job.replace(text) } }
    /** Not by a place on the screen: after typing, the keyboard can still be on its way, and moves the button from under a tap. */
    private fun tap(tag: String) = change { screen.onNode(hasClickAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) }
    @Suppress("UNCHECKED_CAST")
    private fun <T> set(id: String, value: T) = change { screen.runOnUiThread { job.set((job.desk.parts(job.answers) + job.desk.options(job.answers)).first { (it as? Field<*>)?.id == id } as Field<T>, value) } }
    private fun rows() = job.made.blocks.filterIsInstance<Block.Rows>().flatMap { it.rows }.associate { it.id to it.value }
    /** The keyboard can still be on its way, and moves everything. */
    private fun says(tag: String) = screen.waitUntil(10_000) { runCatching { screen.onNodeWithTag(tag).performScrollTo().assertIsDisplayed() }.isSuccess }

    /** The text as someone sees it. */
    private fun box(view: View): EditText? = view as? EditText ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull(::box)

    @Test fun encodesAndDecodes() {
        for ((kind, code) in listOf(ToolKind.BASE64 to "SGVsbG8sIHdvcmxkISDwn5GL", ToolKind.URLS to "https%3A%2F%2Fexample.com%2Fcaf%C3%A9%3Fq%3Dfish%20and%20chips%26page%3D2%23menu", ToolKind.ENTITIES to "&lt;p class=&quot;note&quot;&gt;Fish &amp; chips — “£4.50” © 2026 😀&lt;/p&gt;")) {
            open(kind)
            tap("sample")
            val given = job.text
            screen.runOnIdle { assertEquals(given, box(screen.activity.window.decorView)!!.text.toString()) }
            assertEquals(code, job.made.words)
            // The result goes in the box, and is decoded there.
            tap("replace-text")
            assertEquals(code, job.text)
            assertEquals(given, job.made.words)
        }
        open(ToolKind.URLS, "https://example.com/caf%C3%A9?a=1")
        assertEquals(listOf("https:", "example.com", "/café", "1"), rows().values.toList())
        set("direction", true)
        write("%ZZ")
        says("trouble")
        open(ToolKind.BASE64, "/9j/")
        set("direction", true)
        says("trouble")
    }

    @Test fun readsTokens() {
        open(ToolKind.TOKENS)
        tap("sample")
        says("note")
        assertEquals(setOf("iat", "exp"), rows().keys)
        type("secret", Token.SAMPLE_SECRET)
        says("good")
        type("secret", "wrong")
        says("trouble")
        write("not a token")
        says("trouble")
    }

    @Test fun testsPatterns() {
        open(ToolKind.REGEX)
        tap("sample")
        assertEquals("2 matches", job.made.fact)
        assertEquals(listOf(listOf("8", "alice@example.com", "alice", "example"), listOf("29", "bob@test.com", "bob", "test")), job.made.blocks.filterIsInstance<Block.Table>().single().rows)
        says("marked")
        type("replacement", "$2 at $1")
        assertEquals("Contact example at alice or test at bob for details.", job.made.words)
        set("flag-g", false)
        assertEquals("1 match", job.made.fact)
        type("pattern", "(")
        says("trouble")
    }

    @Test fun comparesTexts() {
        open(ToolKind.DIFF)
        tap("sample")
        assertEquals("2 added, 1 removed", job.made.fact)
        says("changes")
        type("changed", job.text)
        says("good")
        write(List(200) { "$it" }.joinToString("\n"))
        tap("view-all")
        screen.onNodeWithTag("all-changes").assertIsDisplayed()
    }

    @Test fun readsTimes() {
        open(ToolKind.TIMESTAMPS)
        assertTrue(rows()["seconds"]!!.toLong() > 1_700_000_000)
        type("moment", "1700000000123")
        assertEquals("2023-11-14T22:13:20.123Z", rows()["iso"])
        set("zone", "Asia/Tokyo")
        assertTrue(rows()["zone"]!!, "2023" in rows()["zone"]!!)
        type("moment", "2024-02-29T12:00:00Z")
        assertEquals("1709208000", rows()["seconds"])
        type("moment", "soon")
        says("trouble")
    }

    @Test fun makesUuids() {
        open(ToolKind.UUIDS)
        val first = job.made.words!!
        assertEquals(5, first.lines().toSet().size)
        tap("again")
        assertNotEquals(first, job.made.words)
        set("version", true); set("upper", true); set("plain", true); set("count", 2)
        assertTrue(job.made.words!!.lines().all { Regex("[0-9A-F]{12}7[0-9A-F]{19}").matches(it) })
    }

    @Test fun explainsSchedules() {
        val say = screen.activity.resources
        fun words(text: String) = CronWords(say, Locale.US).of(Cron.read(text)).replace('\u202F', ' ')
        assertEquals("At 9:00 AM, from Monday to Friday", words("0 9 * * 1-5"))
        assertEquals("Every hour", words("0 * * * *"))
        assertEquals("Every 15 minutes, from 9:00 AM to 5:45 PM, from Monday to Friday", words("*/15 9-17 * * MON-FRI"))
        assertEquals("At 2:30 AM, every day", words("30 2 * * *"))
        assertEquals("At 12:00 AM, on Sunday", words("0 0 * * 7"))
        assertEquals("At 12:00 AM, on day 13 of the month, and also on Friday", words("0 0 13 * FRI"))
        assertEquals("Every minute", words("* * * * *"))
        assertEquals("At minute 5, every 2 hours", words("5 */2 * * *"))
        assertEquals("At 9:00 AM and 5:00 PM, on day 1 of the month, in January and July", words("0 9,17 1 1,7 *"))
        assertEquals("Every hour from 9:00 AM to 5:00 PM", words("0 9-17 * * *"))
        open(ToolKind.CRON)
        assertEquals(8, rows().keys.count { it.startsWith("run-") })
        type("expression", "0 0 30 2 *")
        says("trouble")
        type("expression", "61 * * * *")
        says("trouble")
        tap("preset-0 0 1 * *")
        says("good")
    }

    @Test fun calculatesNetworksAndModes() {
        open(ToolKind.SUBNETS)
        assertEquals(listOf("192.168.8.0/22", "1,022 usable of 1,024"), listOf(rows()["network"], rows()["count"]))
        assertEquals(4, job.made.blocks.filterIsInstance<Block.Table>().single().rows.size)
        type("address", "10.1.2.3/30")
        assertEquals("10.1.2.0/30", rows()["network"])
        assertEquals(2, job.made.blocks.filterIsInstance<Block.Table>().single().rows.size)
        type("address", "10.0.0.1 255.255.0.255")
        says("trouble")
        open(ToolKind.CHMOD)
        tap("may-1-2")
        assertEquals("775", rows()["octal"])
        screen.onNodeWithTag("may-1-2").assertIsOn()
        type("path", "my file.sh")
        assertEquals("chmod 775 'my file.sh'", rows()["command"])
        type("mode", "9")
        says("trouble")
    }

    @Test fun convertsBases() {
        open(ToolKind.RADIX)
        assertEquals("ff", rows()["base-16"])
        set("width", 8)
        says("trouble")
        type("number", "-1")
        assertEquals("11111111", rows()["base-2"])
        set("from", 16); set("width", 0)
        type("number", "0xDEAD_BEEF")
        assertEquals("1ps9wxb", rows()["base-36"])
        set("grouped", true)
        assertEquals("3,735,928,559", rows()["base-10"])
    }
}
