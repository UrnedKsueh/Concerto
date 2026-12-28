package com.concerto.app

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spectrogram of one channel. Each frame holds ROWS cells on the frequency axis chosen in Preferences
 * (row 0 is the lowest). A cell is 0..255 for the level between the floor and ceiling in dB.
 * key says which settings made it, so a changed setting makes the timeline compute it again.
 */
class Spec(val frames: Int, val hop: Int, val data: ByteArray, val key: String = "")

/** The Spectral display preferences, in one piece. */
class SpecParams(
    val scale: String, val minHz: Int, val maxHz: Int, val gain: Int, val range: Int, val boost: Int,
    val scheme: String, val algo: String, val window: Int, val winType: String, val pad: Int
) {
    /** Everything that changes the numbers in a spectrogram. The colour scheme only changes how they are painted. */
    val key: String = "$scale|$minHz|$maxHz|$gain|$range|$boost|$algo|$window|$winType|$pad"

    companion object {
        fun from(p: Prefs) = SpecParams(
            p.specScale, p.specMinHz, p.specMaxHz, p.specGain, p.specRange, p.specBoost, p.specScheme, p.specAlgo,
            p.specWindow.toIntOrNull()?.coerceIn(256, 32768) ?: 2048, p.specWinType, p.specPad.toIntOrNull()?.coerceIn(1, 16) ?: 2
        )
    }
}

/** Short-time Fourier transform of a clip's audio, used by the spectral view on the timeline. */
object Spectro {
    const val ROWS = 96
    private const val MAX_FRAMES = 40000
    private const val MAX_FFT = 32768

    @Volatile var params: SpecParams = SpecParams("Mel", 0, 20000, 20, 80, 0, "Ember", "Frequencies", 2048, "Hann", 2)
        private set

    /** The colours for the chosen scheme. The timeline reads this each time it paints. */
    @Volatile var lut: IntArray = makeLut("Ember")
        private set

    /** Takes new Preferences values. Returns true when the spectrograms already made no longer match them. */
    fun setParams(p: SpecParams): Boolean {
        val changed = p.key != params.key
        if (p.scheme != params.scheme) lut = makeLut(p.scheme)
        params = p
        return changed
    }

    private fun makeLut(scheme: String): IntArray {
        val stops: FloatArray
        val cols: IntArray
        when (scheme) {
            "Rainbow" -> {
                stops = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f)
                cols = intArrayOf(0xFF000020.toInt(), 0xFF0030C0.toInt(), 0xFF00B0D0.toInt(), 0xFF30D030.toInt(), 0xFFF0E020.toInt(), 0xFFF03020.toInt())
            }
            "Grayscale" -> {
                stops = floatArrayOf(0f, 0.5f, 1f)
                cols = intArrayOf(0xFF000000.toInt(), 0xFF808080.toInt(), 0xFFFFFFFF.toInt())
            }
            "Inverse grayscale" -> {
                stops = floatArrayOf(0f, 0.5f, 1f)
                cols = intArrayOf(0xFFFFFFFF.toInt(), 0xFF808080.toInt(), 0xFF000000.toInt())
            }
            else -> {
                // Black, purple, red, orange, yellow, white.
                stops = floatArrayOf(0f, 0.25f, 0.5f, 0.72f, 0.88f, 1f)
                cols = intArrayOf(0xFF0A0E1C.toInt(), 0xFF3B1F78.toInt(), 0xFFC0287A.toInt(), 0xFFF26B21.toInt(), 0xFFFFD84D.toInt(), 0xFFFFFFF0.toInt())
            }
        }
        return IntArray(256).also { t ->
            for (i in 0..255) {
                val x = i / 255f
                var k = 0
                while (k < stops.size - 2 && x > stops[k + 1]) k++
                val f = ((x - stops[k]) / (stops[k + 1] - stops[k])).coerceIn(0f, 1f)
                val a = cols[k]
                val b = cols[k + 1]
                fun ch(s: Int) = (((a shr s) and 255) + ((((b shr s) and 255) - ((a shr s) and 255)) * f)).toInt()
                t[i] = (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
        }
    }

    private class Plan(val n: Int) {
        val cosT = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
        val sinT = FloatArray(n / 2) { (-sin(2.0 * PI * it / n)).toFloat() }
        val rev = IntArray(n).also { r ->
            val bits = Integer.numberOfTrailingZeros(n)
            for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits)
        }
    }

    private val plans = HashMap<Int, Plan>()
    private fun plan(n: Int): Plan = synchronized(plans) { plans.getOrPut(n) { Plan(n) } }

    /** In-place radix-2 FFT. */
    private fun fft(p: Plan, re: FloatArray, im: FloatArray) {
        if (NativeFft.ready) {
            NativeFft.run(re, im, p.cosT, p.sinT, p.rev)
            return
        }
        val n = p.n
        for (i in 0 until n) {
            val j = p.rev[i]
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
                    val wr = p.cosT[k]
                    val wi = p.sinT[k]
                    val xr = re[j + half] * wr - im[j + half] * wi
                    val xi = re[j + half] * wi + im[j + half] * wr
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

    private fun windowFor(type: String, n: Int): FloatArray = FloatArray(n) { i ->
        val x = 2.0 * PI * i / n
        when (type) {
            "Hamming" -> 0.54 - 0.46 * cos(x)
            "Blackman" -> 0.42 - 0.5 * cos(x) + 0.08 * cos(2 * x)
            "Rectangular" -> 1.0
            else -> 0.5 - 0.5 * cos(x)
        }.toFloat()
    }

    /** Position of a frequency on the chosen axis. Always rises with frequency. */
    private fun toScale(hz: Double, scale: String): Double = when (scale) {
        "Linear" -> hz
        "Mel" -> 2595.0 * log10(1.0 + hz / 700.0)
        "Bark" -> 13.0 * atan(0.00076 * hz) + 3.5 * atan((hz / 7500.0).pow(2))
        "ERB" -> 21.4 * log10(1.0 + 0.00437 * hz)
        "Period" -> -1.0 / max(hz, 1.0)
        else -> ln(max(hz, 1.0))
    }

    /** The frequency of each row, spread evenly along the chosen axis between the lowest and highest frequency. */
    private fun rowFreqs(p: SpecParams, scale: String): DoubleArray {
        val top = min(p.maxHz.toDouble(), SR / 2.0 * 0.98)
        val lo = max(1.0, p.minHz.toDouble()).coerceAtMost(top * 0.5)
        val a = toScale(lo, scale)
        val b = toScale(top, scale)
        return DoubleArray(ROWS) { r ->
            val target = a + (b - a) * r / (ROWS - 1.0)
            var l = lo
            var h = top
            for (i in 0 until 40) {
                val m = (l + h) / 2
                if (toScale(m, scale) < target) l = m else h = m
            }
            (l + h) / 2
        }
    }

    private var fqKey = ""
    private var fqVals = DoubleArray(0)

    /** The frequency of every row for the spectrogram settings in use now. Rows rise with frequency. */
    @Synchronized private fun freqTable(): DoubleArray {
        val p = params
        val scale = if (p.algo == "Pitch") "Logarithmic" else p.scale
        val k = p.key + "|" + scale
        if (k != fqKey) { fqVals = rowFreqs(p, scale); fqKey = k }
        return fqVals
    }

    /** The frequency at a height in a spectrogram, 0 at the bottom edge and 1 at the top. */
    fun hzAtFrac(f: Float): Double = freqTable()[Math.round(f.coerceIn(0f, 1f) * (ROWS - 1))]

    /** The height (0 bottom, 1 top) where a frequency is drawn in a spectrogram. */
    fun fracOfHz(hz: Double): Float {
        val t = freqTable()
        var lo = 0
        var hi = t.size - 1
        while (lo < hi) {
            val m = (lo + hi) / 2
            if (t[m] < hz) lo = m + 1 else hi = m
        }
        return lo / (ROWS - 1f)
    }

    /** Takes a moment on long clips, so call it off the main thread. */
    fun compute(pcm: FloatArray, p: SpecParams = params): Spec {
        if (pcm.isEmpty()) return Spec(0, 1, ByteArray(0), p.key)
        val nw = p.window
        val fftN = min(MAX_FFT, Integer.highestOneBit(nw * p.pad).coerceAtLeast(nw))
        val pl = plan(fftN)
        val win = windowFor(p.winType, nw)
        var winSum = 0f
        for (v in win) winSum += v
        val full = max(1e-6f, winSum / 2f)
        val hop = max(512, (pcm.size + MAX_FRAMES - 1) / MAX_FRAMES)
        val frames = pcm.size / hop + 1
        val out = ByteArray(frames * ROWS)
        val binHz = SR.toDouble() / fftN
        val scale = if (p.algo == "Pitch") "Logarithmic" else p.scale
        val freqs = rowFreqs(p, scale)
        val rowBin = DoubleArray(ROWS) { freqs[it] / binHz }
        val ceil = 10f - p.gain
        val floor = ceil - p.range
        val re = FloatArray(fftN)
        val im = FloatArray(fftN)
        val mag = FloatArray(fftN / 2 + 2)
        val db = 20.0 / ln(10.0)
        val sharpen = p.algo == "Reassignment"
        for (f in 0 until frames) {
            val s0 = f * hop - nw / 2
            for (i in 0 until nw) {
                val s = s0 + i
                re[i] = if (s >= 0 && s < pcm.size) pcm[s] * win[i] else 0f
                im[i] = 0f
            }
            for (i in nw until fftN) { re[i] = 0f; im[i] = 0f }
            fft(pl, re, im)
            for (k in 0..fftN / 2) mag[k] = sqrt(re[k] * re[k] + im[k] * im[k])
            if (sharpen) {
                // A peak keeps its level and the bins beside it are pulled down, which narrows the bright lines.
                val src = mag.copyOf()
                for (k in 1 until fftN / 2) {
                    val m = src[k]
                    mag[k] = if (m >= src[k - 1] && m >= src[k + 1]) m else m * 0.35f
                }
            }
            for (r in 0 until ROWS) {
                val b = rowBin[r]
                val lo = b.toInt().coerceIn(0, fftN / 2 - 1)
                val fr = (b - lo).toFloat().coerceIn(0f, 1f)
                val m = mag[lo] * (1f - fr) + mag[lo + 1] * fr
                var level = (db * ln(max(m / full, 1e-9f).toDouble())).toFloat()
                if (p.boost != 0) level += (p.boost * log10(max(freqs[r], 1.0) / 1000.0)).toFloat()
                out[f * ROWS + r] = (((level - floor) / (ceil - floor)).coerceIn(0f, 1f) * 255f).toInt().toByte()
            }
        }
        return Spec(frames, hop, out, p.key)
    }
}
