package tools.tinybench.android.ui

import android.content.ClipDescription
import android.net.Uri
import android.view.DragAndDropPermissions
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.unit.dp

/**
 * Takes files that are dragged here from another app. [drop] gets them with the right to read them, which has to be released
 * once they are copied.
 */
@Composable
fun Modifier.takesDrops(type: String, enabled: Boolean, drop: (List<Uri>, DragAndDropPermissions?) -> Unit): Modifier {
    val activity = LocalActivity.current
    val dropped by rememberUpdatedState(drop)
    val takes by rememberUpdatedState(enabled)
    var isOver by remember { mutableStateOf(false) }
    val target = remember(activity) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { isOver = true }
            override fun onExited(event: DragAndDropEvent) { isOver = false }
            override fun onEnded(event: DragAndDropEvent) { isOver = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val clip = event.toAndroidDragEvent().clipData ?: return false
                // A file: address would be one of the app's own.
                val files = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.filter { it.scheme == "content" }
                if (files.isEmpty() || !takes) return false
                dropped(files, activity?.requestDragAndDropPermissions(event.toAndroidDragEvent()))
                return true
            }
        }
    }
    return dragAndDropTarget({ event -> takes && event.mimeTypes().any { ClipDescription.compareMimeTypes(it, type) } }, target)
        .then(if (isOver && enabled) Modifier.border(6.dp, Theme.ink) else Modifier)
}
