package tools.tinybench.android.desk

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import tools.tinybench.android.R
import tools.tinybench.android.core.Favicon
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem

object FaviconMaker : Desk() {
    private val fromPicture = Choice("source", R.string.icon_from, listOf(false, true), false) { getString(if (it) R.string.icon_picture else R.string.icon_letters) }
    private val letters = Line("letters", R.string.icon_text, "P")
    private val face = Choice("face", R.string.font, Favicon.Face.entries, Favicon.Face.SANS) { getString(it.title) }
    private val isBold = Switch("bold", R.string.bold_letters, true)
    private val picture = Document("picture", R.string.icon_picture, listOf("image/*"))
    // Each has its own, as a picture often has room around it already.
    private val shapes = listOf(false, true).associateWith { Choice("shape-$it", R.string.background_shape, Favicon.Shape.entries, if (it) Favicon.Shape.NONE else Favicon.Shape.ROUNDED) { shape -> getString(shape.title) } }
    private val paddings = listOf(false, true).associateWith { Amount("padding-$it", R.string.room_around, 0..30, if (it) 6 else 14) { value -> getString(R.string.percent, value) } }
    private val ink = Tint("ink", R.string.text_color, 0xFFFFFFFF.toInt())
    private val ground = Tint("ground", R.string.background_color, 0xFF4F46E5.toInt())
    private val site = Line("site", R.string.site_name, "My Site")

    override fun parts(answers: Answers): List<Part> {
        val isPicture = answers[fromPicture]
        return listOf(fromPicture) + (if (isPicture) listOf(picture) else listOf(letters, face, isBold, ink)) +
            listOfNotNull(shapes.getValue(isPicture), ground.takeIf { answers[shapes.getValue(isPicture)] != Favicon.Shape.NONE }, paddings.getValue(isPicture), site)
    }

    override fun make(answers: Answers, work: Work): Made {
        val isPicture = answers[fromPicture]
        val photo = if (!isPicture) null else try {
            ImageFiles.picture(answers[picture]?.file ?: return Made(listOf(Block.Note(work.say.getString(R.string.icon_no_picture)))), 1024)
        } catch (_: ImageProblem) {
            return Made(listOf(Block.Trouble(work.say.getString(R.string.cant_read))))
        }
        val text = Favicon.shortened(answers[letters])
        if (!isPicture && text.isEmpty()) return Made(listOf(Block.Note(work.say.getString(R.string.icon_no_text))))
        val icon = Favicon(text, photo, answers[face], answers[isBold], answers[shapes.getValue(isPicture)], answers[ink], answers[ground], answers[paddings.getValue(isPicture)])
        work.goOn()
        val files = icon.files(answers[site].trim(), work.say.getString(R.string.icon_readme)).map { (name, bytes) -> MadeFile(name, TYPES.getValue(name.substringAfterLast('.')), bytes) }
        return Made(
            listOf(
                Block.Picture(sizes(icon), work.say.getString(R.string.icon_preview)),
                Block.Note(work.say.getString(R.string.icon_files)),
                Block.Long(work.say.getString(R.string.icon_html), Favicon.HTML, "", isCode = true),
            ),
            words = Favicon.HTML, copyWords = R.string.copy_html,
            files = files,
        )
    }

    /** The icon as it looks at several sizes, next to each other. */
    private fun sizes(icon: Favicon): Bitmap {
        val gap = 40
        val sides = listOf(128, 64, 32, 16).map { it * 3 }
        val all = createBitmap(sides.sum() + gap * (sides.size - 1), sides[0])
        val canvas = Canvas(all)
        var x = 0f
        for (side in sides) { canvas.drawBitmap(icon.draw(side), x, (sides[0] - side).toFloat(), Paint()); x += side + gap }
        return all
    }

    private val TYPES = mapOf("ico" to "image/x-icon", "png" to "image/png", "webmanifest" to "application/manifest+json", "txt" to "text/plain")
}
