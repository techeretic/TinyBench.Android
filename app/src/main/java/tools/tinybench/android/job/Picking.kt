package tools.tinybench.android.job

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.get
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.MainColors

/** A photo that colors are picked from. [isSmaller] if it was too large to pick from every pixel. */
@Stable
class Picking(val name: String, val picture: Bitmap, val isSmaller: Boolean) {
    enum class Code(val title: String, val ending: String, val mime: String) { CSS("CSS", "css", "text/css"), JSON("JSON", "json", "application/json") }

    /** Enough to know the colors, and few enough to be quick. */
    private val pixels: IntArray = run {
        val scale = minOf(1.0, 160.0 / maxOf(picture.width, picture.height))
        val small = ImageResizer.scaled(picture, (picture.width * scale).toInt().coerceAtLeast(1), (picture.height * scale).toInt().coerceAtLeast(1))
        IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height); if (small !== picture) small.recycle() }
    }

    var x by mutableStateOf(picture.width / 2); private set
    var y by mutableStateOf(picture.height / 2); private set
    val color get() = picture[x, y] or (0xFF shl 24)
    /** The latest is first. */
    var picks by mutableStateOf(emptyList<Int>()); private set
    var count by mutableStateOf(6); private set
    var main by mutableStateOf(MainColors.of(pixels, 6)); private set
    var code by mutableStateOf(Code.CSS)

    fun point(x: Int, y: Int) {
        this.x = x.coerceIn(0, picture.width - 1)
        this.y = y.coerceIn(0, picture.height - 1)
    }
    fun find(count: Int) { this.count = count; main = MainColors.of(pixels, count) }
    fun pick(color: Int) { if (color !in picks) picks = (listOf(color) + picks).take(24) }
    fun drop(color: Int) { picks = picks - color }
    fun clear() { picks = emptyList() }
    val text get() = if (code == Code.CSS) MainColors.css(main) else MainColors.json(main)

    companion object {
        /** The longer side of the photo that is picked from. */
        const val LONGEST = 4096
    }
}
