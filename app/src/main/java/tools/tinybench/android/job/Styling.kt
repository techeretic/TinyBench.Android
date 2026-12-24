package tools.tinybench.android.job

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.ScreenshotStyle
import tools.tinybench.android.core.ScreenshotStyle.Mark

/** A screenshot that is made ready to share. */
@Stable
class Styling(scope: CoroutineScope, val name: String, val shot: Bitmap, private val failed: (ImageProblem) -> Unit) {
    private val drawing = Again(scope, ::redraw)
    /** The screenshot with these marks, as they rarely change. */
    private var marked: Pair<List<Mark>, Bitmap> = emptyList<Mark>() to shot

    var style by mutableStateOf(ScreenshotStyle.suiting(shot.width, shot.height)); private set
    var photo by mutableStateOf<Bitmap?>(null); private set
    var shown by mutableStateOf<ScreenshotStyle.Drawn?>(null); private set
    /** What a finger draws. */
    var kind by mutableStateOf(Mark.Kind.BOX)
    var color by mutableIntStateOf(0xE11D48)
    var text by mutableStateOf("")
    private var draft: Mark? = null

    init { drawing.ask() }

    val size get() = style.size(shot.width, shot.height, style.fittingScale(shot.width, shot.height))
    val isScaledDown get() = style.fittingScale(shot.width, shot.height) < style.scale

    fun set(new: ScreenshotStyle) { style = new; drawing.ask() }
    fun place(new: Bitmap) { photo = new; set(style.copy(ground = ScreenshotStyle.Ground.IMAGE)) }

    /** From one pixel of the screenshot to another. */
    fun draw(x: Int, y: Int, x2: Int, y2: Int) {
        if (kind == Mark.Kind.TEXT) { draft = text.trim().takeIf { it.isNotEmpty() }?.let { Mark(kind, x2, y2, x2, y2, color, it) } }
        else draft = Mark(kind, x, y, x2, y2, color)
        drawing.ask()
    }
    fun keep() {
        val new = draft
        draft = null
        if (new != null && (new.kind == Mark.Kind.TEXT || new.length > 4 * style.density)) style = style.copy(marks = style.marks + new)
        drawing.ask()
    }
    fun addInTheMiddle() {
        val (w, h) = shot.width to shot.height
        draw(w / 3, h / 3, w * 2 / 3, h / 2)
        keep()
    }
    fun drop(index: Int) = set(style.copy(marks = style.marks.filterIndexed { at, _ -> at != index }))

    private suspend fun redraw() {
        val now = style.copy(marks = style.marks + listOfNotNull(draft))
        val back = photo
        try {
            shown = withContext(Dispatchers.Default) {
                val plan = now.layout(shot.width, shot.height)
                now.draw(marks(now), back, min(now.density.toDouble(), sqrt(SHOWN.toDouble() / plan.width / plan.height)))
            }
        } catch (e: ImageProblem) { failed(e) }
    }

    private fun marks(of: ScreenshotStyle): Bitmap {
        if (marked.first != of.marks) marked = of.marks to of.marked(shot)
        return marked.second
    }

    /** At the size to save it. */
    suspend fun make(): Bitmap {
        val (now, back) = style to photo
        return withContext(Dispatchers.Default) { now.draw(now.marked(shot), back, now.fittingScale(shot.width, shot.height)).picture }
    }

    private companion object { const val SHOWN = 1_500_000 }
}
