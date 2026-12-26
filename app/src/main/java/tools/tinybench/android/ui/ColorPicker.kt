package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.ColorCode
import tools.tinybench.android.job.Exporting
import tools.tinybench.android.job.Picking
import tools.tinybench.android.job.ToolJob

/** A photo to point at, the color there, and the colors it is mostly made of. */
@Composable
fun ColumnScope.ColorPicker(job: ToolJob) {
    val now = job.picking ?: return
    val context = LocalContext.current
    PhotoStudio(job, { PickStage(now) }) {
        val color = now.color
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).background(Color(color)).border(Theme.rule, Theme.ink))
            Column(Modifier.weight(1f)) {
                Text(ColorCode.hex(color), Modifier.testTag("pointed-color"), style = Theme.bodyStrong, color = Theme.ink)
                Text(ColorCode.rgb(color), style = Theme.small, color = Theme.muted)
                Text(ColorCode.hsl(color), style = Theme.small, color = Theme.muted)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(R.string.at_pixel, now.x, now.y), Modifier.weight(1f), style = Theme.small, color = Theme.muted)
            SymbolButton(R.drawable.ic_left, R.string.pixel_left) { now.point(now.x - 1, now.y) }
            SymbolButton(R.drawable.ic_right, R.string.pixel_right) { now.point(now.x + 1, now.y) }
            SymbolButton(R.drawable.ic_up, R.string.pixel_up) { now.point(now.x, now.y - 1) }
            SymbolButton(R.drawable.ic_down, R.string.pixel_down) { now.point(now.x, now.y + 1) }
        }
        Pair(
            { BlockButton(stringResource(R.string.pick_color), it.testTag("pick"), R.drawable.ic_add) { now.pick(color) } },
            { BlockButton(stringResource(R.string.copy_code), it.testTag("copy-code"), R.drawable.ic_copy) { Exporting.copy(context, ColorCode.hex(color)) } },
        )
        if (now.isSmaller) Text(stringResource(R.string.picked_smaller, now.picture.width, now.picture.height), style = Theme.small, color = Theme.muted)
        if (now.picks.isNotEmpty()) {
            Column(Modifier.testTag("picks")) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(stringResource(R.string.picked_colors), Modifier.weight(1f).semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
                    TextButton({ Exporting.copy(context, now.picks.joinToString("\n", transform = ColorCode::hex)) }, shape = RectangleShape) { Text(stringResource(R.string.copy_all), style = Theme.action, color = Theme.ink) }
                    TextButton(now::clear, shape = RectangleShape) { Text(stringResource(R.string.clear), style = Theme.action, color = Theme.ink) }
                }
                for (pick in now.picks) ColorLine(pick, ColorCode.rgb(pick)) {
                    SymbolButton(R.drawable.ic_copy, stringResource(R.string.copy_one, ColorCode.hex(pick))) { Exporting.copy(context, ColorCode.hex(pick)) }
                    SymbolButton(R.drawable.ic_close, stringResource(R.string.remove, ColorCode.hex(pick))) { now.drop(pick) }
                }
            }
        }
        Column(Modifier.testTag("main-colors")) {
            Text(stringResource(R.string.main_colors), Modifier.semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
            for (found in now.main) ColorLine(found.color, stringResource(R.string.percent, (found.share * 100).roundToInt()), stringResource(R.string.pick_one, ColorCode.hex(found.color)), { now.pick(found.color) }) {
                SymbolButton(R.drawable.ic_copy, stringResource(R.string.copy_one, ColorCode.hex(found.color))) { Exporting.copy(context, ColorCode.hex(found.color)) }
            }
        }
        Choices(stringResource(R.string.number_of_colors), listOf(3, 4, 5, 6, 8, 10), now.count, { "$it" }) { now.find(it) }
        Choices(stringResource(R.string.save_as), Picking.Code.entries, now.code, { it.title }) { now.code = it }
    }
}

@Composable
private fun ColorLine(color: Int, detail: String, action: String? = null, pick: (() -> Unit)? = null, end: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (pick != null) Modifier.clickable(onClickLabel = action, role = Role.Button, onClick = pick) else Modifier),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(32.dp).background(Color(color)).border(1.dp, Theme.ink))
    Text(ColorCode.hex(color), style = Theme.bodyStrong, color = Theme.ink)
    Text(detail, Modifier.weight(1f), style = Theme.small, color = Theme.muted)
    end()
}

/** The pixels around the point are shown large, on the other side of the photo. */
@Composable
private fun PickStage(now: Picking) {
    val picture = remember(now.picture) { now.picture.asImageBitmap() }
    val name = stringResource(R.string.pick_stage)
    val state = stringResource(R.string.pick_state, ColorCode.hex(now.color), now.x, now.y)
    val moves = listOf(R.string.pixel_left to (-10 to 0), R.string.pixel_right to (10 to 0), R.string.pixel_up to (0 to -10), R.string.pixel_down to (0 to 10)).map { (word, by) ->
        CustomAccessibilityAction(stringResource(word)) { now.point(now.x + by.first, now.y + by.second); true }
    }
    val (line, paper) = Theme.ink to Theme.background
    Canvas(
        Modifier.fillMaxSize().testTag("pick-stage").semantics { contentDescription = name; stateDescription = state; customActions = moves }.pointerInput(now) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val place = PhotoPlace(Size(size.width.toFloat(), size.height.toFloat()), picture.width.toFloat(), picture.height.toFloat(), 16.dp.toPx())
                fun follow(at: Offset) { place.onPhoto(at).let { now.point(floor(it.x).toInt(), floor(it.y).toInt()) } }
                follow(down.position)
                while (true) {
                    val change = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                    if (!change.pressed) break
                    follow(change.position)
                    change.consume()
                }
            }
        },
    ) {
        val place = PhotoPlace(size, picture.width.toFloat(), picture.height.toFloat(), 16.dp.toPx())
        drawImage(picture, dstOffset = IntOffset(place.corner.x.roundToInt(), place.corner.y.roundToInt()), dstSize = IntSize(place.size.width.roundToInt(), place.size.height.roundToInt()))
        val point = place.onScreen(now.x + 0.5f, now.y + 0.5f)
        drawCircle(Color.Black, 9.dp.toPx(), point, style = Stroke(4.dp.toPx()))
        drawCircle(Color.White, 9.dp.toPx(), point, style = Stroke(2.dp.toPx()))
        // The magnifier.
        val cell = floor(12.dp.toPx())
        val side = cell * ACROSS
        val corner = Offset(if (point.x > size.width / 2) 12.dp.toPx() else size.width - side - 12.dp.toPx(), 12.dp.toPx())
        drawRect(paper, corner, Size(side, side))
        val half = ACROSS / 2
        val left = (now.x - half).coerceAtLeast(0); val top = (now.y - half).coerceAtLeast(0)
        val right = (now.x + half + 1).coerceAtMost(picture.width); val bottom = (now.y + half + 1).coerceAtMost(picture.height)
        drawImage(
            picture, IntOffset(left, top), IntSize(right - left, bottom - top),
            IntOffset((corner.x + (left - now.x + half) * cell).roundToInt(), (corner.y + (top - now.y + half) * cell).roundToInt()),
            IntSize(((right - left) * cell).roundToInt(), ((bottom - top) * cell).roundToInt()), filterQuality = FilterQuality.None,
        )
        drawRect(if (ColorCode.isLight(now.color)) Color.Black else Color.White, corner + Offset(half * cell, half * cell), Size(cell, cell), style = Stroke(2.dp.toPx()))
        drawRect(line, corner, Size(side, side), style = Stroke(Theme.rule.toPx()))
    }
}

/** Pixels in the magnifier. */
private const val ACROSS = 11
