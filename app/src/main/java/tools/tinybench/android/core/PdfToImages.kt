package tools.tinybench.android.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Saves the pages of a PDF as pictures. */
object PdfToImages {
    enum class Resolution(val dotsPerInch: Int) { NORMAL(150), HIGH(300) }

    /** [isReduced] if the page is so big that it got fewer dots per inch than asked for. */
    data class Picture(val file: File, val image: ImageSummary, val isReduced: Boolean)

    /** The pages someone typed, in order and each only once, or all pages if nothing is given. */
    fun pages(typed: String?, count: Int): List<Int> =
        if (typed == null) (1..count).toList() else PageRanges.parse(typed, count).flatten().distinct().sorted()

    /**
     * Writes a picture of each page, in the place [place] gives for it, with one page in memory at a time. [memory] is how much
     * may be used. [goOn] is told how many are done before each page, and throws to stop.
     */
    fun write(
        file: File, pages: List<Int>, format: ImageFormat, resolution: Resolution, memory: () -> Long = { Long.MAX_VALUE },
        goOn: (Int) -> Unit = {}, place: (Int) -> File,
    ): List<Picture> {
        val made = mutableListOf<File>()
        return PdfFiles.writing(made) {
            PdfPages(file).use { source ->
                pages.mapIndexed { index, number ->
                    goOn(index)
                    if (number !in 1..source.count) throw PdfProblem(PdfProblem.Kind.UNREADABLE)
                    val drawn = source.picture(number - 1, resolution.dotsPerInch, memory())
                    try {
                        val to = place(number).also { made += it }
                        val out = ByteArrayOutputStream()
                        if (!drawn.bitmap.compress(ImageFiles.encoder(format), 90, out)) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
                        val parts = ImageParts.of(out.toByteArray()) ?: throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
                        try {
                            to.writeBytes(parts.sized(drawn.dotsPerInch.toInt()))
                        } catch (e: IOException) {
                            throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE, e)
                        }
                        val image = ImageSummary(drawn.bitmap.width, drawn.bitmap.height, to.length(), format.mime)
                        Picture(to, image, drawn.dotsPerInch < resolution.dotsPerInch)
                    } finally {
                        drawn.bitmap.recycle()
                    }
                }
            }
        }
    }
}
