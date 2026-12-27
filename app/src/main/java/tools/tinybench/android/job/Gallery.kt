package tools.tinybench.android.job

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.LruCache
import android.util.Size
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.ImageFiles

/**
 * The photos and folders someone chose to keep at hand. There are no copies and no list of its own: Android remembers what the app
 * may read, also after a restart, and that is the gallery.
 */
class Gallery(private val access: Access) {
    /** [folder] is null for a photo that was chosen by itself. Only folders tell the [name]: the photo picker hides it. */
    data class Photo(val uri: Uri, val folder: Uri?, val name: String?, val date: Long)
    data class Folder(val uri: Uri, val name: String, val canOpen: Boolean = true)
    /** What became of the photos that were just added. */
    data class Added(val refused: Int, val pushedOut: Int)

    var folders by mutableStateOf<List<Folder>>(emptyList()); private set
    /** The newest first. */
    var photos by mutableStateOf<List<Photo>>(emptyList()); private set
    /** False until it has looked for the first time. */
    var isReady by mutableStateOf(false); private set
    /** There are more photos in the folders than it shows. */
    var isCut by mutableStateOf(false); private set
    val isEmpty get() = photos.isEmpty() && folders.isEmpty()

    private val thumbnails = object : LruCache<Uri, Bitmap>(48 shl 20) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.allocationByteCount
    }
    private val slowly = Dispatchers.IO.limitedParallelism(4)
    /** So that what is shown is always from the last look. */
    private val oneByOne = Mutex()

    /** Looks again: photos come and go in folders, and people can take access away in Android's settings. */
    suspend fun look() = oneByOne.withLock {
        val (kept, found, hasMore) = withContext(Dispatchers.IO) {
            val all = access.kept()
            val found = mutableListOf<Photo>()
            var isCut = false
            val folders = all.filter { it.isFolder }.map { one ->
                val name = try {
                    isCut = !walk(one.uri, found) { ensureActive() } || isCut
                    access.nameOf(one.uri)
                } catch (_: IOException) { null }
                Folder(one.uri, name ?: one.uri.lastPathSegment.orEmpty().substringAfterLast(':').substringAfterLast('/'), name != null)
            }
            for (one in all) if (!one.isFolder) found += Photo(one.uri, null, null, one.since)
            Triple(folders, found.sortedByDescending { it.date }, isCut)
        }
        folders = kept
        photos = found
        isCut = hasMore
        isReady = true
    }

    /** Finds the photos in a folder and the folders in it. False if there are too many to show. */
    private fun walk(tree: Uri, found: MutableList<Photo>, goOn: () -> Unit): Boolean {
        val open = ArrayDeque(listOf<String?>(null))
        val seen = HashSet<String?>()
        while (open.isNotEmpty()) {
            goOn()
            val now = open.removeFirst()
            // One folder that can't be read doesn't hide the others.
            val inside = try { access.inside(tree, now) } catch (e: IOException) { if (now == null) throw e else continue }
            for (one in inside) when {
                one.name.startsWith(".") -> Unit
                one.isFolder -> if (seen.size < MOST_FOLDERS && seen.add(one.id)) open += one.id
                one.isPhoto -> { if (found.size >= MOST_PHOTOS) return false; found += Photo(one.uri, tree, one.name, one.date) }
            }
        }
        return true
    }

    suspend fun add(chosen: List<Uri>): Added {
        val added = withContext(Dispatchers.IO) {
            val wanted = access.kept().mapTo(HashSet()) { it.uri }
            var refused = 0
            for (uri in chosen) if (access.keep(uri)) wanted += uri else refused++
            // Android keeps only so many, and drops the oldest without a word.
            Added(refused, (wanted - access.kept().mapTo(HashSet()) { it.uri }).size)
        }
        look()
        return added
    }

    /** Only forgets the photo or folder. Nothing is deleted. */
    suspend fun remove(uris: Collection<Uri>) {
        withContext(Dispatchers.IO) { uris.forEach(access::letGo) }
        uris.forEach(thumbnails::remove)
        look()
    }

    fun knownThumbnail(photo: Photo): Bitmap? = thumbnails[photo.uri]

    /** Null if the photo can't be opened, such as when it was deleted. */
    suspend fun thumbnail(photo: Photo): Bitmap? = thumbnails[photo.uri] ?: withContext(slowly) {
        ensureActive()
        access.thumbnail(photo.uri)?.also { thumbnails.put(photo.uri, it) }
    }

    suspend fun picture(photo: Photo, longest: Int): Bitmap? = withContext(Dispatchers.IO) { access.picture(photo.uri, longest) }

    /** What Android lets the app do. Tests have one of their own. */
    interface Access {
        class Kept(val uri: Uri, val isFolder: Boolean, val since: Long)
        class Inside(val id: String, val uri: Uri, val name: String, val mime: String, val date: Long) {
            val isFolder get() = mime == Document.MIME_TYPE_DIR
            /** SVG is a drawing, which Android can't show as a photo. */
            val isPhoto get() = mime.startsWith("image/") && mime != "image/svg+xml"
        }

        fun kept(): List<Kept>
        /** False if the app that has the photo gives it only for now. */
        fun keep(uri: Uri): Boolean
        fun letGo(uri: Uri)
        /** What is in a folder: the chosen one itself, or one further in. */
        fun inside(tree: Uri, folder: String?): List<Inside>
        fun nameOf(tree: Uri): String?
        fun thumbnail(uri: Uri): Bitmap?
        fun picture(uri: Uri, longest: Int): Bitmap?
    }

    private class AndroidAccess(context: Context) : Access {
        private val resolver = context.contentResolver

        override fun kept() = resolver.persistedUriPermissions.filter { it.isReadPermission }
            .map { Access.Kept(it.uri, DocumentsContract.isTreeUri(it.uri), it.persistedTime) }

        override fun keep(uri: Uri) = try { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); true } catch (_: SecurityException) { false }

        override fun letGo(uri: Uri) = try { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }

        override fun inside(tree: Uri, folder: String?): List<Access.Inside> = asking {
            val all = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder ?: DocumentsContract.getTreeDocumentId(tree))
            resolver.query(all, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { row ->
                buildList {
                    while (row.moveToNext()) {
                        val id = row.getString(0) ?: continue
                        add(Access.Inside(id, DocumentsContract.buildDocumentUriUsingTree(tree, id), row.getString(1).orEmpty(), row.getString(2).orEmpty(), row.getLong(3)))
                    }
                }
            }
        }

        override fun nameOf(tree: Uri): String? = asking {
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            resolver.query(folder, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }

        /** Other apps answer here, and each says in its own way that something is gone. */
        private fun <T : Any> asking(question: () -> T?): T = try { question() } catch (e: RuntimeException) { throw IOException(e) } ?: throw IOException("no answer")

        override fun thumbnail(uri: Uri): Bitmap? = try { resolver.loadThumbnail(uri, Size(THUMBNAIL, THUMBNAIL), null) } catch (_: IOException) { null } catch (_: RuntimeException) { null } ?: picture(uri, THUMBNAIL)

        override fun picture(uri: Uri, longest: Int): Bitmap? = try { ImageFiles.picture(ImageDecoder.createSource(resolver, uri), longest) } catch (_: Exception) { null }
    }

    companion object {
        const val MOST_PHOTOS = 20_000
        private const val MOST_FOLDERS = 500
        private const val THUMBNAIL = 320
        /** Tests put their own here before the app starts. */
        @VisibleForTesting var one: Gallery? = null
        /** The same one everywhere, so a photo that is added in a tool is in the tab too. */
        fun of(context: Context) = one ?: Gallery(AndroidAccess(context.applicationContext)).also { one = it }
    }
}
