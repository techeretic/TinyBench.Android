package tools.tinybench.android

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.Workspace
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind

enum class Place { TOOLS, FILES, SETTINGS }

/** Where someone is in the app, and the job they have open. */
class AppModel(app: Application) : AndroidViewModel(app) {
    var place by mutableStateOf(Place.TOOLS)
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

    /** Going back ends the job. */
    fun closeJob() {
        job?.close()
        job = null
    }

    override fun onCleared() { job?.close() }
}
