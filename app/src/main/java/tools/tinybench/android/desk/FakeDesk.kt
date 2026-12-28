package tools.tinybench.android.desk

import android.content.res.Resources
import androidx.compose.ui.text.input.KeyboardType
import java.security.SecureRandom
import java.time.LocalDate
import java.util.Locale
import tools.tinybench.android.R
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.Numbers
import tools.tinybench.android.core.data.FakeData
import tools.tinybench.android.core.data.FakeData.Kind
import tools.tinybench.android.core.data.Json
import tools.tinybench.android.ui.Opener

/**
 * Fake Data Generator. What it asks for grows: a table has fields, and each field has its own questions. One table and one field are
 * open at a time. Tables and fields have a number that stays, so that a reference still fits after someone changes a name.
 */
object FakeMaker : Desk() {
    private const val MOST_TABLES = 12
    private const val MOST_FIELDS = 60
    private const val MOST_TO_COPY = 2_000_000

    /** Everything one field asks for. They are made when they are needed, and found by their ids. */
    private class Asked(table: Int, field: Int) {
        private val id = "t$table-f$field"
        val key = HiddenNumber("$id-key")
        val name = Line("$id-name", R.string.fake_field, isCode = true)
        val kind = Choice("$id-kind", R.string.fake_kind, Kind.entries, Kind.WORDS) { getString(title(it)) }
        val least = Line("$id-least", R.string.fake_from, "0", suggests = KeyboardType.Decimal)
        val most = Line("$id-most", R.string.fake_to, "1000", suggests = KeyboardType.Decimal)
        val start = Line("$id-start", R.string.fake_start, "1", suggests = KeyboardType.Number)
        val fewest = Amount("$id-fewest", R.string.fake_fewest, 1..50, 2)
        val longest = Amount("$id-longest", R.string.fake_most, 1..50, 5)
        val decimals = Amount("$id-decimals", R.string.fake_decimals, 0..6, 2)
        val from = Day("$id-from", R.string.fake_from) { LocalDate.of(2023, 1, 1) }
        val to = Day("$id-to", R.string.fake_to) { LocalDate.of(2025, 12, 31) }
        val values = Line("$id-values", R.string.fake_values, "")
        val value = Line("$id-value", R.string.fake_value)
        val chance = Amount("$id-chance", R.string.fake_true, 0..100, 50, 5) { "$it" }
        val nulls = Amount("$id-nulls", R.string.fake_nulls, 0..100, 0, 5) { "$it" }
        /** The key of the field it takes its values from. */
        val refers = HiddenNumber("$id-refers")
        val all = listOf(key, name, kind, least, most, start, fewest, longest, decimals, from, to, values, value, chance, nulls, refers)
    }
    private class AskedTable(val table: Int) {
        val name = Line("t$table-name", R.string.fake_table_name, isCode = true)
        val rows = Line("t$table-rows", R.string.fake_rows, "100", suggests = KeyboardType.Number)
        val count = HiddenNumber("t$table-count")
        val all = listOf(name, rows, count)
        fun field(index: Int) = Asked(table, index)
    }

    private val seed = Line("seed", R.string.fake_seed, FakeData.START.seed)
    private val place = Choice("place", R.string.fake_place, FakeData.Place.entries, FakeData.Place.EN_US) { place ->
        // "English (US)", and "Englisch (Vereinigte Staaten)" in German.
        val locale = configuration.locales[0]
        if (locale.language == "en") place.title else Locale.forLanguageTag(place.id).getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }
    private val form = Choice("form", R.string.fake_format, FakeData.Form.entries, FakeData.Form.JSON, isList = false) { it.name }
    private val hasTables = Switch("create", R.string.fake_create, true)
    private val tables = HiddenNumber("tables")
    private val nextKey = HiddenNumber("next-key", 1)
    /** Which one is open, from 0. */
    private val openTable = HiddenNumber("open-table", -1)
    private val openField = HiddenNumber("open-field", -1)
    private val isImporting = Switch("importing", R.string.fake_import)
    private val source = Line("import", R.string.fake_import_label, example = "interface User { id: number; email: string }", isLong = true, isCode = true)

    private fun title(kind: Kind) = when (kind) {
        Kind.ID -> R.string.kind_id; Kind.UUID -> R.string.kind_uuid; Kind.FIRST_NAME -> R.string.kind_first; Kind.LAST_NAME -> R.string.kind_last; Kind.FULL_NAME -> R.string.kind_full; Kind.EMAIL -> R.string.kind_email
        Kind.USERNAME -> R.string.kind_username; Kind.PHONE -> R.string.kind_phone; Kind.ADDRESS -> R.string.kind_address; Kind.CITY -> R.string.kind_city; Kind.POSTCODE -> R.string.kind_postcode; Kind.COUNTRY -> R.string.kind_country
        Kind.COMPANY -> R.string.kind_company; Kind.PRODUCT -> R.string.kind_product; Kind.URL -> R.string.kind_url; Kind.IPV4 -> R.string.kind_ip; Kind.COLOR -> R.string.kind_color; Kind.INTEGER -> R.string.kind_integer
        Kind.DECIMAL -> R.string.kind_decimal; Kind.BOOLEAN -> R.string.kind_boolean; Kind.DATE -> R.string.kind_date; Kind.DATETIME -> R.string.kind_datetime; Kind.ENUM -> R.string.kind_enum; Kind.WORDS -> R.string.kind_words
        Kind.SENTENCE -> R.string.kind_sentence; Kind.PARAGRAPH -> R.string.kind_paragraph; Kind.CONSTANT -> R.string.kind_constant; Kind.REF -> R.string.kind_ref
    }

    override fun begin(): Answers {
        val start = FakeData.START
        val made = start.tables.fold(Answers()) { all, table -> adding(all, table.name, table.rows, table.fields) }
        // customers.id and orders.customer_id
        return made.with(AskedTable(1).field(1).refers, made[AskedTable(0).field(0).key])
    }
    override fun afterStartingOver(answers: Answers) = begin()
    override fun canStartOver(answers: Answers) = !answers.isSame(begin(), null)

    private fun adding(to: Answers, name: String, rows: Int, fields: List<FakeData.Field>): Answers {
        val index = to[tables].toInt()
        val table = AskedTable(index)
        val made = to.with(tables, index + 1L).with(table.name, name).with(table.rows, "$rows")
        return fields.take(MOST_FIELDS).fold(made) { all, field -> adding(all, table, field) }
    }

    private fun adding(to: Answers, table: AskedTable, field: FakeData.Field): Answers {
        val at = to[table.count].toInt()
        val asked = table.field(at)
        fun words(value: Double) = java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
        fun day(text: String?) = try { text?.let(LocalDate::parse) } catch (_: java.time.DateTimeException) { null }
        var now = to.with(table.count, at + 1L).with(asked.key, to[nextKey]).with(nextKey, to[nextKey] + 1).with(asked.name, field.name).with(asked.kind, field.kind)
        field.min?.let { now = now.with(asked.least, words(it)).with(asked.start, words(it)).with(asked.fewest, it.toInt().coerceIn(1, 50)) }
        field.max?.let { now = now.with(asked.most, words(it)).with(asked.longest, it.toInt().coerceIn(1, 50)) }
        field.decimals?.let { now = now.with(asked.decimals, it.coerceIn(0, 6)) }
        day(field.from)?.let { now = now.with(asked.from, it) }
        day(field.to)?.let { now = now.with(asked.to, it) }
        if (field.values.isNotEmpty()) now = now.with(asked.values, field.values.joinToString(", "))
        return now.with(asked.value, field.value).with(asked.chance, (field.chance * 100).toInt()).with(asked.nulls, (field.nulls * 100).toInt())
    }

    /** One set of answers in place of another. */
    private fun moved(answers: Answers, from: List<Field<*>>, to: List<Field<*>>) = from.zip(to).fold(answers) { all, (one, other) -> @Suppress("UNCHECKED_CAST") all.with(other as Field<Any?>, answers[one as Field<Any?>]) }
    private fun emptied(answers: Answers, fields: List<Field<*>>) = fields.fold(answers) { all, field -> @Suppress("UNCHECKED_CAST") all.with(field as Field<Any?>, field.start) }

    private fun withoutField(answers: Answers, table: AskedTable, index: Int): Answers {
        val last = answers[table.count].toInt() - 1
        val moved = (index until last).fold(answers) { all, at -> moved(all, table.field(at + 1).all, table.field(at).all) }
        return emptied(moved, table.field(last).all).with(table.count, last.toLong()).with(openField, -1)
    }
    private fun withoutTable(answers: Answers, index: Int): Answers {
        val last = answers[tables].toInt() - 1
        fun all(of: Int, fields: Int) = AskedTable(of).let { table -> table.all + (0 until fields).flatMap { table.field(it).all } }
        val moved = (index until last).fold(answers) { now, at -> maxOf(now[AskedTable(at).count], now[AskedTable(at + 1).count]).toInt().let { moved(now, all(at + 1, it), all(at, it)) } }
        return emptied(moved, all(last, moved[AskedTable(last).count].toInt())).with(tables, last.toLong()).with(openTable, -1).with(openField, -1)
    }

    /** What every field is called, by its key. */
    private fun names(answers: Answers): Map<Long, String> = (0 until answers[tables].toInt()).map(::AskedTable).flatMap { table ->
        (0 until answers[table.count].toInt()).map { table.field(it).let { field -> answers[field.key] to "${answers[table.name].trim()}.${answers[field.name].trim()}" } }
    }.toMap()

    override fun parts(answers: Answers): List<Part> {
        val many = answers[tables].toInt()
        val now = answers[openTable].toInt()
        val shown = (0 until many).flatMap { index ->
            val table = AskedTable(index)
            if (index == now) opened(answers, table, many) else listOf(Drawn { job ->
                val say = androidx.compose.ui.platform.LocalResources.current
                val rows = answers[table.rows].trim()
                Opener(answers[table.name].ifBlank { say.getString(R.string.fake_table) }, say.getQuantityString(R.plurals.fake_rows_count, rows.toIntOrNull() ?: 0, rows.ifEmpty { "0" }) + " · " + say.count(R.plurals.fake_fields_count, answers[table.count].toInt()), "table-$index") {
                    job.change { it.with(openTable, index.toLong()).with(openField, -1) }
                }
            })
        }
        return listOf(form) + listOfNotNull(hasTables.takeIf { answers[form] == FakeData.Form.SQL }) + Section(R.string.fake_tables) + shown +
            listOfNotNull(Act("add-table", R.string.fake_add_table, R.drawable.ic_add, isReady = many < MOST_TABLES) { all ->
                adding(all, free(all), 100, listOf(FakeData.Field("id", Kind.ID), FakeData.Field("name", Kind.FULL_NAME))).with(openTable, all[tables]).with(openField, -1)
            }, isImporting) + (if (answers[isImporting]) importing(answers, many) else emptyList()) +
            listOf(seed, Act("new-seed", R.string.fake_new_seed, R.drawable.ic_again) { it.with(seed, "%08x".format(Locale.ROOT, SecureRandom().nextInt())) }, Hint(R.string.fake_seed_note), place)
    }

    /** "table_3", unless there is one. */
    private fun free(answers: Answers): String {
        val known = (0 until answers[tables].toInt()).map { answers[AskedTable(it).name].trim() }
        return generateSequence(known.size + 1) { it + 1 }.map { "table_$it" }.first { it !in known }
    }

    private fun imported(answers: Answers): Pair<String, List<FakeData.Field>> {
        val text = answers[source].trim()
        return if (text.startsWith("{") || text.startsWith("[")) FakeData.ofSchema(Json.read(text)) else FakeData.ofTypeScript(text)
    }
    private fun importing(answers: Answers, many: Int): List<Part> {
        val problem: (Resources.() -> String)? = if (answers[source].isBlank()) null else try { imported(answers); null } catch (e: Json.Problem) { { e.words(this) } } catch (e: FakeData.Unreadable) {
            { getString(when (e.kind) { FakeData.NoTable.NO_PROPERTIES -> R.string.fake_no_properties; FakeData.NoTable.NO_TYPE -> R.string.fake_no_type; FakeData.NoTable.NO_FIELDS -> R.string.fake_no_fields }) }
        }
        return listOfNotNull(source, problem?.let(::Hint), Act("import-table", R.string.fake_import_add, R.drawable.ic_add, isReady = problem == null && answers[source].isNotBlank() && many < MOST_TABLES) { all ->
            val (name, fields) = imported(all)
            val known = (0 until all[tables].toInt()).map { all[AskedTable(it).name].trim() }
            adding(all, if (name in known) free(all) else name, 100, fields).with(source, "").with(isImporting, false).with(openTable, all[tables]).with(openField, -1)
        })
    }

    private fun opened(answers: Answers, table: AskedTable, many: Int): List<Part> {
        val index = table.table
        val fields = answers[table.count].toInt()
        val now = answers[openField].toInt()
        return listOf(Heading { answers[table.name].ifBlank { getString(R.string.fake_table) } }, table.name, table.rows) + (0 until fields).flatMap { at ->
            val field = table.field(at)
            if (at == now) asked(answers, field) + Act("remove-field", R.string.fake_remove_field, R.drawable.ic_close) { withoutField(it, table, at) } + Act("close-field", R.string.done, R.drawable.ic_check) { it.with(openField, -1) }
            else listOf(Drawn { job -> Opener(answers[field.name].ifBlank { "–" }, androidx.compose.ui.res.stringResource(title(answers[field.kind])), "field-$at") { job.set(openField, at.toLong()) } })
        } + listOfNotNull(
            Act("add-field", R.string.fake_add_field, R.drawable.ic_add, isReady = fields < MOST_FIELDS) { all -> adding(all, table, FakeData.Field("field_${fields + 1}", Kind.WORDS)).with(openField, fields.toLong()) },
            Act("remove-table", R.string.fake_remove_table, R.drawable.ic_delete) { withoutTable(it, index) }.takeIf { many > 1 },
            Act("close-table", R.string.done, R.drawable.ic_check, isMain = true) { it.with(openTable, -1).with(openField, -1) },
        )
    }

    private fun asked(answers: Answers, field: Asked): List<Part> = listOf(Heading { answers[field.name].ifBlank { getString(R.string.fake_field) } }, field.name, field.kind) + when (answers[field.kind]) {
        Kind.ID -> listOf(field.start)
        Kind.INTEGER -> listOf(field.least, field.most)
        Kind.DECIMAL -> listOf(field.least, field.most, field.decimals)
        Kind.DATE, Kind.DATETIME -> listOf(field.from, field.to)
        Kind.ENUM -> listOf(field.values)
        Kind.WORDS -> listOf(field.fewest, field.longest)
        Kind.CONSTANT -> listOf(field.value)
        Kind.BOOLEAN -> listOf(field.chance)
        Kind.REF -> {
            val names = names(answers) - answers[field.key]
            listOf(Choice(field.refers.id, R.string.fake_refers, listOf(0L) + names.keys, 0L, isList = true) { key -> names[key] ?: getString(R.string.fake_choose) })
        }
        else -> emptyList()
    } + if (answers[field.kind] == Kind.ID) emptyList() else listOf(field.nulls)

    private class Wrong(val words: String) : Exception()

    private fun shape(answers: Answers, work: Work): FakeData.Shape {
        val say = work.say
        val names = names(answers)
        val made = (0 until answers[tables].toInt()).map { index ->
            val table = AskedTable(index)
            val name = answers[table.name].trim()
            fun number(line: Line, of: String): Double = Numbers.read(answers[line], work.locale)?.takeIf { it in -1e15..1e15 } ?: throw Wrong("$of: " + say.getString(R.string.check_number, say.getString(line.label)))
            val fields = (0 until answers[table.count].toInt()).map { at ->
                val asked = table.field(at)
                val title = answers[asked.name].trim()
                val kind = answers[asked.kind]
                val of = "$name.$title"
                val (min, max) = when (kind) {
                    Kind.ID -> number(asked.start, of) to null
                    Kind.INTEGER, Kind.DECIMAL -> number(asked.least, of) to number(asked.most, of)
                    Kind.WORDS -> minOf(answers[asked.fewest], answers[asked.longest]).toDouble() to maxOf(answers[asked.fewest], answers[asked.longest]).toDouble()
                    else -> null to null
                }
                val isDay = kind == Kind.DATE || kind == Kind.DATETIME
                FakeData.Field(
                    title, kind, min, max, answers[asked.decimals], if (isDay) "${answers[asked.from]}" else null, if (isDay) "${answers[asked.to]}" else null, answers[asked.values].split(',').map { it.trim() }.filter { it.isNotEmpty() },
                    answers[asked.value], answers[asked.chance] / 100.0, answers[asked.nulls] / 100.0, names[answers[asked.refers]].orEmpty(),
                )
            }
            FakeData.Table(name, number(table.rows, name).toInt().coerceIn(0, FakeData.MOST_ROWS), fields)
        }
        if (made.any { it.name.isEmpty() } || made.distinctBy { it.name }.size < made.size) throw Wrong(say.getString(R.string.fake_names))
        return FakeData.Shape(made, answers[seed], answers[place])
    }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val form = answers[form]
        val made = try { FakeData.make(shape(answers, work), form, answers[hasTables], work.goOn) } catch (e: Wrong) { return trouble(e.words) } catch (e: FakeData.Loop) { return trouble(say.getString(R.string.fake_loop, e.name)) }
            catch (_: OutOfMemoryError) { return trouble(say.getString(R.string.fake_large)) }
        val number = java.text.NumberFormat.getIntegerInstance(work.locale)
        val mime = when (form) { FakeData.Form.JSON -> "application/json"; FakeData.Form.CSV -> "text/csv"; FakeData.Form.NDJSON -> "application/x-ndjson"; FakeData.Form.SQL -> "application/sql" }
        val single = made.singleOrNull()?.text?.takeIf { it.length <= MOST_TO_COPY }
        return Made(
            made.map { table ->
                Block.Table("${table.name} · ${say.getQuantityString(R.plurals.fake_rows_count, table.count, number.format(table.count))}", table.names, table.first.map { row -> row.map { value -> FakeData.words(value).let { if (it.length > 60) it.take(60) + "…" else it } } })
            } + listOfNotNull(Block.Note(say.getString(R.string.fake_first, 20)).takeIf { made.any { it.count > 20 } }),
            words = single, files = made.map { table -> MadeFile("${FileName.clean(table.name, form.ending)}.${form.ending}", mime) { it.write(table.text.toByteArray()) } }, copyWords = R.string.csv_copy, extra = made,
        )
    }
}
