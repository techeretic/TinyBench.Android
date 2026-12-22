package tools.tinybench.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.job.ViewedFile

/** Shows a file full screen. */
@Composable
fun FileViewer(file: ViewedFile, close: () -> Unit) {
    Column(
        // Touches that nothing here uses must not reach the screen underneath.
        Modifier.fillMaxSize().background(Theme.background).pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing).testTag("viewer"),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(
                file.name, Modifier.weight(1f), style = Theme.bodyStrong, color = Theme.ink, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            TextButton(close, Modifier.testTag("close-viewer"), shape = RectangleShape) {
                Text(stringResource(R.string.done), style = Theme.action, color = Theme.ink)
            }
        }
        Rule()
        if (file.isPdf) PdfReader(file) else PhotoViewer(file)
    }
}

/** A result can be compared with its original at the same zoom. */
@Composable
private fun ColumnScope.PhotoViewer(file: ViewedFile) {
    var showsOriginal by remember { mutableStateOf(false) }
    val shown = file.original?.takeIf { showsOriginal } ?: file.file
    // Sharp when zoomed in, without the memory a full 48-megapixel photo needs.
    val picture by produceState<Bitmap?>(null, shown) {
        value = withContext(Dispatchers.Default) { runCatching { ImageFiles.picture(shown, 3000) }.getOrNull() } ?: value
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.weight(1f).fillMaxWidth().background(Theme.sunken).clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    val reach = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
                    offset = Offset((offset.x + pan.x).coerceIn(-reach.x, reach.x), (offset.y + pan.y).coerceIn(-reach.y, reach.y))
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 3f; offset = Offset.Zero }) },
        Alignment.Center,
    ) {
        picture?.let {
            Image(
                it.asImageBitmap(), file.name,
                Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            )
        }
    }
    if (file.original != null) {
        Rule()
        Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
            Choices(
                stringResource(R.string.view_photo), listOf(false, true), showsOriginal,
                { stringResource(if (it) R.string.original else R.string.result) },
            ) { showsOriginal = it }
        }
    }
}
