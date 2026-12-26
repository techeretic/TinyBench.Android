package tools.tinybench.android.core.data

/** Types for what is in a JSON document, as the website makes them. */
class TypeScript(private val isInterface: Boolean = true, private val isReadOnly: Boolean = false, private val nullIsOptional: Boolean = false) {
    private sealed interface Type
    private data class Plain(val name: String) : Type
    private class ListOf(val item: Type?) : Type
    private class Field(val type: Type, val isOptional: Boolean)
    private class Shape(val fields: Map<String, Field>) : Type
    private class Either(val types: List<Type>) : Type

    private fun typeOf(value: Json): Type = when (value) {
        is Json.Null -> NOTHING
        is Json.Text -> Plain("string")
        is Json.Number -> Plain("number")
        is Json.Bool -> Plain("boolean")
        is Json.Array -> ListOf(value.items.map(::typeOf).reduceOrNull(::merged))
        is Json.Object -> Shape(value.members.mapValues { Field(typeOf(it.value), false) })
    }

    private fun merged(one: Type, other: Type): Type {
        if (one is Shape && other is Shape) {
            val made = LinkedHashMap<String, Field>()
            for ((name, field) in one.fields) made[name] = other.fields[name]?.let { Field(merged(field.type, it.type), field.isOptional || it.isOptional) } ?: Field(field.type, true)
            for ((name, field) in other.fields) if (name !in one.fields) made[name] = Field(field.type, true)
            return Shape(made)
        }
        if (one is ListOf && other is ListOf) return ListOf(if (one.item != null && other.item != null) merged(one.item, other.item) else one.item ?: other.item)
        if (one == other) return one
        val types = mutableListOf<Type>()
        for (type in listOf(one, other).flatMap { (it as? Either)?.types ?: listOf(it) }) {
            val same = types.indexOfFirst { it == type || (it is Shape && type is Shape) || (it is ListOf && type is ListOf) }
            if (same < 0) types += type else if (type !is Plain) types[same] = merged(types[same], type)
        }
        return types.singleOrNull() ?: Either(types)
    }

    fun write(document: Json, name: String): String {
        val made = mutableListOf<String>()
        val known = HashMap<String, String>()
        fun write(type: Type?, hint: String): String = when (type) {
            null -> "unknown"
            is Plain -> type.name
            is ListOf -> write(type.item, single(hint)).let { if ('|' in it || '&' in it) "($it)[]" else "$it[]" }
            is Either -> type.types.joinToString(" | ") { write(it, hint) }
            is Shape -> {
                val body = type.fields.map { (key, field) ->
                    var written = write(field.type, pascal(key))
                    var isOptional = field.isOptional
                    if (nullIsOptional && ((field.type as? Either)?.types.orEmpty().contains(NOTHING))) isOptional = true
                    if (nullIsOptional && field.type == NOTHING) { isOptional = true; written = "unknown" }
                    "  ${if (isReadOnly) "readonly " else ""}${if (PLAIN_KEY.matches(key)) key else Json.quote(key)}${if (isOptional) "?" else ""}: $written;"
                }.joinToString("\n")
                known[body] ?: run {
                    val start = pascal(hint)
                    val own = (listOf(start) + (2..known.size + 2).map { start + it }).first { it !in known.values }
                    known[body] = own
                    made += if (isInterface) "export interface $own {\n$body\n}" else "export type $own = {\n$body\n};"
                    own
                }
            }
        }
        val root = typeOf(document)
        val top = write(root, name)
        if (root !is Shape) made += "export type ${pascal(name)}${if (root is ListOf) "List" else ""} = $top;"
        return made.asReversed().joinToString("\n\n")
    }

    private companion object {
        val NOTHING = Plain("null")
        val PLAIN_KEY = Regex("[A-Za-z_$][A-Za-z0-9_$]*")
        fun pascal(text: String): String {
            val joined = Regex("[^A-Za-z0-9]+([A-Za-z0-9])?").replace(text) { it.groupValues[1].uppercase() }.replaceFirstChar { it.uppercase() }
            return joined.let { if (it.firstOrNull()?.isDigit() == true) "_$it" else it }.ifEmpty { "Item" }
        }
        fun single(name: String) = when {
            name.endsWith("ies", true) -> name.dropLast(3) + "y"
            // Better than the website, which makes "Addresse" of "addresses".
            Regex("(ss|x|ch|sh)es$", RegexOption.IGNORE_CASE).containsMatchIn(name) -> name.dropLast(2)
            name.endsWith("ss", true) || name.endsWith("us", true) -> name
            name.endsWith("s", true) -> name.dropLast(1)
            else -> name + "Item"
        }
    }
}
