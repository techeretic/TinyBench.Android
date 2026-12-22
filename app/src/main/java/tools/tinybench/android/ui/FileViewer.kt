package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tools.tinybench.android.R
import tools.tinybench.android.job.ViewedFile

/** Shows a file full screen, or next to the tool. Then there is nothing to close. */
@Composable
fun FileViewer(file: ViewedFile, modifier: Modifier = Modifier, close: (() -> Unit)?) {
    Column(
        // Touches that nothing here uses must not reach the screen underneath.
        modifier.fillMaxSize().background(Theme.background).pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing).testTag("viewer"),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(
                file.name, Modifier.weight(1f).then(if (close == null) Modifier.padding(vertical = 14.dp) else Modifier), style = Theme.bodyStrong, color = Theme.ink, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            if (close != null) TextButton(close, Modifier.testTag("close-viewer"), shape = RectangleShape) {
                Text(stringResource(R.string.done), style = Theme.action, color = Theme.ink)
            }
        }
        Rule()
        when {
            file.isPdf -> PdfReader(file)
            file.isText -> TextReader(file)
            else -> PhotoReader(file)
        }
    }
}
