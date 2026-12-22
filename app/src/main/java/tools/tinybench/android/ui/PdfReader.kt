package tools.tinybench.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.job.ViewedFile

sealed interface OpenedPdf {
    data object Not : OpenedPdf
    data object Failed : OpenedPdf
    class Pages(val pages: PdfPages) : OpenedPdf
}

/** A PDF that stays open while it is on screen. */
@Composable
fun openedPdf(file: File, password: String? = null): State<OpenedPdf> = produceState<OpenedPdf>(OpenedPdf.Not, file) {
    var pages: PdfPages? = null
    try {
        withContext(Dispatchers.IO) { pages = PdfPages(file, password) }
        value = pages?.let { OpenedPdf.Pages(it) } ?: OpenedPdf.Failed
        awaitDispose { }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        value = OpenedPdf.Failed
    } finally {
        // Waits for a page that is being drawn, so not on the main thread.
        withContext(NonCancellable + Dispatchers.IO) { pages?.close() }
    }
}

/** Reads a PDF: scroll, zoom, or see all pages at once and jump to one. */
@Composable
fun ColumnScope.PdfReader(file: ViewedFile) {
    val opened by openedPdf(file.file, file.password)
    when (val now = opened) {
        OpenedPdf.Not -> Box(Modifier.weight(1f).fillMaxWidth().background(Theme.sunken))
        OpenedPdf.Failed -> Box(Modifier.weight(1f).fillMaxWidth().background(Theme.sunken), Alignment.Center) {
            Text(stringResource(R.string.cant_show_pdf), Modifier.padding(20.dp), style = Theme.body, color = Theme.ink)
        }
        is OpenedPdf.Pages -> Reader(now.pages, file.page)
    }
}

@Composable
private fun ColumnScope.Reader(pages: PdfPages, start: Int) {
    val list = rememberLazyListState(start.coerceAtMost(pages.count - 1))
    val scope = rememberCoroutineScope()
    var showsAll by rememberSaveable { mutableStateOf(false) }
    // The page that shows the most. Kept, because the list knows nothing while all pages are shown.
    var page by rememberSaveable { mutableIntStateOf(start) }
    LaunchedEffect(list) {
        snapshotFlow {
            val shown = list.layoutInfo
            shown.visibleItemsInfo.maxByOrNull {
                minOf(it.offset + it.size, shown.viewportEndOffset) - maxOf(it.offset, shown.viewportStartOffset)
            }?.index
        }.collect { if (it != null) page = it }
    }
    Box(Modifier.weight(1f).fillMaxWidth().background(Theme.sunken)) {
        if (showsAll) {
            AllPages(pages, page) { chosen ->
                showsAll = false
                scope.launch { list.scrollToItem(chosen) }
            }
        } else {
            Scroller(pages, list)
        }
    }
    Rule()
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(
            stringResource(R.string.page_of, page + 1, pages.count), Modifier.testTag("page-count").padding(vertical = 14.dp),
            style = Theme.body, color = Theme.ink,
        )
        if (pages.count > 1) {
            TextButton({ showsAll = !showsAll }, Modifier.testTag("all-pages"), shape = RectangleShape) {
                SymbolText(stringResource(if (showsAll) R.string.back_to_page else R.string.all_pages), R.drawable.ic_pages, Theme.ink)
            }
        }
    }
}

@Composable
private fun Scroller(pages: PdfPages, list: LazyListState) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val sideways = rememberScrollState()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    val screen = with(LocalDensity.current) { maxWidth.roundToPx() }
    // Sharp at the zoom in use, in steps, so that pinching doesn't draw a page for every frame.
    val sharpness by remember { derivedStateOf { if (scale > 1.4f) 2 else 1 } }

    fun zoom(to: Float, around: Offset) {
        val new = to.coerceIn(1f, 5f)
        val change = new / scale
        if (change == 1f) return
        scale = new
        // What is under the fingers stays there.
        list.requestScrollToItem(
            list.firstVisibleItemIndex, ((list.firstVisibleItemScrollOffset + around.y) * change - around.y).roundToInt().coerceAtLeast(0),
        )
        val x = ((sideways.value + around.x) * change - around.x).roundToInt()
        scope.launch { sideways.scrollTo(x.coerceAtLeast(0)) }
    }

    LazyColumn(
        Modifier.fillMaxSize().testTag("pages").zoomable(sideways) { change, around -> zoom(scale * change, around) }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom(if (scale > 1f) 1f else 2.5f, it) }) }
            .horizontalScroll(sideways).width(maxWidth * scale),
        list, PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(pages.count) { number ->
            Page(pages, number, (screen * sharpness).coerceAtMost(2400), Modifier.padding(horizontal = 12.dp))
        }
    }
}

/** Two fingers zoom. One finger is left to the list. */
private fun Modifier.zoomable(key: ScrollState, zoom: (Float, Offset) -> Unit) = pointerInput(key) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) {
                val change = event.calculateZoom()
                val middle = event.calculateCentroid()
                if (change != 1f && middle != Offset.Unspecified) zoom(change, middle)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** One page, blank until it is drawn. */
@Composable
private fun Page(pages: PdfPages, number: Int, width: Int, modifier: Modifier = Modifier) {
    val shape by produceState(SHEET, pages, number) {
        value = withContext(Dispatchers.IO) { runCatching { pages.shape(number) }.getOrDefault(SHEET) }
    }
    val picture by produceState<Bitmap?>(null, pages, number, width) {
        value = withContext(Dispatchers.IO) { runCatching { pages.draw(number, width) }.getOrNull() } ?: value
    }
    Box(modifier.fillMaxWidth().aspectRatio(1 / shape).background(Color.White).border(1.5.dp, Theme.ink)) {
        picture?.let { Image(it.asImageBitmap(), stringResource(R.string.page_number, number + 1), Modifier.fillMaxSize()) }
    }
}

/** All pages, to go to one. [page] starts at 1. */
@Composable
fun PageChooser(file: File, page: Int, choose: (Int) -> Unit) {
    val opened by openedPdf(file)
    (opened as? OpenedPdf.Pages)?.let { AllPages(it.pages, page - 1) { number -> choose(number + 1) } }
}

@Composable
private fun AllPages(pages: PdfPages, page: Int, choose: (Int) -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(100.dp), Modifier.fillMaxSize().testTag("page-grid"), rememberLazyGridState(page), PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    items(pages.count) { number ->
        Column(
            Modifier.testTag("page-${number + 1}").clickable(role = Role.Button) { choose(number) },
            Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
        ) {
            Page(pages, number, 300)
            val isHere = number == page
            Text(
                "${number + 1}", Modifier.background(if (isHere) Theme.ink else Color.Transparent).padding(horizontal = 8.dp),
                style = Theme.smallStrong, color = if (isHere) Theme.background else Theme.ink,
            )
        }
    }
}

/** One page in a square, turned as someone chose. */
@Composable
fun TurnedPage(pages: PdfPages, number: Int, turn: Int, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.aspectRatio(1f), Alignment.Center) {
    val shape by produceState(SHEET, pages, number) {
        value = withContext(Dispatchers.IO) { runCatching { pages.shape(number) }.getOrDefault(SHEET) }
    }
    // Its longest side fills the square, so it fits whichever way it is turned.
    Page(pages, number, 360, Modifier.requiredWidth(maxWidth / maxOf(shape, 1f)).rotate(turn.toFloat()))
}

/** A4, until the real shape is known. */
private const val SHEET = 1.414f
