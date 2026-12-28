package tools.tinybench.android.desk

import android.content.res.Resources
import android.webkit.MimeTypeMap
import androidx.compose.ui.text.input.KeyboardType
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import tools.tinybench.android.R
import tools.tinybench.android.job.Terms
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfSearch
import tools.tinybench.android.core.security.Certificate
import tools.tinybench.android.core.security.Encryption
import tools.tinybench.android.core.security.Hashes
import tools.tinybench.android.core.security.NewPassword
import tools.tinybench.android.core.security.NewPassword.Signs
import tools.tinybench.android.core.security.OneTimeCodes
import tools.tinybench.android.core.security.PersonalInfo
import tools.tinybench.android.core.security.SshKey
import tools.tinybench.android.core.text.TextFile
import tools.tinybench.android.core.text.TextProblem
import tools.tinybench.android.ui.AddressCode
import tools.tinybench.android.ui.CodeFace
import tools.tinybench.android.ui.FindingsView
import tools.tinybench.android.ui.KeyDrawing
import tools.tinybench.android.ui.PasswordFace

object PasswordMaker : Desk() {
    private val isWords = Choice("kind", R.string.kind, listOf(false, true), false) { getString(if (it) R.string.passphrase else R.string.password) }
    private val length = Amount("length", R.string.length, 6..128, 20)
    private val count = Amount("count", R.string.words_title, 3..12, 8)
    private val signs = mapOf(
        Signs.LOWER to Switch("lower", R.string.signs_lower, true), Signs.UPPER to Switch("upper", R.string.signs_upper, true),
        Signs.DIGITS to Switch("digits", R.string.signs_digits, true), Signs.SYMBOLS to Switch("symbols", R.string.signs_symbols, true),
    )
    private val avoidsAlike = Switch("avoid", R.string.avoid_alike)
    private val between = Line("between", R.string.word_separator, "-", suggests = KeyboardType.Password)
    private val hasCapitals = Switch("capitals", R.string.capitalize_words, true)
    private val another = HiddenNumber("another")

    override fun parts(answers: Answers) = listOf(isWords, if (answers[isWords]) count else length)
    override fun options(answers: Answers) = if (answers[isWords]) listOf(between, hasCapitals) else signs.values + avoidsAlike
    override fun summary(answers: Answers, say: Resources) = if (answers[isWords]) listOfNotNull(say.getString(R.string.separated_by, answers[between].take(3).ifEmpty { "–" }), say.getString(R.string.capitalize_words).takeIf { answers[hasCapitals] }).joinToString(", ")
    else (signs.values + avoidsAlike).filter { answers[it] }.joinToString(", ") { say.getString(it.label) }.ifEmpty { say.getString(R.string.none) }

    override fun make(answers: Answers, work: Work): Made {
        val made = if (answers[isWords]) NewPassword.ofWords(answers[count], answers[between].take(3), answers[hasCapitals])
        else NewPassword.ofSigns(answers[length], signs.filter { answers[it.value] }.keys, answers[avoidsAlike]) ?: return Made(listOf(Block.Trouble(work.say.getString(R.string.choose_signs))))
        return Made(listOf(Block.Drawn { PasswordFace(it, made) }), made.text, fact = made.text, copyWords = R.string.copy_password, isSecret = true, canShare = false, canSave = false)
    }

    fun another(job: DeskJob) = job.change { it.with(another, it[another] + 1) }
}

/** What someone wants to have worked on: a text, or a file of any kind. */
private fun source() = Choice("source", R.string.work_on, listOf(false, true), false) { getString(if (it) R.string.file else R.string.text) }

object HashMaker : Desk() {
    private val isFile = source()
    private val text = Line("text", R.string.text, isLong = true, isExact = true)
    override val document = Document("file", R.string.choose_file)
    private val key = Line("key", R.string.hmac_key, example = null, suggests = KeyboardType.Password, isCode = true)
    private val isBase64 = Choice("output", R.string.write_as, listOf(false, true), false) { if (it) "Base64" else getString(R.string.hexadecimal) }
    private val isUpper = Switch("upper", R.string.capital_letters)

    override val shared get() = text
    override val isSlow get() = true
    override fun parts(answers: Answers) = listOfNotNull(isFile, if (answers[isFile]) document else text, key, isBase64, isUpper.takeIf { !answers[isBase64] })
    override fun withFile(answers: Answers, document: Document, picked: Picked) = answers.with(document, picked).with(isFile, true)
    /** Another key needs all of the file again, but another way to write it doesn't. */
    override fun read(document: Document, name: String, file: File) = Kept()
    class Kept { @Volatile var last: Pair<String, Map<Hashes.Kind, ByteArray>>? = null }

    override fun make(answers: Answers, work: Work): Made {
        val picked = answers[document]
        if (answers[isFile] && picked == null) return Made()
        val key = answers[key]
        val kept = if (answers[isFile]) picked?.content as? Kept else null
        val hashes = kept?.last?.takeIf { it.first == key }?.second
            ?: (if (answers[isFile]) picked!!.file.inputStream() else ByteArrayInputStream(answers[text].toByteArray())).use { Hashes.of(it, key, work.goOn) }.also { kept?.last = key to it }
        val rows = hashes.map { (kind, sum) ->
            Block.Row(if (key.isEmpty()) kind.title else "HMAC-${kind.title}", if (answers[isBase64]) Hashes.base64(sum) else Hashes.hex(sum).let { if (answers[isUpper]) it.uppercase() else it }, kind.name.lowercase())
        }
        return Made(listOf(Block.Rows(work.say.getString(if (key.isEmpty()) R.string.hashes else R.string.hmacs), rows, work.say.getString(R.string.about_hashes), canCopy = true)), rows.joinToString("\n") { "${it.name}: ${it.value}" }, copyWords = R.string.copy_all)
    }
}

/** For work that only begins with a button: the answers there were then. The result goes as soon as they are others. */
private class Begun : Hidden<Answers?>("begun", null) {
    fun act(id: String, label: Int, symbol: Int, isReady: Boolean) = Act(id, label, symbol, isMain = true, isReady = isReady) { it.with(this, it.with(this, null)) }
    fun isNow(answers: Answers) = answers[this]?.isSame(answers.with(this, null), null) == true
}

object Encrypter : Desk() {
    private val isFile = source()
    private val decrypts = Choice("direction", R.string.what_to_do, listOf(false, true), false) { getString(if (it) R.string.decrypt else R.string.encrypt) }
    private val text = Line("text", R.string.text_to_encrypt, isLong = true)
    private val locked = Line("locked", R.string.encrypted_text, isLong = true, isCode = true)
    override val document = Document("file", R.string.choose_file)
    private val password = Line("password", R.string.password, isHidden = true)
    private val again = Line("again", R.string.confirm_password, isHidden = true)
    private val begun = Begun()

    override val shared get() = text
    override val isSlow get() = true
    override fun withFile(answers: Answers, document: Document, picked: Picked) = answers.with(document, picked).with(isFile, true).with(decrypts, picked.content == true)
    override fun read(document: Document, name: String, file: File) = Encryption.isOurs(file)

    override fun parts(answers: Answers): List<Part> {
        val hasSource = if (answers[isFile]) answers[document] != null else answers[if (answers[decrypts]) locked else text].isNotBlank()
        val isReady = hasSource && answers[password].isNotEmpty() && (answers[decrypts] || answers[password] == answers[again])
        return listOfNotNull(
            isFile, decrypts, if (answers[isFile]) document else if (answers[decrypts]) locked else text, password, again.takeIf { !answers[decrypts] },
            Hint(R.string.passwords_differ).takeIf { !answers[decrypts] && answers[again].isNotEmpty() && answers[again] != answers[password] },
            begun.act("run", if (answers[decrypts]) R.string.decrypt else R.string.encrypt, if (answers[decrypts]) R.drawable.tool_key else R.drawable.tool_lock, isReady),
            Hint(R.string.about_encryption),
        )
    }

    override fun make(answers: Answers, work: Work): Made {
        if (!begun.isNow(answers)) return Made()
        val say = work.say
        val picked = answers[document]?.takeIf { answers[isFile] }
        try {
            if (!answers[decrypts]) {
                if (picked != null) return file("${picked.name}.enc", Encryption.encrypt(picked.name, picked.file, answers[password]), R.string.encrypted, say)
                val made = Hashes.base64(Encryption.encrypt(answers[text], answers[password]))
                return Made(listOf(Block.Good(say.getString(R.string.encrypted)), Block.Long(say.getString(R.string.encrypted_text), made, "", isCode = true)), made, fileWord = "encrypted")
            }
            val opened = if (picked != null) Encryption.decrypt(picked.file, answers[password]) else Encryption.decrypt(answers[locked], answers[password])
            if (opened.name != null) return file(opened.name, opened.data, R.string.decrypted, say)
            val made = String(opened.data)
            return Made(listOf(Block.Good(say.getString(R.string.decrypted)), Block.Long(say.getString(R.string.text), made, say.getString(R.string.empty_text))), made, fileWord = "decrypted")
        } catch (e: Encryption.Problem) {
            return Made(listOf(Block.Trouble(say.getString(when (e.kind) {
                Encryption.Problem.Kind.NOT_OURS -> if (picked != null) R.string.not_encrypted_here else R.string.no_encrypted_text
                Encryption.Problem.Kind.WRONG_PASSWORD -> R.string.wrong_or_changed
                Encryption.Problem.Kind.TOO_BIG -> R.string.too_big_to_encrypt
            }))))
        }
    }

    private fun file(name: String, data: ByteArray, done: Int, say: Resources): Made {
        val ending = name.substringAfterLast('.', "")
        // The name is from the file, so it can't be trusted.
        val safe = FileName.clean(name, ending) + if (ending.isEmpty()) "" else ".${FileName.clean(ending, "")}"
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ending.lowercase(Locale.ROOT)) ?: "application/octet-stream"
        return Made(listOf(Block.Good(say.getString(done)), Block.Rows(null, listOf(Block.Row(say.getString(R.string.file), safe, "name"), Block.Row(say.getString(R.string.size), size(data.size.toLong(), say), "size")))), files = listOf(MadeFile(safe, mime, data)))
    }
}

private fun size(bytes: Long, say: Resources): String = if (bytes < 1000) say.getQuantityString(R.plurals.bytes_count, bytes.toInt(), bytes.toInt())
else String.format(say.configuration.locales[0], if (bytes < 1_000_000) "%.1f KB" else "%.1f MB", bytes / if (bytes < 1_000_000) 1000.0 else 1_000_000.0)

object CodeMaker : Desk() {
    private val secret = Line("secret", R.string.totp_secret, suggests = KeyboardType.Password, isCode = true)
    private val issuer = Line("issuer", R.string.issuer, "TinyBench")
    private val account = Line("account", R.string.account, "test@example.com", suggests = KeyboardType.Email)
    private val digits = Choice("digits", R.string.signs_count, listOf(6, 8), 6) { "$it" }
    private val seconds = Choice("seconds", R.string.changes_every, listOf(30, 60), 30) { resources(it) }
    private val hash = Choice("hash", R.string.algorithm, listOf(Hashes.Kind.SHA1, Hashes.Kind.SHA256, Hashes.Kind.SHA512), Hashes.Kind.SHA1) { it.title }
    private val check = Line("check", R.string.check_a_code, suggests = KeyboardType.Number)
    private fun Resources.resources(seconds: Int) = getQuantityString(R.plurals.seconds_count, seconds, seconds)

    override fun begin() = Answers().with(secret, OneTimeCodes.newSecret())
    override fun canStartOver(answers: Answers) = false
    override fun isTicking(answers: Answers) = OneTimeCodes.read(answers[secret]) != null
    override fun parts(answers: Answers) = listOf(secret, Act("new-secret", R.string.new_secret, R.drawable.ic_again) { it.with(secret, OneTimeCodes.newSecret()) }, check)
    override fun options(answers: Answers) = listOf(issuer, account, digits, seconds, hash, Hint(R.string.about_totp))
    override fun summary(answers: Answers, say: Resources) = listOf(answers[issuer], answers[account], say.getQuantityString(R.plurals.digits_count, answers[digits], answers[digits]), say.resources(answers[seconds]), answers[hash].title).filter { it.isNotBlank() }.joinToString(", ")

    override fun make(answers: Answers, work: Work): Made = make(answers, work, System.currentTimeMillis())

    class Face(val codes: OneTimeCodes, val current: String, val before: String, val next: String, val left: Int)

    internal fun make(answers: Answers, work: Work, now: Long): Made {
        val say = work.say
        val key = OneTimeCodes.read(answers[secret]) ?: return Made(listOf(Block.Trouble(say.getString(R.string.not_base32))))
        val codes = OneTimeCodes(key, answers[digits], answers[seconds], answers[hash])
        val counter = codes.counter(now)
        val face = Face(codes, codes.code(counter), codes.code(counter - 1), codes.code(counter + 1), codes.left(now))
        val typed = answers[check].filter { it in '0'..'9' }
        val verdict = when {
            typed.length < answers[digits] -> null
            typed == face.current -> Block.Good(say.getString(R.string.code_matches))
            typed == face.before || typed == face.next -> Block.Note(say.getString(R.string.code_is_near))
            else -> Block.Trouble(say.getString(R.string.code_is_wrong))
        }
        val address = codes.address(answers[secret], answers[issuer], answers[account])
        return Made(
            listOfNotNull(
                verdict, Block.Drawn { CodeFace(face) }, Block.Drawn { AddressCode(address) },
                Block.Rows(say.getString(R.string.to_type_in), listOf(Block.Row(say.getString(R.string.totp_secret), answers[secret], "secret"), Block.Row(say.getString(R.string.address), address, "address")), canCopy = true),
            ),
            face.current, fact = OneTimeCodes.grouped(face.current), copyWords = R.string.copy_code, isSecret = true, canShare = false, canSave = false,
        )
    }
}

object CertificateReader : Desk() {
    override val words = Words(label = R.string.certificate_text, hint = R.string.certificate_hint, isCode = true)
    override val suitsAnyText get() = false
    private const val MOST = 25

    /** Files often have only the bare data. */
    override fun textOf(file: File): String? {
        if (file.length() > 1_000_000) return null
        val bytes = file.readBytes()
        if (bytes.firstOrNull() != 0x30.toByte() || "-----BEGIN " in String(bytes, Charsets.ISO_8859_1)) return null
        return Certificate.write(bytes).takeIf { (Certificate.find(it)?.single() is Certificate.Found.Read) } ?: throw Refused(R.string.not_a_certificate_file)
    }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val text = answers[words]
        if (text.isBlank()) return Made(listOf(Block.Note(say.getString(R.string.about_certificates))), "")
        val found = Certificate.find(text, Terms(say)) ?: return Made(listOf(Block.Trouble(say.getString(R.string.not_a_certificate))), "")
        val all = found.filterIsInstance<Certificate.Found.Read>().map { it.certificate }
        val chain = all.filter { !it.isRequest }
        val now = Instant.now()
        val blocks = mutableListOf<Block>()
        var fact = ""
        for ((index, one) in found.take(MOST).withIndex()) {
            work.goOn()
            when (one) {
                Certificate.Found.PrivateKey -> blocks += Block.Trouble(say.getString(R.string.is_a_private_key))
                is Certificate.Found.Unreadable -> blocks += Block.Trouble(say.getString(R.string.cant_decode, one.label))
                is Certificate.Found.Read -> {
                    val status = validity(one.certificate, now, say)
                    val title = title(one.certificate, say)
                    if (fact.isEmpty()) fact = listOfNotNull(title, status?.second).joinToString(": ")
                    blocks += Block.Rows(if (found.size > 1) "${index + 1}. $title" else title, rows(one.certificate, chain, say, "$index"))
                    if (status != null) blocks += if (status.first) Block.Good(status.second) else Block.Trouble(status.second)
                    if (one.certificate.extensions.isNotEmpty()) blocks += Block.Rows(
                        say.getString(R.string.extensions),
                        one.certificate.extensions.mapIndexed { place, it -> Block.Row(if (it.isCritical) say.getString(R.string.critical_one, it.name) else it.name, it.lines.joinToString("\n").ifEmpty { say.getString(R.string.cant_be_shown) }, "$index-extension-$place") },
                    )
                    blocks += Block.Rows(say.getString(R.string.fingerprints), listOf(Block.Row("SHA-256", one.certificate.sha256, "$index-sha256"), Block.Row("SHA-1", one.certificate.sha1, "$index-sha1")), canCopy = true)
                }
            }
        }
        if (found.size > MOST) blocks += Block.Note(say.getString(R.string.only_first, MOST, found.size))
        blocks += Block.Note(say.getString(R.string.about_certificates))
        val words = blocks.filterIsInstance<Block.Rows>().joinToString("\n\n") { rows -> "${rows.title}\n" + rows.rows.joinToString("\n") { "${it.name}: ${it.value.replace("\n", ", ")}" } }
        return Made(blocks, words, fact = fact, fileWord = "decoded")
    }

    private fun title(one: Certificate, say: Resources) = one.subject.common ?: "${one.subject}".ifEmpty { say.getString(R.string.nobody_named) }
    private fun time(at: Instant) = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).format(at.atOffset(ZoneOffset.UTC))

    private fun rows(one: Certificate, chain: List<Certificate>, say: Resources, id: String): List<Block.Row> {
        fun row(name: Int, value: String?, tag: String) = value?.let { Block.Row(say.getString(name), it, "$id-$tag") }
        val issuer = one.issuer
        val from = when {
            issuer == null -> null
            issuer == one.subject -> say.getString(R.string.self_signed)
            else -> chain.indexOfFirst { it.subject == issuer }.takeIf { it >= 0 }?.let { say.getString(R.string.issued_by_one, title(chain[it], say)) }
        }
        return listOfNotNull(
            row(R.string.kind, say.getString(if (one.isRequest) R.string.certificate_request else if (one.isAuthority) R.string.ca_certificate else R.string.certificate), "kind"),
            row(R.string.subject_name, "${one.subject}".ifEmpty { say.getString(R.string.empty_value) }, "subject"), row(R.string.certificate_issuer, issuer?.let { listOfNotNull("$it", from).joinToString("\n") }, "issuer"),
            row(R.string.valid_from, one.from?.let(::time), "from"), row(R.string.valid_until, one.until?.let(::time), "until"), row(R.string.serial_number, one.serial, "serial"),
            row(R.string.public_key, one.key, "key"), row(R.string.signature_kind, one.signature, "signature"), row(R.string.format_version, "${one.version}", "version"),
        )
    }

    /** Whether all is well, and in words. */
    private fun validity(one: Certificate, now: Instant, say: Resources): Pair<Boolean, String>? {
        val from = one.from ?: return null
        val until = one.until ?: return null
        fun days(text: Int, from: Instant, to: Instant) = ChronoUnit.DAYS.between(from, to).toInt().let { say.getQuantityString(text, it, it) }
        if (now < from) return false to days(R.plurals.starts_in_days, now, from.plusSeconds(86_399))
        if (now > until) return false to days(R.plurals.expired_days_ago, until, now)
        return (ChronoUnit.DAYS.between(now, until) >= 30) to days(R.plurals.valid_days_left, now, until)
    }
}

object SshKeyMaker : Desk() {
    private val kind = Choice("kind", R.string.key_type, SshKey.Kind.entries, SshKey.Kind.ED25519) { it.title }
    private val comment = Line("comment", R.string.key_comment, example = "you@laptop", suggests = KeyboardType.Email)
    private val begun = Begun()

    override val isSlow get() = true
    override fun parts(answers: Answers) = listOfNotNull(
        kind, comment, begun.act("run", R.string.generate_keys, R.drawable.tool_key, true),
        Hint(R.string.about_rsa).takeIf { answers[kind] != SshKey.Kind.ED25519 }, Hint(R.string.about_ssh),
    )

    override fun make(answers: Answers, work: Work): Made {
        if (!begun.isNow(answers)) return Made()
        val say = work.say
        val key = SshKey.new(answers[kind], answers[comment])
        val name = key.kind.file
        fun one(title: Int, file: String, beginning: String, words: String, note: String) =
            Block.Versions(say.getString(title), file, listOf(Block.Version(beginning, file, spoken = say.getString(title), isCode = true) { words }), "", note)
        return Made(
            listOf(
                one(R.string.public_key, "$name.pub", key.publicKey.trim(), key.publicKey.trim(), say.getString(R.string.about_public_key)),
                one(R.string.private_key, name, key.privateKey.lines().take(3).joinToString("\n") + "\n…", key.privateKey, say.getString(R.string.about_private_key, name)),
                Block.Rows(say.getString(R.string.fingerprint), listOf(Block.Row(key.kind.title, key.fingerprint, "fingerprint")), say.getString(R.string.about_fingerprint), canCopy = true),
                Block.Drawn { KeyDrawing(key.drawing) },
            ),
            // Plain text would get ".txt" at the end from some apps.
            files = listOf(MadeFile(name, "application/octet-stream", key.privateKey.toByteArray()), MadeFile("$name.pub", "application/octet-stream", key.publicKey.toByteArray())),
            isSecret = true, canShare = false,
        )
    }
}

object InfoFinder : Desk() {
    private val text = Line("text", R.string.text_to_check, isLong = true)
    override val document = Document("file", R.string.choose_pdf_or_text, listOf("application/pdf", "text/*"))
    private val kinds = PersonalInfo.Kind.entries.associateWith { Switch("kind-${it.name.lowercase()}", it.title, true) }
    private val hasBlocks = Choice("style", R.string.replace_by, listOf(false, true), false) { if (it) "█████" else getString(R.string.its_label) }
    /** What someone wants to keep, by [id]. */
    private object Kept : Hidden<Set<String>>("kept", emptySet())

    private val PersonalInfo.Kind.title get() = when (this) {
        PersonalInfo.Kind.NAME -> R.string.pii_names; PersonalInfo.Kind.EMAIL -> R.string.pii_emails; PersonalInfo.Kind.PHONE -> R.string.pii_phones; PersonalInfo.Kind.ADDRESS -> R.string.pii_addresses
        PersonalInfo.Kind.CARD -> R.string.pii_cards; PersonalInfo.Kind.BANK -> R.string.pii_banks; PersonalInfo.Kind.ID -> R.string.pii_ids; PersonalInfo.Kind.IP -> R.string.pii_ips
        PersonalInfo.Kind.SECRET -> R.string.pii_secrets; PersonalInfo.Kind.BIRTH -> R.string.pii_births
    }

    /** One text, or one for each page. What is in them is only looked for once. */
    class Texts(val all: List<String>, val isPdf: Boolean) { @Volatile var found: List<List<PersonalInfo.Finding>>? = null }
    /** [page] is 0 for a text. */
    data class Item(val page: Int, val finding: PersonalInfo.Finding, val words: String, val isKept: Boolean) { val id get() = "$page:${finding.start}:${finding.end}" }

    override val shared get() = text
    override val isSlow get() = true
    override fun parts(answers: Answers) = if (answers[document] == null) listOf(text, document) else listOf(document)
    override fun options(answers: Answers) = listOf(Section(R.string.what_to_redact)) + kinds.values + listOfNotNull(hasBlocks.takeIf { !isPdf(answers) })
    override fun summary(answers: Answers, say: Resources) = kinds.values.count { answers[it] }.let { if (it == kinds.size) say.getString(R.string.all_kinds) else say.getString(R.string.some_kinds, it, kinds.size) }
    override fun withFile(answers: Answers, document: Document, picked: Picked) = answers.with(document, picked).with(Kept, emptySet())
    private fun isPdf(answers: Answers) = (answers[document]?.content as? Texts)?.isPdf == true

    override fun read(document: Document, name: String, file: File): Texts = try {
        if (file.inputStream().use { input -> ByteArray(5).also { input.read(it) } }.decodeToString() == "%PDF-") {
            PdfFiles.inspect(file).let { if (it.isEncrypted) throw Refused(R.string.pdf_protected) }
            Texts(PdfSearch.texts(file), true).also { if (it.all.all(String::isBlank)) throw Refused(R.string.pdf_is_silent) }
        } else Texts(listOf(TextFile.read(file)), false)
    } catch (e: PdfProblem) {
        throw Refused(when (e.kind) { PdfProblem.Kind.PROTECTED, PdfProblem.Kind.WRONG_PASSWORD -> R.string.pdf_protected; PdfProblem.Kind.EMPTY -> R.string.pdf_empty; else -> R.string.pdf_unreadable_here })
    } catch (e: TextProblem) {
        throw Refused(when (e.kind) { TextProblem.Kind.NOT_TEXT -> R.string.not_text; TextProblem.Kind.TOO_BIG -> R.string.text_too_long; TextProblem.Kind.UNREADABLE -> R.string.cant_open_file })
    }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val texts = answers[document]?.content as? Texts ?: Texts(listOf(answers[text]), false)
        val about = Block.Note(say.getString(R.string.about_names))
        val isOther = work.locale.language != "en"
        if (texts.all.all(String::isBlank)) return Made(listOfNotNull(Block.Note(say.getString(R.string.english_only)).takeIf { isOther }, about))
        val found = texts.found ?: PersonalInfo.find(texts.all, work.goOn).map(PersonalInfo::merged).also { texts.found = it }
        val chosen = kinds.filter { answers[it.value] }.keys
        val items = found.flatMapIndexed { index, list ->
            list.filter { it.kind in chosen }.map { one -> Item(if (texts.isPdf) index + 1 else 0, one, texts.all[index].substring(one.start, one.end), false).let { it.copy(isKept = it.id in answers[Kept]) } }
        }
        val gone = items.filter { !it.isKept }
        val redacted = texts.all.mapIndexed { index, one -> PersonalInfo.redact(one, gone.filter { !texts.isPdf || it.page == index + 1 }.map { it.finding }, answers[hasBlocks] && !texts.isPdf, Terms(say)) }.joinToString("\n\n")
        val silent = if (texts.isPdf) texts.all.indices.filter { texts.all[it].isBlank() }.map { it + 1 } else emptyList()
        val fact = if (gone.isEmpty()) say.getString(R.string.nothing_personal) else say.getQuantityString(R.plurals.items_to_redact, gone.size, gone.size)
        return Made(
            listOfNotNull(
                if (silent.isEmpty()) null else Block.Trouble(say.getQuantityString(R.plurals.unchecked_pages, silent.size, silent.joinToString(", "))),
                Block.Drawn { FindingsView(it, items, fact, texts.isPdf) },
                if (texts.isPdf) null else Block.Long(say.getString(R.string.redacted_text), redacted, ""),
                Block.Note(say.getString(R.string.english_only)).takeIf { isOther },
                about,
            ),
            redacted, fact = fact, fileWord = "redacted", copyWords = R.string.copy_redacted,
        )
    }

    fun toggle(job: DeskJob, item: Item) = job.change { it.with(Kept, if (item.id in it[Kept]) it[Kept] - item.id else it[Kept] + item.id) }

    /** Not on the main thread. */
    fun handOver(job: DeskJob, items: List<Item>, goOn: () -> Unit): HandOver? {
        val file = job.answers[document]?.file ?: return null
        val chosen = items.filter { !it.isKept }
        val (found, missing) = PdfSearch.places(chosen.groupBy { it.page }.mapValues { (_, on) -> on.map { it.finding.start until it.finding.end } }, file) { goOn() }
        return HandOver(file, found, chosen.map { it.words }.distinct(), missing)
    }
}
