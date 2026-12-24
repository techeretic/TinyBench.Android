package tools.tinybench.android.job

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.ColorTable
import tools.tinybench.android.core.Histogram
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.PhotoCrop
import tools.tinybench.android.core.PhotoEdit
import tools.tinybench.android.core.PhotoRenderer

/** Photos that get the same light and colors, each with its own crop. */
@Stable
class Editing(private val scope: CoroutineScope, private val looks: File, private val failed: (ImageProblem) -> Unit) {
    data class Photo(val id: String, val file: File, val name: String, val crop: PhotoCrop)
    /** A look that someone made. */
    data class OwnLook(val name: String, val edit: PhotoEdit)

    private val chip = OnChip(scope, ::PhotoRenderer, failed)
    private val drawing = Again(scope, ::redraw)
    private var showing: Job? = null
    private var counting: Job? = null
    /** Three take turns, so that none is changed while it is on the screen. */
    private val sheets = arrayOfNulls<Bitmap>(3)
    private var sheet = 0

    var photos by mutableStateOf(emptyList<Photo>()); private set
    var chosen by mutableIntStateOf(0); private set
    val photo get() = photos[chosen.coerceIn(photos.indices)]
    /** The chosen photo without any change, for the crop. */
    var plain by mutableStateOf<Bitmap?>(null); private set
    /** What is on the screen. The number is another one each time, as the picture itself can be one from before. */
    var shown by mutableStateOf<Pair<Bitmap, Int>?>(null); private set
    var histogram by mutableStateOf<Histogram?>(null); private set
    var edit by mutableStateOf(PhotoEdit()); private set
    var table by mutableStateOf<ColorTable?>(null); private set
    /** In percent. */
    var strength by mutableIntStateOf(100); private set
    var isCropping by mutableStateOf(false); private set
    /** The original is shown while someone holds the button. */
    var isComparing by mutableStateOf(false); private set
    var ownLooks by mutableStateOf(emptyList<OwnLook>()); private set

    init {
        scope.launch { ownLooks = withContext(Dispatchers.IO) { if (looks.exists()) runCatching { read(looks.readText()) }.getOrDefault(emptyList()) else emptyList() } }
    }

    fun add(new: List<Photo>) {
        val isFirst = photos.isEmpty()
        photos = photos + new
        if (isFirst && new.isNotEmpty()) choose(0)
    }

    fun choose(index: Int) {
        chosen = index
        plain = null
        showing?.cancel()
        val file = photo.file
        showing = scope.launch {
            try { plain = withContext(Dispatchers.IO) { ImageFiles.picture(file, SHOWN) } } catch (e: ImageProblem) { return@launch failed(e) }
            show()
        }
    }

    fun crop(edit: PhotoCrop.() -> PhotoCrop) { photos = photos.mapIndexed { index, it -> if (index == chosen) it.copy(crop = it.crop.edit()) else it } }
    fun crop(isOn: Boolean) { isCropping = isOn; if (!isOn) scope.launch { show() } }
    fun set(new: PhotoEdit) { edit = new; drawing.ask() }
    fun compare(isOn: Boolean) { if (isComparing != isOn) { isComparing = isOn; drawing.ask() } }
    fun mix(percent: Int) { strength = percent; drawing.ask() }
    fun grade(with: ColorTable?) {
        table = with
        strength = 100
        scope.launch { chip.tryTo { it.setTable(with) }; drawing.ask() }
    }
    fun reset() { edit = PhotoEdit(); grade(null) }

    fun keepLook(name: String) = keep(ownLooks.filter { it.name != name } + OwnLook(name, edit))
    fun dropLook(look: OwnLook) = keep(ownLooks - look)
    private fun keep(new: List<OwnLook>) {
        ownLooks = new
        scope.launch(Dispatchers.IO) { runCatching { looks.writeText(new.joinToString("\n") { "${it.edit.written()}\t${it.name}" }) } }
    }
    private fun read(text: String) = text.lines().filter { '\t' in it }.map { OwnLook(it.substringAfter('\t'), PhotoEdit.read(it.substringBefore('\t'))) }

    /** Gives the chip the chosen photo as it is cropped. */
    private suspend fun show() {
        val picture = plain ?: return
        val crop = photo.crop
        chip.tryTo {
            val part = cut(picture, crop)
            it.setPhoto(part)
            if (part !== picture) part.recycle()
        } ?: return
        drawing.ask()
    }

    private fun cut(picture: Bitmap, crop: PhotoCrop): Bitmap {
        val turned = PhotoCrop.turned(picture, crop.turn)
        val scale = turned.width.toDouble() / crop.width
        val x = (crop.area.x * scale).roundToInt().coerceIn(0, turned.width - 1)
        val y = (crop.area.y * scale).roundToInt().coerceIn(0, turned.height - 1)
        val part = Bitmap.createBitmap(turned, x, y, (crop.area.width * scale).roundToInt().coerceIn(1, turned.width - x), (crop.area.height * scale).roundToInt().coerceIn(1, turned.height - y))
        if (turned !== picture && turned !== part) turned.recycle()
        return part
    }

    private suspend fun redraw() {
        if (plain == null) return
        val (now, mix) = if (isComparing) PhotoEdit() to 0 else edit to strength
        sheet = (sheet + 1) % sheets.size
        val at = sheet
        val made = chip.tryTo { it.draw(now, mix / 100f, sheets[at]) } ?: return
        sheets[at] = made
        shown = made to (shown?.second ?: 0) + 1
        counting?.cancel()
        counting = scope.launch {
            delay(150)
            // On the same thread as the drawing, so the picture isn't changed meanwhile.
            histogram = chip.tryTo { Histogram.of(made) }
        }
    }

    /** One photo at its full size, or the largest that the chip can take. */
    suspend fun make(photo: Photo): Bitmap {
        val me = currentCoroutineContext()
        val (now, mix, colors) = Triple(edit, strength, table)
        return chip.run { usual ->
            try {
                // On another one, so what is on the screen stays there.
                PhotoRenderer().use { other ->
                    var part = photo.crop.cut(photo.file)
                    val most = max(part.width, part.height)
                    if (most > other.longest) {
                        val scale = other.longest.toDouble() / most
                        part = ImageResizer.scaled(part, (part.width * scale).toInt().coerceAtLeast(1), (part.height * scale).toInt().coerceAtLeast(1)).also { if (it !== part) part.recycle() }
                    }
                    other.setPhoto(part)
                    part.recycle()
                    other.setTable(colors)
                    other.draw(now, mix / 100f) { me.ensureActive() }
                }
            } finally {
                usual.resume()
            }
        }
    }

    companion object { const val SHOWN = 1600 }
}
