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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageComparison
import tools.tinybench.android.core.ImageComparison.Verdict
import tools.tinybench.android.job.Comparing
import tools.tinybench.android.job.Comparing.View
import tools.tinybench.android.job.ToolJob

/** Two photos on each other or next to each other, and how much they differ. */
@Composable
fun ColumnScope.Comparer(job: ToolJob) {
    val now = job.comparing ?: return
    PhotoStudio(job, { CompareStage(now) }) {
        Choices(stringResource(R.string.view), View.entries, now.view, { stringResource(it.title) }) { now.view = it }
        when (now.view) {
            View.ONION -> AmountRow(stringResource(R.string.second_photo), stringResource(R.string.percent, now.onion), "onion", now.onion, 0..100, 5) { now.onion = it }
            View.DIFFERENCE -> {
                Choices(stringResource(R.string.show_as), Comparing.Style.entries, now.style, { stringResource(it.title) }) { now.style = it }
                Small(stringResource(if (now.style == Comparing.Style.HEAT) R.string.heat_note else R.string.marked_note))
                AmountRow(stringResource(R.string.threshold), number(now.threshold / 100.0, 2), "threshold", now.threshold, 0..50) { now.count(threshold = it) }
                Toggle(stringResource(R.string.count_edges), now.countsEdges) { now.count(edges = it) }
            }
            else -> Unit
        }
        Numbers(now)
        if (now.areSizesDifferent) {
            Small(stringResource(R.string.sizes_differ, now.first.width, now.first.height, now.second.width, now.second.height))
            Choices(stringResource(R.string.line_up), Comparing.Alignment.entries, now.alignment, { stringResource(it.title) }) { now.align(it) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.first_and_second, now.first.name, now.second.name), Modifier.weight(1f).testTag("compared"), style = Theme.small, color = Theme.muted)
            TextButton({ now.swap() }, Modifier.testTag("swap"), enabled = !job.isWorking, shape = RectangleShape) { Text(stringResource(R.string.swap), style = Theme.action, color = Theme.ink) }
        }
    }
}

@Composable
private fun Small(text: String) = Text(text, style = Theme.small, color = Theme.muted)

@Composable
private fun number(value: Double, digits: Int): String =
    NumberFormat.getInstance(LocalConfiguration.current.locales[0]).apply { minimumFractionDigits = digits; maximumFractionDigits = digits }.format(value)

@Composable
private fun Numbers(now: Comparing) = Column(Modifier.testTag("numbers").semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
    val found = now.found
    val ssim = now.ssim
    if (found == null || ssim == null) {
        Text(stringResource(R.string.comparing), style = Theme.bodyStrong, color = Theme.muted)
        return@Column
    }
    val difference = found.difference
    Text(
        stringResource(
            when (ImageComparison.verdict(difference, ssim)) {
                Verdict.IDENTICAL -> R.string.identical
                Verdict.NOT_VISIBLE -> R.string.not_visible
                Verdict.VERY_CLOSE -> R.string.very_close
                Verdict.SIMILAR -> R.string.similar
                Verdict.DIFFERENT -> R.string.clearly_different
            },
        ),
        style = Theme.bodyStrong, color = Theme.ink,
    )
    @Composable
    fun fact(name: Int, value: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
        Text(stringResource(name), Modifier.weight(1f), style = Theme.body, color = Theme.muted)
        Text(value, style = Theme.bodyStrong, color = Theme.ink)
    }
    fact(R.string.pixels_differ, stringResource(R.string.share_and_count, number(difference.share, 2), number(difference.differing.toDouble(), 0)))
    fact(R.string.ssim, number(ssim, 4))
    fact(R.string.psnr, if (difference.psnr.isInfinite()) stringResource(R.string.no_noise) else stringResource(R.string.decibels, number(difference.psnr, 2)))
    now.framed?.let { Small(stringResource(if (it.isSmaller) R.string.compared_smaller else R.string.compared_at, it.first.width, it.first.height)) }
    Small(stringResource(R.string.numbers_note))
}

@Composable
private fun CompareStage(now: Comparing) {
    val framed = now.framed ?: return
    val first = remember(framed) { framed.first.asImageBitmap() }
    val second = remember(framed) { framed.second.asImageBitmap() }
    val found = now.found
    val difference = remember(found, now.style) { found?.let { if (now.style == Comparing.Style.HEAT) it.heat else it.marked }?.asImageBitmap() }
    val name = when (now.view) {
        View.SLIDER -> stringResource(R.string.slider_name)
        View.SIDE, View.ONION -> stringResource(R.string.first_and_second, now.first.name, now.second.name)
        View.DIFFERENCE -> stringResource(if (now.style == Comparing.Style.HEAT) R.string.heat_name else R.string.marked_name)
    }
    val slides = now.view == View.SLIDER
    Canvas(
        Modifier.fillMaxSize().testTag("compare-stage").semantics {
            contentDescription = name
            if (slides) {
                progressBarRangeInfo = ProgressBarRangeInfo(now.split, 0f..1f, 19)
                setProgress { now.split = it.coerceIn(0f, 1f); true }
            }
        }.pointerInput(slides, framed) {
            if (!slides) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val place = PhotoPlace(Size(size.width.toFloat(), size.height.toFloat()), first.width.toFloat(), first.height.toFloat(), 16.dp.toPx())
                fun follow(at: Offset) { now.split = (place.onPhoto(at).x / place.width).coerceIn(0f, 1f) }
                follow(down.position)
                while (true) {
                    val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                    if (!finger.pressed) break
                    follow(finger.position)
                    finger.consume()
                }
            }
        },
    ) {
        val margin = 16.dp.toPx()
        val place = PhotoPlace(size, first.width.toFloat(), first.height.toFloat(), margin)
        when (now.view) {
            View.SLIDER -> {
                val x = place.corner.x + place.size.width * now.split
                clipRect(right = x) { put(first, place.corner, place.size) }
                clipRect(left = x) { put(second, place.corner, place.size) }
                drawLine(Color.Black, Offset(x, place.corner.y), Offset(x, place.corner.y + place.size.height), 6.dp.toPx())
                drawLine(Color.White, Offset(x, place.corner.y), Offset(x, place.corner.y + place.size.height), 2.dp.toPx())
                val middle = Offset(x, place.corner.y + place.size.height / 2)
                drawCircle(Color.Black, 14.dp.toPx(), middle)
                drawCircle(Color.White, 11.dp.toPx(), middle)
            }
            View.ONION -> { put(first, place.corner, place.size); put(second, place.corner, place.size, now.onion / 100f) }
            View.DIFFERENCE -> if (difference != null) put(difference, place.corner, place.size) else put(first, place.corner, place.size, 0.3f)
            View.SIDE -> {
                // Next to each other or below each other, whichever is larger.
                val across = PhotoPlace(Size(size.width / 2, size.height), place.width, place.height, margin / 2)
                val down = PhotoPlace(Size(size.width, size.height / 2), place.width, place.height, margin / 2)
                val best = if (across.scale >= down.scale) across else down
                put(first, best.corner, best.size)
                put(second, best.corner + if (best === across) Offset(size.width / 2, 0f) else Offset(0f, size.height / 2), best.size)
            }
        }
    }
}

private fun DrawScope.put(picture: ImageBitmap, at: Offset, size: Size, alpha: Float = 1f) = drawImage(
    picture, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
    dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)), alpha = alpha,
)
