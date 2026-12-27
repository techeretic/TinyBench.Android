package tools.tinybench.android.ui

import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.text.NumberFormat
import kotlinx.coroutines.launch
import tools.tinybench.android.R
import tools.tinybench.android.job.Gallery

/** Where someone is in the gallery. */
class GalleryView(folder: Uri? = null, chosen: List<Uri> = emptyList()) {
    /** Null shows everything. */
    var folder by mutableStateOf(folder)
    /** In the order they were tapped, which is the order the tool gets them in. */
    var chosen by mutableStateOf(chosen)
    var isChoosing by mutableStateOf(false)
    /** The photo that was opened. */
    var opened by mutableStateOf<Uri?>(null)
    var added by mutableStateOf<Gallery.Added?>(null)
    val grid = LazyGridState()

    fun toggle(uri: Uri) { chosen = if (uri in chosen) chosen - uri else chosen + uri }
    fun stopChoosing() { isChoosing = false; chosen = emptyList() }

    companion object {
        val saver = listSaver<GalleryView, String>({ view -> listOf(view.folder?.toString().orEmpty()) + view.chosen.map { it.toString() } }) { saved ->
            GalleryView(saved[0].ifEmpty { null }?.toUri(), saved.drop(1).map { it.toUri() })
        }
    }
}

/** The gallery, which looks for changes whenever the app comes back to it. */
@Composable
private fun rememberGallery(view: GalleryView): Gallery {
    val context = LocalContext.current
    val gallery = remember { Gallery.of(context) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(gallery) {
        val looking = scope.launch { gallery.look() }
        onPauseOrDispose { looking.cancel() }
    }
    // What is gone can't stay chosen.
    LaunchedEffect(gallery.photos, gallery.isReady) {
        if (!gallery.isReady) return@LaunchedEffect
        if (gallery.folders.none { it.uri == view.folder }) view.folder = null
        val here = gallery.photos.mapTo(HashSet()) { it.uri }
        if (!here.containsAll(view.chosen)) view.chosen = view.chosen.filter { it in here }
    }
    return gallery
}

private fun Gallery.shownIn(view: GalleryView) = if (view.folder == null) photos else photos.filter { it.folder == view.folder }

/** The tab: look at the photos, and start a tool with them. */
@Composable
fun GalleryPage(view: GalleryView, use: (List<Uri>) -> Unit) {
    val gallery = rememberGallery(view)
    val scope = rememberCoroutineScope()
    val shown = remember(gallery.photos, view.folder) { gallery.shownIn(view) }
    BackHandler(view.isChoosing) { view.stopChoosing() }
    Column(Modifier.fillMaxSize()) {
        PhotoGrid(
            gallery, view, shown, Modifier.weight(1f), isChoosing = view.isChoosing,
            hold = { view.isChoosing = true; view.toggle(it) }, tap = { if (view.isChoosing) view.toggle(it) else view.opened = it },
        ) {
            Headline(stringResource(R.string.gallery), size = 50)
            Text(stringResource(R.string.gallery_about), style = Theme.body, color = Theme.muted)
            Sources(gallery, view)
            if (shown.isNotEmpty()) {
                BlockButton(stringResource(if (view.isChoosing) R.string.stop_choosing else R.string.choose_photos), Modifier.testTag("select"), R.drawable.ic_check) {
                    if (view.isChoosing) view.stopChoosing() else view.isChoosing = true
                }
            }
        }
        if (view.isChoosing) Bottom {
            val chosen = view.chosen
            Text(pluralStringResource(R.plurals.selected, chosen.size, chosen.size), Modifier.testTag("chosen-count"), style = Theme.bodyStrong, color = Theme.ink)
            val single = remember(gallery.photos) { gallery.photos.filter { it.folder == null }.mapTo(HashSet()) { it.uri } }
            Actions(chosen.isNotEmpty(), { use(chosen); view.stopChoosing() }, if (chosen.isNotEmpty() && single.containsAll(chosen)) ({ scope.launch { gallery.remove(chosen); view.stopChoosing() } }) else null)
        }
    }
    val opened = view.opened
    if (opened != null) {
        val first = shown.indexOfFirst { it.uri == opened }
        if (shown.isEmpty()) view.opened = null
        else Viewer(gallery, shown, first.coerceAtLeast(0), { view.opened = null }) { view.opened = null; use(listOf(it)) }
    }
}

@Composable
private fun Bottom(content: @Composable ColumnScope.() -> Unit) = Column {
    Rule()
    Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = Theme.readableWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp), content = content)
}

/** [remove] is null for photos in a folder: they are there as long as the folder is. */
@Composable
private fun Actions(enabled: Boolean, use: () -> Unit, remove: (() -> Unit)?) {
    val using: @Composable (Modifier) -> Unit = { BlockButton(stringResource(R.string.use_in_tool), it.testTag("use-photos"), primary = true, enabled = enabled, onClick = use) }
    if (remove == null) using(Modifier) else Pair({ BlockButton(stringResource(R.string.remove_from_gallery), it.testTag("remove-photos"), onClick = remove) }, using)
}

/** The gallery inside a tool. With [one], a tap is enough. */
@Composable
fun GallerySheet(one: Boolean, close: () -> Unit, picked: (List<Uri>) -> Unit) = FullScreen(R.string.gallery, close, R.string.cancel) {
    val view = rememberSaveable(saver = GalleryView.saver) { GalleryView() }
    val gallery = rememberGallery(view)
    val shown = remember(gallery.photos, view.folder) { gallery.shownIn(view) }
    PhotoGrid(gallery, view, shown, Modifier.weight(1f), isChoosing = !one, hold = null, tap = { if (one) picked(listOf(it)) else view.toggle(it) }) {
        Sources(gallery, view)
    }
    if (!one) Bottom {
        val count = view.chosen.size
        BlockButton(if (count == 0) stringResource(R.string.add_photos) else pluralStringResource(R.plurals.add_chosen, count, count), Modifier.testTag("add-chosen"), primary = true, enabled = count > 0) { picked(view.chosen) }
    }
}

/** What to add, which folder to look at, and what is wrong. */
@Composable
private fun Sources(gallery: Gallery, view: GalleryView) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val scope = rememberCoroutineScope()
    fun add(uris: List<Uri>) { if (uris.isNotEmpty()) scope.launch { view.added = gallery.add(uris) } }
    val photos = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { add(it) }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { add(listOfNotNull(it)) }
    Pair(
        { BlockButton(stringResource(R.string.add_photos), it.testTag("gallery-photos"), R.drawable.ic_photo) { photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) } },
        // Where the camera puts its photos.
        { BlockButton(stringResource(R.string.add_folder), it.testTag("gallery-folder"), R.drawable.ic_folder) { folder.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:DCIM")) } },
    )
    val (refused, pushedOut) = view.added ?: Gallery.Added(0, 0)
    if (refused > 0) Wrong(pluralStringResource(R.plurals.photos_refused, refused, refused))
    if (pushedOut > 0) Wrong(pluralStringResource(R.plurals.photos_pushed_out, pushedOut, pushedOut))
    if (gallery.isCut) Text(stringResource(R.string.gallery_cut, NumberFormat.getInstance().format(Gallery.MOST_PHOTOS)), style = Theme.small, color = Theme.muted)
    if (!gallery.isReady) Text(stringResource(R.string.reading), style = Theme.body, color = Theme.muted)
    if (gallery.isReady && gallery.isEmpty) Text(stringResource(R.string.gallery_empty), Modifier.testTag("gallery-empty"), style = Theme.body, color = Theme.ink)
    if (gallery.folders.isEmpty()) return@Column
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(-Theme.rule)) {
        for (one in listOf(null) + gallery.folders) {
            val isShown = one?.uri == view.folder
            Box(
                Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 48.dp).background(if (isShown) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)
                    .selectable(isShown, role = Role.RadioButton) { view.folder = one?.uri }.padding(horizontal = 14.dp, vertical = 6.dp),
                Alignment.Center,
            ) { Text(one?.name ?: stringResource(R.string.all_photos), style = Theme.smallStrong, color = if (isShown) Theme.background else Theme.ink) }
        }
    }
    val now = gallery.folders.find { it.uri == view.folder }
    for (one in gallery.folders) if (!one.canOpen && (now == null || now == one)) Wrong("${one.name}: ${stringResource(R.string.folder_gone)}")
    if (now != null) {
        if (now.canOpen && gallery.photos.none { it.folder == now.uri }) Text(stringResource(R.string.folder_empty), style = Theme.body, color = Theme.ink)
        BlockButton(stringResource(R.string.remove_folder), Modifier.testTag("remove-folder"), R.drawable.ic_remove) { scope.launch { gallery.remove(listOf(now.uri)) } }
        Text(stringResource(R.string.stays_on_device), style = Theme.small, color = Theme.muted)
    }
}

@Composable
private fun Wrong(text: String) = Text(text, Modifier.testTag("gallery-problem"), style = Theme.small, color = Theme.danger)

@Composable
private fun PhotoGrid(
    gallery: Gallery, view: GalleryView, shown: List<Gallery.Photo>, modifier: Modifier, isChoosing: Boolean,
    hold: ((Uri) -> Unit)?, tap: (Uri) -> Unit, heading: @Composable ColumnScope.() -> Unit,
) = LazyVerticalGrid(
    GridCells.Adaptive(104.dp), modifier.fillMaxWidth().testTag("gallery"), view.grid, PaddingValues(bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
) {
    item("heading", { GridItemSpan(maxLineSpan) }) {
        Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = Theme.readableWidth).fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp), content = heading)
        }
    }
    itemsIndexed(shown, { _, photo -> photo.uri.toString() }) { index, photo ->
        Tile(gallery, photo, photo.name ?: stringResource(R.string.photo_number, index + 1), if (isChoosing) view.chosen.indexOf(photo.uri) else null, hold?.let { { it(photo.uri) } }) { tap(photo.uri) }
    }
}

/** What came of loading a picture. Null [picture]: it can't be opened. */
private class Loaded(val picture: Bitmap?)

/** [place] is where the photo is among the chosen ones: -1 if it isn't, and null while nothing is being chosen. */
@Composable
private fun Tile(gallery: Gallery, photo: Gallery.Photo, name: String, place: Int?, hold: (() -> Unit)?, tap: () -> Unit) {
    val loaded by produceState(gallery.knownThumbnail(photo)?.let(::Loaded), photo.uri) { if (value == null) value = Loaded(gallery.thumbnail(photo)) }
    val isChosen = place != null && place >= 0
    Box(
        Modifier.aspectRatio(1f).background(Theme.sunken).testTag("gallery-photo")
            .combinedClickable(
                onClickLabel = stringResource(if (place == null) R.string.open_photo else R.string.select_photo), role = if (place == null) Role.Button else Role.Checkbox,
                onLongClickLabel = stringResource(R.string.select_photo), onLongClick = hold?.takeIf { place == null }, onClick = tap,
            ).semantics { contentDescription = name; if (place != null) selected = isChosen },
        Alignment.Center,
    ) {
        val picture = loaded?.picture
        if (picture != null) Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (loaded != null) Icon(painterResource(R.drawable.ic_eye_off), null, tint = Theme.muted)
        if (isChosen) Box(Modifier.fillMaxSize().border(4.dp, Theme.ink))
        if (place != null) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(if (isChosen) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink), Alignment.Center) {
            if (isChosen) Text("${place + 1}", style = Theme.eyebrow, color = Theme.background)
        }
    }
}

/** One photo at a time, over the whole screen. */
@Composable
private fun Viewer(gallery: Gallery, photos: List<Gallery.Photo>, first: Int, close: () -> Unit, use: (Uri) -> Unit) = FullScreen(R.string.gallery, close) {
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(first) { photos.size }
    val now = pager.currentPage.coerceIn(photos.indices)
    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().testTag("gallery-viewer"), key = { photos[it].uri.toString() }) { page ->
        val photo = photos[page]
        ZoomPhoto(photo.uri, photo.name ?: stringResource(R.string.photo_number, page + 1), {
            Text(stringResource(R.string.photo_gone), Modifier.testTag("photo-gone").padding(32.dp), style = Theme.body, color = Theme.ink, textAlign = TextAlign.Center)
        }) { gallery.picture(photo, 3000) }
    }
    Bottom {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            SymbolButton(R.drawable.ic_left, R.string.previous_photo, now > 0) { scope.launch { pager.animateScrollToPage(now - 1) } }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                photos[now].name?.let { Text(it, style = Theme.smallStrong, color = Theme.ink, textAlign = TextAlign.Center, maxLines = 2) }
                Text(stringResource(R.string.photo_of, now + 1, photos.size), Modifier.testTag("photo-of"), style = Theme.small, color = Theme.muted)
            }
            SymbolButton(R.drawable.ic_right, R.string.next_photo, now < photos.lastIndex) { scope.launch { pager.animateScrollToPage(now + 1) } }
        }
        val photo = photos[now]
        Actions(true, { use(photo.uri) }, if (photo.folder == null) ({ scope.launch { gallery.remove(listOf(photo.uri)) } }) else null)
    }
}
