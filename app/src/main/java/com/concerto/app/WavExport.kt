package com.concerto.app

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.min

object WavExport {
    const val BLOCK = 8192
    private const val CHANNELS = 2

    fun frames(project: Project): Long = ceil(project.end() * SR).toLong()

    fun write(project: Project, out: OutputStream, float32: Boolean, progress: (Double) -> Unit) =
        writeFormat(project, out, if (float32) 2 else 0, progress)

    /** fmt: 0 16-bit PCM, 1 24-bit PCM, 2 32-bit float. Title, artist and so on from the Track tags go in a LIST INFO chunk. */
    fun writeFormat(project: Project, out: OutputStream, fmt: Int, progress: (Double) -> Unit) {
        val total = frames(project)
        val float32 = fmt == 2
        val bytesPer = when (fmt) { 0 -> 2; 1 -> 3; else -> 4 }
        val info = infoChunk(project)
        val head = header(total, fmt, info.size)
        require(head.size + total * bytesPer * CHANNELS + info.size < 0xFFFFFFFFL) { "Too long for a WAV file" }
        val o = out.buffered(65536)
        o.write(head)
        val buf = FloatArray(BLOCK * CHANNELS)
        val bb = ByteBuffer.allocate(BLOCK * CHANNELS * bytesPer).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0L
        val dither = Dither(DITHER_MODE)
        while (pos < total) {
            val n = min(BLOCK.toLong(), total - pos).toInt()
            java.util.Arrays.fill(buf, 0f)
            mixInto(project, buf, pos)
            bb.clear()
            val count = n * CHANNELS
            when (fmt) {
                2 -> for (i in 0 until count) bb.putFloat(buf[i])
                1 -> for (i in 0 until count) {
                    val v = Math.round(buf[i] * 8388608f).coerceIn(-8388608, 8388607)
                    bb.put((v and 0xFF).toByte())
                    bb.put(((v shr 8) and 0xFF).toByte())
                    bb.put(((v shr 16) and 0xFF).toByte())
                }
                else -> for (i in 0 until count) bb.putShort(dither.q(buf[i], i))
            }
            o.write(bb.array(), 0, count * bytesPer)
            pos += n
            progress(pos.toDouble() / total)
        }
        o.write(info)
        o.flush()
    }

    /** A RIFF LIST chunk of INFO tags, or nothing when no metadata was entered. */
    private fun infoChunk(project: Project): ByteArray {
        val meta = MetaTags.normalize(project.meta)
        val body = java.io.ByteArrayOutputStream()
        for ((key, id) in MetaTags.INFO) {
            val v = meta[key] ?: continue
            if (v.isEmpty()) continue
            val bytes = v.toByteArray(Charsets.UTF_8) + byteArrayOf(0)
            body.write(id.toByteArray(Charsets.US_ASCII))
            body.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.size).array())
            body.write(bytes)
            if (bytes.size % 2 == 1) body.write(0)
        }
        if (body.size() == 0) return ByteArray(0)
        val out = ByteBuffer.allocate(12 + body.size()).order(ByteOrder.LITTLE_ENDIAN)
        out.put("LIST".toByteArray(Charsets.US_ASCII))
        out.putInt(4 + body.size())
        out.put("INFO".toByteArray(Charsets.US_ASCII))
        out.put(body.toByteArray())
        return out.array()
    }

    private fun header(frames: Long, fmt: Int, extra: Int): ByteArray {
        val float32 = fmt == 2
        val bytesPer = when (fmt) { 0 -> 2; 1 -> 3; else -> 4 }
        val data = frames * bytesPer * CHANNELS
        val size = if (float32) 58 else 44
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII))
        b.putInt((size - 8 + data + extra).toInt())
        b.put("WAVE".toByteArray(Charsets.US_ASCII))
        b.put("fmt ".toByteArray(Charsets.US_ASCII))
        b.putInt(if (float32) 18 else 16)
        b.putShort((if (float32) 3 else 1).toShort())
        b.putShort(CHANNELS.toShort())
        b.putInt(SR)
        b.putInt(SR * bytesPer * CHANNELS)
        b.putShort((bytesPer * CHANNELS).toShort())
        b.putShort((bytesPer * 8).toShort())
        if (float32) {
            b.putShort(0)
            b.put("fact".toByteArray(Charsets.US_ASCII))
            b.putInt(4)
            b.putInt(frames.toInt())
        }
        b.put("data".toByteArray(Charsets.US_ASCII))
        b.putInt(data.toInt())
        return b.array()
    }
}
