package tools.tinybench.android.core

import java.io.File

object ImageCompressor {
    /** [isSmaller] is false if compressing didn't help. Then the file is the original. */
    data class Result(val file: File, val format: ImageFormat, val isSmaller: Boolean)

    /** JPEG and WebP stay what they are. Other kinds become JPEG, or WebP when they have see-through parts. */
    fun automaticFormat(mime: String, isSeeThrough: Boolean): ImageFormat = when {
        mime == ImageFormat.JPEG.mime -> ImageFormat.JPEG
        mime == ImageFormat.WEBP.mime || isSeeThrough -> ImageFormat.WEBP
        else -> ImageFormat.JPEG
    }

    /** [format] null picks one that suits the photo. [place] makes a file for an extension. */
    fun compress(file: File, format: ImageFormat?, quality: Int, longest: Int?, place: (String) -> File): Result {
        val original = ImageFiles.inspect(file)
        val picture = ImageFiles.picture(file, longest)
        try {
            val chosen = format ?: automaticFormat(original.mime, ImageFiles.isSeeThrough(picture))
            val output = place(chosen.extension)
            ImageFiles.save(picture, file, output, chosen, quality)
            if (original.mime != chosen.mime || output.length() < original.bytes) return Result(output, chosen, true)
            file.copyTo(output, overwrite = true)
            return Result(output, chosen, false)
        } finally {
            picture.recycle()
        }
    }
}
