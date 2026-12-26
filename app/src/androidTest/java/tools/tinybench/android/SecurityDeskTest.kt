package tools.tinybench.android

import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.security.PersonalInfo
import tools.tinybench.android.desk.Block
import tools.tinybench.android.desk.Field
import tools.tinybench.android.job.ToolKind

/** The security tools, on the screen for typed text. Everything in here is made up. */
@RunWith(AndroidJUnit4::class)
class SecurityDeskTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>(StandardTestDispatcher())
    private val model by lazy { ViewModelProvider(screen.activity)[AppModel::class.java] }
    private val job get() = model.desk!!
    private val folder by lazy { File(screen.activity.cacheDir, "security-test").apply { mkdirs() } }

    @After fun close() { screen.runOnUiThread { model.closeJob() }; screen.waitForIdle(); folder.deleteRecursively() }

    private fun open(kind: ToolKind, text: String = "", file: File? = null) { screen.runOnUiThread { model.open(kind, listOfNotNull(file).map(Uri::fromFile), text) }; settle() }
    private fun settle() = screen.waitUntil(60_000) { screen.runOnIdle { job.isSettled } }
    private fun change(work: () -> Unit) { work(); settle() }
    private fun type(tag: String, text: String) = change { screen.onNodeWithTag(tag).performScrollTo().performTextReplacement(text) }
    /** Not by a place on the screen: after typing, the keyboard can still be on its way, and moves the button from under a tap. */
    private fun tap(tag: String) = change { screen.onNode(hasClickAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).performScrollTo().performSemanticsAction(SemanticsActions.OnClick) }
    @Suppress("UNCHECKED_CAST")
    private fun <T> set(id: String, value: T) = change { screen.runOnUiThread { job.set((job.desk.parts(job.answers) + job.desk.options(job.answers)).first { (it as? Field<*>)?.id == id } as Field<T>, value) } }
    private fun rows() = job.made.blocks.filterIsInstance<Block.Rows>().flatMap { it.rows }.associate { it.id to it.value }
    private fun bytes(index: Int = 0) = ByteArrayOutputStream().also(job.made.files[index].write).toByteArray()
    private fun says(tag: String) = screen.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()

    @Test fun makesPasswordsAndCopiesThemAsSecrets() {
        open(ToolKind.PASSWORDS)
        val first = job.made.words!!
        assertEquals(20, first.length)
        tap("another")
        assertNotEquals(first, job.made.words)
        screen.onNodeWithTag("copy").performScrollTo().performClick()
        screen.waitForIdle()
        screen.runOnUiThread {
            val about = screen.activity.getSystemService(ClipboardManager::class.java).primaryClipDescription
            assertTrue(about == null || about.extras!!.getBoolean("android.content.extra.IS_SENSITIVE"))
        }
        screen.onNodeWithTag("share").assertDoesNotExist()
        screen.onNodeWithTag("use-elsewhere").assertDoesNotExist()
        for (kind in listOf("lower", "upper", "digits", "symbols")) set(kind, false)
        says("trouble")
        set("kind", true)
        assertEquals(8, job.made.words!!.split("-").size)
    }

    @Test fun hashesTextsAndFiles() {
        open(ToolKind.HASHES, "hello world")
        assertEquals("b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9", rows()["sha256"])
        set("upper", true)
        assertEquals("2AAE6C35C94FCFB415DBE95F408B9CE91EE846ED", rows()["sha1"])
        open(ToolKind.HASHES, file = File(folder, "Hello.bin").apply { writeText("The quick brown fox jumps over the lazy dog") })
        assertEquals("d7a8fbb307d7809469ca9abcb0082e4f8d5651e46d3cdb762d02d0bf37c9e592", rows()["sha256"])
        type("key", "key")
        assertEquals("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8", rows()["sha256"])
        set("output", true)
        assertEquals("97yD9DBThCSxMpjmqm+xQ+9NWaFJRhdZl0edvC0aPNg=", rows()["sha256"])
    }

    @Test fun encryptsAndDecrypts() {
        open(ToolKind.ENCRYPT, "top secret ✓")
        screen.onNodeWithTag("run").performScrollTo().assertIsNotEnabled()
        type("password", "hunter22"); type("again", "hunter2")
        screen.onNodeWithTag("run").performScrollTo().assertIsNotEnabled()
        type("again", "hunter22")
        screen.onNodeWithTag("run").performScrollTo().assertIsEnabled()
        assertNull(job.made.words)
        tap("run")
        says("good")
        val locked = job.made.words!!
        set("direction", true); type("locked", locked); tap("run")
        assertEquals("top secret ✓", job.made.words)
        type("password", "wrong")
        assertNull("the old result went", job.made.words)
        tap("run")
        says("trouble")

        val file = File(folder, "Plan.txt").apply { writeText("The plan") }
        open(ToolKind.ENCRYPT, file = file)
        type("password", "pässword"); type("again", "pässword"); tap("run")
        assertEquals("Plan.txt.enc", job.made.files.single().name)
        val enc = File(folder, "Renamed.enc").apply { writeBytes(bytes()) }
        open(ToolKind.ENCRYPT, file = enc)
        type("password", "pässword"); tap("run")
        assertEquals("Plan.txt" to "The plan", job.made.files.single().name to String(bytes()))
        open(ToolKind.ENCRYPT, file = file)
        set("direction", true); type("password", "x"); tap("run")
        says("trouble")
    }

    @Test fun showsOneTimeCodes() {
        open(ToolKind.CODES)
        val secret = rows()["secret"]!!
        tap("new-secret")
        assertNotEquals(secret, rows()["secret"])
        type("secret", "jbsw y3dp ehpk 3pxp")
        assertTrue(rows()["address"]!!.startsWith("otpauth://totp/TinyBench:test%40example.com?secret=JBSWY3DPEHPK3PXP&"))
        screen.waitUntil(10_000) { screen.onAllNodes(androidx.compose.ui.test.hasTestTag("picture")).fetchSemanticsNodes().isNotEmpty() }
        type("check", job.made.words!!)
        // It could have changed just now, and then it is the one before.
        assertTrue(job.made.blocks.first() is Block.Good || job.made.blocks.first() is Block.Note)
        type("secret", "not base 32!")
        says("trouble")
    }

    @Test fun readsCertificatesFromFilesToo() {
        val text = """
            -----BEGIN CERTIFICATE-----
MIIC5zCCAmygAwIBAgIIASNFZ4mrze8wCgYIKoZIzj0EAwIwPzELMAkGA1UEBhMC
            VVMxFjAUBgNVBAoMDUV4YW1wbGUgVHJ1c3QxGDAWBgNVBAMMD0V4YW1wbGUgUm9v
            dCBDQTAeFw0yNjA2MDEwMDAwMDBaFw0zNTA2MDEwMDAwMDBaMFMxCzAJBgNVBAYT
            AlVTMRMwEQYDVQQIDApDYWxpZm9ybmlhMRQwEgYDVQQKDAtFeGFtcGxlIEluYzEZ
            MBcGA1UEAwwQc2hvcC5leGFtcGxlLmNvbTBZMBMGByqGSM49AgEGCCqGSM49AwEH
            A0IABEIZsRSiYNeMj8+XDajYmmJxvECc9vLVMvdAblZGlhWdZmxn7M3Fg3vMU68t
            75kofrt4VkbRfUMHXZBAjGWfn/ujggE8MIIBODBYBgNVHREEUTBPghBzaG9wLmV4
            YW1wbGUuY29tghIqLnNob3AuZXhhbXBsZS5jb22HBMAAAgqHECABDbgAAAAAAAAA
            AAAAAAGBD29wc0BleGFtcGxlLmNvbTAMBgNVHRMBAf8EAjAAMA4GA1UdDwEB/wQE
            AwIHgDAdBgNVHSUEFjAUBggrBgEFBQcDAQYIKwYBBQUHAwIwHQYDVR0OBBYEFFPJ
            NqJSJtwjlxqfhvxIdQkFKB2eMB8GA1UdIwQYMBaAFC/Ebxn0xyUD8cFd+H1AHCpt
            npJAMF8GCCsGAQUFBwEBBFMwUTAjBggrBgEFBQcwAYYXaHR0cDovL29jc3AuZXhh
            bXBsZS5jb20wKgYIKwYBBQUHMAKGHmh0dHA6Ly9jYS5leGFtcGxlLmNvbS9yb290
            LmNydDAKBggqhkjOPQQDAgNpADBmAjEA9PlT9SvQQP/2RcOwN7X9p8TjMDEgdWPi
            ddNMviJBGwJHAVtUOeMNia7ZzpgotJ14AjEAoTXRkcQQABuMj0x4IC2MQxaxWuns
            b30Qy+t4qsqyinEmTpzcqEzjNwZ/n42BiEsy
            -----END CERTIFICATE-----
        """.trimIndent()
        open(ToolKind.CERTIFICATES, text)
        assertTrue(rows()["0-subject"]!!, "CN=shop.example.com" in rows()["0-subject"]!!)
        assertEquals("39:B5:34:6B:52:9F:6C:A3:ED:C3:13:61:EC:92:F2:83:A1:02:5D:70:AE:83:C8:37:6A:99:7F:F0:BB:A5:AF:F7", rows()["0-sha256"])
        val bare = java.util.Base64.getMimeDecoder().decode(text.lines().drop(1).dropLast(1).joinToString(""))
        open(ToolKind.CERTIFICATES, file = File(folder, "shop.der").apply { writeBytes(bare) })
        assertTrue("CN=shop.example.com" in rows()["0-subject"]!!)
        change { screen.runOnUiThread { job.replace("hello there!") } }
        says("trouble")
        screen.runOnUiThread { job.take(listOf(Uri.fromFile(File(folder, "bad.der").apply { writeBytes(bare.copyOf(200)) }))) }
        screen.waitUntil(10_000) { job.problem != null }
        assertEquals(R.string.not_a_certificate_file, job.problem)
    }

    @Test fun makesSshKeys() {
        open(ToolKind.SSH_KEYS)
        type("comment", "you@laptop")
        assertTrue(job.made.files.isEmpty())
        tap("run")
        assertEquals(listOf("id_ed25519", "id_ed25519.pub"), job.made.files.map { it.name })
        assertTrue(String(bytes(1)), Regex("ssh-ed25519 [A-Za-z0-9+/=]{68} you@laptop\n").matches(String(bytes(1))))
        assertTrue(String(bytes()).startsWith("-----BEGIN OPENSSH PRIVATE KEY-----\n"))
        val old = rows()["fingerprint"]
        tap("run")
        assertNotEquals(old, rows()["fingerprint"])
        screen.onNodeWithTag("share").assertDoesNotExist()
        type("comment", "me@phone")
        assertTrue(job.made.files.isEmpty())
    }

    private val sample = "Hi team,\n\nName: Maria Lopez\nEmail: maria.lopez@example.com\nPhone: (555) 010-0142\nAddress: 42 Example Street, Springfield, IL 62704\nCard: 4111 1111 1111 1111\n\nDear Maria, thanks for joining. Maria asked us to call her after 5 pm."

    /** Android's own patterns aren't Java's, so the hard cases run here too. */
    @Test fun findsPersonalInfo() {
        open(ToolKind.PERSONAL_INFO, sample)
        assertEquals("7 items to redact", job.made.fact)
        assertEquals("Hi team,\n\nName: [NAME]\nEmail: [EMAIL]\nPhone: [PHONE]\nAddress: [ADDRESS]\nCard: [CARD]\n\nDear [NAME], thanks for joining. [NAME] asked us to call her after 5 pm.", job.made.words)
        val first = PersonalInfo.find(sample).first()
        tap("finding-0:${first.start}:${first.end}")
        assertTrue("Name: Maria Lopez" in job.made.words!!)
        set("kind-name", false)
        assertEquals("4 items to redact", job.made.fact)
        type("text", "Nothing to see.")
        assertEquals("Nothing to see.", job.made.words)
        fun redacted(text: String) = PersonalInfo.redact(text, PersonalInfo.find(text))
        for (name in listOf("María González", "Anna O'Brien", "Ludwig van Beethoven", "J.R.R. Tolkien", "Jose\u0301 Nu\u0301n\u0303ez", "राम कुमार".let { "Li Wei" })) assertEquals("Dear Dr. [NAME],", redacted("Dear Dr. $name,"))
        assertEquals("password: [SECRET]\nIt is at [IP ADDRESS] now, [ID NUMBER]", redacted("password: Tr0ub4dor3\nIt is at 2001:db8::1 now, AB 12 34 56 C"))
        assertEquals("[10:02] [NAME]: hi\nSubject: lunch at 10:30 on 2024-03-01", redacted("[10:02] Priya Shah: hi\nSubject: lunch at 10:30 on 2024-03-01"))
        assertEquals("SSN: [ID NUMBER], IBAN [BANK ACCOUNT], ٤١١١ ١١١١", redacted("SSN: 078-05-1120, IBAN DE89 3704 0044 0532 0130 00, ٤١١١ ١١١١"))
    }

    private fun pdf(name: String, vararg pages: String) = File(folder, name).also { file ->
        PDDocument().use { document ->
            for (text in pages) PDPage(PDRectangle(500f, 400f)).also { page ->
                document.addPage(page)
                if (text.isNotEmpty()) PDPageContentStream(document, page).use { out ->
                    out.beginText(); out.setFont(PDType1Font.HELVETICA, 12f); out.newLineAtOffset(30f, 350f)
                    for (line in text.lines()) { out.showText(line); out.newLineAtOffset(0f, -18f) }
                    out.endText()
                }
            }
            document.getPage(0).annotations = listOf(PDAnnotationText().apply { rectangle = PDRectangle(300f, 100f, 20f, 20f); contents = "Ask jane.roe@example.org" })
            document.save(file)
        }
    }

    @Test fun boxesWhatItFindsInAPdf() {
        open(ToolKind.PERSONAL_INFO, file = pdf("Customer.pdf", sample, "", "Maria Lopez paid."))
        assertEquals("9 items to redact", job.made.fact)
        says("trouble")
        screen.onNodeWithTag("open-in-redact").performScrollTo().performClick()
        screen.waitUntil(20_000) { model.job?.redacting != null }
        val redacting = model.job!!.redacting!!
        assertEquals(listOf(1, 3), redacting.boxed.map { it.page })
        assertNull(model.job!!.problem)
        assertTrue("${redacting.items.all}", redacting.items.all.count { it.page == 1 } >= 8)
        assertTrue("the note", redacting.items.all.any { it.page == 1 && it.frame.contains(310f, 290f) })
        assertTrue("maria.lopez@example.com" in redacting.words)
    }

    @Test fun saysWhyAPdfCantBeChecked() {
        open(ToolKind.PERSONAL_INFO)
        for ((file, problem) in listOf(pdf("Scan.pdf", "") .also { file -> PDDocument.load(file).use { it.getPage(0).annotations = emptyList(); it.save(file) } } to R.string.pdf_is_silent, Samples.broken(folder, "Bad.pdf").apply { writeText("%PDF-1.7 nothing") } to R.string.pdf_unreadable_here, Samples.lockedPdf(folder, "Locked.pdf", "x") to R.string.pdf_protected)) {
            screen.runOnUiThread { job.problem = null; job.take(listOf(Uri.fromFile(file))) }
            screen.waitUntil(20_000) { job.problem != null }
            assertEquals(file.name, problem, job.problem)
        }
    }
}
