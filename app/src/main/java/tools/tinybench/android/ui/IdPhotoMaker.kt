package tools.tinybench.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.IdPhoto
import tools.tinybench.android.job.Posing
import tools.tinybench.android.job.ToolJob

/** The photo as the document wants it, what was measured in it, and what can be changed. */
@Composable
fun ColumnScope.IdPhotoMaker(job: ToolJob) {
    val now = job.posing ?: return
    PhotoStudio(job, { IdStage(now) }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var isOpen by remember { mutableStateOf(false) }
            Text(stringResource(R.string.id_document), style = Theme.smallStrong, color = Theme.ink)
            Box {
                BlockButton(stringResource(now.document.title), Modifier.testTag("id-document"), R.drawable.ic_down) { isOpen = true }
                DropdownMenu(isOpen, { isOpen = false }, shape = RectangleShape) {
                    for (one in IdPhoto.Document.entries) DropdownMenuItem({ Text(stringResource(one.title), style = Theme.bodyStrong) }, { isOpen = false; now.document = one }, Modifier.testTag("id-${one.slug}"))
                }
            }
            Text(stringResource(now.document.note), style = Theme.small, color = Theme.muted)
        }
        if (now.found.faces > 1) Text(pluralStringResource(R.plurals.more_faces, now.found.faces, now.found.faces), style = Theme.small, color = Theme.danger)
        Column(Modifier.testTag("id-checks"), Arrangement.spacedBy(8.dp)) { for (check in now.checks) CheckRow(check) }
        AmountRow(stringResource(R.string.head_size), stringResource(R.string.percent, now.size), "id-size", now.size, 90..110) { now.size = it }
        AmountRow(stringResource(R.string.move_down_by), stringResource(R.string.millimetres, now.down / 2f), "id-down", now.down, -8..8) { now.down = it }
        Choices(stringResource(R.string.background), IdPhoto.Background.entries, now.background, { stringResource(it.title) }) { now.background = it }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Toggle(stringResource(R.string.show_guides), now.showsGuides) { now.showsGuides = it }
            if (now.showsGuides) Text(stringResource(if (now.document.eyes != null) R.string.guides_eyes else R.string.guides), style = Theme.small, color = Theme.muted)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Choices(stringResource(R.string.print_sheet), IdPhoto.Sheet.entries, now.sheet, { stringResource(it.title) }) { now.sheet = it }
            Text(stringResource(R.string.id_size, now.document.wide, now.document.tall), style = Theme.small, color = Theme.muted)
        }
        Text(stringResource(R.string.id_rules), style = Theme.small, color = Theme.muted)
    }
}

@Composable
private fun CheckRow(check: IdPhoto.Check) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp)) {
    val (symbol, name) = when (check.isRight) {
        true -> R.drawable.ic_check to R.string.check_right
        false -> R.drawable.ic_close to R.string.check_wrong
        null -> R.drawable.ic_eye to R.string.check_yourself
    }
    val color = when (check.isRight) { true -> Theme.success; false -> Theme.danger; null -> Theme.muted }
    Icon(painterResource(symbol), stringResource(name), Modifier.size(20.dp), color)
    Text(stringResource(check.text, *check.values), Modifier.weight(1f), style = Theme.small, color = if (check.isRight == false) Theme.danger else Theme.ink)
}

@Composable
private fun IdStage(now: Posing) {
    val document = now.document; val placed = now.placed; val background = now.background
    val made by produceState<ImageBitmap?>(null, now, placed, document, background) { value = withContext(Dispatchers.Default) { now.make() }.asImageBitmap() }
    val name = stringResource(R.string.id_preview, stringResource(document.title))
    Canvas(Modifier.fillMaxSize().testTag("id-stage").semantics { contentDescription = name }) {
        val picture = made ?: return@Canvas
        val place = PhotoPlace(size, picture.width.toFloat(), picture.height.toFloat(), 12.dp.toPx())
        drawImage(picture, dstOffset = IntOffset(place.corner.x.roundToInt(), place.corner.y.roundToInt()), dstSize = IntSize(place.size.width.roundToInt().coerceAtLeast(1), place.size.height.roundToInt().coerceAtLeast(1)))
        if (!now.showsGuides || picture.width != document.wide || picture.height != document.tall) return@Canvas
        val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        fun row(y: Double, color: Color) = drawLine(color, place.onScreen(0f, y.toFloat()), place.onScreen(place.width, y.toFloat()), 1.5.dp.toPx(), pathEffect = dashes)
        fun band(from: Double, to: Double, color: Color) {
            val corner = place.onScreen(0f, from.toFloat())
            drawRect(color.copy(alpha = 0.2f), corner, Size(place.size.width, ((to - from) * place.scale).toFloat()))
        }
        val dot = IdPhoto.DPI / 25.4
        val crown = placed.topMm * dot
        band(crown + document.head.start * dot, crown + document.head.endInclusive * dot, GREEN)
        row(crown, GREEN)
        document.eyes?.let { band(document.tall - it.endInclusive * dot, document.tall - it.start * dot, BLUE) }
        row(placed.eyeY, BLUE)
        drawLine(BLUE, place.onScreen(place.width / 2, 0f), Offset(place.onScreen(place.width / 2, 0f).x, place.onScreen(0f, place.height).y), 1.5.dp.toPx(), pathEffect = dashes)
    }
}

private val GREEN = Color(0xFF16A34A)
private val BLUE = Color(0xFF2563EB)
