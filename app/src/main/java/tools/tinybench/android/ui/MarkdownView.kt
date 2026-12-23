package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import tools.tinybench.android.R
import tools.tinybench.android.core.markdown.Markdown
import tools.tinybench.android.core.markdown.Row as Piece
import tools.tinybench.android.core.markdown.Run
import tools.tinybench.android.desk.DeskJob

/** How a text in Markdown looks. Nothing is loaded: a picture is its description, and a link opens in its own app after a tap. */
@Composable
fun MarkdownPreview(job: DeskJob, rows: List<Piece>) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Label(R.string.preview)
    if (rows.isEmpty()) return@Column NoResult(stringResource(R.string.preview_appears))
    Column(Modifier.testTag("preview").fillMaxWidth().background(Theme.surface).border(Theme.rule, Theme.ink).padding(16.dp)) {
        for (row in rows.take(MOST_IN_PAGE)) PieceView(row)
    }
    if (rows.size > MOST_IN_PAGE) {
        BlockButton(stringResource(R.string.view_all), Modifier.testTag("view-all"), R.drawable.ic_eye) { job.open = "preview" }
        if (job.open == "preview") {
            FullScreen(R.string.preview, { job.open = null }) {
                // Only the rows in sight are made.
                LazyColumn(Modifier.fillMaxSize().testTag("all-preview"), contentPadding = PaddingValues(20.dp)) { items(rows, { it.id }) { PieceView(it) } }
            }
        }
    }
}

private const val MOST_IN_PAGE = 30

@Composable
private fun PieceView(piece: Piece) {
    val space = when {
        piece.id == 0 || piece.isContinued -> 0.dp
        piece.isClose -> 6.dp
        piece.content is Piece.Content.Heading -> 22.dp
        else -> 14.dp
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // At the largest sizes the words need the room.
        val edges = if (isLargeText) piece.edges.takeLast(2) else piece.edges
        for ((index, edge) in edges.withIndex()) {
            when (edge) {
                // A quote starts at its first words, not at the end of what is above it.
                Piece.Edge.Quote -> Box(Modifier.padding(top = if (edges.size - index <= piece.newEdges) space else 0.dp, end = 14.dp).width(3.dp).fillMaxHeight().background(Theme.ink))
                is Piece.Edge.Item -> Box(Modifier.width((24 + 10 * maxOf(0, edge.digits - 1)).dp).padding(top = space)) {
                    val marker = piece.marker
                    if (index == edges.lastIndex && marker != null) {
                        val done = stringResource(if ((marker as? Piece.Marker.Task)?.isDone == true) R.string.task_done else R.string.task_open)
                        Text(
                            when (marker) { Piece.Marker.Bullet -> "•"; is Piece.Marker.Number -> "${marker.number}."; is Piece.Marker.Task -> if (marker.isDone) "☑" else "☐" },
                            if (marker is Piece.Marker.Task) Modifier.semantics { contentDescription = done } else Modifier, style = Theme.body, color = Theme.ink, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
        Box(Modifier.weight(1f).padding(top = space)) { ContentView(piece.content) }
    }
}

@Composable
private fun ContentView(content: Piece.Content) {
    when (content) {
        is Piece.Content.Heading -> Words(content.runs, Theme.display(listOf(32, 26, 21, 18, 16, 15)[(content.level - 1).coerceIn(0, 5)]), Modifier.semantics { heading() })
        is Piece.Content.Words -> Words(content.runs, Theme.body)
        is Piece.Content.Code -> Column(Modifier.fillMaxWidth().background(Theme.sunken)) {
            if (content.language != null) Text(content.language, Modifier.padding(start = 12.dp, top = 12.dp), style = Theme.eyebrow, color = Theme.ink, maxLines = 1)
            Text(content.code.ifEmpty { " " }, Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), style = codeStyle, color = Theme.ink, softWrap = false)
        }
        is Piece.Content.Table -> TableView(content)
        Piece.Content.Rule -> Box(Modifier.padding(vertical = 8.dp)) { Rule() }
    }
}

@Composable
private fun Words(runs: List<Run>, style: TextStyle, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val sunken = Theme.sunken
    val muted = Theme.muted
    Text(
        buildAnnotatedString {
            for (run in runs) {
                val look = SpanStyle(
                    fontWeight = if (run.isStrong) FontWeight.Bold else null, fontStyle = if (run.isEmphasis) FontStyle.Italic else null, fontFamily = if (run.isCode) FontFamily.Monospace else null,
                    background = if (run.isCode) sunken else androidx.compose.ui.graphics.Color.Unspecified, color = if (run.isPicture) muted else androidx.compose.ui.graphics.Color.Unspecified,
                    textDecoration = if (run.isStruck) TextDecoration.LineThrough else null,
                )
                // A picture isn't shown, so it says that it is one.
                val words = if (run.isPicture) resources.getString(R.string.picture_of, run.text) else run.text
                val link = run.link?.takeIf(Markdown::isSafe)
                if (link == null) withStyle(look) { append(words) }
                else withLink(LinkAnnotation.Url(link, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { withStyle(look) { append(words) } }
            }
        },
        modifier, style = style, color = Theme.ink,
    )
}

@Composable
private fun TableView(table: Piece.Content.Table) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    // Columns keep the width of their widest cell, so each is a column of its own, with rows of one height.
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        val widths = remember(table) {
            table.header.indices.map { column ->
                (listOf(table.header) + table.rows).maxOf { row -> row.getOrNull(column).orEmpty().sumOf { it.text.length } }.coerceIn(3, 28) * 9 + 20
            }
        }
        for ((number, row) in (listOf(table.header) + table.rows).withIndex()) {
            Row {
                for ((column, cell) in row.withIndex()) {
                    val side = when (table.sides.getOrNull(column)) { Markdown.Side.CENTER -> TextAlign.Center; Markdown.Side.RIGHT -> TextAlign.End; else -> TextAlign.Start }
                    Box(Modifier.width(widths[column].dp).padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Words(cell, (if (number == 0) Theme.bodyStrong else Theme.body).copy(textAlign = side), Modifier.fillMaxWidth())
                    }
                }
            }
            Box(Modifier.width(widths.sum().dp)) { Rule(if (number == 0) Theme.rule else 1.dp, if (number == 0) Theme.ink else Theme.row) }
        }
    }
    if (table.columnCount > table.header.size) {
        Text(stringResource(R.string.columns_shown, table.header.size, table.columnCount), style = Theme.small, color = Theme.muted)
    }
}

/** Under the text: where it is kept, and a way to delete it. */
@Composable
fun DraftNote(job: DeskJob) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    var isAsking by remember { mutableStateOf(false) }
    if (job.isDraftUnreadable) Text(stringResource(R.string.draft_unreadable), Modifier.testTag("draft-unreadable"), style = Theme.smallStrong, color = Theme.danger)
    if (job.isDraftNotSaved) Text(stringResource(R.string.draft_not_saved), Modifier.testTag("draft-not-saved"), style = Theme.smallStrong, color = Theme.danger)
    job.offered?.let { (text, _) ->
        Column(Modifier.widthIn(max = Theme.readableWidth), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.have_draft), Modifier.semantics { heading() }, style = Theme.bodyStrong, color = Theme.ink)
            Text(stringResource(R.string.have_draft_question), style = Theme.body, color = Theme.ink)
            Text(text.take(160).trim() + if (text.length > 160) "…" else "", Modifier.fillMaxWidth().background(Theme.surface).border(1.dp, Theme.row).padding(12.dp), style = Theme.small, color = Theme.muted, maxLines = 4)
            BlockButton(stringResource(R.string.add_to_draft), Modifier.testTag("offer-add"), R.drawable.ic_add, primary = true, enabled = !job.isDraftUnreadable) { job.decide(DeskJob.Decision.ADD) }
            BlockButton(stringResource(R.string.replace_draft), Modifier.testTag("offer-replace"), R.drawable.ic_use, enabled = !job.isDraftUnreadable) { job.decide(DeskJob.Decision.REPLACE) }
            BlockButton(stringResource(R.string.keep_draft_only), Modifier.testTag("offer-keep"), R.drawable.ic_close) { job.decide(DeskJob.Decision.KEEP) }
            Text(stringResource(R.string.draft_undo), style = Theme.small, color = Theme.muted)
        }
    }
    Text(stringResource(R.string.draft_note), Modifier.testTag("draft-note"), style = Theme.small, color = Theme.muted)
    if (job.text.isNotEmpty() || job.before != null || job.isDraftUnreadable) {
        BlockButton(stringResource(R.string.delete_draft), Modifier.testTag("delete-draft"), R.drawable.ic_delete) { isAsking = true }
    }
    if (isAsking) {
        AlertDialog(
            { isAsking = false }, shape = RectangleShape,
            confirmButton = { TextButton({ isAsking = false; job.deleteDraft() }, Modifier.testTag("really-delete")) { Text(stringResource(R.string.delete_draft), style = Theme.action) } },
            dismissButton = { TextButton({ isAsking = false }) { Text(stringResource(R.string.keep_draft), style = Theme.action) } },
            title = { Text(stringResource(R.string.delete_draft_question), style = Theme.bodyStrong) }, text = { Text(stringResource(R.string.delete_draft_note), style = Theme.body) },
        )
    }
}
