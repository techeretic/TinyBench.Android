package tools.tinybench.android.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.BoxShadow
import tools.tinybench.android.core.ColorCode
import tools.tinybench.android.core.ColorGradient
import tools.tinybench.android.core.CssColor
import tools.tinybench.android.core.GradientPreset
import tools.tinybench.android.core.Palette
import tools.tinybench.android.core.ShadowPicture
import tools.tinybench.android.core.ShadowPreset
import tools.tinybench.android.core.data.SvgOptimizer
import tools.tinybench.android.desk.ColorConverter
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.GradientMaker
import tools.tinybench.android.desk.Line
import tools.tinybench.android.desk.OneOf
import tools.tinybench.android.desk.ShadowMaker

private fun solid(color: Int) = Color(color or (0xFF shl 24))
private fun CssColor.shown() = solid(color).copy(alpha = alpha.toFloat())

/** A color to type as CSS has it, or to pick. */
@Composable
fun ColorLine(job: DeskJob, line: Line) {
    val typed = job.answers[line]
    val color = CssColor.read(typed)
    val open = "${line.id}-pick"
    TypedField(stringResource(line.label), line.id, typed, { job.set(line, it) }, line.example, end = {
        val name = stringResource(R.string.pick_a_color, color?.hex ?: "–")
        Box(
            Modifier.padding(4.dp).size(44.dp).testTag(open).background(color?.shown() ?: Theme.sunken).border(Theme.rule, Theme.ink).clickable(role = Role.Button) { job.open = open }.semantics { contentDescription = name },
        )
    })
    if (job.open == open) FullScreen(line.label, { job.open = null }) { ColorMaker((color?.color ?: 0) or (0xFF shl 24)) { job.set(line, ColorCode.hex(it)) } }
}

@Composable
fun ColorBand(color: CssColor) = Box(Modifier.fillMaxWidth().height(120.dp).background(color.shown()).border(Theme.rule, Theme.ink).testTag("color-band").semantics { contentDescription = color.hex })

@Composable
fun TintSteps(job: DeskJob, tints: List<Int>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Label(R.string.tints_shades)
    Text(stringResource(R.string.tints_hint), style = Theme.small, color = Theme.muted)
    Column(Modifier.border(Theme.rule, Theme.ink)) {
        for ((index, tint) in tints.withIndex()) {
            val hex = ColorCode.hex(tint)
            val name = stringResource(R.string.use_color, hex)
            Box(
                Modifier.fillMaxWidth().height(48.dp).background(solid(tint)).clickable(role = Role.Button) { job.set(ColorConverter.color, hex) }.semantics { contentDescription = name }.testTag("tint-$index").padding(horizontal = 14.dp),
                Alignment.CenterStart,
            ) { Text(hex, style = codeStyle, color = solid(Palette.ink(tint))) }
        }
    }
}

@Composable
fun ContrastSample(text: Int, ground: Int) = Column(Modifier.fillMaxWidth().background(solid(ground)).border(Theme.rule, Theme.ink).padding(20.dp).testTag("contrast-sample"), Arrangement.spacedBy(8.dp)) {
    // In the sizes the rule is about: 24 regular, and 16.
    Text(stringResource(R.string.large_sample), style = Theme.body.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold), color = solid(text))
    Text(stringResource(R.string.normal_sample), style = Theme.body.copy(fontSize = 16.sp), color = solid(text))
}

@Composable
fun PaletteView(job: DeskJob, palette: Palette) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Label(R.string.palette_title)
    Column(Modifier.border(Theme.rule, Theme.ink)) { palette.colors.forEachIndexed { index, color -> CopiedColor(job, color, ColorCode.hex(color), "palette-$index") } }
    Label(R.string.shades_title)
    Text(stringResource(R.string.shades_hint), style = Theme.small, color = Theme.muted)
    for ((index, scale) in palette.scales.withIndex()) {
        val open = "scale-$index"
        val name = stringResource(R.string.shades_of, scale.name)
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { job.open = open }.semantics(mergeDescendants = true) { contentDescription = name }.testTag(open), Arrangement.spacedBy(6.dp)) {
            Text(scale.name, style = Theme.smallStrong, color = Theme.ink)
            Row(Modifier.fillMaxWidth().height(48.dp).border(Theme.rule, Theme.ink)) { for (color in scale.colors) Box(Modifier.weight(1f).fillMaxSize().background(solid(color))) }
        }
        if (job.open == open) FullScreen(R.string.shades_title, { job.open = null }) {
            LazyColumn(Modifier.weight(1f)) { items(Palette.STEPS.zip(scale.colors)) { (step, color) -> CopiedColor(job, color, "${scale.name} $step · ${ColorCode.hex(color)}", "step-$step") } }
        }
    }
}

/** A color with a button that copies it. */
@Composable
private fun CopiedColor(job: DeskJob, color: Int, words: String, tag: String) = Row(Modifier.fillMaxWidth().background(solid(color)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(words, Modifier.weight(1f), style = codeStyle.copy(fontWeight = FontWeight.Bold), color = solid(Palette.ink(color)))
    // On a ground of its own, as its sign has the app's color.
    Box(Modifier.background(Theme.surface).border(1.dp, Theme.ink)) { CopyButton(job, ColorCode.hex(color), "copy-$tag", isShort = true) { ColorCode.hex(color) } }
}

/** Which of some things in a row is open. */
@Composable
private fun Several(count: Int, chosen: Int, tag: String, choose: (Int) -> Unit, name: @Composable (Int) -> String, face: @Composable (Int) -> Unit) = Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(6.dp)) {
    for (index in 0 until count) {
        val says = name(index)
        val isChosen = index == chosen
        Box(
            Modifier.weight(1f, fill = false).size(48.dp).border(if (isChosen) 4.dp else Theme.rule, Theme.ink).padding(if (isChosen) 6.dp else Theme.rule).testTag("$tag-$index")
                .selectable(isChosen, role = Role.RadioButton) { choose(index) }.semantics { contentDescription = says }, Alignment.Center,
        ) { face(index) }
    }
}

/** The gradient, and its colors with where they are. A finger moves them along the bar. */
@Composable
fun GradientEditor(job: DeskJob) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val gradient = GradientMaker.gradient(job.answers)
    val stops = job.answers[GradientMaker.Stops]
    fun set(new: OneOf<Pair<Int, Int>>) = job.set(GradientMaker.Stops, new)
    val says = stringResource(R.string.gradient_preview)
    Box(Modifier.fillMaxWidth().height(200.dp).border(Theme.rule, Theme.ink).padding(Theme.rule).drawBehind { drawRect(ShaderBrush(gradient.shader(size.width, size.height))) }.testTag("gradient").semantics { contentDescription = says })
    val now by rememberUpdatedState(stops)
    Box(
        Modifier.fillMaxWidth().height(48.dp).testTag("stops-bar").pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun place(x: Float) = (x / size.width * 100).roundToInt().coerceIn(0, 100)
                val at = place(down.position.x)
                val nearest = now.all.indices.minBy { abs(now.all[it].second - at) }
                if (abs(now.all[nearest].second - at) > 10) return@awaitEachGesture
                set(now.copy(chosen = nearest))
                while (true) {
                    val finger = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                    if (!finger.pressed) break
                    set(OneOf(now.all, nearest).changed(now.all[nearest].first to place(finger.position.x)))
                    finger.consume()
                }
            }
        }.drawBehind {
            val line = Theme.rule.toPx()
            drawRect(ShaderBrush(ColorGradient(ColorGradient.Kind.LINEAR, 90, stops.all).shader(size.width, size.height)))
            for ((index, stop) in stops.all.withIndex().sortedBy { it.index == stops.chosen }) {
                val wide = (if (index == stops.chosen) 18.dp else 12.dp).toPx()
                val left = (stop.second / 100f * size.width - wide / 2).coerceIn(0f, size.width - wide)
                // Black around white, so it can be seen on every color.
                drawRect(Color.Black, androidx.compose.ui.geometry.Offset(left, 0f), androidx.compose.ui.geometry.Size(wide, size.height))
                drawRect(Color.White, androidx.compose.ui.geometry.Offset(left + line, line), androidx.compose.ui.geometry.Size(wide - 2 * line, size.height - 2 * line))
                drawRect(solid(stop.first), androidx.compose.ui.geometry.Offset(left + 2 * line, 2 * line), androidx.compose.ui.geometry.Size(wide - 4 * line, size.height - 4 * line))
            }
        },
    )
    Label(R.string.color_stops)
    Several(stops.all.size, stops.chosen, "stop", { set(stops.copy(chosen = it)) }, { stringResource(R.string.stop_at, it + 1, ColorCode.hex(stops.all[it].first), stops.all[it].second) }) { Box(Modifier.fillMaxSize().background(solid(stops.all[it].first))) }
    ColorRow(R.string.stop_color, "stop-color", stops.current.first or (0xFF shl 24)) { set(stops.changed((it and 0xFFFFFF) to stops.current.second)) }
    AmountRow(stringResource(R.string.stop_place), "${stops.current.second}%", "stop-place", stops.current.second, 0..100) { set(stops.changed(stops.current.first to it)) }
    Pair(
        { BlockButton(stringResource(R.string.add_stop), it.testTag("add-stop"), R.drawable.ic_add, enabled = stops.all.size < ColorGradient.MOST_STOPS) { set(OneOf(gradient.withAnother().stops, stops.all.size)) } },
        { BlockButton(stringResource(R.string.remove_stop), it.testTag("remove-stop"), R.drawable.ic_remove, enabled = stops.all.size > 2) { set(stops.without()) } },
    )
    BlockButton(stringResource(R.string.reverse_stops), Modifier.testTag("reverse"), R.drawable.ic_swap) { job.change(GradientMaker::reversed) }
    Text(stringResource(R.string.start_with), style = Theme.smallStrong, color = Theme.ink)
    GradientChoice(GradientPreset.entries.find { it.gradient == gradient }) { job.change(GradientMaker.start(it)) }
}

@Composable
fun ShadowEditor(job: DeskJob) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val layers = job.answers[ShadowMaker.Layers]
    val ground = job.answers[ShadowMaker.ground]; val box = job.answers[ShadowMaker.box]; val radius = job.answers[ShadowMaker.radius]
    fun set(new: OneOf<BoxShadow>) = job.set(ShadowMaker.Layers, new)
    fun change(new: BoxShadow) = set(layers.changed(new))
    val says = stringResource(R.string.shadow_preview)
    val density = LocalDensity.current.density
    val picture by produceState<Bitmap?>(null, layers.all, ground, box, radius, density) { value = withContext(Dispatchers.Default) { ShadowPicture.draw(layers.all, ground, box, radius, minOf(density, 2f)) } }
    Box(Modifier.fillMaxWidth().background(Color(ground)).border(Theme.rule, Theme.ink), Alignment.Center) {
        Box(Modifier.size(ShadowPicture.WIDTH.dp, ShadowPicture.HEIGHT.dp).padding(Theme.rule)) { picture?.let { Image(it.asImageBitmap(), says, Modifier.fillMaxSize().testTag("shadow")) } }
    }
    val preset = ShadowPreset.entries.find { it.layers == layers.all }
    val choose = { it: ShadowPreset? -> set(OneOf(it!!.layers)) }
    // Seven don't fit next to each other, so they are two rows that touch.
    Column(verticalArrangement = Arrangement.spacedBy(-Theme.rule)) {
        Choices(stringResource(R.string.start_with), ShadowPreset.entries.take(4), preset, { stringResource(it!!.title) }, choose)
        Choices("", ShadowPreset.entries.drop(4), preset, { stringResource(it!!.title) }, choose)
    }
    Label(R.string.shadow_layers)
    Several(layers.all.size, layers.chosen, "layer", { set(layers.copy(chosen = it)) }, { stringResource(R.string.layer_number, it + 1) }) { Text("${it + 1}", style = Theme.bodyStrong, color = Theme.ink) }
    val now = layers.current
    Pair(
        { BlockButton(stringResource(R.string.add_layer), it.testTag("add-layer"), R.drawable.ic_add, enabled = layers.all.size < BoxShadow.MOST_LAYERS) { set(OneOf(layers.all + now.copy(y = (now.y * 2).coerceIn(-50, 80), blur = (now.blur * 2).coerceAtMost(120)), layers.all.size)) } },
        { BlockButton(stringResource(R.string.remove_layer), it.testTag("remove-layer"), R.drawable.ic_remove, enabled = layers.all.size > 1) { set(layers.without()) } },
    )
    AmountRow(stringResource(R.string.shadow_x), "${now.x} px", "shadow-x", now.x, -50..50) { change(now.copy(x = it)) }
    AmountRow(stringResource(R.string.shadow_y), "${now.y} px", "shadow-y", now.y, -50..80) { change(now.copy(y = it)) }
    AmountRow(stringResource(R.string.shadow_blur), "${now.blur} px", "shadow-blur", now.blur, 0..120) { change(now.copy(blur = it)) }
    AmountRow(stringResource(R.string.shadow_spread), "${now.spread} px", "shadow-spread", now.spread, -40..40) { change(now.copy(spread = it)) }
    val strength = (now.strength * 100).roundToInt()
    AmountRow(stringResource(R.string.opacity), "$strength%", "shadow-strength", strength, 0..100) { change(now.copy(strength = it / 100.0)) }
    ColorRow(R.string.shadow_color, "shadow-color", now.color or (0xFF shl 24)) { change(now.copy(color = it and 0xFFFFFF)) }
    Box(Modifier.testTag("shadow-inside")) { Toggle(stringResource(R.string.shadow_inside), now.isInset) { change(now.copy(isInset = it)) } }
}

/** Both drawings, as a browser shows them. */
@Composable
fun SvgPreview(before: String, after: String) {
    if (WebView.getCurrentWebViewPackage() == null) { Text(stringResource(R.string.no_svg_preview), style = Theme.small, color = Theme.muted); return }
    Pair({ SvgPicture(before, stringResource(R.string.svg_before), it) }, { SvgPicture(after, stringResource(R.string.svg_after), it) })
}

/** As a picture in a page: there, an SVG can't run scripts or ask for other files. The app has no internet access in any case. */
@Composable
private fun SvgPicture(svg: String, name: String, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(6.dp)) {
    val page = remember(svg) { "<style>html,body{margin:0;height:100%;background:#fff}img{width:100%;height:100%;object-fit:contain}</style><img src=\"${SvgOptimizer.base64Address(svg)}\">" }
    AndroidView(
        { context ->
            StillPage(context).apply {
                // Without this, the page thinks that it has no height.
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                // Drawn like everything else. On a layer of its own, it can cover the rest of the page.
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                settings.javaScriptEnabled = false; settings.blockNetworkLoads = true; settings.allowFileAccess = false; isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            }
        },
        Modifier.fillMaxWidth().height(160.dp).border(Theme.rule, Theme.ink).padding(Theme.rule).clipToBounds().semantics { contentDescription = name }.testTag("svg-$name"),
        onRelease = WebView::destroy,
        update = { if (it.tag != page) { it.tag = page; it.loadDataWithBaseURL(null, page, "text/html", "utf-8", null) } },
    )
    Text(name, style = Theme.smallStrong, color = Theme.muted)
}

/** Moves with the screen, as it is only something to look at. */
private class StillPage(context: Context) : WebView(context) {
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = false
}
