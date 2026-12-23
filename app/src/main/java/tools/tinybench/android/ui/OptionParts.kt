package tools.tinybench.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import tools.tinybench.android.R
import tools.tinybench.android.core.RangeProblem
import tools.tinybench.android.job.ToolJob

/** One line to type in. */
@Composable
fun TextBox(
    text: String, change: (String) -> Unit, modifier: Modifier = Modifier, example: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    isHidden: Boolean = false, end: (@Composable () -> Unit)? = null, hasNext: Boolean = false,
    done: () -> Unit,
) = BasicTextField(
    text, { change(it.replace("\n", "")) }, modifier.fillMaxWidth(),
    textStyle = Theme.body.copy(color = Theme.ink), cursorBrush = SolidColor(Theme.ink), singleLine = true,
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboard, imeAction = if (hasNext) ImeAction.Next else ImeAction.Done),
    keyboardActions = KeyboardActions { done() },
    visualTransformation = if (isHidden) PasswordVisualTransformation() else VisualTransformation.None,
    decorationBox = { field ->
        Row(
            Modifier.background(Theme.surface).border(Theme.rule, Theme.ink).defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp), Alignment.CenterStart) {
                if (text.isEmpty() && example != null) Text(example, style = Theme.body, color = Theme.muted)
                field()
            }
            end?.invoke()
        }
    },

)

/** For typing pages, such as "1-3, 5". */
@Composable
fun PagesField(typed: String, change: (String) -> Unit, outcome: @Composable () -> Unit) =
    TypedField(stringResource(R.string.pages_label), "pages-typed", typed, change, "1-3, 5, 8-10", outcome = outcome)

/** Something to type, with its name above. What comes of it is right below, and stays in view above the keyboard. */
@Composable
fun TypedField(
    label: String, tag: String, typed: String, change: (String) -> Unit, example: String? = null, keyboard: KeyboardType = KeyboardType.Text,
    isHidden: Boolean = false, end: (@Composable () -> Unit)? = null, hasNext: Boolean = false, done: () -> Unit = {}, outcome: @Composable () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    val inView = remember { BringIntoViewRequester() }
    var isTyping by remember { mutableStateOf(false) }
    val bottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(typed, isTyping, bottom) { if (isTyping) inView.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(inView).padding(bottom = 12.dp), Arrangement.spacedBy(6.dp)) {
        // The box itself says it to people who can't see it.
        Text(label, Modifier.clearAndSetSemantics { }, style = Theme.smallStrong, color = Theme.ink)
        TextBox(
            typed, change, Modifier.testTag(tag).semantics { contentDescription = label }.onFocusChanged { isTyping = it.isFocused },
            example, keyboard, isHidden, end, hasNext,
        ) {
            if (hasNext) focus.moveFocus(FocusDirection.Down) else focus.clearFocus()
            done()
        }
        outcome()
    }
}

@Composable
fun Toggle(text: String, isOn: Boolean, change: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = change),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f), style = Theme.bodyStrong, color = Theme.ink)
    Switch(
        isOn, null,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Theme.ink, checkedThumbColor = Theme.background, uncheckedTrackColor = Theme.surface,
            uncheckedThumbColor = Theme.ink, uncheckedBorderColor = Theme.ink,
        ),
    )
}

@Composable
fun Stepper(text: String, value: Int, range: IntRange, step: Int = 1, change: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = Theme.bodyStrong, color = Theme.ink)
    Row(Modifier.background(Theme.surface).border(Theme.rule, Theme.ink)) {
        SymbolButton(R.drawable.ic_remove, R.string.fewer, value > range.first) { change(value - step) }
        SymbolButton(R.drawable.ic_add, R.string.more, value < range.last) { change(value + step) }
    }
}

/** A button that is only a symbol. [name] is for people who can't see it. */
@Composable
fun SymbolButton(@DrawableRes symbol: Int, @StringRes name: Int, enabled: Boolean = true, onClick: () -> Unit) = SymbolButton(symbol, stringResource(name), enabled = enabled, onClick = onClick)

@Composable
fun SymbolButton(@DrawableRes symbol: Int, name: String, modifier: Modifier = Modifier, onClick: () -> Unit) = SymbolButton(symbol, name, modifier, true, onClick)

@Composable
private fun SymbolButton(@DrawableRes symbol: Int, name: String, modifier: Modifier = Modifier, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, modifier, enabled = enabled) {
        Icon(painterResource(symbol), name, tint = if (enabled) Theme.ink else Theme.muted.copy(alpha = 0.5f))
    }

/** What the choices come down to, or what is wrong with them. */
@Composable
fun PlanOutcome(plan: ToolJob.Plan?, words: @Composable (Int) -> String) {
    val (text, isWrong) = when (plan) {
        null -> return
        is ToolJob.Plan.Count -> words(plan.count) to false
        is ToolJob.Plan.Wrong -> when (val problem = plan.problem) {
            RangeProblem.NothingTyped -> stringResource(R.string.type_pages) to false
            is RangeProblem.NotARange -> stringResource(R.string.not_a_range, problem.text) to true
            is RangeProblem.Backwards -> stringResource(R.string.backwards, problem.first, problem.last) to true
            is RangeProblem.NoSuchPage ->
                pluralStringResource(R.plurals.no_such_page, problem.pages, problem.page, plan.file, problem.pages) to true
        }
    }
    Text(text, Modifier.testTag("outcome"), style = Theme.small, color = if (isWrong) Theme.danger else Theme.muted)
}
