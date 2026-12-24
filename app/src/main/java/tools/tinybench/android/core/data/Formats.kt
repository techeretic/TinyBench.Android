package tools.tinybench.android.core.data

import java.time.DateTimeException
import java.time.LocalDate
import tools.tinybench.android.core.pattern.Pattern
import tools.tinybench.android.core.pattern.PatternProblem

/** The formats that JSON Schema has names for. */
object Formats {
    /** A format that nobody knows fits everything. */
    fun fits(format: String, text: String): Boolean = when (format) {
        "date" -> isDate(text)
        "time" -> isTime(text)
        "date-time" -> text.length > 11 && text[10] in "Tt" && isDate(text.take(10)) && isTime(text.drop(11))
        "duration" -> Regex("P(?!$)(\\d+W|(\\d+Y)?(\\d+M)?(\\d+D)?(T(?=\\d)(\\d+H)?(\\d+M)?(\\d+S)?)?)").matches(text)
        "email", "idn-email" -> isMail(text, format == "idn-email")
        "hostname" -> isHost(text)
        "idn-hostname" -> try { isHost(java.net.IDN.toASCII(text)) } catch (_: IllegalArgumentException) { false }
        "ipv4" -> isFour(text)
        "ipv6" -> isSix(text)
        "uri" -> isUri(text) && Regex("[A-Za-z][A-Za-z0-9+.-]*:.*", RegexOption.DOT_MATCHES_ALL).matches(text)
        "uri-reference" -> isUri(text)
        "iri" -> isIri(text) && Regex("[A-Za-z][A-Za-z0-9+.-]*:.*", RegexOption.DOT_MATCHES_ALL).matches(text)
        "iri-reference" -> isIri(text)
        "uri-template" -> Regex("([^\\x00-\\x20\"'<>\\\\^`{|}%]|%[0-9A-Fa-f]{2}|\\{[+#./;?&=,!@|]?$VARIABLE(,$VARIABLE)*\\})*").matches(text)
        "uuid" -> Regex("[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}").matches(text)
        "json-pointer" -> isPointer(text)
        "relative-json-pointer" -> Regex("(?:0|[1-9][0-9]*)(.*)", RegexOption.DOT_MATCHES_ALL).matchEntire(text)?.groupValues?.get(1)?.let { it == "#" || isPointer(it) } == true
        "regex" -> try { Pattern(text); true } catch (_: PatternProblem) { false }
        else -> true
    }

    private const val VARIABLE = "(?:[A-Za-z0-9_]|%[0-9A-Fa-f]{2})(?:\\.?(?:[A-Za-z0-9_]|%[0-9A-Fa-f]{2}))*(?::[1-9][0-9]{0,3}|\\*)?"

    private fun isDate(text: String) = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(text) && try { LocalDate.parse(text); true } catch (_: DateTimeException) { false }

    private fun isTime(text: String): Boolean {
        val parts = Regex("([0-9]{2}):([0-9]{2}):([0-9]{2})(?:\\.[0-9]+)?(?:[Zz]|([+-])([0-9]{2}):([0-9]{2}))").matchEntire(text)?.groupValues ?: return false
        val (hour, minute, second) = parts.subList(1, 4).map { it.toInt() }
        val away = if (parts[4].isEmpty()) 0 else { val (hours, minutes) = parts.subList(5, 7).map { it.toInt() }; if (hours > 23 || minutes > 59) return false; (hours * 60 + minutes) * if (parts[4] == "-") -1 else 1 }
        if (hour > 23 || minute > 59 || second > 60) return false
        // A second more is only ever added at midnight in UTC.
        return second < 60 || (hour * 60 + minute - away).mod(1440) == 1439
    }

    private fun isHost(text: String) = text.length <= 253 && text.split('.').all { label -> label.length in 1..63 && label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' } && !label.startsWith('-') && !label.endsWith('-') }

    private fun isFour(text: String) = text.split('.').let { parts -> parts.size == 4 && parts.all { it.length in 1..3 && it.all { sign -> sign in '0'..'9' } && it.toInt() < 256 && (it.length == 1 || it[0] != '0') } }

    private fun isSix(text: String): Boolean {
        val halves = text.split("::")
        if (halves.size > 2) return false
        var count = 0
        for ((index, half) in halves.withIndex()) {
            if (half.isEmpty()) { if (halves.size == 1) return false; continue }
            val parts = half.split(':')
            for ((place, part) in parts.withIndex()) {
                if ('.' in part) { if (index != halves.lastIndex || place != parts.lastIndex || !isFour(part)) return false; count += 2 }
                else { if (part.length !in 1..4 || part.any { it.code > 127 || Character.digit(it, 16) < 0 }) return false; count++ }
            }
        }
        return if (halves.size == 1) count == 8 else count < 8
    }

    private fun isMail(text: String, isAnyLetter: Boolean): Boolean {
        val at = text.lastIndexOf('@')
        if (at < 1) return false
        val name = text.substring(0, at); val place = text.substring(at + 1)
        val isName = if (name.length > 1 && name.startsWith('"') && name.endsWith('"')) Regex("([^\"\\\\\\x00-\\x1F]|\\\\.)*").matches(name.substring(1, name.length - 1))
        else name.split('.').all { part -> part.isNotEmpty() && part.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "!#$%&'*+/=?^_`{|}~-" || (isAnyLetter && it.code > 127) } }
        val isPlace = if (place.startsWith('[') && place.endsWith(']')) place.substring(1, place.length - 1).let { if (it.startsWith("IPv6:")) isSix(it.drop(5)) else isFour(it) } else if (isAnyLetter) fits("idn-hostname", place) else isHost(place)
        return isName && isPlace
    }

    private fun isIri(text: String) = isUri(buildString { for (sign in text) if (sign.code > 0x9F) append('a') else append(sign) })
    private fun isUri(text: String): Boolean {
        val part = "(?:[A-Za-z0-9._~!$&'()*+,;=:@/-]|%[0-9A-Fa-f]{2})"
        val (_, _, host, path, _, _) = (Regex("(?:([A-Za-z][A-Za-z0-9+.-]*):)?(?://([^/?#]*))?($part*)(\\?(?:$part|\\?)*)?(#(?:$part|\\?)*)?()").matchEntire(text) ?: return false).destructured.let { listOf("", it.component1(), it.component2(), it.component3(), "", "") }
        if (host.isNotEmpty() && !Regex("(?:(?:[A-Za-z0-9._~!$&'()*+,;=:-]|%[0-9A-Fa-f]{2})*@)?(?:\\[([0-9A-Fa-f:.]+)\\]|(?:[A-Za-z0-9._~!$&'()*+,;=-]|%[0-9A-Fa-f]{2})*)(?::[0-9]*)?").matches(host)) return false
        // Before the first slash, a colon would end a scheme.
        return ':' !in path.substringBefore('/') || Regex("[A-Za-z][A-Za-z0-9+.-]*:.*", RegexOption.DOT_MATCHES_ALL).matches(text)
    }
    private operator fun <T> List<T>.component6() = this[5]

    private fun isPointer(text: String) = text.isEmpty() || (text.startsWith('/') && Regex("([^~]|~[01])*", RegexOption.DOT_MATCHES_ALL).matches(text))
}
