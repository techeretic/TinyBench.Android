package tools.tinybench.android

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.Workspace
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.job.ToolCategory
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind
import tools.tinybench.android.ui.GalleryView

enum class Place { TOOLS, GALLERY, FILES, SETTINGS }

/** Where someone is in the app, and the job they have open. */
class AppModel(app: Application) : AndroidViewModel(app) {
    var place by mutableStateOf(Place.TOOLS)

    /** The groups of tools that are unfolded on the home screen. */
    var unfolded by mutableStateOf<Set<ToolCategory>>(emptySet())
    var job by mutableStateOf<ToolJob?>(null)
        private set
    /** The job of a tool that works on typed text. Only one of the two is open. */
    var desk by mutableStateOf<DeskJob?>(null)
        private set

    /** What is chosen and open in the gallery. */
    val galleryView = GalleryView()

    /** Files waiting for a tool to be chosen. */
    var picked by mutableStateOf<List<Uri>>(emptyList())
    /** Or a text that another app shared. */
    var pickedText by mutableStateOf("")

    init {
        Workspace.removeLeftovers(app)
        PdfFiles.start(app)
    }

    fun open(kind: ToolKind, files: List<Uri> = emptyList(), text: String = "") {
        closeJob()
        picked = emptyList()
        pickedText = ""
        if (kind.desk == null) { job = ToolJob(kind, getApplication(), viewModelScope).also { it.add(files) }; return }
        desk = DeskJob(kind, getApplication(), viewModelScope).also { if (files.isNotEmpty()) it.take(files) else if (text.isNotEmpty()) it.receive(text) }
    }

    /** Goes on with the results of a job in another tool. They are copied before the folder they are in goes. */
    fun use(old: ToolJob, kind: ToolKind) {
        val results = old.outputs.map { Uri.fromFile(it.file) }
        val copies = if (kind.desk == null) {
            val new = ToolJob(kind, getApplication(), viewModelScope)
            new.add(results).also { job = new }
        } else {
            val new = DeskJob(kind, getApplication(), viewModelScope)
            listOf(new.take(results)).also { job = null; desk = new }
        }
        viewModelScope.launch { try { copies.joinAll() } finally { old.close() } }
    }

    /** Goes on in Redact PDF, with boxes over what was found. */
    fun redact(old: DeskJob) {
        val over = old.handOver ?: return
        old.handOver = null
        val new = ToolJob(ToolKind.REDACT, getApplication(), viewModelScope).also { it.boxes = over }
        val copies = new.add(listOf(Uri.fromFile(over.file)))
        desk = null
        job = new
        viewModelScope.launch { try { copies.joinAll() } finally { old.close() } }
    }

    /** Going back ends the job. */
    fun closeJob() {
        job?.close()
        job = null
        desk?.close()
        desk = null
    }

    override fun onCleared() = closeJob()
}
