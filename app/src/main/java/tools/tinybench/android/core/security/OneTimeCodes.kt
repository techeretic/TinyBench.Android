package tools.tinybench.android.core.security

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The codes of authenticator apps (TOTP, RFC 6238). */
data class OneTimeCodes(val key: ByteArray, val digits: Int = 6, val seconds: Int = 30, val hash: Hashes.Kind = Hashes.Kind.SHA1) {
    fun counter(now: Long) = Math.floorDiv(now, seconds * 1000L)
    /** Seconds until the next code. */
    fun left(now: Long) = (seconds - Math.floorMod(now / 1000, seconds.toLong())).toInt()

    fun code(counter: Long): String {
        val sum = Mac.getInstance(hash.mac).apply { init(SecretKeySpec(key, hash.mac)) }.doFinal(ByteBuffer.allocate(8).putLong(counter).array())
        val at = sum.last().toInt() and 15
        val number = ByteBuffer.wrap(sum, at, 4).int and Int.MAX_VALUE
        return (number % (if (digits == 8) 100_000_000 else 1_000_000)).toString().padStart(digits, '0')
    }

    /** What authenticator apps read from a QR code. */
    fun address(secret: String, issuer: String, account: String): String {
        fun safe(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        return "otpauth://totp/${safe(issuer)}:${safe(account)}?secret=${clean(secret)}&issuer=${safe(issuer)}&algorithm=${hash.name}&digits=$digits&period=$seconds"
    }

    companion object {
        private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        private fun clean(secret: String) = secret.uppercase().filterNot { it.isWhitespace() || it == '=' || it == '-' }

        fun newSecret() = write(ByteArray(20).also(SecureRandom()::nextBytes))

        fun write(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 255).toString(2).padStart(8, '0') }.chunked(5).filter { it.length == 5 }.joinToString("") { "${LETTERS[it.toInt(2)]}" }

        /** Null if it isn't Base32, or too short to be anything. */
        fun read(secret: String): ByteArray? {
            val plain = clean(secret)
            if (plain.length < 2 || plain.any { it !in LETTERS }) return null
            return plain.map { LETTERS.indexOf(it).toString(2).padStart(5, '0') }.joinToString("").chunked(8).filter { it.length == 8 }.map { it.toInt(2).toByte() }.toByteArray()
        }

        fun grouped(code: String) = "${code.take(code.length / 2)} ${code.drop(code.length / 2)}"
    }
}
