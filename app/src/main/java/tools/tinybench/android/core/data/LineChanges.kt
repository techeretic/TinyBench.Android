package tools.tinybench.android.core.data

/** What changed between two texts, line by line. */
class LineChanges private constructor(val lines: List<Line>) {
    /** [before] and [after] are the line's numbers in each text, from 1. */
    class Line(val text: String, val before: Int?, val after: Int?) { val isAdded get() = before == null; val isRemoved get() = after == null }
    class TooLong : Exception()

    val added = lines.count { it.isAdded }
    val removed = lines.count { it.isRemoved }
    /** As a list of lines, each with "+", "-" or a space in front. */
    val written get() = lines.joinToString("\n") { (if (it.isAdded) "+ " else if (it.isRemoved) "- " else "  ") + it.text }

    companion object {
        /** One bit for each pair of lines, so this is 12 MB. */
        private const val MOST = 100_000_000L
        private val spaces = Regex("\\s+")

        fun of(one: String, other: String, ignoresSpaces: Boolean = false, ignoresCase: Boolean = false, goOn: () -> Unit = {}): LineChanges {
            val a = one.split('\n'); val b = other.split('\n')
            val numbers = HashMap<String, Int>()
            fun marks(lines: List<String>) = IntArray(lines.size) { at ->
                var line = lines[at].removeSuffix("\r")
                if (ignoresSpaces) line = line.replace(spaces, " ").trim()
                if (ignoresCase) line = line.lowercase()
                numbers.getOrPut(line) { numbers.size }
            }
            val x = marks(a); val y = marks(b)
            var start = 0
            while (start < x.size && start < y.size && x[start] == y[start]) start++
            var end = 0
            // Most of a long text is usually the same at the end, too.
            if ((x.size - start).toLong() * (y.size - start) > MOST / 4) while (end < x.size - start && end < y.size - start && x[x.size - 1 - end] == y[y.size - 1 - end]) end++
            val n = x.size - start - end; val m = y.size - start - end
            if (n.toLong() * m > MOST) throw TooLong()
            // Longest common subsequence, from the end. Only which way to go is kept.
            val goesDown = java.util.BitSet(n * m)
            var below = IntArray(m + 1)
            for (i in n - 1 downTo 0) {
                goOn()
                val row = IntArray(m + 1)
                for (j in m - 1 downTo 0) {
                    if (x[start + i] == y[start + j]) row[j] = below[j + 1] + 1
                    else if (below[j] >= row[j + 1]) { row[j] = below[j]; goesDown.set(i * m + j) } else row[j] = row[j + 1]
                }
                below = row
            }
            val made = ArrayList<Line>(x.size + y.size)
            // Of a line that is the same but for what is ignored, the old one is shown.
            for (at in 0 until start) made += Line(a[at], at + 1, at + 1)
            var i = 0; var j = 0
            while (i < n || j < m) {
                when {
                    i < n && j < m && x[start + i] == y[start + j] -> { made += Line(a[start + i], start + i + 1, start + j + 1); i++; j++ }
                    j == m || (i < n && goesDown[i * m + j]) -> { made += Line(a[start + i], start + i + 1, null); i++ }
                    else -> { made += Line(b[start + j], null, start + j + 1); j++ }
                }
            }
            for (at in end downTo 1) made += Line(a[a.size - at], a.size - at + 1, b.size - at + 1)
            return LineChanges(made)
        }
    }
}
