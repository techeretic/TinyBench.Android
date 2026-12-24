package tools.tinybench.android.job

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.OutputStream
import tools.tinybench.android.desk.MadeFile

/** Ways out of the app. Someone always asks for them. */
object Exporting {
    fun share(context: Context, outputs: List<ToolJob.Output>) = share(context, outputs.map { it.file }, outputs.map { it.mime })

    fun share(context: Context, files: List<File>, mimes: List<String>) {
        val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
        val types = mimes.distinct()
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = types.singleOrNull() ?: "*/*"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null))
    }

    /** Only adds, so Android asks for no permission, and the app can't see the library. */
    fun saveToPhotos(context: Context, outputs: List<ToolJob.Output>) = outputs.forEach { output ->
        val resolver = context.contentResolver
        val details = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, output.file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, output.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/TinyBench")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), details)
            ?: throw IOException("no place for the photo")
        try {
            write(context, output.file, uri)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    fun saveToFolder(context: Context, outputs: List<ToolJob.Output>, tree: Uri) = saveMade(context, outputs.map { MadeFile(it.file.name, it.mime) { out -> it.file.inputStream().use { file -> file.copyTo(out) } } }, tree)

    fun saveMade(context: Context, files: List<MadeFile>, tree: Uri) {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        for (made in files) {
            val uri = DocumentsContract.createDocument(context.contentResolver, folder, made.mime, made.name)
                ?: throw IOException("can't make the file")
            write(context, uri, made.write)
        }
    }

    /** Android can't pass on very long texts, and throws then. */
    fun copy(context: Context, file: File) = copy(context, file.readText())

    /** [isSecret] keeps Android from showing it. */
    fun copy(context: Context, text: String, isSecret: Boolean = false) {
        val clip = ClipData.newPlainText("TinyBench", text)
        if (isSecret) clip.description.extras = PersistableBundle().apply { putBoolean(SENSITIVE, true) }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }
    /** `ClipDescription.EXTRA_IS_SENSITIVE`, which older versions of Android don't know but some keyboards do. */
    private const val SENSITIVE = "android.content.extra.IS_SENSITIVE"

    fun write(context: Context, file: File, to: Uri) = write(context, to) { out -> file.inputStream().use { it.copyTo(out) } }

    fun write(context: Context, to: Uri, content: (OutputStream) -> Unit) {
        val out = context.contentResolver.openOutputStream(to, "wt") ?: throw IOException("can't open the place to save")
        out.use(content)
    }
}
