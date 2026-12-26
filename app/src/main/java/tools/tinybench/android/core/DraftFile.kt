package tools.tinybench.android.core

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * The one text the app keeps: the draft in Markdown Editor. Only this app can read the file, and it isn't in any backup.
 *
 * Writing can happen in the background while a newer text is already there. So each text has a number, and an older one never takes the
 * place of a newer one, nor comes back after the draft was deleted.
 */
class DraftFile(private val file: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "draft.md"))

    private var given = 0
    private var written = 0

    /** Null if there is none. Throws if there is one that can't be read. It must not be written over then. */
    fun read(): String? = try { AtomicFile(file).readFully().decodeToString() } catch (e: FileNotFoundException) { if (file.exists()) throw IOException(e) else null }

    /** To be taken when the text is, not when it is written. */
    @Synchronized fun nextNumber() = ++given

    /** An empty text leaves no file. Does nothing if a newer one was written before. */
    @Synchronized fun write(text: String, number: Int) {
        if (number <= written) return
        val atomic = AtomicFile(file)
        if (text.isEmpty()) {
            atomic.delete()
            if (file.exists()) throw IOException("can't delete the draft")
        } else {
            val out = atomic.startWrite()
            try { out.write(text.toByteArray()); atomic.finishWrite(out) } catch (e: IOException) { atomic.failWrite(out); throw e }
        }
        written = number
    }
}
