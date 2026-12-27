package tools.tinybench.android.job

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.Model

/** The models that someone downloaded and gave to the app. They stay until they are deleted in Settings. */
class ModelShelf(private val folder: File) {
    class Problem(val kind: Kind) : Exception(kind.name) { enum class Kind { UNREADABLE, WRONG_FILE, NO_ROOM } }

    var ready by mutableStateOf(emptySet<Model>()); private set

    init {
        folder.listFiles()?.filter { file -> Model.entries.none { it.fileName == file.name } }?.forEach { it.delete() }
        look()
    }

    private fun look() { ready = Model.entries.filterTo(LinkedHashSet()) { file(it).length() == it.bytes } }

    fun file(model: Model) = File(folder, model.fileName)

    fun remove(model: Model) { file(model).delete(); look() }

    /** Copies the file in if it is exactly one of the models. Its name doesn't matter, as browsers change those. */
    suspend fun take(uri: Uri, from: ContentResolver): Model {
        val model = withContext(Dispatchers.IO) {
            folder.mkdirs()
            val copy = File(folder, "new")
            try {
                val hash = MessageDigest.getInstance("SHA-256")
                val most = Model.entries.maxOf { it.bytes }
                val input = try { from.openInputStream(uri) } catch (_: IOException) { null } catch (_: RuntimeException) { null } ?: throw Problem(Problem.Kind.UNREADABLE)
                input.use {
                    fun <T> writing(work: () -> T) = try { work() } catch (_: IOException) { throw Problem(Problem.Kind.NO_ROOM) }
                    val output = writing { copy.outputStream() }
                    output.use { to ->
                        val some = ByteArray(1 shl 16)
                        var all = 0L
                        while (true) {
                            ensureActive()
                            val count = try { input.read(some) } catch (_: IOException) { throw Problem(Problem.Kind.UNREADABLE) }
                            if (count < 0) break
                            all += count
                            if (all > most) throw Problem(Problem.Kind.WRONG_FILE)
                            hash.update(some, 0, count)
                            writing { to.write(some, 0, count) }
                        }
                    }
                }
                val found = hash.digest().joinToString("") { "%02x".format(it) }
                val model = Model.entries.find { it.sha256 == found } ?: throw Problem(Problem.Kind.WRONG_FILE)
                if (!copy.renameTo(file(model))) throw Problem(Problem.Kind.NO_ROOM)
                model
            } finally {
                copy.delete()
            }
        }
        look()
        return model
    }

    companion object {
        private var one: ModelShelf? = null
        /** The same one everywhere, so every screen knows when a model comes or goes. */
        fun of(context: Context) = one ?: ModelShelf(File(context.filesDir, "models")).also { one = it }
    }
}
