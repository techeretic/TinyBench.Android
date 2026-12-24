package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.Barcode
import tools.tinybench.android.core.QrCode

class CodesTest {
    /** The example in the standard: "01234567" in a code of the first size. */
    @Test fun addsTheCorrectionOfTheStandard() {
        val data = intArrayOf(0x10, 0x20, 0x0C, 0x56, 0x61, 0x80, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11)
        val end = intArrayOf(0xA5, 0x24, 0xD4, 0xC1, 0xED, 0x36, 0xC7, 0x87, 0x2C, 0x55)
        assertEquals((data + end).toList(), QrCode.withCorrection(data, 1, QrCode.Level.M).toList())
        assertEquals((data + end).toList(), read(QrCode.of("01234567")).first.toList())
    }

    /** Reads a code again, on its own terms: only where things are is taken from the standard. */
    private fun read(code: QrCode): Pair<IntArray, String?> {
        val size = code.size
        val format = (0..14).fold(0) { bits, i -> bits or ((if (when { i < 6 -> code[8, i]; i == 6 -> code[8, 7]; i == 7 -> code[8, 8]; i == 8 -> code[7, 8]; else -> code[14 - i, 8] }) 1 else 0) shl i) } xor 0x5412
        val second = (0..14).fold(0) { bits, i -> bits or ((if (if (i < 8) code[size - 1 - i, 8] else code[8, size - 15 + i]) 1 else 0) shl i) } xor 0x5412
        assertEquals(format, second)
        val mask = format shr 10 and 7
        assertEquals(code.mask, mask)
        assertEquals(listOf(QrCode.Level.M, QrCode.Level.L, QrCode.Level.H, QrCode.Level.Q)[format shr 13], code.level)
        val count = code.version / 7 + 2
        val step = if (code.version == 32) 26 else (code.version * 4 + count * 2 + 1) / (count * 2 - 2) * 2
        val centers = if (code.version == 1) emptyList() else listOf(6) + (0 until count - 1).map { size - 7 - it * step }
        fun isData(x: Int, y: Int): Boolean {
            if (x == 6 || y == 6 || (x < 9 && y < 9) || (x < 9 && y >= size - 8) || (x >= size - 8 && y < 9)) return false
            if (code.version >= 7 && ((x < 6 && y >= size - 11) || (y < 6 && x >= size - 11))) return false
            return centers.none { cx -> centers.any { cy -> !(cx == 6 && cy == 6) && !(cx == 6 && cy == size - 7) && !(cx == size - 7 && cy == 6) && x in cx - 2..cx + 2 && y in cy - 2..cy + 2 } }
        }
        val bits = mutableListOf<Boolean>()
        var right = size - 1; var isUp = true
        while (right > 0) {
            if (right == 6) right--
            for (y in if (isUp) size - 1 downTo 0 else 0 until size) for (x in listOf(right, right - 1)) if (isData(x, y)) {
                val flips = listOf((x + y) % 2, y % 2, x % 3, (x + y) % 3, (x / 3 + y / 2) % 2, x * y % 2 + x * y % 3, (x * y % 2 + x * y % 3) % 2, ((x + y) % 2 + x * y % 3) % 2)[mask] == 0
                bits += code[x, y] != flips
            }
            isUp = !isUp; right -= 2
        }
        val bytes = IntArray(bits.size / 8) { at -> (0..7).fold(0) { byte, i -> byte * 2 + if (bits[at * 8 + i]) 1 else 0 } }
        // One block: the text is there as it is.
        val text = if (bytes[0] shr 4 != 4 || code.version > 2) null else {
            val length = (bytes[0] and 15 shl 4) or (bytes[1] shr 4)
            ByteArray(length) { ((bytes[it + 1] and 15 shl 4) or (bytes[it + 2] shr 4)).toByte() }.decodeToString()
        }
        return bytes to text
    }

    @Test fun canBeReadAgain() {
        for (text in listOf("https://tinybench.tools", "Grüße 👋", "a")) for (mask in 0..7) assertEquals(text, read(QrCode.of(text, QrCode.Level.L, mask)).second)
        // Each place for data is used, whatever the size.
        for (length in listOf(10, 100, 200, 500, 900, 1500, 2300)) for (level in QrCode.Level.entries) if (length < 1200 || level.ordinal < 2) {
            val code = QrCode.of("x".repeat(length), level)
            assertTrue(read(code).first.size == total(code.version))
        }
    }

    /** From the table in the standard. */
    private fun total(version: Int) = mapOf(1 to 26, 2 to 44, 3 to 70, 4 to 100, 5 to 134, 6 to 172, 7 to 196, 8 to 242, 9 to 292, 10 to 346, 40 to 3706)[version] ?: QrCode.total(version)

    @Test fun picksTheSmallestThatFits() {
        fun version(text: String, level: QrCode.Level) = QrCode.of(text, level).version
        // The most of each kind that the first and the last size hold.
        for ((level, most) in listOf(QrCode.Level.L to listOf(41, 25, 17, 7089, 4296, 2953), QrCode.Level.M to listOf(34, 20, 14, 5596, 3391, 2331), QrCode.Level.Q to listOf(27, 16, 11, 3993, 2420, 1663), QrCode.Level.H to listOf(17, 10, 7, 3057, 1852, 1273))) {
            for ((place, letter) in listOf("7", "A", "a").withIndex()) {
                assertEquals(1, version(letter.repeat(most[place]), level))
                assertEquals(2, version(letter.repeat(most[place] + 1), level))
                assertEquals(40, version(letter.repeat(most[place + 3]), level))
                assertThrows(QrCode.TooLong::class.java) { QrCode.of(letter.repeat(most[place + 3] + 1), level) }
            }
        }
    }

    @Test fun writesNetworks() {
        assertEquals("WIFI:T:WPA;S:My \\\"Net\\\"\\;;P:a\\:b\\\\c;H:true;;", QrCode.wifi("My \"Net\";", "WPA", "a:b\\c", true))
        assertEquals("WIFI:T:nopass;S:Guest;;", QrCode.wifi("Guest", "nopass", "x", false))
    }

    @Test fun drawsAsSvg() {
        val code = QrCode.of("TinyBench")
        val svg = code.svg(0x112233, 0xFFFFFF)
        val dark = Regex("M(\\d+) (\\d+)h(\\d+)v1").findAll(svg.substringAfter("#112233")).sumOf { it.groupValues[3].toInt() }
        assertEquals((0 until code.size).sumOf { y -> (0 until code.size).count { x -> code[x, y] } }, dark)
        assertTrue(svg, svg.contains("viewBox=\"0 0 ${code.size + 4} ${code.size + 4}\""))
    }

    @Test fun barcodeSignsAreSound() {
        assertEquals(107, Barcode.ONE_TWO_EIGHT.toSet().size)
        for (sign in Barcode.ONE_TWO_EIGHT.dropLast(1)) assertEquals(11, sign.sumOf { it.digitToInt() })
        // The bars of each sign add up to an even width.
        for (sign in Barcode.ONE_TWO_EIGHT.dropLast(1)) assertEquals(0, sign.filterIndexed { i, _ -> i % 2 == 0 }.sumOf { it.digitToInt() } % 2)
        assertEquals(44, Barcode.THIRTY_NINE.values.toSet().size)
        for (sign in Barcode.THIRTY_NINE.values) assertEquals(3, sign.count { it == '1' })
    }

    @Test fun drawsBarcodes() {
        fun bars(kind: Barcode, value: String) = kind.encode(value)?.bars
        assertEquals("10100010110100111011001100100110111101001110101010110011011011001000010101110010011101000100101", bars(Barcode.EAN13, "5901234123457"))
        assertEquals(bars(Barcode.EAN13, "5901234123457"), bars(Barcode.EAN13, "590123412345"))
        assertEquals("1010001011010111101111010110111010101001110111001010001001011100101", bars(Barcode.EAN8, "96385074"))
        // UPC-A is EAN-13 with a zero in front.
        assertEquals(bars(Barcode.EAN13, "0036000291452"), bars(Barcode.UPC, "036000291452"))
        for (kind in Barcode.entries) assertTrue(kind.title, kind.encode(kind.sample) != null)
        for ((kind, value) in listOf(Barcode.EAN13 to "5901234123456", Barcode.EAN13 to "59", Barcode.UPC to "03600029145X", Barcode.CODE128 to "CAFÉ", Barcode.CODE39 to "a_b", Barcode.CODABAR to "A12", Barcode.MSI to "12a", Barcode.ITF14 to "1", Barcode.CODE128 to "")) assertNull("$kind $value", kind.encode(value))
        assertEquals("ABC-1234", Barcode.CODE39.encode("abc-1234")!!.text)
        assertEquals("A123A", Barcode.CODABAR.encode("123")!!.text)
        assertEquals("110" + "100100100110" + "100100110100" + "1001", bars(Barcode.MSI, "12"))
    }

    @Test fun switchesSetsOfCode128() {
        assertEquals(listOf(104, 40, 73), Barcode.code128Values("Hi"))
        assertEquals(listOf(105, 12, 34), Barcode.code128Values("1234"))
        assertEquals(listOf(104, 33, 34, 99, 12, 34, 56), Barcode.code128Values("AB123456"))
        assertEquals(listOf(105, 12, 34, 101, 33), Barcode.code128Values("1234A"))
        assertEquals(listOf(104, 65, 101, 73, 100, 66), Barcode.code128Values("a\tb"))
        assertEquals(listOf(105, 12, 34, 101, 21), Barcode.code128Values("12345"))
    }

    /** As the website makes them, with the libraries qrcode 1.5.4 and jsbarcode 3.12.3, on 2026-12-23. */
    @Test fun isTheSameAsOnTheWebsite() {
        class Known(val text: String, val level: QrCode.Level, val size: Int, val mask: Int, val hash: Int)
        for (known in listOf(
            Known("01234567", QrCode.Level.M, 21, 0, 1785015712), Known("HELLO WORLD", QrCode.Level.Q, 21, 6, 1029534556), Known("https://tinybench.tools", QrCode.Level.M, 25, 5, 1315979293),
            Known("https://tinybench.tools", QrCode.Level.H, 29, 6, 1246903554), Known("Grüße 👋 aus Köln", QrCode.Level.L, 25, 0, -994021952), Known("x".repeat(150), QrCode.Level.M, 49, 2, -1328616956),
            Known("x".repeat(400), QrCode.Level.Q, 93, 0, 1633183978), Known("7".repeat(900), QrCode.Level.M, 77, 2, -1581841860), Known("x".repeat(1500), QrCode.Level.L, 129, 0, 1004845040),
            Known("ABC-".repeat(300), QrCode.Level.H, 145, 2, -2089162217), Known("x".repeat(2300), QrCode.Level.M, 177, 0, -236290750),
        )) {
            val code = QrCode.of(known.text, known.level, known.mask)
            var hash = 0
            for (y in 0 until code.size) for (x in 0 until code.size) hash = hash * 31 + if (code[x, y]) 1 else 0
            assertEquals("${known.text.take(20)} ${known.level}", known.size to known.hash, code.size to hash)
        }
        for ((kind, value, bars) in listOf(
            Triple(Barcode.CODE128, "PRATHAMESH-0042", "110100100001110111011011000101110101000110001101110001011000101000101000110001011101100010001101000110111010001100010100010011011100101110111101101100110010110111000110010011101100011101011"),
            Triple(Barcode.CODE128, "AB123456cd", "11010010000101000110001000101100010111011110101100111001000101100011100010110101111011101000010110010000100110110010011101100011101011"),
            Triple(Barcode.CODE128, "1234567", "110100111001011001110010001011000111000101101110101111011101101110111011101101100011101011"),
            Triple(Barcode.CODE128, "12345678", "1101001110010110011100100010110001110001011011000010100100011101101100011101011"),
            Triple(Barcode.CODE128, "x1234", "1101001000011110010010101110111101011001110010001011000100011101101100011101011"),
            Triple(Barcode.CODE128, "12", "1101001110010110011100100110011101100011101011"),
            Triple(Barcode.EAN13, "4006381333931", "10100011010100111010111101111010001001011001101010100001010000101000010111010010000101100110101"),
            Triple(Barcode.EAN8, "96385074", "1010001011010111101111010110111010101001110111001010001001011100101"),
            Triple(Barcode.UPC, "036000291452", "10100011010111101010111100011010001101000110101010110110011101001100110101110010011101101100101"),
            Triple(Barcode.CODE39, "ABC-1234", "100010111011101011101010001011101011101000101110111011101000101010001010111011101110100010101110101110001010111011101110001010101010001110101110100010111011101"),
            Triple(Barcode.CODE39, "Q $/+%.9", "100010111011101010101011100011101000111010111010100010001000101010001000101000101000101000100010101000100010001011100010101110101011100010111010100010111011101"),
            Triple(Barcode.ITF14, "15400141288763", "101011100010100010111010101110001000111010001011101110100010001011101011100010001110101000111011101010111000100010001110001110101011101"),
            Triple(Barcode.CODABAR, "A40156B", "10110010010101101001010101001101010110010110101001010010101101001001011"),
            Triple(Barcode.CODABAR, "12-$:/.+", "101100100101010110010101001011010100110101011001010110101101101101101011011011011010101101101101011001001"),
            Triple(Barcode.MSI, "1234567", "1101001001001101001001101001001001101101001101001001001101001101001101101001001101101101001"),
        )) assertEquals("$kind $value", bars, kind.encode(value)?.bars)
    }
}
