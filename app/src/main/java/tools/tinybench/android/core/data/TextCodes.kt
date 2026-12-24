package tools.tinybench.android.core.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Base64
import tools.tinybench.android.core.markdown.HtmlNames

/** Text written as something else, and back. */
object TextCodes {
    class NotCode : Exception()
    /** It can be read, but what comes out isn't text. */
    class NotText : Exception()

    private fun text(bytes: ByteArray) = try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() } catch (_: CharacterCodingException) { throw NotText() }

    fun toBase64(text: String, forUrl: Boolean = false): String =
        (if (forUrl) Base64.getUrlEncoder().withoutPadding() else Base64.getEncoder()).encodeToString(text.toByteArray())

    /** Of both kinds, with or without the signs at the end. */
    fun bytesOfBase64(code: String): ByteArray {
        val plain = code.filterNot(Char::isWhitespace).replace('-', '+').replace('_', '/').trimEnd('=')
        if (plain.length % 4 == 1) throw NotCode()
        return try { Base64.getDecoder().decode(plain) } catch (_: IllegalArgumentException) { throw NotCode() }
    }
    fun ofBase64(code: String) = text(bytesOfBase64(code)).removePrefix("\uFEFF")

    private const val PLAIN = "-_.!~*'()"
    /** [isWhole] keeps the signs that divide an address. */
    fun toAddress(text: String, isWhole: Boolean = false) = buildString(text.length + 16) {
        for (byte in text.toByteArray()) {
            val sign = byte.toInt().toChar()
            if (byte >= 0 && (sign in 'a'..'z' || sign in 'A'..'Z' || sign in '0'..'9' || sign in PLAIN || (isWhole && sign in ";/?:@&=+$,#"))) append(sign)
            else append('%').append("%02X".format(byte.toInt() and 0xFF))
        }
    }

    /** Each plus is a space, as in a form. */
    fun ofAddress(code: String): String {
        val given = code.toByteArray()
        val made = java.io.ByteArrayOutputStream(given.size)
        var at = 0
        while (at < given.size) {
            val sign = given[at].toInt().toChar()
            if (sign == '%') {
                val high = given.getOrNull(at + 1)?.let { Character.digit(it.toInt(), 16) } ?: -1
                val low = given.getOrNull(at + 2)?.let { Character.digit(it.toInt(), 16) } ?: -1
                if (high < 0 || low < 0) throw NotCode()
                made.write(high * 16 + low)
                at += 3
            } else { made.write(if (sign == '+') 32 else given[at].toInt()); at++ }
        }
        return try { text(made.toByteArray()) } catch (_: NotText) { throw NotCode() }
    }

    class Address(val scheme: String, val host: String, val path: String, val fragment: String, val query: List<Pair<String, String>>)

    /** Null if it isn't a whole address, with "://". */
    fun address(text: String): Address? {
        val found = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://([^/?#\\s]*)([^?#]*)(?:\\?([^#]*))?(#.*)?$", RegexOption.DOT_MATCHES_ALL).find(text.trim()) ?: return null
        val (scheme, host, path, query, fragment) = found.destructured
        val usual = mapOf("http" to ":80", "https" to ":443", "ftp" to ":21", "ws" to ":80", "wss" to ":443")[scheme.lowercase()]
        val place = host.substringAfterLast('@').lowercase().let { if (usual != null) it.removeSuffix(usual) else it }
        if (place.isEmpty() && !scheme.equals("file", ignoreCase = true)) return null
        fun lenient(part: String) = try { ofAddress(part) } catch (_: NotCode) { part }
        val pairs = query.split('&').filter { it.isNotEmpty() }.map { lenient(it.substringBefore('=')) to lenient(it.substringAfter('=', "")) }
        val shown = path.ifEmpty { "/" }.let { try { ofAddress(it.replace("+", "%2B")) } catch (_: NotCode) { it } }
        return Address(scheme.lowercase() + ":", place, shown, fragment, pairs)
    }

    enum class Scope { NEEDED, NOT_ASCII, ALL_SIGNS }

    private val named = mapOf(
        '&' to "amp", '<' to "lt", '>' to "gt", '"' to "quot", '\'' to "#39", '\u00A0' to "nbsp", '©' to "copy", '®' to "reg", '™' to "trade", '€' to "euro", '£' to "pound", '¥' to "yen", '—' to "mdash", '–' to "ndash",
        '…' to "hellip", '“' to "ldquo", '”' to "rdquo", '‘' to "lsquo", '’' to "rsquo", '°' to "deg", '±' to "plusmn", '×' to "times", '÷' to "divide", '·' to "middot", '§' to "sect", '¶' to "para", '•' to "bull",
    ).mapKeys { it.key.code }

    fun toEntities(text: String, scope: Scope, usesNames: Boolean) = buildString(text.length + 16) {
        var at = 0
        while (at < text.length) {
            val point = text.codePointAt(at)
            at += Character.charCount(point)
            val isAscii = point <= 126
            val isLetter = point < 128 && (point.toChar().isLetterOrDigit() || point.toChar().isWhitespace())
            val isNeeded = point == '&'.code || point == '<'.code || point == '>'.code || point == '"'.code || point == '\''.code ||
                (scope == Scope.NOT_ASCII && !isAscii) || (scope == Scope.ALL_SIGNS && (!isAscii || !isLetter))
            val name = named[point].takeIf { usesNames }
            when {
                !isNeeded -> appendCodePoint(point)
                name != null -> append('&').append(name).append(';')
                point > 255 -> append("&#x").append(point.toString(16).uppercase()).append(';')
                else -> append("&#").append(point).append(';')
            }
        }
    }

    private val entity = Regex("&(?:#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z][A-Za-z0-9]{0,31});?")
    /** A few old names also work without the ";", as in a browser. */
    private const val OLD = " amp lt gt quot nbsp copy reg pound yen cent sect para middot deg plusmn times divide laquo raquo iexcl iquest frac12 frac14 frac34 sup1 sup2 sup3 micro not shy uml macr acute cedil ordf ordm curren brvbar szlig" +
        " agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml oslash ugrave uacute ucirc uuml yacute thorn yuml" +
        " Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml Oslash Ugrave Uacute Ucirc Uuml Yacute THORN AMP LT GT QUOT COPY REG "
    private const val WINDOWS = "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008DŽ\u008F\u0090‘’“”•–—˜™š›œ\u009DžŸ"

    fun ofEntities(text: String) = entity.replace(text) { found ->
        val token = found.value
        val name = token.drop(1).removeSuffix(";")
        if (name.startsWith("#")) {
            val point = if (name[1] == 'x' || name[1] == 'X') name.drop(2).toInt(16) else name.drop(1).toInt()
            when {
                point == 0 || point > 0x10FFFF || point in 0xD800..0xDFFF -> "\uFFFD"
                point in 0x80..0x9F -> WINDOWS[point - 0x80].toString()
                else -> String(Character.toChars(point))
            }
        } else {
            val whole = HtmlNames.text(name).takeIf { token.endsWith(";") || " $name " in OLD }
            whole ?: (name.length - 1 downTo 2).firstOrNull { " ${name.take(it)} " in OLD }?.let { HtmlNames.text(name.take(it)) + token.drop(1 + it) } ?: token
        }
    }
}
