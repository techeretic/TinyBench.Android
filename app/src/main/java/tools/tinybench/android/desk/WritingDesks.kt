package tools.tinybench.android.desk

import android.content.res.Resources
import tools.tinybench.android.R
import tools.tinybench.android.core.markdown.MarkdownPage
import tools.tinybench.android.core.text.FindReplace
import tools.tinybench.android.ui.DraftNote
import tools.tinybench.android.ui.MarkdownPreview
import tools.tinybench.android.ui.MatchesView
import tools.tinybench.android.ui.RuleChoices
import tools.tinybench.android.ui.RulesView

/** Find and Replace. */
object Replacing : Desk() {
    override val words = Words()
    object Rules : Hidden<FindReplace>("rules", FindReplace())

    /** What the rules did, for their part of the screen. */
    class Outcome(val result: FindReplace.Result, val of: FindReplace)

    override fun parts(answers: Answers) = listOf(Drawn { RulesView(it) })
    override fun options(answers: Answers) = listOf(Drawn { RuleChoices(it) })

    override fun summary(answers: Answers, say: Resources): String {
        val tool = answers[Rules]
        val rule = tool.current
        return listOfNotNull(
            say.getString(if (rule.isPattern) R.string.regular_expression else R.string.plain_text), say.getString(if (rule.matchesCase) R.string.match_case_short else R.string.any_case),
            say.getString(R.string.whole_words_short).takeIf { rule.wholeWords }, say.getString(R.string.reads_escapes).takeIf { tool.readsEscapes },
        ).joinToString(", ")
    }

    override fun make(answers: Answers, work: Work): Made {
        val tool = answers[Rules]
        val result = tool.run(answers[words], goOn = work.goOn)
        val skipped = result.steps.count { it.problem != null }
        val count = work.say.count(R.plurals.replacements, result.count)
        val fact = if (skipped == 0) count else "$count, ${work.say.count(R.plurals.rules_skipped, skipped)}"
        val matches = if (result.matches.ranges.isEmpty()) emptyList() else listOf(Block.Drawn { MatchesView(result.matches) })
        return long(work, answers[words], result.text, fact, R.string.nothing_left_rules, "replaced", matches).copy(extra = Outcome(result, tool))
    }

    override fun afterReplacing(answers: Answers) = answers.with(Rules, answers[Rules].turnedOff())
}

object MarkdownEditor : Desk() {
    override val words = Words(hint = R.string.markdown_hint)
    override val keepsDraft get() = true

    override fun parts(answers: Answers) = listOf(Drawn { DraftNote(it) })

    override fun make(answers: Answers, work: Work): Made {
        val text = answers[words]
        val page = MarkdownPage(text, work.goOn)
        val name = page.fileName(null)
        return Made(
            listOf(Block.Drawn { MarkdownPreview(it, page.rows) }), words = page.html, fact = work.say.count(R.plurals.words, page.words), fileWord = "page",
            files = listOf(
                MadeFile("$name.md", "text/markdown", R.string.markdown_file) { it.write(text.toByteArray()) },
                MadeFile("$name.html", "text/html", R.string.web_page) { it.write(page.document.toByteArray()) },
            ),
            copyWords = R.string.copy_html,
        )
    }
}
