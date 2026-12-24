package tools.tinybench.android.core.data

/** Who may do what with a file, as chmod writes it. */
@JvmInline
value class FileMode(val bits: Int) {
    /** [who] is 0 for the owner, 1 for the group and 2 for others. [what] is 4 to read, 2 to write and 1 to run. */
    fun has(who: Int, what: Int) = bits shr (6 - 3 * who) and what != 0
    fun toggled(who: Int, what: Int) = FileMode(bits xor (what shl (6 - 3 * who)))
    /** 4 is setuid, 2 is setgid and 1 is sticky. */
    fun hasSpecial(what: Int) = bits shr 9 and what != 0
    fun toggledSpecial(what: Int) = FileMode(bits xor (what shl 9))
    fun digit(who: Int) = bits shr (6 - 3 * who) and 7

    val octal get() = (if (bits > 511) "${bits shr 9}" else "") + (0..2).joinToString("") { "${digit(it)}" }
    val symbolic get() = (0..2).joinToString("") { who ->
        val runs = has(who, 1)
        val last = if (hasSpecial(4 shr who)) { if (who == 2) (if (runs) 't' else 'T') else if (runs) 's' else 'S' } else if (runs) 'x' else '-'
        "${if (has(who, 4)) 'r' else '-'}${if (has(who, 2)) 'w' else '-'}$last"
    }

    companion object {
        fun read(text: String): FileMode? {
            val plain = text.trim()
            if (Regex("[0-7]{3,4}").matches(plain)) return FileMode(plain.toInt(8))
            val signs = if (plain.length == 10 && plain[0] in "-dlbcps") plain.drop(1) else plain
            if (!Regex("[r-][w-][xsS-][r-][w-][xsS-][r-][w-][xtT-]").matches(signs)) return null
            var bits = 0
            for (who in 0..2) {
                val part = signs.substring(who * 3, who * 3 + 3)
                bits = bits shl 3 or (if (part[0] == 'r') 4 else 0) or (if (part[1] == 'w') 2 else 0) or (if (part[2] in "xst") 1 else 0)
            }
            for (who in 0..2) if (signs[who * 3 + 2] in "sStT") bits = bits or ((4 shr who) shl 9)
            return FileMode(bits)
        }
    }
}
