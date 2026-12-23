package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.data.Json
import tools.tinybench.android.core.markdown.Html
import tools.tinybench.android.core.markdown.Markdown
import tools.tinybench.android.core.markdown.MarkdownPage
import tools.tinybench.android.core.markdown.Row
import tools.tinybench.android.core.markdown.Run
import kotlin.time.measureTime

class MarkdownTest {
    /** Spaces between blocks and at the edges of lines mean nothing in HTML, except in code. */
    private fun normal(html: String) = html.replace("<pre ", "\u0001<pre ").replace("</pre>", "</pre>\u0001").split('\u0001').mapIndexed { index, part ->
        if (index % 2 == 1) part else part.replace(Regex("[ \n\t]+"), " ").replace(Regex(" ?(</?(?:p|h[1-6]|ul|ol|li|blockquote|table|thead|tbody|tr|th|td|hr|br)(?: [^>]*)?>) ?"), "$1").trim(' ')
    }.joinToString("")

    private fun html(text: String) = normal(MarkdownPage(text).html)

    @Test fun theSameHtmlAsOnTheSite() {
        val cases = cases("Markdown")
        assertTrue(cases.size > 350)
        val different = cases.mapNotNull { case ->
            val text = (case["text"] as Json.Text).value
            val made = html(text)
            val wanted = normal((case["html"] as Json.Text).value)
            if (made == wanted) null else "$text\n   app: $made\n  site: $wanted"
        }
        assertEquals(different.joinToString("\n\n"), 0, different.size)
    }

    @Test fun typedHtmlIsText() {
        for ((text, wanted) in listOf(
            "<b>a</b> *b*" to "<p>&lt;b&gt;a&lt;/b&gt; <em>b</em></p>",
            "<script>\nalert(1)\n\n*a*\n</script>\n*b*" to "<p>&lt;script&gt;<br>alert(1)<br>*a*<br>&lt;/script&gt;</p><p><em>b</em></p>",
            "a <!-- *b* --> *c*" to "<p>a &lt;!-- *b* --&gt; <em>c</em></p>", "<img src=x onerror=alert(1)>" to "<p>&lt;img src=x onerror=alert(1)&gt;</p>",
            "> <div>\n> a" to "<blockquote><p>&lt;div&gt;<br>a</p></blockquote>",
        )) assertEquals(wanted, html(text))
    }

    @Test fun picturesAreTheirDescription() {
        for ((text, words) in listOf(
            "![A *cat*](https://a.b/c.png \"d\")" to "A cat", "![](https://a.b/my%20cat.png?e)" to "my cat.png", "![](https://a.b/ \"A title\")" to "A title", "![]()" to "Picture",
            "![<b>\"x\"](y)" to "&lt;b&gt;&quot;x&quot;", "![](data:image/png;base64,AAAA)" to "Picture",
        )) assertEquals("<p><span role=\"img\" aria-label=\"$words\">$words</span></p>", html(text))
    }

    @Test fun aLinkThatIsNotAllowedIsItsText() {
        for (address in listOf(
            "javascript:alert(1)", "JaVaScRiPt:alert(1)", "&#106;avascript:alert(1)", "javascript&colon;alert(1)", "java&#9;script:alert(1)", "java&NewLine;script:alert(1)",
            "&#1;javascript:alert(1)", "java\u0000script:alert(1)", "vbscript:a", "data:text/html,<script>alert(1)</script>", "//evil.example", "/page", "#part", "file:///etc/passwd",
            "tel:123", "https:evil.example", "https:/evil.example", "http://", "https:///a", "mailto:", "https\u200B://a.b", " ", "intent://a#Intent;end",
        )) {
            for (text in listOf("[words](<$address>)", "[words]($address \"t\")", "[words][x]\n\n[x]: <$address>", "[wo[words]($address))ds]($address)")) {
                val page = MarkdownPage(text)
                assertFalse(page.html, "<a" in page.html || "href" in page.html)
                assertTrue("words" in page.html)
                assertTrue(page.rows.all { row -> (row.content as? Row.Content.Words)?.runs.orEmpty().all { it.link == null } })
            }
            assertNull(Markdown.safe(address))
        }
        assertEquals("https://a.b/%09%0A%00%20c", Markdown.safe("https://a.b/\t\n\u0000 c"))
    }

    @Test fun nothingGetsOutOfAnAddressATitleOrALanguage() {
        assertEquals("<p><a href=\"https://b.c/%22onclick=%22alert(1)\" title=\"d&quot; onclick=&quot;e\">a</a></p>", html("[a](<https://b.c/\"onclick=\"alert(1)> 'd\" onclick=\"e')"))
        assertEquals("<pre tabindex=\"0\"><code class=\"language-&quot;&gt;&lt;script&gt;\">a&lt;/code&gt;&lt;script&gt;\n</code></pre>\n", MarkdownPage("```\"><script>\na</code><script>\n```").html)
        assertEquals("<p>a\uFFFDb</p>", html("a\u0000b"))
        val page = MarkdownPage("# A </title><script>alert(1)</script> & *b*\n\n![c](https://d.e/f.png)")
        assertTrue("<title>A &lt;/title&gt;&lt;script&gt;alert(1)&lt;/script&gt; &amp; b</title>" in page.document)
        assertTrue(page.document.startsWith("<!DOCTYPE html>\n<html") && page.html in page.document && "default-src 'none'" in page.document)
        for (word in listOf("<script", "<img", "src=", "url(", "@import", "<link", "<iframe")) assertFalse(word in page.document)
        assertTrue("<title>document</title>" in Html.document("", "document"))
    }

    /** Each of these takes some parsers a time that grows with the square of the length, or more calls than fit in memory. */
    @Test fun anyRepeatedText() {
        val slow = listOf(
            "[", "*", ">", "`", "]", "(", "<", "_", "~", "\\", "&", "!", "#", "|", "-", "\n", "\t", "é", "\u0301", "[a](", "![", "[a]: ", "*a ", "**a _b ", "a**b", "a*", "_a *b_ ", "~~a ~b", "- ",
            "1. ", "> - ", "* * * a ", "-\t", "[[a](b)", "[a][", "<a ", "<a b=\"", "<!--", "<!-- a", "<?", "<a@", "`a``b", "a@", "a.b@", "www.", "http://", "https://a.b(", "https://a.b(c) ",
            "[https://a.b(", "[https://a.b(])", "https://a.b)", "https://a.b&c;", "| a ", "|\n", "a|", "&amp;", "a  \n", "a\\\n", "> a\n\n", "- a\n\n", "```\n", "~~~a\n", "    a\n", "[a]: b\n",
            "[a]: b 'c\n", "[a](b 'c", "[a](b (c", "[a](<b", "<div>\n", "[x](y)", "[![", "***a**", "a*b_c~", "[a]\n",
        ).mapNotNull { part ->
            val text = part.repeat(200_000 / part.length)
            val time = measureTime { assertTrue(MarkdownPage(text).html.length < 40 * text.length + 1000) }
            if (time.inWholeSeconds >= 5) "$part $time" else null
        }
        assertEquals(emptyList<String>(), slow)
    }

    @Test fun deepAndWideTexts() {
        for (text in listOf(
            (0 until 1500).joinToString("\n") { "  ".repeat(it) + "- a" }, "*a **b ".repeat(20000) + "c** d* ".repeat(20000), "[".repeat(50000) + "a" + "](https://b.c)".repeat(50000),
            (0 until 200).joinToString("\n\n") { ">".repeat(it) + " a" }, "- > ".repeat(20000) + "a", "[a]: https://b.c/" + "d".repeat(200_000) + "\n\n" + "[a]".repeat(60000),
            "|a".repeat(5000) + "\n" + "|-".repeat(5000) + "\n" + "|b\n".repeat(5000), "- a\n".repeat(30) + "  ".repeat(40) + "- b" + "\n".repeat(100_000),
        )) {
            val page = MarkdownPage(text)
            assertTrue(page.html.length < 30_000_000)
            assertTrue(page.rows.all { it.edges.size <= 6 })
        }
    }

    @Test fun aLongTextStops() {
        var steps = 0
        assertThrows(Stopped::class.java) { MarkdownPage("# A *b* c\n\nSome **words**.\n\n| a | b |\n| - | - |\n| c | d |\n\n".repeat(10000)) { if (++steps > 100) throw Stopped() } }
    }

    @Test fun rowsForListsAndQuotes() {
        val rows = MarkdownPage("1. a\n2. b\n   - [x] c\n   - [ ] d\n\n> e\n>\n> - ```\n>   f\n>   ```").rows
        assertEquals(listOf(Row.Marker.Number(1), Row.Marker.Number(2), Row.Marker.Task(true), Row.Marker.Task(false), null, Row.Marker.Bullet), rows.map { it.marker })
        assertEquals(listOf(Row.Edge.Item(1), Row.Edge.Item(0)), rows[2].edges)
        assertEquals(listOf(Row.Edge.Quote, Row.Edge.Item(0)), rows[5].edges)
        assertEquals(listOf(1, 0, 1, 0, 1, 1), rows.map { it.newEdges })
        assertEquals(listOf(false, true, true, true, false, false), rows.map { it.isClose })
        assertEquals(Row.Content.Code("f", null), rows[5].content)
    }

    @Test fun wordsWithTheirLook() = assertEquals(
        listOf(Row.Content.Words(listOf(
            Run("a "), Run("b ", isStrong = true), Run("c", isStrong = true, isEmphasis = true), Run(" "), Run("d", isCode = true, link = "https://e.f"), Run(" "), Run("g", isStruck = true), Run(" "),
            Run("h", isPicture = true), Run("\n"), Run("j"),
        ))),
        MarkdownPage("a **b *c*** [`d`](https://e.f) ~~g~~\n![h](i)  \nj").rows.map { it.content },
    )

    @Test fun longBlocksAreInPartsAndNothingIsLost() {
        for (part in listOf("word ", "é", "👩‍👩‍👧", "नि", "\u0301")) {
            val text = "a" + part.repeat(20000 / part.length)
            val rows = MarkdownPage(text).rows
            assertTrue(rows.size > 5 && rows.drop(1).all { it.isContinued })
            val all = rows.map { (it.content as Row.Content.Words).runs.joinToString("") { run -> run.text } }
            assertTrue(all.all { it.length in 1..3000 })
            assertEquals(text.trim(), all.joinToString("").trim())
            if (part == "👩‍👩‍👧") assertTrue(all.drop(1).all { it.startsWith(part) })
        }
        val table = MarkdownPage("| a | b |\n| - | - |\n" + "| c | d |\n".repeat(250)).rows.map { it.content as Row.Content.Table }
        assertEquals(listOf(1, 101, 201), table.map { it.first })
        assertEquals(listOf(100, 100, 50), table.map { it.rows.size })
    }

    @Test fun fileNames() {
        for ((text, name) in listOf(
            "# Hello, Markdown\n# b" to "hello-markdown", "Title!\n=====" to "title", "# Café 🍅 Übersicht" to "café-übersicht", "# Привет, мир" to "привет-мир", "# हिन्दी में" to "हिन्दी-में",
            "# 東京 2026" to "東京-2026", "# ../../a/b" to "a-b", "# 🍅" to "document", "## Two" to "document", "" to "document", "# *a* `b` [c](https://d.e)" to "a-b-c",
        )) assertEquals(name, MarkdownPage(text).fileName(null))
        assertEquals("My notes", MarkdownPage("a").fileName("My notes.md"))
    }
}
