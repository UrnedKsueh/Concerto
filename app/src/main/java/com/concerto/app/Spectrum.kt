package com.concerto.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Collects the sound that passes through a live effect so a window can draw it. The audio thread only copies samples
 * into a ring. The window reads them and does the maths on the main thread. Nothing is copied while [on] is false.
 */
class SpectrumTap {
    @Volatile var on = false
    private val ring = FloatArray(SIZE)
    @Volatile private var pos = 0L

    /** Adds the left and right channels as one mono signal. Called on the audio thread. */
    fun push(buf: FloatArray, frames: Int) {
        if (!on) return
        var p = (pos % SIZE).toInt()
        for (i in 0 until frames) {
            ring[p] = (buf[i * 2] + buf[i * 2 + 1]) * 0.5f
            if (++p == SIZE) p = 0
        }
        pos += frames
    }

    /** How many samples have been pushed so far. It stops growing when no sound is passing through. */
    val written: Long get() = pos

    /** Copies the newest out.size samples, oldest first, with silence where nothing has arrived yet. */
    fun latest(out: FloatArray) {
        val end = pos
        val start = end - out.size
        for (i in out.indices) {
            val idx = start + i
            out[i] = if (idx < 0) 0f else ring[(idx % SIZE).toInt()]
        }
    }

    companion object {
        const val SIZE = 16384
    }
}

/** A Fourier transform that turns [n] samples into the level of each frequency in dB, where a full scale sine reads 0 dB. */
class SpectrumMath(val n: Int = 8192) {
    val bins = n / 2
    private val re = FloatArray(n)
    private val im = FloatArray(n)
    private val win = FloatArray(n) { (0.5 - 0.5 * cos(2.0 * PI * it / n)).toFloat() }
    private val cosT = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { (-sin(2.0 * PI * it / n)).toFloat() }
    private val rev = IntArray(n).also { r ->
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits)
    }

    // The Hann window keeps half the height of a steady tone, and the other half sits at the mirrored negative
    // frequency, so the height of a sine is 4 * |X| / n.
    private val scale = 4f / n

    /** Fills [out], which must hold [bins] values, from [samples], which must hold [n] values. */
    fun db(samples: FloatArray, out: FloatArray) {
        for (i in 0 until n) {
            re[i] = samples[i] * win[i]
            im[i] = 0f
        }
        fft()
        for (k in 0 until bins) {
            val p = (re[k] * re[k] + im[k] * im[k]) * scale * scale
            out[k] = (10.0 * log10(max(p, 1e-12f).toDouble())).toFloat()
        }
    }

    private fun fft() {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2
            val step = n / len
            var i = 0
            while (i < n) {
                var k = 0
                for (j in i until i + half) {
                    val xr = re[j + half] * cosT[k] - im[j + half] * sinT[k]
                    val xi = re[j + half] * sinT[k] + im[j + half] * cosT[k]
                    re[j + half] = re[j] - xr
                    im[j + half] = im[j] - xi
                    re[j] += xr
                    im[j] += xi
                    k += step
                }
                i += len
            }
            len *= 2
        }
    }
}

/**
 * The picture of the sound that a window draws: a smoothed level for every frequency, and a slower peak line above it.
 * Call [update] about thirty times a second, then read the levels with [column].
 */
class SpectrumTrace(private val tap: SpectrumTap) {
    private val math = SpectrumMath(N)
    private val buf = FloatArray(N)
    private val db = FloatArray(N / 2)
    val avg = FloatArray(N / 2) { FLOOR }
    val peak = FloatArray(N / 2) { FLOOR }
    private var seen = -1L

    /** True when sound reached the tap since the last update. */
    var flowing = false
        private set

    /**
     * [smooth] is how much of the old picture stays, from 0 to just under 1. While [frozen] the picture stops. When no
     * sound arrives, the picture sinks to the floor.
     */
    fun update(smooth: Float, frozen: Boolean) {
        val w = tap.written
        flowing = seen >= 0 && w != seen
        seen = w
        if (frozen) return
        if (flowing) {
            tap.latest(buf)
            math.db(buf, db)
            val a = smooth.coerceIn(0f, 0.97f)
            for (k in avg.indices) {
                val d = if (db[k] < FLOOR) FLOOR else db[k]
                avg[k] = avg[k] * a + d * (1f - a)
                peak[k] = max(peak[k] - 0.25f, avg[k])
            }
        } else {
            for (k in avg.indices) {
                avg[k] = max(FLOOR, avg[k] - 1.5f)
                peak[k] = max(FLOOR, peak[k] - 0.4f)
            }
        }
    }

    /**
     * The level of [arr] for a screen column that spans [f0] to [f1] Hz. A narrow column reads between two bins and a
     * wide one takes the loudest bin it covers. [tilt] adds that many dB per octave above 1 kHz and takes them off below,
     * which makes pink noise look flat.
     */
    fun column(arr: FloatArray, f0: Double, f1: Double, tilt: Float): Float {
        val b0 = f0 * N / SR
        val b1 = f1 * N / SR
        val mid = sqrt(max(f0, 20.0) * max(f1, 20.0))
        val v: Float
        if (b1 - b0 < 1.0) {
            val b = (b0 + b1) / 2
            val i = floor(b).toInt().coerceIn(0, arr.size - 2)
            val fr = (b - i).toFloat().coerceIn(0f, 1f)
            v = arr[i] * (1f - fr) + arr[i + 1] * fr
        } else {
            var m = FLOOR
            val lo = floor(b0).toInt().coerceIn(0, arr.size - 1)
            val hi = floor(b1).toInt().coerceIn(lo, arr.size - 1)
            for (i in lo..hi) if (arr[i] > m) m = arr[i]
            v = m
        }
        return if (tilt == 0f) v else v + tilt * (ln(mid / 1000.0) / ln(2.0)).toFloat()
    }

    companion object {
        const val N = 8192
        const val FLOOR = -90f
        const val TOP = 6f
    }
}
