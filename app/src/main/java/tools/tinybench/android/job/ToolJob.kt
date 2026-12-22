package tools.tinybench.android.job

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.ImageCompressor
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.ImageSummary
import tools.tinybench.android.core.PageArrangement
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfSummary
import tools.tinybench.android.core.RangeProblem
import tools.tinybench.android.core.Workspace

/** A file to look at: something that was added, or a result with the photo it was made from. */
data class ViewedFile(val file: File, val name: String, val original: File? = null, val isPdf: Boolean = false, val page: Int = 0)

/** One job with one tool, from choosing files to the finished ones. */
class ToolJob(val kind: ToolKind, private val context: Context, parent: CoroutineScope) {
    sealed interface State {
        data object Reading : State
        data class Photo(val summary: ImageSummary) : State
        data class Pdf(val summary: PdfSummary) : State
        data class Failed(@param:StringRes val reason: Int) : State
    }

    data class Item(
        val name: String,
        val id: String = UUID.randomUUID().toString(),
        val file: File? = null,
        val state: State = State.Reading,
        val thumbnail: Bitmap? = null,
        /** Why the last run couldn't do this one. */
        @param:StringRes val trouble: Int? = null,
    ) {
        val isReady get() = state is State.Photo || state is State.Pdf
    }

    data class Output(
        val file: File,
        val mime: String,
        val thumbnail: Bitmap?,
        /** What it was made from, when that is one file. */
        val source: File? = null,
        val pages: Int? = null,
        @param:StringRes val note: Int? = null,
        val id: String = UUID.randomUUID().toString(),
    ) {
        val bytes = file.length()
        val sourceBytes = source?.length()
    }

    /** What the choices come down to. */
    sealed interface Plan {
        /** Files to make, or pages to turn. */
        data class Count(val count: Int) : Plan
        data class Wrong(val problem: RangeProblem, val file: String) : Plan
    }

    /** [missed] is how many files could not be done, when others could. Then [text] is not shown. */
    data class Problem(@param:StringRes val text: Int, val missed: Int = 0)

    val items = mutableStateListOf<Item>()
    val outputs = mutableStateListOf<Output>()
    var options by mutableStateOf(ToolOptions())
    var problem by mutableStateOf<Problem?>(null)
    /** Kept here and not on the screen, which Android makes again when the phone turns. */
    var viewing by mutableStateOf<ViewedFile?>(null)
    var isWorking by mutableStateOf(false)
        private set
    var done by mutableIntStateOf(0)
        private set
    val pages get() = items.sumOf { (it.state as? State.Pdf)?.summary?.pages ?: 0 }
    val isFinished get() = outputs.isNotEmpty()
    val canRun get() = !isWorking && items.size >= kind.fewest && items.all { it.isReady } && when (kind) {
        ToolKind.SPLIT, ToolKind.ROTATE -> (plan as? Plan.Count)?.let { it.count > 0 } == true
        ToolKind.ORGANIZE -> arrangement != null
        else -> true
    }

    /** The pages of the one file, while someone rearranges them. */
    var arrangement by mutableStateOf<PageArrangement?>(null)

    /** How many files or pages these choices come to, or what is wrong with them. Null before any file is read. */
    val plan: Plan? get() {
        var total: Int? = null
        for (item in items) {
            val summary = (item.state as? State.Pdf)?.summary ?: continue
            try {
                val count = when (kind) {
                    ToolKind.SPLIT -> options.split.parts(summary.pages).size
                    ToolKind.ROTATE -> options.turned.pages(summary).size
                    else -> return null
                }
                total = (total ?: 0) + count
            } catch (e: RangeProblem) {
                return Plan.Wrong(e, item.name)
            }
        }
        return total?.let { Plan.Count(it) }
    }
    private val workspace = Workspace(context)
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext.job))
    private var running: Job? = null

    /** Ends the job. Its files go once nothing uses them any more. */
    fun close() {
        scope.coroutineContext.job.invokeOnCompletion { workspace.delete() }
        scope.cancel()
    }

    /** Copies the files in and reads them. Slow files don't hold up the others. */
    fun add(uris: List<Uri>) {
        if (kind.takesOne && uris.isNotEmpty()) {
            items.clear()
            arrangement = null
        }
        uris.forEach(::add)
    }

    private fun add(uri: Uri) {
        val item = Item(name = "")
        items += item
        scope.launch {
            try {
                val name = withContext(Dispatchers.IO) { workspace.nameOf(uri) }
                update(item.id) { it.copy(name = name) }
                val file = withContext(Dispatchers.IO) { workspace.bringIn(uri, name) }
                val state = withContext(Dispatchers.IO) {
                    if (kind.takesPdfs) State.Pdf(PdfFiles.inspect(file)) else State.Photo(ImageFiles.inspect(file))
                }
                update(item.id) { it.copy(file = file, state = state) }
                if (kind == ToolKind.ORGANIZE && state is State.Pdf && items.any { it.id == item.id }) {
                    arrangement = PageArrangement(state.summary.pages)
                }
                val small = withContext(Dispatchers.Default) {
                    runCatching { if (kind.takesPdfs) PdfFiles.firstPage(file, THUMBNAIL) else ImageFiles.picture(file, THUMBNAIL) }.getOrNull()
                }
                update(item.id) { it.copy(thumbnail = small) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PdfProblem) {
                update(item.id) { it.copy(state = State.Failed(describe(e))) }
            } catch (_: Exception) { // Other apps' files can fail in any way.
                update(item.id) { it.copy(state = State.Failed(R.string.cant_read)) }
            }
        }
    }

    fun move(id: String, by: Int) {
        val from = items.indexOfFirst { it.id == id }
        if (!isWorking && from >= 0 && from + by in items.indices) items.add(from + by, items.removeAt(from))
    }

    fun remove(id: String) {
        items.removeAll { it.id == id }
        if (items.isEmpty()) arrangement = null
    }

    fun cancel() { running?.cancel() }

    /** Back to the files and options. */
    fun editAgain() = outputs.clear()

    /** [extracting] makes a PDF of only the selected pages. */
    fun run(extracting: Boolean = false) {
        if (!canRun) return
        isWorking = true
        done = 0
        items.indices.forEach { items[it] = items[it].copy(trouble = null) }
        val chosen = options
        running = scope.launch {
            try {
                if (kind.joins) join() else each(chosen, extracting)
            } catch (e: PdfProblem) {
                problem = Problem(describe(e))
            } catch (_: IOException) {
                problem = Problem(R.string.cant_save)
            } finally {
                isWorking = false
            }
        }
    }

    private suspend fun join() {
        val files = items.mapNotNull { it.file }
        val name = "${FileName.adding("merged", items[0].name)}.pdf"
        val made = withContext(Dispatchers.IO) {
            val output = workspace.newFile(name)
            var started = 0
            val summary = PdfFiles.merge(files, output) {
                ensureActive()
                done = started++
            }
            Output(output, ToolKind.PDF, runCatching { PdfFiles.firstPage(output, PREVIEW) }.getOrNull(), pages = summary.pages)
        }
        show(listOf(made))
    }

    /** One file at a time: photos are big. */
    private suspend fun each(chosen: ToolOptions, extracting: Boolean) {
        val made = mutableListOf<Output>()
        for (item in items.toList()) {
            val file = item.file ?: continue
            try {
                val taken = made.mapTo(HashSet()) { it.file.name }
                made += withContext(Dispatchers.Default) {
                    if (kind.takesPdfs) pdfs(item, file, chosen, extracting, taken) { ensureActive() } else listOf(photo(item, file, chosen, taken))
                }
            } catch (e: ImageProblem) {
                update(item.id) { it.copy(trouble = describe(e)) }
            } catch (e: PdfProblem) {
                update(item.id) { it.copy(trouble = describe(e)) }
            } catch (_: IOException) {
                update(item.id) { it.copy(trouble = R.string.cant_save) }
            }
            currentCoroutineContext().ensureActive()
            done++
        }
        show(made)
    }

    private fun pdfs(
        item: Item, file: File, options: ToolOptions, extracting: Boolean, taken: MutableSet<String>, goOn: () -> Unit,
    ): List<Output> {
        val summary = (item.state as State.Pdf).summary
        fun place(name: String) = FileName.unique(name, "pdf", taken).let { taken += it; workspace.newFile(it) }
        fun output(file: File, summary: PdfSummary, @StringRes note: Int? = null) =
            Output(file, ToolKind.PDF, runCatching { PdfFiles.firstPage(file, PREVIEW) }.getOrNull(), pages = summary.pages, note = note)
        return when (kind) {
            ToolKind.SPLIT -> {
                val made = PdfFiles.split(
                    file, options.split.parts(summary.pages),
                    { part -> place(FileName.adding(FileName.pages(part, summary.pages), item.name)) }, goOn,
                )
                // There can be hundreds, so a list draws its pictures when they are needed.
                made.singleOrNull()?.let { listOf(output(it.first, it.second)) }
                    ?: made.map { Output(it.first, ToolKind.PDF, null, pages = it.second.pages) }
            }
            ToolKind.ROTATE -> {
                val pages = options.turned.pages(summary)
                // Among several files, some can have no page to turn.
                val plain = FileName.clean(FileName.withoutExtension(item.name), "pdf")
                val to = place(if (pages.isEmpty()) plain else FileName.adding("rotated", item.name))
                val made = PdfFiles.rotate(file, pages, options.turn.degrees, to, goOn)
                listOf(output(to, made, if (pages.isEmpty()) R.string.none_sideways else null))
            }
            ToolKind.ORGANIZE -> {
                val arranged = arrangement ?: throw PdfProblem(PdfProblem.Kind.EMPTY)
                val to = place(FileName.adding(if (extracting) "extracted" else "organized", item.name))
                listOf(output(to, PdfFiles.organize(file, if (extracting) arranged.selected else arranged.pages, to, goOn)))
            }
            ToolKind.MERGE, ToolKind.COMPRESS -> error("not made one PDF at a time")
        }
    }

    private fun photo(item: Item, file: File, options: ToolOptions, taken: Set<String>): Output {
        val image = (item.state as State.Photo).summary
        if (!ImageFiles.fits(image, options.longest, memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
        val result = ImageCompressor.compress(file, options.compressTo, options.shrink.quality, options.longest) { ending ->
            val plain = FileName.clean(FileName.withoutExtension(item.name), ending)
            workspace.newFile(FileName.unique(plain, ending, taken))
        }
        return Output(
            result.file, result.format.mime, runCatching { ImageFiles.picture(result.file, PREVIEW) }.getOrNull(), file,
            note = if (result.isSmaller) null else R.string.already_small,
        )
    }

    private fun show(made: List<Output>) {
        outputs.clear()
        outputs += made
        val missed = items.count { it.trouble != null }
        problem = when {
            made.isEmpty() -> Problem(items.singleOrNull()?.trouble ?: R.string.none_done)
            missed > 0 -> Problem(R.string.none_done, missed)
            else -> null
        }
    }

    /** Gives a finished file the name someone typed, so sharing and saving both use it. */
    fun rename(id: String, typed: String): String? {
        val index = outputs.indexOfFirst { it.id == id }
        if (index < 0) return null
        val file = outputs[index].file
        val target = File(file.parentFile, "${FileName.clean(typed, file.extension)}.${file.extension}")
        if (target != file) {
            // Its folder holds only this file, so nothing can be overwritten.
            if (file.renameTo(target)) outputs[index] = outputs[index].copy(file = target) else problem = Problem(R.string.bad_name)
        }
        return FileName.withoutExtension(outputs[index].file.name)
    }

    private fun update(id: String, change: (Item) -> Item) {
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) items[index] = change(items[index])
    }

    /** What Android can give before it starts closing apps. */
    private fun memory(): Long = ActivityManager.MemoryInfo()
        .also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.run { availMem - threshold }

    private fun describe(e: ImageProblem) = when (e.kind) {
        ImageProblem.Kind.UNREADABLE -> R.string.cant_read_short
        ImageProblem.Kind.TOO_BIG -> R.string.photo_too_big
        ImageProblem.Kind.COULD_NOT_SAVE -> R.string.cant_save
    }

    private fun describe(e: PdfProblem) = when (e.kind) {
        PdfProblem.Kind.UNREADABLE -> R.string.cant_read
        PdfProblem.Kind.PROTECTED -> R.string.pdf_protected
        PdfProblem.Kind.EMPTY -> R.string.pdf_empty
        PdfProblem.Kind.TOO_BIG -> R.string.pdf_too_big
        PdfProblem.Kind.COULD_NOT_SAVE -> R.string.cant_save
    }

    private companion object {
        const val THUMBNAIL = 200
        const val PREVIEW = 900
    }
}
