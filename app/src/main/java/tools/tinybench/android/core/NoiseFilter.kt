package tools.tinybench.android.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.opengl.GLES30
import android.opengl.GLUtils
import androidx.exifinterface.media.ExifInterface
import androidx.core.graphics.createBitmap
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How much noise is taken out, each from 0 to 100. */
data class NoiseMix(val grain: Int = 60, val color: Int = 80, /** How much fine detail comes back where the photo has any. */ val detail: Int = 30) {
    companion object {
        fun isoOf(file: File): Int? = try {
            ExifInterface(file).getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.substringBefore(',')?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        } catch (_: IOException) { null }

        /** Where to start for a photo that was taken at this ISO. */
        fun forIso(iso: Int?): NoiseMix {
            if (iso == null || iso <= 0) return NoiseMix()
            val grain = (0.3 + 0.12 * log2(max(50, iso) / 100.0)).coerceIn(0.25, 0.9)
            fun tidy(value: Double) = (value * 20).roundToInt() * 5
            return NoiseMix(tidy(grain), tidy((grain + 0.2).coerceIn(0.5, 1.0)), if (iso >= 3200) 25 else 35)
        }
    }
}

/** How strong the noise in a photo is, as a standard deviation from 0 to 1. */
data class Noise(val grain: Double, val color: Double) {
    companion object {
        /**
         * From a 3 × 3 pattern that leaves out smooth shading and straight edges (Immerkær 1996). The median is taken, so that
         * texture doesn't count as noise. Looks at about 250,000 places.
         */
        fun of(picture: Bitmap): Noise {
            val (w, h) = picture.width to picture.height
            if (w < 3 || h < 3) return Noise(0.0, 0.0)
            val step = max(1, sqrt((w - 2.0) * (h - 2) / 250_000).roundToInt())
            val rows = IntArray(w * 3)
            val most = ((h - 2) / step + 1) * ((w - 2) / step + 1)
            val grain = FloatArray(most)
            val color = FloatArray(most * 2)
            var count = 0
            for (y in 1 until h - 1 step step) {
                picture.getPixels(rows, 0, w, 0, y - 1, w, 3)
                for (x in 1 + (y / step) % step until w - 1 step step) {
                    var sumY = 0f; var sumB = 0f; var sumR = 0f
                    for (j in 0..2) for (i in 0..2) {
                        val pixel = rows[j * w + x + i - 1]
                        val r = (pixel shr 16 and 0xFF) / 255f; val g = (pixel shr 8 and 0xFF) / 255f; val b = (pixel and 0xFF) / 255f
                        val light = 0.299f * r + 0.587f * g + 0.114f * b
                        val weight = PATTERN[j * 3 + i]
                        sumY += weight * light; sumB += weight * (b - light); sumR += weight * (r - light)
                    }
                    if (count == most) break
                    grain[count] = abs(sumY); color[count * 2] = abs(sumB); color[count * 2 + 1] = abs(sumR)
                    count++
                }
            }
            fun middle(values: FloatArray, size: Int): Double { values.sort(0, size); return if (size == 0) 0.0 else values[size / 2] / (0.6745 * 6) }
            return Noise(middle(grain, count), middle(color, count * 2))
        }

        private val PATTERN = floatArrayOf(1f, -2f, 1f, -2f, 4f, -2f, 1f, -2f, 1f)
    }
}

/**
 * Takes grain and color speckles out of a photo on the graphics chip, with the website's own math: each pixel becomes an
 * average of the pixels nearby whose surroundings look the same, and then the color is smoothed along the clean light. Done
 * in tiles, so that a large photo fits.
 */
class NoiseFilter : Closeable {
    private val chip = Graphics()
    private val light = chip.program(LIGHT)
    private val color = chip.program(COLOR)
    private val mixing = chip.program(MIX)
    /** The part itself, its clean light, all of it clean, and the mix. */
    private val sheets = chip.textures(4)
    private val frame = chip.frame()
    private var sheetSize = 0 to 0

    init {
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        val canHalf = "EXT_color_buffer_half_float" in extensions || "EXT_color_buffer_float" in extensions
        if (!canHalf) throw ImageProblem(ImageProblem.Kind.NO_GRAPHICS)
    }


    /** The [part] of the photo without noise. The rest of the photo counts too, so parts fit together. */
    fun clean(photo: Bitmap, part: Rect, noise: Noise, mix: NoiseMix, goOn: () -> Unit = {}): Bitmap {
        val made = try {
            createBitmap(part.width(), part.height(), colorSpace = photo.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
        } catch (e: OutOfMemoryError) {
            throw ImageProblem(ImageProblem.Kind.TOO_BIG, e)
        }
        made.setHasAlpha(photo.hasAlpha())
        val canvas = Canvas(made)
        val plain = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        for (top in part.top until part.bottom step TILE) for (left in part.left until part.right step TILE) {
            goOn()
            val width = min(TILE, part.right - left); val height = min(TILE, part.bottom - top)
            // The edges of the photo have nothing beyond them. The filter looks at the last pixels again there.
            val from = Rect(max(0, left - AROUND), max(0, top - AROUND), min(photo.width, left + width + AROUND), min(photo.height, top + height + AROUND))
            val tile = createBitmap(from.width(), from.height(), colorSpace = photo.colorSpace ?: made.colorSpace!!)
            tile.setHasAlpha(photo.hasAlpha())
            Canvas(tile).drawBitmap(photo, -from.left.toFloat(), -from.top.toFloat(), plain)
            clean(tile, noise, mix)
            val data = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(left - from.left, top - from.top, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, data)
            chip.check()
            data.rewind()
            tile.recycle()
            val done = createBitmap(width, height, colorSpace = made.colorSpace!!)
            done.setHasAlpha(photo.hasAlpha())
            done.copyPixelsFromBuffer(data)
            canvas.drawBitmap(done, (left - part.left).toFloat(), (top - part.top).toFloat(), plain)
            done.recycle()
        }
        return made
    }

    private fun clean(tile: Bitmap, noise: Noise, mix: NoiseMix) {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sheets[0])
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, tile, 0)
        chip.reading(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST, GLES30.GL_NEAREST)
        if (sheetSize != tile.width to tile.height) {
            sheetSize = tile.width to tile.height
            for (at in 1..3) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sheets[at])
                if (at == 3) GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, tile.width, tile.height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
                else GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, tile.width, tile.height, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
                chip.reading(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST, GLES30.GL_NEAREST)
            }
        }
        for (at in 0..2) { GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + at); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sheets[at]) }
        GLES30.glViewport(0, 0, tile.width, tile.height)
        val grain = max(noise.grain, 0.002).toFloat()
        val speckle = 2.2f * max(noise.color, 0.002).toFloat()
        chip.drawInto(frame, sheets[1])
        light.use()
        light.set("src", 0); light.set("s2", 2 * grain * grain); light.set("h2", 0.85f * grain * 0.85f * grain)
        chip.draw()
        chip.drawInto(frame, sheets[2])
        color.use()
        color.set("src", 0); color.set("lum", 1); color.set("g2", 2 * 2.5f * grain * 2.5f * grain); color.set("c2", 2 * speckle * speckle)
        chip.draw()
        chip.drawInto(frame, sheets[3])
        mixing.use()
        mixing.set("src", 0); mixing.set("den", 2)
        mixing.set("grain", mix.grain / 100f); mixing.set("color", mix.color / 100f); mixing.set("detail", mix.detail / 100f)
        chip.draw()
    }

    override fun close() = chip.close()

    private companion object {
        const val TILE = 1024
        /** How far the filters look, one after the other. */
        const val AROUND = 3 + 1 + 4 + 1

        const val HEAD = """#version 300 es
precision highp float; precision highp int; precision highp sampler2D;
out vec4 o;
// Android keeps colors multiplied by how much they cover.
vec3 plain(vec4 c) { return c.a > 0.0 ? c.rgb / c.a : vec3(0.0); }
vec3 parts(vec3 c) { float y = dot(c, vec3(0.299, 0.587, 0.114)); return vec3(y, c.b - y, c.r - y); }
"""

        const val LIGHT = HEAD + """uniform sampler2D src; uniform float s2, h2;
float Y(ivec2 q) { return dot(plain(texelFetch(src, clamp(q, ivec2(0), textureSize(src, 0) - 1), 0)), vec3(0.299, 0.587, 0.114)); }
void main() {
  ivec2 c = ivec2(gl_FragCoord.xy);
  float here[9];
  for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) here[j * 3 + i] = Y(c + ivec2(i - 1, j - 1));
  float sum = 0.0, ws = 0.0, most = 0.0;
  for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
    if (dx == 0 && dy == 0) continue;
    float d2 = 0.0, middle = 0.0;
    for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) {
      float there = Y(c + ivec2(dx + i - 1, dy + j - 1)); float e = here[j * 3 + i] - there; d2 += e * e;
      if (i == 1 && j == 1) middle = there;
    }
    float w = exp(-max(d2 / 9.0 - s2, 0.0) / h2);
    sum += w * middle; ws += w; most = max(most, w);
  }
  float self = most > 0.0 ? most : 1.0;
  o = vec4((sum + self * here[4]) / (ws + self), 0.0, 0.0, 1.0);
}"""

        const val COLOR = HEAD + """uniform sampler2D src; uniform sampler2D lum; uniform float g2, c2;
void main() {
  ivec2 c = ivec2(gl_FragCoord.xy), last = textureSize(src, 0) - 1;
  float y0 = texelFetch(lum, c, 0).r; vec2 c0 = parts(plain(texelFetch(src, c, 0))).yz;
  vec2 s = vec2(0.0); float ws = 0.0;
  for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
    ivec2 q = clamp(c + ivec2(dx, dy), ivec2(0), last);
    vec2 cc = parts(plain(texelFetch(src, q, 0))).yz; float dy0 = texelFetch(lum, q, 0).r - y0; vec2 dc = cc - c0;
    float w = exp(-float(dx * dx + dy * dy) / 8.0 - dy0 * dy0 / g2 - dot(dc, dc) / c2);
    s += w * cc; ws += w;
  }
  o = vec4(y0, s / ws, 1.0);
}"""

        /** Light and color are mixed on their own. Where the clean photo has edges or texture, some of its own light comes back. */
        const val MIX = HEAD + """uniform sampler2D src; uniform sampler2D den; uniform float grain, color, detail;
float clean(ivec2 q) { return texelFetch(den, clamp(q, ivec2(0), textureSize(den, 0) - 1), 0).r; }
void main() {
  ivec2 c = ivec2(gl_FragCoord.xy);
  vec4 s = texelFetch(src, c, 0);
  vec3 a = parts(plain(s)), d = texelFetch(den, c, 0).rgb;
  float edge = abs(clean(c + ivec2(1, 0)) - clean(c - ivec2(1, 0))) + abs(clean(c + ivec2(0, 1)) - clean(c - ivec2(0, 1)));
  float t = clamp((edge - 0.008) / 0.05, 0.0, 1.0);
  float y = mix(a.x, d.x, grain * (1.0 - detail * t * 0.85));
  vec2 k = mix(a.yz, d.yz, color);
  float r = y + k.y, b = y + k.x, g = (y - 0.299 * r - 0.114 * b) / 0.587;
  // A little uneven, so smooth skies don't get steps.
  float bump = (float((c.x & 1) * 2 + (c.y & 1) * 3 & 3) / 4.0 - 0.375) * 0.5 / 255.0;
  o = vec4(clamp(vec3(r, g, b) + bump, 0.0, 1.0) * s.a, s.a);
}"""
    }
}
