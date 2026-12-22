package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.random.Random

/** Test files are made in code. Never commit a real photo. */
object Samples {
    /** 1200 × 800 as stored: red on the left, blue on the right, with some noise. It has a date, camera and location. */
    fun photo(folder: File, name: String, orientation: Int = 1, quality: Int = 95): File {
        val picture = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        val random = Random(1)
        Canvas(picture).apply {
            drawColor(Color.BLUE)
            val paint = Paint().apply { color = Color.RED }
            drawRect(0f, 0f, 600f, 800f, paint)
            repeat(4000) {
                paint.color = Color.argb(60, random.nextInt(256), random.nextInt(256), random.nextInt(256))
                drawCircle(random.nextFloat() * 1200, random.nextFloat() * 800, 6f, paint)
            }
        }
        val file = File(folder, name)
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_MAKE, "TestCam")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:05:01 10:00:00")
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            setLatLong(52.37, 4.89)
            saveAttributes()
        }
        return file
    }

    fun clear(folder: File, name: String): File = File(folder, name).also { file ->
        file.outputStream().use { Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun broken(folder: File, name: String) = File(folder, name).apply { writeText("not an image") }
}
