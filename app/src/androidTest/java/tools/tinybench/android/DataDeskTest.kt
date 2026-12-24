package tools.tinybench.android

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.data.FakeData
import tools.tinybench.android.desk.Block
import tools.tinybench.android.desk.Choice
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.Field
import tools.tinybench.android.desk.TableViewer
import tools.tinybench.android.job.ToolKind

/** The developer tools for JSON, YAML, XML, SQL, tables and made-up data. */
@RunWith(AndroidJUnit4::class)
class DataDeskTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val job get() = model.desk!!
    private val words get() = job.made.words

    @After fun close() { screen.runOnUiThread { model.closeJob() }; screen.waitForIdle() }

    private fun open(kind: ToolKind, text: String = "") { screen.runOnUiThread { model.open(kind, emptyList(), text) }; settle() }
    private fun settle() = screen.waitUntil(60_000) { screen.runOnIdle { job.isSettled } }
    private fun change(work: () -> Unit) { work(); settle() }
    private fun type(tag: String, text: String) = change { screen.onNodeWithTag(tag).performScrollTo().performTextReplacement(text) }
    private fun write(text: String) = change { screen.runOnUiThread { job.replace(text) } }
    /** Not by a place on the screen: after typing, the keyboard can still be on its way, and moves the button from under a tap. */
    private fun tap(tag: String) = change { screen.onNode(hasClickAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) }
    /** A head of the table, which scrolls both ways. */
    private fun sort(column: Int) = change { screen.onNodeWithTag("sheet").performScrollTo(); screen.onNodeWithTag("sort-$column").performScrollTo().performClick() }
    @Suppress("UNCHECKED_CAST")
    private fun <T> set(id: String, value: T) = change { screen.runOnUiThread { job.set((job.desk.parts(job.answers) + job.desk.options(job.answers)).first { (it as? Field<*>)?.id == id } as Field<T>, value) } }
    /** The value with this name, of a choice that is private to its tool. */
    private fun choose(id: String, name: String) = change { screen.runOnUiThread { job.pickByName(id, name) } }
    private fun DeskJob.pickByName(id: String, name: String) {
        @Suppress("UNCHECKED_CAST") val choice = (desk.parts(answers) + desk.options(answers)).first { (it as? Field<*>)?.id == id } as Choice<Any>
        set(choice, choice.values.first { choice.name(screen.activity.resources, it) == name })
    }
    private fun rows() = job.made.blocks.filterIsInstance<Block.Rows>().flatMap { it.rows }.associate { it.id to it.value }
    /** The keyboard can still be on its way, and moves everything. */
    private fun says(tag: String) = screen.waitUntil(10_000) { runCatching { screen.onNodeWithTag(tag).performScrollTo().assertIsDisplayed() }.isSuccess }

    @Test fun formatsJson() {
        open(ToolKind.JSON)
        tap("sample")
        says("good")
        assertTrue(words!!.startsWith("{\n  \"hello\": \"world\","))
        choose("indent", "Minify")
        assertEquals("""{"hello":"world","items":[1,2,3],"nested":{"ok":true}}""", words)
        write("{\"b\":1,\"a\":2}")
        tap("sorted")
        assertEquals("{\"a\":2,\"b\":1}", words)
        write("{\"a\":1,\n}")
        says("trouble")
        assertEquals("Line 1, column 7: There is a comma after the last item. Remove it.", (job.made.blocks.single() as Block.Trouble).text)
    }

    @Test fun findsInJson() {
        open(ToolKind.JSON_QUERY)
        tap("sample")
        assertEquals("4 matches", job.made.fact)
        tap("preset-$.store.book[?@.price < 10].title")
        assertEquals("[\n  \"Sayings of the Century\",\n  \"Moby Dick\"\n]", words)
        set("view", true)
        assertTrue(words!!.contains("$['store']['book'][2]['title']"))
        says("row-match-1")
        type("query", "$.store.book[")
        says("marked-query")
        says("trouble")
        type("query", "$.nothing")
        assertEquals("No matches", job.made.fact)
    }

    @Test fun checksAgainstASchema() {
        open(ToolKind.SCHEMAS)
        tap("sample")
        assertEquals("Not valid: 3 problems (draft 2020-12).", job.made.fact)
        assertEquals("Isn’t a valid email\n#/properties/email/format", rows()["problem-0"])
        says("row-problem-2")
        write("{\"name\": \"Ada\", \"email\": \"ada@example.com\"}")
        says("good")
        type("schema", "{\"\$ref\": \"https://example.com/other.json\"}")
        says("trouble")
        type("schema", "{")
        says("trouble")
        type("schema", "")
        says("note")
        set("mode", true)
        write("[{\"id\": 1}, {\"id\": 2, \"name\": \"Ada\"}]")
        assertTrue(words!!.contains("\"required\": ["))
        // The schema that was made can be tried on the same samples, which are a list and not one of them.
        tap("use-schema")
        assertEquals(1, rows().size)
    }

    @Test fun writesTypes() {
        open(ToolKind.TYPESCRIPT)
        tap("sample")
        assertTrue(words!!.contains("interface User {"))
        assertTrue(words!!.contains("coupon?: string;"))
        type("name", "Person")
        choose("style", "type")
        assertTrue(words!!.contains("type Person = {"))
    }

    @Test fun convertsYamlAndBack() {
        open(ToolKind.YAML)
        tap("sample")
        assertTrue(words!!.contains("\"version\": \"1.4.2\"") && words!!.contains("\"value\": \"8080\""))
        // The result goes in the box, and is converted back from there.
        tap("replace-text")
        assertTrue(words!!.startsWith("name: my-app\nversion: 1.4.2\n"))
        assertTrue(words!!.contains("value: \"8080\""))
        set("direction", false)
        write("a:\n\tb: 1")
        says("trouble")
    }

    @Test fun formatsSql() {
        open(ToolKind.SQL)
        tap("sample")
        assertTrue(words!!.startsWith("SELECT\n  u.id,\n"))
        set("mode", true)
        assertTrue(!words!!.contains('\n'))
        set("mode", false)
        write("select (1")
        says("trouble")
    }

    @Test fun convertsCurl() {
        open(ToolKind.CURL)
        tap("sample")
        assertTrue(words!!.contains("fetch('https://api.example.com/v1/orders?limit=10'") || words!!.contains("fetch(\"https://api.example.com/v1/orders?limit=10\""))
        says("note")
        choose("language", "Python requests")
        assertTrue(words!!.contains("import requests"))
        write("wget https://example.com")
        says("trouble")
    }

    @Test fun showsATable() {
        open(ToolKind.TABLES)
        tap("sample")
        assertEquals("8", rows()["rows"])
        fun first() = (job.made.extra as TableViewer.Sheet).rows.first()[0]
        sort(4)
        assertEquals("Alan Turing", first())
        sort(4)
        assertEquals("Grace Hopper", first())
        sort(4)
        assertEquals("Ada Lovelace", first())
        choose("filter-in", "city")
        type("filter", "o")
        assertEquals("5", rows()["matching"])
        choose("form", "JSON")
        assertEquals("table.json", job.files.single().name)
        assertTrue(words!!.startsWith("[\n  {\n    \"name\": \"Ada Lovelace\""))
        write("[[1], {\"a\": 1}]")
        says("trouble")
    }

    @Test fun opensALongTable() {
        val file = File(screen.activity.cacheDir, "long.csv")
        file.bufferedWriter().use { out -> out.write("id,name,amount\n"); repeat(200_000) { out.write("$it,Person ${it % 977},${it * 7 % 1000}.5\n") } }
        try {
            open(ToolKind.TABLES)
            screen.runOnUiThread { job.take(listOf(Uri.fromFile(file))) }
            screen.waitUntil(60_000) { screen.runOnIdle { job.isSettled && job.made.extra != null } }
            assertEquals("200,000", rows()["rows"])
            assertNull(words)
            says("table-file-name")
            sort(3)
            assertEquals("0.5", (job.made.extra as TableViewer.Sheet).rows.first()[2])
            tap("view-all")
            screen.onNodeWithTag("all-rows").performScrollToIndex(199_999)
            screen.onAllNodesWithText("999.5").onLast().assertIsDisplayed()
            screen.onNodeWithTag("close-sheet").performClick()
            screen.runOnIdle { assertEquals("long.csv", job.files.single().name) }
        } finally { file.delete() }
    }

    @Test fun worksOnXml() {
        open(ToolKind.XML)
        tap("sample")
        says("good")
        assertTrue(words!!.contains("\n    <dc:title>Midnight Rain</dc:title>"))
        choose("mode", "XPath")
        assertEquals("<dc:title xmlns:dc=\"http://purl.org/dc/elements/1.1/\">XML Developer's Guide</dc:title>".replace(" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"", ""), words)
        says("marked")
        type("xpath", "count(//book)")
        assertEquals("2", words)
        type("xpath", "//x:book")
        says("marked-query")
        choose("mode", "XML → JSON")
        val json = words
        assertTrue(json!!.contains("\"@id\": \"bk101\""))
        tap("replace-text")
        assertTrue(words!!.contains("<book id=\"bk101\" lang=\"en\">"))
        choose("mode", "Format")
        write("<a><b></a>")
        says("trouble")
    }

    @Test fun makesUpData() {
        open(ToolKind.FAKE_DATA)
        @Suppress("UNCHECKED_CAST") fun made() = job.made.extra as List<FakeData.Made>
        assertEquals(listOf("customers" to 100, "orders" to 300), made().map { it.name to it.count })
        assertEquals(listOf("customers.json", "orders.json"), job.files.map { it.name })
        // The website's own rows for this seed.
        assertEquals(FakeData.make(FakeData.START, FakeData.Form.JSON).map { it.text }, made().map { it.text })
        tap("table-0")
        type("t0-name", "people")
        tap("add-field")
        type("t0-f6-name", "level")
        choose("t0-f6-kind", "Whole number")
        type("t0-f6-least", "7")
        type("t0-f6-most", "7")
        assertTrue(made()[0].text.contains("\"level\":7"))
        tap("remove-field")
        tap("field-1")
        tap("remove-field")
        assertEquals(listOf("id", "email", "city", "signed_up", "plan"), made()[0].names)
        tap("close-table")
        // A reference still fits after its table got another name.
        choose("form", "SQL")
        assertTrue(made()[1].text.contains("REFERENCES \"people\"(\"id\")"))
        tap("table-1")
        type("t1-name", "people")
        says("trouble")
        tap("remove-table")
        assertEquals(1, made().size)
        tap("importing")
        type("import", "interface User { id: number")
        assertTrue(job.desk.parts(job.answers).none { it is tools.tinybench.android.desk.Act && it.id == "import-table" && it.isReady })
        type("import", "interface User { id: number; role: \"admin\" | \"user\" }")
        tap("import-table")
        assertEquals(listOf("id", "role"), made()[1].names)
        assertEquals("users", made()[1].name)
    }
}
