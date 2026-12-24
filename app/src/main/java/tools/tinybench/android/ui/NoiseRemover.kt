package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.job.Cleaning
import tools.tinybench.android.job.ToolJob

/** A part of the photo up close, and how much noise goes. */
@Composable
fun ColumnScope.NoiseRemover(job: ToolJob) {
    val now = job.cleaning ?: return
    PhotoStudio(job, { NoiseStage(now) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val photo = now.photo
            Text(
                photo.iso?.let { stringResource(R.string.size_and_iso, photo.width, photo.height, it) } ?: stringResource(R.string.size_no_iso, photo.width, photo.height),
                Modifier.weight(1f), style = Theme.small, color = Theme.muted,
            )
            CompareButton(now.isComparing) { now.isComparing = it }
        }
        PhotoChooser(now.chosen, now.photos.map { it.name }, now::choose)
        AmountRow(stringResource(R.string.noise_grain), stringResource(R.string.percent, now.mix.grain), "noise-grain", now.mix.grain, 0..100) { now.set(now.mix.copy(grain = it)) }
        AmountRow(stringResource(R.string.noise_color), stringResource(R.string.percent, now.mix.color), "noise-color", now.mix.color, 0..100) { now.set(now.mix.copy(color = it)) }
        AmountRow(stringResource(R.string.noise_detail), stringResource(R.string.percent, now.mix.detail), "noise-detail", now.mix.detail, 0..100) { now.set(now.mix.copy(detail = it)) }
        Toggle(stringResource(R.string.noise_automatic), now.isAutomatic, now::automatic)
        val format = job.options.resizeTo
        Choices(stringResource(R.string.save_as), listOf(null) + ImageFormat.entries, format, { it?.title ?: stringResource(R.string.same_format) }) { job.options = job.options.copy(resizeTo = it) }
        FinishRow(format, job.options.finish) { job.options = job.options.copy(finish = it) }
    }
}

@Composable
private fun BoxScope.NoiseStage(now: Cleaning) {
    // Each pixel of the photo is a few on the screen, or they would be too small to judge.
    val zoom = (LocalDensity.current.density * 0.75f).roundToInt().coerceAtLeast(1)
    val shown = now.shown
    val picture = remember(shown, now.isComparing) { (if (now.isComparing) shown?.before else shown?.after)?.asImageBitmap() }
    val name = stringResource(if (now.isComparing) R.string.noise_before else R.string.noise_after)
    val moves = listOf(R.string.pixel_left to (-1 to 0), R.string.pixel_right to (1 to 0), R.string.pixel_up to (0 to -1), R.string.pixel_down to (0 to 1)).map { (word, by) ->
        CustomAccessibilityAction(stringResource(word)) { now.move(by.first * 200f, by.second * 200f); true }
    }
    Canvas(
        Modifier.fillMaxSize().onSizeChanged { now.look(it.width / zoom, it.height / zoom) }.testTag("noise-stage").semantics { contentDescription = name; customActions = moves }
            .pointerInput(now) { detectDragGestures { change, by -> change.consume(); now.move(-by.x / zoom, -by.y / zoom) } },
    ) {
        if (picture == null) return@Canvas
        val across = picture.width * zoom; val down = picture.height * zoom
        drawImage(picture, dstOffset = IntOffset(((size.width - across) / 2).roundToInt(), ((size.height - down) / 2).roundToInt()), dstSize = IntSize(across, down))
    }
    val map = now.map ?: return
    if (shown == null || (shown.part.width() == now.photo.width && shown.part.height() == now.photo.height)) return
    val small = remember(map) { map.asImageBitmap() }
    val scale = 96f / maxOf(map.width, map.height)
    val mapName = stringResource(R.string.noise_map)
    Box(Modifier.align(Alignment.TopEnd).padding(12.dp).background(Theme.surface).border(Theme.rule, Theme.ink).padding(Theme.rule)) {
        Canvas(
            Modifier.size((map.width * scale).coerceAtLeast(16f).dp, (map.height * scale).coerceAtLeast(16f).dp).testTag("noise-map").semantics { contentDescription = mapName }.pointerInput(now) {
                awaitEachGesture {
                    var finger = awaitFirstDown()
                    while (finger.pressed) {
                        now.look(finger.position.x / size.width to finger.position.y / size.height)
                        finger.consume()
                        finger = awaitPointerEvent().changes.find { it.id == finger.id } ?: break
                    }
                }
            },
        ) {
            drawImage(small, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            val part = shown.part
            val x = size.width / now.photo.width; val y = size.height / now.photo.height
            val (corner, area) = Offset(part.left * x, part.top * y) to Size(part.width() * x, part.height() * y)
            drawRect(Color.Black, corner, area, style = Stroke(4.dp.toPx()))
            drawRect(Color.White, corner, area, style = Stroke(2.dp.toPx()))
        }
    }
}
