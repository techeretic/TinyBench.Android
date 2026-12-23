package tools.tinybench.android.job

import android.graphics.Color
import androidx.annotation.StringRes
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.ImageTiles

/** The choices of Image Splitter. Numbers are as someone typed them. */
data class Tiling(
    val mode: Mode = Mode.GRID,
    val rows: Int = 3,
    val columns: Int = 3,
    val gutter: String = "0",
    val frameWide: String = "64",
    val frameTall: String = "64",
    val left: String = "0",
    val top: String = "0",
    val across: String = "0",
    val down: String = "0",
    val skipsEmpty: Boolean = true,
    val byPlace: Boolean = false,
    val isColumn: Boolean = true,
    val keepsSizes: Boolean = false,
    val gap: String = "0",
    val behind: Int = Color.WHITE,
    val format: ImageFormat = ImageFormat.PNG,
) {
    enum class Mode(@param:StringRes val title: Int) { GRID(R.string.grid), FRAMES(R.string.sprite_frames), JOIN(R.string.join) }

    /** Common grids, as rows and columns. */
    val preset get() = PRESETS.find { it.first == rows && it.second == columns }

    /** Null if a number is wrong. */
    fun tiles(width: Int, height: Int): List<ImageTiles.Tile>? = when (mode) {
        Mode.GRID -> number(gutter, 0..2000)?.let { ImageTiles.grid(width, height, rows, columns, it) }
        Mode.FRAMES -> frames?.let { ImageTiles.frames(width, height, it) }
        Mode.JOIN -> null
    }

    private val frames: ImageTiles.Frames? get() {
        val all = 0..10_000
        return ImageTiles.Frames(
            number(frameWide, 1..10_000) ?: return null, number(frameTall, 1..10_000) ?: return null,
            number(left, all) ?: return null, number(top, all) ?: return null, number(across, all) ?: return null, number(down, all) ?: return null,
        )
    }

    fun joined(sizes: List<ImageResizer.Size>): ImageTiles.Joined? = number(gap, 0..1000)?.let { ImageTiles.join(sizes, isColumn, keepsSizes, it) }

    private fun number(typed: String, range: IntRange) = typed.trim().toIntOrNull()?.takeIf { it in range }

    companion object { val PRESETS = listOf(2 to 2, 3 to 3, 1 to 3, 1 to 2, 3 to 1, 2 to 3) }
}
