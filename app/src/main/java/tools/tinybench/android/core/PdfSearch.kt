package tools.tinybench.android.core

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Looks for words in all a PDF can say them with: the text of its pages, form fields, notes and the addresses of links. Not in
 * scans and pictures. It would rather find too much than too little.
 */
object PdfSearch {
    data class Found(
        /** How often it is there. */
        val count: Int = 0,
        /** Where to put a box. A match on two lines has two. */
        val places: List<PageItems.Cut> = emptyList(),
        /** Pages that have it where nobody sees it. A small box in a corner makes the page a picture, and then it is gone too. */
        val hidden: List<Int> = emptyList(),
        /** Pages without any text, which can be scans. */
        val silent: List<Int> = emptyList(),
    ) {
        val pages get() = places.map { it.page }.distinct().sorted()
    }

    fun canFind(words: String) = FoldedText.pattern(words).isNotEmpty()

    fun find(words: String, file: File, scratch: File = file, goOn: (Float) -> Unit = {}): Found {
        val pattern = FoldedText.pattern(words)
        if (pattern.isEmpty()) return Found()
        var found = Found()
        each(file, scratch, goOn) { document, number ->
            val page = PageLetters(document, number)
            val size = page.space.size
            val here = mutableListOf<List<Frame>>()
            for (match in FoldedText(page.text.toString()).matches(pattern)) {
                val lines = page.frames(match).filter { it.overlaps(size.whole) }.map { it.grown(1f) }
                if (lines.isNotEmpty()) here += lines
            }
            for ((frame, texts) in notes(document.getPage(number - 1), page.space)) {
                if (frame == null || !frame.overlaps(size.whole) || texts.none { FoldedText(it).has(pattern) }) continue
                // What a field says can also be part of the page.
                if (here.flatten().none { it.contains(frame.grown(-1f)) }) here += listOf(frame.grown(2f))
            }
            var hidden = found.hidden
            if (here.isEmpty() && unseen(document, number, page).any { FoldedText(it).has(pattern) }) {
                here += listOf(Frame(0f, 0f, 12f, 12f))
                hidden = hidden + number
            }
            found = Found(
                found.count + here.size, found.places + here.flatten().map { PageItems.Cut(number, it, size) }, hidden,
                if (page.text.isBlank()) found.silent + number else found.silent,
            )
        }
        return found
    }

    /** What a page says to someone who reads it, with its form fields and links. Anything in it can be found on the page again. */
    private class PageWords(document: PDDocument, number: Int) {
        val letters = PageLetters(document, number)
        val text: String
        private val others = mutableListOf<Pair<IntRange, Frame>>()

        init {
            val whole = letters.space.size.whole
            val said = FoldedText(letters.text.toString())
            val all = StringBuilder(letters.text)
            for ((frame, texts) in notes(document.getPage(number - 1), letters.space)) {
                if (frame == null || !frame.overlaps(whole)) continue
                for (one in texts.map { it.removePrefix("mailto:").removePrefix("tel:") }.distinct()) {
                    val pattern = FoldedText.pattern(one)
                    if (pattern.isEmpty() || said.has(pattern)) continue
                    all.append("\n")
                    others += (all.length until all.length + one.length) to frame.grown(1f)
                    all.append(one)
                }
            }
            text = all.toString()
        }

        fun frames(range: IntRange): List<Frame> {
            val inText = if (range.first < letters.text.length) letters.frames(range.first..minOf(range.last, letters.text.length - 1)) else emptyList()
            return (inText + others.filter { it.first.first <= range.last && range.first <= it.first.last }.map { it.second }).filter { it.overlaps(letters.space.size.whole) }.map { it.grown(1f) }
        }
    }

    /** The text of each page. */
    fun texts(file: File, goOn: (Float) -> Unit = {}): List<String> = buildList { each(file, file, goOn) { document, number -> add(PageWords(document, number).text) } }

    /** Where to box these parts of the [texts], by page, and the same words wherever else they are on that page. Says how many are nowhere. */
    fun places(parts: Map<Int, List<IntRange>>, file: File, scratch: File = file, goOn: (Float) -> Unit = {}): Pair<Found, Int> {
        val places = mutableListOf<PageItems.Cut>()
        var missing = 0
        each(file, scratch, goOn) { document, number ->
            val ranges = parts[number].orEmpty()
            if (ranges.isEmpty()) return@each
            val page = PageWords(document, number)
            val folded = FoldedText(page.text)
            val here = mutableListOf<Frame>()
            fun add(frames: List<Frame>) { for (frame in frames) if (here.none { it.contains(frame) }) here += frame }
            for (range in ranges) page.frames(range).let { if (it.isEmpty()) missing++ else add(it) }
            for (words in ranges.map { page.text.substring(it) }.distinct()) for (match in folded.matches(FoldedText.pattern(words))) add(page.frames(match))
            places += here.map { PageItems.Cut(number, it, page.letters.space.size) }
        }
        return Found(places.size, places) to missing
    }

    /** The numbers of the pages that have each of these. */
    fun pagesWith(words: List<String>, file: File, goOn: (Float) -> Unit = {}): Map<String, List<Int>> {
        val patterns = words.distinct().associateWith(FoldedText::pattern).filterValues { it.isNotEmpty() }
        val found = LinkedHashMap<String, MutableList<Int>>()
        if (patterns.isEmpty()) return found
        each(file, file, goOn) { document, number ->
            val texts = unseen(document, number, PageLetters(document, number)).map(::FoldedText)
            for ((word, pattern) in patterns) if (texts.any { it.has(pattern) }) found.getOrPut(word) { mutableListOf() } += number
        }
        return found
    }

    private fun each(file: File, scratch: File, goOn: (Float) -> Unit, work: (PDDocument, Int) -> Unit) = PdfFiles.writing(emptyList()) {
        PdfFiles.load(file, scratch = scratch).use { document ->
            for (number in 1..document.numberOfPages) {
                goOn((number - 1f) / document.numberOfPages)
                work(document, number)
            }
        }
    }

    /** Everything the page says, whether it shows that or not. */
    private fun unseen(document: PDDocument, number: Int, letters: PageLetters): List<String> {
        val page = document.getPage(number - 1)
        val texts = mutableListOf(letters.text.toString())
        notes(page, letters.space).forEach { texts += it.second }
        // Descriptions of what is drawn, for people who can't see it.
        val parser = PDFStreamParser(page)
        while (true) {
            val token = parser.parseNextToken() ?: break
            if (token is COSDictionary) texts += texts(token)
        }
        page.resources?.cosObject?.getDictionaryObject(COSName.PROPERTIES)?.let { texts += texts(it) }
        return texts
    }

    /** What notes, links and fields say, and where they are. */
    private fun notes(page: PDPage, space: PageSpace): List<Pair<Frame?, List<String>>> {
        val list = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return emptyList()
        return (0 until list.size()).mapNotNull { list.getObject(it) as? COSDictionary }.map { note ->
            val area = (note.getDictionaryObject(COSName.RECT) as? COSArray)?.takeIf { it.size() == 4 }?.let { space.shown(PDRectangle(it)) }
            val chain = generateSequence(note) { it.getDictionaryObject(COSName.PARENT) as? COSDictionary }.take(20)
            area to chain.flatMap { texts(it, depth = 4) }.toList()
        }
    }

    /** All strings in it. Not in pages and parents, which lead everywhere. */
    private fun texts(from: COSBase, depth: Int = 12): List<String> {
        val found = mutableListOf<String>()
        val seen = Collections.newSetFromMap(IdentityHashMap<COSBase, Boolean>())
        fun read(value: COSBase?, left: Int) {
            when (value) {
                is COSString -> {
                    val text = value.string
                    found += text
                    // Addresses have some letters as numbers.
                    if ('%' in text) found += text.replace(Regex("%([0-9A-Fa-f]{2})")) { it.groupValues[1].toInt(16).toChar().toString() }
                }
                is COSArray -> if (left > 0 && seen.add(value)) for (index in 0 until value.size()) read(value.getObject(index), left - 1)
                is COSDictionary -> if (left > 0 && seen.add(value)) {
                    for (key in value.keySet()) if (key.name !in LEADS_AWAY) read(value.getDictionaryObject(key), left - 1)
                    if (value is COSStream && value.getNameAsString(COSName.SUBTYPE) == "Form") {
                        value.createInputStream().use { drawing ->
                            val parser = PDFStreamParser(drawing.readBytes())
                            while (true) when (val token = parser.parseNextToken() ?: break) {
                                is Operator -> Unit
                                is COSString, is COSArray -> read(token, left - 1)
                            }
                        }
                    }
                }
            }
        }
        read(from, depth)
        return found
    }

    private val LEADS_AWAY = setOf("P", "Parent", "Kids", "Popup", "IRT", "Dest", "D", "Resources", "Font", "Pg")
}
