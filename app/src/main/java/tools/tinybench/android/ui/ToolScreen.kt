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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.ui.draw.drawWithContent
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.ImageDetails.Removal
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImagesToPdf.Paper
import tools.tinybench.android.core.PdfCompressor.Level
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.core.PdfToImages.Resolution
import tools.tinybench.android.job.Exporting
import tools.tinybench.android.core.PhotoText
import tools.tinybench.android.core.SearchablePdf
import tools.tinybench.android.core.Upscaler
import tools.tinybench.android.job.Backdrop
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
fun ToolScreen(job: ToolJob, back: () -> Unit, startOver: () -> Unit, use: (ToolKind) -> Unit) {
    BoxWithConstraints(
        Modifier.background(Theme.background).takesDrops(if (job.kind.takesPdfs) ToolKind.PDF else "image/*", !job.isWorking && !job.isFinished, job::drop),
    ) {
        // A page that is being worked on needs all the room, and a phone on its side is too low.
        val isEditing = !job.isFinished && (job.signing != null || job.redacting != null || job.arrangement != null || job.crop != null || job.comparing != null || job.collage != null || job.styling != null || job.picking != null || job.editing != null || job.cleaning != null || job.covering != null || job.posing != null)
        val isWide = !isEditing && maxWidth >= 700.dp && maxHeight >= 480.dp
        val side = minOf(460.dp, maxWidth * 0.46f)
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Controls(job, isWide, if (isWide) Modifier.width(side) else Modifier.weight(1f), back, startOver, use)
            if (isWide) {
                Box(Modifier.width(Theme.rule).fillMaxHeight().background(Theme.ink))
                val file = job.viewedOrFirst
                if (file != null) key(file) { FileViewer(file, Modifier.weight(1f), close = null) } else Placeholder(job, Modifier.weight(1f))
            }
        }
        if (!isWide) job.viewed?.let { file ->
            BackHandler { job.viewing = null }
            FileViewer(file) { job.viewing = null }
        }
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

@Composable
private fun Controls(job: ToolJob, isWide: Boolean, modifier: Modifier, back: () -> Unit, startOver: () -> Unit, use: (ToolKind) -> Unit) = Column(modifier) {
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
        Result(job, isWide, use) { job.viewing = it }
    } else if (job.signing != null) {
        Signer(job)
    } else if (job.redacting != null) {
        Redactor(job)
    } else if (job.crop != null) {
        Cropper(job)
    } else if (job.collage != null) {
        Collager(job)
    } else if (job.picking != null) {
        ColorPicker(job)
    } else if (job.editing != null) {
        PhotoEditor(job)
    } else if (job.cleaning != null) {
        NoiseRemover(job)
    } else if (job.covering != null) {
        FaceCoverer(job)
    } else if (job.posing != null) {
        IdPhotoMaker(job)
    } else if (job.styling != null) {
        Beautifier(job)
    } else if (job.comparing != null) {
        Comparer(job)
    } else if (job.arrangement != null) {
        PageOrganizer(job) { job.viewing = it }
    } else {
        Editor(job, isWide) { job.viewing = it }
    }
}

/** What is next to an empty tool on a wide screen. */
@Composable
private fun Placeholder(job: ToolJob, modifier: Modifier) = Column(
    modifier.fillMaxHeight().background(Theme.sunken).padding(32.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    val isLocked = job.lock == ToolJob.Lock.PASSWORD
    Icon(painterResource(if (isLocked) R.drawable.tool_lock else R.drawable.ic_save), null, Modifier.size(44.dp), Theme.ink)
    Text(
        stringResource(if (isLocked) R.string.locked else if (job.kind.takesPdfs) R.string.drop_pdfs else R.string.drop_photos),
        style = Theme.display(28), color = Theme.ink, textAlign = TextAlign.Center,
    )
    Text(stringResource(if (isLocked) R.string.locked_detail else R.string.drop_detail), style = Theme.body, color = Theme.muted, textAlign = TextAlign.Center)
}

/** The coloured heading of a tool. */
@Composable
fun ToolBand(kind: ToolKind, count: Int, pages: Int = 0, isResult: Boolean = false) = Column(Modifier.background(Theme.fill(kind.category))) {
    val ink = Theme.fillInk(kind.category)
    val detail: @Composable () -> Unit = {
        if (count > 0) {
            Column(horizontalAlignment = if (isLargeText) Alignment.Start else Alignment.End) {
                val files = when {
                    if (isResult) kind.makesPdfs else kind.takesPdfs -> R.plurals.files
                    kind.takesPdfs -> R.plurals.images
                    else -> R.plurals.photos
                }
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
private fun Editor(job: ToolJob, isWide: Boolean, view: (ViewedFile) -> Unit) {
    val pickers = rememberPickers(listOf(if (job.kind.takesPdfs) ToolKind.PDF else "image/*"), job.kind.takesOne) { job.add(it) }
    Column {
        LazyColumn(Modifier.weight(1f).testTag("editor")) {
            item { ToolBand(job.kind, job.items.size, job.pages) }
            items(job.items, { it.id }) { item -> JobRow(job, item, isWide && item.file != null && job.viewedOrFirst?.file == item.file, view) }
            item {
                Column(Modifier.padding(20.dp), Arrangement.spacedBy(20.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (job.kind.takesPdfs) {
                            BlockButton(
                                stringResource(if (job.kind.takesOne) R.string.add_file else R.string.add_files), Modifier.testTag("add-files"), R.drawable.ic_add,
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
                    ModelsNeeded(job)
                    if (job.items.isNotEmpty() && job.kind !in listOf(ToolKind.MERGE, ToolKind.ORGANIZE, ToolKind.SIGN, ToolKind.REDACT)) Options(job)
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
fun RunBar(job: ToolJob, run: () -> Unit = { job.run() }) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (job.isWorking) {
        if (job.items.size > 1 || job.part > 0) {
            LinearProgressIndicator({ (job.done + job.part) / job.items.size }, Modifier.fillMaxWidth(), Theme.ink, Theme.row)
        }
        BlockButton(stringResource(R.string.working), onClick = job::cancel)
    } else {
        val count = job.items.size.coerceAtLeast(1)
        BlockButton(
            if (job.lock == ToolJob.Lock.LIMITS) stringResource(R.string.remove_limits) else if (job.kind == ToolKind.TILES && job.isOrdered) stringResource(R.string.join_photos) else pluralStringResource(job.kind.action, count, count),
            Modifier.testTag("run"), primary = true,
            enabled = job.canRun, onClick = run,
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
    job.isOrdered -> if (job.kind.takesPdfs) R.string.hint_order else R.string.hint_photo_order
    job.kind == ToolKind.DETAILS -> R.string.hint_details
    job.lock == ToolJob.Lock.PASSWORD -> R.string.hint_locked
    job.kind.takesPdfs -> R.string.hint_files
    else -> R.string.hint_photos
}

@Composable
private fun Note(@StringRes text: Int) = Text(stringResource(text), style = Theme.small, color = Theme.muted)

@Composable
private fun LanguageChoices(language: PhotoText.Language, choose: (PhotoText.Language) -> Unit) = Choices(
    stringResource(R.string.language), PhotoText.Language.entries, language,
    // Each in its own words, as in Android's settings.
    { language -> Locale.forLanguageTag(language.tag).let { it.getDisplayLanguage(it).replaceFirstChar(Char::uppercase) } }, choose,
)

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
                { it?.title ?: stringResource(R.string.automatic) },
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
        ToolKind.IMAGES_TO_PDF -> {
            Choices(
                stringResource(R.string.page_size), Paper.entries, options.paper,
                {
                    stringResource(
                        when (it) { Paper.FIT -> R.string.same_as_photo; Paper.A4 -> R.string.a4; Paper.LETTER -> R.string.letter },
                    )
                },
            ) { set(options.copy(paper = it)) }
            Toggle(stringResource(R.string.white_margin), options.hasMargin) { set(options.copy(hasMargin = it)) }
        }
        ToolKind.PDF_TO_IMAGES -> {
            Choices(stringResource(R.string.save_as), listOf(ImageFormat.JPEG, ImageFormat.PNG), options.pagesAs, { it.title }) {
                set(options.copy(pagesAs = it))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val isHigh = options.resolution == Resolution.HIGH
                Choices(
                    stringResource(R.string.resolution), Resolution.entries, options.resolution,
                    { stringResource(if (it == Resolution.HIGH) R.string.high else R.string.normal) },
                ) { set(options.copy(resolution = it)) }
                Note(if (isHigh) R.string.high_note else R.string.normal_note)
            }
            Choices(
                stringResource(R.string.which_pages), listOf(false, true), options.onlySomePages,
                { stringResource(if (it) R.string.chosen_pages else R.string.every_page) },
            ) { set(options.copy(onlySomePages = it)) }
            val outcome: @Composable () -> Unit = { PlanOutcome(job.plan) { pluralStringResource(R.plurals.makes_images, it, it) } }
            if (options.onlySomePages) PagesField(options.ranges, { set(options.copy(ranges = it)) }, outcome) else outcome()
        }
        ToolKind.DETAILS -> {
            Choices(
                stringResource(R.string.remove_what), Removal.entries, options.removal,
                { stringResource(if (it == Removal.EVERYTHING) R.string.everything else R.string.only_location) },
            ) { set(options.copy(removal = it)) }
            Note(R.string.picker_hides_location)
        }
        ToolKind.CONVERT -> {
            Choices(stringResource(R.string.convert_to), ImageFormat.entries, options.convertTo, { it.title }) { set(options.copy(convertTo = it)) }
            Note(R.string.convert_note)
        }
        ToolKind.UPSCALE -> UpscaleOptions(job, ::set)
        ToolKind.TILES -> TilingOptions(job)
        ToolKind.MARK -> MarkOptions(job)
        ToolKind.RESIZE -> ResizeOptions(job, ::set)
        ToolKind.CONVERT_IMAGE -> ConvertOptions(options, ::set)
        ToolKind.FIT -> FitOptions(options, ::set)
        ToolKind.NUMBERS -> NumberOptions(job, { set(options.copy(numbers = it)) }) { set(options.copy(firstNumber = it)) }
        ToolKind.WATERMARK -> WatermarkOptions(job) { set(options.copy(watermark = it)) }
        ToolKind.COMPRESS_PDF -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choices(
                    stringResource(R.string.quality), Level.entries, options.level,
                    { stringResource(when (it) { Level.SMALLEST -> R.string.smallest; Level.BALANCED -> R.string.balanced; Level.BEST -> R.string.best }) },
                ) { set(options.copy(level = it)) }
                Note(
                    when (options.level) {
                        Level.SMALLEST -> R.string.smallest_note
                        Level.BALANCED -> R.string.balanced_note
                        Level.BEST -> R.string.best_note
                    },
                )
            }
            Note(R.string.only_pictures)
        }
        ToolKind.CUT_OUT -> {
            Choices(stringResource(R.string.new_background), Backdrop.entries, options.backdrop, { stringResource(it.title) }) { set(options.copy(backdrop = it)) }
            Note(R.string.cut_note)
        }
        ToolKind.READ_TEXT -> {
            LanguageChoices(options.language) { set(options.copy(language = it)) }
            Note(R.string.read_note)
        }
        ToolKind.PDF_TO_TEXT -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Toggle(stringResource(R.string.page_numbers), options.marksPages) { set(options.copy(marksPages = it)) }
            Note(R.string.page_numbers_note)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LanguageChoices(options.language) { set(options.copy(language = it)) }
                Note(R.string.language_note)
            }
        }
        ToolKind.SEARCHABLE -> {
            LanguageChoices(options.language) { set(options.copy(language = it)) }
            Toggle(stringResource(R.string.skip_text), options.skipsText) { set(options.copy(skipsText = it)) }
            Note(R.string.searchable_note)
        }
        ToolKind.PROTECT -> NewPassword(options.password, options.repeated) { first, again -> set(options.copy(password = first, repeated = again)) }
        ToolKind.PDF_INFO -> InfoOptions(job)
        ToolKind.UNLOCK -> UnlockOptions(job) { set(options.copy(password = it)) }
        // The others have none, or have a screen of their own.
        else -> Unit
    }
}

@Composable
private fun Thumbnail(image: Bitmap?) = Box(Modifier.size(52.dp).background(Theme.sunken).border(1.dp, Theme.ink)) {
    if (image != null) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

/** Drawn when it comes into view. */
@Composable
private fun LazyThumbnail(file: File, isPdf: Boolean) {
    val image by produceState<Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { if (isPdf) PdfFiles.firstPage(file, 200) else ImageFiles.picture(file, 200) }.getOrNull() }
    }
    Thumbnail(image)
}

@Composable
fun JobRow(job: ToolJob, item: ToolJob.Item, isShown: Boolean, view: (ViewedFile) -> Unit) = Column(Modifier.background(Theme.surface).marked(isShown)) {
    val file = job.viewed(item)
    val buttons: @Composable () -> Unit = {
        Row(Modifier.padding(end = 8.dp)) {
            if (job.isOrdered && job.items.size > 1) {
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
            Modifier.weight(1f).clickable(file != null, role = Role.Button) { if (file != null) view(file) }.padding(start = 20.dp, top = 12.dp, bottom = 12.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Thumbnail(item.thumbnail)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.name, style = Theme.bodyStrong, color = Theme.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val state = item.state
                val trouble = item.trouble ?: (state as? ToolJob.State.Failed)?.reason
                val detail = when {
                    trouble != null -> stringResource(trouble)
                    state is ToolJob.State.Photo && job.kind == ToolKind.RESIZE && job.options.resized(state.summary.width, state.summary.height) != null -> {
                        val new = job.options.resized(state.summary.width, state.summary.height)!!
                        stringResource(R.string.from_to_pixels, state.summary.width, state.summary.height, new.width, new.height)
                    }
                    state is ToolJob.State.Photo && job.kind == ToolKind.UPSCALE -> {
                        val new = Upscaler.plan(state.summary.width, state.summary.height, job.options.times).to
                        stringResource(R.string.from_to_pixels, state.summary.width, state.summary.height, new.width, new.height)
                    }
                    state is ToolJob.State.Photo ->
                        stringResource(R.string.size_and_pixels, size(state.summary.bytes), state.summary.width, state.summary.height)
                    item.isLocked -> stringResource(R.string.size_locked, size((state as ToolJob.State.Pdf).summary.bytes))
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
    val image = outputs.singleOrNull()?.image
    val text = outputs.singleOrNull()?.text
    return when {
        image != null && outputs.single().isResized -> stringResource(R.string.size_and_pixels, change(outputs.single().sourceBytes ?: 0, bytes), image.width, image.height)
        outputs.all { it.sourceBytes != null } -> change(outputs.sumOf { it.sourceBytes ?: 0 }, bytes)
        outputs.all { it.pages != null } -> pagesAndSize(outputs.sumOf { it.pages ?: 0 }, bytes)
        text != null -> stringResource(R.string.words_and_size, pluralStringResource(R.plurals.words, text.words, text.words), size(bytes))
        image != null -> stringResource(R.string.size_and_pixels, size(bytes), image.width, image.height)
        else -> size(bytes)
    }
}

/** What came out: look at it, then share it or save it. */
@Composable
private fun Result(job: ToolJob, isWide: Boolean, use: (ToolKind) -> Unit, view: (ViewedFile) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val single = job.outputs.singleOrNull()
    var name by remember(single?.id) { mutableStateOf(single?.let { FileName.withoutExtension(it.file.name) }.orEmpty()) }
    var isInPhotos by remember { mutableStateOf(false) }
    var isInFiles by remember { mutableStateOf(false) }
    var isCopied by remember { mutableStateOf(false) }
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
            val text = single?.text
            if (isWide) {
                ToolBand(job.kind, job.outputs.size, job.outputs.sumOf { it.pages ?: 0 }, isResult = true)
            } else if (text != null) {
                ToolBand(job.kind, 0)
                Text(
                    text.beginning,
                    Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp).fillMaxWidth().background(Theme.surface).border(Theme.rule, Theme.ink)
                        .clickable(role = Role.Button) { commitName(); view(job.viewed(job.outputs[0])) }.padding(12.dp).testTag("found-text"),
                    style = Theme.body, color = Theme.ink,
                )
            } else if (single != null) {
                Column(Modifier.background(Theme.fill(job.kind.category)).clickable(single.canBeViewed, onClickLabel = stringResource(R.string.view_photo.takeIf { single.pages == null } ?: R.string.view_pdf), role = Role.Button) { commitName(); view(job.viewed(job.outputs[0])) }) {
                    Rule()
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp), Alignment.Center) {
                        single.thumbnail?.let {
                            Image(it.asImageBitmap(), null, Modifier.heightIn(max = 260.dp).border(1.5.dp, Theme.ink).background(Theme.surface))
                        }
                    }
                    Rule()
                }
            } else {
                ToolBand(job.kind, job.outputs.size, job.outputs.sumOf { it.pages ?: 0 }, isResult = true)
            }
        }
        if (single == null) {
            items(job.outputs, { it.id }) { output ->
                Column(Modifier.background(Theme.surface).marked(isWide && job.viewedOrFirst?.file == output.file).clickable(output.canBeViewed, role = Role.Button) { view(job.viewed(output)) }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        if (output.thumbnail != null) Thumbnail(output.thumbnail) else LazyThumbnail(output.file, output.pages != null)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(output.file.name, style = Theme.bodyStrong, color = Theme.ink)
                            Text(facts(listOf(output)), style = Theme.small, color = Theme.muted)
                            output.note?.let { Note(it) }
                            output.warning?.let { Note(it) }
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
                single?.scans?.takeIf { it.isNotEmpty() }?.let { scans ->
                    Text(
                        pluralStringResource(R.plurals.scans_missing, scans.size, PdfText.words(scans)), Modifier.testTag("scans"),
                        style = Theme.bodyStrong, color = Theme.danger,
                    )
                }
                single?.reading?.let { ReadingNotes(it) }
                single?.redaction?.let { RedactionNotes(it) }
                single?.warning?.let { Note(it) }
                if (!isWide && single?.canBeViewed == true) {
                    BlockButton(stringResource(if (single.text != null) R.string.view_text else if (single.pages != null) R.string.view_pdf else R.string.view_photo), Modifier.testTag("view-result"), R.drawable.ic_eye, primary = true) {
                        commitName(); view(job.viewed(job.outputs[0]))
                    }
                }
                if (single?.text != null) {
                    BlockButton(
                        stringResource(if (isCopied) R.string.copied else R.string.copy_text), Modifier.testTag("copy"),
                        if (isCopied) R.drawable.ic_check else R.drawable.ic_copy,
                    ) { save(R.string.cant_copy, { isCopied = true }) { Exporting.copy(context, job.outputs[0].file) } }
                } else if (!job.kind.makesPdfs) {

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
                if (job.next.isNotEmpty()) {
                    Box {
                        var isOpen by remember { mutableStateOf(false) }
                        BlockButton(stringResource(R.string.use_elsewhere), Modifier.testTag("use-elsewhere"), R.drawable.ic_use) { isOpen = true }
                        DropdownMenu(isOpen, { isOpen = false }, shape = RectangleShape) {
                            for (kind in job.next) {
                                DropdownMenuItem({ Text(kind.tool.name, style = Theme.bodyStrong) }, { isOpen = false; commitName(); use(kind) }, Modifier.testTag("use-in-${kind.slug}"))
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.change_options),
                    Modifier.testTag("edit-again").clickable(role = Role.Button, onClick = job::editAgain).padding(vertical = 13.dp),
                    style = Theme.bodyStrong, color = Theme.ink, textDecoration = TextDecoration.Underline,
                )
            }
        }
    }
}

/** On a wide screen, the row of the file that is next to it. */
@Composable
private fun Modifier.marked(isShown: Boolean): Modifier {
    val ink = Theme.ink
    return if (isShown) drawWithContent { drawContent(); drawRect(ink, size = size.copy(width = 6.dp.toPx())) } else this
}

@Composable
private fun NameField(name: String, change: (String) -> Unit, commit: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val label = stringResource(R.string.file_name)
    val focus = LocalFocusManager.current
    var hadFocus by remember { mutableStateOf(false) }
    Text(label, style = Theme.smallStrong, color = Theme.ink)
    TextBox(
        name, change,
        Modifier.testTag("file-name").semantics { contentDescription = label }.onFocusChanged {
            if (hadFocus && !it.isFocused) commit()
            hadFocus = it.isFocused
        },
    ) { focus.clearFocus() }
}


/** What Make PDF Searchable read, and what it couldn't. */
@Composable
private fun ReadingNotes(result: SearchablePdf.Result) = Column(Modifier.testTag("reading-notes"), Arrangement.spacedBy(8.dp)) {
    val words = pluralStringResource(R.plurals.words_read, result.words, result.words)
    Text(pluralStringResource(R.plurals.pages_read, result.read, result.read, words), style = Theme.bodyStrong, color = Theme.ink)
    if (result.skipped > 0) Text(pluralStringResource(R.plurals.pages_with_text, result.skipped, result.skipped), style = Theme.small, color = Theme.muted)
    if (result.silent.isNotEmpty()) Text(pluralStringResource(R.plurals.pages_without_text, result.silent.size, PdfText.words(result.silent)), style = Theme.small, color = Theme.muted)
    Text(stringResource(R.string.looks_the_same), style = Theme.small, color = Theme.muted)
}
