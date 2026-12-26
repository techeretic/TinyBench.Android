package tools.tinybench.android.core.data

/** A part of the IPv4 network: [address] is one in it, and [prefix] how many bits all of them share. */
class Subnet(val address: Long, val prefix: Int) {
    class Problem(val kind: Kind, val part: String = "") : Exception("$kind $part") { enum class Kind { SHAPE, ADDRESS, PREFIX, MASK } }
    enum class Use { PRIVATE, LOOPBACK, LINK_LOCAL, CARRIER, MULTICAST, RESERVED, THIS_NETWORK, PUBLIC }

    val size = 1L shl (32 - prefix)
    val network = address / size * size
    val last = network + size - 1
    val mask = ALL - (size - 1)
    val wildcard = size - 1
    /** The last two sizes have no address of their own for the network, or for everyone in it. */
    private val hasEdges = prefix < 31
    val broadcast get() = last.takeIf { hasEdges }
    val firstHost = if (hasEdges) network + 1 else network
    val lastHost = if (hasEdges) last - 1 else last
    val hosts = if (hasEdges) size - 2 else size
    val written get() = "${write(network)}/$prefix"
    operator fun contains(other: Long) = other in network..last

    val use: Use get() {
        val one = address shr 24; val two = address shr 16 and 255
        return when {
            one == 10L || (one == 172L && two in 16..31) || (one == 192L && two == 168L) -> Use.PRIVATE
            one == 127L -> Use.LOOPBACK
            one == 169L && two == 254L -> Use.LINK_LOCAL
            one == 100L && two in 64..127 -> Use.CARRIER
            one in 224..239 -> Use.MULTICAST
            one >= 240 -> Use.RESERVED
            one == 0L -> Use.THIS_NETWORK
            else -> Use.PUBLIC
        }
    }

    fun split(to: Int): Sequence<Subnet> { val step = 1L shl (32 - to); return generateSequence(network) { (it + step).takeIf { next -> next <= last } }.map { Subnet(it, to) } }

    companion object {
        private const val ALL = 0xFFFFFFFFL
        fun write(address: Long) = listOf(24, 16, 8, 0).joinToString(".") { "${address shr it and 255}" }
        fun bits(address: Long) = address.toString(2).padStart(32, '0').chunked(8).joinToString(".")

        private fun number(text: String): Long {
            val parts = text.split('.')
            if (parts.size != 4 || parts.any { it.length !in 1..3 || !it.all { sign -> sign in '0'..'9' } || it.toInt() > 255 }) throw Problem(Problem.Kind.ADDRESS, text)
            return parts.fold(0L) { all, it -> all * 256 + it.toInt() }
        }

        /** "10.0.0.1/8", or with a netmask after a space or slash. Alone, an address gets the usual /24. */
        fun read(text: String): Subnet {
            val (address, prefix, mask) = (Regex("([\\d.]+)\\s*(?:/\\s*(\\d+)|[\\s/]\\s*([\\d.]+))?").matchEntire(text.trim()) ?: throw Problem(Problem.Kind.SHAPE)).destructured
            val number = number(address)
            if (prefix.isNotEmpty()) return Subnet(number, prefix.toIntOrNull()?.takeIf { it <= 32 } ?: throw Problem(Problem.Kind.PREFIX))
            if (mask.isEmpty()) return Subnet(number, 24)
            val bits = number(mask).toString(2).padStart(32, '0')
            if ("01" in bits) throw Problem(Problem.Kind.MASK, mask)
            return Subnet(number, bits.count { it == '1' })
        }
    }
}
