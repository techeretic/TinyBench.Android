package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.PageSize
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.PdfRedactor
import tools.tinybench.android.core.PdfSearch
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.job.Redacting
import tools.tinybench.android.job.ToolJob

/** A page, ready to put things on. */
class PageSheet(val number: Int, val size: PageSize, val picture: ImageBitmap)

@Composable
fun sheet(pages: PdfPages?, number: Int): PageSheet? = produceState<PageSheet?>(null, pages, number) {
    if (pages != null && value?.number != number) {
        value = withContext(Dispatchers.IO) {
            runCatching { pages.size(number - 1).let { (width, height) -> PageSheet(number, PageSize(width, height), pages.draw(number - 1, 1600).asImageBitmap()) } }.getOrNull()
        }
    }
}.value?.takeIf { it.number == number }

private enum class Opened { SEARCH, BOXES }

/** One page of a PDF at a time, to put black boxes on. */
@Composable
fun ColumnScope.Redactor(job: ToolJob) {
    val marks = job.redacting ?: return
    val file = job.items.firstOrNull()?.file ?: return
    val opened by openedPdf(file)
    val sheet = sheet((opened as? OpenedPdf.Pages)?.pages, marks.page)
    val window = remember { PageWindow() }
    var open by rememberSaveable { mutableStateOf<Opened?>(null) }
    val change: (Redacting.() -> Redacting) -> Unit = { edit -> if (!job.isWorking) job.redacting = job.redacting?.edit() }
    val isTight = isLargeText || with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
    Rule()
    Box(Modifier.weight(1f).fillMaxWidth().background(Theme.sunken)) {
        if (sheet != null) {
            val resources = LocalResources.current
            PageCanvas(
                stringResource(R.string.page_of, marks.page, marks.pages), sheet.size, sheet.picture,
                marks.here.mapIndexed { index, item ->
                    fun percent(part: Float, of: Float) = (part / of * 100).roundToInt()
                    PageShape(
                        item.id, item.frame, resources.getString(R.string.black_box, index + 1),
                        resources.getString(R.string.box_place, percent(item.frame.middleX, sheet.size.width), percent(item.frame.middleY, sheet.size.height)),
                        // See-through here, to check what is under it. In the new file it is black, with nothing under it.
                    ) { at, area -> drawRect(Color.Black.copy(alpha = 0.6f), at, area) }
                },
                marks.selected?.id, window, !job.isWorking,
                { gesture ->
                    change {
                        edit {
                            when (gesture) {
                                is PageGesture.Select -> select(gesture.id)
                                PageGesture.BeginDrag -> beginDrag()
                                is PageGesture.Move -> move(gesture.id, gesture.x, gesture.y, sheet.size)
                                is PageGesture.Pull -> pull(gesture.id, gesture.x, gesture.y, keepsShape = false, sheet.size)
                                PageGesture.EndDrag -> endDrag()
                            }
                        }
                    }
                },
                draw = if (marks.isDrawing) { area -> change { draw(area, sheet.size) } } else null,
            )
        } else if (opened == OpenedPdf.Failed) {
            Text(stringResource(R.string.cant_show_pdf), Modifier.align(Alignment.Center).padding(20.dp), style = Theme.body, color = Theme.ink)
        }
    }
    Rule()
    Column(
        Modifier.align(Alignment.CenterHorizontally).widthIn(max = Theme.readableWidth).padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 14.dp),
        Arrangement.spacedBy(if (isTight) 6.dp else 10.dp),
    ) {
        val add = {
            if (sheet != null) {
                val scale = window.scale(sheet.size, 0f)
                val corner = window.corner(sheet.size, scale)
                change { add((window.view.width / 2 - corner.x) / scale, (window.view.height / 2 - corner.y) / scale, sheet.size) }
            }
        }
        if (isTight) {
            Pair({ Box(it) { AllOfIt(marks, sheet, !job.isWorking, change, add) { open = it } } }, { Box(it) { RunBar(job) } })
        } else {
            PageBar(marks.page, marks.pages, marks.items.canUndo, marks.selected != null, { change { undo() } }, { change { edit { select(null) } } }) { change { show(it) } }
            Text(hint(marks), Modifier.testTag("redact-hint"), style = Theme.small, color = Theme.muted)
            Buttons(marks, sheet, !job.isWorking && sheet != null, change, add) { open = it }
            RunBar(job)
        }
    }
    when (open) {
        Opened.SEARCH -> FullScreen(R.string.search, { open = null }) { BoxSearch(job) }
        Opened.BOXES -> FullScreen(R.string.pages_with_boxes, { open = null }) { Boxes(marks) { page -> change { show(page) }; open = null } }
        null -> Unit
    }
}

@Composable
private fun hint(marks: Redacting) = when {
    marks.selected != null -> stringResource(R.string.box_hint)
    marks.unseen > 0 -> pluralStringResource(R.plurals.check_boxes, marks.unseen, marks.unseen)
    marks.items.all.isEmpty() -> stringResource(if (marks.isDrawing) R.string.draw_hint else R.string.no_draw_hint)
    else -> stringResource(R.string.tap_box_hint)
}

/** Which page it is, and the way to others. */
@Composable
fun PageBar(
    page: Int, pages: Int, canUndo: Boolean, isSelecting: Boolean, undo: () -> Unit, deselect: () -> Unit, choose: (() -> Unit)? = null, show: (Int) -> Unit,
) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(
        stringResource(R.string.page_of, page, pages),
        Modifier.weight(1f).testTag("page-of").then(if (choose != null && pages > 1) Modifier.clickable(role = Role.Button, onClick = choose).padding(vertical = 12.dp) else Modifier)
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = Theme.bodyStrong, color = Theme.ink,
    )
    SymbolButton(R.drawable.ic_undo, R.string.undo, canUndo, undo)
    if (isSelecting) {
        TextButton(deselect, Modifier.testTag("deselect"), shape = RectangleShape) { Text(stringResource(R.string.done), style = Theme.action, color = Theme.ink) }
    } else if (pages > 1) {
        SymbolButton(R.drawable.ic_back, R.string.page_before, page > 1) { show(page - 1) }
        SymbolButton(R.drawable.ic_next, R.string.page_after, page < pages) { show(page + 1) }
    }
}

@Composable
private fun Buttons(
    marks: Redacting, sheet: PageSheet?, enabled: Boolean, change: (Redacting.() -> Redacting) -> Unit, add: () -> Unit, open: (Opened) -> Unit,
) = Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(-Theme.rule)) {
    val selected = marks.selected
    if (selected != null && sheet != null) {
        var showsMoves by remember { mutableStateOf(false) }
        var showsSizes by remember { mutableStateOf(false) }
        ActionTile(R.string.move, R.drawable.ic_move, enabled, { DropdownMenu(showsMoves, { showsMoves = false }, shape = RectangleShape) { Moves(selected.id, sheet, change) } }) { showsMoves = true }
        ActionTile(R.string.size_menu, R.drawable.ic_size, enabled, { DropdownMenu(showsSizes, { showsSizes = false }, shape = RectangleShape) { Sizes(selected.id, sheet, change) } }) { showsSizes = true }
        ActionTile(R.string.remove_box, R.drawable.ic_delete, enabled) { change { edit { remove(selected.id) } } }
    } else {
        ActionTile(R.string.draw, R.drawable.ic_draw, enabled, isOn = marks.isDrawing) { change { copy(isDrawing = !isDrawing) } }
        ActionTile(R.string.add_box, R.drawable.ic_box, enabled) { add() }
        ActionTile(R.string.search, R.drawable.ic_search, enabled) { open(Opened.SEARCH) }
        ActionTile(R.string.boxes, R.drawable.ic_check, enabled && marks.items.all.isNotEmpty()) { open(Opened.BOXES) }
    }
}

// These menus stay open, as one step is rarely enough.
@Composable
private fun Moves(id: Int, sheet: PageSheet, change: (Redacting.() -> Redacting) -> Unit) {
    val step = sheet.size.width * 0.02f
    for ((name, x, y) in listOf(Triple(R.string.up, 0f, -step), Triple(R.string.down, 0f, step), Triple(R.string.left, -step, 0f), Triple(R.string.right, step, 0f))) {
        MenuLine(name) { change { edit { move(id, x, y, sheet.size) } } }
    }
}

@Composable
private fun Sizes(id: Int, sheet: PageSheet, change: (Redacting.() -> Redacting) -> Unit) {
    val wide = sheet.size.width * 0.03f
    val tall = sheet.size.width * 0.01f
    for ((name, x, y) in listOf(Triple(R.string.wider, wide, 0f), Triple(R.string.narrower, -wide, 0f), Triple(R.string.taller, 0f, tall), Triple(R.string.less_tall, 0f, -tall))) {
        MenuLine(name) { change { edit { stretch(id, x, y, sheet.size) } } }
    }
}

/** Everything in one menu, whose words can be as large as they need to be. */
@Composable
private fun AllOfIt(
    marks: Redacting, sheet: PageSheet?, enabled: Boolean, change: (Redacting.() -> Redacting) -> Unit, add: () -> Unit, open: (Opened) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    val close = { isOpen = false }
    BlockButton(stringResource(R.string.page_of, marks.page, marks.pages), Modifier.testTag("page-menu"), R.drawable.ic_up, enabled = enabled) { isOpen = true }
    DropdownMenu(isOpen, close, shape = RectangleShape) {
        val selected = marks.selected
        if (selected != null && sheet != null) {
            Moves(selected.id, sheet, change)
            Sizes(selected.id, sheet, change)
            MenuLine(R.string.remove_box) { change { edit { remove(selected.id) } }; close() }
            MenuLine(R.string.done) { change { edit { select(null) } }; close() }
        } else {
            MenuLine(R.string.add_box) { add(); close() }
            MenuLine(R.string.search) { open(Opened.SEARCH); close() }
            if (marks.items.all.isNotEmpty()) MenuLine(R.string.boxes) { open(Opened.BOXES); close() }
            MenuLine(if (marks.isDrawing) R.string.stop_drawing else R.string.draw) { change { copy(isDrawing = !isDrawing) }; close() }
            if (marks.page > 1) MenuLine(R.string.page_before) { change { show(page - 1) } }
            if (marks.page < marks.pages) MenuLine(R.string.page_after) { change { show(page + 1) } }
        }
        if (marks.items.canUndo) MenuLine(R.string.undo) { change { undo() }; close() }
    }
}

/** Finds a word in the whole PDF, and puts a box on it everywhere. */
@Composable
private fun BoxSearch(job: ToolJob) = Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp)) {
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf("") }
    var part by remember { mutableFloatStateOf(0f) }
    var searching by remember { mutableStateOf<Job?>(null) }
    var found by remember { mutableStateOf<Pair<String, PdfSearch.Found?>?>(null) }
    fun search() {
        if (searching != null || !PdfSearch.canFind(typed)) return
        val words = typed.trim()
        found = null
        part = 0f
        searching = scope.launch { try { found = words to job.search(words) { part = it } } finally { searching = null } }
    }
    // What is typed here is a secret, which the keyboard shouldn't learn. Keyboards don't learn from passwords.
    TypedField(
        stringResource(R.string.search), "box-search", typed, { if (searching == null) typed = it }, stringResource(R.string.search_example),
        KeyboardType.Password, done = ::search,
    )
    BlockButton(
        if (searching == null) stringResource(R.string.box_matches) else stringResource(R.string.searching, (part * 100).roundToInt()),
        Modifier.testTag("box-matches"), primary = true, enabled = PdfSearch.canFind(typed),
    ) { searching?.cancel() ?: search() }
    found?.let { (words, result) ->
        Column(Modifier.testTag("search-outcome").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
            if (result == null) return@Column Text(stringResource(R.string.cant_search), style = Theme.bodyStrong, color = Theme.danger)
            Text(
                if (result.count == 0) stringResource(R.string.not_found, words)
                else pluralStringResource(R.plurals.boxed_matches, result.count, result.count, PdfText.words(result.pages)),
                style = Theme.bodyStrong, color = Theme.ink,
            )
            if (result.count > 0) Small(stringResource(R.string.check_each))
            if (result.hidden.isNotEmpty()) Small(stringResource(R.string.hidden_matches, PdfText.words(result.hidden)))
            if (result.silent.isNotEmpty()) Small(stringResource(R.string.silent_pages, PdfText.words(result.silent)))
        }
    }
    Small(stringResource(R.string.search_limits))
}

@Composable
private fun Small(text: String) = Text(text, style = Theme.small, color = Theme.muted)

/** The pages that have boxes, to look at each before saving. */
@Composable
private fun Boxes(marks: Redacting, show: (Int) -> Unit) = LazyColumn {
    item { Column { Text(stringResource(R.string.boxes_note), Modifier.padding(20.dp), style = Theme.small, color = Theme.muted); Rule() } }
    items(marks.boxed, { it.page }) { page ->
        Row(
            Modifier.fillMaxWidth().testTag("boxed-${page.page}").clickable(role = Role.Button) { show(page.page) }.padding(horizontal = 20.dp, vertical = 12.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.page_number, page.page), style = Theme.bodyStrong, color = Theme.ink)
                Text(pluralStringResource(R.plurals.box_count, page.count, page.count), style = Theme.small, color = Theme.muted)
                Text(stringResource(if (page.isSeen) R.string.looked_at else R.string.not_looked_at), style = Theme.smallStrong, color = if (page.isSeen) Theme.muted else Theme.danger)
            }
            Icon(painterResource(if (page.isSeen) R.drawable.ic_check else R.drawable.ic_eye), null, tint = Theme.ink)
        }
        Rule(1.dp, Theme.row)
    }
}

/** What is still there comes first. Nobody should have to find that out from someone else. */
@Composable
fun RedactionNotes(result: PdfRedactor.Result) = Column(Modifier.testTag("redaction-notes"), Arrangement.spacedBy(8.dp)) {
    val warnings = result.left.take(3).map { pluralStringResource(R.plurals.still_there, it.pages.size, it.text, PdfText.words(it.pages)) } +
        listOfNotNull(
            (result.left.size - 3).takeIf { it > 0 }?.let { pluralStringResource(R.plurals.more_left, it, it) },
            result.named.firstOrNull()?.let { stringResource(R.string.name_says, it) },
        )
    for (warning in warnings) Text(warning, style = Theme.bodyStrong, color = Theme.danger)
    Small(pluralStringResource(R.plurals.are_pictures, result.pictures.size, result.pictures.size))
    Small(stringResource(R.string.look_through))
    if (result.lostFields.isNotEmpty()) Small(stringResource(R.string.lost_fields, PdfText.words(result.lostFields)))
    if (result.lostMedia) Small(stringResource(R.string.lost_media))
}
