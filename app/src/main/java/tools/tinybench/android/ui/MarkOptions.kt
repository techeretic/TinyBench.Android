package tools.tinybench.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.PhotoMark
import tools.tinybench.android.core.PhotoMark.Kind
import tools.tinybench.android.job.ToolJob

/** What is put on the photos, and how that looks on the first one. */
@Composable
fun MarkOptions(job: ToolJob) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val mark = job.options.mark
    fun set(new: PhotoMark) { if (!job.isWorking) job.options = job.options.copy(mark = new) }
    MarkPreview(job, mark)
    Choices(stringResource(R.string.add_to_photo), Kind.entries, mark.kind, { stringResource(it.title) }) { set(mark.turnedInto(it)) }
    when (mark.kind) {
        Kind.TEXT -> Column {
            TypedField(stringResource(R.string.text), "mark-text", mark.text, { set(mark.copy(text = it)) }, stringResource(R.string.mark_example), hasNext = true)
            TypedField(stringResource(R.string.second_line), "mark-second", mark.second, { set(mark.copy(second = it)) })
        }
        Kind.CAPTIONS -> Column {
            TypedField(stringResource(R.string.top_text), "mark-top", mark.top, { set(mark.copy(top = it)) }, hasNext = true)
            TypedField(stringResource(R.string.bottom_text), "mark-bottom", mark.bottom, { set(mark.copy(bottom = it)) })
        }
        Kind.LOGO -> LogoPicker(job)
    }
    if (mark.kind != Kind.LOGO) {
        Choices(stringResource(R.string.font), PhotoMark.Face.entries, mark.face, { stringResource(it.title) }) { set(mark.copy(face = it)) }
        ColorRow(R.string.color, "mark-color", mark.color) { set(mark.copy(color = it)) }
    }
    AmountRow(stringResource(R.string.size), halves(mark.size), "mark-size", mark.size, 2..mark.kind.largest) { set(mark.copy(size = it)) }
    AmountRow(stringResource(R.string.opacity), stringResource(R.string.percent, mark.opacity), "mark-opacity", mark.opacity, 5..100, 5) { set(mark.copy(opacity = it)) }
    if (mark.kind != Kind.CAPTIONS) {
        AmountRow(stringResource(R.string.rotation), stringResource(R.string.degrees, mark.turn), "mark-turn", mark.turn, -90..90) { set(mark.copy(turn = it)) }
        Toggle(stringResource(R.string.shadow), mark.hasShadow) { set(mark.copy(hasShadow = it)) }
        Toggle(stringResource(R.string.tiled), mark.isTiled) { set(mark.copy(isTiled = it)) }
        if (!mark.isTiled) PlacePicker(mark.place) { set(mark.copy(place = it)) }
    }
    if (mark.isTiled && mark.kind != Kind.CAPTIONS) {
        AmountRow(stringResource(R.string.tile_spacing), decimal(mark.spacing / 10.0, 1), "mark-spacing", mark.spacing, 3..40) { set(mark.copy(spacing = it)) }
    } else {
        AmountRow(stringResource(R.string.from_edge), halves(mark.margin), "mark-margin", mark.margin, 0..if (mark.kind == Kind.CAPTIONS) 30 else 40) { set(mark.copy(margin = it)) }
    }
    Toggle(stringResource(R.string.keep_names), job.options.keepsNames) { if (!job.isWorking) job.options = job.options.copy(keepsNames = it) }
    Text(stringResource(R.string.mark_note), style = Theme.small, color = Theme.muted)
}

@Composable
private fun halves(value: Int) = percent(value / 2.0)

@Composable
private fun LogoPicker(job: ToolJob) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val scope = rememberCoroutineScope()
    val pickers = rememberPickers(listOf("image/*"), one = true) { picked -> scope.launch { job.pickLogo(picked[0]) } }
    Pair(
        { BlockButton(stringResource(R.string.photos_title), it, R.drawable.ic_photo, enabled = !job.isWorking, onClick = pickers.photos) },
        { BlockButton(stringResource(R.string.files), it.testTag("pick-logo"), R.drawable.ic_folder, enabled = !job.isWorking, onClick = pickers.files) },
    )
    val logo = job.logo
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (logo != null) Image(remember(logo) { logo.picture.asImageBitmap() }, null, Modifier.size(48.dp).background(Theme.sunken).border(1.dp, Theme.ink))
        Text(logo?.name ?: stringResource(R.string.logo_hint), Modifier.weight(1f).testTag("logo-name"), style = Theme.small, color = Theme.muted)
    }
}

/** Nine squares, where they are on the photo. */
@Composable
private fun PlacePicker(place: PhotoMark.Place, choose: (PhotoMark.Place) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.position), Modifier.semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
    Column(Modifier.selectableGroup(), Arrangement.spacedBy(-Theme.rule)) {
        for (row in PhotoMark.Place.entries.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(-Theme.rule)) {
            for (one in row) {
                val isChosen = one == place
                val name = stringResource(one.title)
                Box(
                    Modifier.size(64.dp, 48.dp).background(if (isChosen) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)
                        .selectable(isChosen, role = Role.RadioButton) { choose(one) }.testTag("place-${one.name}").semantics { contentDescription = name },
                    Alignment.Center,
                ) { Box(Modifier.size(8.dp).background(if (isChosen) Theme.background else Theme.muted)) }
            }
        }
    }
}

/** Drawn by the code that makes the files. */
@Composable
private fun MarkPreview(job: ToolJob, mark: PhotoMark) {
    val file = job.items.firstNotNullOfOrNull { item -> item.file?.takeIf { item.state is ToolJob.State.Photo } } ?: return
    val photo by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { small(file) } }
    var shown by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    val logo = job.logo?.picture
    LaunchedEffect(photo, mark, logo) {
        val plain = photo ?: return@LaunchedEffect
        shown = withContext(Dispatchers.Default) { plain.copy(Bitmap.Config.ARGB_8888, true).also { mark.draw(Canvas(it), it.width, it.height, logo) }.asImageBitmap() }
    }
    val picture = shown ?: return
    val name = stringResource(R.string.mark_preview)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().background(Theme.sunken).border(1.5.dp, Theme.ink), Alignment.Center) {
            Image(picture, name, Modifier.heightIn(max = 340.dp).aspectRatio(picture.width.toFloat() / picture.height, matchHeightConstraintsFirst = picture.height > picture.width).testTag("mark-preview"))
        }
        if (job.items.size > 1) Text(pluralStringResource(R.plurals.first_of_photos, job.items.size, job.items.size), style = Theme.small, color = Theme.muted)
    }
}

private fun small(file: File) = runCatching { ImageFiles.picture(file, 900) }.getOrNull()
