package tools.tinybench.android.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.PickVisualMediaRequest
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.AppModel
import tools.tinybench.android.BuildConfig
import tools.tinybench.android.core.Workspace
import tools.tinybench.android.job.ToolCategory
import tools.tinybench.android.job.ToolKind
import tools.tinybench.android.Place
import tools.tinybench.android.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Root(model: AppModel) {
    val job = model.job
    val desk = model.desk
    if (job != null) {
        BackHandler { model.closeJob() }
        key(job) { ToolScreen(job, back = model::closeJob, startOver = { model.open(job.kind) }, use = { model.use(job, it) }) }
    } else if (desk != null) {
        BackHandler { model.closeJob() }
        LaunchedEffect(desk.handOver) { if (desk.handOver != null) model.redact(desk) }
        key(desk) { DeskScreen(desk, back = model::closeJob, startOver = { if (desk.isKeeping) desk.startOver() else model.open(desk.kind) }, use = { kind, text -> model.open(kind, text = text) }) }
    } else {
        BackHandler(model.place != Place.TOOLS) { model.place = Place.TOOLS }
        Scaffold(
            containerColor = Theme.background,
            bottomBar = {
                Column {
                    Rule()
                    NavigationBar(containerColor = Theme.background) {
                        for ((place, name, symbol) in TABS) {
                            NavigationBarItem(
                                selected = model.place == place, onClick = { model.place = place },
                                icon = { Icon(painterResource(symbol), null) },
                                label = { WordText(stringResource(name), Theme.smallStrong, LocalContentColor.current) },
                            )
                        }
                    }
                }
            },
        ) { inside ->
            Box(Modifier.padding(inside).fillMaxSize(), Alignment.TopCenter) {
                when (model.place) {
                    Place.TOOLS -> ToolsPage(model.unfolded, { model.unfolded = if (it in model.unfolded) model.unfolded - it else model.unfolded + it }) { model.open(it) }
                    Place.GALLERY -> GalleryPage(model.galleryView) { model.picked = it }
                    Place.FILES -> FilesPage { model.picked = it }
                    Place.SETTINGS -> SettingsPage()
                }
            }
        }
    }
    if (model.picked.isNotEmpty() || model.pickedText.isNotEmpty()) {
        ModalBottomSheet({ model.picked = emptyList(); model.pickedText = "" }, shape = RectangleShape, containerColor = Theme.background) {
            ToolChooser(model.picked) { model.open(it, model.picked, model.pickedText) }
        }
    }
}

private val TABS = listOf(
    Triple(Place.TOOLS, R.string.tab_tools, R.drawable.ic_tools),
    Triple(Place.GALLERY, R.string.gallery, R.drawable.ic_gallery),
    Triple(Place.FILES, R.string.tab_files, R.drawable.ic_folder),
    Triple(Place.SETTINGS, R.string.tab_settings, R.drawable.ic_settings),
)

@Composable
private fun Page(content: @Composable ColumnScope.(isWide: Boolean) -> Unit) = BoxWithConstraints(contentAlignment = Alignment.TopCenter) {
    val isWide = maxWidth >= 600.dp
    Column(
        Modifier.verticalScroll(rememberScrollState()).widthIn(max = 1100.dp).fillMaxWidth()
            .padding(horizontal = if (isWide) 32.dp else 20.dp).padding(top = 14.dp, bottom = 24.dp),
    ) { content(isWide) }
}

/** Tiles always fill a whole block: when they don't divide evenly, the first rows have fewer, wider ones. */
fun <T> tileRows(tiles: List<T>, columns: Int): List<List<T>> {
    val rows = mutableListOf<List<T>>()
    var left = tiles
    while (left.isNotEmpty()) {
        val size = left.size / ((left.size + columns - 1) / columns)
        rows += left.take(size)
        left = left.drop(size)
    }
    return rows
}

/** One block per group of tools, so that all of them fit on the screen. A tap unfolds one. */
@Composable
private fun ToolsPage(unfolded: Set<ToolCategory>, fold: (ToolCategory) -> Unit, open: (ToolKind) -> Unit) = Page { isWide ->
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Wordmark()
            Headline(stringResource(R.string.your_toolbox), size = if (isWide) 60 else 50)
            val count = ToolKind.entries.size
            Text(pluralStringResource(R.plurals.tools_here, count, count), style = Theme.body, color = Theme.muted)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (category in ToolCategory.shown) ToolBlock(category, category in unfolded, isWide, { fold(category) }, open)
        }
    }
}

@Composable
private fun ToolBlock(category: ToolCategory, isOpen: Boolean, isWide: Boolean, fold: () -> Unit, open: (ToolKind) -> Unit) {
    val ink = Theme.fillInk(category.id)
    val tools = category.tools
    val state = stringResource(if (isOpen) R.string.unfolded else R.string.folded)
    Column(Modifier.fillMaxWidth().background(Theme.fill(category.id))) {
        Column(
            Modifier.testTag("group-${category.id}").fillMaxWidth()
                .clickable(onClickLabel = stringResource(if (isOpen) R.string.hide_tools else R.string.show_tools), role = Role.Button, onClick = fold)
                .semantics { stateDescription = state }.padding(16.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Headline(stringResource(category.title), Modifier.weight(1f), 32, ink, -0.03)
                Text(pluralStringResource(R.plurals.tools, tools.size, tools.size), style = Theme.smallStrong, color = ink)
                Icon(painterResource(if (isOpen) R.drawable.ic_up else R.drawable.ic_down), null, tint = ink)
            }
            if (!isOpen) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (kind in tools.take(MOST_SYMBOLS)) Icon(painterResource(kind.tool.icon), null, tint = ink)
                }
                Text(stringResource(category.summary), style = Theme.smallStrong, color = ink)
            }
        }
        AnimatedVisibility(isOpen) {
            // The lines of tiles next to each other are drawn over each other.
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(-Theme.rule)) {
                for (row in tileRows(tools, if (isLargeText) 1 else if (isWide) 3 else 2)) {
                    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(-Theme.rule)) {
                        for (kind in row) ToolTile(kind, isWide, Modifier.weight(1f).fillMaxHeight()) { open(kind) }
                    }
                }
            }
        }
    }
}

/** Between two letters, as in "PDF-Seiten". */
private val HYPHEN = Regex("(?<=\\p{L})-(?=\\p{L})")

/** As many as fit next to each other on a small phone. */
private const val MOST_SYMBOLS = 8

@Composable
private fun ToolTile(kind: ToolKind, isWide: Boolean, modifier: Modifier, open: () -> Unit) {
    val ink = Theme.fillInk(kind.category)
    Row(
        modifier.testTag("tool-${kind.slug}").defaultMinSize(minHeight = 58.dp).border(Theme.rule, ink)
            .clickable(role = Role.Button, onClick = open).padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        Icon(painterResource(kind.tool.icon), null, tint = ink)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Android doesn't go on in a new line after a hyphen by itself.
            WordText(kind.name(LocalResources.current).replace(HYPHEN, "-\u200B"), Theme.display(17, -0.02), ink, align = TextAlign.Start)
            if (isWide) Text(stringResource(kind.tagline), style = Theme.smallStrong, color = ink)
        }
    }
}

/** The other way in: choose files first, then see which tools take them. */
@Composable
private fun FilesPage(picked: (List<Uri>) -> Unit) = Page { isWide ->
    val pickers = rememberPickers(listOf("image/*", ToolKind.PDF, "text/*"), picked = picked)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val title = stringResource(R.string.start_with_a_file)
            Headline(if (isWide) title.replace('\n', ' ') else title, size = if (isWide) 60 else 50)
            Text(stringResource(R.string.choose_first), style = Theme.body, color = Theme.muted)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FileBlock(R.string.files, R.string.files_detail, R.drawable.ic_folder, Theme.fill("pdf"), Theme.fillInk("pdf"), pickers.files)
            FileBlock(
                R.string.photos_title, R.string.photos_detail, R.drawable.ic_photo, Theme.fill("images"), Theme.fillInk("images"),
                pickers.photos,
            )
        }
    }
}

@Composable
private fun FileBlock(@StringRes title: Int, @StringRes detail: Int, @DrawableRes symbol: Int, fill: Color, ink: Color, open: () -> Unit) =
    Column(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).defaultMinSize(minHeight = 140.dp).background(fill)
            .clickable(role = Role.Button, onClick = open).padding(16.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(symbol), null, Modifier.size(28.dp), ink)
        Spacer(Modifier.weight(1f).defaultMinSize(minHeight = 8.dp))
        Text(stringResource(title), style = Theme.display(32), color = ink)
        Text(stringResource(detail), style = Theme.smallStrong, color = ink)
    }

class Pickers(val photos: () -> Unit, val files: () -> Unit, val gallery: () -> Unit)

/** Android's own pickers. The app only gets what someone picks, so it needs no permission. */
@Composable
fun rememberPickers(types: List<String>, one: Boolean = false, picked: (List<Uri>) -> Unit): Pickers {
    val photos = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { if (it.isNotEmpty()) picked(it) }
    val photo = rememberLauncherForActivityResult(PickVisualMedia()) { if (it != null) picked(listOf(it)) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) picked(it) }
    val file = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) picked(listOf(it)) }
    var showsGallery by rememberSaveable { mutableStateOf(false) }
    if (showsGallery) GallerySheet(one, { showsGallery = false }) { showsGallery = false; picked(it) }
    return Pickers({ (if (one) photo else photos).launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, { (if (one) file else files).launch(types.toTypedArray()) }, { showsGallery = true })
}

/** The three places a photo can come from. */
@Composable
fun PhotoSources(pickers: Pickers, enabled: Boolean = true, files: String = "add-files") = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Pair(
        { BlockButton(stringResource(R.string.photos_title), it.testTag("add-photos"), R.drawable.ic_photo, enabled = enabled, onClick = pickers.photos) },
        { BlockButton(stringResource(R.string.files), it.testTag(files), R.drawable.ic_folder, enabled = enabled, onClick = pickers.files) },
    )
    BlockButton(stringResource(R.string.gallery), Modifier.testTag("add-gallery"), R.drawable.ic_gallery, enabled = enabled, onClick = pickers.gallery)
}

/** "What do you want to do?" with the files someone picked or shared. Without any it is a text. */
@Composable
private fun ToolChooser(files: List<Uri>, choose: (ToolKind) -> Unit) = Column(Modifier.verticalScroll(rememberScrollState())) {
    val context = LocalContext.current
    val count = files.size
    // Null while the apps that own the files are being asked.
    val kinds by produceState<List<ToolKind>?>(null, files) {
        value = withContext(Dispatchers.IO) { ToolKind.fitting(if (files.isEmpty()) listOf("text/plain") else files.map { Workspace.typeOf(context, it) }) }
    }
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(8.dp)) {
        Headline(stringResource(R.string.whats_next), size = 40)
        Text(if (count == 0) stringResource(R.string.text_ready) else pluralStringResource(R.plurals.files_ready, count, count), style = Theme.body, color = Theme.muted)
    }
    Rule()
    if (kinds?.isEmpty() == true) {
        Text(
            stringResource(R.string.no_tool), Modifier.testTag("no-tool").padding(20.dp).navigationBarsPadding(),
            style = Theme.body, color = Theme.ink,
        )
    }
    for (kind in kinds.orEmpty()) {
        Row(
            Modifier.testTag("choose-${kind.slug}").fillMaxWidth().clickable(role = Role.Button) { choose(kind) }
                .padding(horizontal = 20.dp, vertical = 10.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp).background(Theme.fill(kind.category)), Alignment.Center) {
                Icon(painterResource(kind.tool.icon), null, tint = Theme.fillInk(kind.category))
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(kind.name(LocalResources.current), style = Theme.bodyStrong, color = Theme.ink)
                Text(stringResource(kind.summary), style = Theme.small, color = Theme.muted)
            }
            Icon(painterResource(R.drawable.ic_next), null, tint = Theme.ink)
        }
        Rule(1.dp, Theme.row)
    }
}

@Composable
private fun SettingsPage() = Column(Modifier.widthIn(max = Theme.readableWidth).verticalScroll(rememberScrollState())) {
    Headline(stringResource(R.string.tab_settings), Modifier.padding(20.dp), 52)
    SectionLabel(R.string.your_files)
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.promise_long), style = Theme.body, color = Theme.ink)
        Text(stringResource(R.string.promise_copies), style = Theme.body, color = Theme.ink)
    }
    PrivacyPolicyRow()
    SectionLabel(R.string.app_language)
    LanguageRow()
    SectionLabel(R.string.models)
    SavedModels()
    SectionLabel(R.string.fonts)
    License("Inter", R.raw.inter_license)
    License("Space Grotesk", R.raw.spacegrotesk_license)
    SectionLabel(R.string.libraries)
    License("PdfBox-Android", R.raw.pdfbox_license)
    License("Bouncy Castle", R.raw.bouncycastle_license)
    License("Tesseract", R.raw.tesseract_license)
    License("Leptonica", R.raw.leptonica_license)
    License("ONNX Runtime", R.raw.onnxruntime_license)
    License("U2-Net", R.raw.u2net_license)
    Text(
        stringResource(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), Modifier.padding(20.dp),
        style = Theme.small, color = Theme.muted,
    )
}

/** Google Play wants the policy to be reachable in the app too. The app has no internet, so the browser opens it. */
private const val PRIVACY_POLICY = "https://tinybench.tools/privacy/android/"

@Composable
private fun PrivacyPolicyRow() {
    val browser = LocalUriHandler.current
    var hasNoBrowser by rememberSaveable { mutableStateOf(false) }
    LinkRow(
        "privacy-policy", stringResource(R.string.privacy_policy),
        if (hasNoBrowser) stringResource(R.string.privacy_policy_no_browser, PRIVACY_POLICY) else stringResource(R.string.privacy_policy_detail),
    ) { try { browser.openUri(PRIVACY_POLICY) } catch (_: IllegalArgumentException) { hasNoBrowser = true } }
}

/** A row that leads out of the app. */
@Composable
private fun LinkRow(tag: String, title: String, detail: String, open: () -> Unit) = Row(
    Modifier.testTag(tag).fillMaxWidth().clickable(role = Role.Button, onClick = open).padding(20.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Text(title, style = Theme.bodyStrong, color = Theme.ink)
        Text(detail, style = Theme.small, color = Theme.muted)
    }
    Icon(painterResource(R.drawable.ic_next), null, tint = Theme.ink)
}

/** Android 13 and newer have a page where people choose the language of an app. Before that, it is the language of the device. */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 33) {
        Text(stringResource(R.string.language_of_device), Modifier.padding(20.dp), style = Theme.body, color = Theme.ink)
        return
    }
    LinkRow("language", stringResource(R.string.language_name), stringResource(R.string.language_detail)) {
        try {
            context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, "package:${context.packageName}".toUri()))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
        }
    }
}

@Composable
fun SectionLabel(@StringRes text: Int) = Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
    Text(
        stringResource(text).uppercase(), Modifier.padding(horizontal = 20.dp).semantics { heading() },
        style = Theme.eyebrow, color = Theme.ink,
    )
    Rule()
}

@Composable
private fun License(name: String, file: Int) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val resources = LocalResources.current
    Text(
        name, Modifier.fillMaxWidth().clickable(role = Role.Button) { isOpen = !isOpen }.padding(horizontal = 20.dp, vertical = 14.dp),
        style = Theme.bodyStrong, color = Theme.ink,
    )
    if (isOpen) {
        val text = remember(file) {
            resources.openRawResource(file).bufferedReader().use { it.readText() }
        }
        Text(text, Modifier.padding(horizontal = 20.dp), style = Theme.small, color = Theme.ink)
    }
}
