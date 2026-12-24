package tools.tinybench.android.core.security

import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Checksums of a text or a file. MD5 isn't here, as it is no longer secure. */
object Hashes {
    enum class Kind(val title: String, val digest: String, val mac: String) {
        SHA1("SHA-1", "SHA-1", "HmacSHA1"), SHA256("SHA-256", "SHA-256", "HmacSHA256"), SHA384("SHA-384", "SHA-384", "HmacSHA384"), SHA512("SHA-512", "SHA-512", "HmacSHA512"),
    }

    /** All of them at once, so a large file is read only once. With a [key] they are HMACs. */
    fun of(data: InputStream, key: String = "", goOn: () -> Unit = {}): Map<Kind, ByteArray> {
        val secret = key.toByteArray()
        val digests = Kind.entries.map { kind -> if (secret.isEmpty()) Sum.Plain(MessageDigest.getInstance(kind.digest)) else Sum.Keyed(Mac.getInstance(kind.mac).apply { init(SecretKeySpec(secret, kind.mac)) }) }
        val part = ByteArray(1 shl 16)
        while (true) {
            goOn()
            val count = data.read(part)
            if (count < 0) break
            digests.forEach { it.add(part, count) }
        }
        return Kind.entries.zip(digests.map { it.end() }).toMap()
    }

    private sealed interface Sum {
        fun add(data: ByteArray, count: Int)
        fun end(): ByteArray
        class Plain(private val of: MessageDigest) : Sum { override fun add(data: ByteArray, count: Int) = of.update(data, 0, count); override fun end(): ByteArray = of.digest() }
        class Keyed(private val of: Mac) : Sum { override fun add(data: ByteArray, count: Int) = of.update(data, 0, count); override fun end(): ByteArray = of.doFinal() }
    }

    fun hex(bytes: ByteArray, between: String = "") = bytes.joinToString(between) { "%02x".format(it) }
    fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
}
