package tools.tinybench.android.desk

import android.content.res.Resources
import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random
import tools.tinybench.android.R
import tools.tinybench.android.job.Terms
import tools.tinybench.android.core.text.LetterCase
import tools.tinybench.android.core.text.LoremIpsum
import tools.tinybench.android.core.text.SlugMaker
import tools.tinybench.android.core.text.TextCleaner
import tools.tinybench.android.core.text.TextCounts

/** "no empty lines", "trimmed" and so on, as one sentence. */
internal fun joined(parts: List<String>) = parts.joinToString(", ").replaceFirstChar { it.titlecase(Locale.ROOT) }

internal fun Resources.count(plural: Int, count: Int) = getQuantityString(plural, count, count)

object WordCounter : Desk() {
    override val words = Words()

    override fun make(answers: Answers, work: Work): Made {
        val counts = TextCounts.of(answers[words], work.goOn)
        val say = work.say
        val number = NumberFormat.getIntegerInstance(work.locale)
        fun time(seconds: Int) = when {
            counts.words == 0 -> "–"
            seconds < 60 -> say.getString(R.string.seconds_short, seconds)
            else -> say.getString(R.string.minutes_short, (seconds / 60.0).roundToInt())
        }
        val rows = listOf(
            Block.Row(say.getString(R.string.without_spaces), number.format(counts.charactersWithoutSpaces), "without-spaces"),
            Block.Row(say.getString(R.string.sentences), number.format(counts.sentences), "sentences"),
            Block.Row(say.getString(R.string.paragraphs), number.format(counts.paragraphs), "paragraphs"),
            Block.Row(say.getString(R.string.reading_time), time(counts.readingTime), "reading-time"),
            Block.Row(say.getString(R.string.speaking_time), time(counts.speakingTime), "speaking-time"),
        )
        val big = listOf(say.getString(R.string.word_total) to number.format(counts.words), say.getString(R.string.characters) to number.format(counts.characters))
        val used = counts.mostUsed.map { Block.Row(it.word, number.format(it.times), "used-${it.word}") }
        val lines = (big + rows.map { it.name to it.value }).map { "${it.first}: ${it.second}" } +
            listOfNotNull(counts.mostUsed.takeIf { it.isNotEmpty() }?.joinToString { "${it.word} (${it.times})" }?.let { "${say.getString(R.string.most_used)}: $it" })
        return Made(
            listOfNotNull(
                Block.Big(big), Block.Rows(null, rows),
                if (used.isEmpty()) null else Block.Rows(say.getString(R.string.most_used), used, say.getString(R.string.most_used_note)),
            ),
            words = lines.joinToString("\n"),
            fact = "${say.count(R.plurals.words, counts.words)} · ${say.count(R.plurals.characters_count, counts.characters)}", fileWord = "counts",
        )
    }
}

object CaseConverter : Desk() {
    override val words = Words()

    override fun make(answers: Answers, work: Work): Made {
        val text = answers[words]
        val versions = LetterCase.entries.map { case ->
            Block.Version(case.beginning(text), case.name.lowercase(), Terms(work.say).of(case.title), work.say.getString(R.string.case_spoken, if (work.locale.language == "en") case.name.lowercase() else Terms(work.say).of(case.title)), canReplace = true) { case.convert(text, it) }
        }
        return Made(listOf(Block.Versions(work.say.getString(R.string.versions), null, versions, "")), fact = work.say.getString(R.string.tap_done), fileWord = "converted")
    }
}

object TextCleaning : Desk() {
    override val words = Words()
    private val tags = Switch("strip-tags", R.string.strip_tags)
    private val quotes = Switch("straighten-quotes", R.string.straighten_quotes)
    private val spaces = Switch("collapse-spaces", R.string.collapse_spaces, true)
    private val trim = Switch("trim", R.string.trim_lines, true)
    private val empty = Switch("empty-lines", R.string.empty_lines, true)
    private val duplicates = Switch("duplicates", R.string.duplicate_lines, true)
    private val capitals = Switch("ignore-capitals", R.string.ignore_capitals)
    private val order = Choice("order", R.string.sort, TextCleaner.Order.entries, TextCleaner.Order.AS_IS) {
        getString(when (it) { TextCleaner.Order.AS_IS -> R.string.dont_sort; TextCleaner.Order.A_TO_Z -> R.string.a_to_z; TextCleaner.Order.Z_TO_A -> R.string.z_to_a })
    }
    private val reverse = Switch("reverse", R.string.reverse_order)
    private val number = Switch("number", R.string.number_lines)

    override fun options(answers: Answers) = listOfNotNull(
        Section(R.string.in_each_line), tags, quotes, spaces, trim,
        // Only means something for duplicates.
        Section(R.string.remove_lines), empty, duplicates, capitals.takeIf { answers[duplicates] },
        Section(R.string.order_of_lines), order, reverse, number, Hint(R.string.cleaning_note),
    )

    private fun cleaner(answers: Answers) = TextCleaner(
        answers[tags], answers[quotes], answers[spaces], answers[trim], answers[empty], answers[duplicates], answers[capitals], answers[order], answers[reverse], answers[number],
    )

    override fun summary(answers: Answers, say: Resources): String {
        val parts = listOf(
            answers[tags] to R.string.no_tags, answers[quotes] to R.string.straight_quotes, answers[spaces] to R.string.single_spaces, answers[trim] to R.string.trimmed,
            answers[empty] to R.string.no_empty_lines, answers[duplicates] to R.string.no_duplicates, (answers[order] == TextCleaner.Order.A_TO_Z) to R.string.a_to_z,
            (answers[order] == TextCleaner.Order.Z_TO_A) to R.string.z_to_a, answers[reverse] to R.string.reversed, answers[number] to R.string.numbered,
        ).filter { it.first }.map { say.getString(it.second) }
        return if (parts.isEmpty()) say.getString(R.string.nothing_on) else joined(parts)
    }

    override fun make(answers: Answers, work: Work): Made {
        val sorting = Collator.getInstance(work.locale).apply { strength = Collator.SECONDARY; (this as? RuleBasedCollator)?.numericCollation = true }
        val clean = cleaner(answers).clean(answers[words], { one, other -> sorting.compare(one, other) }, work.goOn)
        val fact = work.say.getQuantityString(R.plurals.lines_in_out, clean.linesIn, clean.linesIn, clean.linesOut)
        return long(work, answers[words], clean.text, fact, R.string.nothing_left_options, "cleaned")
    }

    override fun afterReplacing(answers: Answers) = answers.with(reverse, false).with(number, false)
}

/** A result that is one text. */
internal fun long(work: Work, given: String, text: String, fact: String, nothing: Int, fileWord: String, before: List<Block> = emptyList()) = Made(
    before + Block.Long(work.say.getString(R.string.result), text, work.say.getString(if (given.isEmpty()) R.string.result_appears else nothing), fact.takeIf { given.isNotEmpty() }),
    words = text, text = text, fact = fact, fileWord = fileWord,
)

object Slugs : Desk() {
    override val words = Words()
    private val separator = Choice("separator", R.string.between_words, SlugMaker.Separator.entries, SlugMaker.Separator.HYPHEN) {
        getString(when (it) { SlugMaker.Separator.HYPHEN -> R.string.hyphen; SlugMaker.Separator.UNDERSCORE -> R.string.underscore; SlugMaker.Separator.DOT -> R.string.dot })
    }
    private val lowercase = Switch("lowercase", R.string.lowercase, true)
    private val small = Switch("small-words", R.string.drop_small_words)
    private val longest = Amount("longest", R.string.longest_length, 0..200, 0, 5) { if (it == 0) getString(R.string.no_limit) else count(R.plurals.characters_count, it) }

    override fun options(answers: Answers) = listOf(separator, lowercase, small, longest, Hint(R.string.longest_note))

    override fun summary(answers: Answers, say: Resources) = joined(listOfNotNull(
        say.getString(when (answers[separator]) { SlugMaker.Separator.HYPHEN -> R.string.hyphens; SlugMaker.Separator.UNDERSCORE -> R.string.underscores; SlugMaker.Separator.DOT -> R.string.dots }),
        say.getString(R.string.in_lowercase).takeIf { answers[lowercase] }, say.getString(R.string.no_small_words).takeIf { answers[small] },
        answers[longest].takeIf { it > 0 }?.let { say.getString(R.string.up_to, say.count(R.plurals.characters_count, it)) },
    ))

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val slugs = SlugMaker(answers[separator], answers[lowercase], answers[small], answers[longest]).slugs(answers[words], work.goOn)
        val count = say.count(R.plurals.slugs, slugs.count)
        val fact = if (slugs.skipped == 0) count else "$count, ${say.count(R.plurals.lines_skipped, slugs.skipped)}"
        val versions = slugs.first.mapIndexed { index, slug -> Block.Version(if (slug.length > 300) slug.take(300) + "…" else slug, "${index + 1}") { slug } }
        return Made(
            listOf(Block.Versions(
                say.getString(R.string.slugs_title), fact, versions, say.getString(if (answers[words].isEmpty()) R.string.type_titles else R.string.no_slugs),
                if (slugs.count > versions.size) say.getString(R.string.first_slugs, versions.size, slugs.count) else null,
            )),
            words = slugs.text, text = slugs.text, fact = fact, fileWord = "slugs", copyWords = if (slugs.count > 1) R.string.copy_all else null,
        )
    }
}

object Lorem : Desk() {
    private val unit = Choice("unit", R.string.make_what, LoremIpsum.Unit.entries, LoremIpsum.Unit.PARAGRAPHS) {
        getString(when (it) { LoremIpsum.Unit.PARAGRAPHS -> R.string.paragraphs; LoremIpsum.Unit.SENTENCES -> R.string.sentences; LoremIpsum.Unit.WORDS -> R.string.word_total })
    }
    // Each has a number of its own, so it starts with what is usual.
    private val counts = LoremIpsum.Unit.entries.associateWith { Amount("count-${it.name.lowercase()}", R.string.how_many, 1..it.most, it.usual) }
    private val classic = Switch("classic", R.string.start_classic, true)
    private val wrap = Switch("wrap", R.string.wrap_in_p)
    private object Seed : Hidden<Int>("seed", 7)

    override fun parts(answers: Answers) = listOf(
        unit, counts.getValue(answers[unit]), Hint { getString(R.string.up_to_number, answers[unit].most) }, classic, wrap,
        Act("new-text", R.string.new_text, R.drawable.ic_again) { it.with(Seed, Random.nextInt(1, 1_000_000_000)) },
    )

    override fun make(answers: Answers, work: Work): Made {
        val made = LoremIpsum(answers[unit], answers[counts.getValue(answers[unit])], answers[classic], answers[wrap], answers[Seed]).make()
        val fact = "${work.say.count(R.plurals.words, made.words)} · ${work.say.count(R.plurals.characters_count, made.characters)}"
        return Made(listOf(Block.Long(work.say.getString(R.string.result), made.text, "", fact)), words = made.text, fact = fact)
    }
}
