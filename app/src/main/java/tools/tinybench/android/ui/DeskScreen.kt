package tools.tinybench.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.MadeFile
import tools.tinybench.android.job.Exporting
import tools.tinybench.android.job.ToolKind

/**
 * A tool that works on what someone types. On a phone the result is under the text, and while someone types, the text gets all the
 * room above the keyboard. On a wide screen they are next to each other.
 */
@Composable
fun DeskScreen(job: DeskJob, back: () -> Unit, startOver: () -> Unit, use: (ToolKind, String) -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    // Without a keyboard on the screen, there is room enough.
    val isTyping = isFocused && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    if (job.desk.isTicking(job.answers)) LaunchedEffect(Unit) { while (true) { delay(1000 - System.currentTimeMillis() % 1000); job.tick() } }
    BoxWithConstraints(Modifier.background(Theme.background)) {
        val isWide = maxWidth >= 700.dp && maxHeight >= 480.dp
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (isWide) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f)) {
                        TopBar(job, back, startOver)
                        if (!isTyping) ToolBand(job.kind, 0)
                        val hasText = job.desk.words != null
                        if (hasText) WritingBox(job, isFocused, Modifier.weight(1f).padding(start = 20.dp, top = 20.dp, end = 20.dp)) { isFocused = it }
                        Column(
                            (if (hasText) Modifier.widthIn() else Modifier.weight(1f).verticalScroll(rememberScrollState())).padding(20.dp),
                            Arrangement.spacedBy(16.dp),
                        ) {
                            if (hasText) TextButtons(job)
                            if (!hasText) Asked(job)
                        }
                    }
                    Box(Modifier.width(Theme.rule).fillMaxHeight().background(Theme.ink))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("desk").padding(20.dp), Arrangement.spacedBy(20.dp)) {
                        if (job.desk.words != null) Asked(job)
                        Outcome(job, use)
                    }
                }
            } else {
                if (!isTyping) TopBar(job, back, startOver)
                Narrow(job, isFocused, isTyping, Modifier.weight(1f), use) { isFocused = it }
                if (isTyping) TypingBar(job) { isFocused = false }
            }
        }
    }
    job.problem?.let { problem ->
        AlertDialog(
            { job.problem = null }, shape = RectangleShape,
            confirmButton = { TextButton({ job.problem = null }) { Text(stringResource(R.string.ok), style = Theme.action) } },
            text = { Text(stringResource(problem), Modifier.testTag("problem"), style = Theme.body, color = Theme.ink) },
        )
    }
}

@Composable
private fun TopBar(job: DeskJob, back: () -> Unit, startOver: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton(back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = Theme.ink) }
        if (!job.desk.keepsDraft && job.desk.canStartOver(job.answers)) {
            TextButton(startOver, Modifier.testTag("start-over"), shape = RectangleShape) {
                SymbolText(stringResource(R.string.start_over), R.drawable.ic_again, Theme.ink)
            }
        }
    }

/** One column. The box stays the same one when someone starts typing, or the keyboard would go again. */
@Composable
private fun Narrow(job: DeskJob, isFocused: Boolean, isTyping: Boolean, modifier: Modifier, use: (ToolKind, String) -> Unit, focus: (Boolean) -> Unit) = BoxWithConstraints(modifier, Alignment.TopCenter) {
    val all = maxHeight
    val spot = rememberScrollState()
    // Whatever replaced the text can be further down. This shows the new one, and Undo.
    LaunchedEffect(job.changes) { if (job.changes > 0) spot.animateScrollTo(0) }
    BackHandler(isTyping) { focus(false) }
    Column(Modifier.widthIn(max = Theme.readableWidth).fillMaxSize().verticalScroll(spot, enabled = !isTyping).testTag("desk")) {
        if (!isTyping) ToolBand(job.kind, 0)
        if (job.desk.words != null) {
            val height = if (isTyping) all - 24.dp else (all * 0.4f).coerceIn(120.dp, 360.dp)
            WritingBox(job, isFocused, Modifier.padding(horizontal = 20.dp, vertical = if (isTyping) 12.dp else 20.dp).fillMaxWidth().height(height), focus)
        }
        if (!isTyping) {
            Column(Modifier.padding(start = 20.dp, top = if (job.desk.words == null) 20.dp else 0.dp, end = 20.dp, bottom = 20.dp), Arrangement.spacedBy(20.dp)) {
                if (job.desk.words != null) TextButtons(job)
                Asked(job)
                Outcome(job, use)
            }
        }
    }
}

/** Between the text and the keyboard: the most important part of the result. */
@Composable
private fun TypingBar(job: DeskJob, done: () -> Unit) = Column(Modifier.background(Theme.background)) {
    Rule()
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(job.made.fact, Modifier.weight(1f).testTag("fact"), style = Theme.bodyStrong, color = Theme.ink, maxLines = 2)
        TextButton(done, Modifier.testTag("done-typing"), shape = RectangleShape) { Text(stringResource(R.string.done), style = Theme.action, color = Theme.ink) }
    }
}

/** Under the text: another one from a file or the clipboard, or none. */
@Composable
private fun TextButtons(job: DeskJob) {
    val context = LocalContext.current
    val file = rememberLauncherForActivityResult(OpenDocument()) { if (it != null) job.take(listOf(it)) }
    Pair(
        { BlockButton(stringResource(R.string.open_a_file), it.testTag("open-file"), R.drawable.ic_folder) { file.launch(arrayOf("text/*", "application/*")) } },
        {
            if (job.before != null) {
                BlockButton(stringResource(R.string.undo), it.testTag("undo"), R.drawable.ic_undo, onClick = job::undo)
            } else if (job.text.isEmpty()) {
                BlockButton(stringResource(R.string.paste), it.testTag("paste"), R.drawable.ic_paste) {
                    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                    val text = (0 until (clip?.itemCount ?: 0)).joinToString("\n") { place -> clip!!.getItemAt(place).coerceToText(context) }
                    if (text.isEmpty()) job.problem = R.string.nothing_to_paste else job.replace(text.replace("\r\n", "\n"))
                }
            } else {
                BlockButton(stringResource(R.string.clear), it.testTag("clear"), R.drawable.ic_close) { job.replace("") }
            }
        },
    )
}

/** What the tool asks for, and its options. */
@Composable
private fun Asked(job: DeskJob) {
    val parts = job.desk.parts(job.answers)
    if (parts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { Parts(job, parts) }
    if (job.desk.options(job.answers).isNotEmpty()) {
        OptionsButton(job.desk.summary(job.answers, LocalResources.current)) { job.open = OPTIONS }
        if (job.open == OPTIONS) {
            FullScreen(R.string.options, { job.open = null }) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("options-list").padding(20.dp), Arrangement.spacedBy(16.dp)) {
                    Parts(job, job.desk.options(job.answers))
                }
                // The result is covered, so this says what the options do.
                if (job.made.fact.isNotEmpty()) {
                    Rule()
                    Text(job.made.fact, Modifier.fillMaxWidth().padding(20.dp).testTag("options-fact"), style = Theme.bodyStrong, color = Theme.ink)
                }
            }
        }
    }
}

private const val OPTIONS = "options"

/** One button that says what is chosen, so options never push the result away, however many a tool has. */
@Composable
fun OptionsButton(summary: String, open: () -> Unit) {
    val name = stringResource(R.string.options)
    BlockButton({
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$name, $summary" }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (!isLargeText) Icon(painterResource(R.drawable.ic_tune), null, tint = Theme.ink)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = Theme.action, color = Theme.ink)
                Text(summary, style = Theme.small, color = Theme.muted)
            }
        }
    }, Modifier.testTag("options"), open)
}

@Composable
private fun Outcome(job: DeskJob, use: (ToolKind, String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
    val made = job.made
    if (job.desk.isSlow && job.isUpdating) {
        Text(stringResource(R.string.one_moment), Modifier.testTag("one-moment").semantics { liveRegion = LiveRegionMode.Polite }, style = Theme.bodyStrong, color = Theme.ink)
        return@Column
    }
    Blocks(job, made.blocks)
    val isEmpty = job.desk.words != null && job.text.isEmpty() && job.desk.document?.let { it in job.desk.parts(job.answers) && job.answers[it] != null } != true
    val isUsable = !isEmpty && !job.isUpdating && made.words?.isEmpty() != true
    if (made.words != null || job.files.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (made.words == null && made.files.isEmpty()) {
                Label(R.string.your_text)
                Text(stringResource(R.string.about_your_text), style = Theme.small, color = Theme.muted)
            }
            WaysOut(job, isUsable)
            if (made.text != null) {
                BlockButton(stringResource(R.string.replace_with_result), Modifier.testTag("replace-text"), R.drawable.ic_text, enabled = isUsable, onClick = job::replaceWithResult)
            }
        }
    }
    val given = if (made.isSecret) "" else made.text ?: made.words?.takeIf { job.desk.words == null } ?: job.text
    val others = if (given.isEmpty()) emptyList() else ToolKind.fitting(listOf("text/plain")) - job.kind
    if (others.isNotEmpty()) UseElsewhere(others, isUsable) { use(it, given) }
    Text(
        stringResource(if (job.desk.words != null) R.string.promise_text else R.string.promise_made), Modifier.testTag("desk-end"), style = Theme.small, color = Theme.muted,
    )
}

@Composable
fun UseElsewhere(kinds: List<ToolKind>, enabled: Boolean = true, use: (ToolKind) -> Unit) = Box {
    var isOpen by remember { mutableStateOf(false) }
    BlockButton(stringResource(R.string.use_elsewhere), Modifier.testTag("use-elsewhere"), R.drawable.ic_use, enabled = enabled) { isOpen = true }
    DropdownMenu(isOpen, { isOpen = false }, shape = RectangleShape) {
        for (kind in kinds) DropdownMenuItem({ Text(kind.name(LocalResources.current), style = Theme.bodyStrong) }, { isOpen = false; use(kind) }, Modifier.testTag("use-in-${kind.slug}"))
    }
}

/** Copy, share and save. */
@Composable
private fun WaysOut(job: DeskJob, enabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val made = job.made
    var copied by remember { mutableStateOf<Int?>(null) }
    var saved by remember { mutableStateOf<Int?>(null) }
    // What is saved is what there was when someone asked for it.
    var asked by remember { mutableStateOf<List<MadeFile>>(emptyList()) }
    fun out(@StringRes failure: Int, work: suspend () -> Unit) = scope.launch {
        try { work() } catch (e: CancellationException) { throw e } catch (_: Exception) { job.problem = failure } // Other apps can fail in any way.
    }
    val toFile = rememberLauncherForActivityResult(CreateDocument(asked.singleOrNull()?.mime ?: "text/plain")) { uri ->
        val file = asked.singleOrNull()
        if (uri != null && file != null) out(R.string.cant_save_files) {
            withContext(Dispatchers.IO) { Exporting.write(context, uri, file.write) }
            saved = job.number
        }
    }
    val toFolder = rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
        val files = asked
        if (tree != null) out(R.string.cant_save_files) {
            withContext(Dispatchers.IO) { Exporting.saveMade(context, files, tree) }
            saved = job.number
        }
    }
    LaunchedEffect(asked) {
        // The launcher only knows the new type after this.
        if (asked.size == 1) toFile.launch(asked[0].name) else if (asked.isNotEmpty()) toFolder.launch(null)
    }
    made.words?.let { words ->
        val isCopied = copied == job.number
        BlockButton(
            stringResource(if (isCopied) R.string.copied else made.copyWords ?: R.string.copy_result), Modifier.testTag("copy").semantics { liveRegion = LiveRegionMode.Polite },
            if (isCopied) R.drawable.ic_check else R.drawable.ic_copy, primary = true, enabled = enabled,
        ) { out(R.string.cant_copy) { Exporting.copy(context, words, made.isSecret); copied = job.number } }
    }
    val share: @Composable (Modifier) -> Unit = {
            OneOf(stringResource(R.string.share), it, "share", R.drawable.ic_share, enabled, job.files) { files ->
                val words = made.words ?: job.text.takeIf { made.files.isEmpty() }
                if (made.files.isEmpty() && words != null && words.length < 100_000) {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words), null))
                } else out(R.string.cant_save) { Exporting.share(context, job.write(files), files.map { file -> file.mime }) }
            }
    }
    val save: @Composable (Modifier) -> Unit = {
            val isSaved = saved == job.number
            OneOf(stringResource(if (isSaved) R.string.saved_to_files else R.string.save_to_files), it, "save-to-files", if (isSaved) R.drawable.ic_check else R.drawable.ic_folder, enabled, job.files) { asked = it.toList() }
    }
    if (made.canShare && made.canSave) Pair(share, save) else if (made.canShare) share(Modifier.fillMaxWidth()) else if (made.canSave) save(Modifier.fillMaxWidth())
}

/** A button for all the files, or a menu if they are the same thing in several kinds. */
@Composable
private fun OneOf(text: String, modifier: Modifier, tag: String, symbol: Int, enabled: Boolean, files: List<MadeFile>, choose: (List<MadeFile>) -> Unit) = Box(modifier) {
    var isOpen by remember { mutableStateOf(false) }
    val hasKinds = files.size > 1 && files.all { it.label != null }
    BlockButton(text, Modifier.testTag(tag), symbol, enabled = enabled) { if (hasKinds) isOpen = true else choose(files) }
    DropdownMenu(isOpen, { isOpen = false }, shape = RectangleShape) {
        files.forEachIndexed { index, file ->
            DropdownMenuItem({ Text(file.label?.let { stringResource(it) } ?: file.name, style = Theme.bodyStrong) }, { isOpen = false; choose(listOf(file)) }, Modifier.testTag("$tag-$index"))
        }
    }
}
