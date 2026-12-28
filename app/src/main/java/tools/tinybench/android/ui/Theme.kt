package tools.tinybench.android.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import tools.tinybench.android.R
import tools.tinybench.android.generated.TokenPair
import tools.tinybench.android.generated.Tokens

/** The site's look (Swiss Blocks): ink for actions, colour for identity, square corners, ruled lines. */
object Theme {
    val background @Composable @ReadOnlyComposable get() = color(Tokens.background)
    val surface @Composable @ReadOnlyComposable get() = color(Tokens.surface)
    val sunken @Composable @ReadOnlyComposable get() = color(Tokens.sunken)
    val ink @Composable @ReadOnlyComposable get() = color(Tokens.ink)
    val muted @Composable @ReadOnlyComposable get() = color(Tokens.muted)
    val row @Composable @ReadOnlyComposable get() = color(Tokens.row)
    val brand @Composable @ReadOnlyComposable get() = color(Tokens.brand)
    val success @Composable @ReadOnlyComposable get() = color(Tokens.success)
    val danger @Composable @ReadOnlyComposable get() = color(Tokens.danger)

    /** Lines: 2dp for structure and controls, 1 for rows. */
    val rule = 2.dp
    val readableWidth = 720.dp

    @Composable @ReadOnlyComposable fun fill(category: String) = color(Tokens.categories.getValue(category).fill)
    @Composable @ReadOnlyComposable fun fillInk(category: String) = color(Tokens.categories.getValue(category).ink)

    @Composable @ReadOnlyComposable
    private fun color(pair: TokenPair) = Color(if (isSystemInDarkTheme()) pair.dark else pair.light)

    private val inter = FontFamily(
        Font(R.font.inter_regular), Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold),
    )
    private val grotesk = FontFamily(Font(R.font.spacegrotesk_bold, FontWeight.Bold))

    fun display(size: Int, tracking: Double = -0.03) = TextStyle(
        fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = size.sp, letterSpacing = tracking.em, lineHeight = 1.em,
    )
    val body = TextStyle(fontFamily = inter, fontSize = 16.sp, lineHeight = 22.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    val action = body.copy(fontWeight = FontWeight.Bold)
    val small = TextStyle(fontFamily = inter, fontSize = 13.sp, lineHeight = 18.sp)
    val smallStrong = small.copy(fontWeight = FontWeight.SemiBold)
    val eyebrow = small.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
}

/** The system's own parts (bars, dialogs) in the site's colours. */
@Composable
fun TinyBenchTheme(content: @Composable () -> Unit) {
    val base = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        base.copy(
            primary = Theme.ink, onPrimary = Theme.background, background = Theme.background, onBackground = Theme.ink,
            surface = Theme.background, onSurface = Theme.ink, onSurfaceVariant = Theme.muted,
            surfaceContainer = Theme.background, surfaceContainerHigh = Theme.surface,
            secondary = Theme.ink, secondaryContainer = Theme.ink, onSecondaryContainer = Theme.background,
        ),
        content = content,
    )
}

/** The text is at one of the largest sizes, where things stack instead of sitting side by side. */
val isLargeText: Boolean @Composable @ReadOnlyComposable get() = LocalConfiguration.current.fontScale >= 1.5f

@Composable
fun Rule(thickness: Dp = Theme.rule, color: Color = Theme.ink) = Box(Modifier.fillMaxWidth().height(thickness).background(color))

@Composable
fun Wordmark() = Text(stringResource(R.string.app_name), style = Theme.display(22), color = Theme.ink)

/** Gets smaller if its longest word would not fit: some languages have very long ones. */
@Composable
fun Headline(text: String, modifier: Modifier = Modifier, size: Int = 50, color: Color = Theme.ink, spacing: Double = -0.045) = BoxWithConstraints(modifier) {
    val style = Theme.display(size, spacing)
    val measurer = rememberTextMeasurer()
    val widest = remember(text, style, measurer) { text.split(' ', '\n').maxOf { measurer.measure(it, style, softWrap = false).size.width } }
    val fits = if (widest > constraints.maxWidth) constraints.maxWidth * 0.98f / widest else 1f
    Text(text, Modifier.semantics { heading() }, style = style.smaller(fits), color = color)
}

/** In real sizes: Android makes small letters larger than big ones when people ask for large text. */
@Composable
private fun TextStyle.smaller(by: Float) = with(LocalDensity.current) { copy(fontSize = (fontSize.toPx() * by).toSp()) }

/** Text that gets a little smaller if a word would be broken in the middle. */
@Composable
fun WordText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) {
    var fits by remember(text, style) { mutableFloatStateOf(1f) }
    Text(text, modifier, style = style.copy(fontSize = style.fontSize * fits), color = color, textAlign = align, onTextLayout = { made ->
        val isBroken = (0 until made.lineCount - 1).any { line -> made.getLineEnd(line).let { it in 1 until text.length && text[it - 1].isLetter() && text[it].isLetter() } }
        if (isBroken && fits > 0.65f) fits *= 0.94f
    })
}

@Composable
fun SymbolText(text: String, @DrawableRes symbol: Int?, color: Color, style: TextStyle = Theme.action) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (symbol != null) Icon(painterResource(symbol), null, tint = color)
        WordText(text, style, color)
    }

/** Square button: filled for the main action, outlined for the rest. */
@Composable
fun BlockButton(
    text: String, modifier: Modifier = Modifier, @DrawableRes symbol: Int? = null, primary: Boolean = false,
    enabled: Boolean = true, onClick: () -> Unit,
) = BlockButton({ SymbolText(text, symbol, if (primary) Theme.background else Theme.ink) }, modifier, onClick, primary, enabled)

@Composable
fun BlockButton(content: @Composable () -> Unit, modifier: Modifier = Modifier, onClick: () -> Unit, primary: Boolean = false, enabled: Boolean = true) = Box(
    modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f).defaultMinSize(minHeight = 52.dp)
        .background(if (primary) Theme.ink else Theme.surface).border(Theme.rule, Theme.ink)
        .clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    contentAlignment = Alignment.Center,
) { content() }

/** Side by side, or stacked once the text is at one of the largest sizes. */
@Composable
fun Pair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (isLargeText) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { first(Modifier); second(Modifier) }
    } else {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            first(Modifier.weight(1f).fillMaxHeight()); second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** A row of square choices, one filled in. */
@Composable
fun <T> Choices(title: String, values: List<T>, selected: T, name: @Composable (T) -> String, choose: (T) -> Unit) = BoxWithConstraints {
    // Words are longer in some languages. The letters get a little smaller for them, or the choices go below each other.
    val names = values.map { name(it) }
    val measurer = rememberTextMeasurer()
    val widest = remember(names, measurer) { names.flatMap { it.split(' ', '\n') }.maxOfOrNull { measurer.measure(it, Theme.smallStrong, softWrap = false).size.width } ?: 0 }
    val room = constraints.maxWidth / values.size.coerceAtLeast(1) - with(LocalDensity.current) { 10.dp.toPx() }
    val fits = if (widest > room) room * 0.98f / widest else 1f
    val isStacked = isLargeText || fits < 0.8f
    val style = if (isStacked) Theme.smallStrong else Theme.smallStrong.smaller(fits)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title.isNotEmpty()) Text(title, Modifier.semantics { heading() }, style = Theme.smallStrong, color = Theme.ink)
        val choice: @Composable (Int, Modifier) -> Unit = { index, modifier ->
            val isChosen = values[index] == selected
            Box(
                modifier.defaultMinSize(minHeight = 48.dp).background(if (isChosen) Theme.ink else Theme.surface)
                    .border(Theme.rule, Theme.ink).selectable(isChosen, role = Role.RadioButton) { choose(values[index]) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) { Text(names[index], style = style, textAlign = TextAlign.Center, color = if (isChosen) Theme.background else Theme.ink) }
        }
        if (isStacked) {
            Column(Modifier.selectableGroup(), Arrangement.spacedBy(-Theme.rule)) { values.indices.forEach { choice(it, Modifier.fillMaxWidth()) } }
        } else {
            Row(Modifier.height(IntrinsicSize.Min).selectableGroup(), Arrangement.spacedBy(-Theme.rule)) {
                values.indices.forEach { choice(it, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}
