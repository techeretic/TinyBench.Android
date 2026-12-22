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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.ImageCompressor
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.ImageSummary
import tools.tinybench.android.core.Workspace

/** A file to look at: something that was added, or a result with the photo it was made from. */
data class ViewedFile(val file: File, val name: String, val original: File? = null)

/** One job with one tool, from choosing files to the finished ones. */
class ToolJob(val kind: ToolKind, private val context: Context, parent: CoroutineScope) {
    sealed interface State {
        data object Reading : State
        data class Ready(val image: ImageSummary) : State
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
    )

    data class Output(
        val file: File,
        val format: ImageFormat,
        val thumbnail: Bitmap?,
        val source: File,
        @param:StringRes val note: Int?,
        val id: String = UUID.randomUUID().toString(),
    ) {
        val bytes = file.length()
        val sourceBytes = source.length()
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
    val isFinished get() = outputs.isNotEmpty()
    val canRun get() = !isWorking && items.isNotEmpty() && items.all { it.state is State.Ready }

    private val workspace = Workspace(context)
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext.job))
    private var running: Job? = null

    /** Ends the job. Its files go once nothing uses them any more. */
    fun close() {
        scope.coroutineContext.job.invokeOnCompletion { workspace.delete() }
        scope.cancel()
    }

    /** Copies the files in and reads them. Slow files don't hold up the others. */
    fun add(uris: List<Uri>) = uris.forEach { uri ->
        val item = Item(name = "")
        items += item
        scope.launch {
            try {
                val name = withContext(Dispatchers.IO) { workspace.nameOf(uri) }
                update(item.id) { it.copy(name = name) }
                val file = withContext(Dispatchers.IO) { workspace.bringIn(uri, name) }
                val image = withContext(Dispatchers.IO) { ImageFiles.inspect(file) }
                update(item.id) { it.copy(file = file, state = State.Ready(image)) }
                val small = withContext(Dispatchers.Default) { runCatching { ImageFiles.picture(file, THUMBNAIL) }.getOrNull() }
                update(item.id) { it.copy(thumbnail = small) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { // Other apps' files can fail in any way.
                update(item.id) { it.copy(state = State.Failed(R.string.cant_read)) }
            }
        }
    }

    fun remove(id: String) { items.removeAll { it.id == id } }

    fun cancel() { running?.cancel() }

    /** Back to the files and options. */
    fun editAgain() = outputs.clear()

    /** One file at a time: photos are big. */
    fun run() {
        if (!canRun) return
        isWorking = true
        done = 0
        items.indices.forEach { items[it] = items[it].copy(trouble = null) }
        val chosen = options
        running = scope.launch {
            try {
                val made = mutableListOf<Output>()
                for (item in items.toList()) {
                    val file = item.file ?: continue
                    try {
                        made += withContext(Dispatchers.Default) { one(item, file, chosen, made.mapTo(HashSet()) { it.file.name }) }
                    } catch (e: ImageProblem) {
                        update(item.id) { it.copy(trouble = describe(e)) }
                    } catch (_: IOException) {
                        update(item.id) { it.copy(trouble = R.string.cant_save) }
                    }
                    ensureActive()
                    done++
                }
                show(made)
            } finally {
                isWorking = false
            }
        }
    }

    private fun one(item: Item, file: File, options: ToolOptions, taken: Set<String>): Output = when (kind) {
        ToolKind.COMPRESS -> {
            val image = (item.state as State.Ready).image
            if (!ImageFiles.fits(image, options.longest, memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
            val result = ImageCompressor.compress(file, options.compressTo, options.shrink.quality, options.longest) { ending ->
                val plain = FileName.clean(FileName.withoutExtension(item.name), ending)
                workspace.newFile(FileName.unique(plain, ending, taken))
            }
            Output(
                result.file, result.format, runCatching { ImageFiles.picture(result.file, PREVIEW) }.getOrNull(), file,
                if (result.isSmaller) null else R.string.already_small,
            )
        }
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

    private companion object {
        const val THUMBNAIL = 200
        const val PREVIEW = 900
    }
}
