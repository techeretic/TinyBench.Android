package tools.tinybench.android.core

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * A private folder for one job: copies of the files being worked on, and the results.
 * It is deleted when the job is over, so nothing is left behind on the device.
 */
class Workspace(context: Context) {
    private val resolver = context.contentResolver
    val folder = File(root(context), UUID.randomUUID().toString()).apply { mkdirs() }

    /** A place for a new file, in a folder of its own, so two files can have the same name. */
    fun newFile(name: String): File = File(File(folder, UUID.randomUUID().toString()).apply { mkdirs() }, name)

    /** Copies a file in. The name comes from another app, so it can't be trusted as a path. */
    fun bringIn(uri: Uri, name: String): File {
        val ending = name.substringAfterLast('.', "")
        val safe = FileName.clean(name, ending) + if (ending.isEmpty()) "" else ".${FileName.clean(ending, "")}"
        val copy = newFile(safe)
        val input = resolver.openInputStream(uri) ?: throw IOException("can't open the file")
        input.use { from -> copy.outputStream().use { from.copyTo(it) } }
        return copy
    }

    fun nameOf(uri: Uri): String = nameOf(resolver, uri)

    fun delete() { folder.deleteRecursively() }

    companion object {
        private fun nameOf(resolver: ContentResolver, uri: Uri): String {
            val named = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()
            return (named ?: uri.lastPathSegment?.substringAfterLast('/')).orEmpty().ifBlank { "Untitled" }
        }

        /** The kind of file, such as "application/pdf". Some apps don't say, and then its name has to do. */
        fun typeOf(context: Context, uri: Uri): String? {
            val told = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            if (told != null && told != "application/octet-stream") return told
            val ending = nameOf(context.contentResolver, uri).substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ending)
        }

        private fun root(context: Context) = File(context.cacheDir, "workspaces")

        /** Deletes folders left behind when Android closed the app in the middle of a job. */
        fun removeLeftovers(context: Context) { root(context).deleteRecursively() }
    }
}
