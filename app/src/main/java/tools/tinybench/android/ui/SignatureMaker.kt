package tools.tinybench.android.ui

import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.PlacedText
import tools.tinybench.android.core.Signature
import tools.tinybench.android.core.SigningInk
import tools.tinybench.android.job.Signing
import tools.tinybench.android.job.ToolJob

/** Something to make, and a button that uses it. */
@Composable
private fun MakerSheet(@StringRes title: Int, @StringRes done: Int, canFinish: Boolean, close: () -> Unit, finish: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    FullScreen(title, close, R.string.cancel) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(20.dp), content = content)
        Rule()
        Box(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            BlockButton(stringResource(done), Modifier.testTag("finish"), primary = true, enabled = canFinish) { finish(); close() }
        }
    }

@Composable
private fun InkChoices(ink: SigningInk, choose: (SigningInk) -> Unit) =
    Choices(stringResource(R.string.ink), SigningInk.entries, ink, { stringResource(if (it == SigningInk.BLACK) R.string.black else R.string.blue) }, choose)

@Composable
private fun Small(text: String, isWrong: Boolean = false, tag: String = "") =
    Text(text, Modifier.testTag(tag), style = Theme.small, color = if (isWrong) Theme.danger else Theme.muted)

private enum class Way(@param:StringRes val title: Int) { DRAW(R.string.draw), TYPE(R.string.type_name), PHOTO(R.string.photo) }

/**
 * Makes a signature: drawn, typed, or from a photo. Nothing of it is saved. It is gone when this closes, apart from what is put
 * on the page.
 */
@Composable
fun SignatureMaker(job: ToolJob, signing: Signing, close: () -> Unit, use: (Signature, SigningInk) -> Unit) {
    var way by remember { mutableStateOf(Way.DRAW) }
    var ink by remember { mutableStateOf(signing.ink) }
    var lines by remember { mutableStateOf(emptyList<List<Pair<Float, Float>>>()) }
    var pen by remember { mutableStateOf(1f) }
    var name by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<File?>(null) }
    var clears by remember { mutableStateOf(true) }
    var cut by remember { mutableStateOf<Result<Signature>?>(null) }
    val made = when (way) {
        Way.DRAW -> remember(lines, ink) { if (lines.isEmpty()) null else runCatching { Signature.drawn(lines, pen, ink) } }
        Way.TYPE -> remember(name, ink) { if (name.isEmpty()) null else runCatching { Signature.typed(name, ink) } }
        Way.PHOTO -> cut
    }
    LaunchedEffect(photo, clears, ink) {
        val file = photo ?: return@LaunchedEffect
        cut = withContext(Dispatchers.Default) { runCatching { Signature.photo(file, clears, ink) } }
    }
    val signature = made?.getOrNull()
    MakerSheet(R.string.your_signature, R.string.put_on_page, signature != null, close, { signature?.let { use(it, ink) } }) {
        signing.last?.let { last ->
            Row(
                Modifier.fillMaxWidth().testTag("last-signature").background(Theme.surface).border(Theme.rule, Theme.ink)
                    .clickable(role = Role.Button) { use(last, ink); close() }.padding(12.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                SignaturePicture(last, Modifier.size(90.dp, 40.dp).background(Color.White).border(1.dp, Theme.ink))
                Text(stringResource(R.string.use_last), style = Theme.action, color = Theme.ink)
            }
        }
        Choices(stringResource(R.string.how), Way.entries, way, { stringResource(it.title) }) { way = it }
        when (way) {
            Way.DRAW -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PenPad(lines, ink) { new, width -> lines = new; pen = width }
                Pair(
                    { BlockButton(stringResource(R.string.undo), it.testTag("undo-line"), R.drawable.ic_undo, enabled = lines.isNotEmpty()) { lines = lines.dropLast(1) } },
                    { BlockButton(stringResource(R.string.clear), it.testTag("clear-lines"), R.drawable.ic_close, enabled = lines.isNotEmpty()) { lines = emptyList() } },
                )
            }
            Way.TYPE -> TypedField(stringResource(R.string.your_name), "signature-name", name, { name = it }) {
                if (made?.isFailure == true) Trouble(made.exceptionOrNull()) else Preview(signature, 120)
            }
            Way.PHOTO -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PhotoButtons(job) { new -> photo?.delete(); cut = null; photo = new }
                if (photo == null) Small(stringResource(R.string.photo_of_signature)) else {
                    if (cut?.isFailure == true) Trouble(cut?.exceptionOrNull()) else Preview(signature, 160)
                    Toggle(stringResource(R.string.remove_paper), clears) { clears = it }
                }
            }
        }
        if (way != Way.PHOTO || clears) InkChoices(ink) { ink = it }
        Small(stringResource(R.string.not_digital))
        Small(stringResource(R.string.never_saved))
    }
    val left by rememberUpdatedState(photo)
    DisposableEffect(Unit) { onDispose { left?.delete() } }
}

@Composable
private fun PhotoButtons(job: ToolJob, bring: (File) -> Unit) {
    val scope = rememberCoroutineScope()
    val picked: (Uri?) -> Unit = { uri -> if (uri != null) scope.launch { job.bringIn(uri)?.let(bring) } }
    val photos = rememberLauncherForActivityResult(PickVisualMedia(), picked)
    val files = rememberLauncherForActivityResult(OpenDocument(), picked)
    Pair(
        { BlockButton(stringResource(R.string.photos_title), it, R.drawable.ic_photo) { photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) } },
        { BlockButton(stringResource(R.string.files), it, R.drawable.ic_folder) { files.launch(arrayOf("image/*")) } },
    )
}

@Composable
private fun Trouble(problem: Throwable?) {
    val found = problem as? Signature.Problem
    Small(
        when (found?.kind) {
            Signature.Kind.NOTHING_THERE -> stringResource(R.string.type_name_first)
            Signature.Kind.CANNOT_DRAW -> stringResource(R.string.not_in_signature, found.text)
            Signature.Kind.NO_INK -> stringResource(R.string.no_ink)
            else -> stringResource(R.string.photo_unreadable)
        },
        isWrong = true, tag = "signature-problem",
    )
}

@Composable
private fun Preview(signature: Signature?, height: Int) {
    val name = stringResource(R.string.signature_preview)
    Box(Modifier.fillMaxWidth().height(height.dp).background(Color.White).border(Theme.rule, Theme.ink).testTag("signature-preview").semantics { contentDescription = name }) {
        if (signature != null) SignaturePicture(signature, Modifier.fillMaxSize().padding(14.dp))
    }
}

/** All of a signature, as large as fits. */
@Composable
private fun SignaturePicture(signature: Signature, modifier: Modifier) = Canvas(modifier) {
    val scale = min(size.width / signature.size.width, size.height / signature.size.height)
    val left = (size.width - signature.size.width * scale) / 2
    val top = (size.height - signature.size.height * scale) / 2
    drawIntoCanvas { signature.draw(it.nativeCanvas, RectF(left, top, size.width - left, size.height - top)) }
}

/** A place to write with a finger or a pen. It says how thick the lines are too. */
@Composable
private fun PenPad(lines: List<List<Pair<Float, Float>>>, ink: SigningInk, change: (List<List<Pair<Float, Float>>>, Float) -> Unit) {
    val now by rememberUpdatedState(lines)
    val changed by rememberUpdatedState(change)
    var line by remember { mutableStateOf(emptyList<Pair<Float, Float>>()) }
    val name = stringResource(R.string.drawing_area)
    val state = stringResource(if (lines.isEmpty()) R.string.empty else R.string.has_drawing)
    Box(
        Modifier.fillMaxWidth().height(220.dp).background(Color.White).border(Theme.rule, Theme.ink).clipToBounds().testTag("signature-pad")
            .semantics { contentDescription = name; stateDescription = state }
            .pointerInput(Unit) {
                awaitEachGesture {
                    // Taken the moment it lands, so nothing around it scrolls while someone writes.
                    val down = awaitFirstDown().also { it.consume() }
                    line = listOf(down.position.x to down.position.y)
                    while (true) {
                        val event = awaitPointerEvent()
                        // Not a second finger, or a hand that rests on the screen.
                        val finger = event.changes.find { it.id == down.id }
                        event.changes.forEach { it.consume() }
                        if (finger == null || !finger.pressed) break
                        line = line + finger.historical.map { it.position.x to it.position.y } + (finger.position.x to finger.position.y)
                    }
                    changed(now + listOf(line), 3.5.dp.toPx())
                    line = emptyList()
                }
            },
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // A line to write on. It isn't part of the signature.
            val low = size.height - 52.dp.toPx()
            drawLine(Color(0xFFBFBFBF), Offset(24.dp.toPx(), low), Offset(size.width - 24.dp.toPx(), low), 1.dp.toPx())
            val all = if (line.isEmpty()) lines else lines + listOf(line)
            drawIntoCanvas { it.nativeCanvas.drawPath(Signature.path(all), Signature.pen(3.5.dp.toPx()).apply { color = ink.color }) }
        }
        if (lines.isEmpty() && line.isEmpty()) {
            Text(stringResource(R.string.draw_here), Modifier.padding(12.dp).clearAndSetSemantics { }, style = Theme.body, color = Color(0xFF616161), textAlign = TextAlign.Center)
        }
    }
}

/** A text to put on the page, or one to correct. */
@Composable
fun TextMaker(old: PlacedText?, start: SigningInk, close: () -> Unit, use: (PlacedText) -> Unit) {
    var typed by remember { mutableStateOf(old?.text.orEmpty()) }
    var ink by remember { mutableStateOf(old?.ink ?: start) }
    val text = remember(typed, ink) { PlacedText(typed.take(PlacedText.MOST_CHARACTERS + 1), ink) }
    val problem = remember(text) { text.problem }
    val focus = remember { FocusRequester() }
    MakerSheet(R.string.text, if (old == null) R.string.put_on_page else R.string.change_it, problem == null, close, { use(text) }) {
        LongBox(typed, { typed = it }, Modifier.focusRequester(focus).testTag("placed-text"), stringResource(R.string.text), stringResource(R.string.text_example))
        when (problem) {
            null, PlacedText.Problem.NothingToSee -> Unit
            PlacedText.Problem.TooLong -> Small(stringResource(R.string.watermark_too_long, PlacedText.MOST_CHARACTERS), isWrong = true)
            is PlacedText.Problem.CannotDraw -> Small(stringResource(R.string.cannot_draw, problem.text), isWrong = true)
        }
        InkChoices(ink) { ink = it }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

/** For more than one line. */
@Composable
fun LongBox(text: String, change: (String) -> Unit, modifier: Modifier, name: String, example: String? = null) = BasicTextField(
    text, change, modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = Theme.body.copy(color = Theme.ink), cursorBrush = SolidColor(Theme.ink), minLines = 2,
    decorationBox = { field ->
        Box(Modifier.background(Theme.surface).border(Theme.rule, Theme.ink).defaultMinSize(minHeight = 48.dp).padding(12.dp)) {
            if (text.isEmpty() && example != null) Text(example, style = Theme.body, color = Theme.muted)
            field()
        }
    },
)

private enum class DateStyle {
    LONG, SHORT, PLAIN;

    fun words(date: LocalDate): String = date.format(
        when (this) {
            LONG -> DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
            SHORT -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
            PLAIN -> DateTimeFormatter.ISO_LOCAL_DATE
        },
    )
}

/** A date to put on the page, the way people write it where they are. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateMaker(start: SigningInk, close: () -> Unit, use: (PlacedText) -> Unit) {
    var day by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var style by remember { mutableStateOf(DateStyle.LONG) }
    var ink by remember { mutableStateOf(start) }
    var isChoosing by remember { mutableStateOf(false) }
    val date = LocalDate.ofEpochDay(day)
    MakerSheet(R.string.date, R.string.put_on_page, true, close, { use(PlacedText(style.words(date), ink)) }) {
        BlockButton(DateStyle.LONG.words(date), Modifier.testTag("choose-date"), R.drawable.ic_date) { isChoosing = true }
        Choices(stringResource(R.string.written_as), DateStyle.entries, style, { it.words(date) }) { style = it }
        InkChoices(ink) { ink = it }
    }
    if (isChoosing) {
        // It counts in UTC, whatever the time is here.
        val chosen = rememberDatePickerState(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            { isChoosing = false },
            { TextButton({ chosen.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }; isChoosing = false }) { Text(stringResource(R.string.ok), style = Theme.action) } },
            dismissButton = { TextButton({ isChoosing = false }) { Text(stringResource(R.string.cancel), style = Theme.action) } }, shape = RectangleShape,
        ) { DatePicker(chosen) }
    }
}
