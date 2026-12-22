package tools.tinybench.android.core

import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlin.math.ceil

/** Drawings that Android makes in a PDF of its own, to put in another one. So any language works, and text stays text. */
class Drawings(private val file: File) {
    private class One(val size: PageSize, val draw: (Canvas) -> Unit) {
        // Android's pages are whole points. A drawing starts at the top left of one.
        val width = ceil(size.width).toInt().coerceAtLeast(1)
        val height = ceil(size.height).toInt().coerceAtLeast(1)
    }

    private val all = mutableListOf<One>()

    /** Counts from the top left. Returns its number. */
    fun add(size: PageSize, draw: (Canvas) -> Unit): Int { all += One(size, draw); return all.size - 1 }

    /** [use] gets the drawings by their number, turned as asked, with their bottom left corner at 0, 0 before that. */
    fun <T> with(document: PDDocument, goOn: () -> Unit, use: ((Int, Matrix) -> PDFormXObject) -> T): T {
        if (all.isEmpty()) return use { _, _ -> error("no drawings") }
        try {
            val made = PdfDocument()
            try {
                for ((index, one) in all.withIndex()) {
                    goOn()
                    val sheet = made.startPage(PdfDocument.PageInfo.Builder(one.width, one.height, index + 1).create())
                    one.draw(sheet.canvas)
                    made.finishPage(sheet)
                }
                file.outputStream().use { made.writeTo(it) }
            } finally {
                made.close()
            }
            return PDDocument.load(file, PdfFiles.onDisk(file)).use { drawn ->
                val layers = LayerUtility(document)
                use { number, turned ->
                    val one = all[number]
                    val below = one.height - one.size.height
                    layers.importPageAsForm(drawn, number).also {
                        it.bBox = PDRectangle(0f, below, one.size.width, one.size.height)
                        it.cosObject.setItem(COSName.MATRIX, Matrix.getTranslateInstance(0f, -below).multiply(turned).toCOSArray())
                    }
                }
            }
        } finally {
            file.delete()
        }
    }
}
