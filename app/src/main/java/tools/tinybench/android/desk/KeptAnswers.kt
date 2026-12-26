package tools.tinybench.android.desk

import java.time.LocalDate
import tools.tinybench.android.core.data.Json

/** The answers to these [fields] as a text, for the next time. */
internal fun Answers.pack(fields: List<Field<*>>): String = Json.Object(
    fields.filter(::has).associate { field ->
        field.id to when (val value = this[field]) {
            is Boolean -> Json.Bool(value)
            is Int, is Long -> Json.Number("$value")
            else -> if (field is Choice<*>) Json.Number("${field.values.indexOf(value)}") else Json.Text("$value")
        }
    },
).write()

/** What isn't there, or isn't what it should be, is as at first. */
internal fun unpack(text: String, fields: List<Field<*>>): Answers {
    val kept = try { Json.read(text) } catch (_: Json.Problem) { return Answers() }
    return fields.fold(Answers()) { answers, field -> value(field, kept[field.id])?.let { answers.with(field, it) } ?: answers }
}

private fun value(field: Field<*>, kept: Json?): Any? = when (field) {
    is Choice<*> -> kept?.number?.toInt()?.let(field.values::getOrNull)
    is Switch -> (kept as? Json.Bool)?.value
    is Amount -> kept?.number?.toInt()?.takeIf { it in field.range }
    is Tint -> kept?.number?.toInt()
    is Day -> kept?.text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    is Line, is Words, is HiddenText -> kept?.text
    is HiddenNumber -> kept?.number?.toLong()
    else -> null
}

@Suppress("UNCHECKED_CAST")
private fun Answers.with(field: Field<*>, value: Any) = with(field as Field<Any>, value)

internal open class HiddenText(id: String, start: String = "") : Hidden<String>(id, start)
internal open class HiddenNumber(id: String, start: Long = 0) : Hidden<Long>(id, start)
