package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import tools.tinybench.android.job.ToolJob

/** For a tool that works on one photo: the photo, and below it, or next to it on a low or wide screen, what to do with it. */
@Composable
fun ColumnScope.PhotoStudio(job: ToolJob, photo: @Composable BoxScope.() -> Unit, end: @Composable () -> Unit = { RunBar(job) }, choices: @Composable ColumnScope.() -> Unit) {
    val list: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).testTag("choices").padding(20.dp), Arrangement.spacedBy(16.dp), content = choices)
    }
    val run: @Composable (Modifier) -> Unit = { modifier -> Column(modifier) { Rule(); Box(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) { end() } } }
    Rule()
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val tall = maxHeight
        // Without the keyboard, or everything would move, and typing would end, just as it opens.
        val room = maxHeight + with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
        if (maxWidth > room || room < 480.dp) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(Theme.sunken), content = photo)
                Box(Modifier.width(Theme.rule).fillMaxHeight().background(Theme.ink))
                Column(Modifier.width(minOf(400.dp, this@BoxWithConstraints.maxWidth / 2)).fillMaxHeight()) { list(Modifier.weight(1f)); run(Modifier) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().background(Theme.sunken), content = photo)
                Rule()
                list(Modifier.align(Alignment.CenterHorizontally).widthIn(max = Theme.readableWidth).heightIn(max = tall * 0.42f))
                run(Modifier.align(Alignment.CenterHorizontally).widthIn(max = Theme.readableWidth))
            }
        }
    }
}

/** Where a picture is on the screen when all of it is in sight. */
class PhotoPlace(view: Size, val width: Float, val height: Float, margin: Float) {
    val scale = minOf((view.width - margin * 2) / width, (view.height - margin * 2) / height).coerceAtLeast(0.0001f)
    val corner = Offset((view.width - width * scale) / 2, (view.height - height * scale) / 2)
    val size = Size(width * scale, height * scale)
    fun onScreen(x: Float, y: Float) = Offset(corner.x + x * scale, corner.y + y * scale)
    fun onPhoto(at: Offset) = (at - corner) / scale
}
