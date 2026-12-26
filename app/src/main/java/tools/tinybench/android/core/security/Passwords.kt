package tools.tinybench.android.core.security

import java.security.SecureRandom
import kotlin.math.log2

/** Passwords from Android's secure random numbers. [bits] says how hard one is to guess for someone who knows how it was made. */
data class NewPassword(val text: String, val bits: Double) {
    enum class Strength { WEAK, FAIR, STRONG, VERY_STRONG }

    val strength get() = when { bits < 40 -> Strength.WEAK; bits < 64 -> Strength.FAIR; bits < 100 -> Strength.STRONG; else -> Strength.VERY_STRONG }

    enum class Signs(val all: String) {
        LOWER("abcdefghijklmnopqrstuvwxyz"), UPPER("ABCDEFGHIJKLMNOPQRSTUVWXYZ"), DIGITS("0123456789"), SYMBOLS("!@#$%^&*()-_=+[]{};:,.<>/?~");

        fun without(isAlike: Boolean) = if (isAlike) all.filter { it !in ALIKE } else all
    }

    companion object {
        private const val ALIKE = "Il1O0o"
        private val random = SecureRandom()

        /** At least one of each kind. Null without any kind. */
        fun ofSigns(length: Int, kinds: Set<Signs>, avoidsAlike: Boolean): NewPassword? {
            if (kinds.isEmpty()) return null
            val sets = kinds.map { it.without(avoidsAlike) }
            val pool = sets.joinToString("")
            val signs = sets.map { it[random.nextInt(it.length)] }.toMutableList()
            while (signs.size < length) signs += pool[random.nextInt(pool.length)]
            signs.shuffle(random)
            return NewPassword(signs.take(length).joinToString(""), length * log2(pool.length.toDouble()))
        }

        fun ofWords(count: Int, between: String, hasCapitals: Boolean) = NewPassword(
            List(count) { WORDS[random.nextInt(WORDS.size)].let { if (hasCapitals) it.replaceFirstChar(Char::uppercaseChar) else it } }.joinToString(between), count * log2(WORDS.size.toDouble()),
        )

        /** Short, common and easy to type, about 8.5 bits each. */
        val WORDS = (
            "able acid aged also area army away baby back ball band bank base bath bear beat bell belt best bird blow blue boat body bone book boot born boss both " +
            "bowl bulk burn bush busy cafe cake call calm camp card care cart case cash cast cell chef chip city clay club coal coat code cold cook cool copy corn " +
            "cost crew crop dark data dawn deal deck deep deer desk dial diet dirt dish dock door dose down draw drop drum duck dust duty earn east easy edge else " +
            "epic even exit face fact fair fall farm fast fear feed feel file fill film find fire firm fish five flag flat flow folk food foot fork form four free " +
            "frog fuel full fund gain game gate gear gift girl glad goal gold golf good grab gray grid grow hair half hall hand hard harm hawk head heat help herb " +
            "hero high hill hint hold hole home hook hope horn host hour huge idea inch iron item jazz join joke jump jury keen kept kick kind king kite knee lake " +
            "lamp land lane last late lazy leaf lens life lift lime line link lion list load loan lock loft long loop lord loud love luck lung mail main make mall " +
            "mark mask meal mild milk mind mint mode moon more most move much nail name navy near neat neck nest news next nice nine node noon nose note oven pace " +
            "pack page pain pair palm park path peak pear pine pink pipe plan play plot poem pool port pull pure push quiz race rain ramp rank rare rest rice rich " +
            "ride ring rise road rock roof room root rope rose ruby rule safe sail salt sand seed ship shoe shop silk sing sink site size skin slow snow soap sock " +
            "soft soil song soup star stem step suit sun swim tail tale tank task team tent test text tide tile time tiny tool tour town tree trip tuna twin type " +
            "unit vast verb view vote wage wake walk wall warm wave weak wear west wide wild wind wine wing wise wolf wood wool word work yard year zero zone"
        ).split(" ")
    }
}
