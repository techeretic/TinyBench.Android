package tools.tinybench.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tools.tinybench.android.R
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.TableViewer

/** A button in a result. */
@Composable
fun DrawnButton(@StringRes text: Int, tag: String, @DrawableRes symbol: Int? = null, onClick: () -> Unit) = BlockButton(stringResource(text), Modifier.testTag(tag), symbol, onClick = onClick)

/** Something that opens for changes: its name, and what it is like now. */
@Composable
fun Opener(name: String, about: String, tag: String, open: () -> Unit) = BlockButton({
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
        Text(name, style = Theme.bodyStrong, color = Theme.ink)
        Text(about, style = Theme.small, color = Theme.muted)
    }
}, Modifier.testTag(tag), open)

private const val SHOWN = 20
private const val MOST_COLUMNS = 60

/** A table whose heads sort it. The first rows are in the page, and all of them open over it. */
@Composable
fun TableSheet(job: DeskJob, sheet: TableViewer.Sheet) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Label(R.string.csv_table)
    val scale = LocalDensity.current.fontScale
    // Only the first rows say how wide a column is: measuring all of them would take too long.
    val widths = remember(sheet, scale) { sheet.names.take(MOST_COLUMNS).mapIndexed { column, name -> ((maxOf(name.length + 3, sheet.rows.take(100).maxOfOrNull { it.getOrElse(column) { "" }.length } ?: 0) * 7.6f + 22) * scale).dp.coerceIn(64.dp, 260.dp * scale) } }
    val number = remember(sheet, scale) { (((sheet.numbers.maxOrNull() ?: 0).toString().length * 8f + 20) * scale).dp }
    val sort = { column: Int -> TableViewer.sort(job, column) }
    Column(Modifier.horizontalScroll(rememberScrollState()).testTag("sheet").border(Theme.rule, Theme.ink).background(Theme.surface)) {
        Head(sheet, widths, number, sort)
        for (index in 0 until minOf(SHOWN, sheet.rows.size)) Cells(sheet, index, widths, number)
    }
    Text(stringResource(R.string.csv_sort_note), style = Theme.small, color = Theme.muted)
    if (sheet.names.size > MOST_COLUMNS) Text(stringResource(R.string.csv_wide, MOST_COLUMNS, sheet.names.size), style = Theme.small, color = Theme.muted)
    if (sheet.rows.size > SHOWN) BlockButton(stringResource(R.string.view_all), Modifier.testTag("view-all"), R.drawable.ic_eye) { job.open = "sheet" }
    if (job.open == "sheet") FullScreen(R.string.csv_table, { job.open = null }) {
        Column(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            Head(sheet, widths, number, sort)
            LazyColumn(Modifier.weight(1f).width(widths.fold(number) { all, one -> all + one }).testTag("all-rows")) { items(sheet.rows.size) { Cells(sheet, it, widths, number) } }
        }
    }
}

@Composable
private fun Head(sheet: TableViewer.Sheet, widths: List<Dp>, number: Dp, sort: (Int) -> Unit) = Row(Modifier.background(Theme.sunken)) {
    Text("", Modifier.width(number))
    widths.forEachIndexed { column, width ->
        val state = when (sheet.sortedBy) { column + 1 -> stringResource(R.string.csv_ascending); -(column + 1) -> stringResource(R.string.csv_descending); else -> "" }
        val spoken = stringResource(R.string.csv_sort, sheet.names[column])
        Row(
            Modifier.width(width).heightIn(min = 48.dp).testTag("sort-${column + 1}").clickable(role = Role.Button) { sort(column) }.semantics { contentDescription = spoken; stateDescription = state }.padding(horizontal = 10.dp),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            Text(sheet.names[column], Modifier.weight(1f, false), style = Theme.smallStrong, color = Theme.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (state.isNotEmpty()) Text(if (sheet.sortedBy > 0) "↑" else "↓", style = Theme.smallStrong, color = Theme.ink)
        }
    }
}

@Composable
private fun Cells(sheet: TableViewer.Sheet, index: Int, widths: List<Dp>, number: Dp) = Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${sheet.numbers[index]}", Modifier.width(number).padding(horizontal = 8.dp, vertical = 8.dp), style = Theme.small, color = Theme.muted, maxLines = 1)
        widths.forEachIndexed { column, width ->
            val cell = sheet.rows[index].getOrElse(column) { "" }
            Text(if (cell.length > 200) cell.take(200) else cell, Modifier.width(width).padding(horizontal = 10.dp, vertical = 8.dp), style = Theme.small, color = Theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Rule(1.dp, Theme.row)
}
