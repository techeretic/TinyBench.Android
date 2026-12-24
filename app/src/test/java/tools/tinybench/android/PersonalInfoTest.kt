package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.security.PersonalInfo
import tools.tinybench.android.core.security.PersonalInfo.Kind

/** The website's cases. Everything here is made up. */
class PersonalInfoTest {
    private fun redacted(text: String) = PersonalInfo.redact(text, PersonalInfo.find(text))
    private fun kinds(text: String) = PersonalInfo.find(text).map { "${it.kind}:${text.substring(it.start, it.end)}" }

    @Test fun redactsNumbersAddressesAndKeys() {
        val text = "Hi team, please refund card 4111 1111 1111 1111 for jane.roe@example.com.\nCall her on +1 (415) 555-0132. SSN: 078-05-1120. IBAN DE89 3704 0044 0532 0130 00.\nServer 192.168.10.24, api_key = sk_live_51Habcdefghijklmnopqrstu"
        assertEquals("Hi team, please refund card [CARD] for [EMAIL].\nCall her on [PHONE]. SSN: [ID NUMBER]. IBAN [BANK ACCOUNT].\nServer [IP ADDRESS], api_key = [SECRET]", redacted(text))
        assertTrue("card ████ ████ ████ ████ for" in PersonalInfo.redact(text, PersonalInfo.find(text), hasBlocks = true))
    }

    @Test fun checksNumbers() {
        assertTrue(PersonalInfo.isLuhn("4111 1111 1111 1111") && !PersonalInfo.isLuhn("4111 1111 1111 1112"))
        assertTrue(PersonalInfo.isIban("DE89 3704 0044 0532 0130 00") && !PersonalInfo.isIban("DE88 3704 0044 0532 0130 00"))
        assertTrue(PersonalInfo.isRouting("021000021") && !PersonalInfo.isRouting("021000022"))
        assertTrue(PersonalInfo.isAadhaar("2363") && !PersonalInfo.isAadhaar("2364"))
        assertEquals(emptyList<String>(), kinds("card 4111 1111 1111 1112 is not valid"))
        assertEquals(listOf("BANK:021000021", "BANK:12345678"), kinds("Routing: 021000021, account no. 12345678"))
        assertEquals(listOf("ID:AB 12 34 56 C", "ID:ABCPE1234F"), kinds("NI number AB 12 34 56 C, PAN ABCPE1234F"))
        assertEquals(1, kinds("-----BEGIN RSA PRIVATE KEY-----\nMIIB\n-----END RSA PRIVATE KEY-----").size)
        assertEquals(listOf("ADDRESS:221B Baker Street, London NW1 6XE"), kinds("Ship to 221B Baker Street, London NW1 6XE today"))
        assertEquals(listOf("BIRTH:04/12/1987", "IP:1.2.3.4"), kinds("DOB: 04/12/1987 and version 1.2.3.4"))
        assertEquals(listOf("NAME:Priya Shah"), kinds("[10:02] Priya Shah: hi\nSubject: lunch"))
        assertEquals(emptyList<String>(), kinds("Meeting on 2024-03-01 at 10:30, room 4"))
        assertEquals(listOf("IP:2001:db8::1"), kinds("It is at 2001:db8::1 now"))
    }

    @Test fun takesWholeNames() {
        for (name in listOf(
            "María González", "Anna O'Brien", "Sarah McDonald", "Jean-Luc Picard", "John A. Smith", "John Q Smith", "José Núñez", "Ludwig van Beethoven", "Maria del Carmen Lopez Garcia", "J. Smith",
            "J.R.R. Tolkien", "Seán Ó Briain", "JOHN SMITH", "Li Wei", "Will Smith", "Jose\u0301 Nu\u0301n\u0303ez",
        )) {
            assertEquals("Dear [NAME],", redacted("Dear $name,"))
            assertEquals("Dear Dr. [NAME],", redacted("Dear Dr. $name,"))
            assertEquals("Name: [NAME]\nAge: 40", redacted("Name: $name\nAge: 40"))
            assertEquals("[10:02] [NAME]: hello", redacted("[10:02] $name: hello"))
            assertTrue(redacted("We met Dr. $name."), Regex("We met Dr\\. \\[NAME]\\.?").matches(redacted("We met Dr. $name.")))
        }
        for ((text, want) in listOf(
            "Dear Ms. Connor,\nSarah A Connor and Sarah A. Connor called." to "Dear Ms. [NAME],\n[NAME] and [NAME] called.", "Name: John Smith2" to "Name: [NAME]", "Name: Doe, John" to "Name: [NAME]",
            "Name: John \"Jack\" Smith" to "Name: [NAME]", "Name: Ann City" to "Name: [NAME]", "Name: Ann Smith Email: a@b.co Phone: 5" to "Name: [NAME] Email: [EMAIL] Phone: 5",
            "Hi John Smith and Mary Jones," to "Hi [NAME],", "Hi Sarah, thanks.\nSarah Connor called." to "Hi [NAME], thanks.\n[NAME] called.",
            "Dear Sarah Connor,\nCONNOR, sarah connor, Connor’s bill, Connor_2024.pdf" to "Dear [NAME],\n[NAME], [NAME], [NAME] bill, [NAME]_2024.pdf",
            "Dear Customer,\nThe Customer portal is open." to "Dear Customer,\nThe Customer portal is open.", "Dear Ann\n\nThank you" to "Dear [NAME]\n\nThank you",
        )) assertEquals(want, redacted(text))
        assertEquals(listOf(1, 1, 0), PersonalInfo.find(listOf("Dear Sarah Connor,", "Ask Dr. Connor", "Nothing here")).map { it.size })
    }

    @Test fun takesWholePasswords() {
        fun secrets(text: String) = PersonalInfo.find(text).filter { it.kind == Kind.SECRET }.map { text.substring(it.start, it.end) }
        for ((text, want) in listOf(
            "passphrase: correct horse battery staple" to "correct horse battery staple", "The pass phrase is correct horse battery staple. Keep it safe." to "correct horse battery staple",
            "Password: correct horse battery staple\nUser: x" to "correct horse battery staple", "password: Tr0ub4dor3 and then sign in" to "Tr0ub4dor3", "password: ab12" to "ab12", "password=abc,def123" to "abc,def123",
            "{\"user\":\"x\",\"password\": \"hunter two, \\\"2\\\"\",\"n\":1}" to "hunter two, \\\"2\\\"", "pwd = 'my dog; rex'" to "my dog; rex", "\"api_key\": \"abcdef123456\"" to "abcdef123456", "your password is hunter2hunter2, ok?" to "hunter2hunter2",
        )) assertEquals(text, listOf(want), secrets(text))
        for (text in listOf("password: \"\"", "Reset your password in Settings.", "the token: abc", "password:", "token = ")) assertEquals(text, emptyList<String>(), secrets(text))
    }

    @Test fun findsEverythingInMadeUpDocuments() {
        val (texts, planted) = documents(120, 11).unzip()
        var found = 0
        texts.zip(planted) { text, all ->
            val list = PersonalInfo.find(text)
            for ((range, kind) in all) {
                val fitting = if (kind == Kind.BANK) setOf(Kind.BANK, Kind.CARD, Kind.PHONE, Kind.ID) else setOf(kind)
                val covered = list.filter { it.kind in fitting }.sumOf { maxOf(0, minOf(it.end, range.last + 1) - maxOf(it.start, range.first)) }
                if (covered >= 0.8 * range.count()) found++ else assertEquals("$kind ${text.substring(range)}", Kind.NAME, kind)
            }
        }
        assertTrue("$found", found > 0.8 * planted.sumOf { it.size })
    }

    @Test fun isQuickWithALongText() {
        val text = documents(3000, 5).joinToString("\n") { it.first }
        val start = System.nanoTime()
        PersonalInfo.find(text)
        val seconds = (System.nanoTime() - start) / 1e9
        assertTrue("${text.length} characters took $seconds s", seconds < 10)
    }

    /** Letters, forms, emails, chats, settings and invoices, and where what is in them. */
    private fun documents(count: Int, seed: Long): List<Pair<String, List<Pair<IntRange, Kind>>>> {
        var state = seed
        fun part(): Double { state = (state * 1664525 + 1013904223) and 0xFFFFFFFFL; return state / 4294967296.0 }
        fun number(from: Int, count: Int) = from + (part() * count).toInt()
        fun <T> pick(of: List<T>) = of[number(0, of.size)]
        fun digits(count: Int) = List(count) { number(0, 10) }.joinToString("")
        val first = "Rajesh Emily María Tom Aisha Sven Priya Lucas Chen Fatima Oliver Yuki Ahmed Grace Diego Ingrid Kwame Sofia Mateo Hannah".split(" ")
        val last = "Kumar Chen González Bradley Bello Olsen Sharma Moreau Wei Haddad Thompson Tanaka Rahman Okafor Fernández Larsen Mensah Rossi Silva Becker".split(" ")
        val city = "Portland Springfield Berlin Lagos Mumbai Toronto Madrid Osaka Nairobi Melbourne Denver Lyon".split(" ")
        val street = listOf("Elm Street", "Oak Avenue", "Maple Road", "Baker Street", "Sunset Boulevard", "Mill Lane", "Park Drive", "River Way")
        fun name() = "${pick(first)} ${pick(last)}"
        fun email(name: String) = java.text.Normalizer.normalize(name.lowercase(), java.text.Normalizer.Form.NFD).filter { it.code !in 0x300..0x36F }.replace(' ', '.') + "@example." + pick(listOf("com", "org", "net"))
        fun phone() = when (number(0, 4)) { 0 -> "+1 (${number(200, 700)}) 555-0${digits(3)}"; 1 -> "+44 20 7946 0${digits(3)}"; 2 -> "+91 98${digits(3)} ${digits(5)}"; else -> "(${number(200, 700)}) 555-01${digits(2)}" }
        fun card(): String { val start = "4" + digits(14); return (0..9).map { start + it }.first(PersonalInfo::isLuhn).chunked(4).joinToString(" ") }
        fun iban(): String { val end = "COBA" + digits(10) + "0000"; return (2..98).map { "DE%02d%s".format(it, end) }.first(PersonalInfo::isIban).chunked(4).joinToString(" ") }
        fun place() = "${number(1, 9000)} ${pick(street)}, ${pick(city)}, ${pick(listOf("OR", "IL", "CA", "TX", "NY", "WA", "CO"))} ${number(10000, 89999)}"
        fun server() = "${number(10, 200)}.${number(0, 255)}.${number(0, 255)}.${number(1, 250)}"
        return List(count) { index ->
            val text = StringBuilder(); val planted = mutableListOf<Pair<IntRange, Kind>>()
            fun put(words: String) { text.append(words) }
            fun plant(words: String, kind: Kind) { planted += (text.length until text.length + words.length) to kind; text.append(words) }
            val name = name()
            when (index % 6) {
                0 -> { put("Dear "); plant(name, Kind.NAME); put(",\n\nThank you for your application. We will write to you at "); plant(place(), Kind.ADDRESS); put(" or call you on "); plant(phone(), Kind.PHONE); put(". Your reference is linked to card "); plant(card(), Kind.CARD); put(".\n\nKind regards,\n"); plant(name(), Kind.NAME); put("\n") }
                1 -> { put("Patient name: "); plant(name, Kind.NAME); put("\nDOB: "); plant("0${number(1, 8)}/1${number(0, 3)}/19${number(60, 39)}", Kind.BIRTH); put("\nSSN: "); plant("${number(100, 500)}-${number(10, 89)}-${number(1000, 8999)}", Kind.ID); put("\nPhone: "); plant(phone(), Kind.PHONE); put("\nEmail: "); plant(email(name), Kind.EMAIL); put("\nAddress: "); plant(place(), Kind.ADDRESS); put("\n") }
                2 -> { put("From: "); plant(name, Kind.NAME); put(" <"); plant(email(name), Kind.EMAIL); put(">\nTo: "); val other = name(); plant(other, Kind.NAME); put("\nSubject: Trip to ${pick(city)}\n\nHi "); plant(other.substringBefore(' '), Kind.NAME); put(", please wire the deposit to IBAN "); plant(iban(), Kind.BANK); put(" before Friday. My mobile is "); plant(phone(), Kind.PHONE); put(".\n") }
                3 -> { put("[10:02] "); plant(name, Kind.NAME); put(": can you check the server at "); plant(server(), Kind.IP); put("?\n[10:03] support: sure, which account?\n[10:04] "); plant(name.substringBefore(' '), Kind.NAME); put(": account number "); plant(digits(10), Kind.BANK); put(", and my email is "); plant(email(name), Kind.EMAIL); put("\n") }
                4 -> { put("# deploy settings\nhost = "); plant(server(), Kind.IP); put("\napi_key = "); plant("sk_live_" + digits(12) + "abcDEFghiJKL", Kind.SECRET); put("\ndb_password = "); plant("Tr0ub4dor" + digits(3), Kind.SECRET); put("\ntoken: "); plant("ghp_" + "A1b2C3d4E5".repeat(3) + digits(6), Kind.SECRET); put("\nowner_email = "); plant(email(name), Kind.EMAIL); put("\n") }
                else -> { put("invoice for "); plant(name.lowercase(), Kind.NAME); put(", billed to card "); plant(card(), Kind.CARD); put(", phone "); plant(phone(), Kind.PHONE); put(", ship to "); plant(place(), Kind.ADDRESS); put(". thank you!\n") }
            }
            "$text" to planted
        }
    }
}
