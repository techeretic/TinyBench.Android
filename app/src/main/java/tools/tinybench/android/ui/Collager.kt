package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.Collage
import tools.tinybench.android.core.Collage.Cell
import tools.tinybench.android.core.Collage.Look
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.job.Collaging
import tools.tinybench.android.job.ToolJob

/** The collage, and its layout, looks and photos. */
@Composable
fun ColumnScope.Collager(job: ToolJob) {
    val now = job.collage ?: return
    val pickers = rememberPickers(listOf("image/*")) { job.add(it) }
    PhotoStudio(job, { CollageStage(now) }) {
        Layouts(now)
        Choices(stringResource(R.string.shape), Collage.Shape.entries, now.shape, { stringResource(it.title) }) { now.shape = it }
        val cell = now.selected
        val piece = now.pieces[cell]
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.chosen_photo, cell + 1, now.pieces.size, piece.name), Modifier.testTag("chosen-photo").semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
            Text(stringResource(R.string.collage_note), style = Theme.small, color = Theme.muted)
            val zoom = (piece.look.zoom * 100).roundToInt()
            AmountRow(stringResource(R.string.zoom), stringResource(R.string.percent, zoom), "zoom", zoom, 100..400, 5) { new -> now.look(cell) { it.zoomed(new / 100.0) } }
            Pair(
                { BlockButton(stringResource(R.string.move_earlier), it.testTag("earlier"), enabled = cell > 0, onClick = { now.swap(cell, cell - 1) }) },
                { BlockButton(stringResource(R.string.move_later), it.testTag("later"), enabled = cell < now.pieces.size - 1, onClick = { now.swap(cell, cell + 1) }) },
            )
            Pair(
                { BlockButton(stringResource(R.string.reset), it, enabled = piece.look != Look(), onClick = { now.look(cell) { Look() } }) },
                { BlockButton(stringResource(R.string.take_out), it.testTag("take-out"), enabled = !job.isWorking, onClick = { job.remove(piece.id) }) },
            )
        }
        AmountRow(stringResource(R.string.spacing), percent(now.gap / 10.0), "spacing", now.gap, 0..60) { now.gap = it }
        AmountRow(stringResource(R.string.corners), percent(now.corner / 2.0), "corners", now.corner, 0..20) { now.corner = it }
        Toggle(stringResource(R.string.blur_behind), now.isBlurred) { now.isBlurred = it }
        if (!now.isBlurred) ColorRow(R.string.background, "collage-behind", now.background) { now.background = it }
        Choices(stringResource(R.string.longest_side), listOf(1080, 2048, 4096), now.longest, { stringResource(R.string.pixels, it) }) { now.longest = it }
        Text(stringResource(R.string.joined_size, now.size.width, now.size.height), Modifier.testTag("collage-size"), style = Theme.small, color = Theme.muted)
        Choices(stringResource(R.string.save_as), listOf(ImageFormat.JPEG, ImageFormat.PNG), now.format, { it.title }) { now.format = it }
        if (job.items.size < Collage.MOST) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.add_more_photos, job.items.size, Collage.MOST), Modifier.semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
                Pair(
                    { BlockButton(stringResource(R.string.photos_title), it, R.drawable.ic_photo, enabled = !job.isWorking, onClick = pickers.photos) },
                    { BlockButton(stringResource(R.string.files), it, R.drawable.ic_folder, enabled = !job.isWorking, onClick = pickers.files) },
                )
            }
        }
    }
}

@Composable
private fun percent(value: Double) = NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(value / 100)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Layouts(now: Collaging) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.layout), Modifier.semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
    FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for (layout in now.layouts) {
            val isChosen = layout == now.layout
            val name = stringResource(layout.title)
            val ink = if (isChosen) Theme.background else Theme.ink
            val cells = now.cells(1.0, layout)
            Box(
                Modifier.size(52.dp).background(if (isChosen) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)
                    .selectable(isChosen, role = Role.RadioButton) { now.layout = layout }.testTag("layout-${layout.name}").semantics { contentDescription = name }.padding(9.dp),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    for (cell in Collage.place(cells, size.width.toDouble(), size.height.toDouble(), 2.dp.toPx().toDouble())) {
                        drawRect(ink, Offset(cell.x.toFloat(), cell.y.toFloat()), Size(cell.width.toFloat(), cell.height.toFloat()))
                    }
                }
            }
        }
    }
}

/** A finger moves a photo in its cell, or drops it on another one. Two fingers make it larger. */
@Composable
private fun CollageStage(now: Collaging) = BoxWithConstraints(Modifier.fillMaxSize().testTag("collage-stage")) {
    val density = LocalDensity.current
    val view = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    val frame = now.shape.size(1200)
    val place = PhotoPlace(view, frame.width.toFloat(), frame.height.toFloat(), with(density) { 16.dp.toPx() })
    val cells = Collage.place(now.cells, frame.width.toDouble(), frame.height.toDouble(), now.style.gap * minOf(frame.width, frame.height))
    var target by remember { mutableStateOf<Int?>(null) }
    val first = now.pieces[0].picture
    val behind = remember(first, now.shape, now.isBlurred) { if (now.isBlurred) Collage.blurred(first, frame.width, frame.height) else null }
    val accent = Theme.fill("images")
    fun cellAt(at: Offset): Int? = place.onPhoto(at).let { point -> cells.indexOfFirst { it.contains(point.x.toDouble(), point.y.toDouble()) }.takeIf { it >= 0 } }
    // The gesture outlives a drawing, so it asks for what is true now.
    val latest = rememberUpdatedState(Triple(place, cells, ::cellAt))
    Canvas(
        Modifier.fillMaxSize().pointerInput(now) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val cell = latest.value.third(down.position) ?: return@awaitEachGesture
                now.selected = cell
                val before = now.pieces.getOrNull(cell)?.look ?: return@awaitEachGesture
                var wasPinched = false
                while (true) {
                    val event = awaitPointerEvent()
                    val piece = now.pieces.getOrNull(cell) ?: break
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size > 1) { wasPinched = true; target = null }
                    val pan = event.calculatePan() / latest.value.first.scale
                    val zoom = event.calculateZoom()
                    val area = latest.value.second.getOrNull(cell) ?: break
                    if (pan != Offset.Zero || zoom != 1f) now.look(cell) { it.zoomed(it.zoom * zoom).moved(piece.width, piece.height, area, pan.x.toDouble(), pan.y.toDouble()) }
                    if (!wasPinched) target = latest.value.third(pressed[0].position)?.takeIf { it != cell }
                    event.changes.forEach { it.consume() }
                }
                target?.let { onto -> now.look(cell) { before }; now.swap(cell, onto) }
                target = null
            }
        },
    ) {
        withTransform({ translate(place.corner.x, place.corner.y); scale(place.scale, place.scale, Offset.Zero) }) {
            clipFrame(frame.width.toFloat(), frame.height.toFloat()) {
                drawIntoCanvas { canvas -> Collage.draw(canvas.nativeCanvas, frame.width, frame.height, now.cells, now.pieces.map { it.placed }, now.style, behind, { index, _ -> now.pieces[index].picture }) }
            }
        }
        fun outline(cell: Cell, color: Color, width: Float) = drawRect(color, place.onScreen(cell.x.toFloat(), cell.y.toFloat()), Size(cell.width.toFloat(), cell.height.toFloat()) * place.scale, style = Stroke(width))
        cells.getOrNull(now.selected)?.let { outline(it, Color.Black, 5.dp.toPx()); outline(it, Color.White, 2.dp.toPx()) }
        target?.let(cells::getOrNull)?.let { outline(it, Color.Black, 8.dp.toPx()); outline(it, accent, 5.dp.toPx()) }
    }
    // For people who can't see it, each cell is a thing of its own.
    val left = stringResource(R.string.move_left); val right = stringResource(R.string.move_right)
    val up = stringResource(R.string.move_up_in_cell); val lower = stringResource(R.string.move_down_in_cell)
    for ((index, cell) in cells.withIndex()) {
        val at = place.onScreen(cell.x.toFloat(), cell.y.toFloat())
        val name = stringResource(R.string.chosen_photo, index + 1, cells.size, now.pieces[index].name)
        with(density) {
            Box(
                Modifier.offset(at.x.toDp(), at.y.toDp()).size((cell.width * place.scale).toFloat().toDp(), (cell.height * place.scale).toFloat().toDp()).testTag("cell-$index").semantics {
                    contentDescription = name
                    selected = index == now.selected
                    onClick { now.selected = index; true }
                    fun move(x: Double, y: Double): Boolean {
                        val piece = now.pieces.getOrNull(index) ?: return false
                        now.look(index) { it.moved(piece.width, piece.height, cell, x * cell.width, y * cell.height) }
                        return true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(left) { move(-0.1, 0.0) }, CustomAccessibilityAction(right) { move(0.1, 0.0) },
                        CustomAccessibilityAction(up) { move(0.0, -0.1) }, CustomAccessibilityAction(lower) { move(0.0, 0.1) },
                    )
                },
            )
        }
    }
}

/** The color of a collage covers everything it is drawn on. */
private fun DrawScope.clipFrame(width: Float, height: Float, draw: DrawScope.() -> Unit) =
    withTransform({ clipRect(0f, 0f, width, height) }, draw)
