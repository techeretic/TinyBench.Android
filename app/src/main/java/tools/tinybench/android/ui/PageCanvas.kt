package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageSize

/** Something on a page that can be moved and resized. The tool says what it looks like. */
class PageShape(
    val id: Int, val frame: Frame,
    /** For people who can't see it, such as "Black box 1", and where it is. */
    val name: String, val place: String,
    /** The area is on the screen. */
    val draw: DrawScope.(Offset, Size) -> Unit,
)

/** A place on the page to tap, such as a form field. [isOpen] if there is nothing in it yet. */
class PageSpot(val id: String, val frame: Frame, val name: String, val value: String, val isOpen: Boolean)

/** What someone does on the page. */
sealed interface PageGesture {
    data class Select(val id: Int?) : PageGesture
    data object BeginDrag : PageGesture
    data class Move(val id: Int, val x: Float, val y: Float) : PageGesture
    data class Pull(val id: Int, val x: Float, val y: Float) : PageGesture
    data object EndDrag : PageGesture
}

/** Which part of the page is in sight. The buttons around the page can know that too. */
@Stable
class PageWindow {
    var zoom by mutableFloatStateOf(1f)
    var middle by mutableStateOf(Offset(0.5f, 0.5f))
    var view by mutableStateOf(IntSize.Zero)

    fun scale(page: PageSize, margin: Float) = min((view.width - margin * 2) / page.width, (view.height - margin * 2) / page.height).coerceAtLeast(0.01f) * zoom

    /** Where the page's top left corner is on the screen. */
    fun corner(page: PageSize, scale: Float) = Offset(view.width / 2f - middle.x * page.width * scale, view.height / 2f - middle.y * page.height * scale)

    fun reset() { zoom = 1f; middle = Offset(0.5f, 0.5f) }

    /** Zooms around a point on the screen, and never loses the page. */
    fun change(page: PageSize, margin: Float, around: Offset, by: Float, pan: Offset) {
        val old = scale(page, margin)
        val at = (around - corner(page, old)) / old
        zoom = (zoom * by).coerceIn(1f, 8f)
        val new = scale(page, margin)
        val corner = around + pan - at * new
        val x = (view.width / 2f - corner.x) / (page.width * new)
        val y = (view.height / 2f - corner.y) / (page.height * new)
        fun inside(place: Float, seen: Float) = if (seen >= 1) 0.5f else place.coerceIn(seen / 2, 1 - seen / 2)
        middle = Offset(inside(x, (view.width - margin * 2) / (page.width * new)), inside(y, (view.height - margin * 2) / (page.height * new)))
    }
}

/** One page to put things on: tap to select, drag to move, and pull the corner. Two fingers zoom and scroll. */
@Composable
fun PageCanvas(
    name: String, size: PageSize, picture: ImageBitmap, shapes: List<PageShape>, selection: Int?, window: PageWindow, enabled: Boolean,
    act: (PageGesture) -> Unit, modifier: Modifier = Modifier,
    /** With this, one finger draws an area. Without, it scrolls. */
    draw: ((Frame) -> Unit)? = null,
    spots: List<PageSpot> = emptyList(), tapSpot: (String) -> Unit = {},
    /** The one that is selected was tapped again. */
    openShape: (Int) -> Unit = {},
) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    val density = LocalDensity.current
    val margin = with(density) { 14.dp.toPx() }
    val reach = with(density) { 26.dp.toPx() }
    val now by rememberUpdatedState(shapes to selection)
    val perform by rememberUpdatedState(act)
    val drawing by rememberUpdatedState(draw)
    val places by rememberUpdatedState(spots)
    val tapped by rememberUpdatedState(tapSpot)
    val opened by rememberUpdatedState(openShape)
    var drawn by remember(size) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    LaunchedEffect(name) { window.reset() }
    val scale = window.scale(size, margin)
    val corner = window.corner(size, scale)
    val ink = Theme.ink
    val paper = Theme.background
    Box(
        modifier.fillMaxSize().clipToBounds().onSizeChanged { window.view = it }.testTag("page-canvas").semantics { contentDescription = name }
            .pointerInput(size, enabled) {
                if (!enabled) return@pointerInput
                fun onPage(at: Offset): Offset { val by = window.scale(size, margin); return (at - window.corner(size, by)) / by }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = onPage(down.position)
                    val by = window.scale(size, margin)
                    val (all, chosen) = now
                    val held = all.find { it.id == chosen }
                    val isCorner = held != null && (Offset(held.frame.right, held.frame.bottom) - start).getDistance() * by < reach
                    val isHeld = held != null && held.frame.grown(8 / by).contains(start.x, start.y)
                    var hasMoved = false
                    var isZooming = false
                    var last = start
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.filter { it.pressed }
                        if (fingers.size > 1) {
                            // A second finger ends whatever the first one began.
                            if (hasMoved && !isZooming && (isCorner || isHeld)) perform(PageGesture.EndDrag)
                            drawn = null
                            isZooming = true
                            window.change(size, margin, event.calculateCentroid(), event.calculateZoom(), event.calculatePan())
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        if (fingers.isEmpty()) break
                        if (isZooming) continue
                        val finger = fingers[0]
                        if (!hasMoved && (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            hasMoved = true
                            if (isCorner || isHeld) perform(PageGesture.BeginDrag)
                        }
                        if (hasMoved && finger.positionChanged()) {
                            val here = onPage(finger.position)
                            when {
                                isCorner -> perform(PageGesture.Pull(held.id, here.x, here.y))
                                isHeld -> perform(PageGesture.Move(held.id, here.x - last.x, here.y - last.y))
                                drawing != null -> drawn = start to here
                                else -> window.change(size, margin, finger.position, 1f, event.calculatePan())
                            }
                            last = here
                            finger.consume()
                        }
                    }
                    val area = drawn
                    drawn = null
                    if (isZooming) return@awaitEachGesture
                    if (!hasMoved) {
                        val hit = now.first.lastOrNull { it.frame.grown(6 / by).contains(start.x, start.y) }
                        val near = places.filter { it.frame.grown(reach / 2 / by).contains(start.x, start.y) }
                        val spot = near.find { it.frame.contains(start.x, start.y) } ?: near.minByOrNull { (Offset(it.frame.middleX, it.frame.middleY) - start).getDistance() }
                        if (hit != null && hit.id == chosen) opened(hit.id) else if (hit != null || chosen != null || spot == null) perform(PageGesture.Select(hit?.id)) else tapped(spot.id)
                    }
                    else if (isCorner || isHeld) perform(PageGesture.EndDrag)
                    else if (area != null) drawing?.invoke(frame(area.first, area.second))
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            fun at(x: Float, y: Float) = Offset(corner.x + x * scale, corner.y + y * scale)
            drawImage(
                picture, dstOffset = IntOffset(corner.x.roundToInt(), corner.y.roundToInt()),
                dstSize = IntSize((size.width * scale).roundToInt().coerceAtLeast(1), (size.height * scale).roundToInt().coerceAtLeast(1)),
            )
            drawRect(ink, corner, Size(size.width * scale, size.height * scale), style = Stroke(1.5.dp.toPx()))
            for (spot in spots) {
                drawRect(Color(0xFF1463FF).copy(alpha = if (spot.isOpen) 0.16f else 0.06f), at(spot.frame.left, spot.frame.top), Size(spot.frame.width * scale, spot.frame.height * scale))
            }
            for (shape in shapes) {
                val area = Size(shape.frame.width * scale, shape.frame.height * scale)
                val place = at(shape.frame.left, shape.frame.top)
                shape.draw(this, place, area)
                if (shape.id == selection) {
                    // Two colours, so it can be seen on anything.
                    drawRect(Color.White, place, area, style = Stroke(5.dp.toPx()))
                    drawRect(Color(0xFF1463FF), place, area, style = Stroke(2.5.dp.toPx()))
                    val end = at(shape.frame.right, shape.frame.bottom)
                    drawCircle(Color.White, 11.dp.toPx(), end)
                    drawCircle(Color(0xFF1463FF), 8.dp.toPx(), end)
                }
            }
            drawn?.let { (from, to) ->
                val area = frame(from, to)
                drawRect(Color.Black.copy(alpha = 0.6f), at(area.left, area.top), Size(area.width * scale, area.height * scale))
                drawRect(paper, at(area.left, area.top), Size(area.width * scale, area.height * scale), style = Stroke(1.dp.toPx()))
            }
        }
        // Only for people who can't see the page. Touches go through these.
        fun place(frame: Frame) = Modifier.offset { IntOffset((corner.x + frame.left * scale).roundToInt(), (corner.y + frame.top * scale).roundToInt()) }
            .size(with(density) { (frame.width * scale).toDp() }, with(density) { (frame.height * scale).toDp() })
        for (spot in spots) {
            Box(
                place(spot.frame).testTag("spot-${spot.name}").semantics {
                    contentDescription = spot.name
                    stateDescription = spot.value
                    role = Role.Button
                    onClick { tapSpot(spot.id); true }
                },
            )
        }
        for (shape in shapes) {
            Box(
                place(shape.frame).testTag("shape-${shape.id}").semantics {
                        contentDescription = shape.name
                        stateDescription = shape.place
                        role = Role.Button
                        selected = shape.id == selection
                        onClick { act(PageGesture.Select(shape.id)); true }
                    },
            )
        }
    }
}

private fun frame(from: Offset, to: Offset) = Frame(min(from.x, to.x), min(from.y, to.y), max(from.x, to.x), max(from.y, to.y))
