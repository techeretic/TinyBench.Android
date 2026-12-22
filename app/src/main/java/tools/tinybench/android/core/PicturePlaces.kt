package tools.tinybench.android.core

import com.tom_roush.pdfbox.contentstream.PDContentStream
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.IOException
import kotlin.math.hypot

/** Finds out how large each picture in a PDF is drawn, by following what the pages draw. Nothing is painted. */
class PicturePlaces(document: PDDocument, private val goOn: () -> Unit) {
    /** The largest it gets on paper, in points, and a page that shows it, by its index. */
    class Place(val width: Float, val height: Float, val page: Int)

    val found = HashMap<COSBase, Place>()
    /** How much of each page is covered by pictures, from 0 to 1, by its index. A scan can be in strips, so they add up. */
    val covered = HashMap<Int, Float>()
    /** Pages and other drawings that were followed. Pictures used elsewhere, such as in patterns, can be any size. */
    val followed = HashSet<COSBase>()
    /** A file can hide billions of drawings in a few bytes. Then sizes aren't known. */
    var gaveUp = false
        private set
    private var paper = 1f
    private var stepsLeft = 2_000_000

    init {
        document.pages.forEachIndexed { index, page ->
            goOn()
            followed += page.cosObject
            // People zoom in on a small page, such as a business card, so it counts as one as tall as paper is wide.
            paper = page.cropBox.run { width * height }.coerceAtLeast(1f)
            val scale = maxOf(page.userUnit, 595 / maxOf(page.cropBox.width, page.cropBox.height, 1f), 1f)
            paper *= scale * scale
            follow(page, page.resources?.cosObject, Matrix.getScaleInstance(scale, scale), index, 0)
        }
    }

    private fun follow(drawing: PDContentStream, resources: COSDictionary?, start: Matrix, page: Int, depth: Int) {
        if (depth > 15) { gaveUp = true; return }
        var matrix = start
        val saved = ArrayDeque<Matrix>()
        val given = ArrayList<COSBase>()
        try {
            val parser = PDFStreamParser(drawing)
            while (!gaveUp) {
                val token = parser.parseNextToken() ?: break
                if (token !is Operator) { if (token is COSBase && given.size < 1000) given += token; continue }
                if (--stepsLeft % 10_000 == 0) goOn()
                when (token.name) {
                    "q" -> if (saved.size < 10_000) saved += matrix else gaveUp = true
                    "Q" -> saved.removeLastOrNull()?.let { matrix = it }
                    "cm" -> {
                        val by = given.takeLast(6).map { (it as? COSNumber)?.floatValue() }
                        if (by.size == 6 && null !in by) matrix = by.filterNotNull().let { Matrix(it[0], it[1], it[2], it[3], it[4], it[5]) }.multiply(matrix)
                        else gaveUp = true
                    }
                    "Do" -> (given.lastOrNull() as? COSName)?.let { draw(it, resources, matrix, page, depth) }
                }
                if (stepsLeft <= 0) gaveUp = true
                given.clear()
            }
        } catch (_: IOException) {
            gaveUp = true
        }
    }

    private fun draw(name: COSName, resources: COSDictionary?, matrix: Matrix, page: Int, depth: Int) {
        val drawn = (resources?.getDictionaryObject(COSName.XOBJECT) as? COSDictionary)?.getDictionaryObject(name) as? COSStream ?: return
        when (drawn.getCOSName(COSName.SUBTYPE)) {
            COSName.IMAGE -> {
                // A picture fills a square of 1 by 1.
                val width = hypot(matrix.scaleX, matrix.shearY)
                val height = hypot(matrix.shearX, matrix.scaleY)
                covered.merge(page, width * height / paper, Float::plus)
                val old = found[drawn]
                found[drawn] = Place(maxOf(width, old?.width ?: 0f), maxOf(height, old?.height ?: 0f), old?.page ?: page)
            }
            COSName.FORM -> {
                followed += drawn
                val form = PDFormXObject(drawn)
                follow(form, form.resources?.cosObject ?: resources, form.matrix.multiply(matrix), page, depth + 1)
            }
        }
    }
}
