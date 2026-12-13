package com.concerto.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Edits behind the track menu (Format, Rate, Resample, Make stereo). They only touch data, so the
 * caller does the undo checkpoint first and refreshes afterwards. Concerto plays everything at SR.
 */
object TrackOps {
    /** Rounds samples to the grid of a 16 or 24 bit file, which is what converting to that format does. */
    fun quantize(src: FloatArray, bits: Int): FloatArray {
        val scale = (1L shl (bits - 1)).toFloat()
        val max = scale - 1f
        return FloatArray(src.size) { i ->
            Math.round((src[i] * scale).coerceIn(-scale, max)) / scale
        }
    }

    /**
     * Resample to a new length by linear interpolation. When the result is shorter, the source is
     * averaged over a window first (a simple low-pass), so fast detail folds away instead of aliasing.
     */
    fun resampleLinear(src: FloatArray, outLen: Int): FloatArray {
        if (src.isEmpty() || outLen <= 0) return FloatArray(0)
        if (outLen == src.size) return src.copyOf()
        val w = Math.round(src.size.toDouble() / outLen).toInt()
        val s = if (w > 1) movingAverage(src, w) else src
        val out = FloatArray(outLen)
        val step = if (outLen > 1) (s.size - 1).toDouble() / (outLen - 1) else 0.0
        for (i in 0 until outLen) {
            val p = i * step
            val a = p.toInt()
            val b = min(a + 1, s.size - 1)
            val f = (p - a).toFloat()
            out[i] = s[a] * (1f - f) + s[b] * f
        }
        return out
    }

    /** Average of w samples centred on each sample (shorter at the ends). */
    private fun movingAverage(src: FloatArray, w: Int): FloatArray {
        val sum = DoubleArray(src.size + 1)
        for (i in src.indices) sum[i + 1] = sum[i] + src[i]
        val lo = w / 2
        return FloatArray(src.size) { i ->
            val a = max(0, i - lo)
            val b = min(src.size, i - lo + w)
            ((sum[b] - sum[a]) / (b - a)).toFloat()
        }
    }

    /**
     * Sets the rate a track is read at, without converting the audio: the same samples now last
     * SR/rate times as long, so the track plays slower and lower when the rate is lowered.
     */
    fun reinterpret(t: Track, newRate: Int, newId: () -> Int) {
        val f = t.rate.toDouble() / newRate
        if (f == 1.0) return
        for ((i, c) in t.clips.withIndex()) {
            val n = max(1, Math.round(c.pcm.size * f).toInt())
            val left = resampleLinear(c.pcm, n)
            val right = c.right?.let { resampleLinear(it, n) }
            val off = min(c.off * f, n.toDouble() / SR)
            val dur = max(0.001, min(c.dur * f, n.toDouble() / SR - off))
            t.clips[i] = Clip(newId(), left, c.name, c.start, off, dur, right = right, color = c.color)
        }
        t.rate = newRate
    }

    /**
     * Converts the audio to a new rate and back, so the sound keeps its speed but loses what that rate
     * cannot hold. Rates at or above SR keep every sample, because Concerto stores and plays at SR.
     */
    fun resampleTo(t: Track, newRate: Int, newId: () -> Int) {
        if (newRate < SR) {
            for ((i, c) in t.clips.withIndex()) {
                val low = max(2, Math.round(c.pcm.size.toDouble() * newRate / SR).toInt())
                val left = resampleLinear(resampleLinear(c.pcm, low), c.pcm.size)
                val right = c.right?.let { resampleLinear(resampleLinear(it, low), it.size) }
                t.clips[i] = Clip(newId(), left, c.name, c.start, c.off, c.dur, right = right, color = c.color)
            }
        }
        t.rate = newRate
    }

    /** Applies a sample format to every clip. 32-bit float is the full precision, so it changes nothing. */
    fun convertFormat(t: Track, format: Int, newId: () -> Int) {
        if (format < TrackOpts.FORMAT_FLOAT) {
            val bits = if (format == 0) 16 else 24
            for ((i, c) in t.clips.withIndex()) {
                t.clips[i] = Clip(newId(), quantize(c.pcm, bits), c.name, c.start, c.off, c.dur, right = c.right?.let { quantize(it, bits) }, color = c.color)
            }
        }
        t.format = format
    }

    /**
     * Joins a mono track with the mono track below it into one stereo track (this one is the left
     * channel). The clips have to line up one for one. Returns why it can't, or null when done.
     */
    fun makeStereo(project: Project, t: Track): String? {
        val idx = project.tracks.indexOf(t)
        val next = project.tracks.getOrNull(idx + 1) ?: return "There is no track below to join with."
        if (t.clips.isEmpty() || next.clips.isEmpty()) return "Both tracks need audio to make a stereo track."
        if (t.clips.size != next.clips.size) return "Both tracks need the same number of clips."
        if (t.clips.any { it.stereo } || next.clips.any { it.stereo }) return "Both tracks have to be mono."
        val a = t.clips.sortedBy { it.start }
        val b = next.clips.sortedBy { it.start }
        for (i in a.indices) {
            val x = a[i]
            val y = b[i]
            if (abs(x.start - y.start) > 0.001 || abs(x.off - y.off) > 0.001 || abs(x.dur - y.dur) > 0.001) {
                return "The clips on the two tracks don't line up."
            }
        }
        project.checkpoint("Make stereo track")
        val joined = a.indices.map { i ->
            val x = a[i]
            val r = b[i].pcm.copyOf(x.pcm.size)
            Clip(project.newId(), x.pcm, x.name, x.start, x.off, x.dur, x.peaks, r, color = x.color)
        }
        t.clips.clear()
        t.clips.addAll(joined)
        project.tracks.remove(next)
        return null
    }
}
