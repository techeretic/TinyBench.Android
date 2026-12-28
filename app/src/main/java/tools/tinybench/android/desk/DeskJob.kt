package tools.tinybench.android.desk

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.DraftFile
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.PdfSearch
import tools.tinybench.android.core.Workspace
import tools.tinybench.android.core.text.TextFile
import tools.tinybench.android.core.text.TextProblem
import tools.tinybench.android.job.Terms
import tools.tinybench.android.job.ToolKind

/** One job with a [Desk]. What someone types is only in memory, goes with the job, and is never logged. */
class DeskJob(val kind: ToolKind, private val context: Context, parent: CoroutineScope) {
    val desk: Desk = kind.desk ?: error("$kind works on files")
    /** Not compared: that would hold up typing in a long text. */
    var answers by mutableStateOf(desk.begin(), referentialEqualityPolicy())
        private set
    val text get() = desk.words?.let { answers[it] }.orEmpty()
    /** Goes up when the text was changed by anything but typing, so the box shows it. */
    var changes by mutableIntStateOf(0)
        private set
    /** The answers before the text was cleared or replaced, until someone types again. */
    var before by mutableStateOf<Answers?>(null, referentialEqualityPolicy())
        private set
    private var after: Answers? = null
    /** The file the text came from. */
    var name by mutableStateOf<String?>(null)
        private set
    var made by mutableStateOf(Made(), referentialEqualityPolicy())
        private set
    /** Goes up with each result. */
    var number by mutableIntStateOf(0)
        private set
    /** The result is of older answers. Not said before it takes a moment, unless the text is long. */
    var isUpdating by mutableStateOf(false)
        private set
    var isReading by mutableStateOf(false)
        private set
    /** Where to go on with a file, and what to do with it there. */
    var handOver by mutableStateOf<HandOver?>(null)
    @get:StringRes var problem by mutableStateOf<Int?>(null)
    /** What is open over the screen, kept here so that it stays when the phone turns. */
    var open by mutableStateOf<String?>(null)
    /** Goes up with every change, and says of which one the result is. */
    private var edits = 0
    private var madeOf = -1
    /** The result is of what someone typed and chose last. */
    val isSettled get() = !isReading && madeOf == edits

    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext.job))
    private val workspace by lazy { hasFiles = true; Workspace(context) }
    private var hasFiles = false
    private var making: Job? = null

    /** Null for a tool that keeps nothing. */
    private val draft = if (desk.keepsDraft) DraftFile(context) else null
    /** The answers someone would not want to give again. */
    private val kept = DraftFile(File(context.noBackupFilesDir, "${kind.slug}.txt"))
    private var unkept: Pair<String, Int>? = null
    private var keeping: Job? = null
    private var unsaved: Pair<String, Int>? = null
    private var saving: Job? = null
    var isDraftUnreadable by mutableStateOf(false)
        private set
    var isDraftNotSaved by mutableStateOf(false)
        private set
    /** A text that came in while there was a draft. Nothing happens to either until someone chooses. */
    var offered by mutableStateOf<Pair<String, String?>?>(null)
        private set

    init {
        // It is small and on the device, and nothing may be typed before it is there.
        if (draft != null) try { draft.read()?.let { answers = answers.with(desk.words!!, it) } } catch (_: IOException) { isDraftUnreadable = true }
        else if (desk.toKeep(answers) != null) try { kept.read()?.let { answers = desk.fromKept(it) } } catch (_: Exception) { } // Then it starts anew.
        update()
    }

    /** Soon after someone stops typing. */
    private fun keep() {
        if (draft == null || isDraftUnreadable) return
        unsaved = text to draft.nextNumber()
        saving?.cancel()
        saving = scope.launch { delay(500); withContext(NonCancellable + Dispatchers.IO) { save() }.let { isDraftNotSaved = !it } }
    }

    private fun save(): Boolean {
        val (text, number) = unsaved ?: return true
        return try { draft?.write(text, number); true } catch (_: IOException) { false }
    }

    private fun keepAnswers() {
        val text = desk.toKeep(answers) ?: return
        if (unkept?.first == text) return
        unkept = text to kept.nextNumber()
        keeping?.cancel()
        keeping = scope.launch { delay(500); withContext(NonCancellable + Dispatchers.IO) { writeAnswers() } }
    }

    private fun writeAnswers() { unkept?.let { (text, number) -> try { kept.write(text, number) } catch (_: IOException) { } } }

    /** Before Android may stop the app. */
    fun saveNow() { writeAnswers(); if (draft != null && !isDraftUnreadable) isDraftNotSaved = !save() }

    fun deleteDraft() {
        try { draft?.write("", draft.nextNumber()) } catch (_: IOException) { problem = R.string.cant_delete_draft; return }
        unsaved = null
        isDraftUnreadable = false
        isDraftNotSaved = false
        saving?.cancel()
        desk.words?.let { answers = answers.with(it, "") }
        before = null
        name = null
        changes++
        update()
    }

    /** A text from another tool or app. */
    fun receive(text: String, name: String? = null) { if (draft != null && (this.text.isNotEmpty() || isDraftUnreadable)) offered = text to name else replace(text, name) }

    enum class Decision { ADD, REPLACE, KEEP }

    fun decide(decision: Decision) {
        val (text, name) = offered ?: return
        offered = null
        when (decision) {
            Decision.ADD -> replace(this.text.trimEnd() + "\n\n" + text, this.name)
            Decision.REPLACE -> replace(text, name)
            Decision.KEEP -> Unit
        }
    }

    fun close() {
        saveNow()
        scope.coroutineContext.job.invokeOnCompletion { if (hasFiles) workspace.delete() }
        scope.cancel()
    }

    fun <T> set(field: Field<T>, value: T) = change { it.with(field, value) }

    val isKeeping get() = desk.toKeep(answers) != null

    /** Everything as at first, but for what the tool keeps for the next time. */
    fun startOver() {
        change(desk::afterStartingOver)
        before = null
        changes++
        writeAnswers()
    }

    fun change(to: (Answers) -> Answers) {
        val old = text
        answers = desk.settled(to(answers))
        // A sample, say. The box only takes another text when it is told.
        if (desk.words != null && text != old) { before = null; changes++ }
        keepAnswers()
        update()
    }

    fun typed(text: String) {
        val words = desk.words ?: return
        before = null
        if (text.isEmpty()) name = null
        answers = answers.with(words, text)
        keep()
        update()
    }

    /** Another text in its place, which can be undone. */
    fun replace(text: String, name: String? = null, options: (Answers) -> Answers = { it }) {
        val words = desk.words ?: return change { all -> desk.shared?.let { all.with(it, text) } ?: all }
        before = answers.takeIf { it[words].isNotEmpty() }
        answers = options(answers.with(words, text))
        after = answers
        this.name = name
        changes++
        keep()
        update()
    }

    fun undo() {
        val old = before ?: return
        val words = desk.words ?: return
        // The choices only go back if nobody made others in the meantime.
        answers = if (after?.isSame(answers, words) == true) old else answers.with(words, old[words])
        before = null
        changes++
        keep()
        update()
    }

    /** Puts the result in the box. Not if it is of an older text. */
    fun replaceWithResult() {
        val text = made.text ?: return
        if (madeOf == edits) replace(text, name, desk::afterReplacing)
    }

    /** One of several results in the box. What someone types in the meantime is never lost. */
    fun replaceWith(version: Block.Version) {
        val edit = edits
        scope.launch {
            val words = withContext(Dispatchers.Default) { version.words { ensureActive() } }
            if (edit == edits) replace(words, name)
        }
    }

    /** All of one result, for Copy. */
    suspend fun words(of: Block.Version): String = withContext(Dispatchers.Default) { of.words { ensureActive() } }

    /** Several files become one text. */
    fun take(files: List<Uri>): Job {
        desk.document?.let { if (files.size == 1 && desk.opensDocument) return pick(it, files[0]) }
        isReading = true
        return scope.launch {
            try {
                val (text, first) = withContext(Dispatchers.IO) {
                    val names = files.map(workspace::nameOf)
                    val texts = files.mapIndexed { index, uri ->
                        val file = workspace.bringIn(uri, names[index])
                        try { desk.textOf(file) ?: TextFile.read(file) } finally { file.parentFile?.deleteRecursively() }
                    }
                    texts.joinToString("\n\n") to names.first()
                }
                receive(text, first)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Refused) {
                problem = e.words
            } catch (e: TextProblem) {
                problem = when (e.kind) {
                    TextProblem.Kind.NOT_TEXT -> R.string.not_text
                    TextProblem.Kind.TOO_BIG -> R.string.text_too_long
                    TextProblem.Kind.UNREADABLE -> R.string.cant_open_file
                }
            } catch (_: Exception) { // Other apps' files can fail in any way.
                problem = R.string.cant_open_file
            } finally {
                isReading = false
            }
        }
    }

    /** Copies in a file that isn't read as text. */
    fun pick(field: Document, uri: Uri): Job {
        isReading = true
        return scope.launch {
            try {
                val (picked, taken) = withContext(Dispatchers.IO) {
                    val name = workspace.nameOf(uri)
                    val file = workspace.bringIn(uri, name)
                    try { Picked(name, file, desk.read(field, name, file)) to desk.taken(field, file) } catch (e: Exception) { file.parentFile?.deleteRecursively(); throw e }
                }
                if (taken != null) {
                    picked.file.parentFile?.deleteRecursively()
                    change(taken)
                    return@launch
                }
                val old = answers[field]
                val reader = making
                change { desk.withFile(it, field, picked) }
                reader?.join()
                old?.file?.parentFile?.deleteRecursively()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Refused) {
                problem = e.words
            } catch (_: Exception) {
                problem = R.string.cant_open_file
            } finally {
                isReading = false
            }
        }
    }

    /** What the result is called when it is saved. */
    val files: List<MadeFile> get() = made.files.ifEmpty {
        val words = made.saved ?: made.words ?: return@ifEmpty if (desk.words != null) listOf(textFile(text, "txt", made.fileWord)) else emptyList()
        listOf(textFile(words, made.ending, made.fileWord))
    }

    private fun textFile(text: String, ending: String, word: String): MadeFile {
        val title = name?.let { FileName.adding(Terms(context).of(word), it) } ?: FileName.clean(kind.name(context.resources), ending)
        return MadeFile("$title.$ending", TYPES[ending] ?: "text/plain", text.toByteArray())
    }

    /** Written out, for another app. */
    suspend fun write(files: List<MadeFile>): List<File> = withContext(Dispatchers.IO) {
        files.map { made -> workspace.newFile(made.name).also { file -> file.outputStream().use(made.write) } }
    }

    fun tick() {
        val next = desk.ticked(answers)
        if (next !== answers) change { next } else update(isTick = true)
    }

    /** Works out the result again. Only the newest answers count. */
    private fun update(isTick: Boolean = false) {
        val edit = if (isTick) edits else ++edits
        making?.cancel()
        val given = answers
        // Long texts wait for a pause in the typing.
        val isLong = text.length > 20_000
        if (!isTick) isUpdating = isLong
        making = scope.launch {
            if (isLong) delay(250)
            val waiting = launch { delay(300); if (!isTick) isUpdating = true }
            val new = withContext(Dispatchers.Default) { desk.make(given, Work(context.resources) { ensureActive() }) }
            waiting.cancel()
            // What someone just copied is still the same a second later.
            val isSame = isTick && new.words != null && new.words == made.words
            made = new
            madeOf = edit
            if (!isSame) number++
            isUpdating = false
        }
    }

    private companion object {
        val TYPES = mapOf(
            "html" to "text/html", "css" to "text/css", "csv" to "text/csv", "json" to "application/json", "xml" to "text/xml", "svg" to "image/svg+xml", "md" to "text/markdown", "yaml" to "application/yaml", "sql" to "application/sql", "js" to "text/javascript", "ts" to "text/plain", "py" to "text/x-python",
        )
    }
}

/** A PDF for Redact PDF, with what to box and what it says there. [missing] is how much couldn't be found on its page. */
class HandOver(val file: File, val found: PdfSearch.Found, val words: List<String>, val missing: Int)
