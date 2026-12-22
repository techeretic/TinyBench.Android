package tools.tinybench.android.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.job.ViewedFile

/** All of a text. Only the lines on screen are laid out, as it can be a whole book. */
@Composable
fun TextReader(file: ViewedFile) {
    val lines by produceState(emptyList<String>(), file.file) {
        value = withContext(Dispatchers.IO) { runCatching { file.file.readLines() }.getOrDefault(emptyList()) }
    }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize().testTag("text"), contentPadding = PaddingValues(20.dp)) {
            items(lines) { Text(it, Modifier.fillMaxWidth(), style = Theme.body, color = Theme.ink) }
        }
    }
}
