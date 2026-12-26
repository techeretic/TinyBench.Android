package tools.tinybench.android.job

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import tools.tinybench.android.core.Collage
import tools.tinybench.android.core.Collage.Look
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageResizer

/** The photos of a collage in the order of its cells, and how it looks. */
@Stable
class Collaging {
    /** [picture] is a small copy to show. */
    data class Piece(val id: String, val file: File, val name: String, val width: Int, val height: Int, val picture: Bitmap, val look: Look = Look()) {
        val placed get() = Collage.Piece(width, height, look)
    }

    /** Everything a file is made from. */
    data class Plan(val pieces: List<Piece>, val cells: List<Collage.Cell>, val size: ImageResizer.Size, val style: Collage.Style, val isBlurred: Boolean, val format: ImageFormat)

    var pieces by mutableStateOf(emptyList<Piece>()); private set
    private var chosen by mutableStateOf(Collage.Layout.GRID)
    var shape by mutableStateOf(Collage.Shape.SQUARE)
    var longest by mutableStateOf(2048)
    /** In tenths of a percent of the shorter side. */
    var gap by mutableStateOf(10)
    /** In half percents of the shorter side. */
    var corner by mutableStateOf(0)
    var background by mutableStateOf(Color.WHITE)
    var isBlurred by mutableStateOf(false)
    var format by mutableStateOf(ImageFormat.JPEG)
    private var picked by mutableStateOf(0)

    val layouts get() = Collage.Layout.fitting(pieces.size)
    /** One for another number of photos gives way to the first that fits. */
    var layout: Collage.Layout
        get() = chosen.takeIf { it in layouts } ?: layouts.first()
        set(value) { chosen = value }
    /** The cell that the buttons are for. */
    var selected: Int
        get() = picked.coerceIn(0, (pieces.size - 1).coerceAtLeast(0))
        set(value) { picked = value }

    val cells get() = cells(shape.ratio)
    fun cells(frame: Double, of: Collage.Layout = layout) = of.cells(pieces.map { it.width.toDouble() / it.height }, frame)
    val style get() = Collage.Style(gap / 1000.0, corner / 200.0, background)
    val size get() = shape.size(longest)
    val plan get() = Plan(pieces, cells, size, style, isBlurred, format)

    fun add(new: List<Piece>) { pieces = pieces + new }
    fun remove(id: String) { pieces = pieces.filter { it.id != id } }
    fun look(cell: Int, change: (Look) -> Look) { pieces = pieces.mapIndexed { index, piece -> if (index == cell) piece.copy(look = change(piece.look)) else piece } }

    /** The photo of one cell goes to the other, and the other way round. */
    fun swap(cell: Int, with: Int) {
        if (cell == with || cell !in pieces.indices || with !in pieces.indices) return
        pieces = pieces.toMutableList().also { it[cell] = pieces[with]; it[with] = pieces[cell] }
        selected = with
    }
}
