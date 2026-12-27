package tools.tinybench.android.job

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tools.tinybench.android.core.IdPhoto

/** A face that becomes the photo for a document. */
@Stable
class Posing(val found: IdPhoto.Found) {
    var document by mutableStateOf(IdPhoto.Document.US)
    var background by mutableStateOf(IdPhoto.Background.AS_ASKED)
    var sheet by mutableStateOf(IdPhoto.Sheet.INCHES)
    /** Of the head, in percent of the usual one. */
    var size by mutableIntStateOf(100)
    /** How far it is moved down, in half millimetres. */
    var down by mutableIntStateOf(0)
    var showsGuides by mutableStateOf(true)

    val placed by derivedStateOf { IdPhoto.place(found.face, document, size, down / 2.0) }
    val checks by derivedStateOf { IdPhoto.checks(placed, document, found.face, found.facts) }

    fun make() = IdPhoto.draw(found, placed, document, background.color ?: document.background)
}
