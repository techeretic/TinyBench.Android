package tools.tinybench.android.core.data

import java.text.Collator

/** Tables as text. Follows the website. */
object Csv {
    /** [trouble] has the rows, from 1, with a quote that isn't closed or comes in the middle. */
    class Table(val rows: List<List<String>>, val delimiter: Char?, val trouble: List<Int>)
    enum class NotTable { NO_LIST, MIXED }
    class Unreadable(val kind: NotTable) : Exception("$kind")

    private val DELIMITERS = listOf(',', '\t', ';', '|')

    /** JSON or a table. The delimiter is found if there is none. */
    fun read(text: String, delimiter: Char? = null, goOn: () -> Unit = {}): Table {
        val plain = text.removePrefix("\uFEFF")
        if (plain.trimStart().let { it.startsWith("[") || it.startsWith("{") }) {
            val json = try { Json.read(plain) } catch (_: Json.Problem) { null }
            if (json != null) return Table(rows(json), null, emptyList())
        }
        val own = delimiter ?: guess(plain)
        val trouble = mutableListOf<Int>()
        return Table(split(plain, own, Int.MAX_VALUE, trouble, goOn), own, trouble)
    }

    /** The one that gives rows the same length, and the most columns. */
    private fun guess(text: String): Char {
        var best = ','; var least = Double.MAX_VALUE; var most = 1.99
        for (one in DELIMITERS) {
            val rows = split(text, one, 10, mutableListOf()) {}
            if (rows.isEmpty()) continue
            val average = rows.sumOf { it.size } / rows.size.toDouble()
            val change = rows.zipWithNext().sumOf { (a, b) -> kotlin.math.abs(a.size - b.size) }.toDouble()
            if (average > 1.99 && (change < least || (change == least && average > most))) { best = one; least = change; most = average }
        }
        return best
    }

    private fun split(text: String, delimiter: Char, most: Int, trouble: MutableList<Int>, goOn: () -> Unit): List<List<String>> {
        val rows = mutableListOf<List<String>>(); var row = ArrayList<String>()
        var at = 0
        fun end() { if (row.any { it.isNotBlank() }) rows += row; row = ArrayList(row.size); if (rows.size % 1000 == 0) goOn() }
        if (text.isEmpty()) return rows
        while (rows.size < most) {
            if (text.getOrNull(at) == '"') {
                val cell = StringBuilder(); at++
                while (true) {
                    val quote = text.indexOf('"', at)
                    if (quote < 0) { trouble += rows.size + 1; cell.append(text, at, text.length); at = text.length; break }
                    cell.append(text, at, quote); at = quote + 1
                    if (text.getOrNull(at) == '"') { cell.append('"'); at++; continue }
                    // Spaces after the quote don't matter.
                    var next = at
                    while (text.getOrNull(next) == ' ') next++
                    val sign = text.getOrNull(next)
                    if (sign == null || sign == delimiter || sign == '\n' || sign == '\r') { at = next; break }
                    if (trouble.lastOrNull() != rows.size + 1) trouble += rows.size + 1
                    cell.append('"')
                }
                row += cell.toString()
            } else {
                val from = at
                while (at < text.length && text[at] != delimiter && text[at] != '\n' && text[at] != '\r') at++
                row += text.substring(from, at)
            }
            if (at >= text.length) { end(); return rows }
            if (text[at] == delimiter) { at++; continue }
            at += if (text[at] == '\r' && text.getOrNull(at + 1) == '\n') 2 else 1
            end()
            if (at >= text.length) return rows
        }
        return rows
    }

    private fun words(value: Json): String = when (value) { is Json.Null -> ""; is Json.Text -> value.value; else -> value.write() }
    private fun rows(json: Json): List<List<String>> {
        val list = (json as? Json.Array)?.items ?: if (json is Json.Object) listOf(json) else emptyList()
        if (list.isEmpty()) throw Unreadable(NotTable.NO_LIST)
        if (list.all { it is Json.Array }) return list.map { (it as Json.Array).items.map(::words) }
        if (!list.all { it is Json.Object }) throw Unreadable(NotTable.MIXED)
        fun flat(value: Json.Object, before: String, to: MutableMap<String, String>) { for ((name, member) in value.members) if (member is Json.Object) flat(member, "$before$name.", to) else to["$before$name"] = words(member) }
        val flat = list.map { LinkedHashMap<String, String>().also { to -> flat(it as Json.Object, "", to) } }
        val names = flat.flatMapTo(LinkedHashSet()) { it.keys }.toList()
        return listOf(names) + flat.map { row -> names.map { row[it] ?: "" } }
    }

    /** A name for each column. One without a name gets [unnamed], and a second one with the same name a number. */
    fun names(first: List<String>?, width: Int, unnamed: (Int) -> String): List<String> {
        val seen = HashMap<String, Int>()
        return List(width) { index -> val name = first?.getOrNull(index)?.trim()?.ifEmpty { null } ?: unnamed(index + 1); val count = seen.merge(name, 1, Int::plus)!!; if (count > 1) "$name ($count)" else name }
    }

    private val NUMBER = Regex("[-+]?(\\d{1,3}(,\\d{3})+|\\d+)?(\\.\\d+)?([eE][-+]?\\d+)?")
    /** "1,234.5" and "-3e2", or null. */
    fun number(text: String): Double? {
        val plain = text.trim()
        if (plain.isEmpty() || (plain[0] !in '0'..'9' && plain[0] !in "+-.") || !NUMBER.matches(plain) || plain.none { it in '0'..'9' }) return null
        return plain.replace(",", "").toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Numbers by value, words as people sort them ("item 2" before "item 10"), and empty ones last. */
    class Order : Comparator<String> {
        private val collator: Collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        private val numbers = HashMap<String, Double?>()
        private fun number(text: String) = numbers.getOrPut(text) { Csv.number(text) }
        override fun compare(a: String, b: String): Int {
            if (a == b) return 0
            if (a.isEmpty()) return 1
            if (b.isEmpty()) return -1
            val x = number(a); val y = number(b)
            // Each kind on its own, so that there is one order for all.
            if (x != null || y != null) return if (x == null) 1 else if (y == null) -1 else x.compareTo(y)
            val left = parts(a); val right = parts(b)
            for (index in 0 until minOf(left.size, right.size)) {
                val one = left[index]; val other = right[index]
                val order = if (one[0] in '0'..'9' && other[0] in '0'..'9') one.trimStart('0').let { p -> other.trimStart('0').let { q -> if (p.length != q.length) p.length - q.length else p.compareTo(q) } } else collator.compare(one, other)
                if (order != 0) return order
            }
            return left.size - right.size
        }
        private val known = HashMap<String, List<String>>()
        private fun parts(text: String) = known.getOrPut(text) { if (text.none { it in '0'..'9' }) listOf(text) else PARTS.findAll(text).map { it.value }.toList() }
        private companion object { val PARTS = Regex("[0-9]+|[^0-9]+", RegexOption.DOT_MATCHES_ALL) }
    }

    enum class Kind { NUMBER, DATE, YES_NO, TEXT, EMPTY }
    class Facts(val kind: Kind, val filled: Int, val empty: Int, val unique: Int, val common: List<Pair<String, Int>>, val least: String = "", val most: String = "", val numbers: DoubleArray = DoubleArray(0)) {
        val sum get() = numbers.sum()
        val middle get() = numbers.size.let { if (it % 2 == 1) numbers[it / 2] else (numbers[it / 2 - 1] + numbers[it / 2]) / 2 }
    }
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}([ T]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(Z|[+-]\\d{2}:?\\d{2})?)?")
    private val YES_NO = setOf("true", "false", "yes", "no")

    fun facts(values: List<String>): Facts {
        val filled = values.filter { it.isNotBlank() }
        val counts = filled.groupingBy { it }.eachCount()
        val order = Order()
        val common = counts.toList().sortedWith { a, b -> if (a.second != b.second) b.second - a.second else order.compare(a.first, b.first) }.take(5)
        fun made(kind: Kind, least: String = "", most: String = "", numbers: DoubleArray = DoubleArray(0)) = Facts(kind, filled.size, values.size - filled.size, counts.size, common, least, most, numbers)
        if (filled.isEmpty()) return made(Kind.EMPTY)
        val numbers = filled.mapNotNull(::number)
        if (numbers.size >= filled.size * 0.9) return made(Kind.NUMBER, numbers = numbers.toDoubleArray().also { it.sort() })
        if (filled.all { DATE.matches(it.trim()) }) return made(Kind.DATE, filled.minOf { it.trim() }, filled.maxOf { it.trim() })
        return made(if (filled.all { it.trim().lowercase() in YES_NO }) Kind.YES_NO else Kind.TEXT)
    }

    enum class Form(val ending: String) { CSV("csv"), TSV("tsv"), JSON("json"), MARKDOWN("md") }

    /** [isSafe] puts a ' before what a spreadsheet would run as a formula. */
    fun write(names: List<String>, rows: List<List<String>>, form: Form, hasNames: Boolean, isSafe: Boolean = false): String {
        val to = StringBuilder()
        when (form) {
            Form.JSON -> return Json.Array(rows.map { row -> if (hasNames) Json.Object(names.indices.associateTo(LinkedHashMap()) { names[it] to Json.Text(row.getOrElse(it) { "" }) }) else Json.Array(row.map(Json::Text)) }).write("  ")
            Form.MARKDOWN -> {
                fun line(cells: List<String>) = cells.joinTo(to, " | ", "| ", " |") { it.replace("\\", "\\\\").replace("|", "\\|").replace(Regex("\\r?\\n"), "<br>") }
                line(names); to.append('\n'); line(names.map { "---" })
                for (row in rows) { to.append('\n'); line(names.indices.map { row.getOrElse(it) { "" } }) }
            }
            else -> {
                val delimiter = if (form == Form.TSV) '\t' else ','
                fun line(cells: List<String>) = cells.forEachIndexed { index, cell -> if (index > 0) to.append(delimiter); to.append(cell(if (isSafe && cell.isNotEmpty() && cell[0] in "=+-@\t\r" && number(cell) == null) "'$cell" else cell, delimiter)) }
                if (hasNames) { line(names); if (rows.isNotEmpty()) to.append("\r\n") }
                rows.forEachIndexed { index, row -> if (index > 0) to.append("\r\n"); line(row) }
            }
        }
        return to.toString()
    }

    fun cell(text: String, delimiter: Char = ',') = if (text.isNotEmpty() && (text.any { it == '"' || it == delimiter || it == '\n' || it == '\r' } || text.first() == ' ' || text.last() == ' ' || text[0] == '\uFEFF')) "\"${text.replace("\"", "\"\"")}\"" else text
}
