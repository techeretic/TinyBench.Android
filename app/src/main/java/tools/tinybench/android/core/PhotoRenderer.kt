package tools.tinybench.android.core

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Half
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min

/**
 * Changes the light and colors of a photo on the graphics chip, with the website's own math. Everything on one thread, as
 * the chip needs. A large photo is made in strips, so that it never has to be in memory twice.
 */
class PhotoRenderer : Closeable {
    private val chip = Graphics()
    private val program: Graphics.Program
    private val photo: Int
    private val table: Int
    private val target: Int
    private val frame: Int
    private var width = 0
    private var height = 0
    private var space: ColorSpace? = null
    private var hasAlpha = false
    private var tableSize = 0
    private var targetWidth = 0
    private var buffer: ByteBuffer? = null
    val longest get() = chip.longest

    init {
        program = chip.program(COLORS)
        program.use()
        val names = chip.textures(3)
        photo = names[0]; table = names[1]; target = names[2]
        frame = chip.frame()
        program.set("src", 0)
        program.set("lut", 1)
        setTable(null)
    }

    /** Takes orders again after another one was used on the same thread. */
    fun resume() = chip.use()

    /** The photo to work on. It isn't needed any more after this. */
    fun setPhoto(picture: Bitmap) {
        val plain = if (picture.config == Bitmap.Config.ARGB_8888) picture else picture.copy(Bitmap.Config.ARGB_8888, false)
        width = plain.width; height = plain.height; space = plain.colorSpace; hasAlpha = plain.hasAlpha()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, photo)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, plain, 0)
        if (plain !== picture) plain.recycle()
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        chip.reading(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR)
        chip.check()
    }

    @SuppressLint("HalfFloat") // It is meant to be one here.
    fun setTable(colors: ColorTable?) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, table)
        val size = colors?.size ?: 2
        val values = colors?.colors ?: FloatArray(32)
        val slice = size * size * 4
        val data = ByteBuffer.allocateDirect(slice * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGBA16F, size, size, size, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
        // One slice at a time, as the emulator only takes the first of several.
        for (at in 0 until size) {
            data.clear()
            for (value in 0 until slice) data.put(Half.toHalf(values[at * slice + value]))
            data.rewind()
            GLES30.glTexSubImage3D(GLES30.GL_TEXTURE_3D, 0, 0, 0, at, size, size, 1, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, data)
        }
        chip.reading(GLES30.GL_TEXTURE_3D, GLES30.GL_LINEAR, GLES30.GL_LINEAR)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        tableSize = if (colors == null) 0 else size
        chip.check()
    }

    /** The photo with these changes. [strength] is how much of the color table is used, from 0 to 1. [into] is used again if it fits. */
    fun draw(edit: PhotoEdit, strength: Float = 0f, into: Bitmap? = null, goOn: () -> Unit = {}): Bitmap {
        val made = into?.takeIf { it.width == width && it.height == height && it.colorSpace == space } ?: create(height)
        made.setHasAlpha(hasAlpha)
        val rows = min(STRIP, height)
        if (targetWidth != width) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, target)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, STRIP, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            chip.drawInto(frame, target)
            targetWidth = width
            buffer = ByteBuffer.allocateDirect(width * STRIP * 4).order(ByteOrder.nativeOrder())
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, photo)
        GLES30.glViewport(0, 0, width, STRIP)
        for (what in Adjustment.entries) program.set(what.code, edit[what] / 100f)
        program.set("lutMix", if (tableSize == 0) 0f else strength)
        program.set("lutSize", tableSize.toFloat())
        // The wide blur for clarity is about a hundredth of the photo, whatever its size.
        program.set("blurLod", max(0f, log2(max(width, height) / 100f)))
        program.set("aspect", width.toFloat() / height)
        program.set("size", width.toFloat(), height.toFloat())
        val data = buffer!!
        val strip = create(rows)
        val canvas = Canvas(made)
        val plain = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        try {
            for (top in 0 until height step STRIP) {
                goOn()
                program.set("top", top.toFloat())
                chip.draw()
                data.clear()
                GLES30.glReadPixels(0, 0, width, rows, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, data)
                data.rewind()
                strip.copyPixelsFromBuffer(data)
                canvas.drawBitmap(strip, 0f, top.toFloat(), plain)
            }
        } finally {
            strip.recycle()
        }
        chip.check()
        return made
    }

    private fun create(rows: Int): Bitmap = try {
        createBitmap(width, rows, colorSpace = space ?: ColorSpace.get(ColorSpace.Named.SRGB))
    } catch (e: OutOfMemoryError) {
        throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
    }

    override fun close() = chip.close()

    private companion object {
        const val STRIP = 512

        const val COLORS = """#version 300 es
precision highp float;
precision highp sampler3D;
out vec4 o;
uniform sampler2D src; uniform sampler3D lut;
uniform float lutMix, lutSize, blurLod, aspect, top;
uniform vec2 size;
uniform float ex, br, ct, hi, sh, wh, bk, tp, tn, sa, vi, sp, cl, vg, gr;
// Android keeps colors multiplied by how much they cover.
vec3 plain(vec4 c) { return c.a > 0.0 ? c.rgb / c.a : vec3(0.0); }
float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 lin(vec3 c) { return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c)); }
vec3 srgb(vec3 c) { c = max(c, 0.0); return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233)) + 3.7) * 43758.5453); }
void main() {
  vec2 at = gl_FragCoord.xy + vec2(0.0, top);
  vec2 uv = at / size, texel = 1.0 / size;
  vec4 s = texelFetch(src, ivec2(min(at, size - 0.5)), 0);
  vec3 c = plain(s);
  // Detail: sharpening against the 4 neighbours, clarity against a wide blur.
  vec3 nb = (plain(textureLod(src, uv + vec2(texel.x, 0.0), 0.0)) + plain(textureLod(src, uv - vec2(texel.x, 0.0), 0.0))
           + plain(textureLod(src, uv + vec2(0.0, texel.y), 0.0)) + plain(textureLod(src, uv - vec2(0.0, texel.y), 0.0))) * 0.25;
  c += (c - nb) * sp * 2.0;
  float L0 = luma(c);
  float Lb = luma(plain(textureLod(src, uv, blurLod)));
  c += (L0 - Lb) * cl * 1.2 * (4.0 * L0 * (1.0 - L0) + 0.1);
  // Exposure and white balance, in linear light.
  vec3 l = lin(clamp(c, 0.0, 1.0)) * exp2(ex * 2.0);
  l *= vec3(1.0 + tp * 0.3, 1.0 - tn * 0.25, 1.0 - tp * 0.3) * vec3(1.0 + tn * 0.08, 1.0, 1.0 + tn * 0.08);
  c = srgb(l);
  // Whites and blacks move the end points.
  float bp = -bk * 0.12, wp = 1.0 - wh * 0.25;
  c = (c - bp) / (wp - bp);
  // Brightness bends the mid-tones; contrast is an S-curve around middle gray.
  c = pow(max(c, 0.0), vec3(exp2(-br * 0.9)));
  vec3 cc = clamp(c, 0.0, 1.0);
  vec3 sc = cc * cc * (3.0 - 2.0 * cc);
  c = ct >= 0.0 ? mix(c, sc, ct) : mix(c, vec3(0.5) + (c - 0.5) * 0.6, -ct);
  // Highlights and shadows: lift or lower each end, keeping the hue.
  float L = max(luma(c), 1e-4);
  float dL = sh * 0.45 * pow(1.0 - clamp(L, 0.0, 1.0), 2.0) * clamp(L * 3.0, 0.15, 1.0)
           + hi * 0.45 * pow(clamp(L, 0.0, 1.0), 2.0);
  c *= max(L + dL, 0.0) / L;
  // Saturation and vibrance, which protects colors that are already strong.
  L = luma(c);
  c = mix(vec3(L), c, 1.0 + sa);
  float sat = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
  c = mix(vec3(L), c, 1.0 + vi * (1.0 - clamp(sat, 0.0, 1.0)));
  c = clamp(c, 0.0, 1.0);
  if (lutMix > 0.0) c = mix(c, texture(lut, (c * (lutSize - 1.0) + 0.5) / lutSize).rgb, lutMix);
  // Vignette (negative darkens the corners) and grain.
  vec2 d = (uv - 0.5) * vec2(aspect, 1.0) / max(aspect, 1.0) * 2.0;
  float r = length(d) / 1.4142;
  c *= 1.0 + vg * smoothstep(0.35, 1.0, r) * (vg < 0.0 ? 1.0 : 0.6);
  if (gr > 0.0) c += (hash(floor(at / 1.5)) - 0.5) * gr * 0.18;
  o = vec4(clamp(c, 0.0, 1.0) * s.a, s.a);
}"""
    }
}
