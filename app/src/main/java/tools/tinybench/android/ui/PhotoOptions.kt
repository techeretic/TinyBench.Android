package tools.tinybench.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.Resizing
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolOptions

/** A number with buttons for one step, and a slider if those alone would take forever. */
@Composable
fun AmountRow(label: String, words: String, tag: String, value: Int, range: IntRange, step: Int = 1, change: (Int) -> Unit) = Column(Modifier.testTag(tag)) {
    Stepper("$label: $words", value, range, step) { change(it.coerceIn(range)) }
    if ((range.last - range.first) / step > 12) {
        Slider(
            value.toFloat(), { new -> change((range.first + ((new - range.first) / step).roundToInt() * step).coerceIn(range)) },
            Modifier.semantics { contentDescription = label; stateDescription = words }.testTag("$tag-slider"),
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Theme.ink, activeTrackColor = Theme.ink, inactiveTrackColor = Theme.row),
        )
    }
}

/** A color, which opens a screen to change it. */
@Composable
fun ColorRow(label: Int, tag: String, value: Int, change: (Int) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    PickerButton(stringResource(label), "#%06X".format(value and 0xFFFFFF), tag, Color(value)) { isOpen = true }
    if (isOpen) FullScreen(label, { isOpen = false }) { ColorMaker(value, change) }
}

/** How well a JPEG or WebP is saved. PNG always keeps everything. */
@Composable
fun FinishRow(format: ImageFormat?, value: Int, change: (Int) -> Unit) {
    if (format != ImageFormat.PNG) AmountRow(stringResource(R.string.quality), stringResource(R.string.percent, value), "finish", value, 30..100, 5, change)
}

@Composable
fun ResizeOptions(job: ToolJob, set: (ToolOptions) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val options = job.options
    Choices(
        stringResource(R.string.resize_by), Resizing.entries, options.resizing,
        {
            stringResource(
                when (it) {
                    Resizing.WIDTH -> R.string.width
                    Resizing.HEIGHT -> R.string.height
                    Resizing.FIT -> R.string.fit_box
                    Resizing.PERCENT -> R.string.percent_title
                    Resizing.STRETCH -> R.string.stretch
                },
            )
        },
    ) { set(options.copy(resizing = it)) }
    val needsWide = options.resizing in listOf(Resizing.WIDTH, Resizing.FIT, Resizing.STRETCH)
    val needsTall = options.resizing in listOf(Resizing.HEIGHT, Resizing.FIT, Resizing.STRETCH)
    if (options.resizing == Resizing.PERCENT) {
        AmountRow(stringResource(R.string.scale), stringResource(R.string.percent, options.percent), "percent", options.percent, 5..200, 5) { set(options.copy(percent = it)) }
    }
    Column {
        if (needsWide) PixelField(R.string.width_px, "wide", options.wide, needsTall) { set(options.copy(wide = it)) }
        if (needsTall) PixelField(R.string.height_px, "tall", options.tall) { set(options.copy(tall = it)) }
        if (job.items.any { it.isReady } && options.resized(1, 1) == null) Text(stringResource(R.string.pixels_wrong), Modifier.testTag("pixels-wrong"), style = Theme.small, color = Theme.danger)
    }
    if (options.resizing != Resizing.STRETCH) Toggle(stringResource(R.string.enlarge), options.enlarges) { set(options.copy(enlarges = it)) }
    Choices(stringResource(R.string.save_as), listOf(null) + ImageFormat.entries, options.resizeTo, { it?.title ?: stringResource(R.string.same_format) }) { set(options.copy(resizeTo = it)) }
    FinishRow(options.resizeTo, options.finish) { set(options.copy(finish = it)) }
}

@Composable
fun PixelField(label: Int, tag: String, value: String, hasNext: Boolean = false, change: (String) -> Unit) =
    TypedField(stringResource(label), tag, value, change, keyboard = KeyboardType.Number, hasNext = hasNext)

@Composable
fun ConvertOptions(options: ToolOptions, set: (ToolOptions) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Choices(stringResource(R.string.convert_to), ImageFormat.entries, options.imageTo, { it.title }) { set(options.copy(imageTo = it)) }
    FinishRow(options.imageTo, options.finish) { set(options.copy(finish = it)) }
    if (options.imageTo == ImageFormat.JPEG) ColorRow(R.string.behind, "behind", options.behind) { set(options.copy(behind = it)) }
}

@Composable
fun FitOptions(options: ToolOptions, set: (ToolOptions) -> Unit) = Column {
    PixelField(R.string.most_wide, "most-wide", options.mostWide, true) { set(options.copy(mostWide = it)) }
    PixelField(R.string.most_tall, "most-tall", options.mostTall, true) { set(options.copy(mostTall = it)) }
    TypedField(stringResource(R.string.most_kilobytes), "most-kilobytes", options.mostKilobytes, { set(options.copy(mostKilobytes = it)) }, keyboard = KeyboardType.Decimal) {
        val isWrong = options.limits == null
        Text(stringResource(if (isWrong) R.string.limits_wrong else R.string.kilobyte_note), Modifier.testTag("limits-note"), style = Theme.small, color = if (isWrong) Theme.danger else Theme.muted)
    }
    Toggle(stringResource(R.string.keeps_details), options.keepsDetails) { set(options.copy(keepsDetails = it)) }
}

@Composable
fun decimal(value: Double, digits: Int): String =
    NumberFormat.getInstance(LocalConfiguration.current.locales[0]).apply { minimumFractionDigits = digits; maximumFractionDigits = digits }.format(value)

/** With one digit after the point. */
@Composable
fun percent(value: Double): String =
    NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(value / 100)
