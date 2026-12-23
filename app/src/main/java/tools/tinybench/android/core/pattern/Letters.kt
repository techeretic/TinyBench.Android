package tools.tinybench.android.core.pattern

/** Characters by the rules of JavaScript, which the website's patterns follow. */
internal object Letters {
    /** The one that stands for a letter in all its cases. */
    fun fold(point: Int): Int = when {
        point < 128 -> if (point in 65..90) point + 32 else point
        // Turkish letters whose other case is a plain "i" don't match it.
        point == 0x130 || point == 0x131 -> point
        else -> Character.toLowerCase(Character.toUpperCase(point))
    }

    /** All letters that are the same as another one, by the one that stands for them. */
    val families: Map<Int, IntArray> by lazy {
        val found = HashMap<Int, MutableList<Int>>()
        for (point in 0..0x1FFFF) {
            val folded = fold(point)
            if (folded != point) found.getOrPut(folded) { mutableListOf(folded) } += point
        }
        found.mapValues { it.value.toIntArray() }
    }

    fun isLineEnd(point: Int) = point == 10 || point == 13 || point == 0x2028 || point == 0x2029
    fun isWord(point: Int) = point in 97..122 || point in 65..90 || point in 48..57 || point == 95
    fun isSpace(point: Int) = point in 9..13 || point == 32 || point == 0xA0 || point == 0xFEFF || isLineEnd(point) ||
        (point > 0x1000 && Character.getType(point) == Character.SPACE_SEPARATOR.toInt())

    fun startsName(point: Int) = point == 36 || point == 95 || Character.isUnicodeIdentifierStart(point)
    fun isInName(point: Int) = point == 36 || point == 0x200C || point == 0x200D || (Character.isUnicodeIdentifierPart(point) && !Character.isIdentifierIgnorable(point))

    private val kinds = mapOf(
        "Lu" to 1, "Ll" to 2, "Lt" to 3, "Lm" to 4, "Lo" to 5, "Mn" to 6, "Me" to 7, "Mc" to 8, "Nd" to 9, "Nl" to 10, "No" to 11, "Zs" to 12, "Zl" to 13,
        "Zp" to 14, "Cc" to 15, "Cf" to 16, "Co" to 18, "Cs" to 19, "Pd" to 20, "Ps" to 21, "Pe" to 22, "Pc" to 23, "Po" to 24, "Sm" to 25, "Sc" to 26, "Sk" to 27,
        "So" to 28, "Pi" to 29, "Pf" to 30, "Cn" to 0,
    )
    private val long = mapOf(
        "Letter" to "L", "Lowercase_Letter" to "Ll", "Uppercase_Letter" to "Lu", "Titlecase_Letter" to "Lt", "Cased_Letter" to "LC", "Modifier_Letter" to "Lm",
        "Other_Letter" to "Lo", "Mark" to "M", "Combining_Mark" to "M", "Nonspacing_Mark" to "Mn", "Spacing_Mark" to "Mc", "Enclosing_Mark" to "Me",
        "Number" to "N", "Decimal_Number" to "Nd", "digit" to "Nd", "Letter_Number" to "Nl", "Other_Number" to "No", "Punctuation" to "P", "punct" to "P",
        "Connector_Punctuation" to "Pc", "Dash_Punctuation" to "Pd", "Open_Punctuation" to "Ps", "Close_Punctuation" to "Pe", "Initial_Punctuation" to "Pi",
        "Final_Punctuation" to "Pf", "Other_Punctuation" to "Po", "Symbol" to "S", "Math_Symbol" to "Sm", "Currency_Symbol" to "Sc", "Modifier_Symbol" to "Sk",
        "Other_Symbol" to "So", "Separator" to "Z", "Space_Separator" to "Zs", "Line_Separator" to "Zl", "Paragraph_Separator" to "Zp", "Other" to "C",
        "Control" to "Cc", "cntrl" to "Cc", "Format" to "Cf", "Surrogate" to "Cs", "Private_Use" to "Co", "Unassigned" to "Cn",
    )

    /** What is between the brackets of \p{…}. Null if there is no such kind. */
    fun property(name: String): ((Int) -> Boolean)? {
        val value = name.substringAfter('=', "")
        if ('=' in name) return when (name.substringBefore('=')) {
            "General_Category", "gc" -> category(value)
            "Script", "sc", "Script_Extensions", "scx" -> script(value)
            else -> null
        }
        return when (name) {
            "Any" -> { _ -> true }
            "ASCII" -> { point -> point < 128 }
            "Assigned" -> { point -> Character.isDefined(point) }
            "Alphabetic", "Alpha" -> Character::isAlphabetic
            "Lowercase", "Lower" -> Character::isLowerCase
            "Uppercase", "Upper" -> Character::isUpperCase
            "White_Space", "space" -> { point -> (isSpace(point) && point != 0xFEFF) || point == 0x85 }
            "ID_Start", "IDS", "XID_Start", "XIDS" -> Character::isUnicodeIdentifierStart
            "ID_Continue", "IDC", "XID_Continue", "XIDC" -> { point -> Character.isUnicodeIdentifierPart(point) && !Character.isIdentifierIgnorable(point) }
            "Ideographic", "Ideo" -> Character::isIdeographic
            "ASCII_Hex_Digit", "AHex" -> { point -> point < 128 && Character.digit(point, 16) >= 0 }
            "Hex_Digit", "Hex" -> { point -> Character.digit(point, 16) >= 0 }
            "Emoji", "Emoji_Presentation", "EPres", "Extended_Pictographic", "ExtPict" -> emoji(name)
            else -> category(name)
        }
    }

    private fun category(name: String): ((Int) -> Boolean)? {
        val short = long[name] ?: name
        if (short == "LC") return { Character.getType(it) in 1..3 }
        kinds[short]?.let { kind -> return { Character.getType(it) == kind } }
        if (short.length != 1) return null
        val some = kinds.filterKeys { it[0] == short[0] }.values.toSet()
        return if (some.isEmpty()) null else { point -> Character.getType(point) in some }
    }

    private fun script(name: String): ((Int) -> Boolean)? {
        val script = runCatching { Character.UnicodeScript.forName(name) }.getOrNull() ?: return null
        return { Character.UnicodeScript.of(it) == script }
    }

    /** Close to the real list, which isn't in every version of Android that the app runs on. */
    private fun emoji(name: String): (Int) -> Boolean = { point ->
        val isPicture = point in 0x1F300..0x1F64F || point in 0x1F680..0x1F6FF || point in 0x1F900..0x1F9FF || point in 0x1FA70..0x1FAFF || point in 0x1F7E0..0x1F7EB ||
            point == 0x1F004 || point == 0x1F0CF || point == 0x1F18E || point in 0x1F191..0x1F19A
        when {
            isPicture -> true
            name.startsWith("Emoji_P") || name == "EPres" -> point in 0x1F1E6..0x1F1FF || point in shown
            name == "Emoji" && (point in 48..57 || point == 35 || point == 42 || point in 0x1F1E6..0x1F1FF) -> true
            else -> point in shown || point == 0xA9 || point == 0xAE || point == 0x203C || point == 0x2049 || point == 0x2122 || point == 0x2139 || point in 0x2194..0x2199 ||
                point in 0x2600..0x2604 || point in 0x2620..0x2623 || point in 0x2639..0x263A || point in 0x2660..0x2668 || point in 0x2692..0x2697 || point in 0x2702..0x27BF && point != 0x2713
        }
    }
    private val shown = setOf(
        0x231A, 0x231B, 0x23E9, 0x23EA, 0x23EB, 0x23EC, 0x23F0, 0x23F3, 0x25FD, 0x25FE, 0x2614, 0x2615, 0x2648, 0x2649, 0x264A, 0x264B, 0x264C, 0x264D, 0x264E, 0x264F, 0x2650,
        0x2651, 0x2652, 0x2653, 0x267F, 0x2693, 0x26A1, 0x26AA, 0x26AB, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26CE, 0x26D4, 0x26EA, 0x26F2, 0x26F3, 0x26F5, 0x26FA, 0x26FD, 0x2705,
        0x270A, 0x270B, 0x2728, 0x274C, 0x274E, 0x2753, 0x2754, 0x2755, 0x2757, 0x2795, 0x2796, 0x2797, 0x27B0, 0x27BF, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55,
    )
}

/** Some characters. */
internal class CharSet(private val ranges: IntArray, private val kinds: List<(Int) -> Boolean>, private val isInverted: Boolean, private val ignoresCase: Boolean) {
    // Most text is plain, so the answers for that are worked out once.
    private val plain = BooleanArray(128) { find(it) }

    operator fun contains(point: Int) = if (point < 128) plain[point] else find(point)

    private fun find(point: Int): Boolean {
        val isIn = has(point) || (ignoresCase && Letters.families[Letters.fold(point)]?.any(::has) == true)
        return isIn != isInverted
    }

    private fun has(point: Int): Boolean {
        for (index in ranges.indices step 2) if (point >= ranges[index] && point <= ranges[index + 1]) return true
        return kinds.any { it(point) }
    }
}
