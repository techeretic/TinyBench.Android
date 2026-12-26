package tools.tinybench.android.core.data

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** A JSON Web Token. Anyone can write one, so what it says is only true if its signature is right. */
class Token private constructor(val header: Json, val payload: Json, private val signed: String, private val signature: String) {
    class Unreadable(val isIncomplete: Boolean) : Exception()

    val algorithm get() = header["alg"]?.let { it.text ?: it.write() } ?: "none"
    val isSigned get() = signature.isNotEmpty() && !algorithm.equals("none", ignoreCase = true)
    /** Made with a secret that both sides know, so it can be checked here. */
    val hasSecret get() = isSigned && algorithm in hashes

    fun time(name: String) = payload[name]?.number?.takeIf { it != 0.0 && it > -1e11 && it < 1e11 }?.toLong()

    fun isFrom(secret: String): Boolean {
        if (!hasSecret || secret.isEmpty()) return false
        val hash = hashes.getValue(algorithm)
        val given = try { TextCodes.bytesOfBase64(signature) } catch (_: TextCodes.NotCode) { return false }
        val right = Mac.getInstance(hash).apply { init(SecretKeySpec(secret.toByteArray(), hash)) }.doFinal(signed.toByteArray())
        return MessageDigest.isEqual(given, right)
    }

    companion object {
        private val hashes = mapOf("HS256" to "HmacSHA256", "HS384" to "HmacSHA384", "HS512" to "HmacSHA512")
        const val SAMPLE = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkphbmUgRG9lIiwiaWF0IjoxNzAwMDAwMDAwLCJleHAiOjQxMDI0NDQ4MDB9.6OhEuZfV7WlCmIuYk_6-dMVEPqCIWLDINM2rGk1nCPU"
        const val SAMPLE_SECRET = "sample-secret"

        fun read(text: String): Token {
            // It is often copied with the word in front of it, or in several lines.
            val parts = text.filterNot(Char::isWhitespace).removePrefix("Bearer").split('.')
            if (parts.size < 2) throw Unreadable(true)
            fun json(part: String) = try { Json.read(String(TextCodes.bytesOfBase64(part))) } catch (_: TextCodes.NotCode) { throw Unreadable(false) } catch (_: Json.Problem) { throw Unreadable(false) }
            return Token(json(parts[0]), json(parts[1]), parts[0] + "." + parts[1], parts.getOrElse(2) { "" })
        }
    }
}
