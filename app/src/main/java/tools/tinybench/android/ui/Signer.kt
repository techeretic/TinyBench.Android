package tools.tinybench.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import tools.tinybench.android.R
import tools.tinybench.android.core.FormField
import tools.tinybench.android.core.FormField.Kind
import tools.tinybench.android.core.FormField.Value
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageMark
import tools.tinybench.android.core.PageSize
import tools.tinybench.android.core.PlacedText
import tools.tinybench.android.job.Signing
import tools.tinybench.android.job.ToolJob

private sealed interface Maker {
    /** [field] is where it has to go. */
    data class Sign(val field: Frame?) : Maker
    /** [id] is the text to correct. */
    data class Write(val id: Int?) : Maker
    data object Date : Maker
    /** [start] is the field that was tapped. */
    data class Form(val start: Int?) : Maker
    data object Pages : Maker
}

/** One page of a PDF at a time, to sign and to fill in. */
@Composable
fun ColumnScope.Signer(job: ToolJob) {
    val signing = job.signing ?: return
    val change: (Signing.() -> Signing) -> Unit = { edit -> if (!job.isWorking) job.signing = job.signing?.edit() }
    val fields = signing.document.fields.filter { field -> field.places.any { it.page == signing.page } }
    var shown by remember { mutableStateOf<PageSheet?>(null) }
    var isFailed by remember { mutableStateOf(false) }
    val sheet = shown?.takeIf { it.number == signing.page }
    val window = remember { PageWindow() }
    var open by remember { mutableStateOf<Maker?>(null) }
    LaunchedEffect(signing.page, fields.map(signing::value)) {
        // Typing changes this with every letter.
        if (shown?.number == signing.page) delay(250)
        isFailed = false
        val new = job.filledPage(signing.page, signing.values, fields.isNotEmpty())
        if (new != null) shown = PageSheet(signing.page, new.first, new.second.asImageBitmap()) else isFailed = true
    }
    Rule()
    Box(Modifier.weight(1f).fillMaxWidth().background(Theme.sunken)) {
        if (sheet != null) {
            val resources = LocalResources.current
            fun percent(part: Float, of: Float) = (part / of * 100).roundToInt()
            PageCanvas(
                stringResource(R.string.page_of, signing.page, signing.pages), sheet.size, sheet.picture,
                signing.here.map { item ->
                    PageShape(
                        item.id, item.frame, when (val mark = item.content) { is PageMark.Signed -> resources.getString(R.string.signature); is PageMark.Words -> mark.text.text },
                        resources.getString(R.string.box_place, percent(item.frame.middleX, sheet.size.width), percent(item.frame.middleY, sheet.size.height)),
                    ) { at, area -> drawIntoCanvas { item.content.draw(it.nativeCanvas, android.graphics.RectF(at.x, at.y, at.x + area.width, at.y + area.height)) } }
                },
                signing.selected?.id, window, !job.isWorking,
                { gesture ->
                    change {
                        edit {
                            when (gesture) {
                                is PageGesture.Select -> select(gesture.id)
                                PageGesture.BeginDrag -> beginDrag()
                                is PageGesture.Move -> move(gesture.id, gesture.x, gesture.y, sheet.size)
                                is PageGesture.Pull -> pull(gesture.id, gesture.x, gesture.y, keepsShape = true, sheet.size)
                                PageGesture.EndDrag -> endDrag()
                            }
                        }
                    }
                },
                spots = fields.flatMap { field ->
                    field.places.mapIndexedNotNull { index, place ->
                        if (place.page == signing.page) PageSpot("${field.id} $index", place.frame, name(field, place), words(signing.value(field), field, place), signing.value(field).isEmpty) else null
                    }
                },
                tapSpot = { id ->
                    val (number, index) = id.split(" ").map { it.toInt() }
                    val field = fields.first { it.id == number }
                    val place = field.places[index]
                    val value = signing.value(field)
                    when (field.kind) {
                        Kind.Signature -> if (value.isEmpty) open = Maker.Sign(place.frame)
                        Kind.Checkbox -> change { set(field, Value.On(value.isEmpty)) }
                        is Kind.Radio -> place.option?.let { option -> change { set(field, Value.Chosen(if (option in (value as Value.Chosen).ids) emptyList() else listOf(option))) } }
                        else -> open = Maker.Form(field.id)
                    }
                },
                openShape = { id -> if (signing.items.all.find { it.id == id }?.content is PageMark.Words) open = Maker.Write(id) },
            )
        } else if (isFailed) {
            Text(stringResource(R.string.cant_show_page), Modifier.align(Alignment.Center).padding(20.dp), style = Theme.body, color = Theme.ink)
        }
    }
    Rule()
    Column(
        Modifier.align(Alignment.CenterHorizontally).widthIn(max = Theme.readableWidth).padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 14.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        val isTight = isLargeText || with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
        val enabled = !job.isWorking && sheet != null
        if (isTight) {
            Pair({ Box(it) { AllOfIt(signing, sheet?.size, enabled, change) { open = it } } }, { Box(it) { RunBar(job) } })
        } else {
            PageBar(signing.page, signing.pages, signing.canUndo, signing.selected != null, { change { undo() } }, { change { edit { select(null) } } }, { open = Maker.Pages }) { change { show(it) } }
            Hint(signing)
            Buttons(signing, sheet?.size, enabled, change) { open = it }
            RunBar(job)
        }
    }
    val close = { open = null }
    val size = sheet?.size
    // The middle of what is in sight.
    val x = window.middle.x * (size?.width ?: 0f)
    val y = window.middle.y * (size?.height ?: 0f)
    when (val maker = open) {
        is Maker.Sign -> SignatureMaker(job, signing, close) { signature, ink -> if (size != null) change { copy(ink = ink).place(signature, maker.field, x, y, size) } }
        is Maker.Write -> TextMaker((signing.items.all.find { it.id == maker.id }?.content as? PageMark.Words)?.text, signing.ink, close) { text ->
            if (size != null) change { copy(ink = text.ink).run { if (maker.id == null) place(text, x, y, size) else correct(maker.id, text, size) } }
        }
        Maker.Date -> DateMaker(signing.ink, close) { text -> if (size != null) change { copy(ink = text.ink).place(text, x, y, size) } }
        is Maker.Form -> FormFiller(signing, maker.start, close, change)
        Maker.Pages -> FullScreen(R.string.go_to_page, close, R.string.cancel) { PageChooser(signing.document.file, signing.page) { page -> change { show(page) }; close() } }
        null -> Unit
    }
    signing.warning?.takeIf { !signing.isWarned }?.let { warning ->
        val read = { change { copy(isWarned = true) } }
        AlertDialog(
            read, shape = RectangleShape, confirmButton = { TextButton(read) { Text(stringResource(R.string.ok), style = Theme.action) } },
            text = { Text(stringResource(warning), Modifier.testTag("sign-warning"), style = Theme.body, color = Theme.ink) },
        )
    }
}

@Composable
private fun Hint(signing: Signing) {
    val odd = signing.undrawable
    Text(
        when {
            odd != null -> stringResource(R.string.cannot_draw_in, odd.second, odd.first.title)
            signing.selected != null -> stringResource(R.string.box_hint)
            signing.hasForm -> stringResource(R.string.form_hint)
            else -> stringResource(R.string.sign_hint)
        },
        Modifier.testTag("sign-hint"), style = Theme.small, color = if (odd != null) Theme.danger else Theme.muted,
    )
}

@Composable
private fun name(field: FormField, place: FormField.Place): String {
    val title = field.title.ifEmpty { stringResource(R.string.field) }
    val option = place.option?.takeIf { field.kind is Kind.Radio } ?: return title
    return "$title, ${field.names(listOf(option))[0]}"
}

@Composable
private fun words(value: Value, field: FormField, place: FormField.Place) = when {
    field.kind == Kind.Signature -> stringResource(if (value.isEmpty) R.string.not_signed else R.string.signed)
    value is Value.On -> stringResource(if (value.isOn) R.string.on else R.string.off)
    value is Value.Chosen && place.option != null -> stringResource(if (place.option in value.ids) R.string.on else R.string.off)
    value.isEmpty -> stringResource(R.string.empty)
    value is Value.Text -> value.text
    else -> field.names((value as Value.Chosen).ids).joinToString()
}

@Composable
private fun Buttons(signing: Signing, size: PageSize?, enabled: Boolean, change: (Signing.() -> Signing) -> Unit, open: (Maker) -> Unit) =
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(-Theme.rule)) {
        val selected = signing.selected
        if (selected != null && size != null) {
            var showsMoves by remember { mutableStateOf(false) }
            Tile(R.string.smaller, R.drawable.ic_smaller, enabled) { change { edit { scale(selected.id, 1 / STEP, size) } } }
            Tile(R.string.larger, R.drawable.ic_larger, enabled) { change { edit { scale(selected.id, STEP, size) } } }
            ActionTile(R.string.move, R.drawable.ic_move, enabled, { DropdownMenu(showsMoves, { showsMoves = false }, shape = RectangleShape) { Moves(selected.id, size, change) } }) { showsMoves = true }
            if (selected.content is PageMark.Words) Tile(R.string.edit, R.drawable.ic_draw, enabled) { open(Maker.Write(selected.id)) }
            Tile(R.string.remove_box, R.drawable.ic_delete, enabled) { change { edit { remove(selected.id) } } }
        } else {
            Tile(R.string.signature, R.drawable.tool_signature, enabled) { open(Maker.Sign(signing.emptyField())) }
            Tile(R.string.text, R.drawable.ic_text, enabled) { open(Maker.Write(null)) }
            Tile(R.string.date, R.drawable.ic_date, enabled) { open(Maker.Date) }
            if (signing.hasForm) Tile(R.string.form, R.drawable.ic_form, enabled) { open(Maker.Form(null)) }
        }
    }

@Composable
private fun RowScope.Tile(@StringRes name: Int, @DrawableRes symbol: Int, enabled: Boolean, onClick: () -> Unit) = ActionTile(name, symbol, enabled, onClick = onClick)

private const val STEP = 1.15f

// This menu stays open, as one step is rarely enough.
@Composable
private fun Moves(id: Int, size: PageSize, change: (Signing.() -> Signing) -> Unit) {
    val step = size.width * 0.02f
    for ((name, x, y) in listOf(Triple(R.string.up, 0f, -step), Triple(R.string.down, 0f, step), Triple(R.string.left, -step, 0f), Triple(R.string.right, step, 0f))) {
        MenuLine(name) { change { edit { move(id, x, y, size) } } }
    }
}

/** Everything in one menu, whose words can be as large as they need to be. */
@Composable
private fun AllOfIt(signing: Signing, size: PageSize?, enabled: Boolean, change: (Signing.() -> Signing) -> Unit, open: (Maker) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val close = { isOpen = false }
    BlockButton(stringResource(R.string.page_of, signing.page, signing.pages), Modifier.testTag("page-menu"), R.drawable.ic_up, enabled = enabled) { isOpen = true }
    DropdownMenu(isOpen, close, shape = RectangleShape) {
        val selected = signing.selected
        if (selected != null && size != null) {
            MenuLine(R.string.smaller) { change { edit { scale(selected.id, 1 / STEP, size) } } }
            MenuLine(R.string.larger) { change { edit { scale(selected.id, STEP, size) } } }
            Moves(selected.id, size, change)
            if (selected.content is PageMark.Words) MenuLine(R.string.edit) { open(Maker.Write(selected.id)); close() }
            MenuLine(R.string.remove_box) { change { edit { remove(selected.id) } }; close() }
            MenuLine(R.string.done) { change { edit { select(null) } }; close() }
        } else {
            MenuLine(R.string.signature) { open(Maker.Sign(signing.emptyField())); close() }
            MenuLine(R.string.text) { open(Maker.Write(null)); close() }
            MenuLine(R.string.date) { open(Maker.Date); close() }
            if (signing.hasForm) MenuLine(R.string.form) { open(Maker.Form(null)); close() }
            if (signing.pages > 1) MenuLine(R.string.go_to_page) { open(Maker.Pages); close() }
        }
        if (signing.canUndo) MenuLine(R.string.undo) { change { undo() }; close() }
    }
}
