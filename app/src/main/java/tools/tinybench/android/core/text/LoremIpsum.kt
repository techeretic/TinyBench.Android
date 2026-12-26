package tools.tinybench.android.core.text

/** Lorem Ipsum Generator: placeholder text. The same choices and seed always give the same text, word for word the site's. */
data class LoremIpsum(
    val unit: Unit = Unit.PARAGRAPHS,
    val count: Int = unit.usual,
    /** With "Lorem ipsum dolor sit amet…". */
    val startsClassic: Boolean = true,
    /** Puts each paragraph in <p> and </p>. The words stay the same. */
    val wrapsInTags: Boolean = false,
    /** Another one gives other words. */
    val seed: Int = 7,
) {
    /** [usual] is how many there are until someone chooses. */
    enum class Unit(val most: Int, val usual: Int) { PARAGRAPHS(200, 3), SENTENCES(200, 5), WORDS(5000, 50) }

    /** [characters] are all of them, also those of the tags, as they are copied too. Tags are no [words]. */
    data class Made(val text: String, val words: Int, val characters: Int)

    fun make(): Made {
        val random = Random(seed)
        val wanted = count.coerceIn(1, unit.most)
        fun sentences(count: Int, isClassic: Boolean) = (0 until count).joinToString(" ") { if (isClassic && it == 0) CLASSIC else random.sentence() }
        val paragraphs = when (unit) {
            Unit.PARAGRAPHS -> (0 until wanted).map { sentences(3 + random.below(4), startsClassic && it == 0) }
            Unit.SENTENCES -> listOf(sentences(wanted, startsClassic))
            Unit.WORDS -> listOf((0 until wanted).joinToString(" ") { if (startsClassic && it < classicWords.size) classicWords[it] else random.word() })
        }
        val plain = paragraphs.joinToString("\n\n")
        val text = if (wrapsInTags) paragraphs.joinToString("\n\n") { "<p>$it</p>" } else plain
        return Made(text, TextCounts.words(plain), text.length)
    }

    /** The site's own small generator (Lehmer's, with 16807), so a seed gives the same text here. */
    private class Random(seed: Int) {
        private var state = (seed % MODULUS).let { if (it == 0L) 1L else it }

        private fun next(): Double {
            state = state * 16807 % MODULUS
            return state.toDouble() / MODULUS
        }

        fun below(limit: Int) = (next() * limit).toInt()
        fun word() = words[below(words.size)]

        /** 6 to 16 words, sometimes with a comma. */
        fun sentence(): String {
            val count = 6 + below(11)
            val made = MutableList(count) { word() }
            if (count > 9 && next() < 0.5) (3 + below(count - 6)).let { made[it] += "," }
            return made.joinToString(" ").replaceFirstChar(Char::uppercaseChar) + if (next() < 0.08) "?" else "."
        }
    }

    companion object {
        private const val MODULUS = 2_147_483_647L

        /** The number in what someone typed, in any script's digits. 0 if there is none. */
        fun number(typed: String) = typed.filter(Char::isDigit).fold(0) { number, digit -> minOf(number * 10 + Character.digit(digit, 10), 1_000_000) }

        const val CLASSIC = "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna aliqua."
        private val classicWords = "Lorem ipsum dolor sit amet consectetur adipiscing elit".split(" ")

        /** Some are in it more than once, so they come up more often. */
        private val words = """
            lorem ipsum dolor sit amet consectetur adipiscing elit sed do eiusmod tempor incididunt ut labore et dolore magna
            aliqua enim ad minim veniam quis nostrud exercitation ullamco laboris nisi aliquip ex ea commodo consequat duis
            aute irure in reprehenderit voluptate velit esse cillum fugiat nulla pariatur excepteur sint occaecat cupidatat non
            proident sunt culpa qui officia deserunt mollit anim id est laborum curabitur pretium tincidunt lacus nulla gravida
            orci a odio nullam varius turpis et commodo pharetra est eros bibendum elit nec luctus magna felis sollicitudin
            mauris integer in mauris eu nibh euismod gravida duis ac tellus et risus vulputate vehicula donec lobortis risus a
            elit etiam tempor ut ullamcorper ligula eu tempor congue eros est euismod turpis id tincidunt sapien risus a quam
            maecenas fermentum consequat mi donec fermentum pellentesque malesuada nulla a mi duis sapien sem aliquet nec
            commodo eget consequat quis neque aliquam faucibus elit ut dictum aliquet felis nisl adipiscing sapien sed
            malesuada diam lacus eget erat cras mollis scelerisque nunc nullam arcu aliquam consequat curabitur augue lorem
            dapibus quis laoreet et pretium ac nisi aenean magna nisl mollis quis molestie eu feugiat in orci in hac habitasse
            platea dictumst
        """.trim().split(Regex("\\s+"))
    }
}
