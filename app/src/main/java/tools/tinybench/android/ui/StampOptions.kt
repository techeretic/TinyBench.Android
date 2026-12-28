package tools.tinybench.android.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withScale
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.PageNumbers
import tools.tinybench.android.core.PageNumbers.Edge
import tools.tinybench.android.core.PageNumbers.Side
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.Watermark
import tools.tinybench.android.core.WatermarkDrawing
import tools.tinybench.android.job.Terms
import tools.tinybench.android.job.ToolJob

/** A page with its size in points, to draw something on. */
private class Sheet(val number: Int, val picture: Bitmap?, val width: Float, val height: Float)

/** A page of a PDF. A4 and empty, until it is there or if it can't be shown. */
@Composable
private fun sheet(file: File, number: Int): Sheet {
    val sheet by produceState(Sheet(0, null, 595f, 842f), file, number) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                PdfPages(file).use { pages ->
                    val (width, height) = pages.size(number - 1)
                    Sheet(number, pages.draw(number - 1, 1000), width, height)
                }
            }.getOrDefault(Sheet(number, null, 595f, 842f))
        }
    }
    return sheet
}

/** Draws a page so that [scale] pixels are one point, and lets [mark] draw on it in points. */
private fun DrawScope.page(sheet: Sheet, scale: Float, left: Float = 0f, top: Float = 0f, mark: (android.graphics.Canvas) -> Unit) {
    drawContext.canvas.nativeCanvas.withScale(scale, scale) {
        translate(-left, -top)
        sheet.picture?.let { drawBitmap(it, null, RectF(0f, 0f, sheet.width, sheet.height), Paint(Paint.FILTER_BITMAP_FLAG)) }
        if (sheet.number > 0) mark(this)
    }
}

@Composable
private fun Small(text: String, isWrong: Boolean = false, tag: String = "outcome") =
    Text(text, Modifier.testTag(tag), style = Theme.small, color = if (isWrong) Theme.danger else Theme.muted)

/** Where page numbers go, what they say, and how that looks. */
@Composable
fun NumberOptions(job: ToolJob, set: (PageNumbers) -> Unit, setFirst: (String) -> Unit) {
    val options = job.options
    val numbers = options.numbers
    job.firstPdf?.let { (file, count) -> NumberPreview(file, count, options.numbering ?: numbers) }
    Choices(stringResource(R.string.position), Edge.entries, numbers.edge, { stringResource(if (it == Edge.TOP) R.string.top else R.string.bottom) }) {
        set(numbers.copy(edge = it))
    }
    Choices(
        stringResource(R.string.side), Side.entries, numbers.side,
        { stringResource(when (it) { Side.LEFT -> R.string.left; Side.MIDDLE -> R.string.middle; Side.RIGHT -> R.string.right }) },
    ) { set(numbers.copy(side = it)) }
    Choices(stringResource(R.string.style), PageNumbers.Style.entries, numbers.style, { it.text(1, 10) }) { set(numbers.copy(style = it)) }
    Toggle(stringResource(R.string.skip_cover), numbers.skipsCover) { set(numbers.copy(skipsCover = it)) }
    TypedField(stringResource(R.string.first_number), "first-number", options.firstNumber, setFirst, "1", KeyboardType.Number) {
        if (options.numbering == null) Small(stringResource(R.string.whole_number), isWrong = true)
        else PlanOutcome(job.plan) { count ->
            when (count) {
                0 -> stringResource(R.string.nothing_to_number)
                job.pages -> pluralStringResource(R.plurals.numbers_pages, count, count)
                else -> pluralStringResource(R.plurals.numbers_some, job.pages, count, job.pages)
            }
        }
    }
}

/** The part of the first page with a number that the number is on. On a whole page, it would be too small to read. */
@Composable
private fun NumberPreview(file: File, count: Int, numbers: PageNumbers) {
    val number = numbers.pages(count).firstOrNull() ?: 1
    val sheet = sheet(file, number)
    val width = sheet.width * 0.55f
    val height = minOf(sheet.height, width / 2)
    val left = when (numbers.side) { Side.LEFT -> 0f; Side.MIDDLE -> (sheet.width - width) / 2; Side.RIGHT -> sheet.width - width }
    val top = if (numbers.edge == Edge.TOP) 0f else sheet.height - height
    val label = stringResource(R.string.preview_of, number)
    val ink = Theme.ink
    val muted = Theme.muted
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().aspectRatio(width / height).background(Color.White).clipToBounds()
                .testTag("number-preview").semantics { contentDescription = label; stateDescription = numbers.text(number, count).orEmpty() },
        ) {
            page(sheet, size.width / width, left, top) { numbers.draw(it, number, count, sheet.width, sheet.height) }
            // Where the paper ends, and where it goes on.
            val inset = Theme.rule.toPx() / 2
            val (right, bottom) = size.width - inset to size.height - inset
            fun edges(isPaper: Boolean) = Path().apply {
                fun line(x1: Float, y1: Float, x2: Float, y2: Float, ends: Boolean) { if (ends == isPaper) { moveTo(x1, y1); lineTo(x2, y2) } }
                line(inset, inset, right, inset, numbers.edge == Edge.TOP)
                line(right, inset, right, bottom, numbers.side == Side.RIGHT)
                line(right, bottom, inset, bottom, numbers.edge == Edge.BOTTOM)
                line(inset, bottom, inset, inset, numbers.side == Side.LEFT)
            }
            drawPath(edges(false), muted, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
            drawPath(edges(true), ink, style = Stroke(Theme.rule.toPx()))
        }
        Small(stringResource(R.string.page_will_look, number), tag = "preview-note")
    }
}

private val common = listOf("CONFIDENTIAL", "DRAFT", "COPY", "SAMPLE", "DO NOT COPY")

/** What a watermark says, how it looks, and how that looks on the first page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatermarkOptions(job: ToolJob, set: (Watermark) -> Unit) {
    val mark = job.options.watermark
    val problem = remember(mark.text) { mark.problem }
    job.firstPdf?.let { (file, _) -> WatermarkPreview(file, mark.takeIf { problem == null }) }
    TypedField(stringResource(R.string.text), "watermark-text", mark.text, { set(mark.copy(text = it)) }, Terms(LocalResources.current).of("DRAFT")) {
        when (problem) {
            null -> PlanOutcome(job.plan) { pluralStringResource(R.plurals.goes_on_pages, it, it) }
            Watermark.Problem.NothingToSee -> Small(stringResource(R.string.type_watermark))
            Watermark.Problem.TooLong -> Small(stringResource(R.string.watermark_too_long, Watermark.MOST_CHARACTERS), isWrong = true)
            is Watermark.Problem.CannotDraw -> Small(stringResource(R.string.cannot_draw, problem.text), isWrong = true)
        }
    }
    val say = Terms(LocalResources.current)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (text in common.map { say.of(it) }) {
            val isChosen = mark.text == text
            Text(
                text,
                Modifier.background(if (isChosen) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)
                    .selectable(isChosen, role = Role.RadioButton) { set(mark.copy(text = text)) }.padding(horizontal = 14.dp, vertical = 15.dp),
                style = Theme.smallStrong, color = if (isChosen) Theme.background else Theme.ink,
            )
        }
    }
    Choices(
        stringResource(R.string.direction), Watermark.Direction.entries, mark.direction,
        { stringResource(if (it == Watermark.Direction.DIAGONAL) R.string.diagonal else R.string.straight) },
    ) { set(mark.copy(direction = it)) }
    Choices(
        stringResource(R.string.size), Watermark.Size.entries, mark.size,
        {
            stringResource(
                when (it) { Watermark.Size.SMALL -> R.string.small; Watermark.Size.MEDIUM -> R.string.medium; Watermark.Size.LARGE -> R.string.large },
            )
        },
    ) { set(mark.copy(size = it)) }
    Choices(
        stringResource(R.string.strength), Watermark.Strength.entries, mark.strength,
        {
            stringResource(
                when (it) {
                    Watermark.Strength.LIGHT -> R.string.light
                    Watermark.Strength.MEDIUM -> R.string.normal
                    Watermark.Strength.STRONG -> R.string.strong
                },
            )
        },
    ) { set(mark.copy(strength = it)) }
    Choices(
        stringResource(R.string.color), Watermark.Ink.entries, mark.ink,
        {
            stringResource(
                when (it) {
                    Watermark.Ink.RED -> R.string.red
                    Watermark.Ink.GRAY -> R.string.gray
                    Watermark.Ink.BLUE -> R.string.blue
                    Watermark.Ink.BLACK -> R.string.black
                },
            )
        },
    ) { set(mark.copy(ink = it)) }
}

/** The first page with the watermark on it, drawn by the code that puts it in the PDF. */
@Composable
private fun WatermarkPreview(file: File, mark: Watermark?) {
    val sheet = sheet(file, 1)
    val drawing = remember(mark) { mark?.let(::WatermarkDrawing) }
    val scale = minOf(260 / sheet.width, 340 / sheet.height)
    val label = stringResource(R.string.preview_of, 1)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            Modifier.border(Theme.rule, Theme.ink).size((sheet.width * scale).dp, (sheet.height * scale).dp).background(Color.White).clipToBounds()
                .testTag("watermark-preview").semantics { contentDescription = label; stateDescription = mark?.line.orEmpty() },
        ) { page(sheet, size.width / sheet.width) { drawing?.draw(it, sheet.width, sheet.height) } }
        val isShrunk = drawing?.isShrunk(sheet.width, sheet.height) == true
        Small(if (isShrunk) stringResource(R.string.page_will_look_smaller) else stringResource(R.string.page_will_look, 1), tag = "preview-note")
    }
}
