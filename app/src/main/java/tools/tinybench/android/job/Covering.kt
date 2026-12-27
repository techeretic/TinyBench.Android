package tools.tinybench.android.job

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.Cover
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.Model
import tools.tinybench.android.core.Spot
import tools.tinybench.android.core.SpotFinder

/** Photos in which faces and plates are covered. They are looked for as soon as the model is there. */
@Stable
class Covering(private val scope: CoroutineScope, private val shelf: ModelShelf, private val failed: (ImageProblem) -> Unit) {
    data class Mark(val id: Int, val spot: Spot, val isOn: Boolean = true)
    data class Photo(
        val id: String, val file: File, val name: String, val width: Int, val height: Int, val marks: List<Mark> = emptyList(),
        /** What it was looked through for, and for which that didn't work. */
        val checked: Set<Spot.Kind> = emptySet(), val failed: Set<Spot.Kind> = emptySet(),
    )

    private val drawing = Again(scope, ::redraw)
    private val looking = Again(scope, ::lookThrough)
    private var showing: Job? = null
    private val finders = mutableMapOf<Spot.Kind, SpotFinder>()
    private var plain: Bitmap? = null
    private var marked = 0

    var photos by mutableStateOf(emptyList<Photo>()); private set
    var chosen by mutableIntStateOf(0); private set
    val photo get() = photos[chosen.coerceIn(photos.indices)]
    var shown by mutableStateOf<Bitmap?>(null); private set
    var cover by mutableStateOf(Cover()); private set
    var findsPlates by mutableStateOf(false); private set
    var isLooking by mutableStateOf(false); private set
    /** Of the photo it is looking through, from 0 to 1. */
    var part by mutableFloatStateOf(0f); private set

    private val wanted get() = if (findsPlates) listOf(Spot.Kind.FACE, Spot.Kind.PLATE) else listOf(Spot.Kind.FACE)
    /** Nobody and nothing has looked at these, so there may be a face in them. */
    val unchecked get() = photos.filter { photo -> photo.failed.isNotEmpty() || (!photo.checked.containsAll(wanted) && photo.marks.none { it.isOn }) }

    init { scope.coroutineContext.job.invokeOnCompletion { finders.values.forEach { it.close() } } }

    fun add(new: List<Photo>) {
        val isFirst = photos.isEmpty()
        photos = photos + new
        if (isFirst && new.isNotEmpty()) choose(0)
        look()
    }

    fun choose(index: Int) {
        chosen = index
        plain = null
        shown = null
        showing?.cancel()
        val file = photo.file
        showing = scope.launch {
            try { plain = withContext(Dispatchers.IO) { ImageFiles.picture(file, SHOWN) } } catch (e: ImageProblem) { return@launch failed(e) }
            drawing.ask()
        }
    }

    fun set(new: Cover) { cover = new; drawing.ask() }

    fun findPlates(isOn: Boolean) {
        findsPlates = isOn
        if (!isOn) photos = photos.map { it.copy(marks = it.marks.filter { mark -> mark.spot.kind != Spot.Kind.PLATE }, checked = it.checked - Spot.Kind.PLATE, failed = it.failed - Spot.Kind.PLATE) }
        drawing.ask()
        look()
    }

    /** Also when a model has just arrived. */
    fun look() = looking.ask()

    fun turn(id: Int, isOn: Boolean) = change(photo.id) { it.copy(marks = it.marks.map { mark -> if (mark.id == id) mark.copy(isOn = isOn) else mark }) }
    fun drop(id: Int) = change(photo.id) { it.copy(marks = it.marks.filter { mark -> mark.id != id }) }
    /** A box from one corner to the other, in pixels of the photo. Too small a one was a tap. */
    fun draw(x: Float, y: Float, x2: Float, y2: Float) {
        val spot = Spot(minOf(x, x2), minOf(y, y2), kotlin.math.abs(x2 - x), kotlin.math.abs(y2 - y), Spot.Kind.OWN).within(photo.width.toFloat(), photo.height.toFloat())
        if (spot.width < 6 || spot.height < 6) return
        change(photo.id) { it.copy(marks = it.marks + Mark(marked++, spot)) }
    }
    fun drawInTheMiddle() = photo.let { draw(it.width * 0.4f, it.height * 0.4f, it.width * 0.6f, it.height * 0.6f) }

    /** What is under a finger: the smallest, if there are several. */
    fun at(x: Float, y: Float) = photo.marks.filter { x >= it.spot.x && x <= it.spot.right && y >= it.spot.y && y <= it.spot.bottom }.minByOrNull { it.spot.width * it.spot.height }

    private fun change(id: String, change: (Photo) -> Photo) {
        photos = photos.map { if (it.id == id) change(it) else it }
        drawing.ask()
    }

    private suspend fun lookThrough() {
        try {
            while (true) {
                val kind = wanted.firstOrNull { kind -> model(kind) in shelf.ready && photos.any { kind !in it.checked && kind !in it.failed } } ?: return
                val photo = photos.first { kind !in it.checked && kind !in it.failed }
                isLooking = true
                part = 0f
                try {
                    val found = withContext(Dispatchers.Default) {
                        val finder = finders[kind] ?: SpotFinder(shelf.file(model(kind)), kind).also { finders[kind] = it }
                        finder.find(ImageFiles.picture(photo.file, SpotFinder.LONGEST), photo.width) { ensureActive(); part = it }
                    }
                    // Plates may not be wanted any more.
                    if (kind in wanted) change(photo.id) { now -> now.copy(marks = now.marks + found.map { Mark(marked++, it) }, checked = now.checked + kind) }
                } catch (e: ImageProblem) {
                    change(photo.id) { it.copy(failed = it.failed + kind) }
                    failed(e)
                }
            }
        } finally { isLooking = false }
    }

    private fun model(kind: Spot.Kind) = if (kind == Spot.Kind.PLATE) Model.PLATES else Model.FACES

    private suspend fun redraw() {
        val from = plain ?: return
        val now = photo
        val how = cover
        try {
            shown = withContext(Dispatchers.Default) { covered(from, now, how) }
        } catch (e: ImageProblem) { failed(e) }
    }

    private fun covered(from: Bitmap, photo: Photo, how: Cover): Bitmap {
        val made = try { from.copy(Bitmap.Config.ARGB_8888, true) } catch (e: OutOfMemoryError) { throw ImageProblem(ImageProblem.Kind.TOO_BIG, e) }
        how.draw(made, photo.marks.filter { it.isOn }.map { it.spot }, made.width.toFloat() / photo.width)
        return made
    }

    /** At its full size. */
    suspend fun make(photo: Photo): Bitmap = withContext(Dispatchers.Default) {
        val full = ImageFiles.picture(photo.file)
        try { covered(full, photo, cover) } finally { full.recycle() }
    }

    private companion object { const val SHOWN = 1600 }
}
