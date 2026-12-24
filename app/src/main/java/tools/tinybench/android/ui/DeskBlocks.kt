package tools.tinybench.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.desk.Block
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.job.Exporting

@Composable
fun Blocks(job: DeskJob, blocks: List<Block>) {
    for (block in blocks) when (block) {
        is Block.Big -> BigNumbers(block)
        is Block.Rows -> RowsView(job, block)
        is Block.Long -> LongResult(job, block)
        is Block.Versions -> VersionsView(job, block)
        is Block.Trouble -> Text(block.text, Modifier.testTag("trouble").semantics { liveRegion = LiveRegionMode.Polite }, style = Theme.bodyStrong, color = Theme.danger)
        is Block.Good -> Text(block.text, Modifier.testTag("good").semantics { liveRegion = LiveRegionMode.Polite }, style = Theme.bodyStrong, color = Theme.success)
        is Block.Note -> Text(block.text, Modifier.testTag("note"), style = Theme.small, color = Theme.muted)
        is Block.Picture -> if (block.isPage) Image(block.bitmap.asImageBitmap(), block.description, Modifier.testTag("picture").fillMaxWidth().border(Theme.rule, Theme.ink), contentScale = ContentScale.FillWidth, filterQuality = FilterQuality.Medium)
        else Box(Modifier.fillMaxWidth().border(Theme.rule, Theme.ink).background(Theme.surface).padding(16.dp), Alignment.Center) {
            Image(block.bitmap.asImageBitmap(), block.description, Modifier.testTag("picture").heightIn(max = 320.dp), filterQuality = if (block.bitmap.width < 400) FilterQuality.None else FilterQuality.Medium)
        }
        is Block.Table -> TableView(block)
        is Block.Drawn -> block.content(job)
    }
}

@Composable
private fun BigNumbers(block: Block.Big) {
    val number: @Composable (Pair<String, String>, Modifier) -> Unit = { (name, value), modifier ->
        Column(modifier.semantics(mergeDescendants = true) { }.testTag("big-$name")) {
            // A long number gets smaller instead of breaking in two.
            BasicText(value, style = Theme.display(44, -0.04).copy(color = Theme.ink), maxLines = 1, autoSize = TextAutoSize.StepBased(14.sp, 44.sp, 1.sp))
            Text(name, style = Theme.smallStrong, color = Theme.muted)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        for (row in block.numbers.chunked(if (isLargeText) 1 else 2)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) { for (one in row) number(one, Modifier.weight(1f)) }
        }
        Rule()
    }
}

@Composable
private fun RowsView(job: DeskJob, block: Block.Rows) = Column {
    if (block.title != null) Label(block.title)
    for (row in block.rows) {
        Column(Modifier.testTag("row-${row.id}")) {
            val value: @Composable (Modifier) -> Unit = {
                Text(row.value.ifEmpty { "–" }, it.testTag("value-${row.id}"), style = Theme.bodyStrong, color = Theme.ink)
            }
            if (block.canCopy) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(row.name, style = Theme.smallStrong, color = Theme.muted)
                        SelectionContainer { value(Modifier) }
                    }
                    if (row.value.isNotEmpty()) CopyButton(job, row.name, "copy-${row.id}", isShort = true) { row.value }
                }
            } else if (isLargeText || row.name.length + row.value.length > 34) {
                Column(Modifier.fillMaxWidth().padding(vertical = 11.dp).semantics(mergeDescendants = true) { }) {
                    Text(row.name, style = Theme.body, color = Theme.ink)
                    value(Modifier)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 11.dp).semantics(mergeDescendants = true) { }, Arrangement.SpaceBetween) {
                    Text(row.name, Modifier.weight(1f, false), style = Theme.body, color = Theme.ink)
                    value(Modifier.padding(start = 12.dp))
                }
            }
            Rule(1.dp, Theme.row)
        }
    }
    if (block.note != null) Text(block.note, Modifier.padding(top = 10.dp), style = Theme.small, color = Theme.muted)
}

/** Says "Copied" until the result changes. */
@Composable
fun CopyButton(job: DeskJob, name: String, tag: String, isShort: Boolean = false, words: suspend () -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf<Int?>(null) }
    val isCopied = copied == job.number
    val copy = { scope.launch { runCatching { Exporting.copy(context, words(), job.made.isSecret) }.onSuccess { copied = job.number }.onFailure { job.problem = R.string.cant_copy } }; Unit }
    val says = stringResource(if (isCopied) R.string.copied else R.string.copy)
    if (isShort) SymbolButton(if (isCopied) R.drawable.ic_check else R.drawable.ic_copy, "$says, $name", Modifier.testTag(tag), copy)
    else SmallButton(says, if (isCopied) R.drawable.ic_check else R.drawable.ic_copy, "$says, $name", tag, onClick = copy)
}

/** A button of words, for many next to each other. */
@Composable
fun SmallButton(text: String, symbol: Int, spoken: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, Modifier.testTag(tag).semantics { contentDescription = spoken }, enabled, RectangleShape, contentPadding = PaddingValues(0.dp)) {
        SymbolText(text, symbol, if (enabled) Theme.ink else Theme.muted, Theme.smallStrong)
    }

@Composable
private fun VersionsView(job: DeskJob, block: Block.Versions) = Column {
    Label(block.title)
    if (block.versions.isEmpty()) {
        NoResult(block.nothing, Modifier.padding(top = 10.dp))
        return@Column
    }
    if (block.fact != null) Text(block.fact, Modifier.padding(top = 10.dp).testTag("result-fact"), style = Theme.bodyStrong, color = Theme.ink)
    for (version in block.versions) {
        val spoken = version.spoken ?: version.name ?: version.beginning
        Column(Modifier.padding(top = 14.dp).semantics(mergeDescendants = true) { contentDescription = "$spoken: ${version.beginning}" }.testTag("result-${version.id}"), Arrangement.spacedBy(4.dp)) {
            if (version.name != null) Text(version.name, style = Theme.smallStrong, color = Theme.muted)
            Text(version.beginning.ifEmpty { "–" }, style = if (version.isCode) codeStyle else Theme.body, color = Theme.ink)
        }
        if (version.beginning.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                CopyButton(job, spoken, "copy-${version.id}") { job.words(version) }
                if (version.canReplace) {
                    val words = stringResource(R.string.replace_text)
                    SmallButton(words, R.drawable.ic_text, "$words, $spoken", "replace-${version.id}") { job.replaceWith(version) }
                }
            }
        }
        Rule(1.dp, Theme.row)
    }
    if (block.note != null) Text(block.note, Modifier.padding(top = 10.dp), style = Theme.small, color = Theme.muted)
}

/** In the place of a result: why there is none. */
@Composable
fun NoResult(words: String, modifier: Modifier = Modifier) = Text(
    words, modifier.fillMaxWidth().background(Theme.surface).border(Theme.rule, Theme.ink).heightIn(min = 72.dp).padding(12.dp).testTag("no-result"), style = Theme.body, color = Theme.muted,
)

/** A result that is one text. The beginning is in the page, and the rest opens over it. */
@Composable
private fun LongResult(job: DeskJob, block: Block.Long) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Label(block.title)
    if (block.fact != null) Text(block.fact, Modifier.testTag("result-fact"), style = Theme.bodyStrong, color = Theme.ink)
    if (block.text.isEmpty()) return@Column NoResult(block.nothing)
    val beginning = remember(block.text) { beginning(block.text) }
    val id = "all-${block.title}"
    Text(
        beginning, Modifier.fillMaxWidth().background(Theme.surface).border(Theme.rule, Theme.ink).clickable(role = Role.Button) { job.open = id }.padding(12.dp).testTag("result-text"),
        style = if (block.isCode) codeStyle else Theme.body, color = Theme.ink,
    )
    if (beginning.length != block.text.length) BlockButton(stringResource(R.string.view_all), Modifier.testTag("view-all"), R.drawable.ic_eye) { job.open = id }
    if (job.open == id) {
        FullScreen(R.string.result, { job.open = null }) { AllText(block.text, block.isCode) }
    }
}

private fun beginning(text: String, lines: Int = 10, characters: Int = 400): String {
    val start = text.take(characters).split('\n')
    val short = start.take(lines).joinToString("\n")
    return if (short.length == text.length) text else short.trimEnd().let { if (it.last().isHighSurrogate()) it.dropLast(1) else it } + "…"
}

/** All of a text. Only the lines on screen are laid out, as it can be a whole book. */
@Composable
fun AllText(text: String, isCode: Boolean = false) {
    val lines by produceState(emptyList<String>(), text) { value = withContext(Dispatchers.Default) { text.split('\n').flatMap(::pieces) } }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().testTag("all-text"), contentPadding = PaddingValues(20.dp)) {
            items(lines) { Text(it, Modifier.fillMaxWidth(), style = if (isCode) codeStyle else Theme.body, color = Theme.ink) }
        }
    }
}

/** One line can be the whole text, which would take forever to lay out. */
private fun pieces(line: String): List<String> {
    if (line.length < 3000) return listOf(line)
    val pieces = mutableListOf<String>()
    var start = 0
    while (start < line.length) {
        var end = minOf(start + 2000, line.length)
        if (end < line.length) end = line.lastIndexOf(' ', end).takeIf { it > start }?.plus(1) ?: if (line[end].isLowSurrogate()) end - 1 else end
        pieces += line.substring(start, end)
        start = end
    }
    return pieces
}

@Composable
private fun TableView(block: Block.Table) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (block.title != null) Label(block.title)
    Row(Modifier.horizontalScroll(rememberScrollState()).testTag("table").border(Theme.rule, Theme.ink).background(Theme.surface)) {
        for (column in block.head.indices) {
            // As wide as its widest cell, so the heads have no gaps.
            Column(Modifier.width(IntrinsicSize.Max)) {
                for ((index, cell) in (listOf(block.head[column]) + block.rows.map { it.getOrElse(column) { "" } }).withIndex()) {
                    Text(
                        cell.ifEmpty { " " }, Modifier.widthIn(min = 56.dp, max = 260.dp).fillMaxWidth().background(if (index == 0) Theme.sunken else Theme.surface).padding(horizontal = 10.dp, vertical = 8.dp),
                        style = if (index == 0) Theme.smallStrong else Theme.small, color = Theme.ink, maxLines = 1,
                    )
                }
            }
        }
    }
}
