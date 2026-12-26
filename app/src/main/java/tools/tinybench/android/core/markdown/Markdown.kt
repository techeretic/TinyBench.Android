package tools.tinybench.android.core.markdown

import java.util.Locale
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.text.LetterCase
import tools.tinybench.android.core.text.TextCounts
import tools.tinybench.android.core.text.TextFile

/**
 * A text in Markdown as a tree, by the same rules as the site's (GitHub's Markdown, where one line break is a space). The preview and
 * the HTML are both made from it, so they can't disagree. HTML that someone typed isn't a part of its own: it is text.
 * Takes time in step with the length, whatever the text is.
 */
class Markdown(text: String, goOn: () -> Unit = {}) {
    sealed interface Block {
        data class Heading(val level: Int, val words: List<Inline>) : Block
        data class Paragraph(val words: List<Inline>) : Block
        /** The language is what stands after the ```. */
        data class Code(val code: String, val language: String?) : Block
        data class Quote(val blocks: List<Block>) : Block
        /** [start] is the first number. Null for a list with bullets. [isTight]: without room between its items. */
        data class Items(val start: Int?, val isTight: Boolean, val items: List<Item>) : Block
        /** Each row has as many cells as the header, unless that would be far more than someone typed. */
        data class Table(val sides: List<Side?>, val header: List<List<Inline>>, val rows: List<List<List<Inline>>>) : Block
        data object Rule : Block
    }

    /** [isDone] is null for one that isn't a task. */
    data class Item(val isDone: Boolean?, val blocks: List<Block>)
    enum class Side { LEFT, CENTER, RIGHT }

    sealed interface Inline {
        data class Text(val text: String) : Inline
        data class Code(val code: String) : Inline
        data class Emphasis(val parts: List<Inline>) : Inline
        data class Strong(val parts: List<Inline>) : Inline
        data class Strikethrough(val parts: List<Inline>) : Inline
        /** Only with an address from [safe]. All others are just their text. */
        data class Link(val address: String, val title: String?, val parts: List<Inline>) : Inline
        /** The description. Pictures are never fetched, so nothing needs the address. */
        data class Picture(val words: String) : Inline
        data object LineBreak : Inline
    }

    val blocks: List<Block> = Blocks(TextFile.tidy(text).encodeToByteArray(), goOn).parse()

    companion object {
        /** How deep quotes and lists can go. What is deeper is text, so no typed text can fill the memory for calls. */
        const val MOST_CONTAINERS = 40
        const val MOST_STYLES = 24

        /**
         * The address as it goes into HTML and to Android, or null if a link must not go there: only to web pages and mail addresses.
         * Everything that isn't allowed in an address is encoded first, as the site does it. So nothing that a browser would skip, such
         * as a tab, is left when the beginning is compared.
         */
        fun safe(address: String): String? {
            val clean = StringBuilder(address.length)
            for (byte in address.encodeToByteArray()) {
                val code = byte.toInt() and 0xFF
                if (Scan.isAddress(code)) clean.append(code.toChar()) else clean.append('%').append(HEX[code shr 4]).append(HEX[code and 15])
            }
            return clean.toString().takeIf(::isSafe)
        }

        fun isSafe(address: String): Boolean {
            for (scheme in listOf("http://", "https://", "mailto:")) {
                if (!address.startsWith(scheme, ignoreCase = true)) continue
                val next = address.getOrNull(scheme.length) ?: return false
                return scheme == "mailto:" || next !in "/?#:@"
            }
            return false
        }

        private const val HEX = "0123456789ABCDEF"

        /** Only the words, without looks. */
        fun plain(parts: List<Inline>): String = parts.joinToString("") { part ->
            when (part) {
                is Inline.Text -> part.text
                is Inline.Code -> part.code
                is Inline.Picture -> part.words
                is Inline.Emphasis -> plain(part.parts)
                is Inline.Strong -> plain(part.parts)
                is Inline.Strikethrough -> plain(part.parts)
                is Inline.Link -> plain(part.parts)
                Inline.LineBreak -> "\n"
            }
        }
    }
}

/** All that the app makes of a text in Markdown. */
class MarkdownPage(text: String = "", goOn: () -> Unit = {}) {
    private val markdown = Markdown(text, goOn)
    /** The preview. */
    val rows = Rows.all(markdown, goOn)
    /** Without the page around it. */
    val html = Html.of(markdown, goOn)
    /** The first main heading, as the site takes it. */
    val title = markdown.blocks.firstNotNullOfOrNull { block ->
        (block as? Markdown.Block.Heading)?.takeIf { it.level == 1 }?.let { Markdown.plain(it.words).replace('\n', ' ').trim().ifEmpty { null } }
    }
    val words = TextCounts.words(text)

    /** A whole page to save, as the site makes it. */
    val document get() = Html.document(html, title ?: "document")

    /**
     * As on the site: "Hello, Markdown" becomes "hello-markdown". Letters of all scripts stay, which the site takes out. Without a heading
     * it is the name of the file that was opened, or "document".
     */
    fun fileName(openedFrom: String?): String {
        val title = title ?: return openedFrom?.let { FileName.clean(FileName.withoutExtension(it), "md") } ?: "document"
        val name = StringBuilder()
        var place = 0
        val small = title.lowercase(Locale.ROOT)
        while (place < small.length) {
            val point = small.codePointAt(place)
            place += Character.charCount(point)
            if (LetterCase.isLetterOrNumber(point) || Character.getType(point).toByte() in MARKS) name.appendCodePoint(point) else if (name.isNotEmpty() && !name.endsWith("-")) name.append('-')
        }
        return name.toString().trimEnd('-').let { if (it.isEmpty()) "document" else FileName.clean(it, "md") }
    }

    private companion object { val MARKS = setOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK) }
}
