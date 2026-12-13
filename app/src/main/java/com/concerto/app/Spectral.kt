package com.concerto.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Spectral editing: raise, lower or remove a band of frequencies, with a short-time Fourier transform. */
object Spectral {
    private const val N = 4096
    private const val HOP = 1024
    private val cosT = FloatArray(N / 2) { cos(2.0 * PI * it / N).toFloat() }
    private val sinT = FloatArray(N / 2) { (-sin(2.0 * PI * it / N)).toFloat() }
    private val rev = IntArray(N).also { r ->
        val bits = Integer.numberOfTrailingZeros(N)
        for (i in 0 until N) r[i] = Integer.reverse(i) ushr (32 - bits)
    }
    private val win = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / N)).toFloat() }

    private fun fft(re: FloatArray, im: FloatArray) {
        for (i in 0 until N) {
            val j = rev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= N) {
            val half = len / 2
            val step = N / len
            var i = 0
            while (i < N) {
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

    /** Multiplies everything between loHz and hiHz by gain (0 removes it). */
    fun band(src: FloatArray, loHz: Double, hiHz: Double, gain: Double): FloatArray {
        if (src.isEmpty()) return src
        val g = gain.toFloat()
        val pad = N
        val out = FloatArray(src.size + 2 * pad)
        val wsum = FloatArray(out.size)
        val re = FloatArray(N)
        val im = FloatArray(N)
        val binHz = SR.toDouble() / N
        var start = -N + HOP
        while (start < src.size) {
            for (i in 0 until N) {
                val s = start + i
                re[i] = if (s >= 0 && s < src.size) src[s] * win[i] else 0f
                im[i] = 0f
            }
            fft(re, im)
            for (k in 0..N / 2) {
                val f = k * binHz
                if (f >= loHz && f <= hiHz) {
                    re[k] *= g; im[k] *= g
                    if (k in 1 until N / 2) { re[N - k] *= g; im[N - k] *= g }
                }
            }
            // Inverse transform: swap real and imaginary parts, run the forward one, swap back.
            fft(im, re)
            for (i in 0 until N) {
                val o = start + i + pad
                if (o >= 0 && o < out.size) {
                    out[o] += re[i] / N * win[i]
                    wsum[o] += win[i] * win[i]
                }
            }
            start += HOP
        }
        return FloatArray(src.size) { i -> out[i + pad] / max(wsum[i + pad], 1e-3f) }
    }

    /** A band around a centre frequency, [octaves] wide in total. */
    fun around(src: FloatArray, centerHz: Double, octaves: Double, gain: Double): FloatArray {
        val half = 2.0.pow(octaves / 2.0)
        return band(src, centerHz / half, centerHz * half, gain)
    }
}
