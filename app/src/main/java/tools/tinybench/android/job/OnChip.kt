package tools.tinybench.android.job

import java.io.Closeable
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.ImageProblem

/** Something that works on the graphics chip, which only takes orders from the thread it was started on. It closes with the [scope]. */
class OnChip<T : Closeable>(scope: CoroutineScope, private val start: () -> T, private val failed: (ImageProblem) -> Unit) {
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var worker: T? = null

    init {
        scope.coroutineContext.job.invokeOnCompletion { thread.executor.execute { worker?.close(); worker = null }; thread.close() }
    }

    /** Fails with the problem, for the one who asked. */
    suspend fun <R> run(work: (T) -> R): R = withContext(thread) { work(worker ?: start().also { worker = it }) }
    /** Reports a problem, and then there is no result. */
    suspend fun <R> tryTo(work: (T) -> R): R? = try { run(work) } catch (e: ImageProblem) { failed(e); null }
}

/** Does something again each time it is asked, but one at a time: what is asked for in the meantime is done once, after it. */
class Again(private val scope: CoroutineScope, private val work: suspend () -> Unit) {
    private var isAsked = false
    private var running: Job? = null

    fun ask() {
        isAsked = true
        if (running?.isActive == true) return
        running = scope.launch { while (isAsked) { isAsked = false; work() } }
    }
}
