package tools.tinybench.android

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.data.Cron
import tools.tinybench.android.core.data.FileMode
import tools.tinybench.android.core.data.LineChanges
import tools.tinybench.android.core.data.Moment
import tools.tinybench.android.core.data.Radix
import tools.tinybench.android.core.data.Subnet
import tools.tinybench.android.core.data.TextCodes
import tools.tinybench.android.core.data.TextCodes.Scope
import tools.tinybench.android.core.data.Token
import tools.tinybench.android.core.data.Uuids

/** The website's cases for its developer tools, and some more. */
class DeveloperTest {
    @Test fun base64() {
        assertEquals("SGVsbG8sIHdvcmxkISDwn5GL", TextCodes.toBase64("Hello, world! 👋"))
        assertEquals("Hello, world! 👋", TextCodes.ofBase64("SGVsbG8sIHdvcmxk\n ISDwn5GL"))
        assertEquals("Pz8-Pw", TextCodes.toBase64("??>?", forUrl = true))
        assertEquals("??>?", TextCodes.ofBase64("Pz8-Pw"))
        assertEquals("??>?", TextCodes.ofBase64("Pz8+Pw=="))
        assertEquals("", TextCodes.ofBase64(""))
        for (bad in listOf("a", "SGVsbG8*", "ab=cd")) assertThrows(bad, TextCodes.NotCode::class.java) { TextCodes.ofBase64(bad) }
        assertThrows(TextCodes.NotText::class.java) { TextCodes.ofBase64("/9j/") }
    }

    @Test fun addresses() {
        assertEquals("caf%C3%A9%20%2B%2F%3F%23", TextCodes.toAddress("café +/?#"))
        assertEquals("café +/?#", TextCodes.ofAddress("caf%C3%A9%20%2B%2F%3F%23"))
        assertEquals("https%3A%2F%2Fexample.com%2F%25ZZ", TextCodes.toAddress("https://example.com/%ZZ"))
        assertEquals("https://a.b/%C3%A9?q=1&r=a%20b#x", TextCodes.toAddress("https://a.b/é?q=1&r=a b#x", isWhole = true))
        assertEquals("a b", TextCodes.ofAddress("a+b"))
        for (bad in listOf("%ZZ", "%4", "%", "%FF")) assertThrows(bad, TextCodes.NotCode::class.java) { TextCodes.ofAddress(bad) }
        assertEquals("/%ZZ", TextCodes.address("https://example.com/%ZZ")!!.path)
        val all = TextCodes.address(" HTTPS://me@Example.com:443/caf%C3%A9?q=fish+%26+chips&empty&bad=%Z#menu ")!!
        assertEquals(listOf("https:", "example.com", "/café", "#menu"), listOf(all.scheme, all.host, all.path, all.fragment))
        assertEquals(listOf("q" to "fish & chips", "empty" to "", "bad" to "%Z"), all.query)
        assertNull(TextCodes.address("just words"))
        assertNull(TextCodes.address("https:///x"))
    }

    @Test fun entities() {
        val text = "<p class=\"note\">Fish & chips — “£4.50” © 2026 😀</p>"
        assertEquals("&lt;p class=&quot;note&quot;&gt;Fish &amp; chips — “£4.50” © 2026 😀&lt;/p&gt;", TextCodes.toEntities(text, Scope.NEEDED, true))
        assertEquals("&lt;p class=&quot;note&quot;&gt;Fish &amp; chips &mdash; &ldquo;&pound;4.50&rdquo; &copy; 2026 &#x1F600;&lt;/p&gt;", TextCodes.toEntities(text, Scope.NOT_ASCII, true))
        assertEquals("&#233;&#x2014;", TextCodes.toEntities("é—", Scope.NOT_ASCII, false))
        assertEquals("a &#61; b&#33;", TextCodes.toEntities("a = b!", Scope.ALL_SIGNS, true))
        for (scope in Scope.entries) for (names in listOf(true, false)) assertEquals(text, TextCodes.ofEntities(TextCodes.toEntities(text, scope, names)))
        assertEquals("é ∳ < & € ½ &unknown; &", TextCodes.ofEntities("&eacute; &CounterClockwiseContourIntegral; &lt &#38; &#128; &frac12 &unknown; &"))
        assertEquals("�©2026 &mdash x", TextCodes.ofEntities("&#0;&copy2026 &mdash x"))
    }

    @Test fun tokens() {
        val token = Token.read("Bearer " + Token.SAMPLE)
        assertEquals("HS256", token.algorithm)
        assertEquals("Jane Doe", token.payload["name"]?.text)
        assertEquals(1700000000L, token.time("iat"))
        assertTrue(token.isFrom(Token.SAMPLE_SECRET))
        assertFalse(token.isFrom("another"))
        // One letter of what it says is another one.
        assertFalse(Token.read(Token.SAMPLE.replace("eyJzdWIiOiIx", "eyJzdWIiOiIy")).isFrom(Token.SAMPLE_SECRET))
        val open = Token.read(TextCodes.toBase64("{\"alg\":\"none\"}", true) + "." + TextCodes.toBase64("{}", true) + ".")
        assertFalse(open.isSigned)
        assertFalse(open.isFrom(""))
        assertTrue(assertThrows(Token.Unreadable::class.java) { Token.read("abc") }.isIncomplete)
        assertFalse(assertThrows(Token.Unreadable::class.java) { Token.read("abc.def.ghi") }.isIncomplete)
    }

    @Test fun uuids() {
        val some = Uuids.make(1000, false)
        assertEquals(1000, some.toSet().size)
        assertTrue(some.all { Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(it) })
        val ordered = Uuids.make(50, true, 1700000000123)
        assertTrue(ordered.all { Regex("018bcfe5-687b-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}").matches(it) })
        assertEquals(ordered.sorted(), ordered)
    }

    @Test fun moments() {
        val zone = ZoneId.of("America/New_York")
        fun at(text: String) = Moment.read(text, zone).at.toString()
        assertEquals("2023-11-14T22:13:20Z", at("1700000000"))
        assertEquals("2023-11-14T22:13:20.123Z", at("1700000000123"))
        assertEquals("2023-11-14T22:13:20.123456Z", at("1700000000123456"))
        assertEquals("2023-11-14T22:13:20.123456789Z", at("1700000000123456789"))
        assertEquals("2023-11-14T22:13:20.500Z", at("1700000000.5"))
        assertEquals("1969-12-31T23:59:59Z", at("-1"))
        assertEquals(1709208000, Moment.read("2024-02-29T12:00:00Z").at.epochSecond)
        assertEquals("2024-02-29T00:00:00Z", at("2024-02-29"))
        for (same in listOf("2026-12-03 14:30", "2026-12-03T14:30:00-05:00", "Dec 3, 2026 2:30 PM", "Dec 3, 2026, 2:30 PM", "december 3, 2026 14:30", "3 Dec 2026 14:30", "12/3/2026 2:30pm", "2026/12/3 14:30:00", "Thu, 03 Dec 2026 19:30:00 GMT", "Thu, 03 Dec 2026 14:30:00 -0500", "2026-12-03 19:30 UTC"))
            assertEquals(same, "2026-12-03T19:30:00Z", at(same))
        assertEquals("2026-12-03T05:00:00Z", at("Dec 3, 2026"))
        assertEquals(Moment.Unit.MILLISECONDS, Moment.read("1700000000123").unit)
        for (bad in listOf("soon", "2026-02-30", "2026-13-01 10:00", "2026-12-03 25:00", "Dec 3")) assertFalse(bad, assertThrows(bad, Moment.Problem::class.java) { Moment.read(bad) }.isTooFar)
        assertTrue(assertThrows(Moment.Problem::class.java) { Moment.read("9".repeat(40)) }.isTooFar)
    }

    @Test fun subnets() {
        val net = Subnet.read("192.168.10.37/22")
        assertEquals(listOf("192.168.8.0/22", "255.255.252.0", "0.0.3.255", "192.168.11.255"), listOf(net.written, Subnet.write(net.mask), Subnet.write(net.wildcard), Subnet.write(net.broadcast!!)))
        assertEquals(1022, net.hosts)
        assertEquals("192.168.8.1" to "192.168.11.254", Subnet.write(net.firstHost) to Subnet.write(net.lastHost))
        assertEquals(Subnet.Use.PRIVATE, net.use)
        assertEquals("11000000.10101000.00001010.00100101", Subnet.bits(net.address))
        assertEquals(listOf("192.168.8.0/24", "192.168.9.0/24", "192.168.10.0/24", "192.168.11.0/24"), net.split(24).map { it.written }.toList())
        assertEquals("10.0.0.0/16", Subnet.read("10.0.0.1 255.255.0.0").written)
        assertEquals("10.0.0.0/16", Subnet.read("10.0.0.1/255.255.0.0").written)
        assertEquals("10.0.0.0/24", Subnet.read("10.0.0.1").written)
        assertEquals("0.0.0.0/0", Subnet.read("8.8.8.8/0").written)
        assertEquals("255.255.255.255", Subnet.write(Subnet.read("8.8.8.8/0").broadcast!!))
        assertEquals(listOf(2L, null), Subnet.read("10.0.0.0/31").let { listOf(it.hosts, it.broadcast) })
        assertEquals(1L, Subnet.read("10.0.0.7/32").hosts)
        fun kind(text: String) = assertThrows(text, Subnet.Problem::class.java) { Subnet.read(text) }.kind
        assertEquals(Subnet.Problem.Kind.MASK, kind("10.0.0.1 255.255.0.255"))
        assertEquals(Subnet.Problem.Kind.PREFIX, kind("10.0.0.1/33"))
        assertEquals(Subnet.Problem.Kind.ADDRESS, kind("10.0.0.256/8"))
        assertEquals(Subnet.Problem.Kind.SHAPE, kind("somewhere"))
    }

    @Test fun modes() {
        assertEquals("rwxr-xr-x", FileMode.read("755")!!.symbolic)
        assertEquals("640", FileMode.read("-rw-r-----")!!.octal)
        assertEquals("rwsr-xr-x", FileMode.read("4755")!!.symbolic)
        assertEquals("644", FileMode.read("0644")!!.octal)
        assertEquals("rwxrwxrwt", FileMode.read("1777")!!.symbolic)
        assertEquals("rw-r-Sr-T", FileMode.read("3644")!!.symbolic)
        for (mode in 0..4095) assertEquals(mode, FileMode.read(FileMode(mode).symbolic)!!.bits)
        assertEquals("654", FileMode.read("644")!!.toggled(1, 1).octal)
        for (bad in listOf("", "8", "888", "12345", "rwx", "rwxrwxrwa")) assertNull(bad, FileMode.read(bad))
    }

    @Test fun bases() {
        val big = Radix.read("0xDEAD_BEEF", 16)
        assertEquals("3735928559", Radix.write(big, 10))
        assertEquals("33653337357", Radix.write(big, 8))
        assertEquals("1ps9wxb", Radix.write(big, 36))
        assertEquals("45313", Radix.write(Radix.read("0b101", 16), 10))
        assertEquals("-255", Radix.write(Radix.read("-1111 1111", 2), 10))
        fun problem(text: String, base: Int, bits: Int = 0, isSigned: Boolean = true) = assertThrows(text, Radix.Problem::class.java) { Radix.read(text, base, bits, isSigned) }
        assertEquals(Radix.Problem.Kind.PREFIX to 16, problem("0x1", 2).let { it.kind to it.base })
        assertEquals("g", problem("fg", 16).part)
        assertEquals(Radix.Problem.Kind.EMPTY, problem("0x", 16).kind)
        assertEquals("-1", "${Radix.read("ff", 16, 8, true)}")
        assertEquals("255", "${Radix.read("ff", 16, 8, false)}")
        assertEquals("11111111", Radix.write(Radix.read("-1", 10, 8, true), 2, 8))
        assertEquals("00ff", Radix.write(Radix.read("255", 10, 16, true), 16, 16))
        assertEquals(Radix.Problem.Kind.TOO_MANY_BITS, problem("1ff", 16, 8).kind)
        assertEquals(Radix.Problem.Kind.OUT_OF_RANGE, problem("128", 10, 8).kind)
        assertEquals(Radix.Problem.Kind.OUT_OF_RANGE, problem("-1", 10, 8, false).kind)
        assertEquals("-1,234,567", Radix.grouped("-1234567", 3, ","))
        assertEquals("1 0000", Radix.grouped("10000", 4))
    }

    @Test fun schedules() {
        val from = LocalDateTime.of(2026, 12, 23, 10, 7).atZone(ZoneOffset.UTC)
        fun next(text: String, count: Int = 3) = Cron.read(text).next(from, count).map { it.toLocalDateTime().toString() }
        assertEquals(listOf("2026-12-23T10:15", "2026-12-23T10:30", "2026-12-23T10:45"), next("*/15 9-17 * * MON-FRI"))
        assertEquals(listOf("2026-12-24T09:00", "2026-12-25T09:00", "2026-12-28T09:00"), next("0 9 * * 1-5"))
        assertEquals(next("0 0 * * 0"), next("0 0 * * 7"))
        assertEquals(listOf("2026-12-27T00:00"), next("@weekly", 1))
        // Either day does if both are set.
        assertEquals(listOf("2026-12-25T00:00", "2027-01-01T00:00", "2027-01-08T00:00", "2027-01-13T00:00"), next("0 0 13 * FRI", 4))
        assertEquals(emptyList<String>(), next("0 0 30 2 *"))
        assertEquals(listOf("2028-02-29T00:00", "2032-02-29T00:00"), next("0 0 29 2 *", 2))
        // The hour that is skipped in spring.
        val zone = ZoneId.of("America/New_York")
        assertEquals(listOf("2027-03-13T02:30", "2027-03-15T02:30"), Cron.read("30 2 * * *").next(Instant.parse("2027-03-13T00:00:00Z").atZone(zone), 2).map { it.toLocalDateTime().toString() })
        fun kind(text: String) = assertThrows(text, Cron.Problem::class.java) { Cron.read(text) }.kind
        assertEquals(Cron.Problem.Kind.VALUE, kind("61 * * * *"))
        assertEquals(Cron.Problem.Kind.VALUE, kind("a * * * *"))
        assertEquals(Cron.Problem.Kind.VALUE, kind("1,, * * * *"))
        assertEquals(Cron.Problem.Kind.COUNT, kind("* * * *"))
        assertEquals(Cron.Problem.Kind.STEP, kind("*/0 * * * *"))
        assertEquals(Cron.Problem.Kind.BACKWARDS, kind("0 17-9 * * *"))
    }

    @Test fun lineChanges() {
        val one = "The quick brown fox\njumps over\nthe lazy dog.\nThe end."; val other = "The quick brown fox\nleaps over\nthe lazy dog.\nThe end.\nP.S. hello"
        val changes = LineChanges.of(one, other)
        assertEquals(2 to 1, changes.added to changes.removed)
        assertEquals("  The quick brown fox\n- jumps over\n+ leaps over\n  the lazy dog.\n  The end.\n+ P.S. hello", changes.written)
        assertEquals(listOf(4 to 4, null to 5), changes.lines.takeLast(2).map { it.before to it.after })
        assertNotEquals(0, LineChanges.of("a  b", "A b ").added)
        assertEquals(0, LineChanges.of("a  b", "A b ", ignoresSpaces = true, ignoresCase = true).added)
        assertEquals(0, LineChanges.of("a\r\nb", "a\nb").added)
        // Whatever changes, each text is still in there.
        val random = java.util.Random(7)
        repeat(300) {
            val a = List(random.nextInt(12)) { "${random.nextInt(4)}" }.joinToString("\n"); val b = List(random.nextInt(12)) { "${random.nextInt(4)}" }.joinToString("\n")
            val made = LineChanges.of(a, b).lines
            assertEquals(a, made.filterNot { it.isAdded }.joinToString("\n") { it.text })
            assertEquals(b, made.filterNot { it.isRemoved }.joinToString("\n") { it.text })
        }
        // A long text with one change is no trouble.
        val long = List(60_000) { "line $it" }
        assertEquals(1, LineChanges.of(long.joinToString("\n"), long.toMutableList().also { it[30_000] = "new" }.joinToString("\n")).added)
        assertThrows(LineChanges.TooLong::class.java) { LineChanges.of(List(20_000) { "a$it" }.joinToString("\n"), List(20_000) { "b$it" }.joinToString("\n")) }
    }
}
