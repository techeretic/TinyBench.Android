package tools.tinybench.android.desk

import android.content.res.Resources
import androidx.compose.ui.res.stringResource
import java.io.File
import java.util.IdentityHashMap
import tools.tinybench.android.R
import tools.tinybench.android.core.data.Curl
import tools.tinybench.android.core.data.Json
import tools.tinybench.android.core.data.JsonPath
import tools.tinybench.android.core.data.JsonPlaces
import tools.tinybench.android.core.data.JsonSchema
import tools.tinybench.android.core.data.SchemaMaker
import tools.tinybench.android.core.data.SqlText
import tools.tinybench.android.core.data.TypeScript
import tools.tinybench.android.core.data.XPath
import tools.tinybench.android.core.data.Xml
import tools.tinybench.android.core.data.XmlAttribute
import tools.tinybench.android.core.data.XmlComment
import tools.tinybench.android.core.data.XmlDocument
import tools.tinybench.android.core.data.XmlInstruction
import tools.tinybench.android.core.data.XmlJson
import tools.tinybench.android.core.data.XmlNode
import tools.tinybench.android.core.data.XmlProblem
import tools.tinybench.android.core.data.XmlText
import tools.tinybench.android.core.data.Yaml
import tools.tinybench.android.core.text.FindReplace
import tools.tinybench.android.core.text.TextFile
import tools.tinybench.android.ui.DrawnButton
import tools.tinybench.android.ui.MarkedText
import tools.tinybench.android.ui.MatchesView
import tools.tinybench.android.ui.Presets

// JSON, YAML, XML, SQL and cURL. The table and the made-up data have files of their own.

private fun nothingYet(work: Work) = Made(listOf(Block.Long(work.say.getString(R.string.result), "", work.say.getString(R.string.result_appears))))

/** A result that is code. With [canReplace] it can take the place of the text. */
private fun code(work: Work, text: String, ending: String, fact: String = "", canReplace: Boolean = true, before: List<Block> = emptyList(), after: List<Block> = emptyList()) = Made(
    before + Block.Long(work.say.getString(R.string.result), text, work.say.getString(R.string.result_appears), isCode = true) + after,
    text, text = text.takeIf { canReplace }, fact = fact, ending = ending,
)

private enum class Indent(val signs: String?) { TWO("  "), FOUR("    "), TAB("\t"), NONE(null) }

private fun indent(canMinify: Boolean = true) = Choice("indent", R.string.indent, Indent.entries.filter { canMinify || it != Indent.NONE }, Indent.TWO, isList = false) {
    getString(when (it) { Indent.TWO -> R.string.indent_2; Indent.FOUR -> R.string.indent_4; Indent.TAB -> R.string.indent_tab; Indent.NONE -> R.string.minify })
}

private const val SHOWN = 100
private fun short(text: String) = if (text.length > 160) text.take(if (text[159].isHighSurrogate()) 159 else 160) + "…" else text

/** What was typed, with the place that is wrong. */
private fun marked(typed: String, at: Int, words: String): Made {
    val place = at.coerceIn(0, typed.length)
    return Made(listOf(
        Block.Drawn { MarkedText(listOf(typed.take(place) to false, (typed.drop(place).take(1).ifBlank { "␣" }) to true, typed.drop(place + 1) to false), "marked-query") }, Block.Trouble(words),
    ))
}

object JsonFormatter : Desk() {
    override val words = Words(label = R.string.json_text, hint = R.string.json_hint, isCode = true)
    private val indent = indent()
    private val isSorted = Switch("sorted", R.string.json_sorted)

    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, """{"hello":"world","items":[1,2,3],"nested":{"ok":true}}"""), indent, isSorted)
    override fun make(answers: Answers, work: Work): Made {
        if (answers[words].isBlank()) return nothingYet(work)
        val json = try { Json.read(answers[words]) } catch (e: Json.Problem) { return trouble(e.words(work.say)) }
        val valid = work.say.getString(R.string.json_valid)
        return code(work, json.write(answers[indent].signs, answers[isSorted]), "json", valid, before = listOf(Block.Good(valid)))
    }
}

object JsonQuery : Desk() {
    override val words = Words(label = R.string.json_text, hint = R.string.json_hint, isCode = true)
    private val query = Line("query", R.string.query_label, "$", isCode = true)
    private val showsPaths = Choice("view", R.string.query_view, listOf(false, true), false) { getString(if (it) R.string.query_paths else R.string.query_values) }
    private val examples = listOf(
        R.string.query_authors to "$.store.book[*].author", R.string.query_prices to "$..price", R.string.query_cheap to "$.store.book[?@.price < 10].title", R.string.query_isbn to "$..book[?@.isbn]",
        R.string.query_last to "$..book[-1]", R.string.query_two to "$..book[:2]", R.string.query_filter to "$..book[?match(@.author, \".*R.*\")].author", R.string.query_store to "$.store.*",
    )
    private val SAMPLE = """
        {
          "store": {
            "book": [
              { "category": "reference", "author": "Nigel Rees", "title": "Sayings of the Century", "price": 8.95 },
              { "category": "fiction", "author": "Evelyn Waugh", "title": "Sword of Honour", "price": 12.99 },
              { "category": "fiction", "author": "Herman Melville", "title": "Moby Dick", "isbn": "0-553-21311-3", "price": 8.99 },
              { "category": "fiction", "author": "J. R. R. Tolkien", "title": "The Lord of the Rings", "isbn": "0-395-19395-8", "price": 22.99 }
            ],
            "bicycle": { "color": "red", "price": 399 }
          }
        }
    """.trimIndent()

    override fun parts(answers: Answers) = listOfNotNull(
        sample(answers, words, SAMPLE) { it.with(query, examples[0].second) }, query,
        // They only find something in the sample.
        Drawn { job -> Presets(job, query, examples.map { (name, value) -> stringResource(name) to value }) }.takeIf { answers[words] == SAMPLE }, showsPaths,
    )

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        if (answers[words].isBlank()) return nothingYet(work)
        val json = try { Json.read(answers[words]) } catch (e: Json.Problem) { return trouble(e.words(say)) }
        val typed = answers[query].trim()
        if (typed.isEmpty()) return trouble(say.getString(R.string.path_no_start))
        val matches = try { JsonPath(typed).find(json, work.goOn) } catch (e: JsonPath.Problem) { return marked(typed, e.at, e.words(say)) }
        val fact = if (matches.isEmpty()) say.getString(R.string.no_matches) else say.count(R.plurals.matches, matches.size)
        val list = matches.take(SHOWN).mapIndexed { index, match -> Block.Row(match.written, short(match.value.write()), "match-$index") }
        val all = Json.Array(matches.map { if (answers[showsPaths]) Json.Text(it.written) else it.value }).write("  ")
        if (matches.isEmpty()) return Made(listOf(Block.Note(fact)), fact = fact)
        return code(work, all, "json", fact, canReplace = false, before = listOf(Block.Rows(fact, list, say.getString(R.string.first_shown, SHOWN).takeIf { matches.size > SHOWN }, canCopy = true)))
            .copy(fileWord = if (answers[showsPaths]) "paths" else "matches")
    }
}

object SchemaChecker : Desk() {
    private enum class Asked(val draft: JsonSchema.Draft?) { AUTO(null), NEW(JsonSchema.Draft.D2020), OLDER(JsonSchema.Draft.D2019), OLDEST(JsonSchema.Draft.D7) }

    override val words = Words(label = R.string.json_text, hint = R.string.json_hint, isCode = true)
    private val makes = Choice("mode", R.string.schema_mode, listOf(false, true), false) { getString(if (it) R.string.schema_generate else R.string.schema_validate) }
    val schema = Line("schema", R.string.schema_text, isLong = true, isCode = true)
    override val document = Document("schema-file", R.string.schema_open, listOf("text/*", "application/*"))
    override val opensDocument get() = false
    private val draft = Choice("draft", R.string.schema_draft, Asked.entries, Asked.AUTO, isList = false) { it.draft?.title ?: getString(R.string.schema_auto) }
    private val checksFormats = Switch("formats", R.string.schema_formats, true)
    private val isList = Switch("each", R.string.schema_each, true)
    private val title = Line("title", R.string.schema_title)
    private val hasRequired = Switch("required", R.string.schema_required, true)
    private val findsFormats = Switch("find-formats", R.string.schema_find_formats, true)
    private val hasEnums = Switch("enums", R.string.schema_enums)
    private val isClosed = Switch("closed", R.string.schema_closed)

    private val SAMPLE_SCHEMA = """
        {
          "${'$'}schema": "https://json-schema.org/draft/2020-12/schema",
          "type": "object",
          "properties": {
            "name": { "type": "string", "minLength": 1 },
            "email": { "type": "string", "format": "email" },
            "age": { "type": "integer", "minimum": 0 },
            "tags": { "type": "array", "items": { "type": "string" } }
          },
          "required": ["name", "email"],
          "additionalProperties": false
        }
    """.trimIndent()
    private val SAMPLE = """
        {
          "name": "Ada",
          "email": "ada at example.com",
          "age": -1,
          "tags": ["math", 42]
        }
    """.trimIndent()
    private val SAMPLES = """
        [
          { "id": 1, "name": "Ada", "email": "ada@example.com", "role": "admin", "joined": "2024-05-01T09:30:00Z" },
          { "id": 2, "name": "Grace", "email": "grace@example.com", "role": "user", "joined": "2024-06-12T14:00:00Z", "team": null },
          { "id": 3, "name": "Linus", "email": "linus@example.com", "role": "user", "joined": "2025-01-20T08:15:00Z" }
        ]
    """.trimIndent()

    override fun taken(document: Document, file: File): (Answers) -> Answers {
        val text = TextFile.read(file)
        return { it.with(schema, text) }
    }
    override fun parts(answers: Answers) = if (answers[makes]) listOfNotNull(makes, sample(answers, words, SAMPLES), isList, title, hasRequired, findsFormats, hasEnums, isClosed)
        else listOfNotNull(makes, sample(answers, words, SAMPLE) { it.with(schema, SAMPLE_SCHEMA) }, schema, document, draft, checksFormats)

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        if (answers[makes]) return generated(answers, work)
        if (answers[words].isBlank() && answers[schema].isBlank()) return Made()
        if (answers[schema].isBlank()) return Made(listOf(Block.Note(say.getString(R.string.schema_need))))
        val rules = try { Json.read(answers[schema]) } catch (e: Json.Problem) { return trouble(say.getString(R.string.schema_not_json, e.words(say))) }
        if (answers[words].isBlank()) return Made(listOf(Block.Note(say.getString(R.string.schema_need_json))))
        val given = answers[words]
        val json = try { Json.read(given) } catch (e: Json.Problem) { return trouble(say.getString(R.string.data_not_json, e.words(say))) }
        val used = answers[draft].draft ?: JsonSchema.Draft.of(rules) ?: JsonSchema.Draft.D2020
        val problems = try { JsonSchema(rules, used, answers[checksFormats], goOn = work.goOn).problems(json) } catch (e: JsonSchema.Unusable) { return trouble(e.words(say)) }
        if (problems.isEmpty()) return say.getString(R.string.schema_is_valid, used.title).let { Made(listOf(Block.Good(it)), it, fact = it) }
        val fact = say.getQuantityString(R.plurals.schema_problems, problems.size, problems.size, used.title)
        val rows = problems.take(SHOWN).mapIndexed { index, problem ->
            work.goOn()
            val place = JsonPlaces.find(given, problem.path)
            val where = JsonSchema.pointer(problem.path).ifEmpty { say.getString(R.string.schema_whole) }
            Block.Row("${say.getString(R.string.schema_place, place.line, place.column)} · $where", "${problem.words(say)}\n#${JsonSchema.pointer(problem.rulePath)}", "problem-$index")
        }
        val list = (listOf(fact) + rows.map { "${it.name}: ${it.value.replace("\n", " (")})" }).joinToString("\n")
        return Made(
            listOfNotNull(Block.Trouble(fact), Block.Rows(null, rows), Block.Note(say.getString(R.string.schema_most, SHOWN)).takeIf { problems.size > SHOWN }),
            list, fact = fact, fileWord = "problems",
        )
    }

    private fun generated(answers: Answers, work: Work): Made {
        val say = work.say
        if (answers[words].isBlank()) return nothingYet(work)
        val json = try { Json.read(answers[words]) } catch (e: Json.Problem) { return trouble(e.words(say)) }
        val samples = if (json is Json.Array && answers[isList]) json.items else listOf(json)
        if (samples.isEmpty()) return trouble(say.getString(R.string.schema_no_samples))
        val made = SchemaMaker(answers[hasRequired], answers[findsFormats], answers[hasEnums], answers[isClosed]).make(samples, answers[title].trim()).write("  ")
        // To try it at once, the schema goes in its own box, and the samples stay.
        val check = Block.Drawn { job -> DrawnButton(R.string.schema_try, "use-schema", R.drawable.ic_check) { job.change { it.with(schema, made).with(makes, false) } } }
        return code(work, made, "json", canReplace = false, after = listOf(check)).copy(fileWord = "schema")
    }
}

object TypeMaker : Desk() {
    override val words = Words(label = R.string.json_text, hint = R.string.json_hint, isCode = true)
    private val name = Line("name", R.string.types_name, "User", isCode = true)
    private val isInterface = Choice("style", R.string.types_style, listOf(true, false), true) { getString(if (it) R.string.types_interface else R.string.types_type) }
    private val isReadOnly = Switch("readonly", R.string.types_readonly)
    private val nullIsOptional = Switch("optional", R.string.types_optional)
    private val SAMPLE = """
        {
          "id": 42,
          "name": "Ada Lovelace",
          "email": "ada@example.com",
          "active": true,
          "tags": ["admin", "beta"],
          "address": { "city": "London", "postcode": "W1" },
          "orders": [
            { "id": "A1", "total": 19.5, "items": [{ "sku": "X", "qty": 1 }] },
            { "id": "A2", "total": 7, "coupon": "SPRING", "items": [] }
          ],
          "manager": null
        }
    """.trimIndent()

    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, SAMPLE), name, isInterface, isReadOnly, nullIsOptional, Hint(R.string.types_note))
    override fun make(answers: Answers, work: Work): Made {
        if (answers[words].isBlank()) return nothingYet(work)
        val json = try { Json.read(answers[words]) } catch (e: Json.Problem) { return trouble(e.words(work.say)) }
        return code(work, TypeScript(answers[isInterface], answers[isReadOnly], answers[nullIsOptional]).write(json, answers[name].trim().ifEmpty { "Root" }), "ts", canReplace = false).copy(fileWord = "types")
    }
}

object YamlConverter : Desk() {
    override val words = Words(label = R.string.yaml_text, hint = R.string.yaml_hint, isCode = true)
    private val isBack = Choice("direction", R.string.direction, listOf(false, true), false) { getString(if (it) R.string.json_to_yaml else R.string.yaml_to_json) }
    private val isWide = Choice("indent", R.string.indent, listOf(false, true), false) { getString(if (it) R.string.indent_4 else R.string.indent_2) }
    private val SAMPLE = """
        # A sample config
        name: my-app
        version: 1.4.2
        replicas: 3
        env:
          - name: NODE_ENV
            value: production
          - name: PORT
            value: "8080"
        features:
          search: true
          beta: false

    """.trimIndent()

    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, SAMPLE) { it.with(isBack, false) }, isBack, isWide, Hint(R.string.yaml_note).takeIf { !answers[isBack] })
    override fun afterReplacing(answers: Answers) = answers.with(isBack, !answers[isBack])
    override fun make(answers: Answers, work: Work): Made {
        val given = answers[words]
        if (given.isBlank()) return nothingYet(work)
        val size = if (answers[isWide]) 4 else 2
        return try {
            if (answers[isBack]) code(work, Yaml.write(Json.read(given), size), "yaml")
            else code(work, Yaml.read(given, work.goOn).let { if (it.size == 1) it[0] else Json.Array(it) }.write(" ".repeat(size)), "json")
        } catch (e: Json.Problem) { trouble(e.words(work.say)) } catch (e: Yaml.Problem) { trouble(e.words(work.say)) }
    }
}

object SqlFormatter : Desk() {
    override val words = Words(label = R.string.sql_text, hint = R.string.sql_hint, isCode = true)
    private val isShort = Choice("mode", R.string.schema_mode, listOf(false, true), false) { getString(if (it) R.string.minify else R.string.sql_pretty) }
    private val dialect = Choice("dialect", R.string.sql_dialect, SqlText.Dialect.entries, SqlText.Dialect.entries[0]) { it.title }
    private val case = Choice("case", R.string.sql_case, SqlText.Case.entries, SqlText.Case.UPPER) { getString(when (it) { SqlText.Case.UPPER -> R.string.sql_upper; SqlText.Case.LOWER -> R.string.sql_lower; SqlText.Case.KEEP -> R.string.sql_keep }) }
    private val indent = indent(canMinify = false)
    private const val SAMPLE = "select u.id, u.name, count(o.id) as orders, sum(o.total) as revenue from users u left join orders o on o.user_id = u.id and o.status = 'paid' " +
        "where u.created_at >= '2026-01-01' group by u.id, u.name having count(o.id) > 2 order by revenue desc limit 20;"

    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, SAMPLE), isShort, dialect) + if (answers[isShort]) emptyList() else listOf(case, indent)
    override fun make(answers: Answers, work: Work): Made {
        if (answers[words].isBlank()) return nothingYet(work)
        val sql = SqlText(answers[dialect], answers[case], answers[indent].signs!!)
        return try { code(work, if (answers[isShort]) sql.short(answers[words]) else sql.long(answers[words], work.goOn), "sql") } catch (e: SqlText.Problem) { trouble(e.words(work.say)) }
    }
}

object CurlConverter : Desk() {
    override val words = Words(label = R.string.curl_text, hint = R.string.curl_hint, isCode = true)
    private val language = Choice("language", R.string.curl_language, Curl.Language.entries, Curl.Language.FETCH) { when (it) { Curl.Language.FETCH -> getString(R.string.curl_fetch); Curl.Language.AXIOS -> "axios"; Curl.Language.PYTHON -> getString(R.string.curl_python) } }
    private val SAMPLE = """
        curl 'https://api.example.com/v1/orders?limit=10' \
          -X POST \
          -H 'Authorization: Bearer sk_test_123' \
          -H 'Content-Type: application/json' \
          --data-raw '{"item":"coffee","qty":2,"rush":true}'
    """.trimIndent()

    override val suitsAnyText get() = false
    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, SAMPLE), language, Hint(R.string.curl_tip).takeIf { answers[words].isEmpty() })
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        if (answers[words].isBlank()) return nothingYet(work)
        val curl = try { Curl.read(answers[words]) } catch (e: Curl.Unreadable) { return trouble(say.getString(when (e.problem) { Curl.Problem.NOT_CURL -> R.string.curl_not; Curl.Problem.NO_ADDRESS -> R.string.curl_no_url })) }
        val isSecret = curl.user != null || curl.headers.any { it.first.lowercase() in listOf("authorization", "cookie", "x-api-key") }
        return code(work, curl.write(answers[language]), answers[language].ending, canReplace = false, after = listOfNotNull(
            Block.Note(say.getString(R.string.curl_ignored, curl.ignored.joinToString())).takeIf { curl.ignored.isNotEmpty() },
            Block.Note(say.getString(R.string.curl_files)).takeIf { curl.sendsFiles }, Block.Note(say.getString(R.string.curl_secret)).takeIf { isSecret },
        )).copy(copyWords = R.string.copy_code, fileWord = "request")
    }
}

object XmlFormatter : Desk() {
    private enum class Mode(val title: Int) { FORMAT(R.string.sql_pretty), XPATH(R.string.xml_xpath), TO_JSON(R.string.xml_to_json), OF_JSON(R.string.json_to_xml) }

    override val words = Words(label = R.string.xml_json_text, hint = R.string.xml_hint, isCode = true)
    private val mode = Choice("mode", R.string.schema_mode, Mode.entries, Mode.FORMAT, isList = false) { getString(it.title) }
    private val indent = indent()
    private val keepsComments = Switch("comments", R.string.xml_keep_comments, true)
    private val wraps = Switch("wraps", R.string.xml_attribute_lines)
    private val path = Line("xpath", R.string.xpath_label, "//book[price > 10]/dc:title", isCode = true)
    private val attribute = Line("attribute", R.string.xml_attribute_sign, "@", isCode = true)
    private val textName = Line("text-name", R.string.xml_text_name, "#text", isCode = true)
    private val keepsPrefixes = Switch("prefixes", R.string.xml_prefixes, true)
    private val findsNumbers = Switch("typed", R.string.xml_typed)
    private val root = Line("root", R.string.xml_root, "root", isCode = true)
    private const val SAMPLE = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<catalog xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><book id=\"bk101\" lang=\"en\"><dc:title>XML Developer's Guide</dc:title><author>Gambardella, Matthew</author>" +
        "<price currency=\"USD\">44.95</price><tags><tag>xml</tag><tag>reference</tag></tags></book>\n<!-- a second book -->\n<book id=\"bk102\" lang=\"fr\"><dc:title>Midnight Rain</dc:title><author>Ralls, Kim</author>" +
        "<price currency=\"EUR\">5.95</price><note>A <em>dark</em> fantasy.</note></book></catalog>"
    private val SAMPLE_JSON = """
        {
          "order": {
            "@id": "A-17",
            "customer": "Ada",
            "item": [
              { "@sku": "X1", "#text": "Pencil" },
              { "@sku": "X2", "#text": "Notebook" }
            ],
            "paid": true
          }
        }
    """.trimIndent()

    override fun parts(answers: Answers) = listOfNotNull(mode, sample(answers, words, if (answers[mode] == Mode.OF_JSON) SAMPLE_JSON else SAMPLE)) + when (answers[mode]) {
        Mode.FORMAT -> listOf(indent, keepsComments) + listOfNotNull(wraps.takeIf { answers[indent] != Indent.NONE })
        Mode.XPATH -> listOf(path, Hint(R.string.xpath_note))
        Mode.TO_JSON -> listOf(attribute, textName, keepsPrefixes, findsNumbers)
        Mode.OF_JSON -> listOf(attribute, textName, root, indent)
    }
    override fun afterReplacing(answers: Answers) = when (answers[mode]) { Mode.TO_JSON -> answers.with(mode, Mode.OF_JSON); Mode.OF_JSON -> answers.with(mode, Mode.TO_JSON); else -> answers }

    override fun make(answers: Answers, work: Work): Made {
        val given = answers[words]
        if (given.isBlank()) return nothingYet(work)
        val converter = XmlJson(answers[attribute], answers[textName].ifEmpty { "#text" }, answers[keepsPrefixes], answers[findsNumbers])
        if (answers[mode] == Mode.OF_JSON) {
            return try { code(work, converter.toXml(Json.read(given), answers[root].trim().ifEmpty { "root" }, answers[indent].signs.orEmpty()), "xml") } catch (e: Json.Problem) { trouble(e.words(work.say)) }
        }
        val document = try { Xml.read(given, goOn = work.goOn) } catch (e: XmlProblem) { return trouble(e.words(work.say)) }
        val good = work.say.getString(R.string.xml_good)
        return when (answers[mode]) {
            Mode.TO_JSON -> code(work, converter.toJson(document).write("  "), "json", good)
            Mode.XPATH -> found(answers[path].trim(), document, work)
            else -> code(work, written(document, answers[indent].signs, answers[keepsComments], if (answers[wraps]) 2 else 0, null, work), "xml", good, before = listOf(Block.Good(good)))
        }
    }

    private fun written(document: XmlDocument, indent: String?, comments: Boolean, wraps: Int, places: MutableMap<XmlNode, IntRange>?, work: Work): String {
        val body = Xml.write(document.children, indent, comments, wraps, places, work.goOn)
        val start = if (document.declaration.isEmpty()) "" else document.declaration + if (indent == null) "" else "\n"
        places?.entries?.forEach { it.setValue(it.value.first + start.length..it.value.last + start.length) }
        return start + body
    }

    private fun found(typed: String, document: XmlDocument, work: Work): Made {
        val say = work.say
        if (typed.isEmpty()) return Made(listOf(Block.Note(say.getString(R.string.xpath_type))))
        var prefixes: Collection<String> = emptyList()
        val path: XPath
        val value = try {
            prefixes = XPath("/", document, work.goOn).spaces.keys
            path = XPath(typed, document, work.goOn)
            path.find()
        } catch (e: XPath.Problem) { return marked(typed, e.at, e.words(say, prefixes)) }
        val single = when (value) { is XPath.Value.Nodes -> null; is XPath.Value.Number -> XPath.written(value.value); is XPath.Value.Text -> value.value; is XPath.Value.Bool -> "${value.value}" }
        if (single != null) return Made(listOf(Block.Good(say.getString(R.string.xpath_result, single))), single, fact = single)
        val nodes = (value as XPath.Value.Nodes).nodes
        if (nodes.isEmpty()) return say.getString(R.string.no_matches).let { Made(listOf(Block.Note(it)), fact = it) }
        fun text(node: XmlNode) = when {
            path.isWhole(node) -> Xml.write(document.children, null, goOn = work.goOn)
            node is XmlAttribute -> node.value; node is XmlText -> node.text; node is XmlComment -> node.text; node is XmlInstruction -> node.text
            else -> Xml.write(listOf(node), null, goOn = work.goOn)
        }
        val fact = say.count(R.plurals.matches, nodes.size)
        val places = IdentityHashMap<XmlNode, IntRange>()
        val whole = written(document, "  ", true, 0, places, work)
        // Of matches inside each other, the outer one is marked.
        val ranges = nodes.mapNotNull { if (path.isWhole(it)) whole.indices else places[it] }.sortedWith(compareBy({ it.first }, { -it.last })).fold(mutableListOf<IntRange>()) { all, next -> if (all.isEmpty() || next.first > all.last().last) all += next; all }
        val rows = nodes.take(SHOWN).mapIndexed { index, node -> Block.Row(path.path(node), short(text(node)), "match-$index") }
        return Made(
            listOfNotNull(
                Block.Rows(fact, rows, say.getString(R.string.first_shown, SHOWN).takeIf { nodes.size > SHOWN }, canCopy = true),
                Block.Drawn { MatchesView(FindReplace.Matches(whole, ranges)) }.takeIf { ranges.isNotEmpty() },
            ),
            nodes.joinToString("\n", transform = ::text), fact = fact, fileWord = "matches", copyWords = R.string.copy_matches,
        )
    }
}
