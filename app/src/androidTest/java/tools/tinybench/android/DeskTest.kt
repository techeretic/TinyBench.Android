package tools.tinybench.android

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.job.ToolCategory
import tools.tinybench.android.job.ToolKind

/** The screen that tools with typed text share, and each of the text tools on it. */
@RunWith(AndroidJUnit4::class)
class DeskTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val job get() = model.desk!!
    private val folder by lazy { File(screen.activity.cacheDir, "desk-test").apply { mkdirs() } }
    private val draft get() = File(screen.activity.noBackupFilesDir, "draft.md")

    @Before fun noDraft() { draft.delete() }
    @After fun clean() { folder.deleteRecursively(); screen.runOnUiThread { model.closeJob() }; draft.delete() }

    private fun open(kind: ToolKind, text: String = "") {
        screen.runOnUiThread { model.open(kind, text = text) }
        settle()
    }

    /** Waits for the result of what is typed now. */
    private fun settle(last: Int = -1) = screen.waitUntil(10_000) { job.number > maxOf(last, 0) && !job.isUpdating && !job.isReading }

    private fun change(work: () -> Unit) {
        val last = job.number
        work()
        settle(last)
    }

    private fun tap(tag: String) = screen.onNodeWithTag(tag).performScrollTo().performClick()
    private fun clipboard() = screen.activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()

    @Test fun countsWhileSomeoneTypes() {
        open(ToolKind.WORD_COUNTER)
        screen.onNodeWithTag("copy").performScrollTo().assertIsNotEnabled()
        // As a keyboard does it. Which keyboard comes up, and when, differs per emulator.
        onView(isAssignableFrom(EditText::class.java)).check { box, _ ->
            val keyboard = box.onCreateInputConnection(EditorInfo())
            for (letter in "Hello there") keyboard.commitText(letter.toString(), 1)
        }
        screen.waitUntil(5_000) { job.made.fact == "2 words · 11 characters" }
        assertEquals("Hello there", job.text)
        tap("copy")
        screen.waitUntil(5_000) { clipboard()?.startsWith("Words: 2\nCharacters: 11\nWithout spaces: 10") == true }
    }

    @Test fun clearsAndUndoes() {
        open(ToolKind.TEXT_CLEANER, "  b \n\na\nA\n")
        assertEquals("b\na\nA", job.made.text)
        change { tap("replace-text") }
        assertEquals("b\na\nA", job.text)
        change { tap("undo") }
        assertEquals("  b \n\na\nA\n", job.text)
        change { tap("clear") }
        assertEquals("", job.text)
        change { tap("undo") }
        assertEquals("  b \n\na\nA\n", job.text)
        // The box shows it too.
        var shown = ""
        onView(isAssignableFrom(EditText::class.java)).check { view, _ -> shown = (view as EditText).text.toString() }
        assertEquals("  b \n\na\nA\n", shown)
    }

    @Test fun optionsChangeTheResultAndSayWhatTheyAre() {
        open(ToolKind.TEXT_CLEANER, "file 10\nzebra\nfile 2\nÉclair\neclair\nfig")
        tap("options")
        change { screen.onNodeWithTag("order").performScrollTo(); screen.onNodeWithText("A to Z").performClick() }
        screen.onNodeWithTag("options-fact").assertTextContains("6 lines in, 6 out")
        screen.onNodeWithTag("close-sheet").performClick()
        assertEquals("eclair\nÉclair\nfig\nfile 2\nfile 10\nzebra", job.made.text)
        screen.onNodeWithTag("options").performScrollTo()
        screen.onNodeWithContentDescription("Options, Single spaces, trimmed, no empty lines, no duplicates, A to Z").assertIsDisplayed()
    }

    @Test fun capitalsThatDifferNeedDuplicates() {
        open(ToolKind.TEXT_CLEANER, "a\nA")
        tap("options")
        change { screen.onNodeWithTag("ignore-capitals").performScrollTo(); screen.onNode(hasTestTag("ignore-capitals")).performClick() }
        assertEquals("a", job.made.text)
        change { screen.onNodeWithTag("duplicates").performScrollTo().performClick() }
        assertEquals("a\nA", job.made.text)
        assertTrue(screen.onAllNodesWithTag("ignore-capitals").fetchSemanticsNodes().isEmpty())
    }

    @Test fun convertsAndReplacesWithOneVersion() {
        open(ToolKind.CASE_CONVERTER, "Hello big world")
        screen.onNodeWithTag("copy-camel", useUnmergedTree = true).performScrollTo().performClick()
        screen.waitUntil(5_000) { clipboard() == "helloBigWorld" }
        change { screen.onNodeWithTag("replace-snake").performScrollTo().performClick(); screen.waitUntil(5_000) { job.text == "hello_big_world" } }
        screen.onNodeWithTag("undo").assertIsDisplayed()
    }

    @Test fun replacesWithSeveralRules() {
        open(ToolKind.FIND_REPLACE, "Cat, cat and dog")
        change { screen.onNodeWithTag("find").performScrollTo().performTextReplacement("cat") }
        screen.onNodeWithTag("matches").assertTextContains("2 matches")
        change { screen.onNodeWithTag("replace-with").performScrollTo().performTextReplacement("bird") }
        assertEquals("bird, bird and dog", job.made.text)
        change { tap("add-rule") }
        change { screen.onNodeWithTag("find").performScrollTo().performTextReplacement("(") }
        screen.onNodeWithTag("matches").assertTextContains("No matches")
        tap("options")
        change { screen.onNodeWithTag("pattern").performScrollTo().performClick() }
        screen.onNodeWithTag("close-sheet").performClick()
        screen.onNodeWithTag("matches").performScrollTo().assertTextContains("A ( has no ) after it. Add one, or type \\( to find a bracket.")
        assertEquals("2 replacements, 1 rule skipped", job.made.fact)
        change { screen.onNodeWithTag("find").performScrollTo().performTextReplacement("(\\w+) and (\\w+)") }
        change { screen.onNodeWithTag("replace-with").performScrollTo().performTextReplacement("$2 & $1") }
        assertEquals("bird, dog & bird", job.made.text)
        // The result isn't changed once more by the same rules.
        change { tap("replace-text") }
        assertEquals("bird, dog & bird", job.made.text)
    }

    @Test fun theKeyboardStaysWhileSomeoneTypesInASmallBox() {
        open(ToolKind.FIND_REPLACE, "A cat")
        screen.onNodeWithTag("find").performScrollTo().performClick().assertIsFocused()
        for (letter in listOf("c", "a", "t")) {
            change { screen.onNodeWithTag("find").performTextInput(letter) }
            screen.onNodeWithTag("find").assertIsFocused()
        }
        screen.onNodeWithTag("matches").assertTextContains("1 match")
    }

    @Test fun makesSlugsAndLorem() {
        open(ToolKind.SLUGS, "Hello, World!\n\nCrème Brûlée & Tea")
        assertEquals("hello-world\n\ncreme-brulee-and-tea", job.made.text)
        assertEquals("2 slugs", job.made.fact)
        open(ToolKind.LOREM_IPSUM)
        val first = job.made.words
        assertTrue(first!!.startsWith("Lorem ipsum dolor sit amet"))
        change { tap("new-text") }
        assertNotEquals(first, job.made.words)
    }

    @Test fun keepsADraftUntilSomeoneDeletesIt() {
        open(ToolKind.MARKDOWN, "# Plan\n\n- one\n- two")
        screen.onNodeWithTag("preview").performScrollTo()
        assertEquals("<h1>Plan</h1>\n<ul>\n<li>one\n</li>\n<li>two\n</li>\n</ul>\n", job.made.words)
        screen.runOnUiThread { model.closeJob() }
        assertEquals("# Plan\n\n- one\n- two", draft.readText())
        // Another text doesn't take its place without asking.
        open(ToolKind.MARKDOWN, "More")
        assertEquals("# Plan\n\n- one\n- two", job.text)
        change { tap("offer-add") }
        assertEquals("# Plan\n\n- one\n- two\n\nMore", job.text)
        change { tap("undo") }
        tap("delete-draft")
        screen.onNodeWithTag("really-delete").performClick()
        screen.waitUntil(5_000) { !draft.exists() && job.text.isEmpty() }
        screen.runOnUiThread { model.closeJob() }
        assertTrue(!draft.exists())
    }

    @Test fun opensAFileAndSaysWhatIsWrongWithABadOne() {
        val good = File(folder, "Notes.txt").apply { writeText("\uFEFFone\r\ntwo") }
        screen.runOnUiThread { model.open(ToolKind.WORD_COUNTER, listOf(Uri.fromFile(good))) }
        screen.waitUntil(5_000) { job.text == "one\ntwo" }
        settle()
        assertEquals("Notes, counts.txt", job.files.single().name)
        val bad = File(folder, "photo.txt").apply { writeBytes(ByteArray(3000) { (it * 7).toByte() }) }
        screen.runOnUiThread { job.take(listOf(Uri.fromFile(bad))) }
        screen.waitUntil(5_000) { job.problem != null }
        screen.onNodeWithTag("problem").assertTextContains("This file has no text", substring = true)
        assertEquals("one\ntwo", job.text)
    }

    @Test fun aSharedTextGoesToATool() {
        screen.runOnUiThread {
            screen.activity.startActivity(Intent(screen.activity, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Shared words").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        screen.waitUntil(10_000) { screen.onAllNodesWithTag("choose-slug-generator").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(screen.onAllNodesWithTag("choose-merge-pdf").fetchSemanticsNodes().isEmpty())
        screen.onNodeWithTag("choose-slug-generator").performScrollTo().performClick()
        screen.waitUntil(5_000) { model.desk?.made?.text == "shared-words" }
        // On to another one.
        tap("use-elsewhere")
        screen.onNodeWithTag("use-in-case-converter").performClick()
        screen.waitUntil(5_000) { model.desk?.kind == ToolKind.CASE_CONVERTER && job.text == "shared-words" }
    }

    @Test fun aLongTextStaysQuickAndSurvivesTurning() {
        val text = "The tomatoes need water every morning, and the well-known herbs don't.\n\n".repeat(14000)
        open(ToolKind.WORD_COUNTER, text)
        screen.waitUntil(10_000) { job.made.fact.startsWith("154000 words") }
        screen.activityRule.scenario.recreate()
        screen.waitForIdle()
        val after: DeskJob? = ViewModelProvider(screen.activity)[AppModel::class.java].desk
        assertEquals(text, after?.text)
    }

    @Test fun closingLeavesNothing() {
        open(ToolKind.WORD_COUNTER, "secret")
        screen.runOnUiThread { model.closeJob() }
        assertNull(model.desk)
        assertTrue(File(screen.activity.cacheDir, "workspaces").listFiles().orEmpty().isEmpty())
    }

    /** All tools can be made, start with something sensible on the screen, and don't fall over an odd text. */
    @Test fun everyToolStartsAndTakesAnyText() {
        for (kind in ToolCategory.shown.flatMap { it.tools }.filter { it.desk != null }) {
            for (text in listOf("", "\u0000 \uD83D )(*&^%$#@!~`{}[]|\\:;\"'<>,.?/ \n\t é 你好 👩‍👩‍👧")) {
                screen.runOnUiThread { model.open(kind, text = if (kind.desk!!.words == null) "" else text) }
                try { settle() } catch (e: Throwable) { throw AssertionError("${kind.slug} with \"$text\"", e) }
                screen.onNodeWithTag("desk-end").performScrollTo().assertIsDisplayed()
                screen.runOnUiThread { model.closeJob() }
                draft.delete()
            }
        }
    }
}
