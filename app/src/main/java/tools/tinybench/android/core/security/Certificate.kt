package tools.tinybench.android.core.security

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Base64
import tools.tinybench.android.core.Say

/** What a certificate, or a request for one, says. Nothing here checks whether that is true. */
data class Certificate(
    val isRequest: Boolean, val version: Int, val serial: String?, val subject: Name, val issuer: Name?, val from: Instant?, val until: Instant?,
    val key: String, val signature: String, val extensions: List<Extension>, val sha256: String, val sha1: String,
) {
    data class Name(val parts: List<Pair<String, String>>) {
        val common get() = parts.firstOrNull { it.first == "CN" }?.second
        override fun toString() = parts.joinToString(", ") { "${it.first}=${it.second}" }
    }
    data class Extension(val id: String, val name: String, val isCritical: Boolean, /** Empty if it can't be read. */ val lines: List<String>, /** May sign other certificates. */ val isAuthority: Boolean = false)

    val isAuthority get() = extensions.any { it.isAuthority }

    sealed interface Found {
        data class Read(val certificate: Certificate) : Found
        data object PrivateKey : Found
        data class Unreadable(val label: String) : Found
    }

    /** One part of the data: what kind it is, how long, and what is in it (DER). */
    private class Node(val all: ByteArray, val at: Int, val say: Say) {
        val tag: Int; val group: Int; val start: Int; val end: Int

        init {
            var place = at
            fun next() = all[place++].toInt() and 255
            val first = next()
            group = first shr 6
            tag = if (first and 31 != 31) first and 31 else { var number = 0; do { val part = next(); number = number * 128 + (part and 127) } while (part and 128 != 0); number }
            val short = next()
            val length = if (short < 128) short.toLong() else { require(short and 127 in 1..4); (1..(short and 127)).fold(0L) { sum, _ -> sum * 256 + next() } }
            start = place
            require(start + length <= all.size)
            end = (start + length).toInt()
        }

        val value get() = all.copyOfRange(start, end)
        val text get() = String(value)
        val inside: List<Node> get() = inside(0)
        fun inside(skip: Int): List<Node> { val found = mutableListOf<Node>(); var place = start + skip; while (place < end) { val node = Node(all, place, say); require(node.end <= end); found += node; place = node.end }; return found }
        fun isMarked(number: Int) = group == 2 && tag == number

        val id: String get() {
            val parts = mutableListOf<Long>()
            var sum = 0L
            for (byte in value) {
                sum = sum * 128 + (byte.toInt() and 127)
                if (byte < 0) continue
                if (parts.isEmpty()) { val first = minOf(sum / 40, 2L); parts += first; parts += sum - first * 40 } else parts += sum
                sum = 0
            }
            return parts.joinToString(".")
        }
        val name get() = id.let { id -> NAMES[id]?.let { say.of(it) } ?: id }
        val number get() = value.dropWhile { it == 0.toByte() }.ifEmpty { listOf(0.toByte()) }.toByteArray()
        val words get() = when (tag) { 12 -> text; 30 -> String(value, Charsets.UTF_16BE); 28 -> String(value, Charsets.UTF_32BE); else -> String(value, Charsets.ISO_8859_1) }

        val time: Instant get() {
            val digits = text.removeSuffix("Z").substringBefore('.')
            val (year, rest) = if (tag == 23) digits.take(2).toInt().let { if (it < 50) 2000 + it else 1900 + it } to digits.drop(2) else digits.take(4).toInt() to digits.drop(4)
            val (month, day, hour, minute) = rest.chunked(2).map(String::toInt)
            return LocalDateTime.of(year, month, day, hour, minute, rest.drop(8).take(2).toIntOrNull() ?: 0).toInstant(ZoneOffset.UTC)
        }
    }

    companion object {
        /** All in a text: a whole chain, or Base64 without its first and last line. Null if there is nothing like that. */
        fun find(text: String, say: Say = Say.English): List<Found>? {
            val parts = Regex("-----BEGIN ([A-Z0-9 ]+)-----([\\s\\S]*?)-----END \\1-----").findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList().ifEmpty {
                val bare = text.filterNot(Char::isWhitespace)
                if (bare.isEmpty() || !Regex("[A-Za-z0-9+/=_-]+").matches(bare)) return null
                listOf("CERTIFICATE" to bare)
            }
            return parts.map { (label, content) ->
                if ("PRIVATE KEY" in label) return@map Found.PrivateKey
                try {
                    val plain = content.lines().filterNot { Regex("[A-Za-z-]+:.*").matches(it.trim()) }.joinToString("").filterNot(Char::isWhitespace).trimEnd('=').replace('-', '+').replace('_', '/')
                    Found.Read(read(Base64.getDecoder().decode(plain), say))
                } catch (_: RuntimeException) { Found.Unreadable(label.lowercase()) } // Damaged data can go wrong in any of a hundred places.
            }
        }

        /** The way it is written in a text. */
        fun write(bytes: ByteArray): String = "-----BEGIN CERTIFICATE-----\n${Base64.getEncoder().encodeToString(bytes).chunked(64).joinToString("\n")}\n-----END CERTIFICATE-----\n"

        fun read(bytes: ByteArray, say: Say = Say.English): Certificate {
            val whole = Node(bytes, 0, say)
            require(whole.end == bytes.size)
            val (info, signature, _) = whole.inside.also { require(it.size == 3) }
            val parts = info.inside
            fun print(kind: String) = hex(MessageDigest.getInstance(kind).digest(bytes))
            val signed = signature.inside[0].name
            if (parts.size >= 6 && (parts[0].group == 2 || parts[0].tag == 2)) {
                val hasVersion = parts[0].isMarked(0)
                val rest = if (hasVersion) parts.drop(1) else parts
                val (from, until) = rest[3].inside
                return Certificate(
                    false, if (hasVersion) parts[0].inside[0].value[0] + 1 else 1, hex(rest[0].number), name(rest[4]), name(rest[2]), from.time, until.time, key(rest[5]), signed,
                    rest.drop(6).firstOrNull { it.isMarked(3) }?.let { extensions(it.inside[0]) }.orEmpty(), print("SHA-256"), print("SHA-1"),
                )
            }
            val asked = parts.getOrNull(3)?.takeIf { it.group == 2 }?.inside?.map { it.inside }?.firstOrNull { it[0].id == "1.2.840.113549.1.9.14" }
            return Certificate(true, parts[0].value[0] + 1, null, name(parts[1]), null, null, null, key(parts[2]), signed, asked?.let { extensions(it[1].inside[0]) }.orEmpty(), print("SHA-256"), print("SHA-1"))
        }

        private fun hex(bytes: ByteArray) = Hashes.hex(bytes, ":").uppercase()
        private fun name(node: Node) = Name(node.inside.flatMap { it.inside }.map { part -> part.inside.let { (kind, value) -> kind.name to value.words } })

        private fun key(node: Node): String {
            val (kind, bits) = node.inside
            val name = kind.inside[0].name
            return when (name) {
                "RSA", "RSA-PSS" -> { val (size, exponent) = Node(bits.all, bits.start + 1, node.say).inside; node.say.of("%1\$s %2\$s-bit (exponent %3\$s)", name, "${java.math.BigInteger(1, size.value).bitLength()}", "${java.math.BigInteger(1, exponent.value)}") }
                "EC" -> kind.inside.getOrNull(1)?.takeIf { it.tag == 6 }?.name?.let { "EC $it" } ?: node.say.of("EC custom curve")
                else -> name
            }
        }

        private fun extensions(list: Node) = list.inside.map { one ->
            val parts = one.inside
            val id = parts[0].id
            val lines = try { lines(id, Node(one.all, parts.last().start, one.say)) } catch (_: RuntimeException) { emptyList() }
            val isAuthority = id == "2.5.29.19" && try { Node(one.all, parts.last().start, one.say).inside.firstOrNull()?.let { it.tag == 1 && it.value[0] != 0.toByte() } == true } catch (_: RuntimeException) { false }
            Extension(id, parts[0].name, parts.size == 3 && parts[1].tag == 1 && parts[1].value[0] != 0.toByte(), lines, isAuthority)
        }

        private val USES = listOf("Digital signature", "Non-repudiation", "Key encipherment", "Data encipherment", "Key agreement", "Certificate signing", "CRL signing", "Encipher only", "Decipher only")

        private fun lines(id: String, node: Node): List<String> = when (id) {
            "2.5.29.17", "2.5.29.18" -> node.inside.map(::general)
            // The first byte says how many bits at the end mean nothing.
            "2.5.29.15" -> node.value.let { bits -> USES.filterIndexed { index, _ -> (bits.getOrElse(1 + index / 8) { 0 }.toInt() and (128 shr index % 8)) != 0 }.map { node.say.of(it) } }
            "2.5.29.37" -> node.inside.map { it.name }
            "2.5.29.19" -> node.inside.let { parts ->
                val isAuthority = parts.firstOrNull()?.let { it.tag == 1 && it.value[0] != 0.toByte() } == true
                listOf(node.say.of(if (isAuthority) "Certificate authority: yes" else "Certificate authority: no")) + listOfNotNull(parts.firstOrNull { it.tag == 2 }?.let { node.say.of("Path length limit: %1\$s", "${java.math.BigInteger(1, it.value)}") })
            }
            "2.5.29.14" -> listOf(hex(node.value))
            "2.5.29.35" -> node.inside.filter { it.isMarked(0) }.map { node.say.of("Key ID: %1\$s", hex(it.value)) }
            "1.3.6.1.5.5.7.1.1" -> node.inside.map { one -> one.inside.let { (kind, place) -> "${kind.name}: ${general(place).removePrefix("URI: ")}" } }
            "2.5.29.31" -> node.inside.flatMap { it.inside }.filter { it.isMarked(0) }.flatMap { it.inside }.filter { it.tag == 0 }.flatMap { it.inside }.map(::general)
            "2.5.29.32" -> node.inside.map { it.inside[0].name }
            "1.3.6.1.4.1.11129.2.4.2" -> {
                val bytes = node.value
                var place = 2; var count = 0
                while (place + 2 <= bytes.size) { place += 2 + ((bytes[place].toInt() and 255 shl 8) or (bytes[place + 1].toInt() and 255)); count++ }
                listOf(if (count == 1) node.say.of("1 signed timestamp") else node.say.of("%1\$s signed timestamps", "$count"))
            }
            else -> listOf(node.say.of("%1\$s bytes", "${node.value.size}"))
        }

        private fun general(node: Node) = when (node.tag) {
            1 -> "${node.say.of("Email")}: ${node.text}"
            2 -> "DNS: ${node.text}"
            4 -> "${node.say.of("Directory")}: ${name(node.inside[0])}"
            6 -> "URI: ${node.text}"
            7 -> "IP: ${address(node.value)}"
            8 -> "${node.say.of("Registered ID")}: ${node.id}"
            else -> node.say.of("Other name (tag %1\$s)", "${node.tag}")
        }

        private fun address(bytes: ByteArray): String {
            if (bytes.size == 4) return bytes.joinToString(".") { "${it.toInt() and 255}" }
            if (bytes.size != 16) return hex(bytes)
            val groups = bytes.toList().chunked(2) { (a, b) -> (a.toInt() and 255 shl 8) or (b.toInt() and 255) }
            // The longest row of zeros is left out, as people write it.
            val zeros = groups.indices.map { start -> start to groups.drop(start).takeWhile { it == 0 }.size }.maxBy { it.second }
            fun say(of: List<Int>) = of.joinToString(":") { it.toString(16) }
            return if (zeros.second < 2) say(groups) else "${say(groups.take(zeros.first))}::${say(groups.drop(zeros.first + zeros.second))}"
        }

        private val NAMES = mapOf(
            "2.5.4.3" to "CN", "2.5.4.6" to "C", "2.5.4.7" to "L", "2.5.4.8" to "ST", "2.5.4.9" to "street", "2.5.4.10" to "O", "2.5.4.11" to "OU", "2.5.4.5" to "serialNumber",
            "2.5.4.4" to "SN", "2.5.4.42" to "GN", "2.5.4.12" to "title", "2.5.4.15" to "businessCategory", "2.5.4.17" to "postalCode", "0.9.2342.19200300.100.1.25" to "DC",
            "0.9.2342.19200300.100.1.1" to "UID", "1.2.840.113549.1.9.1" to "emailAddress", "1.3.6.1.4.1.311.60.2.1.3" to "jurisdictionC",
            "1.2.840.113549.1.1.1" to "RSA", "1.2.840.10045.2.1" to "EC", "1.3.101.112" to "Ed25519", "1.3.101.113" to "Ed448", "1.2.840.10040.4.1" to "DSA", "1.2.840.113549.1.1.10" to "RSA-PSS",
            "1.2.840.113549.1.1.5" to "SHA-1 with RSA", "1.2.840.113549.1.1.11" to "SHA-256 with RSA", "1.2.840.113549.1.1.12" to "SHA-384 with RSA", "1.2.840.113549.1.1.13" to "SHA-512 with RSA", "1.2.840.113549.1.1.4" to "MD5 with RSA",
            "1.2.840.10045.4.1" to "ECDSA with SHA-1", "1.2.840.10045.4.3.2" to "ECDSA with SHA-256", "1.2.840.10045.4.3.3" to "ECDSA with SHA-384", "1.2.840.10045.4.3.4" to "ECDSA with SHA-512",
            "1.2.840.10045.3.1.7" to "P-256", "1.3.132.0.34" to "P-384", "1.3.132.0.35" to "P-521", "1.3.132.0.10" to "secp256k1",
            "2.5.29.17" to "Subject alternative names", "2.5.29.15" to "Key usage", "2.5.29.37" to "Extended key usage", "2.5.29.19" to "Basic constraints", "2.5.29.14" to "Subject key identifier",
            "2.5.29.35" to "Authority key identifier", "1.3.6.1.5.5.7.1.1" to "Authority information access", "2.5.29.31" to "CRL distribution points", "2.5.29.32" to "Certificate policies",
            "1.3.6.1.4.1.11129.2.4.2" to "Certificate transparency timestamps", "2.5.29.18" to "Issuer alternative names", "2.5.29.30" to "Name constraints", "1.3.6.1.5.5.7.1.24" to "TLS feature (OCSP must-staple)",
            "1.3.6.1.5.5.7.3.1" to "TLS server", "1.3.6.1.5.5.7.3.2" to "TLS client", "1.3.6.1.5.5.7.3.3" to "Code signing", "1.3.6.1.5.5.7.3.4" to "Email protection", "1.3.6.1.5.5.7.3.8" to "Time stamping", "1.3.6.1.5.5.7.3.9" to "OCSP signing",
            "2.5.29.37.0" to "Any", "1.3.6.1.5.5.7.48.1" to "OCSP", "1.3.6.1.5.5.7.48.2" to "CA issuers", "2.23.140.1.2.1" to "Domain validated", "2.23.140.1.2.2" to "Organization validated", "2.23.140.1.1" to "Extended validation", "2.5.29.32.0" to "Any policy",
        )
    }
}
