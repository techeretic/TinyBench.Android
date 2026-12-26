package tools.tinybench.android

import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.util.Base64
import kotlin.math.roundToInt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tools.tinybench.android.core.security.Certificate
import tools.tinybench.android.core.security.Ed25519
import tools.tinybench.android.core.security.Encryption
import tools.tinybench.android.core.security.Hashes
import tools.tinybench.android.core.security.NewPassword
import tools.tinybench.android.core.security.NewPassword.Signs
import tools.tinybench.android.core.security.OneTimeCodes
import tools.tinybench.android.core.security.SshKey

class SecurityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun makesPasswords() {
        repeat(200) {
            val made = NewPassword.ofSigns(6, Signs.entries.toSet(), avoidsAlike = true)!!
            assertEquals(6, made.text.length)
            for (kind in Signs.entries) assertTrue(made.text, made.text.any { it in kind.all })
            assertTrue(made.text, made.text.none { it in "Il1O0o" })
        }
        assertEquals(NewPassword.Strength.VERY_STRONG, NewPassword.ofSigns(20, Signs.entries.toSet(), false)!!.strength)
        assertEquals(NewPassword.Strength.WEAK, NewPassword.ofSigns(11, setOf(Signs.DIGITS), false)!!.strength)
        assertNull(NewPassword.ofSigns(20, emptySet(), false))
        val words = NewPassword.ofWords(8, "-", true)
        assertTrue(words.text, Regex("([A-Z][a-z]+-){7}[A-Z][a-z]+").matches(words.text))
        assertEquals(359, NewPassword.WORDS.toSet().size)
        assertEquals(68, words.bits.roundToInt())
        assertEquals(NewPassword.Strength.STRONG, words.strength)
    }

    private fun hash(text: String, key: String = "") = Hashes.of(ByteArrayInputStream(text.toByteArray()), key).mapValues { Hashes.hex(it.value) }

    /** Made on the website. */
    @Test fun opensWhatTheWebsiteMade() {
        val text = "UEFFMQC+otV8Pw3WPUg7viBu5LMAF/PQ8ndQBHOT8ol2aRULkzMh1DMLKHA8RXmBlXaPNSDqXlJMQPuwbEfZpXWwSG+wqgpYAp9qoIIKTqoN2W1Q2pnbRNc="
        assertEquals("Meet at the north trail at 9. ✓ 日本", String(Encryption.decrypt(text, "pässword 1").data))
    }

    @Test fun hashes() {
        assertEquals("b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9", hash("hello world")[Hashes.Kind.SHA256])
        assertEquals("2aae6c35c94fcfb415dbe95f408b9ce91ee846ed", hash("hello world")[Hashes.Kind.SHA1])
        assertEquals("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8", hash("The quick brown fox jumps over the lazy dog", "key")[Hashes.Kind.SHA256])
        assertEquals("cf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce47d0d13c5d85f2b0ff8318d2877eec2f63b931bd47417a81a538327af927da3e", hash("")[Hashes.Kind.SHA512])
    }

    @Test fun encryptsAndDecrypts() {
        val made = Encryption.encrypt("top secret ✓ 日本", "hunter22")
        assertTrue(Encryption.isOurs(made))
        val text = Hashes.base64(made)
        assertEquals("top secret ✓ 日本", String(Encryption.decrypt(text.chunked(60).joinToString("\n"), "hunter22").data))
        fun problem(work: () -> Unit) = try { work(); null } catch (e: Encryption.Problem) { e.kind }
        assertEquals(Encryption.Problem.Kind.WRONG_PASSWORD, problem { Encryption.decrypt(text, "wrong") })
        assertEquals(Encryption.Problem.Kind.NOT_OURS, problem { Encryption.decrypt("not encrypted at all", "x") })
        assertEquals(Encryption.Problem.Kind.NOT_OURS, problem { Encryption.decrypt(Hashes.base64(ByteArray(80)), "x") })
        // The kind is protected too.
        assertEquals(Encryption.Problem.Kind.WRONG_PASSWORD, problem { Encryption.decrypt(Hashes.base64(made.copyOf().also { it[4] = 1 }), "hunter22") })
        val file = folder.newFile().apply { writeBytes(ByteArray(100_000) { it.toByte() }) }
        val locked = folder.newFile().apply { writeBytes(Encryption.encrypt("Grüße.bin", file, "pässword")) }
        assertTrue(Encryption.isOurs(locked)); assertTrue(!Encryption.isOurs(file))
        val opened = Encryption.decrypt(locked, "pässword")
        assertEquals("Grüße.bin", opened.name)
        assertArrayEquals(file.readBytes(), opened.data)
    }

    /** From RFC 6238 and RFC 4226. */
    @Test fun makesOneTimeCodes() {
        val key = "12345678901234567890"
        fun code(seconds: Long, hash: Hashes.Kind, key: String) = OneTimeCodes(key.toByteArray(), 8, 30, hash).let { it.code(it.counter(seconds * 1000)) }
        assertEquals("94287082", code(59, Hashes.Kind.SHA1, key))
        assertEquals("65353130", code(20000000000, Hashes.Kind.SHA1, key))
        assertEquals("46119246", code(59, Hashes.Kind.SHA256, key + "123456789012"))
        assertEquals("90693936", code(59, Hashes.Kind.SHA512, key.repeat(3) + "1234"))
        val codes = OneTimeCodes(OneTimeCodes.read("jbsw y3dp-ehpk3pxp")!!)
        assertEquals("48656c6c6f21deadbeef", Hashes.hex(codes.key))
        assertEquals(1, codes.left(29_999)); assertEquals(30, codes.left(30_000))
        assertNull(OneTimeCodes.read("not base 32!")); assertNull(OneTimeCodes.read("")); assertNull(OneTimeCodes.read("A1"))
        assertEquals(32, OneTimeCodes.newSecret().length)
        assertEquals("JBSWY3DPEHPK3PXP", OneTimeCodes.write(codes.key))
        assertEquals("otpauth://totp/Tiny%20Bench:a%40b.co?secret=JBSWY3DPEHPK3PXP&issuer=Tiny%20Bench&algorithm=SHA1&digits=6&period=30", codes.address("jbsw y3dp ehpk 3pxp", "Tiny Bench", "a@b.co"))
    }

    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** From RFC 8032. */
    @Test fun makesPublicKeys() {
        for ((seed, public) in listOf(
            "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60" to "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
            "4ccd089b28ff96da9db6c346ec114e0f5b8a319f35aba624da8cf6ed4fb8a6fb" to "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c",
            "c5aa8df43f9f837bedb7442f31dcb7b166d38535076f094b85ce3a2e0b4458f7" to "fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025",
        )) assertEquals(public, Hashes.hex(Ed25519.publicKey(bytes(seed))))
    }

    @Test fun makesKeysThatSshKeygenReads() {
        val drawing = SshKey.drawing(ByteArray(32) { 0xCC.toByte() }, "ED25519 256").lines()
        assertEquals('E', drawing[5][9]); assertTrue(drawing.drop(1).dropLast(1).none { 'S' in it })
        assertNotEquals(SshKey.new(SshKey.Kind.ED25519, "").publicKey, SshKey.new(SshKey.Kind.ED25519, "").publicKey)
        assertEquals(2, SshKey.new(SshKey.Kind.ED25519, " ").publicKey.trim().split(" ").size)
        val tool = listOf("C:/Windows/System32/OpenSSH/ssh-keygen.exe", "C:/Program Files/Git/usr/bin/ssh-keygen.exe", "/usr/bin/ssh-keygen").firstOrNull { File(it).exists() }
        assumeTrue("needs ssh-keygen", tool != null)
        fun ask(vararg words: String) = ProcessBuilder(tool, *words).redirectErrorStream(true).start().let { it.outputStream.close(); it.inputStream.bufferedReader().readText().replace("\r\n", "\n").trim() }
        repeat(8) { round ->
            val kind = if (round == 0) SshKey.Kind.RSA_3072 else SshKey.Kind.ED25519
            val key = SshKey.new(kind, "tester@\nexample")
            val file = File(folder.root, "key$round").apply { writeText(key.privateKey) }
            File(folder.root, "key$round.pub").writeText(key.publicKey)
            assertEquals(key.publicKey.trim().split(" ").take(2), ask("-y", "-f", file.path).split(" ").take(2))
            val lines = ask("-lv", "-f", "${file.path}.pub").lines()
            assertTrue(lines[0], lines[0].startsWith("${kind.bits} ${key.fingerprint} tester@ example"))
            assertEquals(lines.drop(1).joinToString("\n"), key.drawing)
        }
    }

    private fun pem(name: String) = javaClass.getResource("/certificates/$name")!!.readText()
    private fun read(text: String) = Certificate.find(text)!!.map { (it as Certificate.Found.Read).certificate }

    /** Certificates of the website's tests, made with OpenSSL, and what OpenSSL says about them. */
    @Test fun readsCertificates() {
        val (leaf, root) = read("subject=shop\n${pem("leaf.pem")}\nissuer=root\n${pem("ca.pem")}")
        assertEquals("shop.example.com", leaf.subject.common)
        assertEquals("C=US, ST=California, O=Example Inc, CN=shop.example.com", "${leaf.subject}")
        assertEquals("C=US, O=Example Trust, CN=Example Root CA", "${leaf.issuer}")
        assertEquals(leaf.issuer, root.subject)
        assertEquals(listOf(Instant.parse("2026-06-01T00:00:00Z"), Instant.parse("2035-06-01T00:00:00Z")), listOf(leaf.from, leaf.until))
        assertEquals(listOf("01:23:45:67:89:AB:CD:EF", "EC P-256", "ECDSA with SHA-256", 3), listOf(leaf.serial, leaf.key, leaf.signature, leaf.version))
        val said = leaf.extensions.associate { it.name to it.lines }
        assertEquals(listOf("DNS: shop.example.com", "DNS: *.shop.example.com", "IP: 192.0.2.10", "IP: 2001:db8::1", "Email: ops@example.com"), said["Subject alternative names"])
        assertEquals(listOf("Digital signature"), said["Key usage"])
        assertEquals(listOf("TLS server", "TLS client"), said["Extended key usage"])
        assertEquals(listOf("OCSP: http://ocsp.example.com", "CA issuers: http://ca.example.com/root.crt"), said["Authority information access"])
        assertEquals(listOf("Certificate authority: no"), said["Basic constraints"])
        assertTrue(leaf.extensions.first { it.name == "Basic constraints" }.isCritical)
        assertEquals("39:B5:34:6B:52:9F:6C:A3:ED:C3:13:61:EC:92:F2:83:A1:02:5D:70:AE:83:C8:37:6A:99:7F:F0:BB:A5:AF:F7", leaf.sha256)
        assertEquals("D3:7E:54:82:15:47:DB:30:71:9B:BE:1C:3F:93:1D:63:37:B1:4D:77", leaf.sha1)
        assertTrue(root.isAuthority && !leaf.isAuthority)
        assertEquals("EC P-384", root.key)
        assertEquals(Instant.parse("2051-01-01T00:00:00Z"), root.until)
        assertEquals("33:D2:8E:A6:0E:DE:6E:E1:3B:2F:12:B8:45:C2:B4:0C:A5:87:E8:43:C1:35:5D:B8:50:E1:4A:6E:3D:DB:39:18", root.sha256)
        assertTrue("Path length limit: 0" in root.extensions.flatMap { it.lines })
        val old = read(pem("old.pem")).single()
        assertTrue("O=Bäckerei Müller" in "${old.subject}")
        assertEquals(listOf("RSA 2048-bit (exponent 65537)", "SHA-384 with RSA"), listOf(old.key, old.signature))
        val request = read(pem("req.csr")).single()
        assertTrue(request.isRequest)
        assertEquals("api.example.net", request.subject.common)
        assertEquals("RSA 3072-bit (exponent 65537)", request.key)
        assertEquals(listOf("DNS: api.example.net"), request.extensions.single().lines)
        // From a file with the bare data.
        val bare = Base64.getMimeDecoder().decode(pem("leaf.pem").lines().filterNot { "-----" in it }.joinToString(""))
        assertEquals(leaf, read(Certificate.write(bare)).single())
        assertEquals(leaf, read(Base64.getEncoder().encodeToString(bare)).single())
    }

    @Test fun saysWhatIsNoCertificate() {
        assertNull(Certificate.find("not a certificate at all!"))
        assertEquals(listOf(Certificate.Found.Unreadable("certificate")), Certificate.find("-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----"))
        assertEquals(listOf(Certificate.Found.PrivateKey), Certificate.find("-----BEGIN PRIVATE KEY-----\nMIIBVQ==\n-----END PRIVATE KEY-----"))
        // Damaged anywhere, it never does worse than say so.
        val whole = Base64.getMimeDecoder().decode(pem("leaf.pem").lines().filterNot { "-----" in it }.joinToString(""))
        for (place in whole.indices) for (new in listOf(0, 0x7F, 0x84, 0xFF)) Certificate.find(Certificate.write(whole.copyOf().also { it[place] = new.toByte() }))
        for (length in whole.indices) Certificate.find(Certificate.write(whole.copyOf(length)))
    }
}
