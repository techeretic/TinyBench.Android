package tools.tinybench.android.core.security

import java.util.TreeMap
import tools.tinybench.android.core.Say

/**
 * Finds personal data in a text by its form: email addresses, phone, card, bank and ID numbers, addresses, keys, passwords and
 * names after a label or greeting. With a checksum where there is one. It would rather take too much than leave a part behind.
 */
object PersonalInfo {
    enum class Kind(val label: String) {
        NAME("NAME"), EMAIL("EMAIL"), PHONE("PHONE"), ADDRESS("ADDRESS"), CARD("CARD"), BANK("BANK ACCOUNT"), ID("ID NUMBER"), IP("IP ADDRESS"), SECRET("SECRET"), BIRTH("DATE OF BIRTH"),
    }

    /** From [start] to before [end]. [note] says more exactly what it is. */
    data class Finding(val start: Int, val end: Int, val kind: Kind, val note: String)

    // Checksums

    private fun digits(of: String) = of.filter { it in '0'..'9' }

    /** Card numbers, and Canadian insurance numbers. */
    fun isLuhn(number: String): Boolean {
        val digits = digits(number)
        val sum = digits.reversed().withIndex().sumOf { (index, digit) -> (digit - '0').let { if (index % 2 == 0) it else if (it > 4) it * 2 - 9 else it * 2 } }
        return digits.length > 1 && sum % 10 == 0
    }

    fun isIban(text: String): Boolean {
        val plain = text.filterNot(Char::isWhitespace).uppercase()
        if (!Regex("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}").matches(plain)) return false
        return (plain.drop(4) + plain.take(4)).fold(0) { rest, sign -> if (sign in '0'..'9') (rest * 10 + (sign - '0')) % 97 else (rest * 100 + (sign - 'A' + 10)) % 97 } == 1
    }

    /** US banks. */
    fun isRouting(text: String) = digits(text).let { all -> all.length == 9 && all.withIndex().sumOf { (index, digit) -> (digit - '0') * intArrayOf(3, 7, 1)[index % 3] } % 10 == 0 }

    private val TURNS = listOf("0123456789", "1576283094", "5803796142", "8916043527", "9453126870", "4286573901", "2793806415", "7046913258")

    /** India's Aadhaar numbers (Verhoeff). */
    fun isAadhaar(text: String): Boolean {
        val digits = digits(text)
        /** Two turns or flips of a pentagon, one after the other. */
        fun join(a: Int, b: Int) = if (a < 5) (if (b < 5) (a + b) % 5 else 5 + (a + b) % 5) else if (b < 5) 5 + (a - b) % 5 else (a - b + 5) % 5
        return digits.length > 1 && digits.reversed().foldIndexed(0) { index, sum, digit -> join(sum, TURNS[index % 8][digit - '0'] - '0') } == 0
    }

    // Patterns

    /** Java's and Android's patterns don't agree on what these mean in other scripts. Here they mean the same on both, and on the website. */
    private fun plain(pattern: String): String = buildString {
        var isInside = false
        var place = 0
        while (place < pattern.length) {
            val sign = pattern[place++]
            if (sign == '\\') {
                val next = pattern[place++]
                val set = when (next) { 'd' -> "0-9"; 'w' -> "A-Za-z0-9_"; 's' -> "\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff"; else -> null }
                append(if (set != null) (if (isInside) set else "[$set]") else if (next == 'b' && !isInside) "(?:(?<=[A-Za-z0-9_])(?![A-Za-z0-9_])|(?<![A-Za-z0-9_])(?=[A-Za-z0-9_]))" else "\\$next")
                continue
            }
            if (sign == '[') { if (isInside) append('\\') else isInside = true } else if (sign == ']') isInside = false
            append(sign)
        }
    }
    private val ANY_CASE = setOf(RegexOption.IGNORE_CASE)
    private fun regex(pattern: String, options: Set<RegexOption> = emptySet()) = Regex(plain(pattern), options)

    private class Rule(
        val kind: Kind, val note: String, val pattern: Regex, val group: Int = 0,
        /** For names and passwords: [pattern] is what comes before one, and this reads it. */
        val read: ((String, Int) -> IntRange?)? = null, val fits: (String, MatchResult) -> Boolean = { _, _ -> true },
    )

    private fun isNear(text: String, at: Int, words: Regex) = words.containsMatchIn(text.substring(maxOf(0, at - 40), at))

    private const val LETTER = "\\p{L}\\p{M}"
    /** Words that make "Word:" a field of a form instead of someone who speaks. */
    private val FIELD_WORDS = regex(        "(?<![$LETTER])(?:subject|from|to|cc|bcc|date|time|phone|mobile|tel|fax|email|e-mail|address|name|patient|dob|ssn|note|notes|re|fwd|total|subtotal|invoice|host|port|token|user|username|password|account|card|amount|reference|ref|id|title|status|summary|description|location|city|country|state|zip|postcode|company|organization|department|role|position|website|url|question|answer|step|warning|error|info|example)(?![$LETTER])|^[qa]\\z",
        ANY_CASE,
    )
    /** What a greeting can have in place of a name. */
    private val GENERAL = regex("(?:customers?|clients?|patients?|sirs?|madam|team|all|everyone|everybody|there|folks|friends?|colleagues?|guests?|members?|users?|hiring|manager|support|service|sales|valued|applicants?|candidates?|subscribers?|parents?|neighbou?rs?|or|and|both|again)", ANY_CASE)

    private const val TITLE = "(?:Mr|Mrs|Ms|Mx|Miss|Dr|Prof|Professor|Sir|Madam|Herr|Frau|Sr|Sra|Mme)"
    private val IS_TITLE = Regex(TITLE)
    /** Small words in a surname: "van Beethoven", "de la Cruz". */
    private const val SMALL = "van|von|der|den|de|del|della|di|da|dos|das|du|la|le|el|al|bin|bint|ibn|ben|ter|ten|zu|y|e"
    private val IS_SMALL = Regex(SMALL)
    /** A word of a name, or initials: "O'Brien", "McDonald", "Jean-Luc", "J.R." */
    private const val CAPITAL = "(?:\\p{Lu}\\.(?:[ -]?\\p{Lu}\\.)*|\\p{Lu}[$LETTER]*(?:['’‘-][$LETTER]+)*)"
    private const val SPACE = "[ \\t\\u00a0]"

    private val NAME_WORD = regex("([\"“‘'(]?)(\\p{L}[$LETTER]*(?:['’‘.-][$LETTER]+)*)(\\.?)[\"”’')]?")
    private val SHORT_FORM = regex("(?:\\p{L}{1,2}|\\p{L}(?:[.-]\\p{L})+)")
    /** Words before ":", "=", a number or an email address: the next field on the same line. */
    private val NEXT_FIELD = regex("(?:[$LETTER/-]+[ \\t]+){0,3}[$LETTER/-]*\\.?[ \\t]*(?:[:#=(+\\d]|[^\\s]+@)")
    private val CAPITAL_NEXT = regex("$SPACE+\\p{Lu}")
    private val GAP = regex("$SPACE+(?:&$SPACE+)?")
    private val GAP_OR_LINE = regex("$SPACE+(?:&$SPACE+)?(?:\\r?\\n$SPACE*)?|\\r?\\n$SPACE*")
    private val COMMA = regex(",$SPACE+")
    private fun isCapital(word: String) = Character.isUpperCase(word.codePointAt(0)) || Character.isTitleCase(word.codePointAt(0))
    private fun lastSign(text: String, at: Int) = text.getOrNull(at)

    /**
     * The whole name that starts at [at], or null. Each word has a capital, with small words only in between. After a label, the
     * first four can be in any case, and "Smith, John" is one name. [stops] ends it before a word.
     */
    private fun name(text: String, at: Int, isLabelled: Boolean = false, stops: (String) -> Boolean = { false }): IntRange? {
        var start = -1; var end = -1; var place = at
        val words = mutableListOf<String>()
        // Small words only count if a word with a capital follows.
        var small = 0
        while (words.size < 9) {
            val match = NAME_WORD.matchAt(text, place) ?: break
            val (open, word, dot) = match.destructured
            val after = match.range.last + 1
            if (lastSign(text, after).let { it == '@' || it == '_' }) break
            if (word.length > 1 && FIELD_WORDS.containsMatchIn(word) && NEXT_FIELD.matchesAt(text.substring(place, minOf(text.length, place + 120)), 0)) break
            // "A" and "I" are initials before a full stop or another word with a capital.
            if (stops(word) && !(word.length == 1 && (dot.isNotEmpty() || CAPITAL_NEXT.matchesAt(text, after)))) break
            if (isCapital(word) || (isLabelled && words.size < 4)) {
                if (start < 0) start = place + open.length
                words += word
                small = 0
                // A full stop ends the sentence, unless it belongs to an initial or a short form.
                val isLast = dot.isNotEmpty() && !SHORT_FORM.matches(word)
                end = if (open.isNotEmpty()) after else place + word.length + if (dot.isNotEmpty() && !isLast) 1 else 0
                // A number right after it ("Smith2", a footnote) goes with it.
                val number = text.substring(after, minOf(text.length, after + 12)).takeWhile { it in '0'..'9' }.length
                if (number > 0) end = after + number
                if (isLast || number > 0) break
            } else if (words.isNotEmpty() && small < 3 && (IS_SMALL.matches(word) || word == "and")) small++ else break
            // It goes on in the next line only if this one is long enough to have been broken.
            val isLong = after - text.lastIndexOf('\n', after - 1) > 40
            place = (if (isLong) GAP_OR_LINE else GAP).matchAt(text, after)?.let { it.range.last + 1 } ?: break
        }
        if (words.isEmpty() || words.all(GENERAL::matches)) return null
        if (isLabelled && words.size <= 2) COMMA.matchAt(text, end)?.let { name(text, it.range.last + 1, false, stops) }?.let { end = it.last + 1 }
        return start until end
    }

    private enum class SecretKind { KEY, PASSWORD, PHRASE }
    private val CLOSING = mapOf('"' to '"', '\'' to '\'', '“' to '”', '‘' to '’')
    private val SENTENCE_END = regex("[.;!?]\\s")

    /** A password or key. In quotes, it is all that is in them. A phrase goes on to the end of its sentence or line, and so does a password that starts with a plain word. */
    private fun secret(text: String, from: Int, kind: SecretKind): IntRange? {
        var at = from
        val close = CLOSING[text.getOrNull(at)]
        val lineEnd = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        if (close != null) {
            var end = text.indexOf(close, at + 1)
            while (end > 0 && text[end - 1] == '\\') end = text.indexOf(close, end + 1)
            if (end in 0 until lineEnd) return if (end > at + 1) at + 1 until end else null
            at++
        }
        val rest = text.substring(minOf(at, lineEnd), lineEnd)
        var end = rest.indexOfFirst { it.isWhitespace() || it == '\u00a0' || it == '"' || (kind == SecretKind.KEY && it in "',;") }.let { if (it < 0) rest.length else it }
        if (kind == SecretKind.PHRASE || (kind == SecretKind.PASSWORD && end > 0 && rest.take(end).all(Char::isLetter))) end = SENTENCE_END.find(rest)?.range?.first ?: rest.length
        while (end > 0 && (rest[end - 1] in ".,;:)" || rest[end - 1].isWhitespace())) end--
        return if (end >= (if (kind == SecretKind.KEY) 6 else 3)) at until at + end else null
    }

    private const val STREET = "Street|St|Avenue|Ave|Road|Rd|Boulevard|Blvd|Lane|Ln|Drive|Dr|Court|Ct|Way|Place|Pl|Terrace|Close|Crescent|Highway|Hwy|Parkway|Pkwy|Square|Sq|Circle|Cir|Trail|Marg|Nagar"
    private const val PART = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)"
    private const val KEY_OR_PASSWORD = "Key or password"
    private val DATES = Regex("[0-9]{4}[-/.][0-9]{1,2}[-/.][0-9]{1,2}|[0-9]{1,2}[-/.][0-9]{1,2}[-/.][0-9]{2,4}")
    private val AFTER_ROUTING = regex("rout|aba|transit", ANY_CASE)
    private val AFTER_SSN = regex("ssn|social security", ANY_CASE)
    private val AFTER_PHONE = regex("phone|tel|mobile|cell|call|fax|whatsapp", ANY_CASE)
    private val HAS_THREE = Regex("[0-9a-fA-F]{3}")

    private val RULES = listOf(
        Rule(Kind.EMAIL, "Email address", regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}")),
        Rule(Kind.SECRET, "Private key", regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----")),
        Rule(Kind.SECRET, "Access token", regex("\\b(?:sk|pk|rk)[-_](?:live|test|proj|ant)?[-_]?[A-Za-z0-9_-]{20,}\\b|\\bgh[pousr]_[A-Za-z0-9]{30,}\\b|\\bgithub_pat_[A-Za-z0-9_]{30,}\\b|\\bglpat-[A-Za-z0-9_-]{20,}\\b|\\bxox[abprs]-[A-Za-z0-9-]{10,}\\b|\\bAKIA[0-9A-Z]{16}\\b|\\bAIza[0-9A-Za-z_-]{35}\\b")),
        Rule(Kind.SECRET, "Signed web token", regex("\\beyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\b")),
        Rule(Kind.SECRET, KEY_OR_PASSWORD, regex("(?<![A-Za-z])(?:api[_ -]?key|secret(?:[_ -]?key)?|access[_ -]?token|auth[_ -]?token|token)[\"']?\\s*(?:is\\s|[:=])\\s*", ANY_CASE), read = { text, at -> secret(text, at, SecretKind.KEY) }),
        Rule(Kind.SECRET, KEY_OR_PASSWORD, regex("(?<![A-Za-z])(?:password|passwd|pwd|pass[_ -]?code)[\"']?\\s*[:=]\\s*", ANY_CASE), read = { text, at -> secret(text, at, SecretKind.PASSWORD) }),
        Rule(Kind.SECRET, KEY_OR_PASSWORD, regex("(?<![A-Za-z])(?:password|passwd|pwd|pass[_ -]?code)\\s*is\\s+", ANY_CASE), read = { text, at -> secret(text, at, SecretKind.KEY) }),
        Rule(Kind.SECRET, KEY_OR_PASSWORD, regex("(?<![A-Za-z])pass[_ -]?phrase[\"']?\\s*(?:is\\s|[:=])\\s*", ANY_CASE), read = { text, at -> secret(text, at, SecretKind.PHRASE) }),
        Rule(Kind.CARD, "Card number (passes the checksum)", regex("(?<![\\d-])[2-6]\\d{3}(?:[ -]?\\d{3,4}){2,4}(?![\\d-])")) { _, match -> digits(match.value).length in 13..19 && isLuhn(match.value) },
        Rule(Kind.BANK, "IBAN (passes the checksum)", regex("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,4})?\\b")) { _, match -> isIban(match.value) },
        Rule(Kind.BANK, "Routing number (passes the checksum)", regex("(?<!\\d)\\d{9}(?!\\d)")) { text, match -> isRouting(match.value) && isNear(text, match.range.first, AFTER_ROUTING) },
        Rule(Kind.BANK, "Account number", regex("\\b(?:account|acct|a/c)(?:\\s*(?:number|no\\.?|#))?\\s*[:#]?\\s*(\\d[\\d -]{4,20}\\d)\\b", ANY_CASE), 1),
        Rule(Kind.ID, "US Social Security number", regex("(?<![\\d-])(?!000|666|9\\d\\d)\\d{3}[- ](?!00)\\d{2}[- ](?!0000)\\d{4}(?![\\d-])")),
        Rule(Kind.ID, "US Social Security number", regex("(?<!\\d)(?!000|666|9\\d\\d)\\d{3}(?!00)\\d{2}(?!0000)\\d{4}(?!\\d)")) { text, match -> isNear(text, match.range.first, AFTER_SSN) },
        Rule(Kind.ID, "UK National Insurance number", regex("\\b(?!BG|GB|KN|NK|NT|TN|ZZ)[A-CEGHJ-PR-TW-Z][A-CEGHJ-NPR-TW-Z] ?\\d{2} ?\\d{2} ?\\d{2} ?[A-D]\\b")),
        Rule(Kind.ID, "Aadhaar number (passes the checksum)", regex("(?<![\\d-])[2-9]\\d{3} ?\\d{4} ?\\d{4}(?![\\d-])")) { _, match -> isAadhaar(match.value) },
        Rule(Kind.ID, "PAN (Indian tax ID)", regex("\\b[A-Z]{3}[ABCFGHLJPT][A-Z]\\d{4}[A-Z]\\b")),
        Rule(Kind.ID, "Canadian SIN (passes the checksum)", regex("(?<![\\d-])\\d{3}[- ]\\d{3}[- ]\\d{3}(?![\\d-])")) { _, match -> isLuhn(match.value) },
        Rule(Kind.ID, "Passport or license number", regex("\\b(?:passport|driver'?s? licen[cs]e|licen[cs]e)(?:\\s*(?:number|no\\.?|#))?\\s*[:#]?\\s*([A-Z0-9]{6,12})\\b", ANY_CASE), 1),
        Rule(Kind.IP, "IPv4 address", regex("(?<![\\d.])(?:$PART\\.){3}$PART(?![\\d.])")),
        Rule(Kind.IP, "IPv6 address", regex("(?<![\\w:])(?:[0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}(?![\\w:])|(?<![\\w:])(?:[0-9a-fA-F]{1,4}:){1,6}:(?:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4}){0,5})?(?![\\w:])")) { _, match -> HAS_THREE.containsMatchIn(match.value) },
        Rule(Kind.BIRTH, "Date of birth", regex("\\b(?:DOB|D\\.O\\.B\\.?|date of birth|birth ?date|born(?: on)?)\\s*[:,-]?\\s*(\\d{1,4}[-/.]\\d{1,2}[-/.]\\d{1,4}|\\d{1,2} [A-Z][a-z]+ \\d{4}|[A-Z][a-z]+ \\d{1,2},? \\d{4})", ANY_CASE), 1),
        Rule(Kind.PHONE, "Phone number", regex("(?<![\\w+])(?:\\+\\d{1,3}[\\s.-]?)?(?:\\(\\d{1,4}\\)[\\s.-]?)?\\d{2,5}(?:[\\s.-]\\d{2,5}){1,4}(?![\\w])|(?<![\\w+])\\+\\d{8,14}(?!\\w)|(?<!\\w)\\d{10}(?!\\w)")) { text, match ->
            val count = digits(match.value).length
            count in 7..15 && (count >= 10 || match.value[0] == '+' || '(' in match.value || isNear(text, match.range.first, AFTER_PHONE)) && !DATES.matches(match.value)
        },
        // A number, a few words with capitals and a kind of street, then perhaps a flat, a city, a region and a postal code.
        Rule(
            Kind.ADDRESS, "Street address",
            regex("\\b\\d{1,6}[A-Z]?,?\\s+(?:[A-Z][A-Za-z.'’-]*\\s+){0,4}(?:$STREET)\\b\\.?(?:,?\\s*(?:Apt|Apartment|Suite|Ste|Unit|Flat|#)\\.?\\s*[\\w-]+)?(?:,\\s*[A-Z][A-Za-z.'’-]*(?: [A-Z][A-Za-z.'’-]*(?![\\dA-Za-z])){0,3}){0,2}(?:,?\\s*[A-Z]{2}(?![A-Za-z\\d]))?(?:\\s+\\d{5}(?:-\\d{4})?|\\s+[A-Z]{1,2}\\d[A-Z\\d]? ?\\d[A-Z]{2}|\\s+\\d{6})?"),
        ),
        Rule(Kind.ADDRESS, "Postal code", regex("\\b(?:GIR ?0AA|[A-PR-UWYZ][A-HK-Y]?\\d[A-Z\\d]? ?\\d[ABD-HJLNP-UW-Z]{2})\\b")),
        Rule(
            Kind.NAME, "Name (after a label)",
            regex("(?<![$LETTER])(?:(?:full |first |last |patient |employee |customer |client |applicant |account |contact |emergency contact )?name|patient|employee|customer|client|applicant|attn|signed|signature)\\s*[:\\-]\\s*(?:$TITLE\\.?$SPACE+)*", ANY_CASE),
            read = { text, at -> name(text, at, isLabelled = true) },
        ),
        // One word after a time ("[10:02] Priya:"), two or more without one ("Priya Shah:").
        Rule(
            Kind.NAME, "Name (someone who speaks in a chat)",
            regex("^(\\[[\\d:. ]+(?:[AP]M)?\\]\\s*|\\d{1,2}:\\d{2}(?::\\d{2})?\\s+)?($CAPITAL(?:$SPACE+(?:(?:$SMALL)$SPACE+){0,3}$CAPITAL){0,3}):[ \\t]", setOf(RegexOption.MULTILINE)), 2,
        ) { _, match -> !FIELD_WORDS.containsMatchIn(match.groupValues[2]) && (match.groupValues[1].isNotEmpty() || match.groupValues[2].any { it.isWhitespace() || it == '\u00a0' }) },
        Rule(Kind.NAME, "Name (after a greeting)", regex("(?<![$LETTER])(?:Dear|Hi|Hello|Hey)$SPACE+(?:$TITLE\\.?$SPACE+)*"), read = { text, at -> name(text, at) }),
        Rule(Kind.NAME, "Name (after a title)", regex("(?<![$LETTER])(?:Mr|Mrs|Ms|Mx|Miss|Dr|Prof|Professor)\\.?$SPACE+(?=\\p{Lu})"), read = { text, at -> name(text, at, stops = ::isOrdinary) }),
    )

    private fun matches(text: String, goOn: () -> Unit): List<Finding> = RULES.flatMap { rule ->
        goOn()
        rule.pattern.findAll(text).mapNotNull { match ->
            if (!rule.fits(text, match)) return@mapNotNull null
            if (rule.read != null) return@mapNotNull rule.read.invoke(text, match.range.last + 1)?.let { Finding(it.first, it.last + 1, rule.kind, rule.note) }
            val range = match.groups[rule.group]?.range ?: return@mapNotNull null
            var end = range.last + 1
            while (end > range.first && (text[end - 1] in ".,;:)" || text[end - 1].isWhitespace())) end--
            Finding(range.first, end, rule.kind, rule.note)
        }.toList()
    }

    private val NAME_PART = regex("\\p{L}[$LETTER]*(?:['’‘-][$LETTER]+)*")
    private val BEFORE = regex("(?<![$LETTER])($CAPITAL)$SPACE+(?:(?:$SMALL)$SPACE+){0,3}\\z")
    private fun isLetter(sign: Char?) = sign != null && (sign.isLetter() || sign.isSurrogate() || Character.getType(sign).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() || it == Character.ENCLOSING_MARK.toInt() })

    /**
     * All in each of these texts, such as the pages of a document. A name that was found once ("Dear Sarah") is then found
     * everywhere, with the words next to it ("Sarah Connor").
     */
    fun find(texts: List<String>, goOn: () -> Unit = {}): List<List<Finding>> {
        val found = texts.map { matches(it, goOn) }
        val words = mutableSetOf<String>()
        texts.zip(found) { text, list ->
            for (one in list) if (one.kind == Kind.NAME) {
                val name = text.substring(one.start, one.end)
                val parts = NAME_PART.findAll(name).map { it.value }.toList()
                if (parts.size in 2..4) words += name
                words += parts.filter { it.length > 1 && isCapital(it) && it.lowercase() !in COMMON && !GENERAL.matches(it) && !FIELD_WORDS.containsMatchIn(it) }
            }
        }
        // By how each begins, so that a long text needs only one look at each word. Whole names come before parts of them.
        val known = words.sortedWith(compareByDescending<String> { word -> word.any { it.isWhitespace() || it == '\u00a0' } }.thenByDescending { it.length }).groupBy({ word -> word.takeWhile(::isLetter).lowercase() }) { word ->
            Regex(word.split(Regex("[\\s\\u00a0]+")).joinToString("[\\s\\u00a0]+") { Regex.escape(it) } + "(?![$LETTER])", RegexOption.IGNORE_CASE)
        }
        return texts.zip(found) { text, list -> if (known.isEmpty()) list else list + again(text, list, known, goOn) }
    }

    private fun again(text: String, list: List<Finding>, known: Map<String, List<Regex>>, goOn: () -> Unit): List<Finding> {
        val more = mutableListOf<Finding>()
        val names = list.filter { it.kind == Kind.NAME }.groupBy { it.start / 500 }
        var place = 0
        while (place < text.length) {
            if (!isLetter(text[place])) { place++; continue }
            var after = place
            while (isLetter(text.getOrNull(after))) after++
            val match = known[text.substring(place, after).lowercase()]?.firstNotNullOfOrNull { it.matchAt(text, place) }
            // A single word needs its capital: "Grace", not "grace".
            if (match == null || (!isCapital(match.value) && match.value.none { it.isWhitespace() || it == '\u00a0' })) { place = after; continue }
            goOn()
            var start = place
            var end = match.range.last + 1
            if (isCapital(match.value)) end = maxOf(end, name(text, start, stops = ::isOrdinary)?.let { it.last + 1 } ?: 0)
            repeat(3) {
                val from = maxOf(0, start - 60)
                val before = BEFORE.find(text.substring(from, start)) ?: return@repeat
                val word = before.groupValues[1]
                if ((word.length > 1 && isOrdinary(word)) || IS_TITLE.matches(word)) return@repeat
                start = from + before.range.first
            }
            if ((start / 500).let { names[it].orEmpty() + names[it - 1].orEmpty() }.none { it.start <= start && it.end >= end }) more += Finding(start, end, Kind.NAME, "Name (also found elsewhere)")
            place = match.range.last + 1
        }
        return more
    }

    fun find(text: String, goOn: () -> Unit = {}): List<Finding> = merged(find(listOf(text), goOn)[0])

    private val COMMON = (
        "a an the and or but if then so for to of in on at by with from into onto over under about after before " +
            "is are was were be been being am do does did have has had will would can could should may might must shall " +
            "i you he she it we they me him her us them my your his its our their this that these those there here " +
            "not no yes please thank thanks hi hello dear regards best kind sincerely ok okay all any some each every " +
            "invoice bill billed billing card phone email mail ship shipped shipping address call text send sent paid pay payment " +
            "order account number total due date today tomorrow yesterday week month year day time new old next last first " +
            "meeting call note notes see seen let know get got go going went come came make made need needs want wants " +
            "just also very much more most less only even still again once up down out off now soon later via per re fwd"
        ).split(" ").toSet()
    /** Also names, so they can be part of one: "Will Smith", "Theresa May". */
    private val ALSO_NAMES = Regex("will|may|best|day|bill|call|do|an|all|month|order|still|more|just|major|see|long", RegexOption.IGNORE_CASE)
    /** Next to a known name, but not a part of it: "Sarah Please". */
    private fun isOrdinary(word: String) = word == "I" || (word.lowercase() in COMMON && !ALSO_NAMES.matches(word)) || GENERAL.matches(word)

    private val FIRST = listOf(Kind.SECRET, Kind.CARD, Kind.BANK, Kind.ID, Kind.EMAIL, Kind.IP, Kind.BIRTH, Kind.PHONE, Kind.ADDRESS, Kind.NAME)

    /** One for each stretch of text: the more exact kind, then the longer one. Names that overlap become one. */
    fun merged(all: List<Finding>): List<Finding> {
        val kept = TreeMap<Int, Finding>()
        for (one in all.filter { it.end > it.start }.sortedWith(compareBy<Finding> { FIRST.indexOf(it.kind) }.thenByDescending { it.end - it.start }.thenByDescending { it.end })) {
            val other = kept.lowerEntry(one.end)?.value?.takeIf { it.end > one.start }
            if (other == null) { kept[one.start] = one; continue }
            if (other.kind != one.kind || one.kind != Kind.NAME) continue
            // Not over something else that is next to it.
            val start = maxOf(minOf(other.start, one.start), kept.lowerEntry(other.start)?.value?.end ?: 0)
            val end = minOf(maxOf(other.end, one.end), kept.higherKey(other.start) ?: Int.MAX_VALUE)
            kept.remove(other.start)
            kept[start] = other.copy(start = start, end = end)
        }
        return kept.values.toList()
    }

    /** The text with each of these replaced by what it is, or with [hasBlocks] by as many blocks. */
    fun redact(text: String, findings: List<Finding>, hasBlocks: Boolean = false, say: Say = Say.English) = buildString {
        var place = 0
        for (one in findings.sortedBy { it.start }) {
            if (one.end <= place) continue
            append(text, place, maxOf(place, one.start))
            if (hasBlocks) text.substring(maxOf(place, one.start), one.end).codePoints().forEach { appendCodePoint(if (Character.isWhitespace(it)) it else 0x2588) } else append("[${say.of(one.kind.label)}]")
            place = one.end
        }
        append(text, place, text.length)
    }
}
