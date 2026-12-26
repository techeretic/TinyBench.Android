package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.ImageTiles
import tools.tinybench.android.core.PixelArea
import tools.tinybench.android.job.Tiling
import tools.tinybench.android.job.ToolJob

@Composable
fun TilingOptions(job: ToolJob) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val now = job.options.tiling
    fun set(new: Tiling) { job.options = job.options.copy(tiling = new) }
    Choices(stringResource(R.string.tiling_mode), Tiling.Mode.entries, now.mode, { stringResource(it.title) }) { set(now.copy(mode = it)) }
    when (now.mode) {
        Tiling.Mode.GRID -> {
            Choices(stringResource(R.string.common_grids), Tiling.PRESETS, now.preset, { "${it?.first} × ${it?.second}" }) { if (it != null) set(now.copy(rows = it.first, columns = it.second)) }
            Stepper(stringResource(R.string.rows_count, now.rows), now.rows, 1..20) { set(now.copy(rows = it)) }
            Stepper(stringResource(R.string.columns_count, now.columns), now.columns, 1..20) { set(now.copy(columns = it)) }
            TypedField(stringResource(R.string.gutter), "gutter", now.gutter, { set(now.copy(gutter = it)) }, keyboard = NUMBER) { Hint(R.string.gutter_note) }
        }
        Tiling.Mode.FRAMES -> {
            Fields(R.string.frame_wide, "frame-wide", now.frameWide, { set(now.copy(frameWide = it)) }, R.string.frame_tall, "frame-tall", now.frameTall) { set(now.copy(frameTall = it)) }
            Fields(R.string.offset_left, "offset-left", now.left, { set(now.copy(left = it)) }, R.string.offset_top, "offset-top", now.top) { set(now.copy(top = it)) }
            Fields(R.string.space_across, "space-across", now.across, { set(now.copy(across = it)) }, R.string.space_down, "space-down", now.down) { set(now.copy(down = it)) }
            Toggle(stringResource(R.string.skip_empty), now.skipsEmpty) { set(now.copy(skipsEmpty = it)) }
        }
        Tiling.Mode.JOIN -> {
            Choices(stringResource(R.string.direction), listOf(true, false), now.isColumn, { stringResource(if (it) R.string.top_to_bottom else R.string.left_to_right) }) { set(now.copy(isColumn = it)) }
            Choices(
                stringResource(R.string.sizes), listOf(false, true), now.keepsSizes,
                { stringResource(if (it) R.string.keep_sizes else if (now.isColumn) R.string.same_width else R.string.same_height) },
            ) { set(now.copy(keepsSizes = it)) }
            PixelField(R.string.gap, "gap", now.gap) { set(now.copy(gap = it)) }
            ColorRow(R.string.background, "tiling-behind", now.behind) { set(now.copy(behind = it)) }
        }
    }
    Preview(job, now)
    if (now.mode != Tiling.Mode.JOIN) {
        Choices(stringResource(R.string.file_names), listOf(false, true), now.byPlace, { stringResource(if (it) R.string.by_place else R.string.by_number) }) { set(now.copy(byPlace = it)) }
    }
    Choices(stringResource(R.string.save_as), ImageFormat.entries, now.format, { it.title }) { set(now.copy(format = it)) }
}

private val NUMBER = androidx.compose.ui.text.input.KeyboardType.Number

@Composable
private fun Hint(text: Int) = Text(stringResource(text), style = Theme.small, color = Theme.muted)

@Composable
private fun Fields(first: Int, firstTag: String, one: String, setOne: (String) -> Unit, second: Int, secondTag: String, two: String, setTwo: (String) -> Unit) = Pair(
    { Column(it) { PixelField(first, firstTag, one, true, setOne) } }, { Column(it) { PixelField(second, secondTag, two, true, setTwo) } },
)

/** What it comes to: the cuts on the first photo, or all photos joined. */
@Composable
private fun Preview(job: ToolJob, now: Tiling) {
    val photos = job.items.mapNotNull { item -> (item.state as? ToolJob.State.Photo)?.summary?.let { Triple(item.file ?: return@mapNotNull null, it, item.id) } }
    if (photos.isEmpty()) return
    val shown = if (now.mode == Tiling.Mode.JOIN) photos else photos.take(1)
    val pictures by produceState(emptyMap<String, ImageBitmap>(), shown.map { it.third }) {
        for ((file, _, id) in shown) if (id !in value) {
            val picture = withContext(Dispatchers.IO) { runCatching { ImageFiles.picture(file, if (now.mode == Tiling.Mode.JOIN) 500 else 1200).asImageBitmap() }.getOrNull() }
            if (picture != null) value = value + (id to picture)
        }
    }
    val (words, isWrong, tiles, joined) = outcome(now, photos.map { ImageResizer.Size(it.second.width, it.second.height) })
    val letters = rememberTextMeasurer()
    val name = stringResource(if (joined != null) R.string.joined_preview else R.string.cuts_preview)
    val wide = joined?.width ?: shown[0].second.width
    val tall = joined?.height ?: shown[0].second.height
    if (wide > 0 && tall > 0) {
        val most = if (tall > wide * 1.5) 420.dp else 300.dp
        Canvas(Modifier.fillMaxWidth().height(most).border(1.5.dp, Theme.ink).testTag("tiles-preview").semantics { contentDescription = "$name. $words" }) {
            val place = PhotoPlace(size, wide.toFloat(), tall.toFloat(), 8.dp.toPx())
            if (joined != null) {
                drawRect(Color(now.behind), place.corner, place.size)
                for ((photo, area) in shown.zip(joined.places)) pictures[photo.third]?.let { put(it, place, area) }
            } else {
                pictures[shown[0].third]?.let { put(it, place, PixelArea(0, 0, wide, tall)) }
                cuts(tiles.orEmpty(), place, letters)
            }
        }
    }
    Text(words, Modifier.testTag("tiles-outcome"), style = Theme.small, color = if (isWrong) Theme.danger else Theme.muted)
}

private data class Outcome(val words: String, val isWrong: Boolean, val tiles: List<ImageTiles.Tile>?, val joined: ImageTiles.Joined?)

@Composable
private fun outcome(now: Tiling, sizes: List<ImageResizer.Size>): Outcome {
    if (now.mode == Tiling.Mode.JOIN) {
        val joined = now.joined(sizes) ?: return Outcome(stringResource(R.string.gap_wrong), true, null, null)
        val words = when {
            sizes.size < 2 -> stringResource(R.string.join_more)
            joined.scale < 1 -> stringResource(R.string.joined_smaller, joined.width, joined.height, joined.madeWidth, joined.madeHeight)
            else -> stringResource(R.string.joined_size, joined.width, joined.height)
        }
        return Outcome(words, false, null, joined)
    }
    val tiles = now.tiles(sizes[0].width, sizes[0].height) ?: return Outcome(stringResource(R.string.tiles_wrong), true, null, null)
    if (tiles.isEmpty()) return Outcome(stringResource(if (now.mode == Tiling.Mode.GRID) R.string.gutter_too_wide else R.string.no_frames), true, null, null)
    if (tiles.size > ImageTiles.MOST) return Outcome(stringResource(R.string.too_many_frames, ImageTiles.MOST), true, null, null)
    fun range(all: List<Int>) = if (all.min() == all.max()) "${all.min()}" else "${all.min()}–${all.max()}"
    val each = stringResource(R.string.each_tile, range(tiles.map { it.area.width }), range(tiles.map { it.area.height }))
    return Outcome(pluralStringResource(if (now.mode == Tiling.Mode.GRID) R.plurals.tiles else R.plurals.frames, tiles.size, tiles.size) + ", " + each, false, tiles, null)
}

private fun DrawScope.put(picture: ImageBitmap, place: PhotoPlace, area: PixelArea) {
    val at = place.onScreen(area.x.toFloat(), area.y.toFloat())
    drawImage(
        picture, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
        dstSize = IntSize((area.width * place.scale).roundToInt().coerceAtLeast(1), (area.height * place.scale).roundToInt().coerceAtLeast(1)),
    )
}

private fun DrawScope.cuts(tiles: List<ImageTiles.Tile>, place: PhotoPlace, letters: TextMeasurer) {
    for ((index, tile) in tiles.withIndex()) {
        val at = place.onScreen(tile.area.x.toFloat(), tile.area.y.toFloat())
        val area = Size(tile.area.width * place.scale, tile.area.height * place.scale)
        // Two colours, so it can be seen on anything.
        drawRect(Color.Black, at, area, style = Stroke(3.dp.toPx()))
        drawRect(Color.White, at, area, style = Stroke(1.dp.toPx()))
        if (minOf(area.width, area.height) < 22.dp.toPx()) continue
        val number = letters.measure("${index + 1}", Theme.smallStrong.copy(color = Color.White, fontSize = 12.sp))
        val corner = at + Offset(area.width - number.size.width, area.height - number.size.height) / 2f
        val room = Offset(4.dp.toPx(), 2.dp.toPx())
        drawRect(Color.Black.copy(alpha = 0.7f), corner - room, Size(number.size.width + room.x * 2, number.size.height + room.y * 2))
        drawText(number, topLeft = corner)
    }
}
