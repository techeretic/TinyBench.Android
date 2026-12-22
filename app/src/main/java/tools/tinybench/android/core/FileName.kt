package tools.tinybench.android.core

object FileName {
    /** File systems count bytes, not characters: 255 at most, with room for a number and the extension. */
    private const val LONGEST = 200

    /** Makes what someone typed safe as a file name, without the extension it already has. Never empty. */
    fun clean(typed: String, extension: String): String {
        var name = typed.map { if (it in "/:\\*?\"<>|" || it.isISOControl()) '-' else it }.joinToString("")
            .dropWhile { it == '.' || it.isWhitespace() }.trimEnd()
        if (name.endsWith(".$extension", ignoreCase = true)) name = name.dropLast(extension.length + 1)
        while (name.encodeToByteArray().size > LONGEST) {
            name = name.dropLast(if (name.length > 1 && name.last().isLowSurrogate()) 2 else 1)
        }
        return name.ifBlank { "Untitled" }
    }

    fun withoutExtension(name: String) = if (name.lastIndexOf('.') > 0) name.substringBeforeLast('.') else name

    /** The name with a number if it is taken, so a folder of results never loses one. */
    fun unique(name: String, extension: String, taken: Set<String>): String {
        val used = taken.mapTo(HashSet()) { it.lowercase() }
        var candidate = "$name.$extension"
        var number = 2
        while (candidate.lowercase() in used) candidate = "$name ${number++}.$extension"
        return candidate
    }
}
