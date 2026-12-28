package tools.tinybench.android.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.job.Terms
import tools.tinybench.android.desk.Act
import tools.tinybench.android.desk.Amount
import tools.tinybench.android.desk.Choice
import tools.tinybench.android.desk.Clock
import tools.tinybench.android.desk.Day
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.Document
import tools.tinybench.android.desk.Drawn
import tools.tinybench.android.desk.Heading
import tools.tinybench.android.desk.Hidden
import tools.tinybench.android.desk.Hint
import tools.tinybench.android.desk.Line
import tools.tinybench.android.desk.Part
import tools.tinybench.android.desk.Section
import tools.tinybench.android.desk.Switch
import tools.tinybench.android.desk.Tint
import tools.tinybench.android.desk.Words
import tools.tinybench.android.desk.Field

/** The heading of a part of a page. */
@Composable
fun Label(text: String) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(text.uppercase(), Modifier.semantics { heading() }, style = Theme.eyebrow, color = Theme.ink)
    Rule()
}

@Composable
fun Label(@StringRes text: Int) = Label(stringResource(text))

@Composable
fun Parts(job: DeskJob, parts: List<Part>) {
    // Parts are made again after every letter. With another key, a box someone types in would lose the keyboard.
    for ((place, part) in parts.withIndex()) key((part as? Field<*>)?.id ?: place) { PartView(job, part) }
}

@Composable
private fun PartView(job: DeskJob, part: Part) {
    val answers = job.answers
    when (part) {
        is Section -> Label(part.title)
        is Heading -> Label(part.words(LocalResources.current))
        is Hint -> Text(part.words(LocalResources.current), style = Theme.small, color = Theme.muted)
        is Act -> BlockButton(stringResource(part.label), Modifier.testTag(part.id), part.symbol, part.isMain, part.isReady) { job.change(part.change) }
        is Drawn -> part.content(job)
        is Switch -> Box(Modifier.testTag(part.id)) { Toggle(stringResource(part.label), answers[part]) { job.set(part, it) } }
        is Amount -> AmountView(part, answers[part]) { job.set(part, it) }
        is Line -> if (part.isColor) ColorLine(job, part) else LineView(part, answers[part]) { job.set(part, it) }
        is Choice<*> -> ChoiceView(job, part)
        is Day -> DayView(part, answers[part]) { job.set(part, it) }
        is Clock -> ClockView(part, answers[part]) { job.set(part, it) }
        is Tint -> TintView(job, part)
        is Document -> DocumentView(job, part)
        // The box for the long text is above these.
        is Words, is Hidden<*> -> Unit
    }
}

@Composable
private fun LineView(line: Line, typed: String, change: (String) -> Unit) {
    val label = stringResource(line.label)
    val example = line.example?.let { Terms(LocalResources.current).of(it) }
    if (line.isLong) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, Modifier.clearAndSetSemantics { }, style = Theme.smallStrong, color = Theme.ink)
            LongField(typed, change, label, line.id, example, line.isCode, line.isExact, least = 104.dp)
        }
    } else if (line.isHidden) {
        var isShown by remember { mutableStateOf(false) }
        TypedField(label, line.id, typed, change, example, KeyboardType.Password, isHidden = !isShown, end = {
            SymbolButton(if (isShown) R.drawable.ic_eye_off else R.drawable.ic_eye, if (isShown) R.string.hide_password else R.string.show_password) { isShown = !isShown }
        })
    } else {
        TypedField(label, line.id, typed, change, example, line.suggests)
    }
}

/** A few lines to type in. It takes every character as it is typed, line ends too. */
@Composable
fun LongField(typed: String, change: (String) -> Unit, label: String, tag: String, example: String? = null, isCode: Boolean = false, isExact: Boolean = isCode, lines: Int = 5, least: Dp = 48.dp) {
    val style = if (isCode) Theme.body.copy(fontFamily = FontFamily.Monospace) else Theme.body
    BasicTextField(
        typed, change, Modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = label },
        textStyle = style.copy(color = Theme.ink), cursorBrush = SolidColor(Theme.ink), maxLines = lines,
        keyboardOptions = KeyboardOptions(
            if (isExact) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, autoCorrectEnabled = !isExact,
            keyboardType = if (isCode) KeyboardType.Ascii else KeyboardType.Text,
        ),
        decorationBox = { field ->
            Box(Modifier.background(Theme.surface).border(Theme.rule, Theme.ink).defaultMinSize(minHeight = least).padding(horizontal = 12.dp, vertical = 12.dp)) {
                if (typed.isEmpty() && example != null) Text(example, style = style, color = Theme.muted)
                field()
            }
        },
    )
}

@Composable
private fun AmountView(amount: Amount, value: Int, change: (Int) -> Unit) {
    val label = stringResource(amount.label)
    val words = amount.words(LocalResources.current, value)
    AmountRow(label, words, amount.id, value, amount.range, amount.step, change)
}

@Composable
private fun <T : Any> ChoiceView(job: DeskJob, choice: Choice<T>) {
    val resources = LocalResources.current
    val chosen = job.answers[choice]
    if (!choice.isList) {
        Column(Modifier.testTag(choice.id)) { Choices(stringResource(choice.label), choice.values, chosen, { choice.name(resources, it) }) { job.set(choice, it) } }
        return
    }
    PickerButton(stringResource(choice.label), choice.name(resources, chosen), choice.id) { job.open = choice.id }
    if (job.open == choice.id) {
        FullScreen(choice.label, { job.open = null }, R.string.cancel) {
            var sought by remember { mutableStateOf("") }
            if (choice.values.size > 15) {
                val focus = LocalFocusManager.current
                Box(Modifier.padding(20.dp)) { TextBox(sought, { sought = it }, Modifier.testTag("seek"), stringResource(R.string.search)) { focus.clearFocus() } }
                Rule()
            }
            val shown = choice.values.filter { choice.name(resources, it).contains(sought.trim(), ignoreCase = true) }
            LazyColumn(Modifier.weight(1f).testTag("values")) {
                items(shown) { value ->
                    Column(Modifier.selectable(value == chosen, role = Role.RadioButton) { job.set(choice, value); job.open = null }) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(choice.name(resources, value), Modifier.weight(1f), style = Theme.body, color = Theme.ink)
                            if (value == chosen) Icon(painterResource(R.drawable.ic_check), null, tint = Theme.ink)
                        }
                        Rule(1.dp, Theme.row)
                    }
                }
            }
        }
    }
}

/** A choice with too many values to show. A tap opens them. */
@Composable
fun PickerButton(label: String, value: String, tag: String, swatch: Color? = null, open: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(label, Modifier.clearAndSetSemantics { }, style = Theme.smallStrong, color = Theme.ink)
    Row(
        Modifier.testTag(tag).fillMaxWidth().defaultMinSize(minHeight = 48.dp).background(Theme.surface).border(Theme.rule, Theme.ink)
            .clickable(role = Role.Button, onClick = open).semantics { contentDescription = label }.padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (swatch != null) Box(Modifier.size(28.dp).background(swatch).border(1.dp, Theme.ink))
        Text(value, Modifier.weight(1f), style = Theme.body, color = Theme.ink)
        Icon(painterResource(R.drawable.ic_down), null, tint = Theme.ink)
    }
}

@Composable
private fun DayView(day: Day, value: LocalDate, change: (LocalDate) -> Unit) {
    val context = LocalContext.current
    PickerButton(stringResource(day.label), value.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)), day.id) {
        DatePickerDialog(context, { _, year, month, date -> change(LocalDate.of(year, month + 1, date)) }, value.year, value.monthValue - 1, value.dayOfMonth).show()
    }
}

@Composable
private fun ClockView(clock: Clock, value: LocalTime, change: (LocalTime) -> Unit) {
    val context = LocalContext.current
    PickerButton(stringResource(clock.label), value.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), clock.id) {
        TimePickerDialog(context, { _, hour, minute -> change(LocalTime.of(hour, minute)) }, value.hour, value.minute, DateFormat.is24HourFormat(context)).show()
    }
}

/** A color by its code, or by hue, strength and brightness. */
@Composable
private fun TintView(job: DeskJob, tint: Tint) {
    val value = job.answers[tint]
    PickerButton(stringResource(tint.label), "#%06X".format(value and 0xFFFFFF), tint.id, Color(value)) { job.open = tint.id }
    if (job.open == tint.id) {
        FullScreen(tint.label, { job.open = null }) { ColorMaker(value) { job.set(tint, it) } }
    }
}

@Composable
fun ColorMaker(value: Int, change: (Int) -> Unit) = Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(value, it) }
    // Black and gray have no hue, so the one that was chosen is kept.
    var hue by remember { mutableStateOf(hsv[0]) }
    var typed by remember { mutableStateOf("%06X".format(value and 0xFFFFFF)) }
    fun set(new: Int) { typed = "%06X".format(new and 0xFFFFFF); change(new or (0xFF shl 24)) }
    Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 96.dp).background(Color(value)).border(Theme.rule, Theme.ink))
    TypedField(stringResource(R.string.color_code), "color-code", typed, { new ->
        typed = new
        val code = new.trim().removePrefix("#")
        val long = if (code.length == 3) code.map { "$it$it" }.joinToString("") else code
        if (long.length == 6) long.toIntOrNull(16)?.let { change(it or (0xFF shl 24)) }
    }, "FF4D2E")
    ColorSlider(R.string.hue, hue, 0f..360f) { hue = it; set(android.graphics.Color.HSVToColor(floatArrayOf(it, maxOf(hsv[1], 0.05f), hsv[2]))) }
    ColorSlider(R.string.saturation, hsv[1], 0f..1f) { set(android.graphics.Color.HSVToColor(floatArrayOf(hue, it, hsv[2]))) }
    ColorSlider(R.string.brightness, hsv[2], 0f..1f) { set(android.graphics.Color.HSVToColor(floatArrayOf(hue, hsv[1], it))) }
}

@Composable
private fun ColorSlider(@StringRes name: Int, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) = Column {
    val label = stringResource(name)
    Text(label, Modifier.clearAndSetSemantics { }, style = Theme.smallStrong, color = Theme.ink)
    Slider(
        value, change, Modifier.semantics { contentDescription = label }, valueRange = range,
        colors = SliderDefaults.colors(thumbColor = Theme.ink, activeTrackColor = Theme.ink, inactiveTrackColor = Theme.row),
    )
}

@Composable
private fun DocumentView(job: DeskJob, document: Document) {
    val picker = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) job.pick(document, it) }
    val picked = job.answers[document]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BlockButton(stringResource(document.label), Modifier.testTag(document.id), R.drawable.ic_folder) { picker.launch(document.types.toTypedArray()) }
        if (picked != null) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(picked.name, Modifier.weight(1f).testTag("${document.id}-name"), style = Theme.bodyStrong, color = Theme.ink)
                SymbolButton(R.drawable.ic_close, R.string.remove_file) { job.set(document, null) }
            }
        }
    }
}

/** What code looks like. */
val codeStyle: TextStyle @Composable get() = Theme.small.copy(fontFamily = FontFamily.Monospace)
