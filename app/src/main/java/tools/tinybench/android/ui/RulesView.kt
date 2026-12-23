package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import tools.tinybench.android.R
import tools.tinybench.android.core.pattern.PatternProblem
import tools.tinybench.android.core.pattern.PatternProblem.Kind
import tools.tinybench.android.core.text.FindReplace
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.Replacing

/**
 * Find and Replace's rules, above the result. The one that someone works on is open, and the others are a row each, so many rules don't
 * push the result away.
 */
@Composable
fun RulesView(job: DeskJob) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val tool = job.answers[Replacing.Rules]
    fun change(to: FindReplace) = job.set(Replacing.Rules, to)
    // Null while there is no result of these rules yet.
    val outcome = (job.made.extra as? Replacing.Outcome)?.takeIf { it.of.rules.map { rule -> rule.id } == tool.rules.map { rule -> rule.id } && !job.isUpdating }
    Label(R.string.rules)
    tool.rules.forEachIndexed { index, rule ->
        val step = outcome?.takeIf { it.of.rules[index] == rule }?.result?.steps?.getOrNull(index)
        val name = stringResource(R.string.rule_number, index + 1)
        if (rule.id == tool.current.id) {
            Column {
                if (tool.rules.size > 1) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(name, Modifier.semantics { heading() }, style = Theme.bodyStrong, color = Theme.ink)
                        SmallButton(stringResource(R.string.remove_rule), R.drawable.ic_delete, stringResource(R.string.remove, name), "remove-rule") { change(tool.removing()) }
                    }
                }
                TypedField(stringResource(R.string.find), "find", rule.find, { change(tool.changing(rule.copy(find = it))) }, hasNext = true) { RuleOutcome(rule, step) }
                TypedField(stringResource(R.string.replace_with), "replace-with", rule.replace, { change(tool.changing(rule.copy(replace = it))) })
            }
        } else {
            BlockButton({
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                    Text(name, style = Theme.smallStrong, color = Theme.ink)
                    Text(if (rule.find.isEmpty()) "–" else "${short(rule.find)} → ${short(rule.replace)}", style = Theme.body.copy(fontFamily = FontFamily.Monospace), color = Theme.ink)
                    RuleOutcome(rule, step, isShort = true)
                }
            }, Modifier.testTag("rule-${index + 1}"), { change(tool.copy(shown = index)) })
        }
    }
    BlockButton(stringResource(R.string.add_rule), Modifier.testTag("add-rule"), R.drawable.ic_add) { change(tool.adding()) }
    if (tool.rules.size > 1) Text(stringResource(R.string.rules_note), style = Theme.small, color = Theme.muted)
}

private fun short(words: String) = words.replace("\n", "↵").let { if (it.length > 40) it.take(if (it[39].isHighSurrogate()) 39 else 40) + "…" else it }

/** How often it matches, or why it can't be used. */
@Composable
private fun RuleOutcome(rule: FindReplace.Rule, step: FindReplace.Step?, isShort: Boolean = false) {
    val isWrong = rule.isOn && step?.problem != null
    val words = when {
        !rule.isOn -> stringResource(if (isShort) R.string.off else R.string.rule_off)
        rule.find.isEmpty() -> stringResource(if (isShort) R.string.nothing_to_find else R.string.type_find)
        step == null -> stringResource(R.string.looking)
        step.problem != null -> if (isShort) stringResource(R.string.rule_broken) else patternProblem(step.problem)
        step.count == 0 -> stringResource(R.string.no_matches)
        else -> pluralStringResource(R.plurals.matches, step.count, step.count)
    }
    Text(words, Modifier.testTag(if (isShort) "outcome" else "matches").semantics { liveRegion = LiveRegionMode.Polite }, style = Theme.small, color = if (isWrong) Theme.danger else Theme.muted)
}

/** The rarer choices of the open rule, and the one for all rules. */
@Composable
fun RuleChoices(job: DeskJob) {
    val tool = job.answers[Replacing.Rules]
    val rule = tool.current
    fun change(new: FindReplace.Rule) = job.set(Replacing.Rules, tool.changing(new))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label(if (tool.rules.size > 1) stringResource(R.string.rule_number, tool.rules.indexOf(rule) + 1) else stringResource(R.string.this_rule))
        Column(Modifier.testTag("match-case")) { Toggle(stringResource(R.string.match_case), rule.matchesCase) { change(rule.copy(matchesCase = it)) } }
        Column(Modifier.testTag("whole-words")) { Toggle(stringResource(R.string.whole_words), rule.wholeWords) { change(rule.copy(wholeWords = it)) } }
        Column(Modifier.testTag("pattern")) { Toggle(stringResource(R.string.regular_expression), rule.isPattern) { change(rule.copy(isPattern = it)) } }
        if (rule.isPattern) {
            Text(stringResource(R.string.pattern_help), style = Theme.small, color = Theme.muted)
            Text(stringResource(R.string.pattern_help_replace), style = Theme.small, color = Theme.muted)
        }
        Column(Modifier.testTag("rule-on")) { Toggle(stringResource(R.string.use_rule), rule.isOn) { change(rule.copy(isOn = it)) } }
        Label(R.string.all_rules)
        Column(Modifier.testTag("escapes")) { Toggle(stringResource(R.string.read_escapes), tool.readsEscapes) { job.set(Replacing.Rules, tool.copy(readsEscapes = it)) } }
    }
}

/** The text around one match of the open rule, with all matches in it marked. */
@Composable
fun MatchesView(matches: FindReplace.Matches) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    var current by remember(matches) { mutableIntStateOf(0) }
    Label(R.string.matches_title)
    val count = matches.ranges.size
    MarkedText(remember(matches, current) { matches.beginning(at = current) }.map { it.words to it.isMatch }, "marked")
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(stringResource(R.string.match_of, current + 1, count), Modifier.testTag("match-place"), style = Theme.small, color = Theme.muted)
        if (count > 1) SmallButton(stringResource(R.string.next_match), R.drawable.ic_down, stringResource(R.string.next_match), "next-match") { current = (current + 1) % count }
    }
}

/** A text with some parts marked. */
@Composable
fun MarkedText(parts: List<Pair<String, Boolean>>, tag: String) {
    val look = SpanStyle(Theme.background, background = Theme.ink, fontWeight = FontWeight.Bold)
    Text(
        buildAnnotatedString { for ((words, isMarked) in parts) if (isMarked) withStyle(look) { append(words) } else append(words) },
        Modifier.fillMaxWidth().background(Theme.surface).border(Theme.rule, Theme.ink).padding(12.dp).testTag(tag), style = Theme.body, color = Theme.ink,
    )
}

/** What to do about it. */
@Composable
fun patternProblem(problem: PatternProblem): String = when (problem.kind) {
    Kind.OPEN_GROUP -> stringResource(R.string.pattern_open_group)
    Kind.STRAY_CLOSING -> stringResource(R.string.pattern_stray_closing)
    Kind.OPEN_SET -> stringResource(R.string.pattern_open_set)
    Kind.ENDS_IN_BACKSLASH -> stringResource(R.string.pattern_ends_in_backslash)
    Kind.BACKWARDS -> stringResource(R.string.pattern_backwards)
    Kind.BAD_NAME -> stringResource(R.string.pattern_bad_name)
    Kind.BARE_SIGN -> stringResource(R.string.pattern_bare_sign, problem.part)
    Kind.NOTHING_TO_REPEAT -> stringResource(R.string.pattern_nothing_to_repeat, problem.part)
    Kind.UNKNOWN_ESCAPE -> stringResource(R.string.pattern_unknown_escape, problem.part)
    Kind.UNKNOWN_PROPERTY -> stringResource(R.string.pattern_unknown_property, problem.part)
    Kind.UNKNOWN_GROUP -> stringResource(R.string.pattern_unknown_group, problem.part)
    Kind.SAME_NAME -> stringResource(R.string.pattern_same_name, problem.part)
    Kind.OTHER_KIND -> stringResource(R.string.pattern_other_kind, problem.part)
    Kind.TOO_SLOW -> stringResource(R.string.pattern_too_slow)
    Kind.TOO_BIG -> stringResource(R.string.pattern_too_big)
    Kind.RESULT_TOO_LONG -> stringResource(R.string.pattern_result_too_long)
}
