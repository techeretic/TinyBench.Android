package tools.tinybench.android.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.min

/** A [Model] that runs, on the processor. Close it when there is nothing more to do. */
class Network(file: File) : Closeable {
    private val system = OrtEnvironment.getEnvironment()
    private val session = trying {
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(min(4, Runtime.getRuntime().availableProcessors()))
            // Or its threads keep the processor busy while they wait for each other.
            options.addConfigEntry("session.intra_op.allow_spinning", "0")
            system.createSession(file.path, options)
        }
    }

    /** What it makes of one picture, by the names that the model gives them. */
    fun run(picture: FloatArray, width: Int, height: Int): Map<String, FloatArray> = trying {
        OnnxTensor.createTensor(system, FloatBuffer.wrap(picture), longArrayOf(1, 3, height.toLong(), width.toLong())).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { all ->
                all.associate { (name, value) -> name to (value as OnnxTensor).floatBuffer.let { FloatArray(it.remaining()).also(it::get) } }
            }
        }
    }

    override fun close() = session.close()

    private fun <T> trying(work: () -> T): T = try { work() } catch (e: OrtException) { throw ImageProblem(ImageProblem.Kind.MODEL_FAILED, e) }
}
