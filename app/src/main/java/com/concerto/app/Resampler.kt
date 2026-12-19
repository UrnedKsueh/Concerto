package com.concerto.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Converts a stereo stream from one sample rate to another, block by block, with a windowed sinc filter.
 * Feed the source blocks to [process] in order, then call [finish] after the last one. Both write
 * interleaved left and right frames into the array they are given and return how many frames they wrote.
 *
 * The filter keeps 97% of the lower of the two Nyquist frequencies. Going down in rate it cuts what the new
 * rate cannot hold, so nothing folds back as aliasing. Its weights are exact in the sense that a steady level
 * (0 Hz) comes out unchanged, which keeps the volume right.
 */
class StreamResampler(srcRate: Int, dstRate: Int, totalSrcFrames: Long) {
    private val ratio = srcRate.toDouble() / dstRate

    /** How many frames the converted stream holds in total. */
    val outTotal: Long = ceil(totalSrcFrames * dstRate.toDouble() / srcRate).toLong()

    private val taps = 2 * HALF
    private val table = FloatArray((PHASES + 1) * taps)
    private var hist = FloatArray(2 * 16384)
    private var base = 0L
    private var have = 0
    private var nextOut = 0L

    init {
        val cf = min(1.0, dstRate.toDouble() / srcRate) * 0.97
        val i0 = bessel0(BETA)
        val row = DoubleArray(taps)
        for (j in 0..PHASES) {
            val frac = j.toDouble() / PHASES
            var sum = 0.0
            for (t in 0 until taps) {
                val x = (t - HALF + 1) - frac
                val a = x / HALF
                val w = if (abs(a) >= 1.0) 0.0 else bessel0(BETA * sqrt(1.0 - a * a)) / i0
                val s = if (abs(x) < 1e-12) 1.0 else sin(PI * cf * x) / (PI * cf * x)
                row[t] = cf * s * w
                sum += row[t]
            }
            for (t in 0 until taps) table[j * taps + t] = (row[t] / sum).toFloat()
        }
    }

    /** Adds [inFrames] source frames, then writes every output frame that can be worked out so far. */
    fun process(inp: FloatArray, inFrames: Int, out: FloatArray): Int {
        trim()
        if ((have + inFrames) * 2 > hist.size) hist = hist.copyOf(maxOf(hist.size * 2, (have + inFrames) * 2))
        System.arraycopy(inp, 0, hist, have * 2, inFrames * 2)
        have += inFrames
        return compute(out, false)
    }

    /** Writes the frames that are left once the last source block is in. The stream is padded with silence. */
    fun finish(out: FloatArray): Int = compute(out, true)

    private fun compute(out: FloatArray, ending: Boolean): Int {
        var n = 0
        val cap = out.size / 2
        while (nextOut < outTotal && n < cap) {
            val p = nextOut * ratio
            val i0 = floor(p).toLong()
            val avail = base + have - 1
            if (i0 + HALF > avail && !ending) break
            val jf = (p - i0) * PHASES
            val j0 = jf.toInt()
            val a = (jf - j0).toFloat()
            val r0 = j0 * taps
            val r1 = r0 + taps
            var l = 0f
            var r = 0f
            var idx = i0 - HALF + 1
            for (t in 0 until taps) {
                if (idx >= base && idx <= avail) {
                    val h = (idx - base).toInt() * 2
                    val w = table[r0 + t] + a * (table[r1 + t] - table[r0 + t])
                    l += hist[h] * w
                    r += hist[h + 1] * w
                }
                idx++
            }
            out[n * 2] = l
            out[n * 2 + 1] = r
            n++
            nextOut++
        }
        return n
    }

    /** Drops the frames the next outputs no longer need. */
    private fun trim() {
        val keep = floor(nextOut * ratio).toLong() - HALF + 1
        if (keep <= base) return
        val drop = min(keep - base, have.toLong()).toInt()
        System.arraycopy(hist, drop * 2, hist, 0, (have - drop) * 2)
        base += drop
        have -= drop
    }

    private fun bessel0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        val q = x * x / 4.0
        var k = 1
        while (term > 1e-14 * sum) {
            term *= q / (k.toDouble() * k)
            sum += term
            k++
        }
        return sum
    }

    private companion object {
        const val HALF = 48
        const val PHASES = 512
        const val BETA = 9.0
    }
}
