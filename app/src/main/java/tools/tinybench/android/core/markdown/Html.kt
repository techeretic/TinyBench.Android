package tools.tinybench.android.core.markdown

import tools.tinybench.android.core.markdown.Markdown.Block
import tools.tinybench.android.core.markdown.Markdown.Inline

/**
 * The tree as HTML, in the site's form. Everything someone typed is escaped, also in addresses and titles, so the only tags are the ones
 * written here.
 */
object Html {
    internal fun of(markdown: Markdown, goOn: () -> Unit) = StringBuilder().also { write(markdown.blocks, false, it, goOn) }.toString()

    /** A complete page, as the site saves it. It loads nothing, and says so to the browser. */
    fun document(html: String, title: String) = """
        |<!DOCTYPE html>
        |<html>
        |<head>
        |<meta charset="utf-8">
        |<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">
        |<meta name="viewport" content="width=device-width, initial-scale=1">
        |<title>
        """.trimMargin().trimEnd() + escaped(title) + "</title>\n<style>$STYLE</style>\n</head>\n<body dir=\"auto\">\n" + html + "\n</body>\n</html>\n"

    private const val STYLE = "body{font:16px/1.6 system-ui,sans-serif;max-width:720px;margin:2rem auto;padding:0 1rem;color:#222}" +
        "pre{background:#f4f4f5;padding:1rem;border-radius:8px;overflow:auto}code{font-family:ui-monospace,monospace}" +
        "table{border-collapse:collapse}td,th{border:1px solid #ddd;padding:.4rem .6rem}" +
        "blockquote{border-left:4px solid #ddd;margin:0;padding-left:1rem;color:#555}"

    private fun write(blocks: List<Block>, isTight: Boolean, html: StringBuilder, goOn: () -> Unit) {
        for (block in blocks) {
            goOn()
            when (block) {
                is Block.Heading -> { html.append("<h${block.level}>"); inline(block.words, html); html.append("</h${block.level}>\n") }
                is Block.Paragraph -> if (isTight) { inline(block.words, html); html.append('\n') } else { html.append("<p>"); inline(block.words, html); html.append("</p>\n") }
                // They scroll sideways, so they can be reached without a mouse, as on the site.
                is Block.Code -> html.append("<pre tabindex=\"0\"><code").append(block.language?.let { " class=\"language-${escaped(it)}\"" }.orEmpty()).append('>')
                    .append(escaped(block.code)).append("</code></pre>\n")
                is Block.Quote -> { html.append("<blockquote>\n"); write(block.blocks, false, html, goOn); html.append("</blockquote>\n") }
                is Block.Items -> write(block, html, goOn)
                is Block.Table -> write(block, html, goOn)
                Block.Rule -> html.append("<hr>\n")
            }
        }
    }

    private fun write(list: Block.Items, html: StringBuilder, goOn: () -> Unit) {
        html.append(when (list.start) { null -> "<ul>\n"; 1 -> "<ol>\n"; else -> "<ol start=\"${list.start}\">\n" })
        for (item in list.items) {
            html.append("<li>")
            var blocks = item.blocks
            if (item.isDone != null) {
                val box = "<input aria-label=\"Task\" ${if (item.isDone) "checked=\"\" " else ""}disabled=\"\" type=\"checkbox\"> "
                val first = blocks.firstOrNull()
                if (!list.isTight && first is Block.Paragraph) {
                    html.append("<p>").append(box)
                    inline(first.words, html)
                    html.append("</p>\n")
                    blocks = blocks.drop(1)
                } else html.append(box)
            }
            write(blocks, list.isTight, html, goOn)
            html.append("</li>\n")
        }
        html.append(if (list.start == null) "</ul>\n" else "</ol>\n")
    }

    private fun write(table: Block.Table, html: StringBuilder, goOn: () -> Unit) {
        fun row(cells: List<List<Inline>>, tag: String) {
            html.append("<tr>\n")
            for (index in 0 until minOf(cells.size, table.sides.size)) {
                html.append('<').append(tag)
                table.sides[index]?.let { html.append(" align=\"").append(it.name.lowercase(java.util.Locale.ROOT)).append('"') }
                html.append('>')
                inline(cells[index], html)
                html.append("</").append(tag).append(">\n")
            }
            html.append("</tr>\n")
        }
        html.append("<table>\n<thead>\n")
        row(table.header, "th")
        html.append("</thead>\n")
        if (table.rows.isNotEmpty()) html.append("<tbody>")
        for ((number, cells) in table.rows.withIndex()) { if (number and 63 == 0) goOn(); row(cells, "td") }
        if (table.rows.isNotEmpty()) html.append("</tbody>")
        html.append("</table>\n")
    }

    private fun inline(parts: List<Inline>, html: StringBuilder) {
        fun tagged(tag: String, parts: List<Inline>) { html.append('<').append(tag).append('>'); inline(parts, html); html.append("</").append(tag).append('>') }
        for (part in parts) when (part) {
            is Inline.Text -> html.append(escaped(part.text))
            is Inline.Code -> html.append("<code>").append(escaped(part.code)).append("</code>")
            is Inline.Emphasis -> tagged("em", part.parts)
            is Inline.Strong -> tagged("strong", part.parts)
            is Inline.Strikethrough -> tagged("del", part.parts)
            is Inline.Link -> {
                html.append("<a href=\"").append(escaped(part.address)).append('"')
                part.title?.let { html.append(" title=\"").append(escaped(it)).append('"') }
                html.append('>')
                inline(part.parts, html)
                html.append("</a>")
            }
            is Inline.Picture -> {
                // No <img>, which would fetch something once the file is opened.
                val words = escaped(part.words.ifEmpty { "Picture" })
                html.append("<span role=\"img\" aria-label=\"$words\">$words</span>")
            }
            Inline.LineBreak -> html.append("<br>")
        }
    }

    fun escaped(text: String): String {
        if (text.none { it in "&<>\"'\u0000" }) return text
        val out = StringBuilder(text.length + 16)
        for (sign in text) when (sign) {
            '&' -> out.append("&amp;")
            '<' -> out.append("&lt;")
            '>' -> out.append("&gt;")
            '"' -> out.append("&quot;")
            '\'' -> out.append("&#39;")
            '\u0000' -> out.append('\uFFFD')
            else -> out.append(sign)
        }
        return out.toString()
    }
}
