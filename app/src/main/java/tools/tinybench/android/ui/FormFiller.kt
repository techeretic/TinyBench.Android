package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tools.tinybench.android.R
import tools.tinybench.android.core.FormField
import tools.tinybench.android.core.FormField.Kind
import tools.tinybench.android.core.FormField.Value
import tools.tinybench.android.job.Signing

/** All fields of a form in one list, page by page. [start] is the one that was tapped. */
@Composable
fun FormFiller(signing: Signing, start: Int?, close: () -> Unit, change: (Signing.() -> Signing) -> Unit) = FullScreen(R.string.form, close) {
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val rows: List<Any> = signing.document.fillable.groupBy { it.places[0].page }.toSortedMap().flatMap { listOf(it.key) + it.value }
    LazyColumn(Modifier.weight(1f).testTag("form-list"), list) {
        item {
            Column(Modifier.padding(20.dp), Arrangement.spacedBy(10.dp)) {
                Toggle(stringResource(R.string.make_permanent), signing.isPermanent) { change { copy(isPermanent = it) } }
                Text(stringResource(if (signing.isPermanent) R.string.is_permanent else R.string.is_not_permanent), style = Theme.small, color = Theme.muted)
                if (signing.document.addsUp) Text(stringResource(R.string.adds_up), style = Theme.small, color = Theme.muted)
            }
            Rule()
        }
        items(rows, { if (it is FormField) "field ${it.id}" else "page $it" }) { row ->
            if (row is FormField) {
                Column(Modifier.background(Theme.surface)) {
                    Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) { FieldRow(row, signing.value(row), if (row.id == start) focus else null) { change { set(row, it) } } }
                    Rule(1.dp, Theme.row)
                }
            } else {
                Text(stringResource(R.string.page_number, row as Int), Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
            }
        }
        item { Box(Modifier.padding(20.dp)) { BlockButton(stringResource(R.string.done), Modifier.testTag("form-end"), primary = true, onClick = close) } }
    }
    LaunchedEffect(Unit) {
        val index = rows.indexOfFirst { it is FormField && it.id == start }
        if (index < 0) return@LaunchedEffect
        list.scrollToItem(index + 1)
        if ((rows[index] as FormField).kind is Kind.Text) runCatching { focus.requestFocus() }
    }
}

@Composable
private fun FieldRow(field: FormField, value: Value, focus: FocusRequester?, set: (Value) -> Unit) {
    val name = field.title.ifEmpty { stringResource(R.string.nameless_field) }
    val title = if (field.isRequired) "$name *" else name
    val tag = Modifier.testTag("field-$name").then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
    if (field.kind == Kind.Checkbox) return Box(tag) { Toggle(title, !value.isEmpty) { set(Value.On(it)) } }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Text(title, style = Theme.bodyStrong, color = Theme.ink)
        when (val kind = field.kind) {
            is Kind.Text -> {
                val text = (value as Value.Text).text
                val type = { new: String -> set(Value.Text(if (kind.longest != null) new.take(kind.longest) else new)) }
                if (kind.isLong) LongBox(text, type, tag, name) else TextBox(text, type, tag.semantics { contentDescription = name }) {}
                kind.longest?.let { Text(pluralStringResource(R.plurals.of_characters, it, text.length, it), style = Theme.small, color = Theme.muted) }
            }
            is Kind.Radio -> OneOf(kind.options, (value as Value.Chosen).ids, name, tag, set)
            is Kind.Choice -> {
                val ids = (value as Value.Chosen).ids
                if (kind.several) {
                    for (option in kind.options) Toggle(option.name, option.id in ids) { isOn ->
                        set(Value.Chosen(kind.options.map { it.id }.filter { if (it == option.id) isOn else it in ids }))
                    }
                } else {
                    if (kind.options.isNotEmpty()) OneOf(kind.options, ids, name, tag, set)
                    if (kind.canType) TextBox(field.names(ids).firstOrNull().orEmpty(), { set(Value.Chosen(listOf(it).filter(String::isNotEmpty))) }, Modifier.testTag("typed-$name").semantics { contentDescription = name }) {}
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun OneOf(options: List<FormField.Option>, chosen: List<String>, name: String, modifier: Modifier, set: (Value) -> Unit) = Box {
    var isOpen by remember { mutableStateOf(false) }
    val now = chosen.firstOrNull()?.let { id -> options.find { it.id == id }?.name ?: id } ?: stringResource(R.string.choose)
    BlockButton(now, modifier.semantics { contentDescription = "$name, $now" }, R.drawable.ic_down) { isOpen = true }
    DropdownMenu(isOpen, { isOpen = false }, shape = RectangleShape) {
        for (option in options) DropdownMenuItem({ Text(option.name, style = Theme.bodyStrong) }, { set(Value.Chosen(listOf(option.id))); isOpen = false })
        if (chosen.isNotEmpty()) MenuLine(R.string.nothing) { set(Value.Chosen(emptyList())); isOpen = false }
    }
}
