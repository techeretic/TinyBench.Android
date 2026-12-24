package tools.tinybench.android.core

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import java.io.Closeable
import kotlin.math.min

/** The graphics chip, without a screen. It only takes orders from the thread it was made on. */
class Graphics : Closeable {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: EGLContext
    private val surface: EGLSurface
    /** The longest side of a picture that the chip can take. */
    val longest: Int

    init {
        EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1)
        val config = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(
            display,
            intArrayOf(EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE),
            0, config, 0, 1, IntArray(1), 0,
        )
        context = EGL14.eglCreateContext(display, config[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        surface = EGL14.eglCreatePbufferSurface(display, config[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw ImageProblem(ImageProblem.Kind.NO_GRAPHICS)
        longest = min(16_384, IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0])
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DITHER)
    }

    /** Takes orders again after another one was used on the same thread. */
    fun use() { EGL14.eglMakeCurrent(display, surface, surface, context) }

    /** A program that gives every pixel its color. */
    class Program(val id: Int) {
        private val places = HashMap<String, Int>()
        private fun place(name: String) = places.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }
        fun set(name: String, value: Float) = GLES30.glUniform1f(place(name), value)
        fun set(name: String, x: Float, y: Float) = GLES30.glUniform2f(place(name), x, y)
        fun set(name: String, value: Int) = GLES30.glUniform1i(place(name), value)
        fun use() = GLES30.glUseProgram(id)
    }

    fun program(colors: String): Program {
        val program = GLES30.glCreateProgram()
        for ((type, code) in listOf(GLES30.GL_VERTEX_SHADER to CORNERS, GLES30.GL_FRAGMENT_SHADER to colors)) {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, code)
            GLES30.glCompileShader(shader)
            GLES30.glAttachShader(program, shader)
            GLES30.glDeleteShader(shader)
        }
        GLES30.glLinkProgram(program)
        val isLinked = IntArray(1).also { GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, it, 0) }[0] != 0
        if (!isLinked) throw ImageProblem(ImageProblem.Kind.NO_GRAPHICS, IllegalStateException(GLES30.glGetProgramInfoLog(program)))
        return Program(program)
    }

    fun textures(count: Int) = IntArray(count).also { GLES30.glGenTextures(count, it, 0) }
    fun frame() = IntArray(1).also { GLES30.glGenFramebuffers(1, it, 0) }[0]

    /** What is drawn next goes into this texture. */
    fun drawInto(frame: Int, texture: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0)
    }

    /** How the bound texture is read, between its pixels and past its edges. */
    fun reading(kind: Int, smaller: Int, larger: Int) {
        GLES30.glTexParameteri(kind, GLES30.GL_TEXTURE_MIN_FILTER, smaller)
        GLES30.glTexParameteri(kind, GLES30.GL_TEXTURE_MAG_FILTER, larger)
        for (side in listOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_TEXTURE_WRAP_R)) GLES30.glTexParameteri(kind, side, GLES30.GL_CLAMP_TO_EDGE)
    }

    fun draw() = GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

    fun check() {
        when (GLES30.glGetError()) {
            GLES30.GL_NO_ERROR -> Unit
            GLES30.GL_OUT_OF_MEMORY -> throw ImageProblem(ImageProblem.Kind.TOO_BIG)
            else -> throw ImageProblem(ImageProblem.Kind.NO_GRAPHICS)
        }
    }

    /** What was made on the chip goes too. */
    override fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
    }

    private companion object {
        const val CORNERS = """#version 300 es
void main() { gl_Position = vec4(vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0, 0.0, 1.0); }"""
    }
}
