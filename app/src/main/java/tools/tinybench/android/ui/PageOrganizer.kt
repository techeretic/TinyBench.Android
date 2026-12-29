package tools.tinybench.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.PageArrangement
import tools.tinybench.android.core.PdfPage
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ViewedFile

/** The pages of a PDF to put in order, turn, delete or take out. */
@Composable
fun ColumnScope.PageOrganizer(job: ToolJob, view: (ViewedFile) -> Unit) {
    val item = job.items.firstOrNull() ?: return
    val file = item.file ?: return
    val pages = job.arrangement ?: return
    val opened by openedPdf(file)
    val change: (PageArrangement.() -> PageArrangement) -> Unit = { edit ->
        if (!job.isWorking) job.arrangement = job.arrangement?.edit()
    }
    val viewPage: (Int) -> Unit = { view(ViewedFile(file, item.name, isPdf = true, page = it - 1)) }
    Grid(job, pages, (opened as? OpenedPdf.Pages)?.pages, change, viewPage, view, Modifier.weight(1f))
    Rule()
    // Words this large, or a phone on its side, leave no room for rows of buttons.
    val isTight = isLargeText || with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
    Column(
        Modifier.align(Alignment.CenterHorizontally).widthIn(max = Theme.readableWidth).padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 14.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        if (isTight) {
            Pair({ Box(it) { AllActions(job, pages, change, viewPage) } }, { Box(it) { RunBar(job) } })
        } else {
            Status(pages, change, viewPage)
            Actions(job, pages, change)
            RunBar(job)
        }
    }
}

/** A page that is being dragged, and where the finger is. */
private data class Dragging(val number: Int, val at: Offset)

@Composable
private fun Grid(
    job: ToolJob, pages: PageArrangement, pictures: PdfPages?, change: (PageArrangement.() -> PageArrangement) -> Unit,
    viewPage: (Int) -> Unit, view: (ViewedFile) -> Unit, modifier: Modifier,
) = Box(modifier.fillMaxWidth().background(Theme.sunken)) {
    val grid = rememberLazyGridState()
    var dragging by remember { mutableStateOf<Dragging?>(null) }
    val target = dragging?.let { pageAt(grid, it.at) }
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp),
        Modifier.fillMaxSize().testTag("organizer").pointerInput(Unit) {
            detectDragGesturesAfterLongPress(
                onDragStart = { at -> pageAt(grid, at)?.let { dragging = Dragging(it, at) } },
                onDrag = { moved, by -> moved.consume(); dragging = dragging?.let { it.copy(at = it.at + by) } },
                onDragEnd = {
                    dragging?.let { drag ->
                        val onto = pageAt(grid, drag.at)
                        change { if (onto == null) this else drop(drag.number, indexOfPage(onto) ?: return@change this) }
                    }
                    dragging = null
                },
                onDragCancel = { dragging = null },
            )
        },
        grid, PaddingValues(bottom = 16.dp),
    ) {
        item("heading", { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.background(Theme.background)) {
                ToolBand(job.kind, job.items.size, job.pages)
                job.items.forEach { JobRow(job, it, isShown = false, view) }
            }
        }
        item("hint", { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(R.string.organize_hint), Modifier.padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 6.dp),
                style = Theme.small, color = Theme.muted,
            )
        }
        itemsIndexed(pages.pages, { _, page -> page.number }) { index, page ->
            val isMoving = dragging != null && (page.number == dragging?.number || (dragging?.number in pages.selection && page.number in pages.selection))
            Tile(
                page, index, pages, pictures, isTarget = target == page.number && !isMoving, change, viewPage,
                Modifier.animateItem().alpha(if (isMoving) 0.35f else 1f),
            )
        }
    }
    dragging?.let { drag ->
        val size = 88.dp
        val half = with(LocalDensity.current) { size.toPx() / 2 }
        Box(Modifier.offset { IntOffset((drag.at.x - half).roundToInt(), (drag.at.y - half * 1.6f).roundToInt()) }.size(size)) {
            if (pictures != null) TurnedPage(pictures, drag.number - 1, pages.pages.find { it.number == drag.number }?.turn ?: 0)
            val count = if (drag.number in pages.selection) pages.selection.size else 1
            if (count > 1) Text("$count", Modifier.background(Theme.ink).padding(horizontal = 8.dp), style = Theme.smallStrong, color = Theme.background)
        }
        // Near the top or the bottom, the pages scroll by themselves.
        val edge = with(LocalDensity.current) { 72.dp.toPx() }
        LaunchedEffect(drag.number) {
            while (true) {
                withFrameNanos { }
                val y = dragging?.at?.y ?: break
                val height = grid.layoutInfo.viewportSize.height
                if (y < edge) grid.scrollBy((y - edge) / 5) else if (y > height - edge) grid.scrollBy((y - height + edge) / 5)
            }
        }
    }
}

private fun PageArrangement.indexOfPage(number: Int) = pages.indexOfFirst { it.number == number }.takeIf { it >= 0 }

private fun pageAt(grid: LazyGridState, at: Offset): Int? = grid.layoutInfo.visibleItemsInfo.firstOrNull {
    it.key is Int && at.x.toInt() in it.offset.x until it.offset.x + it.size.width && at.y.toInt() in it.offset.y until it.offset.y + it.size.height
}?.key as? Int

@Composable
private fun Tile(
    page: PdfPage, index: Int, pages: PageArrangement, pictures: PdfPages?, isTarget: Boolean,
    change: (PageArrangement.() -> PageArrangement) -> Unit, viewPage: (Int) -> Unit, modifier: Modifier,
) {
    val isSelected = page.number in pages.selection
    val number = setOf(page.number)
    val resources = LocalResources.current
    // For one page, without selecting it first or dragging it.
    val actions = listOf(
        R.string.view_page to { viewPage(page.number) }, R.string.earlier to { change { move(number, -1) } },
        R.string.later to { change { move(number, 1) } }, R.string.to_start to { change { moveToStart(number) } },
        R.string.to_end to { change { moveToEnd(number) } }, R.string.rotate to { change { turn(number) } },
        R.string.delete to { change { delete(number) } },
    )
    val name = stringResource(R.string.page_number, index + 1)
    Column(
        modifier.testTag("sheet-${page.number}").padding(6.dp)
            .background(if (isTarget) Theme.row else Color.Transparent)
            .border(if (isSelected || isTarget) 3.dp else 0.dp, if (isSelected || isTarget) Theme.ink else Color.Transparent)
            .clickable(role = Role.Checkbox) { change { toggle(page.number) } }
            .semantics {
                selected = isSelected
                contentDescription = name
                customActions = actions.map { (text, act) -> CustomAccessibilityAction(resources.getString(text)) { act(); true } }
            }.padding(8.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (pictures != null) TurnedPage(pictures, page.number - 1, page.turn, Modifier.fillMaxWidth())
            else Box(Modifier.fillMaxWidth().height(80.dp))
            if (isSelected) {
                Icon(
                    painterResource(R.drawable.ic_check), null,
                    Modifier.align(Alignment.TopEnd).background(Theme.ink).padding(3.dp).size(18.dp), Theme.background,
                )
            }
        }
        Text("${index + 1}", style = Theme.smallStrong, color = Theme.ink)
    }
}

@Composable
private fun statusText(pages: PageArrangement) = when {
    pages.selection.isEmpty() -> stringResource(R.string.none_selected)
    pages.isAllSelected && pages.pages.size > 1 -> stringResource(R.string.all_selected)
    else -> pluralStringResource(R.plurals.selected, pages.selection.size, pages.selection.size)
}

@Composable
private fun Status(pages: PageArrangement, change: (PageArrangement.() -> PageArrangement) -> Unit, viewPage: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            statusText(pages), Modifier.weight(1f).testTag("selected").semantics { liveRegion = LiveRegionMode.Polite },
            style = Theme.bodyStrong, color = Theme.ink,
        )
        pages.selection.singleOrNull()?.let { number ->
            SymbolButton(R.drawable.ic_eye, R.string.view_page) { viewPage(number) }
        }
        SymbolButton(R.drawable.ic_undo, R.string.undo, pages.canUndo) { change { undo() } }
        TextButton({ change { selectAll(!isAllSelected) } }, Modifier.testTag("select-all"), shape = RectangleShape) {
            Text(stringResource(if (pages.isAllSelected) R.string.select_none else R.string.select_all), style = Theme.action, color = Theme.ink)
        }
    }

@Composable
private fun Actions(job: ToolJob, pages: PageArrangement, change: (PageArrangement.() -> PageArrangement) -> Unit) =
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(-Theme.rule)) {
        val canAct = pages.selection.isNotEmpty() && !job.isWorking
        var showsMoves by remember { mutableStateOf(false) }
        ActionTile(R.string.rotate, R.drawable.ic_rotate, canAct) { change { turn(selection) } }
        ActionTile(R.string.move, R.drawable.ic_move, canAct, { DropdownMenu(showsMoves, { showsMoves = false }, shape = RectangleShape) { Moves(change) { showsMoves = false } } }) {
            showsMoves = true
        }
        ActionTile(R.string.extract, R.drawable.ic_extract, canAct) { job.run(extracting = true) }
        ActionTile(R.string.delete, R.drawable.ic_delete, canAct && pages.canDelete(pages.selection)) { change { delete(selection) } }
    }

@Composable
fun RowScope.ActionTile(
    @StringRes name: Int, @DrawableRes symbol: Int, enabled: Boolean, menu: @Composable () -> Unit = {}, isOn: Boolean? = null, onClick: () -> Unit,
) = Box(Modifier.weight(1f).fillMaxHeight().background(if (isOn == true) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)) {
    val ink = if (isOn == true) Theme.background else Theme.ink
    Column(
        Modifier.fillMaxWidth().testTag("action-${LocalResources.current.getResourceEntryName(name)}")
            .clickable(enabled, role = if (isOn == null) Role.Button else Role.Switch, onClick = onClick).semantics { if (isOn != null) toggleableState = ToggleableState(isOn) }.padding(horizontal = 6.dp, vertical = 8.dp).alpha(if (enabled) 1f else 0.4f),
        Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(symbol), null, tint = ink)
        WordText(stringResource(name), Theme.smallStrong, ink)
    }
    menu()
}

@Composable
fun MenuLine(@StringRes text: Int, enabled: Boolean = true, onClick: () -> Unit) =
    DropdownMenuItem({ Text(stringResource(text), style = Theme.bodyStrong) }, onClick, enabled = enabled)

@Composable
private fun Moves(change: (PageArrangement.() -> PageArrangement) -> Unit, close: () -> Unit) {
    MenuLine(R.string.to_start) { change { moveToStart(selection) }; close() }
    MenuLine(R.string.earlier) { change { move(selection, -1) }; close() }
    MenuLine(R.string.later) { change { move(selection, 1) }; close() }
    MenuLine(R.string.to_end) { change { moveToEnd(selection) }; close() }
}

/** Everything in one menu, whose words can be as large as they need to be. */
@Composable
private fun AllActions(
    job: ToolJob, pages: PageArrangement, change: (PageArrangement.() -> PageArrangement) -> Unit, viewPage: (Int) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    val close = { isOpen = false }
    val text = if (pages.selection.isEmpty()) stringResource(R.string.edit_pages) else pluralStringResource(R.plurals.selected, pages.selection.size, pages.selection.size)
    BlockButton(text, Modifier.testTag("page-menu"), R.drawable.ic_up, enabled = !job.isWorking) { isOpen = true }
    DropdownMenu(isOpen, close, shape = RectangleShape) {
        MenuLine(if (pages.isAllSelected) R.string.select_none else R.string.select_all) { change { selectAll(!isAllSelected) }; close() }
        if (pages.selection.isNotEmpty()) {
            MenuLine(R.string.rotate) { change { turn(selection) }; close() }
            Moves(change, close)
            MenuLine(R.string.extract) { close(); job.run(extracting = true) }
            MenuLine(R.string.delete, pages.canDelete(pages.selection)) { change { delete(selection) }; close() }
        }
        pages.selection.singleOrNull()?.let { number -> MenuLine(R.string.view_page) { close(); viewPage(number) } }
        if (pages.canUndo) MenuLine(R.string.undo) { change { undo() }; close() }
    }
}
