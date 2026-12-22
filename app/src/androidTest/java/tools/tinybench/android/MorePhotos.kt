package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Kinds of photos that Android can read but has no simple way to make. */
object MorePhotos {
    /** A camera's RAW file, as in the iOS app's Samples: brighter to the right. */
    fun raw(folder: File, name: String = "raw.dng", width: Int = 512, height: Int = 384): File {
        class Entry(val tag: Int, val type: Int, val count: Int, var bytes: ByteArray)
        fun little(size: Int, fill: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()
        fun short(vararg values: Int) = little(values.size * 2) { values.forEach { putShort(it.toShort()) } }
        fun long(vararg values: Int) = little(values.size * 4) { values.forEach { putInt(it) } }
        val pixels = little(width * height * 2) {
            for (y in 0 until height) for (x in 0 until width) putShort((8000 + x * 60 + if (y % 2 == x % 2) 0 else 9000).toShort())
        }
        val camera = "TestCam\u0000".toByteArray()
        val matrix = IntArray(18) { if (it % 2 == 1 || it % 8 == 0) 10000 else 0 }
        val entries = listOf(
            Entry(254, 4, 1, long(0)), Entry(256, 4, 1, long(width)), Entry(257, 4, 1, long(height)), Entry(258, 3, 1, short(16)),
            Entry(259, 3, 1, short(1)), Entry(262, 3, 1, short(32803)), Entry(271, 2, 8, camera), Entry(272, 2, 8, camera),
            Entry(273, 4, 1, long(0)), Entry(274, 3, 1, short(1)), Entry(277, 3, 1, short(1)), Entry(278, 4, 1, long(height)),
            Entry(279, 4, 1, long(pixels.size)), Entry(284, 3, 1, short(1)), Entry(33421, 3, 2, short(2, 2)),
            Entry(33422, 1, 4, byteArrayOf(0, 1, 1, 2)), Entry(50706, 1, 4, byteArrayOf(1, 4, 0, 0)), Entry(50707, 1, 4, byteArrayOf(1, 1, 0, 0)),
            Entry(50708, 2, 8, camera), Entry(50717, 4, 1, long(65535)), Entry(50721, 10, 9, long(*matrix)),
            Entry(50728, 5, 3, long(1, 1, 1, 1, 1, 1)), Entry(50778, 3, 1, short(21)),
        )
        val extraStart = 8 + 2 + entries.size * 12 + 4
        val extras = entries.filter { it.bytes.size > 4 }
        entries.first { it.tag == 273 }.bytes = long(extraStart + extras.sumOf { it.bytes.size })
        var place = extraStart
        return File(folder, name).also { file ->
            file.outputStream().use { out ->
                out.write("II".toByteArray() + short(42) + long(8) + short(entries.size))
                for (entry in entries) {
                    out.write(short(entry.tag, entry.type) + long(entry.count))
                    if (entry.bytes.size > 4) out.write(long(place)).also { place += entry.bytes.size } else out.write(entry.bytes.copyOf(4))
                }
                out.write(long(0))
                extras.forEach { out.write(it.bytes) }
                out.write(pixels)
            }
        }
    }

    /** 512 × 512, bright on the left and dark on the right, turned a quarter. Null if this phone can't make HEIC files. */
    fun heic(folder: File, name: String = "photo.heic", side: Int = 512): File? {
        val shape = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, side, side)
        val maker = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(shape) ?: return null
        shape.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        shape.setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
        shape.setInteger(MediaFormat.KEY_FRAME_RATE, 1)
        shape.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0)
        val file = File(folder, name)
        val codec = MediaCodec.createByCodecName(maker)
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF)
        try {
            muxer.setOrientationHint(90)
            codec.configure(shape, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val input = codec.dequeueInputBuffer(5_000_000)
            codec.getInputImage(input)!!.planes.forEachIndexed { index, plane ->
                val size = if (index == 0) side else side / 2
                for (y in 0 until size) for (x in 0 until size) {
                    val value = if (index > 0) 128 else if (x < size / 2) 220 else 40
                    plane.buffer.put(y * plane.rowStride + x * plane.pixelStride, value.toByte())
                }
            }
            codec.queueInputBuffer(input, 0, side * side * 3 / 2, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            val info = MediaCodec.BufferInfo()
            var track = -1
            while (true) {
                val output = codec.dequeueOutputBuffer(info, 5_000_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val made = codec.outputFormat
                    made.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_IMAGE_ANDROID_HEIC)
                    made.setInteger(MediaFormat.KEY_IS_DEFAULT, 1)
                    track = muxer.addTrack(made)
                    muxer.start()
                } else if (output >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, codec.getOutputBuffer(output)!!, info)
                        break
                    }
                    codec.releaseOutputBuffer(output, false)
                } else if (output == MediaCodec.INFO_TRY_AGAIN_LATER) error("no picture")
            }
            muxer.stop()
        } finally {
            codec.release()
            muxer.release()
        }
        return file
    }

    /** See-through on the right half. */
    fun halfClear(folder: File, name: String = "clear.png") = File(folder, name).also { file ->
        val picture = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        Canvas(picture).drawRect(0f, 0f, 100f, 100f, Paint().apply { color = Color.RED })
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
