package com.concerto.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Offline effects used by the Effect menu. Every function returns a new array and never changes its input. */
object Dsp {
    private fun db(v: Double) = 10.0.pow(v / 20.0)
    private fun toDb(v: Double) = 20.0 * kotlin.math.log10(max(v, 1e-9))

    // ---------- volume ----------

    fun removeDc(src: FloatArray): FloatArray {
        if (src.isEmpty()) return src
        var sum = 0.0
        for (v in src) sum += v
        val m = (sum / src.size).toFloat()
        return FloatArray(src.size) { src[it] - m }
    }

    fun invert(src: FloatArray): FloatArray = FloatArray(src.size) { -src[it] }

    /** Feed-forward compressor with a soft knee. Stereo is handled by the caller as two channels. */
    fun compress(
        src: FloatArray, thresholdDb: Double, ratio: Double, attackMs: Double,
        releaseMs: Double, kneeDb: Double, makeupDb: Double
    ): FloatArray {
        val out = FloatArray(src.size)
        val aC = exp(-1.0 / (max(0.1, attackMs) * 0.001 * SR))
        val rC = exp(-1.0 / (max(1.0, releaseMs) * 0.001 * SR))
        val mk = db(makeupDb)
        var env = 0.0
        for (i in src.indices) {
            val x = abs(src[i].toDouble())
            env = if (x > env) aC * env + (1 - aC) * x else rC * env + (1 - rC) * x
            val lv = toDb(env)
            val over = lv - thresholdDb
            val gr = when {
                kneeDb > 0.0 && over > -kneeDb / 2 && over < kneeDb / 2 -> {
                    val t = over + kneeDb / 2
                    (1.0 / ratio - 1.0) * t * t / (2 * kneeDb)
                }
                over >= kneeDb / 2 -> (1.0 / ratio - 1.0) * over
                else -> 0.0
            }
            out[i] = (src[i] * db(gr) * mk).toFloat()
        }
        return out
    }

    /** Look-ahead limiter: the gain falls ahead of a peak and recovers slowly afterwards. */
    fun limit(src: FloatArray, ceilingDb: Double, lookMs: Double, releaseMs: Double, makeupDb: Double = 0.0): FloatArray {
        val n = src.size
        if (n == 0) return src
        val c = db(ceilingDb)
        val mk = db(makeupDb).toFloat()
        val g = FloatArray(n)
        for (i in 0 until n) {
            val a = abs(src[i] * mk)
            g[i] = if (a > c) (c / a).toFloat() else 1f
        }
        val look = max(1, (lookMs * 0.001 * SR).toInt())
        val atk = 1f / look
        for (i in n - 2 downTo 0) g[i] = min(g[i], g[i + 1] + atk)
        val rel = (1.0 / (max(1.0, releaseMs) * 0.001 * SR)).toFloat()
        for (i in 1 until n) g[i] = min(g[i], g[i - 1] + rel)
        return FloatArray(n) { src[it] * mk * g[it] }
    }

    fun hardLimit(src: FloatArray, type: Int, ceilingDb: Double, inGainDb: Double): FloatArray {
        val c = db(ceilingDb).toFloat()
        val ig = db(inGainDb).toFloat()
        return when (type) {
            0 -> limit(src, ceilingDb, 2.0, 50.0, inGainDb) // soft limit
            1 -> limit(src, ceilingDb, 0.5, 10.0, inGainDb) // hard limit
            2 -> FloatArray(src.size) { c * tanh(src[it] * ig / c) } // soft clip
            else -> FloatArray(src.size) { (src[it] * ig).coerceIn(-c, c) } // hard clip
        }
    }

    /** Both channels share one gain so the stereo image stays put. */
    fun matchLoudnessGain(l: FloatArray, r: FloatArray?, targetDb: Double): Float? {
        var sum = 0.0
        var cnt = 0L
        for (v in l) { sum += v.toDouble() * v; cnt++ }
        if (r != null) for (v in r) { sum += v.toDouble() * v; cnt++ }
        if (cnt == 0L) return null
        val rms = sqrt(sum / cnt)
        if (rms < 1e-6) return null
        return db(targetDb - toDb(rms)).toFloat()
    }

    // ---------- fades ----------

    /** Fade shapes: 0 linear, 1 logarithmic, 2 exponential, 3 S-curve. p runs from 0 to 1. */
    fun shape(kind: Int, p: Double): Double = when (kind) {
        1 -> ln(1.0 + 9.0 * p) / ln(10.0)
        2 -> (10.0.pow(p) - 1.0) / 9.0
        3 -> p * p * (3.0 - 2.0 * p)
        else -> p
    }

    fun shapedFade(src: FloatArray, offset: Int, total: Int, kind: Int, startPct: Double, endPct: Double): FloatArray {
        val span = max(1, total - 1).toDouble()
        val a = startPct / 100.0
        val b = endPct / 100.0
        return FloatArray(src.size) {
            val p = ((offset + it) / span).coerceIn(0.0, 1.0)
            (src[it] * (a + (b - a) * shape(kind, p))).toFloat()
        }
    }

    /** A smoother, more natural fade out (raised cosine). */
    fun tailFade(src: FloatArray, offset: Int, total: Int): FloatArray {
        val span = max(1, total - 1).toDouble()
        return FloatArray(src.size) {
            val p = ((offset + it) / span).coerceIn(0.0, 1.0)
            (src[it] * 0.5 * (1.0 + cos(PI * p))).toFloat()
        }
    }

    /** Equal-power cross fade pieces: out = fade out, in = fade in. */
    fun crossOut(src: FloatArray): FloatArray {
        val span = max(1, src.size - 1).toDouble()
        return FloatArray(src.size) { (src[it] * cos(0.5 * PI * it / span)).toFloat() }
    }

    fun crossIn(src: FloatArray): FloatArray {
        val span = max(1, src.size - 1).toDouble()
        return FloatArray(src.size) { (src[it] * sin(0.5 * PI * it / span)).toFloat() }
    }

    // ---------- resampling and stretching ----------

    /** Resampling quality from Preferences, Playback quality: 0 and 1 use straight lines, 2 and 3 use a cubic curve. */
    @Volatile var quality = 3

    private fun interp(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float =
        if (quality <= 1) y1 + (y2 - y1) * t else cubic(y0, y1, y2, y3, t)

    private fun cubic(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
        val a = -0.5f * y0 + 1.5f * y1 - 1.5f * y2 + 0.5f * y3
        val b = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
        val c = -0.5f * y0 + 0.5f * y2
        return ((a * t + b) * t + c) * t + y1
    }

    private fun at(s: FloatArray, i: Int): Float = if (i < 0 || i >= s.size) 0f else s[i]

    /** Reads src at a rate that changes over time. rateAt takes the progress 0..1 of the output. */
    fun resampleVar(src: FloatArray, rateAt: (Double) -> Double): FloatArray {
        if (src.size < 4) return src
        // First walk to find the output length, then fill.
        var pos = 0.0
        var count = 0
        val limit = src.size * 8
        while (pos < src.size - 1 && count < limit) {
            val prog = (pos / src.size).coerceIn(0.0, 1.0)
            pos += rateAt(prog).coerceIn(0.05, 20.0)
            count++
        }
        val out = FloatArray(count)
        pos = 0.0
        for (k in 0 until count) {
            val i = floor(pos).toInt()
            val t = (pos - i).toFloat()
            out[k] = interp(at(src, i - 1), at(src, i), at(src, i + 1), at(src, i + 2), t)
            val prog = (pos / src.size).coerceIn(0.0, 1.0)
            pos += rateAt(prog).coerceIn(0.05, 20.0)
        }
        return out
    }

    fun resampleTo(src: FloatArray, newLen: Int): FloatArray {
        if (src.isEmpty() || newLen <= 0) return FloatArray(max(0, newLen))
        val step = (src.size - 1).toDouble() / max(1, newLen - 1)
        return FloatArray(newLen) {
            val p = it * step
            val i = floor(p).toInt()
            interp(at(src, i - 1), at(src, i), at(src, i + 1), at(src, i + 2), (p - i).toFloat())
        }
    }

    /**
     * Time stretch that keeps the pitch (WSOLA). factorAt gives the stretch for the progress 0..1
     * (2.0 makes the audio twice as long).
     */
    fun wsola(src: FloatArray, factorAt: (Double) -> Double): FloatArray {
        val n = src.size
        val frame = 1024
        val synHop = frame / 4
        if (n < frame * 2) return src
        val tol = 160
        val win = FloatArray(frame) { (0.5 - 0.5 * cos(2.0 * PI * it / frame)).toFloat() }
        var outLen = 0
        var anaPos = 0.0
        var prevPos = 0 // position in src whose natural continuation we want to match
        var k = 0
        val cap = n * 8 + frame
        var buf = FloatArray(n * 2 + frame * 2)
        var norm = FloatArray(buf.size)
        while (anaPos < n - frame && outLen < cap) {
            var best = anaPos.toInt()
            if (k > 0) {
                val want = prevPos + synHop
                val lo = max(0, (anaPos - tol).toInt())
                val hi = min(n - frame, (anaPos + tol).toInt())
                var bestScore = -Double.MAX_VALUE
                var p = lo
                while (p <= hi) {
                    var s = 0.0
                    var j = 0
                    while (j < frame) {
                        if (want + j < n) s += src[want + j].toDouble() * src[p + j]
                        j += 8
                    }
                    if (s > bestScore) { bestScore = s; best = p }
                    p += 2
                }
            }
            val o = k * synHop
            if (o + frame >= buf.size) {
                buf = buf.copyOf(buf.size * 2)
                norm = norm.copyOf(buf.size)
            }
            for (j in 0 until frame) {
                if (best + j < n) {
                    buf[o + j] += src[best + j] * win[j]
                }
                norm[o + j] += win[j]
            }
            prevPos = best
            outLen = o + frame
            val prog = (best.toDouble() / n).coerceIn(0.0, 1.0)
            anaPos += synHop / factorAt(prog).coerceIn(0.1, 10.0)
            k++
        }
        val res = FloatArray(outLen)
        for (i in 0 until outLen) res[i] = if (norm[i] > 1e-4f) buf[i] / norm[i] else 0f
        return res
    }

    fun changePitch(src: FloatArray, semitones: Double): FloatArray {
        if (abs(semitones) < 1e-6) return src
        val ratio = 2.0.pow(semitones / 12.0)
        val stretched = wsola(src) { ratio }
        return resampleTo(stretched, src.size)
    }

    /** Tempo change in percent (positive is faster) and pitch change in semitones, both sliding over the selection. */
    fun glideStretch(src: FloatArray, tempo0: Double, tempo1: Double, pitch0: Double, pitch1: Double): FloatArray {
        fun tempoAt(p: Double) = 1.0 + (tempo0 + (tempo1 - tempo0) * p) / 100.0
        fun pitchAt(p: Double) = 2.0.pow((pitch0 + (pitch1 - pitch0) * p) / 12.0)
        val stretched = wsola(src) { p -> pitchAt(p) / max(0.2, tempoAt(p)) }
        if (abs(pitch0) < 1e-6 && abs(pitch1) < 1e-6) return stretched
        return resampleVar(stretched) { p -> pitchAt(p) }
    }

    // ---------- FFT ----------

    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = 2.0 * PI / len * (if (inverse) 1 else -1)
            val wr = cos(ang)
            val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
    }

    /** Deep stretch: very large stretches by randomising the phase of overlapping windows. */
    fun deepStretch(src: FloatArray, stretch: Double, windowSec: Double): FloatArray {
        if (src.size < 64) return src
        var size = 256
        while (size < windowSec * SR && size < 65536) size = size shl 1
        val half = size / 2
        val outHop = half
        val inHop = max(1.0, outHop / max(1.0, stretch))
        val win = DoubleArray(size) { sin(PI * (it + 0.5) / size) }
        val outLen = (src.size * stretch).toInt() + size
        val out = FloatArray(outLen)
        val rnd = java.util.Random(12345)
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        var inPos = 0.0
        var o = 0
        while (o + size <= outLen) {
            val s = inPos.toInt()
            for (i in 0 until size) {
                val v = if (s + i < src.size) src[s + i].toDouble() else 0.0
                re[i] = v * win[i]
                im[i] = 0.0
            }
            fft(re, im, false)
            for (i in 0..half) {
                val mag = sqrt(re[i] * re[i] + im[i] * im[i])
                val ph = rnd.nextDouble() * 2.0 * PI
                re[i] = mag * cos(ph)
                im[i] = if (i == 0 || i == half) 0.0 else mag * sin(ph)
                if (i in 1 until half) {
                    re[size - i] = re[i]
                    im[size - i] = -im[i]
                }
            }
            fft(re, im, true)
            for (i in 0 until size) out[o + i] += (re[i] * win[i]).toFloat()
            o += outHop
            inPos += inHop
            if (inPos >= src.size) break
        }
        val len = min(outLen, (src.size * stretch).toInt())
        val res = out.copyOf(len)
        // The overlapped Hann windows sum to a constant of 1 at 50 percent overlap, so only trim the ends.
        var peakIn = 0f
        for (v in src) peakIn = max(peakIn, abs(v))
        var peakOut = 0f
        for (v in res) peakOut = max(peakOut, abs(v))
        if (peakOut > 1e-6f && peakIn > 1e-6f) {
            val g = peakIn / peakOut
            for (i in res.indices) res[i] *= g
        }
        return res
    }

    // ---------- filters ----------

    class Biquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var z1 = 0.0
        private var z2 = 0.0

        fun tick(x: Float): Float {
            val xd = x.toDouble()
            val y = b0 * xd + z1
            z1 = b1 * xd - a1 * y + z2
            z2 = b2 * xd - a2 * y
            return y.toFloat()
        }

        private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
            b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0; a1 = na1 / na0; a2 = na2 / na0
        }

        private fun w(f: Double) = 2.0 * PI * min(f, SR * 0.49) / SR

        fun lowpass(f: Double, q: Double): Biquad {
            val w0 = w(f); val cw = cos(w0); val al = sin(w0) / (2 * q)
            set((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + al, -2 * cw, 1 - al)
            return this
        }

        fun highpass(f: Double, q: Double): Biquad {
            val w0 = w(f); val cw = cos(w0); val al = sin(w0) / (2 * q)
            set((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + al, -2 * cw, 1 - al)
            return this
        }

        fun bandpass(f: Double, q: Double): Biquad {
            val w0 = w(f); val cw = cos(w0); val al = sin(w0) / (2 * q)
            set(al, 0.0, -al, 1 + al, -2 * cw, 1 - al)
            return this
        }

        fun notch(f: Double, q: Double): Biquad {
            val w0 = w(f); val cw = cos(w0); val al = sin(w0) / (2 * q)
            set(1.0, -2 * cw, 1.0, 1 + al, -2 * cw, 1 - al)
            return this
        }

        fun peaking(f: Double, q: Double, gainDb: Double): Biquad {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = w(f); val cw = cos(w0); val al = sin(w0) / (2 * q)
            set(1 + al * a, -2 * cw, 1 - al * a, 1 + al / a, -2 * cw, 1 - al / a)
            return this
        }

        fun shelf(low: Boolean, f: Double, gainDb: Double): Biquad {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = w(f); val cw = cos(w0)
            val sa = 2.0 * sqrt(a) * (sin(w0) / 2.0 * sqrt(2.0))
            if (low) {
                set(
                    a * ((a + 1) - (a - 1) * cw + sa), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - sa),
                    (a + 1) + (a - 1) * cw + sa, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - sa
                )
            } else {
                set(
                    a * ((a + 1) + (a - 1) * cw + sa), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - sa),
                    (a + 1) - (a - 1) * cw + sa, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - sa
                )
            }
            return this
        }
    }

    private fun run(src: FloatArray, stages: List<Biquad>): FloatArray {
        val out = FloatArray(src.size)
        for (i in src.indices) {
            var v = src[i]
            for (s in stages) v = s.tick(v)
            out[i] = v
        }
        return out
    }

    /** Butterworth cascade. rolloff 0..3 means 12, 24, 36 or 48 dB per octave. */
    private fun butter(low: Boolean, f: Double, rolloff: Int): List<Biquad> {
        val stages = rolloff + 1
        val order = stages * 2
        return List(stages) { k ->
            val q = 1.0 / (2.0 * cos(PI * (2 * (k + 1) - 1) / (2.0 * order)))
            if (low) Biquad().lowpass(f, q) else Biquad().highpass(f, q)
        }
    }

    fun highPass(src: FloatArray, f: Double, rolloff: Int) = run(src, butter(false, f, rolloff))
    fun lowPass(src: FloatArray, f: Double, rolloff: Int) = run(src, butter(true, f, rolloff))
    fun notchFilter(src: FloatArray, f: Double, q: Double) = run(src, listOf(Biquad().notch(f, q)))
    fun shelfFilter(src: FloatArray, low: Boolean, f: Double, gain: Double) = run(src, listOf(Biquad().shelf(low, f, gain)))

    fun bassTreble(src: FloatArray, bass: Double, treble: Double, volume: Double): FloatArray {
        val o = run(src, listOf(Biquad().shelf(true, 250.0, bass), Biquad().shelf(false, 4000.0, treble)))
        val g = db(volume).toFloat()
        return FloatArray(o.size) { o[it] * g }
    }

    val BAND_EQ_BANDS = doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)

    fun graphicEq(src: FloatArray, gains: DoubleArray): FloatArray {
        val st = ArrayList<Biquad>()
        for (i in BAND_EQ_BANDS.indices) if (abs(gains[i]) > 0.05) st.add(Biquad().peaking(BAND_EQ_BANDS[i], 1.4, gains[i]))
        return if (st.isEmpty()) src else run(src, st)
    }

    /** Preset curves for Tone curve EQ: pairs of frequency, gain in dB, applied as peaking bands. */
    val CURVES: List<Pair<String, DoubleArray>> = listOf(
        "Flat" to doubleArrayOf(),
        "Telephone" to doubleArrayOf(100.0, -18.0, 300.0, -6.0, 1000.0, 4.0, 2500.0, 4.0, 4000.0, -12.0, 8000.0, -24.0),
        "AM radio" to doubleArrayOf(100.0, -15.0, 200.0, -6.0, 2000.0, 2.0, 5000.0, -12.0, 8000.0, -24.0),
        "Loudness" to doubleArrayOf(60.0, 8.0, 150.0, 4.0, 1000.0, -2.0, 5000.0, 3.0, 12000.0, 6.0),
        "Bass boost" to doubleArrayOf(50.0, 8.0, 100.0, 6.0, 200.0, 3.0, 400.0, 1.0),
        "Treble boost" to doubleArrayOf(4000.0, 3.0, 8000.0, 6.0, 14000.0, 8.0),
        "Vocal presence" to doubleArrayOf(120.0, -4.0, 2500.0, 4.0, 4500.0, 3.0, 9000.0, 2.0),
        "Reduce rumble" to doubleArrayOf(30.0, -18.0, 60.0, -10.0, 100.0, -4.0),
        "Reduce hiss" to doubleArrayOf(6000.0, -3.0, 10000.0, -8.0, 14000.0, -14.0)
    )

    fun curveEq(src: FloatArray, curve: DoubleArray): FloatArray {
        if (curve.isEmpty()) return src
        val st = ArrayList<Biquad>()
        var i = 0
        while (i + 1 < curve.size) {
            st.add(Biquad().peaking(curve[i], 1.0, curve[i + 1]))
            i += 2
        }
        return run(src, st)
    }

    // ---------- noise removal and repair ----------

    /** Finds a spike that jumps away and comes back within width samples, and draws a line over it. */
    fun popRemoval(src: FloatArray, threshold: Double, width: Int): FloatArray {
        val n = src.size
        if (n < 64) return src
        val out = src.copyOf()
        val k = max(5.0, (1000.0 - threshold) / 20.0)
        val win = 4096
        val d = DoubleArray(n)
        for (i in 1 until n) d[i] = (src[i] - src[i - 1]).toDouble()
        val sq = DoubleArray(n) { d[it] * d[it] }
        var i = 1
        var acc = 0.0
        var cnt = 0
        // running mean of squared differences over the last win samples
        val ring = DoubleArray(win)
        var rp = 0
        while (i < n) {
            val mean = if (cnt > 0) acc / cnt else 0.0
            if (cnt >= 32 && sq[i] > k * mean && sq[i] > 1e-8) {
                var e = -1
                var j = i + 1
                while (j < n && j <= i + width) {
                    if (sq[j] > k * mean && d[j] * d[i] < 0.0) { e = j; break }
                    j++
                }
                if (e > 0) {
                    val a = out[i - 1]
                    val b = if (e < n) out[e] else a
                    val len = e - i + 1
                    for (t in 0 until len) out[i + t] = a + (b - a) * ((t + 1f) / (len + 1f))
                    i = e + 1
                    continue
                }
            }
            acc -= ring[rp]
            ring[rp] = sq[i]
            acc += sq[i]
            rp = (rp + 1) % win
            if (cnt < win) cnt++
            i++
        }
        return out
    }

    /** Spectral gating. The noise level is learnt from the quietest 15 percent of the audio. */
    fun noiseReduction(src: FloatArray, reductionDb: Double, sensitivity: Double, smooth: Int): FloatArray {
        val size = 2048
        val hop = size / 4
        val n = src.size
        if (n < size * 2) return src
        val win = DoubleArray(size) { 0.5 - 0.5 * cos(2.0 * PI * it / size) }
        val frames = (n - size) / hop + 1
        val bins = size / 2 + 1
        val mags = Array(frames) { DoubleArray(bins) }
        val energy = DoubleArray(frames)
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        val phRe = Array(frames) { DoubleArray(bins) }
        val phIm = Array(frames) { DoubleArray(bins) }
        for (f in 0 until frames) {
            val o = f * hop
            for (i in 0 until size) { re[i] = src[o + i] * win[i]; im[i] = 0.0 }
            fft(re, im, false)
            var e = 0.0
            for (b in 0 until bins) {
                val m = sqrt(re[b] * re[b] + im[b] * im[b])
                mags[f][b] = m
                if (m > 1e-12) { phRe[f][b] = re[b] / m; phIm[f][b] = im[b] / m } else { phRe[f][b] = 1.0; phIm[f][b] = 0.0 }
                e += m * m
            }
            energy[f] = e
        }
        val order = (0 until frames).sortedBy { energy[it] }
        val take = max(1, (frames * 0.15).toInt())
        val noise = DoubleArray(bins)
        for (t in 0 until take) for (b in 0 until bins) noise[b] += mags[order[t]][b] / take
        val alpha = 1.0 + sensitivity / 2.0
        val gMin = db(-reductionDb)
        val out = FloatArray(n)
        val norm = FloatArray(n)
        val gains = DoubleArray(bins)
        for (f in 0 until frames) {
            for (b in 0 until bins) {
                val m = mags[f][b]
                val m2 = m * m
                val g2 = if (m2 > 1e-18) (m2 - alpha * noise[b] * noise[b]) / m2 else 0.0
                gains[b] = max(gMin, sqrt(max(0.0, g2)))
            }
            val sm = DoubleArray(bins)
            for (b in 0 until bins) {
                var s = 0.0
                var c = 0
                for (k in -smooth..smooth) {
                    val q = b + k
                    if (q in 0 until bins) { s += gains[q]; c++ }
                }
                sm[b] = s / c
            }
            for (b in 0 until bins) {
                val m = mags[f][b] * sm[b]
                re[b] = m * phRe[f][b]
                im[b] = m * phIm[f][b]
                if (b in 1 until size / 2) { re[size - b] = re[b]; im[size - b] = -im[b] }
            }
            im[0] = 0.0
            im[size / 2] = 0.0
            fft(re, im, true)
            val o = f * hop
            for (i in 0 until size) {
                out[o + i] += (re[i] * win[i]).toFloat()
                norm[o + i] += (win[i] * win[i]).toFloat()
            }
        }
        for (i in 0 until n) out[i] = if (norm[i] > 1e-3f) out[i] / norm[i] else src[i]
        return out
    }

    /**
     * Draws a smooth curve over the selection using the samples around it (context is the whole clip,
     * from is where the selection starts inside it).
     */
    fun repair(src: FloatArray, context: FloatArray, from: Int): FloatArray {
        val n = src.size
        if (n == 0) return src
        val y1 = if (from - 1 >= 0 && from - 1 < context.size) context[from - 1] else 0f
        val y0 = if (from - 2 >= 0 && from - 2 < context.size) context[from - 2] else y1
        val e = from + n
        val y2 = if (e < context.size) context[e] else y1
        val y3 = if (e + 1 < context.size) context[e + 1] else y2
        return FloatArray(n) { cubic(y0, y1, y2, y3, (it + 1f) / (n + 1f)) }
    }

    /** Rebuilds the flat tops of clipped waves with a curve through the samples around them. */
    fun peakRebuild(src: FloatArray, thresholdPct: Double, ceilingDb: Double): FloatArray {
        val n = src.size
        var peak = 0f
        for (v in src) peak = max(peak, abs(v))
        if (peak < 1e-4f || n < 8) return src
        val level = peak * (thresholdPct / 100.0).toFloat()
        val out = src.copyOf()
        var i = 1
        while (i < n - 1) {
            if (abs(src[i]) >= level) {
                val sign = if (src[i] > 0) 1f else -1f
                var e = i
                while (e < n && abs(src[e]) >= level && (src[e] > 0) == (sign > 0)) e++
                if (e - i >= 2 && e < n && i >= 2) {
                    val len = e - i
                    for (t in 0 until len) out[i + t] = cubic(src[i - 2], src[i - 1], src[e], at(src, e + 1), (t + 1f) / (len + 1f))
                }
                i = max(e, i + 1)
            } else i++
        }
        var m = 0f
        for (v in out) m = max(m, abs(v))
        val cap = db(ceilingDb).toFloat()
        if (m > cap) { val g = cap / m; for (k in out.indices) out[k] *= g }
        return out
    }

    fun noiseGate(src: FloatArray, thresholdDb: Double, reductionDb: Double, attackMs: Double, holdMs: Double, releaseMs: Double): FloatArray {
        val n = src.size
        val out = FloatArray(n)
        val th = db(thresholdDb)
        val gMin = db(-reductionDb)
        val aC = exp(-1.0 / (max(0.1, attackMs) * 0.001 * SR))
        val rC = exp(-1.0 / (max(1.0, releaseMs) * 0.001 * SR))
        val hold = (holdMs * 0.001 * SR).toInt()
        var env = 0.0
        var g = gMin
        var left = 0
        for (i in 0 until n) {
            val x = abs(src[i].toDouble())
            env = max(x, env * 0.9995)
            if (env >= th) left = hold
            val target = if (env >= th || left > 0) 1.0 else gMin
            if (left > 0) left--
            g = if (target > g) aC * g + (1 - aC) * target else rC * g + (1 - rC) * target
            out[i] = (src[i] * g).toFloat()
        }
        return out
    }

    // ---------- delay and reverb ----------

    fun delay(src: FloatArray, delaySec: Double, decayPct: Double, echoes: Int, wetDb: Double): FloatArray {
        val d = max(1, (delaySec * SR).toInt())
        val out = src.copyOf()
        val wet = db(wetDb)
        for (k in 1..echoes) {
            val g = (decayPct / 100.0).pow(k.toDouble()) * wet
            val o = k * d
            if (o >= src.size) break
            for (i in o until src.size) out[i] += (src[i - o] * g).toFloat()
        }
        return out
    }

    private class Comb(size: Int, val feedback: Float, val damp: Float) {
        private val buf = FloatArray(size)
        private var p = 0
        private var store = 0f
        fun tick(x: Float): Float {
            val o = buf[p]
            store = o * (1 - damp) + store * damp
            buf[p] = x + store * feedback
            p = (p + 1) % buf.size
            return o
        }
    }

    private class AllPass(size: Int) {
        private val buf = FloatArray(size)
        private var p = 0
        fun tick(x: Float): Float {
            val b = buf[p]
            val o = -x + b
            buf[p] = x + b * 0.5f
            p = (p + 1) % buf.size
            return o
        }
    }

    /** Freeverb style reverb. spread moves the delay lengths so the two channels differ. */
    fun reverb(src: FloatArray, room: Double, damping: Double, wetDb: Double, dryDb: Double, tailSec: Double, spread: Int): FloatArray {
        val tail = (tailSec * SR).toInt()
        val total = src.size + tail
        val combLens = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        val apLens = intArrayOf(556, 441, 341, 225)
        val fb = (0.7 + room / 100.0 * 0.28).toFloat()
        val dm = (damping / 100.0 * 0.4).toFloat()
        val combs = combLens.map { Comb(it + spread, fb, dm) }
        val aps = apLens.map { AllPass(it + spread) }
        val wet = db(wetDb).toFloat() * 0.25f
        val dry = db(dryDb).toFloat()
        val out = FloatArray(total)
        for (i in 0 until total) {
            val x = if (i < src.size) src[i] else 0f
            var s = 0f
            for (c in combs) s += c.tick(x * 0.015f)
            for (a in aps) s = a.tick(s)
            out[i] = x * dry + s * wet * 8f
        }
        return out
    }

    // ---------- modulation ----------

    fun tremolo(src: FloatArray, freq: Double, depthPct: Double, wave: Int, phaseDeg: Double): FloatArray {
        val depth = (depthPct / 100.0).coerceIn(0.0, 1.0)
        return FloatArray(src.size) {
            val ph = (freq * it / SR + phaseDeg / 360.0) % 1.0
            val lfo = when (wave) {
                1 -> 1.0 - 4.0 * abs(ph - 0.5) // triangle, -1 to 1
                2 -> if (ph < 0.5) 1.0 else -1.0
                else -> sin(2.0 * PI * ph)
            }
            (src[it] * (1.0 - depth / 2.0 + depth / 2.0 * lfo)).toFloat()
        }
    }

    /**
     * Channel vocoder. carrier is the sound that gets shaped (white noise when null) and modulator is the
     * voice. Both must be the same length.
     */
    fun vocoder(modulator: FloatArray, carrierIn: FloatArray?, bands: Int, noisePct: Double): FloatArray {
        val n = modulator.size
        val rnd = java.util.Random(777)
        val noise = FloatArray(n) { (rnd.nextFloat() * 2f - 1f) * 0.5f }
        val carrier = FloatArray(n) {
            if (carrierIn == null) noise[it] else carrierIn[it] * (1f - (noisePct / 100.0).toFloat()) + noise[it] * (noisePct / 100.0).toFloat()
        }
        val out = FloatArray(n)
        val lo = 100.0
        val hi = min(10000.0, SR * 0.45)
        val q = bands.toDouble() / 2.5
        val envC = exp(-2.0 * PI * 60.0 / SR)
        for (b in 0 until bands) {
            val f = lo * (hi / lo).pow((b + 0.5) / bands)
            val m1 = Biquad().bandpass(f, q)
            val m2 = Biquad().bandpass(f, q)
            val c1 = Biquad().bandpass(f, q)
            val c2 = Biquad().bandpass(f, q)
            var env = 0.0
            for (i in 0 until n) {
                val mv = m2.tick(m1.tick(modulator[i]))
                env = abs(mv) * (1 - envC) + env * envC
                val cv = c2.tick(c1.tick(carrier[i]))
                out[i] += (cv * env * 4.0).toFloat()
            }
        }
        var pm = 0f
        for (v in modulator) pm = max(pm, abs(v))
        var po = 0f
        for (v in out) po = max(po, abs(v))
        if (po > 1e-6f && pm > 1e-6f) { val g = pm / po; for (i in 0 until n) out[i] *= g }
        return out
    }

    // ---------- special ----------

    /** Indices to keep when every silent stretch longer than minSec is cut down to keepSec. */
    fun shortenKeep(level: FloatArray, thresholdDb: Double, minSec: Double, keepSec: Double): IntArray {
        val th = db(thresholdDb).toFloat()
        val minLen = max(1, (minSec * SR).toInt())
        val keep = min(minLen, max(0, (keepSec * SR).toInt()))
        val n = level.size
        val idx = IntArray(n)
        var cnt = 0
        var i = 0
        while (i < n) {
            if (level[i] < th) {
                var e = i
                while (e < n && level[e] < th) e++
                val len = e - i
                val keepLen = if (len >= minLen) keep else len
                for (t in 0 until keepLen) idx[cnt++] = i + t
                i = e
            } else {
                idx[cnt++] = i
                i++
            }
        }
        return idx.copyOf(cnt)
    }
}
