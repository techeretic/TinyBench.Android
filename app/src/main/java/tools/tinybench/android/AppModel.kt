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
import tools.tinybench.android.job.ToolCategory
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind

enum class Place { TOOLS, FILES, SETTINGS }

/** Where someone is in the app, and the job they have open. */
class AppModel(app: Application) : AndroidViewModel(app) {
    var place by mutableStateOf(Place.TOOLS)

    /** The groups of tools that are unfolded on the home screen. */
    var unfolded by mutableStateOf<Set<ToolCategory>>(emptySet())
    var job by mutableStateOf<ToolJob?>(null)
        private set

    /** Files waiting for a tool to be chosen. */
    var picked by mutableStateOf<List<Uri>>(emptyList())

    init {
        Workspace.removeLeftovers(app)
        PdfFiles.start(app)
    }

    fun open(kind: ToolKind, files: List<Uri> = emptyList()) {
        job?.close()
        picked = emptyList()
        job = ToolJob(kind, getApplication(), viewModelScope).also { it.add(files) }
    }

    /** Goes on with the results of a job in another tool. They are copied before the folder they are in goes. */
    fun use(old: ToolJob, kind: ToolKind) {
        val new = ToolJob(kind, getApplication(), viewModelScope)
        val copies = new.add(old.outputs.map { Uri.fromFile(it.file) })
        job = new
        viewModelScope.launch { try { copies.joinAll() } finally { old.close() } }
    }

    /** Going back ends the job. */
    fun closeJob() {
        job?.close()
        job = null
    }

    override fun onCleared() { job?.close() }
}
