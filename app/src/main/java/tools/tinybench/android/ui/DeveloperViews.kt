package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tools.tinybench.android.R
import tools.tinybench.android.core.data.FileMode
import tools.tinybench.android.core.data.LineChanges
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.Field
import tools.tinybench.android.desk.ModeCalculator

/** A few things to try in a field, by name. */
@Composable
fun Presets(job: DeskJob, field: Field<String>, all: List<Pair<String, String>>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for ((name, value) in all) {
        val isNow = job.answers[field] == value
        Box(
            Modifier.testTag("preset-$value").defaultMinSize(minHeight = 48.dp).background(if (isNow) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)
                .clickable(role = Role.Button) { job.set(field, value) }.padding(horizontal = 12.dp), Alignment.Center,
        ) { Text(name, style = Theme.smallStrong, color = if (isNow) Theme.background else Theme.ink) }
    }
}

/** Who may do what, to tap. */
@Composable
fun ModeGrid(job: DeskJob, special: List<Pair<Int, Int>>) {
    val mode = ModeCalculator.read(job.answers) ?: FileMode(0)
    val rights = listOf(4 to R.string.chmod_read, 2 to R.string.chmod_write, 1 to R.string.chmod_execute)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Text("", Modifier.weight(1.3f))
            for ((_, name) in rights) WordText(stringResource(name), Theme.smallStrong, Theme.muted, Modifier.weight(1f), TextAlign.Start)
            Text(stringResource(R.string.chmod_digit), Modifier.weight(0.7f), style = Theme.smallStrong, color = Theme.muted, maxLines = 1)
        }
        listOf(R.string.chmod_owner, R.string.chmod_group, R.string.chmod_others).forEachIndexed { who, name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                WordText(stringResource(name), Theme.bodyStrong, Theme.ink, Modifier.weight(1.3f), TextAlign.Start)
                for ((what, right) in rights) {
                    val spoken = stringResource(R.string.chmod_may, stringResource(name), stringResource(right))
                    val isOn = mode.has(who, what)
                    Box(
                        Modifier.weight(1f).padding(end = 8.dp).testTag("may-$who-$what").defaultMinSize(minHeight = 48.dp).background(if (isOn) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)
                            .toggleable(isOn, role = Role.Checkbox) { ModeCalculator.change(job, mode.toggled(who, what)) }.semantics { contentDescription = spoken }, Alignment.Center,
                    ) { if (isOn) Icon(painterResource(R.drawable.ic_check), null, tint = Theme.background) }
                }
                Text("${mode.digit(who)}", Modifier.weight(0.7f), style = Theme.bodyStrong, color = Theme.ink)
            }
        }
        for ((what, name) in special) Box(Modifier.testTag("special-$what")) { Toggle(stringResource(name), mode.hasSpecial(what)) { ModeCalculator.change(job, mode.toggledSpecial(what)) } }
    }
}

/** What changed, with the numbers of the lines. The first ones are in the page, and the rest opens over it. */
@Composable
fun ChangesView(job: DeskJob, changes: LineChanges) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Label(R.string.diff_title)
    Text(job.made.fact, Modifier.testTag("result-fact"), style = Theme.bodyStrong, color = Theme.ink)
    val digits = changes.lines.maxOf { maxOf(it.before ?: 0, it.after ?: 0) }.toString().length
    Column(Modifier.fillMaxWidth().border(Theme.rule, Theme.ink).background(Theme.surface).padding(Theme.rule).testTag("changes")) { for (line in changes.lines.take(SHOWN)) ChangeLine(line, digits) }
    if (changes.lines.size > SHOWN) BlockButton(stringResource(R.string.view_all), Modifier.testTag("view-all"), R.drawable.ic_eye) { job.open = "changes" }
    if (job.open == "changes") FullScreen(R.string.diff_title, { job.open = null }) {
        LazyColumn(Modifier.fillMaxSize().testTag("all-changes")) { items(changes.lines) { ChangeLine(it, digits) } }
    }
}
private const val SHOWN = 60

@Composable
private fun ChangeLine(line: LineChanges.Line, digits: Int) {
    val tint = if (line.isAdded) Theme.success else if (line.isRemoved) Theme.danger else null
    val says = when { line.isAdded -> stringResource(R.string.diff_added) + ": "; line.isRemoved -> stringResource(R.string.diff_removed) + ": "; else -> "" } + line.text
    Row(Modifier.fillMaxWidth().background(tint?.copy(alpha = 0.16f) ?: Theme.surface).clearAndSetSemantics { contentDescription = says }.padding(horizontal = 8.dp, vertical = 3.dp), Arrangement.spacedBy(8.dp)) {
        for (number in listOf(line.before, line.after)) Text((number?.toString() ?: "").padStart(digits), Modifier.widthIn(min = 8.dp), style = codeStyle, color = Theme.muted, maxLines = 1)
        Text(if (line.isAdded) "+" else if (line.isRemoved) "−" else " ", style = codeStyle, color = tint ?: Theme.ink)
        Text(line.text.ifEmpty { " " }.let { if (it.length > 2000) it.take(2000) + "…" else it }, Modifier.weight(1f), style = codeStyle, color = Theme.ink)
    }
}
