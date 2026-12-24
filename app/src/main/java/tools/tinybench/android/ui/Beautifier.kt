package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import tools.tinybench.android.R
import tools.tinybench.android.core.GradientPreset
import tools.tinybench.android.core.ScreenshotStyle
import tools.tinybench.android.core.ScreenshotStyle.Mark
import tools.tinybench.android.core.ShadowPreset
import tools.tinybench.android.job.Styling
import tools.tinybench.android.job.ToolJob

private enum class Page(val title: Int) { GROUND(R.string.background), CARD(R.string.beauty_card), DRAW(R.string.beauty_draw), SAVE(R.string.save_part) }

/** A screenshot on a background, and what else can be done with it. */
@Composable
fun ColumnScope.Beautifier(job: ToolJob) {
    val now = job.styling ?: return
    val style = now.style
    var page by rememberSaveable { mutableStateOf(Page.GROUND) }
    PhotoStudio(job, { BeautyStage(now, page == Page.DRAW) }) {
        Choices(stringResource(R.string.edit), Page.entries, page, { stringResource(it.title) }) { page = it }
        when (page) {
            Page.GROUND -> {
                Choices(stringResource(R.string.background), ScreenshotStyle.Ground.entries, style.ground, { stringResource(it.title) }) { now.set(style.copy(ground = it)) }
                when (style.ground) {
                    ScreenshotStyle.Ground.GRADIENT -> GradientChoice(style.gradient) { now.set(style.copy(gradient = it)) }
                    ScreenshotStyle.Ground.COLOR -> ColorRow(R.string.background_color, "beauty-color", style.color) { now.set(style.copy(color = it and 0xFFFFFF)) }
                    ScreenshotStyle.Ground.IMAGE -> {
                        val scope = rememberCoroutineScope()
                        val pickers = rememberPickers(listOf("image/*"), one = true) { picked -> scope.launch { job.pickBackground(picked[0]) } }
                        Pair(
                            { BlockButton(stringResource(R.string.photos_title), it, R.drawable.ic_photo, onClick = pickers.photos) },
                            { BlockButton(stringResource(R.string.files), it, R.drawable.ic_folder, onClick = pickers.files) },
                        )
                        if (now.photo != null) AmountRow(stringResource(R.string.mark_blur), "${style.blur}", "beauty-blur", style.blur, 0..40) { now.set(style.copy(blur = it)) }
                        else Text(stringResource(R.string.background_hint), style = Theme.small, color = Theme.muted)
                    }
                    ScreenshotStyle.Ground.NONE -> Unit
                }
                AmountRow(stringResource(R.string.room_around), "${style.padding}", "beauty-padding", style.padding, 0..200, 4) { now.set(style.copy(padding = it)) }
                Choices(stringResource(R.string.shape), ScreenshotStyle.Shape.entries, style.shape, { it.title ?: stringResource(R.string.shape_fit) }) { now.set(style.copy(shape = it)) }
            }
            Page.CARD -> {
                Choices(stringResource(R.string.window_frame), ScreenshotStyle.Frame.entries, style.frame, { stringResource(it.title) }) { now.set(style.copy(frame = it)) }
                if (style.frame != ScreenshotStyle.Frame.NONE) TypedField(stringResource(R.string.frame_address), "beauty-address", style.address, { now.set(style.copy(address = it)) }, "example.com")
                AmountRow(stringResource(R.string.corner_radius), "${style.radius}", "beauty-radius", style.radius, 0..40) { now.set(style.copy(radius = it)) }
                val shadows = listOf(null) + ShadowPreset.entries.filter { preset -> preset.layers.none { it.isInset } }
                Choices(stringResource(R.string.shadow), shadows.take(4), style.shadow, { stringResource(it?.title ?: R.string.none) }) { now.set(style.copy(shadow = it)) }
                Choices(stringResource(R.string.stronger_shadows), shadows.drop(4), style.shadow, { stringResource(it?.title ?: R.string.none) }) { now.set(style.copy(shadow = it)) }
                TypedField(stringResource(R.string.beauty_watermark), "beauty-watermark", style.watermark, { now.set(style.copy(watermark = it)) }, "@you")
            }
            Page.DRAW -> DrawOptions(now)
            Page.SAVE -> {
                val (width, height) = now.size
                Choices(stringResource(R.string.taken_on), listOf(1, 2, 3), style.density, { stringResource(TAKEN_ON[it - 1]) }) { now.set(style.copy(density = it, scale = it)) }
                Choices(stringResource(R.string.output_size), listOf(1, 2, 3), style.scale, { "$it×" }) { now.set(style.copy(scale = it)) }
                Text(stringResource(R.string.pixels_by, width, height), Modifier.testTag("beauty-size"), style = Theme.bodyStrong, color = Theme.ink)
                Text(stringResource(if (now.isScaledDown) R.string.scaled_down else if (style.scale == style.density) R.string.every_pixel else R.string.not_every_pixel), style = Theme.small, color = Theme.muted)
            }
        }
    }
}

private val TAKEN_ON = listOf(R.string.taken_computer, R.string.taken_sharp, R.string.taken_phone)

@Composable
private fun DrawOptions(now: Styling) {
    Column(verticalArrangement = Arrangement.spacedBy(-Theme.rule)) {
        for (row in Mark.Kind.entries.chunked(3)) Choices(if (row[0] == Mark.Kind.BOX) stringResource(R.string.draw_on) else "", row, now.kind, { stringResource(it.title) }) { now.kind = it }
    }
    if (now.kind == Mark.Kind.TEXT) TypedField(stringResource(R.string.text_to_place), "beauty-text", now.text, { now.text = it }, stringResource(R.string.look_here))
    if (now.kind != Mark.Kind.BLUR && now.kind != Mark.Kind.PIXELATE) ColorRow(R.string.color, "beauty-mark-color", now.color) { now.color = it and 0xFFFFFF }
    Text(
        stringResource(when (now.kind) { Mark.Kind.TEXT -> R.string.draw_text_hint; Mark.Kind.COVER -> R.string.draw_cover_hint; Mark.Kind.BLUR, Mark.Kind.PIXELATE -> R.string.draw_blur_hint; else -> R.string.draw_mark_hint }),
        style = Theme.small, color = Theme.muted,
    )
    Column {
        now.style.marks.forEachIndexed { index, mark ->
            val name = stringResource(mark.kind.title) + if (mark.kind == Mark.Kind.TEXT) ": ${mark.text}" else ""
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}. $name", Modifier.weight(1f), style = Theme.body, color = Theme.ink)
                SymbolButton(R.drawable.ic_close, stringResource(R.string.remove, name)) { now.drop(index) }
            }
        }
    }
}

@Composable
fun GradientChoice(chosen: GradientPreset?, choose: (GradientPreset) -> Unit) = Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
    for (one in GradientPreset.entries) {
        val name = stringResource(one.title)
        val isChosen = one == chosen
        Box(
            Modifier.weight(1f).height(52.dp).border(if (isChosen) 4.dp else Theme.rule, Theme.ink).padding(if (isChosen) 6.dp else Theme.rule)
                .drawBehind { drawRect(ShaderBrush(one.gradient.shader(size.width, size.height))) }
                .selectable(isChosen, role = Role.RadioButton) { choose(one) }.semantics { contentDescription = name },
        )
    }
}

@Composable
private fun BeautyStage(now: Styling, canDraw: Boolean) {
    val shown = now.shown
    val picture = remember(shown) { shown?.picture?.asImageBitmap() }
    val name = stringResource(R.string.beauty_preview)
    val middle = CustomAccessibilityAction(stringResource(R.string.draw_in_middle)) { now.addInTheMiddle(); true }
    val latest by rememberUpdatedState(shown)
    Canvas(
        Modifier.fillMaxSize().testTag("beauty-stage").semantics { contentDescription = name; if (canDraw) customActions = listOf(middle) }.pointerInput(now, canDraw) {
            if (!canDraw) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val drawn = latest ?: return@awaitEachGesture
                val place = PhotoPlace(Size(size.width.toFloat(), size.height.toFloat()), drawn.picture.width.toFloat(), drawn.picture.height.toFloat(), 12.dp.toPx())
                fun pixel(at: Offset) = place.onPhoto(at).let {
                    IntOffset(((it.x - drawn.place.left) / drawn.place.width() * now.shot.width).roundToInt(), ((it.y - drawn.place.top) / drawn.place.height() * now.shot.height).roundToInt())
                }
                val from = pixel(down.position)
                now.draw(from.x, from.y, from.x, from.y)
                while (true) {
                    val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                    if (!finger.pressed) break
                    pixel(finger.position).let { now.draw(from.x, from.y, it.x, it.y) }
                    finger.consume()
                }
                now.keep()
            }
        },
    ) {
        if (picture == null) return@Canvas
        val place = PhotoPlace(size, picture.width.toFloat(), picture.height.toFloat(), 12.dp.toPx())
        drawImage(picture, dstOffset = IntOffset(place.corner.x.roundToInt(), place.corner.y.roundToInt()), dstSize = IntSize(place.size.width.roundToInt().coerceAtLeast(1), place.size.height.roundToInt().coerceAtLeast(1)))
    }
}
