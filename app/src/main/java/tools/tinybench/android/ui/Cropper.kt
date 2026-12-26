package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.PhotoCrop
import tools.tinybench.android.core.PhotoShape
import tools.tinybench.android.job.ToolJob

/** The photo as it is turned, with a frame around what stays. */
@Composable
fun ColumnScope.Cropper(job: ToolJob) {
    val crop = job.crop ?: return
    val preview = job.preview
    val picture = remember(preview, crop.turn) { preview?.let { PhotoCrop.turned(it, crop.turn).asImageBitmap() } }
    fun change(edit: PhotoCrop.() -> PhotoCrop) { if (!job.isWorking) job.crop = job.crop?.edit() }
    PhotoStudio(job, { if (picture != null) CropStage(crop, picture, ::change) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Text(
                stringResource(R.string.crop_size, crop.area.width, crop.area.height, crop.width, crop.height),
                Modifier.weight(1f).testTag("crop-size").semantics { liveRegion = LiveRegionMode.Polite }, style = Theme.bodyStrong, color = Theme.ink,
            )
            TextButton({ change { reset() } }, Modifier.testTag("crop-reset"), shape = RectangleShape) { Text(stringResource(R.string.reset), style = Theme.action, color = Theme.ink) }
        }
        CropControls(crop, ::change)
        Choices(stringResource(R.string.save_as), listOf(null) + ImageFormat.entries, job.options.resizeTo, { it?.title ?: stringResource(R.string.same_format) }) {
            job.options = job.options.copy(resizeTo = it)
        }
    }
}

/** The shape of the frame, and buttons to turn and mirror. */
@Composable
fun CropControls(crop: PhotoCrop, change: (PhotoCrop.() -> PhotoCrop) -> Unit) {
    Choices(
        stringResource(R.string.aspect_ratio), PhotoShape.entries, crop.shape,
        { if (it == PhotoShape.FREE) stringResource(R.string.free) else "${it.across}:${it.down}" },
    ) { change { shaped(it) } }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        SymbolButton(R.drawable.ic_rotate_left, stringResource(R.string.rotate_left), Modifier.testTag("rotate-left")) { change { turned(turn.left()) } }
        SymbolButton(R.drawable.ic_rotate, stringResource(R.string.rotate_right), Modifier.testTag("rotate-right")) { change { turned(turn.right()) } }
        SymbolButton(R.drawable.ic_mirror, stringResource(R.string.mirror_across), Modifier.testTag("mirror-across")) { change { turned(turn.mirrored(across = true)) } }
        SymbolButton(R.drawable.ic_mirror_down, stringResource(R.string.mirror_down), Modifier.testTag("mirror-down")) { change { turned(turn.mirrored(across = false)) } }
    }
}

/** Drag a corner to pull it, or the inside to move the frame. */
@Composable
fun CropStage(crop: PhotoCrop, picture: ImageBitmap, change: (PhotoCrop.() -> PhotoCrop) -> Unit) {
    val now by rememberUpdatedState(crop)
    val perform by rememberUpdatedState(change)
    val name = stringResource(R.string.crop_frame)
    val state = stringResource(R.string.crop_size, crop.area.width, crop.area.height, crop.width, crop.height)
    val steps = listOf<Pair<Int, PhotoCrop.() -> PhotoCrop>>(
        R.string.smaller_frame to { scaled(0.9) }, R.string.larger_frame to { scaled(1 / 0.9) },
        R.string.frame_left to { moved(-width / 20.0, 0.0) }, R.string.frame_right to { moved(width / 20.0, 0.0) },
        R.string.frame_up to { moved(0.0, -height / 20.0) }, R.string.frame_down to { moved(0.0, height / 20.0) },
    ).map { (words, step) -> CustomAccessibilityAction(stringResource(words)) { perform(step); true } }
    Canvas(
        Modifier.fillMaxSize().testTag("crop-stage").semantics { contentDescription = name; stateDescription = state; customActions = steps }
            .pointerInput(Unit) {
                val margin = 20.dp.toPx()
                val reach = 32.dp.toPx()
                fun place() = PhotoPlace(Size(size.width.toFloat(), size.height.toFloat()), now.width.toFloat(), now.height.toFloat(), margin)
                fun corner(place: PhotoPlace, corner: PhotoCrop.Corner) =
                    place.onScreen((if (corner.isLeft) now.area.x else now.area.right).toFloat(), (if (corner.isTop) now.area.y else now.area.bottom).toFloat())
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val place = place()
                    val start = now
                    val nearest = PhotoCrop.Corner.entries.minBy { (corner(place, it) - down.position).getDistance() }
                    val at = corner(place, nearest)
                    // In a small frame, the middle still has to move it.
                    val frame = Size(start.area.width * place.scale, start.area.height * place.scale)
                    val isInside = place.onPhoto(down.position).let { it.x >= start.area.x && it.x <= start.area.right && it.y >= start.area.y && it.y <= start.area.bottom }
                    val near = if (isInside) minOf(reach, frame.width / 3, frame.height / 3) else reach
                    val isCorner = (at - down.position).getDistance() <= near
                    if (!isCorner && !isInside) return@awaitEachGesture
                    // The finger is rarely right on the corner, so what is between them stays.
                    val gap = at - down.position
                    while (true) {
                        val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                        if (!finger.pressed) break
                        if (!finger.positionChanged()) continue
                        if (isCorner) {
                            val to = place.onPhoto(finger.position + gap)
                            perform { start.pulled(nearest, to.x.toDouble(), to.y.toDouble()) }
                        } else {
                            val by = (finger.position - down.position) / place.scale
                            perform { start.moved(by.x.toDouble(), by.y.toDouble()) }
                        }
                        finger.consume()
                    }
                }
            },
    ) {
        val place = PhotoPlace(size, crop.width.toFloat(), crop.height.toFloat(), 20.dp.toPx())
        drawImage(
            picture, dstOffset = IntOffset(place.corner.x.roundToInt(), place.corner.y.roundToInt()),
            dstSize = IntSize(place.size.width.roundToInt().coerceAtLeast(1), place.size.height.roundToInt().coerceAtLeast(1)),
        )
        val from = place.onScreen(crop.area.x.toFloat(), crop.area.y.toFloat())
        val to = place.onScreen(crop.area.right.toFloat(), crop.area.bottom.toFloat())
        val end = Offset(place.corner.x + place.size.width, place.corner.y + place.size.height)
        val shade = Color.Black.copy(alpha = 0.6f)
        fun cover(a: Offset, b: Offset) = drawRect(shade, a, Size((b.x - a.x).coerceAtLeast(0f), (b.y - a.y).coerceAtLeast(0f)))
        cover(place.corner, Offset(end.x, from.y))
        cover(Offset(place.corner.x, to.y), end)
        cover(Offset(place.corner.x, from.y), Offset(from.x, to.y))
        cover(Offset(to.x, from.y), Offset(end.x, to.y))
        val area = Size(to.x - from.x, to.y - from.y)
        for (third in 1..2) {
            val x = from.x + area.width * third / 3
            val y = from.y + area.height * third / 3
            drawLine(Color.White.copy(alpha = 0.6f), Offset(x, from.y), Offset(x, to.y), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.6f), Offset(from.x, y), Offset(to.x, y), 1.dp.toPx())
        }
        // Two colours, so it can be seen on anything.
        drawRect(Color.Black, from, area, style = Stroke(4.dp.toPx()))
        drawRect(Color.White, from, area, style = Stroke(2.dp.toPx()))
        for (at in listOf(from, Offset(to.x, from.y), Offset(from.x, to.y), to)) {
            val half = 8.dp.toPx()
            drawRect(Color.Black, at - Offset(half, half), Size(half * 2, half * 2))
            drawRect(Color.White, at - Offset(half, half) * 0.75f, Size(half * 1.5f, half * 1.5f))
        }
    }
}
