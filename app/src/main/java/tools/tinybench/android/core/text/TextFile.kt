package tools.tinybench.android.core.text

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

class TextProblem(val kind: Kind) : Exception(kind.name) {
    enum class Kind { NOT_TEXT, TOO_BIG, UNREADABLE }
}

/** Reads text files in whatever way they were saved, and says what is wrong if that can't be done. */
object TextFile {
    /** More than a thick book. */
    const val MOST = 5_000_000

    fun read(file: File, most: Int = MOST): String {
        if (file.length() > most) throw TextProblem(TextProblem.Kind.TOO_BIG)
        val bytes = try { file.readBytes() } catch (_: IOException) { throw TextProblem(TextProblem.Kind.UNREADABLE) }
        return text(bytes, most)
    }

    /** Lines always end with \n, however the file did it. */
    fun text(bytes: ByteArray, most: Int = MOST): String {
        if (bytes.size > most) throw TextProblem(TextProblem.Kind.TOO_BIG)
        return tidy(marked(bytes) ?: unmarked(bytes) ?: throw TextProblem(TextProblem.Kind.NOT_TEXT))
    }

    fun tidy(text: String) = if ('\r' in text) text.replace("\r\n", "\n").replace('\r', '\n') else text

    private fun decode(bytes: ByteArray, charset: Charset, skip: Int = 0) = try {
        charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, skip, bytes.size - skip)).toString()
    } catch (_: CharacterCodingException) { null }

    /** Files that start with a mark that says what they are. */
    private fun marked(bytes: ByteArray): String? {
        for ((mark, charset) in marks) {
            if (bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }) {
                return decode(bytes, charset, mark.size) ?: throw TextProblem(TextProblem.Kind.NOT_TEXT)
            }
        }
        return null
    }

    private val marks = listOf(
        listOf(0xEF, 0xBB, 0xBF) to Charsets.UTF_8, listOf(0xFF, 0xFE, 0, 0) to Charsets.UTF_32LE, listOf(0, 0, 0xFE, 0xFF) to Charsets.UTF_32BE,
        listOf(0xFF, 0xFE) to Charsets.UTF_16LE, listOf(0xFE, 0xFF) to Charsets.UTF_16BE,
    )

    private fun unmarked(bytes: ByteArray): String? {
        val zeros = bytes.count { it == 0.toByte() }
        if (zeros == 0) decode(bytes, Charsets.UTF_8)?.let { return it }
        if (zeros > 0) {
            // Only UTF-16 has zeros in text: before or after most Latin letters, spaces and line ends.
            val even = bytes.indices.count { it % 2 == 0 && bytes[it] == 0.toByte() }
            val odd = zeros - even
            if (bytes.size % 2 != 0 || maxOf(even, odd) <= 9 * minOf(even, odd)) return null
            return decode(bytes, if (even > odd) Charsets.UTF_16BE else Charsets.UTF_16LE)
        }
        // Older files from Western Europe. Pictures and programs turn into something too, but it is full of signs nobody can see.
        val text = String(bytes, Charset.forName("windows-1252"))
        val hidden = text.count { (it.isISOControl() && it !in "\t\n\r\u000C") || it == '\uFFFD' }
        return if (hidden * 50 > text.length || text.startsWith("{\\rtf") || text.startsWith("%PDF")) null else text
    }
}
