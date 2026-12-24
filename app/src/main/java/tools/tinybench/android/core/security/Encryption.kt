package tools.tinybench.android.core.security

import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM with a key made from a password: PBKDF2 with SHA-256, 600,000 rounds. The same as on the website, so each can
 * read what the other made: "PAE1", 0 for a text or 1 for a file, 16 bytes of salt, 12 of nonce, then the encrypted data and
 * its tag. The first 5 bytes are protected too.
 */
object Encryption {
    class Problem(val kind: Kind) : Exception(kind.name) { enum class Kind { NOT_OURS, WRONG_PASSWORD, TOO_BIG } }

    /** What was encrypted. [name] is the file's, or null for a text. */
    class Opened(val name: String?, val data: ByteArray)

    /** All of it has to fit in memory twice. */
    const val MOST = 40L * 1000 * 1000
    private const val ROUNDS = 600_000
    private const val START = 5 + 16 + 12
    private const val TAG = 16
    private val MARK = "PAE1".toByteArray()

    private fun key(password: String, salt: ByteArray): SecretKey {
        val made = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256))
        return SecretKeySpec(made.encoded, "AES")
    }

    private fun cipher(mode: Int, password: String, head: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key(password, head.copyOfRange(5, 21)), GCMParameterSpec(TAG * 8, head, 21, 12))
        updateAAD(head, 0, 5)
    }

    fun encrypt(text: String, password: String): ByteArray = encrypt(text.toByteArray(), 0, password)

    /** The name goes in too, so it comes back with the file. */
    fun encrypt(name: String, file: File, password: String): ByteArray = inMemory {
        if (file.length() > MOST) throw Problem(Problem.Kind.TOO_BIG)
        var short = name
        while (short.toByteArray().size > 1000) short = short.dropLast(1)
        val title = short.toByteArray()
        val all = ByteArray(2 + title.size + file.length().toInt())
        all[0] = (title.size shr 8).toByte()
        all[1] = title.size.toByte()
        title.copyInto(all, 2)
        file.inputStream().use { input -> var at = 2 + title.size; while (at < all.size) at += input.read(all, at, all.size - at).also { check(it > 0) } }
        encrypt(all, 1, password)
    }

    private fun encrypt(data: ByteArray, kind: Byte, password: String): ByteArray {
        val made = ByteArray(START + data.size + TAG)
        MARK.copyInto(made)
        made[4] = kind
        val random = ByteArray(START - 5).also(SecureRandom()::nextBytes)
        random.copyInto(made, 5)
        cipher(Cipher.ENCRYPT_MODE, password, made.copyOf(START)).doFinal(data, 0, data.size, made, START)
        return made
    }

    fun isOurs(start: ByteArray) = start.size >= START + TAG && MARK.indices.all { start[it] == MARK[it] }

    /** The start of a file is enough to know. */
    fun isOurs(file: File): Boolean {
        val start = ByteArray(START + TAG)
        return file.inputStream().use { it.read(start) } == start.size && isOurs(start)
    }

    fun decrypt(file: File, password: String): Opened = inMemory {
        if (file.length() > MOST + 2000) throw Problem(Problem.Kind.TOO_BIG)
        decrypt(file.readBytes(), password)
    }

    fun decrypt(text: String, password: String): Opened {
        val plain = text.filterNot(Char::isWhitespace).trimEnd('=').replace('-', '+').replace('_', '/')
        return decrypt(try { Base64.getDecoder().decode(plain) } catch (_: IllegalArgumentException) { throw Problem(Problem.Kind.NOT_OURS) }, password)
    }

    private fun decrypt(all: ByteArray, password: String): Opened {
        if (!isOurs(all)) throw Problem(Problem.Kind.NOT_OURS)
        val data = try { cipher(Cipher.DECRYPT_MODE, password, all.copyOf(START)).doFinal(all, START, all.size - START) } catch (_: GeneralSecurityException) { throw Problem(Problem.Kind.WRONG_PASSWORD) }
        if (all[4] != 1.toByte()) return Opened(null, data)
        if (data.size < 2) throw Problem(Problem.Kind.NOT_OURS)
        val length = (data[0].toInt() and 255 shl 8) or (data[1].toInt() and 255)
        if (2 + length > data.size) throw Problem(Problem.Kind.NOT_OURS)
        return Opened(String(data, 2, length), data.copyOfRange(2 + length, data.size))
    }

    private fun <T> inMemory(work: () -> T): T = try { work() } catch (_: OutOfMemoryError) { throw Problem(Problem.Kind.TOO_BIG) }
}
