package tools.tinybench.android.ui

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.job.Exporting
import tools.tinybench.android.job.Shrink
import tools.tinybench.android.job.SplitBy
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind
import tools.tinybench.android.job.ToolOptions
import tools.tinybench.android.job.Turn
import tools.tinybench.android.job.Turning
import tools.tinybench.android.job.ViewedFile

/** One tool: its files and options, then the result. */
@Composable
fun ToolScreen(job: ToolJob, back: () -> Unit, startOver: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Theme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton(back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = Theme.ink) }
            if (job.items.isNotEmpty()) {
                TextButton(startOver, shape = RectangleShape) {
                    SymbolText(stringResource(R.string.start_over), R.drawable.ic_again, Theme.ink)
                }
            }
        }
        if (job.isFinished) {
            BackHandler { job.editAgain() }
            Result(job) { job.viewing = it }
        } else if (job.arrangement != null) {
            PageOrganizer(job) { job.viewing = it }
        } else {
            Editor(job) { job.viewing = it }
        }
    }
    job.viewing?.let { file ->
        BackHandler { job.viewing = null }
        FileViewer(file) { job.viewing = null }
    }
    job.problem?.let { problem ->
        AlertDialog(
            { job.problem = null }, shape = RectangleShape,
            confirmButton = { TextButton({ job.problem = null }) { Text(stringResource(R.string.ok), style = Theme.action) } },
            text = {
                val missed = problem.missed
                val text = if (missed > 0) pluralStringResource(R.plurals.some_missed, missed, missed) else stringResource(problem.text)
                Text(text, Modifier.testTag("problem"), style = Theme.body, color = Theme.ink)
            },
        )
    }
}

/** The coloured heading of a tool. */
@Composable
fun ToolBand(kind: ToolKind, count: Int, pages: Int = 0) = Column(Modifier.background(Theme.fill(kind.category))) {
    val ink = Theme.fillInk(kind.category)
    val detail: @Composable () -> Unit = {
        if (count > 0) {
            Column(horizontalAlignment = if (isLargeText) Alignment.Start else Alignment.End) {
                val files = if (kind.takesPdfs) R.plurals.files else R.plurals.photos
                Text(pluralStringResource(files, count, count), style = Theme.bodyStrong, color = ink)
                if (pages > 0) Text(pluralStringResource(R.plurals.pages, pages, pages), style = Theme.bodyStrong, color = ink)
            }
        }
    }
    Rule()
    if (isLargeText) {
        // The heading needs the whole width, or long words break.
        Column(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Headline(stringResource(kind.headline), size = 40, color = ink)
            detail()
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(20.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
            Headline(stringResource(kind.headline), Modifier.weight(1f), 46, ink)
            detail()
        }
    }
    Rule()
}

@Composable
private fun Editor(job: ToolJob, view: (ViewedFile) -> Unit) {
    val pickers = rememberPickers(listOf(if (job.kind.takesPdfs) ToolKind.PDF else "image/*"), job.kind.takesOne) { job.add(it) }
    Column {
        LazyColumn(Modifier.weight(1f).testTag("editor")) {
            item { ToolBand(job.kind, job.items.size, job.pages) }
            items(job.items, { it.id }) { item -> JobRow(job, item, view) }
            item {
                Column(Modifier.padding(20.dp), Arrangement.spacedBy(20.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (job.kind.takesPdfs) {
                            BlockButton(
                                stringResource(if (!job.kind.takesOne) R.string.add_files else if (job.items.isEmpty()) R.string.add_file else R.string.change_file), Modifier.testTag("add-files"), R.drawable.ic_add,
                                enabled = !job.isWorking, onClick = pickers.files,
                            )
                        } else {
                            Pair(
                                {
                                    BlockButton(
                                        stringResource(R.string.photos_title), it.testTag("add-photos"), R.drawable.ic_photo,
                                        enabled = !job.isWorking, onClick = pickers.photos,
                                    )
                                },
                                {
                                    BlockButton(
                                        stringResource(R.string.files), it.testTag("add-files"), R.drawable.ic_folder,
                                        enabled = !job.isWorking, onClick = pickers.files,
                                    )
                                },
                            )
                        }
                        Note(hint(job))
                    }
                    if (job.items.isNotEmpty() && job.kind !in listOf(ToolKind.MERGE, ToolKind.ORGANIZE)) Options(job)
                }
            }
        }
        Rule()
        Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = Theme.readableWidth).padding(horizontal = 20.dp, vertical = 14.dp)) {
            RunBar(job)
        }
    }
}

/** The tool's own button, and what happens to the files. */
@Composable
fun RunBar(job: ToolJob) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (job.isWorking) {
        if (job.items.size > 1) {
            LinearProgressIndicator({ job.done.toFloat() / job.items.size }, Modifier.fillMaxWidth(), Theme.ink, Theme.row)
        }
        BlockButton(stringResource(R.string.working), onClick = job::cancel)
    } else {
        val count = job.items.size.coerceAtLeast(1)
        BlockButton(
            pluralStringResource(job.kind.action, count, count), Modifier.testTag("run"), primary = true,
            enabled = job.canRun, onClick = { job.run() },
        )
    }
    if (!isLargeText) {
        Text(
            stringResource(R.string.promise), Modifier.fillMaxWidth(), style = Theme.small, color = Theme.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@StringRes
private fun hint(job: ToolJob) = when {
    job.items.isEmpty() -> job.kind.summary
    job.items.size < job.kind.fewest -> R.string.hint_one_more
    job.kind.joins -> R.string.hint_order
    job.kind.takesPdfs -> R.string.hint_files
    else -> R.string.hint_photos
}

@Composable
private fun Note(@StringRes text: Int) = Text(stringResource(text), style = Theme.small, color = Theme.muted)

@Composable
private fun Options(job: ToolJob) = Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
    val options = job.options
    // What is chosen can't change while it is being used.
    fun set(new: ToolOptions) { if (!job.isWorking) job.options = new }
    when (job.kind) {
        ToolKind.COMPRESS -> {
            Choices(stringResource(R.string.quality), Shrink.entries, options.shrink, { stringResource(it.title) }) {
                set(options.copy(shrink = it))
            }
            Choices(
                stringResource(R.string.longest_side), listOf(null, 3000, 2000, 1200), options.longest,
                { if (it == null) stringResource(R.string.original) else stringResource(R.string.pixels, it) },
            ) { set(options.copy(longest = it)) }
            Choices(
                stringResource(R.string.save_as), listOf(null, ImageFormat.JPEG, ImageFormat.WEBP), options.compressTo,
                { if (it == null) stringResource(R.string.automatic) else if (it == ImageFormat.JPEG) "JPEG" else "WebP" },
            ) { set(options.copy(compressTo = it)) }
            Note(R.string.automatic_note)
        }
        ToolKind.SPLIT -> {
            val outcome: @Composable () -> Unit = { PlanOutcome(job.plan) { pluralStringResource(R.plurals.makes_files, it, it) } }
            Choices(stringResource(R.string.split_into), SplitBy.entries, options.splitBy, { stringResource(it.title) }) {
                set(options.copy(splitBy = it))
            }
            if (options.splitBy == SplitBy.COUNT) {
                Stepper(
                    pluralStringResource(R.plurals.pages_each, options.pagesPerFile, options.pagesPerFile), options.pagesPerFile, 2..999,
                ) { set(options.copy(pagesPerFile = it)) }
            }
            if (options.splitBy == SplitBy.RANGES) {
                Toggle(stringResource(R.string.ranges_together), options.rangesTogether) { set(options.copy(rangesTogether = it)) }
                PagesField(options.ranges, { set(options.copy(ranges = it)) }, outcome)
            } else {
                outcome()
            }
        }
        ToolKind.ROTATE -> {
            Choices(stringResource(R.string.turn), Turn.entries, options.turn, { stringResource(it.title) }) { set(options.copy(turn = it)) }
            Choices(stringResource(R.string.which_pages), Turning.entries, options.turning, { stringResource(it.title) }) {
                set(options.copy(turning = it))
            }
            val outcome: @Composable () -> Unit = {
                PlanOutcome(job.plan) { count ->
                    val sideways = options.turning == Turning.SIDEWAYS
                    if (sideways && count == 0) stringResource(R.string.nothing_sideways)
                    else pluralStringResource(if (sideways) R.plurals.turns_sideways else R.plurals.turns_pages, job.pages, count, job.pages)
                }
            }
            if (options.turning == Turning.CHOSEN) PagesField(options.ranges, { set(options.copy(ranges = it)) }, outcome) else outcome()
        }
        ToolKind.MERGE, ToolKind.ORGANIZE -> Unit
    }
}

@Composable
private fun Thumbnail(image: Bitmap?) = Box(Modifier.size(52.dp).background(Theme.sunken).border(1.dp, Theme.ink)) {
    if (image != null) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

/** Drawn when it comes into view. */
@Composable
private fun PdfThumbnail(file: File) {
    val image by produceState<Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { PdfFiles.firstPage(file, 200) }.getOrNull() }
    }
    Thumbnail(image)
}

@Composable
fun JobRow(job: ToolJob, item: ToolJob.Item, view: (ViewedFile) -> Unit) = Column(Modifier.background(Theme.surface)) {
    val file = item.file
    val buttons: @Composable () -> Unit = {
        Row(Modifier.padding(end = 8.dp)) {
            if (job.kind.joins && job.items.size > 1) {
                val place = job.items.indexOf(item)
                RowButton(R.drawable.ic_up, R.string.move_up, item.name, !job.isWorking && place > 0) { job.move(item.id, -1) }
                RowButton(R.drawable.ic_down, R.string.move_down, item.name, !job.isWorking && place < job.items.lastIndex) {
                    job.move(item.id, 1)
                }
            }
            RowButton(R.drawable.ic_close, R.string.remove, item.name, !job.isWorking) { job.remove(item.id) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(item.isReady && file != null, role = Role.Button) {
                if (file != null) view(ViewedFile(file, item.name, isPdf = item.state is ToolJob.State.Pdf))
            }.padding(start = 20.dp, top = 12.dp, bottom = 12.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Thumbnail(item.thumbnail)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.name, style = Theme.bodyStrong, color = Theme.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val state = item.state
                val trouble = item.trouble ?: (state as? ToolJob.State.Failed)?.reason
                val detail = when {
                    trouble != null -> stringResource(trouble)
                    state is ToolJob.State.Photo ->
                        stringResource(R.string.size_and_pixels, size(state.summary.bytes), state.summary.width, state.summary.height)
                    state is ToolJob.State.Pdf -> pagesAndSize(state.summary.pages, state.summary.bytes)
                    else -> stringResource(R.string.reading)
                }
                Text(detail, style = Theme.small, color = if (trouble != null) Theme.danger else Theme.muted)
            }
        }
        if (!isLargeText) buttons()
    }
    // Next to three buttons, big letters would have no room.
    if (isLargeText) Box(Modifier.align(Alignment.End)) { buttons() }
    Rule(1.dp, Theme.row)
}

@Composable
private fun RowButton(@DrawableRes symbol: Int, @StringRes action: Int, name: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) {
        Icon(painterResource(symbol), stringResource(action, name), tint = if (enabled) Theme.ink else Theme.muted.copy(alpha = 0.5f))
    }

/** "5 pages · 1.2 MB". */
@Composable
private fun pagesAndSize(pages: Int, bytes: Long) =
    stringResource(R.string.pages_and_size, pluralStringResource(R.plurals.pages, pages, pages), size(bytes))

@Composable
private fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** "1.2 MB → 340 kB, 72% smaller". */
@Composable
private fun change(before: Long, now: Long): String {
    val saved = if (before > 0) (before - now) * 100.0 / before else 0.0
    return when {
        before == now -> size(now)
        saved < 1 -> stringResource(R.string.size_change, size(before), size(now))
        else -> stringResource(R.string.size_smaller, size(before), size(now), Math.round(saved).toInt())
    }
}

/** How much smaller the files are, or how long when they aren't made from one file each. */
@Composable
private fun facts(outputs: List<ToolJob.Output>): String {
    val bytes = outputs.sumOf { it.bytes }
    val before = outputs.map { it.sourceBytes ?: return pagesAndSize(outputs.sumOf { it.pages ?: 0 }, bytes) }
    return change(before.sum(), bytes)
}

/** What came out: look at it, then share it or save it. */
@Composable
private fun Result(job: ToolJob, view: (ViewedFile) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val single = job.outputs.singleOrNull()
    var name by remember(single?.id) { mutableStateOf(single?.let { FileName.withoutExtension(it.file.name) }.orEmpty()) }
    var isInPhotos by remember { mutableStateOf(false) }
    var isInFiles by remember { mutableStateOf(false) }
    fun commitName() { if (single != null) job.rename(single.id, name)?.let { name = it } }
    fun save(@StringRes problem: Int, saved: () -> Unit, work: () -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                saved()
            } catch (_: IOException) {
                job.problem = ToolJob.Problem(problem)
            } catch (_: RuntimeException) { // Where files are kept is another app, which can fail in any way.
                job.problem = ToolJob.Problem(problem)
            }
        }
    }
    val toFile = rememberLauncherForActivityResult(CreateDocument(single?.mime ?: "image/*")) { uri ->
        val file = job.outputs.singleOrNull()?.file
        if (uri != null && file != null) save(R.string.cant_save_files, { isInFiles = true }) { Exporting.write(context, file, uri) }
    }
    val toFolder = rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
        val all = job.outputs.toList()
        if (tree != null) save(R.string.cant_save_files, { isInFiles = true }) { Exporting.saveToFolder(context, all, tree) }
    }
    LazyColumn(Modifier.testTag("result")) {
        item {
            if (single != null) {
                Column(Modifier.background(Theme.fill(job.kind.category)).clickable { commitName(); view(viewed(job.outputs[0])) }) {
                    Rule()
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp), Alignment.Center) {
                        single.thumbnail?.let {
                            Image(it.asImageBitmap(), null, Modifier.heightIn(max = 260.dp).border(1.5.dp, Theme.ink).background(Theme.surface))
                        }
                    }
                    Rule()
                }
            } else {
                ToolBand(job.kind, job.outputs.size, job.outputs.sumOf { it.pages ?: 0 })
            }
        }
        if (single == null) {
            items(job.outputs, { it.id }) { output ->
                Column(Modifier.background(Theme.surface).clickable(role = Role.Button) { view(viewed(output)) }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        if (output.pages != null) PdfThumbnail(output.file) else Thumbnail(output.thumbnail)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(output.file.name, style = Theme.bodyStrong, color = Theme.ink)
                            Text(facts(listOf(output)), style = Theme.small, color = Theme.muted)
                            output.note?.let { Note(it) }
                        }
                    }
                    Rule(1.dp, Theme.row)
                }
            }
        }
        item {
            Column(Modifier.widthIn(max = Theme.readableWidth).padding(20.dp).navigationBarsPadding(), Arrangement.spacedBy(16.dp)) {
                if (single != null) NameField(name, { name = it }, ::commitName)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    Text(
                        facts(job.outputs),
                        Modifier.weight(1f).testTag("result-facts"), style = Theme.body, color = Theme.ink,
                    )
                    Text(stringResource(R.string.zero_sent), style = Theme.bodyStrong, color = Theme.success)
                }
                single?.note?.let { Note(it) }
                if (single != null) {
                    BlockButton(stringResource(if (single.pages != null) R.string.view_pdf else R.string.view_photo), Modifier.testTag("view-result"), R.drawable.ic_eye, primary = true) {
                        commitName(); view(viewed(job.outputs[0]))
                    }
                }
                if (!job.kind.takesPdfs) {
                    BlockButton(
                        stringResource(if (isInPhotos) R.string.saved_to_photos else R.string.save_to_photos), Modifier.testTag("save-to-photos"),
                        if (isInPhotos) R.drawable.ic_check else R.drawable.ic_save, primary = single == null, enabled = !isInPhotos,
                    ) {
                        commitName()
                        val all = job.outputs.toList()
                        save(R.string.cant_save_photos, { isInPhotos = true }) { Exporting.saveToPhotos(context, all) }
                    }
                }
                Pair(
                    {
                        BlockButton(stringResource(R.string.share), it.testTag("share"), R.drawable.ic_share) {
                            commitName(); Exporting.share(context, job.outputs)
                        }
                    },
                    {
                        BlockButton(
                            stringResource(if (isInFiles) R.string.saved_to_files else R.string.save_to_files), it.testTag("save-to-files"),
                            if (isInFiles) R.drawable.ic_check else R.drawable.ic_folder,
                        ) {
                            commitName()
                            if (single != null) toFile.launch(job.outputs[0].file.name) else toFolder.launch(null)
                        }
                    },
                )
                Text(
                    stringResource(R.string.change_options),
                    Modifier.testTag("edit-again").clickable(role = Role.Button, onClick = job::editAgain).padding(vertical = 13.dp),
                    style = Theme.bodyStrong, color = Theme.ink, textDecoration = TextDecoration.Underline,
                )
            }
        }
    }
}

private fun viewed(output: ToolJob.Output) = ViewedFile(output.file, output.file.name, output.source, output.pages != null)

@Composable
private fun NameField(name: String, change: (String) -> Unit, commit: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val label = stringResource(R.string.file_name)
    val focus = LocalFocusManager.current
    var hadFocus by remember { mutableStateOf(false) }
    Text(label, style = Theme.smallStrong, color = Theme.ink)
    BasicTextField(
        name, { change(it.replace("\n", "")) },
        Modifier.fillMaxWidth().testTag("file-name").semantics { contentDescription = label }.onFocusChanged {
            if (hadFocus && !it.isFocused) commit()
            hadFocus = it.isFocused
        },
        textStyle = Theme.body.copy(color = Theme.ink), cursorBrush = SolidColor(Theme.ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() },
        decorationBox = { field ->
            Box(
                Modifier.background(Theme.surface).border(Theme.rule, Theme.ink).defaultMinSize(minHeight = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                Alignment.CenterStart,
            ) { field() }
        },
    )
}

