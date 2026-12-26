package tools.tinybench.android.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.IOException
import java.util.Locale

/** Reads the text in pictures with Tesseract, on the device. One picture at a time, so close it when there are no more. */
class PhotoText(context: Context, language: Language, private val goOn: (Float) -> Unit = {}) : AutoCloseable {
    /** The ones that are built in, by Tesseract's name for them. */
    enum class Language(val code: String, val tag: String) { ENGLISH("eng", "en"), FRENCH("fra", "fr"), GERMAN("deu", "de"), SPANISH("spa", "es");

        companion object {
            /** The one this device is in, or else English. */
            val usual get() = entries.find { it.tag == Locale.getDefault().language } ?: ENGLISH
        }
    }

    private val reader = TessBaseAPI(::told)
    private var stopped: Exception? = null

    init {
        if (!reader.init(folder(context, language).path, language.code, TessBaseAPI.OEM_LSTM_ONLY)) {
            reader.recycle()
            throw IOException("Tesseract didn't start")
        }
        reader.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
    }

    // This is called from C++, which an exception can't pass through.
    private fun told(progress: TessBaseAPI.ProgressValues) {
        if (stopped != null) return
        try { goOn(progress.percent / 100f) } catch (e: Exception) { stopped = e; reader.stop() }
    }

    /** Empty if there is no text in it. */
    fun read(picture: Bitmap): String {
        reader.setImage(picture)
        // Only this way does it tell how far it is.
        reader.getHOCRText(0)
        stopped?.let { throw it }
        val text = reader.utF8Text.orEmpty()
        val isGuess = reader.meanConfidence() < LEAST
        reader.clear()
        return if (isGuess) "" else text.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    /** One word, and where it is in the picture. */
    class Word(val text: String, val place: RectF, val startsLine: Boolean)

    /** The words in the order people read them. Empty if there is no text in it. */
    fun words(picture: Bitmap): List<Word> {
        reader.setImage(picture)
        reader.getHOCRText(0)
        stopped?.let { throw it }
        val words = mutableListOf<Word>()
        val found = reader.resultIterator
        if (found != null) try {
            val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
            found.begin()
            do {
                val text = found.getUTF8Text(level)?.trim().orEmpty()
                val startsLine = found.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)
                if (text.isNotEmpty()) words += Word(text, RectF(found.getBoundingRect(level)), startsLine)
            } while (found.next(level))
        } finally { found.delete() }
        val isGuess = reader.meanConfidence() < LEAST
        reader.clear()
        return if (isGuess) emptyList() else words
    }

    override fun close() = reader.recycle()

    companion object {
        /** Below this, it saw letters in something else, such as leaves. */
        private const val LEAST = 40
        /** Small print needs detail, but more than this only costs time. */
        const val LONGEST = 3000

        /** Tesseract only reads files, so what it knows about a language is copied out of the app once. */
        private fun folder(context: Context, language: Language): File {
            val root = File(context.noBackupFilesDir, "tesseract")
            val to = File(root, "tessdata/${language.code}.traineddata")
            val name = "tessdata/${language.code}.traineddata"
            val size = context.assets.open(name).use { it.available().toLong() }
            if (to.length() != size) {
                to.parentFile?.mkdirs()
                val part = File(to.path + ".part")
                context.assets.open(name).use { from -> part.outputStream().use { from.copyTo(it) } }
                if (!part.renameTo(to)) throw IOException("can't keep the language")
            }
            return root
        }
    }
}
