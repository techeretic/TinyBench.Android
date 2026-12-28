package tools.tinybench.android.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import tools.tinybench.android.R
import tools.tinybench.android.core.Adjustment
import tools.tinybench.android.core.Histogram
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.PhotoCrop
import tools.tinybench.android.core.PhotoEdit
import tools.tinybench.android.core.PhotoLook
import tools.tinybench.android.job.Editing
import tools.tinybench.android.job.ToolJob

private enum class Part(val title: Int) { LOOKS(R.string.looks), LIGHT(R.string.group_light), COLOR(R.string.color), EFFECTS(R.string.group_effects), SAVE(R.string.save_part) }

/** A photo with sliders for its light and colors. */
@Composable
fun ColumnScope.PhotoEditor(job: ToolJob) {
    val now = job.editing ?: return
    if (now.isCropping) {
        val crop = now.photo.crop
        val picture = remember(now.plain, crop.turn) { now.plain?.let { PhotoCrop.turned(it, crop.turn).asImageBitmap() } }
        BackHandler { now.crop(false) }
        PhotoStudio(job, { if (picture != null) CropStage(crop, picture) { now.crop(it) } }, { BlockButton(stringResource(R.string.done), Modifier.testTag("crop-done"), primary = true) { now.crop(false) } }) {
            CropControls(crop) { now.crop(it) }
            TextButton({ now.crop { reset() } }, shape = RectangleShape) { Text(stringResource(R.string.reset), style = Theme.action, color = Theme.ink) }
        }
        return
    }
    var part by rememberSaveable { mutableStateOf(Part.LOOKS) }
    PhotoStudio(job, { EditStage(now) }) {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            TextButton({ now.crop(true) }, Modifier.testTag("open-crop"), enabled = !job.isWorking && now.plain != null, shape = RectangleShape) { Text(stringResource(R.string.crop_and_rotate), style = Theme.action, color = Theme.ink) }
            CompareButton(now.isComparing, now::compare)
            TextButton({ now.reset() }, Modifier.testTag("reset-edit"), enabled = !now.edit.isNeutral || now.table != null, shape = RectangleShape) { Text(stringResource(R.string.reset), style = Theme.action) }
        }
        PhotoChooser(now.chosen, now.photos.map { it.name }, now::choose)
        Choices(stringResource(R.string.edit), Part.entries, part, { stringResource(it.title) }) { part = it }
        when (part) {
            Part.LOOKS -> Looks(now)
            Part.LIGHT -> Sliders(now, Adjustment.Group.LIGHT)
            Part.COLOR -> { Sliders(now, Adjustment.Group.COLOR); Grading(job, now) }
            Part.EFFECTS -> Sliders(now, Adjustment.Group.EFFECTS)
            Part.SAVE -> {
                val format = job.options.resizeTo
                Choices(stringResource(R.string.save_as), listOf(null) + ImageFormat.entries, format, { it?.title ?: stringResource(R.string.same_format) }) { job.options = job.options.copy(resizeTo = it) }
                FinishRow(format, job.options.finish) { job.options = job.options.copy(finish = it) }
            }
        }
    }
}

@Composable
private fun Sliders(now: Editing, group: Adjustment.Group) {
    if (group == Adjustment.Group.LIGHT) now.histogram?.let { Bars(it) }
    for (what in Adjustment.entries.filter { it.group == group }) {
        val value = now.edit[what]
        AmountRow(stringResource(what.title), if (value > 0 && what.least < 0) "+$value" else "$value", "adjust-${what.name}", value, what.least..100) { now.set(now.edit.with(what, it)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Looks(now: Editing) {
    FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        LookChip(stringResource(R.string.original), now.edit.isNeutral) { now.set(PhotoEdit()) }
        for (look in PhotoLook.entries) LookChip(stringResource(look.title), now.edit == look.edit) { now.set(look.edit) }
        for (look in now.ownLooks) LookChip(look.name, now.edit == look.edit) { now.set(look.edit) }
    }
    var name by rememberSaveable { mutableStateOf("") }
    val own = now.ownLooks.find { it.edit == now.edit }
    if (own != null) {
        TextButton({ now.dropLook(own) }, Modifier.testTag("drop-look"), shape = RectangleShape) { Text(stringResource(R.string.drop_look, own.name), style = Theme.action, color = Theme.ink) }
    } else if (!now.edit.isNeutral && PhotoLook.entries.none { it.edit == now.edit }) {
        TypedField(stringResource(R.string.keep_look), "look-name", name, { name = it.take(40).replace('\t', ' ') }, stringResource(R.string.my_look)) {
            BlockButton(stringResource(R.string.save_look), Modifier.testTag("keep-look"), enabled = name.isNotBlank(), onClick = { now.keepLook(name.trim()); name = "" })
        }
    }
}

@Composable
private fun LookChip(name: String, isChosen: Boolean, choose: () -> Unit) = Text(
    name,
    Modifier.background(if (isChosen) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink).selectable(isChosen, role = Role.RadioButton, onClick = choose).padding(horizontal = 14.dp, vertical = 15.dp),
    style = Theme.smallStrong, color = if (isChosen) Theme.background else Theme.ink,
)

/** Colors from a .cube file. */
@Composable
private fun Grading(job: ToolJob, now: Editing) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val scope = rememberCoroutineScope()
    // No app says what kind of file this is.
    val picker = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) scope.launch { job.pickColors(it) } }
    val table = now.table
    Text(stringResource(R.string.color_grading), Modifier.semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
    BlockButton(stringResource(if (table == null) R.string.add_table else R.string.replace_table), Modifier.testTag("add-table"), R.drawable.ic_folder, onClick = { picker.launch(arrayOf("*/*")) })
    if (table == null) {
        Text(stringResource(R.string.table_hint), style = Theme.small, color = Theme.muted)
    } else {
        AmountRow(table.name, stringResource(R.string.percent, now.strength), "table-strength", now.strength, 0..100) { now.mix(it) }
        TextButton({ now.grade(null) }, shape = RectangleShape) { Text(stringResource(R.string.remove, table.name), style = Theme.action, color = Theme.ink) }
    }
}

/** Shows the original for as long as it is held. */
@Composable
fun CompareButton(isOn: Boolean, change: (Boolean) -> Unit) {
    val name = stringResource(if (isOn) R.string.original else R.string.hold_to_compare)
    Text(
        name,
        Modifier.testTag("compare").semantics { role = Role.Button; onClick { change(!isOn); true } }.pointerInput(Unit) {
            awaitEachGesture { awaitFirstDown(); change(true); waitForUpOrCancellation(); change(false) }
        }.padding(12.dp),
        style = Theme.action, color = Theme.ink,
    )
}

/** Which of several photos is shown. All of them get the same changes. */
@Composable
fun PhotoChooser(chosen: Int, names: List<String>, choose: (Int) -> Unit, note: Int = R.string.same_edits) {
    if (names.size < 2) return
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.chosen_photo, chosen + 1, names.size, names[chosen]), Modifier.weight(1f).testTag("edited-photo"), style = Theme.smallStrong, color = Theme.ink)
            SymbolButton(R.drawable.ic_back, R.string.previous_photo, chosen > 0) { choose(chosen - 1) }
            SymbolButton(R.drawable.ic_next, R.string.next_photo, chosen < names.size - 1) { choose(chosen + 1) }
        }
        Text(stringResource(note), style = Theme.small, color = Theme.muted)
    }
}

@Composable
private fun EditStage(now: Editing) {
    val shown = now.shown
    val name = stringResource(if (now.isComparing) R.string.original_photo else R.string.edited_photo)
    // The picture can be one from before with other pixels, so the number has to be looked at too.
    val picture = remember(shown) { shown?.first?.asImageBitmap() }
    Canvas(Modifier.fillMaxSize().testTag("edit-stage").semantics { contentDescription = name }) {
        if (picture == null) return@Canvas
        val place = PhotoPlace(size, picture.width.toFloat(), picture.height.toFloat(), 12.dp.toPx())
        drawImage(picture, dstOffset = IntOffset(place.corner.x.roundToInt(), place.corner.y.roundToInt()), dstSize = IntSize(place.size.width.roundToInt().coerceAtLeast(1), place.size.height.roundToInt().coerceAtLeast(1)))
    }
}

@Composable
private fun Bars(histogram: Histogram) {
    val name = stringResource(R.string.histogram)
    val gray = Theme.muted.copy(alpha = 0.5f)
    Box(Modifier.fillMaxWidth().height(72.dp).border(1.5.dp, Theme.ink).background(Theme.surface).padding(4.dp)) {
        Canvas(Modifier.fillMaxSize().testTag("histogram").semantics { contentDescription = name }) {
            for ((channel, color) in listOf(3 to gray, 0 to Color(0x99E63C3C), 1 to Color(0x993CB450), 2 to Color(0x993C6EE6))) {
                val path = Path().apply {
                    moveTo(0f, size.height)
                    histogram.counts[channel].forEachIndexed { at, count -> lineTo(size.width * at / 63, size.height * (1 - (count.toFloat() / histogram.most).coerceAtMost(1f))) }
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(path, color)
            }
        }
    }
}
