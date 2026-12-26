package tools.tinybench.android.ui

import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import tools.tinybench.android.R
import tools.tinybench.android.core.Model
import tools.tinybench.android.core.Upscaler
import tools.tinybench.android.job.ModelShelf
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind
import tools.tinybench.android.job.ToolOptions

/** Android's file picker, in Downloads, where the browser put the model. */
private class OpenDownload : OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input)
        .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"))
}

/** What a tool still needs, how large it is, and how to get it. The app has no internet, so the browser downloads it. */
@Composable
fun ModelsNeeded(job: ToolJob) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    for (model in job.missing) ModelNeeded(job, model)
}

@Composable
private fun ModelNeeded(job: ToolJob, model: Model) = Column(
    Modifier.fillMaxWidth().background(Theme.surface).border(Theme.rule, Theme.ink).padding(16.dp).testTag("model-${model.name}"), Arrangement.spacedBy(12.dp),
) {
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val size = Formatter.formatShortFileSize(LocalContext.current, model.bytes)
    val picker = rememberLauncherForActivityResult(remember { OpenDownload() }) { if (it != null) scope.launch { job.takeModel(it, model) } }
    Text(stringResource(R.string.needs_model, stringResource(model.title), size), style = Theme.bodyStrong, color = Theme.ink)
    Text(stringResource(R.string.model_steps, Model.HOST), style = Theme.body, color = Theme.ink)
    if (job.kind == ToolKind.COVER_FACES) Text(stringResource(R.string.without_model), style = Theme.body, color = Theme.ink)
    BlockButton(stringResource(R.string.download_model, size), Modifier.testTag("download-${model.name}"), R.drawable.ic_save, primary = true) {
        try { browser.openUri(model.address) } catch (_: IllegalArgumentException) { job.problem = ToolJob.Problem(R.string.no_browser) }
    }
    BlockButton(stringResource(R.string.choose_model), Modifier.testTag("choose-${model.name}"), R.drawable.ic_folder) { picker.launch(arrayOf("*/*")) }
    Text(stringResource(R.string.model_source, model.fileName, model.source, model.license), style = Theme.small, color = Theme.muted)
}

/** In Settings: the models that are kept, each with a button to delete it. */
@Composable
fun SavedModels() = Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
    val context = LocalContext.current
    val shelf = remember { ModelShelf.of(context) }
    var asked by remember { mutableStateOf<Model?>(null) }
    Text(stringResource(if (shelf.ready.isEmpty()) R.string.no_models else R.string.models_kept), style = Theme.body, color = Theme.ink)
    for (model in shelf.ready) {
        val name = stringResource(model.title)
        Row(Modifier.fillMaxWidth().testTag("saved-${model.name}"), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = Theme.bodyStrong, color = Theme.ink)
                Text(stringResource(R.string.model_about, Formatter.formatShortFileSize(context, model.bytes), model.source, model.license), style = Theme.small, color = Theme.muted)
            }
            SymbolButton(R.drawable.ic_delete, stringResource(R.string.remove, name)) { if (asked == model) shelf.remove(model) else asked = model }
        }
        if (asked == model) Text(stringResource(R.string.tap_again_to_delete), Modifier.testTag("delete-again"), style = Theme.small, color = Theme.danger)
    }
}

@Composable
fun UpscaleOptions(job: ToolJob, set: (ToolOptions) -> Unit) {
    val options = job.options
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choices(stringResource(R.string.kind_of_image), Upscaler.Kind.entries, options.upscaler, { stringResource(it.title) }) { set(options.copy(upscaler = it)) }
        Text(stringResource(options.upscaler.note), style = Theme.small, color = Theme.muted)
    }
    Choices(stringResource(R.string.enlarge_by), listOf(2, 4), options.times, { "$it×" }) { set(options.copy(times = it)) }
    Choices(stringResource(R.string.save_as), listOf(null) + tools.tinybench.android.core.ImageFormat.entries, options.resizeTo, { it?.title ?: stringResource(R.string.same_format) }) { set(options.copy(resizeTo = it)) }
    FinishRow(options.resizeTo, options.finish) { set(options.copy(finish = it)) }
    Text(stringResource(R.string.upscale_note), style = Theme.small, color = Theme.muted)
}
