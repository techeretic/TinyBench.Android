package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.Cover
import tools.tinybench.android.core.Model
import tools.tinybench.android.core.Spot
import tools.tinybench.android.job.Covering
import tools.tinybench.android.job.ToolJob

/** Photos with their faces covered. A tap uncovers one, and a drag covers something else. */
@Composable
fun ColumnScope.FaceCoverer(job: ToolJob) {
    val now = job.covering ?: return
    var isAsking by rememberSaveable { mutableStateOf(false) }
    PhotoStudio(job, { CoverStage(now) }, { RunBar(job) { if (now.unchecked.isEmpty()) job.run() else isAsking = true } }) {
        Found(now, Model.FACES in job.missing)
        PhotoChooser(now.chosen, now.photos.map { it.name }, now::choose, R.string.each_its_own)
        ModelsNeeded(job)
        Marks(now)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Toggle(stringResource(R.string.find_plates), now.findsPlates) { if (!job.isWorking) now.findPlates(it) }
            if (now.findsPlates) Text(stringResource(R.string.plates_note), style = Theme.small, color = Theme.muted)
        }
        val cover = now.cover
        Choices(stringResource(R.string.cover_with), Cover.Way.entries, cover.way, { stringResource(it.title) }) { now.set(cover.copy(way = it)) }
        if (cover.way == Cover.Way.FILL) ColorRow(R.string.color, "cover-color", cover.color) { now.set(cover.copy(color = it)) }
        else AmountRow(stringResource(R.string.cover_strength), stringResource(R.string.percent, cover.strength), "cover-strength", cover.strength, 0..100, 5) { now.set(cover.copy(strength = it)) }
        Text(stringResource(R.string.cover_details), style = Theme.small, color = Theme.muted)
    }
    if (isAsking) AlertDialog(
        { isAsking = false }, shape = RectangleShape,
        confirmButton = { TextButton({ isAsking = false; job.run() }, Modifier.testTag("save-unchecked")) { Text(stringResource(R.string.save_anyway), style = Theme.action) } },
        dismissButton = { TextButton({ isAsking = false }) { Text(stringResource(R.string.go_back), style = Theme.action) } },
        text = {
            val names = now.unchecked.map { it.name }
            Text(pluralStringResource(R.plurals.not_checked, names.size, names.joinToString(", ")), Modifier.testTag("not-checked"), style = Theme.body, color = Theme.ink)
        },
    )
}

@Composable
private fun Found(now: Covering, isMissing: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val photo = now.photo
    fun count(kind: Spot.Kind) = photo.marks.count { it.spot.kind == kind }
    val faces = count(Spot.Kind.FACE); val plates = count(Spot.Kind.PLATE)
    if (now.isLooking) LinearProgressIndicator({ now.part }, Modifier.fillMaxWidth(), Theme.ink, Theme.row)
    val words = when {
        now.isLooking -> stringResource(R.string.looking_for_faces)
        photo.failed.isNotEmpty() -> stringResource(R.string.looking_failed)
        isMissing || Spot.Kind.FACE !in photo.checked -> stringResource(R.string.cover_by_hand)
        faces + plates == 0 -> stringResource(R.string.found_nothing)
        else -> pluralStringResource(R.plurals.faces_found, faces, faces) + if (Spot.Kind.PLATE in photo.checked) " " + pluralStringResource(R.plurals.plates_found, plates, plates) else ""
    }
    Text(words, Modifier.testTag("faces-found").semantics { liveRegion = LiveRegionMode.Polite }, style = Theme.bodyStrong, color = Theme.ink)
    Text(stringResource(R.string.cover_hint), style = Theme.small, color = Theme.muted)
}

/** The same boxes as on the photo, for who can't see or reach them there. */
@Composable
private fun Marks(now: Covering) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val counts = mutableMapOf<Spot.Kind, Int>()
    for (mark in now.photo.marks) {
        val kind = mark.spot.kind
        val number = (counts[kind] ?: 0) + 1
        counts[kind] = number
        val name = stringResource(when (kind) { Spot.Kind.FACE -> R.string.face_number; Spot.Kind.PLATE -> R.string.plate_number; Spot.Kind.OWN -> R.string.own_number }, number)
        if (kind == Spot.Kind.OWN) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = Theme.bodyStrong, color = Theme.ink)
            SymbolButton(R.drawable.ic_close, stringResource(R.string.remove, name)) { now.drop(mark.id) }
        } else Toggle(name, mark.isOn) { now.turn(mark.id, it) }
    }
}

@Composable
private fun CoverStage(now: Covering) {
    val shown = now.shown
    val picture = remember(shown) { shown?.asImageBitmap() }
    val name = stringResource(R.string.covered_photo)
    val middle = CustomAccessibilityAction(stringResource(R.string.cover_the_middle)) { now.drawInTheMiddle(); true }
    var draft by remember(now) { mutableStateOf<kotlin.Pair<Offset, Offset>?>(null) }
    Canvas(
        Modifier.fillMaxSize().testTag("cover-stage").semantics { contentDescription = name; customActions = listOf(middle) }.pointerInput(now) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val photo = now.photo
                val place = PhotoPlace(Size(size.width.toFloat(), size.height.toFloat()), photo.width.toFloat(), photo.height.toFloat(), 12.dp.toPx())
                val from = place.onPhoto(down.position)
                var to = from
                var isDrag = false
                while (true) {
                    val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                    if ((finger.position - down.position).getDistance() > viewConfiguration.touchSlop) isDrag = true
                    to = place.onPhoto(finger.position)
                    if (isDrag) draft = from to to
                    finger.consume()
                    if (!finger.pressed) break
                }
                draft = null
                if (isDrag) { now.draw(from.x, from.y, to.x, to.y); return@awaitEachGesture }
                val mark = now.at(from.x, from.y) ?: return@awaitEachGesture
                if (mark.spot.kind == Spot.Kind.OWN) now.drop(mark.id) else now.turn(mark.id, !mark.isOn)
            }
        },
    ) {
        if (picture == null) return@Canvas
        val photo = now.photo
        val place = PhotoPlace(size, photo.width.toFloat(), photo.height.toFloat(), 12.dp.toPx())
        drawImage(picture, dstOffset = IntOffset(place.corner.x.roundToInt(), place.corner.y.roundToInt()), dstSize = IntSize(place.size.width.roundToInt().coerceAtLeast(1), place.size.height.roundToInt().coerceAtLeast(1)))
        for (mark in photo.marks) {
            val area = Cover.around(mark.spot, photo.width.toFloat(), photo.height.toFloat())
            box(place.onScreen(area.x, area.y), place.onScreen(area.right, area.bottom), mark.isOn)
        }
        draft?.let { (from, to) -> box(place.onScreen(minOf(from.x, to.x), minOf(from.y, to.y)), place.onScreen(maxOf(from.x, to.x), maxOf(from.y, to.y)), true) }
    }
}

/** Black and white, to be seen on any photo. Thin if what is in it stays as it is. */
private fun DrawScope.box(corner: Offset, end: Offset, isOn: Boolean) {
    val area = Size(end.x - corner.x, end.y - corner.y)
    drawRect(Color.Black, corner, area, style = Stroke((if (isOn) 4 else 2).dp.toPx()))
    drawRect(Color.White, corner, area, style = Stroke((if (isOn) 2 else 1).dp.toPx()))
}
