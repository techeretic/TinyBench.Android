package tools.tinybench.android.ui

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageDetails
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.job.ViewedFile

/** A photo to zoom into, next to its original when there is one, with what the file says about itself. */
@Composable
fun ColumnScope.PhotoReader(file: ViewedFile) {
    var showsDetails by rememberSaveable { mutableStateOf(file.showsDetails) }
    var showsOriginal by rememberSaveable { mutableStateOf(false) }
    val shown = file.original?.takeIf { showsOriginal } ?: file.file
    Box(Modifier.weight(1f).fillMaxWidth()) {
        // Under the details, so the zoom is still there after them.
        Photo(shown, file.name)
        if (showsDetails) DetailsList(shown)
    }
    Rule()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (file.original != null) {
            BarButton(if (showsOriginal) R.string.result else R.string.original, R.drawable.ic_photo, "compare") { showsOriginal = !showsOriginal }
        } else {
            Box(Modifier)
        }
        BarButton(
            if (showsDetails) R.string.photo else R.string.details, if (showsDetails) R.drawable.ic_eye else R.drawable.ic_info, "details",
        ) { showsDetails = !showsDetails }
    }
}

@Composable
private fun BarButton(@StringRes text: Int, @DrawableRes symbol: Int, tag: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.testTag(tag), shape = RectangleShape) { SymbolText(stringResource(text), symbol, Theme.ink) }

/** Comparing keeps the spot that was zoomed into. */
@Composable
private fun Photo(shown: File, name: String) = ZoomPhoto(shown, name) {
    // Sharp when zoomed in, without the memory a full 48-megapixel photo needs.
    withContext(Dispatchers.Default) { runCatching { ImageFiles.picture(shown, 3000) }.getOrNull() }
}

/** A picture to zoom into. [failed] is shown if there is none. Swipes are left to the screen around it until it is zoomed in. */
@Composable
fun ZoomPhoto(key: Any, name: String, failed: @Composable () -> Unit = { }, load: suspend () -> Bitmap?) {
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    var hasFailed by remember { mutableStateOf(false) }
    LaunchedEffect(key) { val new = load(); hasFailed = new == null; if (new != null) picture = new }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().background(Theme.sunken).clipToBounds()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (scale > 1f || event.changes.count { it.pressed } > 1) {
                            val pan = event.calculatePan()
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                            val reach = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
                            offset = Offset((offset.x + pan.x).coerceIn(-reach.x, reach.x), (offset.y + pan.y).coerceIn(-reach.y, reach.y))
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 3f; offset = Offset.Zero }) },
        Alignment.Center,
    ) {
        picture?.let {
            Image(
                it.asImageBitmap(), name,
                Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            )
        }
        if (hasFailed && picture == null) failed()
    }
}

/** What a photo says about itself. */
@Composable
private fun DetailsList(file: File) {
    val details by produceState<ImageDetails?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { ImageDetails.read(file) }.getOrNull() }
    }
    SelectionContainer(Modifier.fillMaxSize().background(Theme.background).pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.testTag("details-list").verticalScroll(rememberScrollState()).padding(vertical = 12.dp), Arrangement.spacedBy(16.dp)) {
            val found = details ?: return@Column
            if (found.isEmpty) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(R.drawable.ic_check), null, tint = Theme.success)
                    Text(stringResource(R.string.no_details), style = Theme.bodyStrong, color = Theme.success)
                }
            }
            for (section in found.sections) {
                Column {
                    SectionLabel(section.name)
                    for (field in section.fields) Fact(field, isPrivate = section.name == R.string.location)
                }
            }
        }
    }
}

@Composable
private fun Fact(field: ImageDetails.Field, isPrivate: Boolean) = Column(Modifier.semantics(mergeDescendants = true) { }) {
    val name: @Composable () -> Unit = { Text(stringResource(field.name), style = Theme.body, color = Theme.muted) }
    val value: @Composable (Modifier, TextAlign) -> Unit = { modifier, align ->
        Text(
            field.value ?: stringResource(R.string.yes), modifier, style = Theme.bodyStrong,
            color = if (isPrivate) Theme.danger else Theme.ink, textAlign = align,
        )
    }
    if (isLargeText) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) { name(); value(Modifier, TextAlign.Start) }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp)) {
            name()
            value(Modifier.weight(1f), TextAlign.End)
        }
    }
    Rule(1.dp, Theme.row)
}
