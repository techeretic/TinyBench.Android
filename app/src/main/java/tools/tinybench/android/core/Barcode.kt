package tools.tinybench.android.core

import androidx.annotation.StringRes
import tools.tinybench.android.R

/** Kinds of barcodes, and the bars for a value. */
enum class Barcode(val title: String, val sample: String, @param:StringRes val hint: Int) {
    CODE128("Code 128", "PRATHAMESH-0042", R.string.hint_code128) {
        override fun encode(value: String) = if (value.isEmpty() || value.any { it.code > 127 }) null else Drawn(code128(value), value)
    },
    EAN13("EAN-13", "5901234123457", R.string.hint_ean13) {
        override fun encode(value: String) = digits(value, 13)?.let { all ->
            val groups = PARITY[all[0].digitToInt()]
            Drawn("101" + all.substring(1, 7).mapIndexed { i, digit -> ean(digit, groups[i]) }.joinToString("") + "01010" + all.drop(7).map { ean(it, 'R') }.joinToString("") + "101", all)
        }
    },
    EAN8("EAN-8", "96385074", R.string.hint_ean8) {
        override fun encode(value: String) = digits(value, 8)?.let { all -> Drawn("101" + all.take(4).map { ean(it, 'L') }.joinToString("") + "01010" + all.drop(4).map { ean(it, 'R') }.joinToString("") + "101", all) }
    },
    UPC("UPC-A", "036000291452", R.string.hint_upc) {
        override fun encode(value: String) = digits(value, 12)?.let { all -> Drawn("101" + all.take(6).map { ean(it, 'L') }.joinToString("") + "01010" + all.drop(6).map { ean(it, 'R') }.joinToString("") + "101", all) }
    },
    CODE39("Code 39", "ABC-1234", R.string.hint_code39) {
        override fun encode(value: String): Drawn? {
            val text = value.uppercase()
            if (text.isEmpty() || text.any { it == '*' || it !in THIRTY_NINE }) return null
            return Drawn("*$text*".map { letter -> bars(THIRTY_NINE.getValue(letter).map { if (it == '1') 3 else 1 }) }.joinToString("0"), text)
        }
    },
    ITF14("ITF-14", "15400141288763", R.string.hint_itf14) {
        override fun encode(value: String) = digits(value, 14)?.let { all ->
            Drawn("1010" + all.chunked(2).joinToString("") { pair -> bars((0..4).flatMap { i -> pair.map { if (ITF[it.digitToInt()][i] == '1') 3 else 1 } }) } + "11101", all)
        }
    },
    CODABAR("Codabar", "A40156B", R.string.hint_codabar) {
        override fun encode(value: String): Drawn? {
            val text = value.uppercase().let { if (Regex("[0-9\\-$:.+/]+").matches(it)) "A${it}A" else it }
            return if (Regex("[A-D][0-9\\-$:.+/]+[A-D]").matches(text)) Drawn(text.map(CODA::getValue).joinToString("0"), text) else null
        }
    },
    MSI("MSI", "1234567", R.string.hint_msi) {
        override fun encode(value: String) = if (value.isEmpty() || value.any { it !in '0'..'9' }) null
            else Drawn("110" + value.map { digit -> (3 downTo 0).joinToString("") { if (digit.digitToInt() shr it and 1 == 1) "110" else "100" } }.joinToString("") + "1001", value)
    };

    /** "1" is a bar and "0" a gap, all as wide as each other. [text] is what stands under it. */
    class Drawn(val bars: String, val text: String)

    /** Null if this kind can't hold the value. */
    abstract fun encode(value: String): Drawn?

    companion object {
        /** From the right, every other digit counts three times. */
        fun checkDigit(digits: String) = (10 - digits.reversed().mapIndexed { i, digit -> digit.digitToInt() * if (i % 2 == 0) 3 else 1 }.sum() % 10) % 10

        /** With the last digit added, or checked if it is there. */
        private fun digits(value: String, count: Int): String? = when {
            value.any { it !in '0'..'9' } -> null
            value.length == count - 1 -> value + checkDigit(value)
            value.length == count && checkDigit(value.dropLast(1)) == value.last().digitToInt() -> value
            else -> null
        }

        /** Bars and gaps in turn, by how wide they are. */
        private fun bars(widths: List<Int>) = widths.mapIndexed { i, width -> (if (i % 2 == 0) "1" else "0").repeat(width) }.joinToString("")
        private fun bars(widths: String) = bars(widths.map { it.digitToInt() })

        private fun ean(digit: Char, group: Char): String {
            val left = EAN[digit.digitToInt()]
            val right = left.map { if (it == '0') '1' else '0' }.joinToString("")
            return when (group) { 'L' -> left; 'G' -> right.reversed(); else -> right }
        }

        /** Two digits fit in one sign of set C, so runs of digits go there. A holds control signs, and B small letters. */
        internal fun code128Values(text: String): List<Int> {
            fun digitsAt(at: Int) = text.drop(at).takeWhile { it in '0'..'9' }.length
            /** What is needed first from here: control signs or small letters. */
            fun wantsA(at: Int) = text.drop(at).firstOrNull { it.code < 32 || it.code >= 96 }?.let { it.code < 32 } ?: false
            val values = mutableListOf<Int>()
            var at = 0
            var set = if (digitsAt(0).let { it >= 4 || (it == 2 && text.length == 2) }) 'C' else if (wantsA(0)) 'A' else 'B'
            values += when (set) { 'A' -> 103; 'B' -> 104; else -> 105 }
            while (at < text.length) {
                val digits = digitsAt(at)
                if (set == 'C') {
                    if (digits >= 2) { values += text.substring(at, at + 2).toInt(); at += 2 }
                    else { set = if (!text.drop(at).takeWhile { it.code >= 32 || text[at].code < 32 }.any { it.code >= 96 }) 'A' else 'B'; values += if (set == 'A') 101 else 100 }
                    continue
                }
                // Worth it for six digits, or four at the end.
                if (digits % 2 == 0 && (digits >= 6 || (digits >= 4 && at + digits == text.length))) { set = 'C'; values += 99; continue }
                val code = text[at].code
                if (set == 'B' && code < 32) { set = 'A'; values += 101 } else if (set == 'A' && code >= 96) { set = 'B'; values += 100 }
                values += if (code < 32) code + 64 else code - 32
                at++
            }
            return values
        }

        private fun code128(text: String): String {
            val values = code128Values(text)
            val check = values.mapIndexed { i, value -> value * maxOf(1, i) }.sum() % 103
            return (values + check + 106).joinToString("") { bars(ONE_TWO_EIGHT[it]) }
        }

        internal val ONE_TWO_EIGHT = (
            "212222 222122 222221 121223 121322 131222 122213 122312 132212 221213 221312 231212 112232 122132 122231 113222 123122 123221 223211 221132 221231 213212 223112 312131 311222 321122 321221 " +
                "312212 322112 322211 212123 212321 232121 111323 131123 131321 112313 132113 132311 211313 231113 231311 112133 112331 132131 113123 113321 133121 313121 211331 231131 213113 213311 213131 " +
                "311123 311321 331121 312113 312311 332111 314111 221411 431111 111224 111422 121124 121421 141122 141221 112214 112412 122114 122411 142112 142211 241211 221114 413111 241112 134111 111242 " +
                "121142 121241 114212 124112 124211 411212 421112 421211 212141 214121 412121 111143 111341 131141 114113 114311 411113 411311 113141 114131 311141 411131 211412 211214 211232 2331112"
            ).split(" ")
        private val EAN = "0001101 0011001 0010011 0111101 0100011 0110001 0101111 0111011 0110111 0001011".split(" ")
        private val PARITY = "LLLLLL LLGLGG LLGGLG LLGGGL LGLLGG LGGLLG LGGGLL LGLGLG LGLGGL LGGLGL".split(" ")
        private val ITF = "00110 10001 01001 11000 00101 10100 01100 00011 10010 01010".split(" ")
        internal val THIRTY_NINE = (
            "0:000110100 1:100100001 2:001100001 3:101100000 4:000110001 5:100110000 6:001110000 7:000100101 8:100100100 9:001100100 A:100001001 B:001001001 C:101001000 D:000011001 E:100011000 F:001011000 " +
                "G:000001101 H:100001100 I:001001100 J:000011100 K:100000011 L:001000011 M:101000010 N:000010011 O:100010010 P:001010010 Q:000000111 R:100000110 S:001000110 T:000010110 U:110000001 V:011000001 " +
                "W:111000000 X:010010001 Y:110010000 Z:011010000 -:010000101 .:110000100 *:010010100 $:010101000 /:010100010 +:010001010 %:000101010"
            ).split(" ").associate { it[0] to it.drop(2) } + (' ' to "011000100")
        private val CODA = (
            "0=101010011 1=101011001 2=101001011 3=110010101 4=101101001 5=110101001 6=100101011 7=100101101 8=100110101 9=110100101 -=101001101 $=101100101 :=1101011011 /=1101101011 .=1101101101 +=1011011011 " +
                "A=1011001001 B=1001001011 C=1010010011 D=1010011001"
            ).split(" ").associate { it[0] to it.drop(2) }
    }
}
