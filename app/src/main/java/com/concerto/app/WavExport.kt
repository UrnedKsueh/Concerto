package com.concerto.app

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.min

/**
 * How an export is rendered. [rate] is the sample rate of the file, which is resampled from the engine rate when it
 * differs. [normalize] raises or lowers the whole file so its loudest peak lands on [WavExport.NORMALIZE_DB]. [dither]
 * is the mode used for 16-bit files (0 none, 1 rectangular, 2 triangular, 3 shaped), or null to follow Preferences.
 * Setting [cancel] to true stops the export with a CancellationException.
 */
data class ExportOptions(
    val fmt: Int = 0,
    val rate: Int = SR,
    val normalize: Boolean = false,
    val dither: Int? = null,
    val cancel: java.util.concurrent.atomic.AtomicBoolean? = null
)

object WavExport {
    const val BLOCK = 8192
    private const val CHANNELS = 2

    /** Where normalizing puts the loudest peak, in dB under full scale. */
    const val NORMALIZE_DB = -1.0

    fun frames(project: Project): Long = ceil(project.end() * SR).toLong()

    /** How many frames a file holds when [total] frames at the engine rate are written at [rate]. */
    fun framesAt(total: Long, rate: Int): Long = if (rate == SR) total else ceil(total.toDouble() * rate / SR).toLong()

    fun write(project: Project, out: OutputStream, float32: Boolean, progress: (Double) -> Unit) =
        writeFormat(project, out, if (float32) 2 else 0, progress)

    /** fmt: 0 16-bit PCM, 1 24-bit PCM, 2 32-bit float. Title, artist and so on from the Track tags go in a LIST INFO chunk. */
    fun writeFormat(project: Project, out: OutputStream, fmt: Int, progress: (Double) -> Unit) =
        writeRange(project, out, fmt, 0L, frames(project), null, progress)

    /**
     * Writes the frames from [from] up to [to]. With [only] set, that track alone is rendered (see [mixTrackInto]),
     * so every stem of a project has the same length and lines up with the others.
     */
    fun writeRange(project: Project, out: OutputStream, fmt: Int, from: Long, to: Long, only: Track?, progress: (Double) -> Unit) =
        writeWith(project, out, ExportOptions(fmt = fmt), from, to, only, progress)

    /** The full export, with a chosen sample rate, normalizing, dither and a way to cancel. */
    fun writeWith(project: Project, out: OutputStream, opts: ExportOptions, from: Long, to: Long, only: Track?, progress: (Double) -> Unit) {
        val total = (to - from).coerceAtLeast(0L)
        val fmt = opts.fmt
        val bytesPer = when (fmt) { 0 -> 2; 1 -> 3; else -> 4 }
        val resampler = if (opts.rate != SR && total > 0) StreamResampler(SR, opts.rate, total) else null
        val outTotal = resampler?.outTotal ?: total
        val info = infoChunk(project)
        val head = header(outTotal, fmt, info.size, opts.rate)
        require(head.size + outTotal * bytesPer * CHANNELS + info.size < 0xFFFFFFFFL) { "Too long for a WAV file" }

        // Normalizing takes a first pass to find the loudest peak, which is the first half of the progress.
        var gain = 1f
        var share = 0.0
        if (opts.normalize && total > 0) {
            val peak = measurePeak(project, from, total, only, opts.cancel) { f -> progress(f * 0.5) }
            if (peak > 1e-6f) gain = (Math.pow(10.0, NORMALIZE_DB / 20.0) / peak).toFloat()
            share = 0.5
        }

        val o = out.buffered(65536)
        o.write(head)
        val buf = FloatArray(BLOCK * CHANNELS)
        val outBuf = FloatArray((BLOCK * 2 + 64) * CHANNELS)
        val bb = ByteBuffer.allocate((BLOCK * 2 + 64) * CHANNELS * bytesPer).order(ByteOrder.LITTLE_ENDIAN)
        val dither = Dither(if (fmt == 0) (opts.dither ?: DITHER_MODE) else 0)

        fun renderBlock(pos: Long): Int {
            val n = min(BLOCK.toLong(), total - pos).toInt()
            java.util.Arrays.fill(buf, 0f)
            if (only == null) mixInto(project, buf, from + pos) else mixTrackInto(only, buf, from + pos)
            if (gain != 1f) for (i in 0 until n * CHANNELS) buf[i] *= gain
            return n
        }

        var srcPos = 0L
        var written = 0L
        while (written < outTotal) {
            if (opts.cancel?.get() == true) throw java.util.concurrent.CancellationException()
            val q: FloatArray
            var produced: Int
            if (resampler == null) {
                produced = renderBlock(srcPos)
                srcPos += produced
                q = buf
            } else {
                q = outBuf
                produced = 0
                while (produced == 0) {
                    if (srcPos < total) {
                        val n = renderBlock(srcPos)
                        srcPos += n
                        produced = resampler.process(buf, n, outBuf)
                    } else {
                        produced = resampler.finish(outBuf)
                        break
                    }
                }
            }
            if (produced == 0) break
            bb.clear()
            val count = produced * CHANNELS
            when (fmt) {
                2 -> for (i in 0 until count) bb.putFloat(q[i])
                1 -> for (i in 0 until count) {
                    val v = Math.round(q[i] * 8388608f).coerceIn(-8388608, 8388607)
                    bb.put((v and 0xFF).toByte())
                    bb.put(((v shr 8) and 0xFF).toByte())
                    bb.put(((v shr 16) and 0xFF).toByte())
                }
                else -> for (i in 0 until count) bb.putShort(dither.q(q[i], i))
            }
            o.write(bb.array(), 0, count * bytesPer)
            written += produced
            progress(share + (1.0 - share) * written.toDouble() / outTotal)
        }
        o.write(info)
        o.flush()
    }

    /** The loudest sample of the range, found by rendering it once without writing. */
    private fun measurePeak(
        project: Project, from: Long, total: Long, only: Track?,
        cancel: java.util.concurrent.atomic.AtomicBoolean?, progress: (Double) -> Unit
    ): Float {
        val buf = FloatArray(BLOCK * CHANNELS)
        var pos = 0L
        var peak = 0f
        while (pos < total) {
            if (cancel?.get() == true) throw java.util.concurrent.CancellationException()
            val n = min(BLOCK.toLong(), total - pos).toInt()
            java.util.Arrays.fill(buf, 0f)
            if (only == null) mixInto(project, buf, from + pos) else mixTrackInto(only, buf, from + pos)
            for (i in 0 until n * CHANNELS) {
                val a = Math.abs(buf[i])
                if (a > peak) peak = a
            }
            pos += n
            progress(pos.toDouble() / total)
        }
        return peak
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

    private fun header(frames: Long, fmt: Int, extra: Int, rate: Int): ByteArray {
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
        b.putInt(rate)
        b.putInt(rate * bytesPer * CHANNELS)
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
