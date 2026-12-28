package tools.tinybench.android.desk

import android.content.res.Resources
import java.io.File
import java.lang.ref.SoftReference
import java.text.NumberFormat
import tools.tinybench.android.R
import tools.tinybench.android.job.Terms
import tools.tinybench.android.core.data.Csv
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.text.TextFile
import tools.tinybench.android.core.text.TextProblem
import tools.tinybench.android.ui.TableSheet

/** CSV Viewer: a table to look through, sort and filter, and to save in another form. */
object TableViewer : Desk() {
    private enum class Delimiter(val sign: Char?, val title: Int) { AUTO(null, R.string.schema_auto), COMMA(',', R.string.csv_comma), SEMICOLON(';', R.string.csv_semicolon), TAB('\t', R.string.indent_tab), PIPE('|', R.string.csv_pipe) }
    /** The rows that are shown, in their order. [numbers] are their places in the text. */
    class Sheet(val names: List<String>, val rows: List<List<String>>, val numbers: IntArray, /** From 1, and below 0 for the other way around. */ val sortedBy: Int)
    private class Read(val of: String, val delimiter: Char?, val table: Csv.Table)

    /** A file can be larger than a text in the box. */
    private const val MOST = 30_000_000
    private const val MOST_TO_COPY = 2_000_000
    override val words = Words(label = R.string.csv_text, hint = R.string.csv_hint, isCode = true)
    override val document = Document("table-file", R.string.csv_other_file, listOf("text/*", "application/*"))
    private val delimiter = Choice("delimiter", R.string.csv_delimiter, Delimiter.entries, Delimiter.AUTO, isList = true) { getString(it.title) }
    private val hasHeader = Switch("header", R.string.csv_header, true)
    private val filter = Line("filter", R.string.csv_filter)
    private val form = Choice("form", R.string.csv_form, Csv.Form.entries, Csv.Form.CSV) { if (it == Csv.Form.MARKDOWN) "Markdown" else it.name }
    private val isSafe = Switch("safe", R.string.csv_safe, true)
    private val sorted = HiddenNumber("sorted")

    @Volatile private var last = SoftReference<Read>(null)
    private fun given(answers: Answers) = answers[words].ifEmpty { answers[document]?.content as? String ?: "" }
    private fun table(answers: Answers, goOn: () -> Unit): Csv.Table {
        val text = given(answers); val sign = answers[delimiter].sign
        last.get()?.takeIf { it.of === text && it.delimiter == sign }?.let { return it.table }
        return Csv.read(text, sign, goOn).also { last = SoftReference(Read(text, sign, it)) }
    }
    /** Only of what is read already, as the screen asks for it. */
    private fun names(answers: Answers, say: Resources): List<String> = last.get()?.takeIf { it.of === given(answers) }?.table?.let { names(it, answers, say) }.orEmpty()
    private fun names(table: Csv.Table, answers: Answers, say: Resources) = Csv.names(table.rows.firstOrNull()?.takeIf { answers[hasHeader] }, width(table)) { say.getString(R.string.csv_column, it) }
    private fun width(table: Csv.Table) = table.rows.maxOfOrNull { it.size } ?: 0

    private fun columns(id: String, label: Int, count: Int, first: Int, answers: Answers) =
        Choice(id, label, (first..count).toList(), first, isList = true) { index -> if (index == 0) getString(R.string.csv_all_columns) else names(answers, this).getOrNull(index - 1) ?: getString(R.string.csv_column, index) }
    private fun count(answers: Answers) = last.get()?.takeIf { it.of === given(answers) }?.table?.let(::width) ?: 0
    private fun filtered(answers: Answers) = columns("filter-in", R.string.csv_in, count(answers), 0, answers)
    private fun about(answers: Answers) = columns("about", R.string.csv_stats_of, count(answers), 1, answers)

    private const val SAMPLE = "name,city,joined,orders,total,active\nAda Lovelace,London,2024-01-15,12,\"1,204.50\",true\nGrace Hopper,New York,2023-11-02,30,3310.00,true\nAlan Turing,Manchester,2024-03-20,4,98.75,false\n" +
        "Katherine Johnson,Hampton,2022-07-09,18,2045.10,true\nLinus Torvalds,Portland,2024-02-28,7,310.00,true\nMargaret Hamilton,Boston,2023-05-17,22,1980.40,false\nTim Berners-Lee,Geneva,2021-12-01,15,1500.00,true\nRadia Perlman,Seattle,2024-04-11,9,875.25,true\n"

    override fun read(document: Document, name: String, file: File): Any = try { TextFile.read(file, MOST) } catch (e: TextProblem) {
        throw Refused(when (e.kind) { TextProblem.Kind.TOO_BIG -> R.string.csv_too_big; TextProblem.Kind.NOT_TEXT -> R.string.not_text; TextProblem.Kind.UNREADABLE -> R.string.cant_open_file })
    }
    private fun fresh(answers: Answers) = answers.with(sorted, 0).with(filter, "").with(filtered(answers), 0).with(about(answers), 1)
    override fun withFile(answers: Answers, document: Document, picked: Picked) = fresh(answers).with(words, "").with(document, picked)

    override fun parts(answers: Answers) = listOfNotNull(if (answers[words].isEmpty() && answers[document] != null) document else sample(answers, words, SAMPLE), delimiter, hasHeader) +
        if (given(answers).isBlank()) emptyList() else listOf(filter, filtered(answers))
    override fun options(answers: Answers) = listOf(form) + when (answers[form]) {
        Csv.Form.CSV, Csv.Form.TSV -> listOf(isSafe, Hint(R.string.csv_safe_note)); Csv.Form.JSON -> if (answers[hasHeader]) emptyList() else listOf(Hint(R.string.csv_json_note)); Csv.Form.MARKDOWN -> emptyList()
    }
    override fun summary(answers: Answers, say: Resources) = "${say.getString(R.string.csv_form)}: ${form.name(say, answers[form])}"

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        if (given(answers).isBlank()) return Made()
        val table = try { table(answers, work.goOn) } catch (e: Csv.Unreadable) {
            return trouble(say.getString(if (e.kind == Csv.NotTable.NO_LIST) R.string.csv_no_list else R.string.csv_mixed))
        } catch (_: OutOfMemoryError) { return trouble(say.getString(R.string.csv_too_big)) }
        val names = names(table, answers, say)
        val first = if (answers[hasHeader]) 1 else 0
        val sought = answers[filter].trim()
        val where = answers[filtered(answers)].coerceAtMost(names.size) - 1
        var shown = (first until table.rows.size).filter { index ->
            if (index % 1000 == 0) work.goOn()
            sought.isEmpty() || if (where < 0) table.rows[index].any { it.contains(sought, true) } else table.rows[index].getOrElse(where) { "" }.contains(sought, true)
        }
        val by = answers[sorted].toInt().let { if (kotlin.math.abs(it) > names.size) 0 else it }
        if (by != 0) {
            val column = kotlin.math.abs(by) - 1
            val order = Csv.Order()
            fun cell(index: Int) = table.rows[index].getOrElse(column) { "" }
            var steps = 0
            // Cells without anything come last, whichever way it goes.
            shown = shown.sortedWith { a, b ->
                if (steps++ % 10_000 == 0) work.goOn()
                val one = cell(a); val other = cell(b)
                if (one.isBlank() || other.isBlank()) one.isBlank().compareTo(other.isBlank()) else order.compare(one, other).let { if (by < 0) -it else it }
            }
        }
        val number = NumberFormat.getIntegerInstance(work.locale)
        val rows = shown.map { table.rows[it] }
        val total = table.rows.size - first
        val source = when (table.delimiter) { null -> "JSON"; else -> Delimiter.entries.find { it.sign == table.delimiter }?.let { say.getString(it.title) } ?: "${table.delimiter}" }
        val facts = listOfNotNull(
            Block.Row(say.getString(R.string.csv_rows), number.format(total), "rows"), Block.Row(say.getString(R.string.csv_columns), number.format(names.size), "columns"),
            Block.Row(say.getString(if (table.delimiter == null) R.string.csv_source else R.string.csv_delimiter), source, "source"), if (sought.isEmpty()) null else Block.Row(say.getString(R.string.csv_matching), number.format(shown.size), "matching"),
        )
        val sheet = Sheet(names, rows, IntArray(shown.size) { shown[it] + 1 - first }, by)
        val column = answers[about(answers)].coerceIn(1, maxOf(names.size, 1)) - 1
        val form = answers[form]; val safe = answers[isSafe]; val header = answers[hasHeader]
        val isSmall = given(answers).length <= MOST_TO_COPY
        val title = answers[document]?.takeIf { answers[words].isEmpty() }?.name?.let(FileName::withoutExtension) ?: Terms(work.say).of("table")
        val mime = when (form) { Csv.Form.CSV -> "text/csv"; Csv.Form.TSV -> "text/tab-separated-values"; Csv.Form.JSON -> "application/json"; Csv.Form.MARKDOWN -> "text/markdown" }
        val matching = if (sought.isEmpty()) say.count(R.plurals.csv_rows_count, total) else "${number.format(shown.size)} / ${number.format(total)}"
        return Made(
            listOfNotNull(
                Block.Rows(null, facts),
                table.trouble.takeIf { it.isNotEmpty() }?.let { bad -> Block.Trouble(say.getQuantityString(R.plurals.csv_trouble, bad.size, bad.size, bad.take(5).joinToString() + if (bad.size > 5) "…" else "")) },
                if (shown.isEmpty()) Block.Note(say.getString(R.string.csv_no_rows)) else Block.Drawn { TableSheet(it, sheet) },
                Block.Drawn { job -> tools.tinybench.android.ui.Parts(job, listOf(Section(R.string.csv_stats), about(answers))) }.takeIf { rows.isNotEmpty() },
                about(Csv.facts(rows.map { it.getOrElse(column) { "" } }), work).takeIf { rows.isNotEmpty() },
                Block.Note(say.getString(R.string.csv_view_note)).takeIf { sought.isNotEmpty() || by != 0 },
            ),
            words = if (isSmall && shown.isNotEmpty()) Csv.write(names, rows, form, header, safe) else null, fact = matching,
            files = if (shown.isEmpty()) emptyList() else listOf(MadeFile("${FileName.clean(title, form.ending)}.${form.ending}", mime) { it.write(Csv.write(names, rows, form, header, safe).toByteArray()) }),
            copyWords = R.string.csv_copy, extra = sheet,
        )
    }

    private fun about(facts: Csv.Facts, work: Work): Block {
        val say = work.say
        val whole = NumberFormat.getIntegerInstance(work.locale)
        val number = NumberFormat.getNumberInstance(work.locale).apply { maximumFractionDigits = 4 }
        fun row(name: Int, value: String, id: String) = Block.Row(say.getString(name), value, id)
        val kind = say.getString(when (facts.kind) { Csv.Kind.NUMBER -> R.string.csv_kind_number; Csv.Kind.DATE -> R.string.csv_kind_date; Csv.Kind.YES_NO -> R.string.csv_kind_yes_no; Csv.Kind.TEXT -> R.string.csv_kind_text; Csv.Kind.EMPTY -> R.string.csv_kind_empty })
        val rows = mutableListOf(row(R.string.csv_kind, kind, "kind"), row(R.string.csv_filled, whole.format(facts.filled), "filled"), row(R.string.csv_empty, whole.format(facts.empty), "empty"), row(R.string.csv_unique, whole.format(facts.unique), "unique"))
        if (facts.numbers.isNotEmpty()) rows += listOf(
            row(R.string.csv_least, number.format(facts.numbers.first()), "least"), row(R.string.csv_most, number.format(facts.numbers.last()), "most"), row(R.string.csv_mean, number.format(facts.sum / facts.numbers.size), "mean"),
            row(R.string.csv_middle, number.format(facts.middle), "middle"), row(R.string.csv_sum, number.format(facts.sum), "sum"),
        )
        if (facts.kind == Csv.Kind.DATE) rows += listOf(row(R.string.csv_earliest, facts.least, "least"), row(R.string.csv_latest, facts.most, "most"))
        if (facts.common.isNotEmpty() && facts.common[0].second > 1) rows += row(R.string.csv_common, facts.common.joinToString { (value, times) -> "${if (value.length > 40) value.take(40) + "…" else value} (${whole.format(times)})" }, "common")
        return Block.Rows(null, rows)
    }

    /** Up, down, and as it was. */
    fun sort(job: DeskJob, column: Int) = job.set(sorted, when (job.answers[sorted]) { column + 1L -> -(column + 1L); -(column + 1L) -> 0L; else -> column + 1L })
}
