package tools.tinybench.android.core.data

/** XML as JSON and back. An attribute gets a sign before its name, and names that come more than once make a list. Follows the website. */
class XmlJson(private val attribute: String = "@", private val textName: String = "#text", private val keepsPrefixes: Boolean = true, private val findsNumbers: Boolean = false) {
    private fun name(name: String) = if (keepsPrefixes) name else name.substringAfter(':')
    private fun value(text: String): Json = when {
        findsNumbers && (text == "true" || text == "false") -> Json.Bool(text == "true")
        findsNumbers && text.length < 16 && NUMBER.matches(text) -> Json.Number(text)
        else -> Json.Text(text)
    }

    fun toJson(document: XmlDocument) = Json.Object(linkedMapOf(name(document.root.name) to element(document.root)))

    private fun element(element: XmlElement): Json {
        val made = LinkedHashMap<String, Json>()
        if (attribute.isNotEmpty()) for (one in element.attributes) if (keepsPrefixes || (one.name != "xmlns" && !one.name.startsWith("xmlns:"))) made[attribute + name(one.name)] = value(one.value)
        for ((name, all) in element.elements.groupByTo(LinkedHashMap()) { name(it.name) }) made[if (name in made) "${name}_" else name] = all.map(::element).let { it.singleOrNull() ?: Json.Array(it) }
        val text = element.children.filterIsInstance<XmlText>().joinToString("") { it.text }.trim()
        if (made.isEmpty()) return if (text.isEmpty()) Json.Null else value(text)
        if (text.isNotEmpty()) made[textName] = value(text)
        return Json.Object(made)
    }

    /** [root] is the name of the first element, if the JSON doesn't have just one name at the top. */
    fun toXml(json: Json, root: String = "root", indent: String = "  "): String {
        val to = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        fun line(depth: Int) { to.append('\n'); repeat(depth) { to.append(indent) } }
        fun words(value: Json) = when (value) { is Json.Text -> value.value; is Json.Null -> ""; else -> value.write() }
        fun isSimple(value: Json) = value !is Json.Object && value !is Json.Array
        fun add(name: String, value: Json, depth: Int) {
            val own = valid(name)
            if (value is Json.Array) { value.items.forEachIndexed { index, item -> if (index > 0) line(depth); add(name, item, depth) }; return }
            to.append('<').append(own)
            if (value !is Json.Object) { if (value is Json.Null) to.append("/>") else to.append('>').append(Xml.escaped(words(value))).append("</").append(own).append('>'); return }
            var text = ""; val inside = mutableListOf<Pair<String, Json>>()
            for ((key, member) in value.members) when {
                attribute.isNotEmpty() && key.startsWith(attribute) && isSimple(member) -> to.append(' ').append(valid(key.removePrefix(attribute))).append("=\"").append(Xml.escapedValue(words(member))).append('"')
                key == textName && isSimple(member) -> text = Xml.escaped(words(member))
                // An empty list has no elements.
                member is Json.Array && member.items.isEmpty() -> Unit
                else -> inside += key to member
            }
            if (inside.isEmpty()) { if (text.isEmpty()) to.append("/>") else to.append('>').append(text).append("</").append(own).append('>'); return }
            to.append('>')
            if (text.isNotEmpty()) { line(depth + 1); to.append(text) }
            for ((key, member) in inside) { line(depth + 1); add(key, member, depth + 1) }
            line(depth)
            to.append("</").append(own).append('>')
        }
        val only = (json as? Json.Object)?.members?.entries?.singleOrNull()?.takeIf { it.value !is Json.Array && it.key != textName && !(attribute.isNotEmpty() && it.key.startsWith(attribute)) }
        if (only != null) add(only.key, only.value, 0) else add(root, if (json is Json.Array) Json.Object(linkedMapOf("item" to json)) else json, 0)
        return to.append('\n').toString()
    }

    private companion object {
        val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
        fun valid(name: String) = name.map { if (it.isLetterOrDigit() || it in "_.:-") it else '_' }.joinToString("").let { if (it.isEmpty() || !(it[0].isLetter() || it[0] == '_' || it[0] == ':')) "_$it" else it }
    }
}
