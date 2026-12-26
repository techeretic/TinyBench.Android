package tools.tinybench.android.job

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.Noise
import tools.tinybench.android.core.NoiseFilter
import tools.tinybench.android.core.NoiseMix

/** Photos that lose their noise. Noise is only seen in the pixels themselves, so a part of the photo is shown large. */
@Stable
class Cleaning(private val scope: CoroutineScope, private val failed: (ImageProblem) -> Unit) {
    data class Photo(val id: String, val file: File, val name: String, val width: Int, val height: Int, val iso: Int?)
    /** A [part] of the photo, before and after. */
    class Shown(val part: Rect, val before: Bitmap, val after: Bitmap)

    private val chip = OnChip(scope, ::NoiseFilter, failed)
    private val drawing = Again(scope, ::redraw)
    private var showing: Job? = null
    /** At its full size. Null while photos are saved, as there may not be room for more. */
    private var picture: Bitmap? = null
    private var noise = Noise(0.0, 0.0)

    var photos by mutableStateOf(emptyList<Photo>()); private set
    var chosen by mutableIntStateOf(0); private set
    val photo get() = photos[chosen.coerceIn(photos.indices)]
    /** All of the photo, to see where the part is. */
    var map by mutableStateOf<Bitmap?>(null); private set
    var shown by mutableStateOf<Shown?>(null); private set
    /** Where the middle of the part is, from 0 to 1. */
    var middle by mutableStateOf(0.5f to 0.5f); private set
    private var view = 0 to 0
    /** Each photo by its own ISO. */
    var isAutomatic by mutableStateOf(true); private set
    var mix by mutableStateOf(NoiseMix()); private set
    var isComparing by mutableStateOf(false)

    fun add(new: List<Photo>) {
        val isFirst = photos.isEmpty()
        photos = photos + new
        if (isFirst && new.isNotEmpty()) choose(0)
    }

    fun choose(index: Int) {
        chosen = index
        middle = 0.5f to 0.5f
        map = null
        shown = null
        if (isAutomatic) mix = NoiseMix.forIso(photo.iso)
        load()
    }

    fun load() {
        val file = photo.file
        picture = null
        showing?.cancel()
        showing = scope.launch {
            try {
                val (full, small) = withContext(Dispatchers.IO) { ImageFiles.picture(file) to ImageFiles.picture(file, MAP) }
                noise = withContext(Dispatchers.Default) { Noise.of(full) }
                picture = full
                map = small
                drawing.ask()
            } catch (e: ImageProblem) { failed(e) }
        }
    }

    fun set(new: NoiseMix) { isAutomatic = false; mix = new; drawing.ask() }
    fun automatic(isOn: Boolean) { isAutomatic = isOn; if (isOn) { mix = NoiseMix.forIso(photo.iso); drawing.ask() } }
    /** How many pixels of the photo there is room for. */
    fun look(width: Int, height: Int) { if (view != width to height) { view = width to height; drawing.ask() } }
    fun look(at: Pair<Float, Float>) { middle = within(at); drawing.ask() }
    fun move(across: Float, down: Float) = look(middle.first + across / photo.width to middle.second + down / photo.height)

    /** The part never goes past the edges. */
    private fun within(at: Pair<Float, Float>): Pair<Float, Float> {
        fun one(value: Float, room: Int, all: Int) = (room / 2f / all).coerceAtMost(0.5f).let { value.coerceIn(it, 1 - it) }
        return one(at.first, view.first, photo.width) to one(at.second, view.second, photo.height)
    }

    private suspend fun redraw() {
        val from = picture ?: return
        val (w, h) = minOf(view.first, from.width) to minOf(view.second, from.height)
        if (w <= 0 || h <= 0) return
        val left = (middle.first * from.width - w / 2f).toInt().coerceIn(0, from.width - w)
        val top = (middle.second * from.height - h / 2f).toInt().coerceIn(0, from.height - h)
        val part = Rect(left, top, left + w, top + h)
        val now = mix
        shown = chip.tryTo { Shown(part, Bitmap.createBitmap(from, left, top, w, h), it.clean(from, part, noise, now)) } ?: return
    }

    /** Leaves room to save photos in. Call [load] afterwards. */
    fun rest() { showing?.cancel(); picture = null }

    suspend fun make(photo: Photo): Bitmap {
        val me = currentCoroutineContext()
        val now = if (isAutomatic) NoiseMix.forIso(photo.iso) else mix
        val full = withContext(Dispatchers.IO) { ImageFiles.picture(photo.file) }
        return try { chip.run { it.clean(full, Rect(0, 0, full.width, full.height), Noise.of(full), now) { me.ensureActive() } } } finally { full.recycle() }
    }

    private companion object { const val MAP = 320 }
}
