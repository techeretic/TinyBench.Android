package tools.tinybench.android.core.data

/** Makes a JSON Schema from examples, as the website does. */
class SchemaMaker(private val hasRequired: Boolean = true, private val hasFormats: Boolean = true, private val hasEnums: Boolean = false, private val isClosed: Boolean = false) {
    fun make(samples: List<Json>, title: String = ""): Json =
        obj(listOfNotNull("\$schema" to Json.Text(JsonSchema.Draft.D2020.uri), if (title.isEmpty()) null else "title" to Json.Text(title)) + (infer(samples) as Json.Object).members.toList())

    private fun obj(members: List<Pair<String, Json>>) = Json.Object(members.toMap(LinkedHashMap()))
    private fun kind(value: Json) = when (value) { is Json.Null -> "null"; is Json.Array -> "array"; is Json.Object -> "object"; is Json.Text -> "string"; is Json.Bool -> "boolean"; is Json.Number -> if (value.isWhole) "integer" else "number" }

    /** Of every value that was seen at one place. */
    private fun infer(values: List<Json>): Json {
        if (values.isEmpty()) return obj(emptyList())
        val kinds = values.groupByTo(LinkedHashMap(), ::kind)
        // A whole number that sometimes isn't one is a number.
        if ("integer" in kinds && "number" in kinds) kinds.getValue("number") += kinds.remove("integer")!!
        val parts = kinds.map { (kind, all) ->
            val made = mutableListOf<Pair<String, Json>>("type" to Json.Text(kind))
            when (kind) {
                "object" -> {
                    val objects = all.map { (it as Json.Object).members }
                    val names = objects.flatMapTo(LinkedHashSet()) { it.keys }
                    made += "properties" to obj(names.map { name -> name to infer(objects.mapNotNull { it[name] }) })
                    val required = names.filter { name -> hasRequired && objects.all { name in it } }
                    if (required.isNotEmpty()) made += "required" to Json.Array(required.map(Json::Text))
                    if (isClosed) made += "additionalProperties" to Json.Bool(false)
                }
                "array" -> all.flatMap { (it as Json.Array).items }.let { if (it.isNotEmpty()) made += "items" to infer(it) }
                "string" -> {
                    val texts = all.map { it.text!! }
                    val format = if (hasFormats) FORMATS.firstOrNull { (_, regex) -> texts.all(regex::matches) }?.first else null
                    if (format != null) made += "format" to Json.Text(format)
                    val some = texts.toSet()
                    if (hasEnums && format == null && texts.size >= 3 && some.size <= minOf(8, texts.size - 1) && some.all { it.length <= 40 }) made += "enum" to Json.Array(some.sorted().map(Json::Text))
                }
            }
            obj(made)
        }
        if (parts.size == 1) return parts[0]
        if (parts.all { it.members.size == 1 }) return obj(listOf("type" to Json.Array(parts.map { it.members.getValue("type") })))
        return obj(listOf("anyOf" to Json.Array(parts)))
    }

    private companion object {
        val FORMATS = listOf(
            "date-time" to Regex("\\d{4}-\\d{2}-\\d{2}[Tt ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?([Zz]|[+-]\\d{2}:?\\d{2})"), "date" to Regex("\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])"),
            "time" to Regex("\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?([Zz]|[+-]\\d{2}:\\d{2})?"), "email" to Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"),
            "uuid" to Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"), "uri" to Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+"),
            "ipv4" to Regex("((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)"),
        )
    }
}
