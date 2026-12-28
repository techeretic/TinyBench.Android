package tools.tinybench.android.core

object FileName {
    /** File systems count bytes, not characters: 255 at most, with room for a number and the extension. */
    private const val LONGEST = 200

    /** Makes what someone typed safe as a file name, without the extension it already has. Never empty. */
    fun clean(typed: String, extension: String): String {
        var name = typed.map { if (it in "/:\\*?\"<>|" || it.isISOControl()) '-' else it }.joinToString("")
            .dropWhile { it == '.' || it.isWhitespace() }.trimEnd()
        if (name.endsWith(".$extension", ignoreCase = true)) name = name.dropLast(extension.length + 1)
        return cut(name, LONGEST).ifBlank { "Untitled" }
    }

    /** Never cuts an emoji in half. */
    private fun cut(name: String, most: Int): String {
        var short = name
        while (short.encodeToByteArray().size > most) {
            short = short.dropLast(if (short.length > 1 && short.last().isLowSurrogate()) 2 else 1)
        }
        return short.trimEnd()
    }

    /** "Lease.pdf" with "merged" gives "Lease, merged". */
    fun adding(word: String, to: String) = "${cut(clean(withoutExtension(to), "pdf"), LONGEST - word.length - 2)}, $word"

    /**
     * Says which pages a file has: "page 7", "pages 1-3", or "selected pages" if they aren't in a row. Numbers get zeros in
     * front to be as long as the last page's, so that files sort in order everywhere.
     */
    fun pages(numbers: List<Int>, count: Int, say: Say = Say.English): String {
        if (numbers.isEmpty() || numbers != (numbers[0] until numbers[0] + numbers.size).toList()) return say.of("selected pages")
        fun padded(number: Int) = number.toString().padStart(count.toString().length, '0')
        return if (numbers.size == 1) say.of("page %1\$s", padded(numbers[0])) else say.of("pages %1\$s", "${padded(numbers[0])}-${padded(numbers.last())}")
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
