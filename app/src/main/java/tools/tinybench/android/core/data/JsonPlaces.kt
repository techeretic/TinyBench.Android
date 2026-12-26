package tools.tinybench.android.core.data

/** Where a value is in the text of a JSON document, which has to be right. */
object JsonPlaces {
    class Place(val line: Int, val column: Int)

    /** [path] has the names and numbers on the way. If the last ones don't exist, it is the last one that does. */
    fun find(text: String, path: List<String>): Place {
        var at = skipSpace(text, if (text.startsWith('\uFEFF')) 1 else 0)
        for (step in path) at = inside(text, at, step) ?: break
        val before = text.substring(0, at)
        return Place(before.count { it == '\n' } + 1, at - before.lastIndexOf('\n'))
    }

    private fun skipSpace(text: String, from: Int): Int { var at = from; while (at < text.length && text[at] in " \t\r\n") at++; return at }
    private fun skipText(text: String, from: Int): Int { var at = from + 1; while (text[at] != '"') at += if (text[at] == '\\') 2 else 1; return at + 1 }
    private fun skip(text: String, from: Int): Int {
        var at = from; var depth = 0
        do {
            when (text[at]) { '"' -> { at = skipText(text, at) - 1 }; '{', '[' -> depth++; '}', ']' -> depth-- }
            at++
        } while (at < text.length && (depth > 0 || (text[from] !in "{[\"" && text[at] !in ",]} \t\r\n")))
        return at
    }

    private fun inside(text: String, from: Int, step: String): Int? {
        val isObject = text[from] == '{'
        if (!isObject && text[from] != '[') return null
        var at = skipSpace(text, from + 1); var index = 0; var found: Int? = null
        while (text[at] != '}' && text[at] != ']') {
            var name = "$index"
            if (isObject) {
                val end = skipText(text, at)
                name = Json.read(text.substring(at, end)).text!!
                at = skipSpace(text, skipSpace(text, end) + 1)
            }
            // Of two with the same name, the last one counts.
            if (name == step) { found = at; if (!isObject) return at }
            at = skipSpace(text, skip(text, at))
            if (text[at] == ',') at = skipSpace(text, at + 1)
            index++
        }
        return found
    }
}
