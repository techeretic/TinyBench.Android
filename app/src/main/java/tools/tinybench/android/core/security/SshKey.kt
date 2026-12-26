package tools.tinybench.android.core.security

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.RSAPrivateCrtKey
import java.util.Base64

/** A new pair of keys for SSH, in the way OpenSSH writes them. */
class SshKey private constructor(val kind: Kind, publicPart: ByteArray, privatePart: Out.() -> Unit, comment: String) {
    enum class Kind(val title: String, val file: String, val bits: Int) { ED25519("Ed25519", "id_ed25519", 256), RSA_3072("RSA 3072", "id_rsa", 3072), RSA_4096("RSA 4096", "id_rsa", 4096) }

    private val name = if (kind == Kind.ED25519) "ssh-ed25519" else "ssh-rsa"
    private val hash = MessageDigest.getInstance("SHA-256").digest(publicPart)
    val publicKey = "$name ${Hashes.base64(publicPart)}${if (comment.isEmpty()) "" else " $comment"}\n"
    val fingerprint = "SHA256:" + Hashes.base64(hash).trimEnd('=')
    val drawing = drawing(hash, if (kind == Kind.ED25519) "ED25519 256" else "RSA ${kind.bits}")
    val privateKey: String

    init {
        val secret = Out().apply {
            val check = SecureRandom().nextInt()
            writeInt(check); writeInt(check)
            privatePart()
            part(comment)
            var fill = 1
            while (size() % 8 != 0) writeByte(fill++)
        }
        val all = Out().apply {
            write("openssh-key-v1\u0000".toByteArray())
            part("none"); part("none"); part("")
            writeInt(1)
            part(publicPart); part(secret.bytes())
        }
        privateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\n${Hashes.base64(all.bytes()).chunked(70).joinToString("\n")}\n-----END OPENSSH PRIVATE KEY-----\n"
    }

    private class Out(private val to: ByteArrayOutputStream = ByteArrayOutputStream()) : DataOutputStream(to) {
        fun part(bytes: ByteArray) { writeInt(bytes.size); write(bytes) }
        fun part(text: String) = part(text.toByteArray())
        /** Java writes numbers the way SSH wants them. */
        fun part(number: BigInteger) = part(number.toByteArray())
        fun bytes(): ByteArray = to.toByteArray()
    }

    companion object {
        fun new(kind: Kind, comment: String): SshKey {
            val words = comment.replace(Regex("[\\r\\n]+"), " ").trim()
            if (kind == Kind.ED25519) {
                val seed = ByteArray(32).also(SecureRandom()::nextBytes)
                val public = Ed25519.publicKey(seed)
                return SshKey(kind, Out().apply { part("ssh-ed25519"); part(public) }.bytes(), { part("ssh-ed25519"); part(public); part(seed + public) }, words)
            }
            val key = KeyPairGenerator.getInstance("RSA").apply { initialize(kind.bits) }.generateKeyPair().private as RSAPrivateCrtKey
            return SshKey(
                kind, Out().apply { part("ssh-rsa"); part(key.publicExponent); part(key.modulus) }.bytes(),
                { part("ssh-rsa"); part(key.modulus); part(key.publicExponent); part(key.privateExponent); part(key.crtCoefficient); part(key.primeP); part(key.primeQ) }, words,
            )
        }

        /** The picture ssh-keygen draws of a key: a walk over a small field, steered by its fingerprint. */
        fun drawing(hash: ByteArray, title: String): String {
            val wide = 17; val tall = 9; val signs = " .o+=*BOX@%&#/^"
            val field = Array(tall) { IntArray(wide) }
            var x = 8; var y = 4
            for (byte in hash) for (step in 0 until 4) {
                val turn = byte.toInt() shr (2 * step)
                x = (x + if (turn and 1 != 0) 1 else -1).coerceIn(0, wide - 1)
                y = (y + if (turn and 2 != 0) 1 else -1).coerceIn(0, tall - 1)
                if (field[y][x] < signs.length - 1) field[y][x]++
            }
            fun edge(text: String) = (wide - text.length).let { "+${"-".repeat(it / 2)}$text${"-".repeat(it - it / 2)}+" }
            val rows = field.mapIndexed { row, spots -> spots.withIndex().joinToString("", "|", "|") { (column, count) -> if (column == x && row == y) "E" else if (column == 8 && row == 4) "S" else "${signs[count]}" } }
            return (listOf(edge("[$title]")) + rows + edge("[SHA256]")).joinToString("\n")
        }
    }
}

/** Only what makes a public key of a private one (RFC 8032): Android has it built in from version 14 on. */
internal object Ed25519 {
    private val TWO = BigInteger.valueOf(2)
    private val P = BigInteger.valueOf(2).pow(255) - BigInteger.valueOf(19)
    private val D = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)

    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger) {
        operator fun plus(other: Point): Point {
            val a = ((y - x) * (other.y - other.x)).mod(P)
            val b = ((y + x) * (other.y + other.x)).mod(P)
            val c = (TWO * t * other.t * D).mod(P)
            val d = (TWO * z * other.z).mod(P)
            val e = b - a; val f = d - c; val g = d + c; val h = b + a
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }
    }

    private val BASE = run {
        val x = BigInteger("15112221349535400772501151409588531511454012693041857206046113283949847762202")
        val y = BigInteger("46316835694926478169428394003475163141307993866256225615783033603165251855960")
        Point(x, y, BigInteger.ONE, (x * y).mod(P))
    }

    fun publicKey(seed: ByteArray): ByteArray {
        val part = MessageDigest.getInstance("SHA-512").digest(seed).copyOf(32)
        part[0] = (part[0].toInt() and 248).toByte()
        part[31] = (part[31].toInt() and 127 or 64).toByte()
        val number = BigInteger(1, part.reversedArray())
        var sum = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
        var double = BASE
        for (bit in 0 until 255) { if (number.testBit(bit)) sum += double; double += double }
        val one = sum.z.modInverse(P)
        val x = (sum.x * one).mod(P)
        val y = (sum.y * one).mod(P)
        val made = ByteArray(32)
        y.toByteArray().reversedArray().let { it.copyInto(made, 0, 0, minOf(32, it.size)) }
        if (x.testBit(0)) made[31] = (made[31].toInt() or 128).toByte()
        return made
    }
}
