package tools.tinybench.android.core.data

import java.security.SecureRandom

/** Names that nobody else has. */
object Uuids {
    private val random by lazy { SecureRandom() }

    /** [byTime] starts each with the moment it was made, so they sort by age. These come in order. */
    fun make(count: Int, byTime: Boolean, now: Long = System.currentTimeMillis()): List<String> = List(count) {
        val bytes = ByteArray(16).also(random::nextBytes)
        if (byTime) for (at in 0..5) bytes[at] = (now shr (8 * (5 - at))).toByte()
        bytes[6] = ((bytes[6].toInt() and 0x0F) or (if (byTime) 0x70 else 0x40)).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        val hex = bytes.joinToString("") { "%02x".format(it) }
        listOf(0..7, 8..11, 12..15, 16..19, 20..31).joinToString("-") { hex.substring(it) }
    }.let { if (byTime) it.sorted() else it }
}
