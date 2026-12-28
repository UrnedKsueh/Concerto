package com.concerto.app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Live (non-destructive) effects. They run on the playback and export mix, never on the clips,
 * so they can be changed or removed at any time. A track has its own list, and so does the master.
 */

/** One adjustable value. A toggle is a 0 or 1 value shown as a checkbox. */
class ParamDef(
    val key: String,
    val label: String,
    val min: Float,
    val max: Float,
    val def: Float,
    val unit: String = "",
    val step: Float = 1f,
    val decimals: Int = 0,
    val toggle: Boolean = false,
    /** A log knob moves evenly per octave, which suits frequencies. min must be above zero. */
    val log: Boolean = false
) {
    fun text(v: Float): String {
        val s = if (decimals <= 0) Math.round(v).toString() else String.format(java.util.Locale.US, "%." + decimals + "f", v)
        return if (unit == "semitones" || unit == "bands" || unit == "octaves") "$s $unit" else s + unit
    }
}

abstract class RtEffect(val type: String, val defs: List<ParamDef>) {
    @Volatile var enabled = true
    @Volatile var version = 0
    val values = FloatArray(defs.size) { defs[it].def }
    private var nextPos = Long.MIN_VALUE

    fun indexOf(key: String): Int = defs.indexOfFirst { it.key == key }

    fun get(key: String): Float = values[indexOf(key)]

    fun setAt(i: Int, v: Float) {
        val d = defs[i]
        values[i] = v.coerceIn(d.min, d.max)
        version++
    }

    fun set(key: String, v: Float) {
        val i = indexOf(key)
        if (i >= 0) setAt(i, v)
    }

    fun resetValues() {
        for (i in defs.indices) values[i] = defs[i].def
        version++
    }

    val isDefault: Boolean get() = defs.indices.all { values[it] == defs[it].def }

    /** Runs the effect on interleaved stereo frames. A jump in position clears the effect's memory. */
    fun run(buf: FloatArray, frames: Int, pos: Long) {
        if (pos != nextPos) reset()
        nextPos = pos + frames
        process(buf, frames)
    }

    protected abstract fun process(buf: FloatArray, frames: Int)

    abstract fun reset()

    fun copy(): RtEffect {
        val e = RtFx.create(type)!!
        e.enabled = enabled
        for (i in values.indices) e.values[i] = values[i]
        e.version++
        return e
    }
}

/** Effects that show a level graph (compressor and limiter) keep a short history of block peaks. */
abstract class DynEffect(type: String, defs: List<ParamDef>) : RtEffect(type, defs) {
    val histN = 256
    val histIn = FloatArray(histN)
    val histOut = FloatArray(histN)
    val histGr = FloatArray(histN)
    @Volatile var histPos = 0
    protected var accIn = 0f
    protected var accOut = 0f
    protected var accGr = 0f

    /** Keeps the loudest input, output and gain reduction (env is zero or negative) of the block so far. */
    protected fun track(l: Float, r: Float, ol: Float, orr: Float, env: Float) {
        val ai = max(abs(l), abs(r))
        if (ai > accIn) accIn = ai
        val ao = max(abs(ol), abs(orr))
        if (ao > accOut) accOut = ao
        if (-env > accGr) accGr = -env
    }

    protected fun flushHist() {
        val p = histPos % histN
        histIn[p] = accIn
        histOut[p] = accOut
        histGr[p] = accGr
        histPos = histPos + 1
        accIn = 0f
        accOut = 0f
        accGr = 0f
    }
}

private fun dbToLin(db: Float): Float = 10f.pow(db / 20f)

private fun linToDb(v: Float): Float = 20f * log10(max(v, 1e-6f))

/**
 * Gain change in dB (zero or negative) for a level that is `over` dB above the threshold, with a soft knee.
 * slope is 1 / ratio - 1, so -1 is a limiter (infinite ratio).
 */
private fun kneeReduction(over: Float, slope: Float, knee: Float): Float =
    if (knee < 0.1f) {
        if (over > 0f) slope * over else 0f
    } else if (2f * over < -knee) {
        0f
    } else if (2f * abs(over) <= knee) {
        val x = over + knee / 2f
        slope * x * x / (2f * knee)
    } else {
        slope * over
    }

/** A stereo delay for lookahead. push() stores a frame and leaves the frame from n samples ago in l and r. */
private class LookDelay(private val size: Int) {
    private val bl = FloatArray(size)
    private val br = FloatArray(size)
    private var wi = 0
    var l = 0f
    var r = 0f

    fun clear() {
        java.util.Arrays.fill(bl, 0f)
        java.util.Arrays.fill(br, 0f)
        wi = 0
    }

    fun push(inL: Float, inR: Float, n: Int) {
        bl[wi] = inL
        br[wi] = inR
        var ri = wi - n
        if (ri < 0) ri += size
        l = bl[ri]
        r = br[ri]
        wi++
        if (wi >= size) wi = 0
    }
}

// ---- Bass and Treble ----

private class Biquad {
    var b0 = 1.0
    var b1 = 0.0
    var b2 = 0.0
    var a1 = 0.0
    var a2 = 0.0
    private var z1 = 0.0
    private var z2 = 0.0

    fun clear() {
        z1 = 0.0
        z2 = 0.0
    }

    fun tick(x: Float): Float {
        val xd = x.toDouble()
        val y = b0 * xd + z1
        z1 = b1 * xd - a1 * y + z2
        z2 = b2 * xd - a2 * y
        return y.toFloat()
    }

    private fun setCoefs(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = nb0 / na0
        b1 = nb1 / na0
        b2 = nb2 / na0
        a1 = na1 / na0
        a2 = na2 / na0
    }

    /** The size of the response at [f] Hz, in dB. */
    fun magDb(f: Double): Double {
        val w = 2.0 * PI * f / SR
        val c1 = cos(w)
        val s1 = sin(w)
        val c2 = cos(2 * w)
        val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2
        val ni = -(b1 * s1 + b2 * s2)
        val dr = 1 + a1 * c1 + a2 * c2
        val di = -(a1 * s1 + a2 * s2)
        return 10.0 * log10((nr * nr + ni * ni) / (dr * dr + di * di) + 1e-30)
    }

    /** Passes the signal unchanged. */
    fun identity() {
        b0 = 1.0
        b1 = 0.0
        b2 = 0.0
        a1 = 0.0
        a2 = 0.0
        clear()
    }

    /** A bell shaped boost or cut around f0, q sets how narrow it is. */
    fun peak(f0: Double, gainDb: Double, q: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * min(f0, SR * 0.45) / SR
        val cw = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        setCoefs(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
    }

    fun lowPass(f0: Double, q: Double) {
        val w0 = 2.0 * PI * min(f0, SR * 0.45) / SR
        val cw = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        setCoefs((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
    }

    fun highPass(f0: Double, q: Double) {
        val w0 = 2.0 * PI * min(f0, SR * 0.45) / SR
        val cw = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        setCoefs((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
    }

    fun shelf(low: Boolean, f0: Double, gainDb: Double) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / SR
        val cw = cos(w0)
        val alpha = sin(w0) / 2.0 * sqrt(2.0)
        val sa = 2.0 * sqrt(a) * alpha
        val nb0: Double
        val nb1: Double
        val nb2: Double
        val na0: Double
        val na1: Double
        val na2: Double
        if (low) {
            nb0 = a * ((a + 1) - (a - 1) * cw + sa)
            nb1 = 2 * a * ((a - 1) - (a + 1) * cw)
            nb2 = a * ((a + 1) - (a - 1) * cw - sa)
            na0 = (a + 1) + (a - 1) * cw + sa
            na1 = -2 * ((a - 1) + (a + 1) * cw)
            na2 = (a + 1) + (a - 1) * cw - sa
        } else {
            nb0 = a * ((a + 1) + (a - 1) * cw + sa)
            nb1 = -2 * a * ((a - 1) + (a + 1) * cw)
            nb2 = a * ((a + 1) + (a - 1) * cw - sa)
            na0 = (a + 1) - (a - 1) * cw + sa
            na1 = 2 * ((a - 1) - (a + 1) * cw)
            na2 = (a + 1) - (a - 1) * cw - sa
        }
        b0 = nb0 / na0
        b1 = nb1 / na0
        b2 = nb2 / na0
        a1 = na1 / na0
        a2 = na2 / na0
    }
}

class BassTrebleFx : RtEffect(RtFx.BASS, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("bass", "Bass", -30f, 30f, 0f, "dB"),
            ParamDef("treble", "Treble", -30f, 30f, 0f, "dB"),
            ParamDef("output", "Output volume", -30f, 30f, 0f, "dB"),
            ParamDef("auto", "Auto-adjust volume to preserve loudness", 0f, 1f, 0f, toggle = true)
        )
    }

    private val lowL = Biquad()
    private val lowR = Biquad()
    private val highL = Biquad()
    private val highR = Biquad()
    private var ver = -1
    private var gain = 1f

    private fun update() {
        val bass = get("bass")
        val treble = get("treble")
        for (b in arrayOf(lowL, lowR)) b.shelf(true, 250.0, bass.toDouble())
        for (b in arrayOf(highL, highR)) b.shelf(false, 4000.0, treble.toDouble())
        var g = get("output")
        if (get("auto") >= 0.5f) g -= max(0f, max(bass, treble))
        gain = dbToLin(g)
    }

    override fun process(buf: FloatArray, frames: Int) {
        if (ver != version) {
            update()
            ver = version
        }
        for (i in 0 until frames) {
            val l = highL.tick(lowL.tick(buf[i * 2]))
            val r = highR.tick(lowR.tick(buf[i * 2 + 1]))
            buf[i * 2] = l * gain
            buf[i * 2 + 1] = r * gain
        }
    }

    override fun reset() {
        lowL.clear(); lowR.clear(); highL.clear(); highR.clear()
    }
}

// ---- Compressor ----

class CompressorFx : DynEffect(RtFx.COMP, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("attack", "Attack", 0f, 500f, 3f, "ms"),
            ParamDef("release", "Release", 1f, 2000f, 100f, "ms", 5f),
            ParamDef("lookahead", "Lookahead", 0f, 20f, 3f, "ms"),
            ParamDef("threshold", "Threshold", -60f, 0f, -12f, "dB"),
            ParamDef("ratio", "Ratio", 1f, 20f, 4f, "", 1f),
            ParamDef("knee", "Knee width", 0f, 24f, 6f, "dB"),
            ParamDef("makeup", "Make-up gain", 0f, 36f, 9f, "dB")
        )
    }

    private val maxDelay = SR / 50 + 2
    private val delay = LookDelay(maxDelay)
    private var env = 0f

    override fun reset() {
        delay.clear()
        env = 0f
    }

    /** Output level in dB for an input level in dB. The curve drawn in the window. */
    fun curve(inDb: Float): Float {
        val slope = 1f / max(1f, get("ratio")) - 1f
        return inDb + kneeReduction(inDb - get("threshold"), slope, get("knee")) + get("makeup")
    }

    override fun process(buf: FloatArray, frames: Int) {
        val thr = get("threshold")
        val slope = 1f / max(1f, get("ratio")) - 1f
        val knee = get("knee")
        val makeup = get("makeup")
        val n = min(maxDelay - 1, (get("lookahead") * 0.001f * SR).toInt())
        val atk = exp(-1.0 / (max(0.01f, get("attack")) * 0.001 * SR)).toFloat()
        val rel = exp(-1.0 / (max(0.01f, get("release")) * 0.001 * SR)).toFloat()
        for (i in 0 until frames) {
            val l = buf[i * 2]
            val r = buf[i * 2 + 1]
            val red = kneeReduction(linToDb(max(abs(l), abs(r))) - thr, slope, knee)
            // A bigger drop uses the attack time, a smaller one the release.
            val coef = if (red < env) atk else rel
            env = coef * env + (1f - coef) * red
            delay.push(l, r, n)
            val g = dbToLin(env + makeup)
            val ol = delay.l * g
            val orr = delay.r * g
            buf[i * 2] = ol
            buf[i * 2 + 1] = orr
            track(l, r, ol, orr, env)
        }
        flushHist()
    }
}

// ---- Limiter ----

class LimiterFx : DynEffect(RtFx.LIM, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("threshold", "Threshold", -30f, 0f, -6f, "dB"),
            ParamDef("output", "Output", -30f, 0f, -1f, "dB"),
            ParamDef("lookahead", "Lookahead", 0f, 10f, 1f, "ms"),
            ParamDef("knee", "Knee width", 0f, 12f, 2f, "dB"),
            ParamDef("release", "Release", 1f, 1000f, 20f, "ms")
        )
    }

    private val maxDelay = SR / 100 + 2
    private val delay = LookDelay(maxDelay)
    private var env = 0f

    override fun reset() {
        delay.clear()
        env = 0f
    }

    override fun process(buf: FloatArray, frames: Int) {
        val thr = get("threshold")
        val out = dbToLin(get("output"))
        val knee = get("knee")
        val look = get("lookahead")
        val n = min(maxDelay - 1, (look * 0.001f * SR).toInt())
        val atkMs = if (n > 0) look / 3f else 0.05f
        val atk = exp(-1.0 / (atkMs * 0.001 * SR)).toFloat()
        val rel = exp(-1.0 / (get("release") * 0.001 * SR)).toFloat()
        for (i in 0 until frames) {
            val l = buf[i * 2]
            val r = buf[i * 2 + 1]
            val db = linToDb(max(abs(l), abs(r)))
            // A limiter has an infinite ratio: everything over the threshold is pulled back to it.
            val red = kneeReduction(db - thr, -1f, knee)
            val coef = if (red < env) atk else rel
            env = coef * env + (1f - coef) * red
            delay.push(l, r, n)
            val g = dbToLin(env) * out
            val ol = delay.l * g
            val orr = delay.r * g
            buf[i * 2] = ol
            buf[i * 2 + 1] = orr
            track(l, r, ol, orr, env)
        }
        flushHist()
    }
}

// ---- Reverb ----

private class Comb(n: Int) {
    private val buf = FloatArray(n)
    private var i = 0
    private var store = 0f

    fun clear() {
        java.util.Arrays.fill(buf, 0f)
        store = 0f
        i = 0
    }

    fun tick(x: Float, fb: Float, damp: Float): Float {
        val o = buf[i]
        store = o * (1f - damp) + store * damp
        buf[i] = x + store * fb
        i++
        if (i >= buf.size) i = 0
        return o
    }
}

private class AllPass(n: Int) {
    private val buf = FloatArray(n)
    private var i = 0

    fun clear() {
        java.util.Arrays.fill(buf, 0f)
        i = 0
    }

    fun tick(x: Float): Float {
        val b = buf[i]
        val o = -x + b
        buf[i] = x + b * 0.5f
        i++
        if (i >= buf.size) i = 0
        return o
    }
}

class ReverbFx : RtEffect(RtFx.REV, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("room", "Room size", 0f, 100f, 75f, "%"),
            ParamDef("width", "Stereo width", 0f, 100f, 100f, "%"),
            ParamDef("predelay", "Pre-delay", 0f, 200f, 10f, "ms"),
            ParamDef("damping", "Damping", 0f, 100f, 50f, "%"),
            ParamDef("reverb", "Reverberance", 0f, 100f, 50f, "%"),
            ParamDef("low", "Low tone", 0f, 100f, 100f, "%"),
            ParamDef("high", "High tone", 0f, 100f, 100f, "%"),
            ParamDef("wet", "Wet gain", -60f, 10f, -1f, "dB"),
            ParamDef("dry", "Dry gain", -60f, 10f, -1f, "dB"),
            ParamDef("wetonly", "Wet only", 0f, 1f, 0f, toggle = true)
        )
        private val COMB_L = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val ALL_L = intArrayOf(556, 441, 341, 225)
        private const val SPREAD = 23
    }

    private fun sz(n: Int) = max(8, n * SR / 44100)

    private val combL = Array(8) { Comb(sz(COMB_L[it])) }
    private val combR = Array(8) { Comb(sz(COMB_L[it] + SPREAD)) }
    private val allL = Array(4) { AllPass(sz(ALL_L[it])) }
    private val allR = Array(4) { AllPass(sz(ALL_L[it] + SPREAD)) }
    private val pdN = SR / 5 + 2
    private val pd = FloatArray(pdN)
    private var pdi = 0
    private var dcX = 0f
    private var dcY = 0f
    private var lpL = 0f
    private var lpR = 0f
    private var hpL = 0f
    private var hpR = 0f

    private val native: Long = if (NativeFft.ready) {
        NativeReverb.create(
            IntArray(24) {
                when {
                    it < 8 -> sz(COMB_L[it])
                    it < 16 -> sz(COMB_L[it - 8] + SPREAD)
                    it < 20 -> sz(ALL_L[it - 16])
                    else -> sz(ALL_L[it - 20] + SPREAD)
                }
            },
            pdN
        )
    } else 0L

    protected fun finalize() {
        if (native != 0L) NativeReverb.destroy(native)
    }

    override fun reset() {
        if (native != 0L) NativeReverb.clear(native)
        for (c in combL) c.clear()
        for (c in combR) c.clear()
        for (a in allL) a.clear()
        for (a in allR) a.clear()
        java.util.Arrays.fill(pd, 0f)
        pdi = 0
        dcX = 0f; dcY = 0f
        lpL = 0f; lpR = 0f; hpL = 0f; hpR = 0f
    }

    override fun process(buf: FloatArray, frames: Int) {
        val room = get("room") / 100f
        val rv = get("reverb") / 100f
        val fb = min(0.985f, 0.62f + 0.37f * (0.5f * room + 0.5f * rv))
        val damp = get("damping") / 100f * 0.4f
        val width = get("width") / 100f
        val w1 = width / 2f + 0.5f
        val w2 = (1f - width) / 2f
        val delay = min(pdN - 1, (get("predelay") * 0.001f * SR).toInt())
        val wetG = dbToLin(get("wet")) * 3f
        val dryG = if (get("wetonly") >= 0.5f) 0f else dbToLin(get("dry"))
        val hi = get("high") / 100f
        val lo = get("low") / 100f
        val useLp = hi < 0.995f
        val useHp = lo < 0.995f
        val lpA = 1f - exp(-2.0 * PI * (800.0 + 19000.0 * hi * hi) / SR).toFloat()
        val hpA = 1f - exp(-2.0 * PI * (20.0 + 900.0 * (1f - lo) * (1f - lo)) / SR).toFloat()
        if (native != 0L) {
            NativeReverb.process(native, buf, frames, fb, damp, w1, w2, delay, wetG, dryG, useLp, useHp, lpA, hpA)
            return
        }
        for (i in 0 until frames) {
            val l = buf[i * 2]
            val r = buf[i * 2 + 1]
            // Offset and rumble are removed before the combs, which would otherwise boost them until the output clips.
            val inp = (l + r) * 0.015f
            dcY = inp - dcX + 0.99f * dcY
            dcX = inp
            pd[pdi] = dcY
            var ri = pdi - delay
            if (ri < 0) ri += pdN
            val x = pd[ri]
            pdi++
            if (pdi >= pdN) pdi = 0
            var oL = 0f
            var oR = 0f
            for (k in 0 until 8) {
                oL += combL[k].tick(x, fb, damp)
                oR += combR[k].tick(x, fb, damp)
            }
            for (k in 0 until 4) {
                oL = allL[k].tick(oL)
                oR = allR[k].tick(oR)
            }
            if (useLp) {
                lpL += lpA * (oL - lpL)
                lpR += lpA * (oR - lpR)
                oL = lpL
                oR = lpR
            }
            if (useHp) {
                hpL += hpA * (oL - hpL)
                hpR += hpA * (oR - hpR)
                oL -= hpL
                oR -= hpR
            }
            buf[i * 2] = l * dryG + (oL * w1 + oR * w2) * wetG
            buf[i * 2 + 1] = r * dryG + (oR * w1 + oL * w2) * wetG
        }
    }
}

// ---- Equalizer ----

/** Four bands in a row. A low shelf, two bells and a high shelf, with an output gain. */
class EqFx : RtEffect(RtFx.EQ, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("lf", "Freq", 20f, 1000f, 100f, "Hz", log = true),
            ParamDef("lg", "Gain", -18f, 18f, 0f, "dB", 0.5f, 1),
            ParamDef("m1f", "Freq", 100f, 8000f, 500f, "Hz", log = true),
            ParamDef("m1g", "Gain", -18f, 18f, 0f, "dB", 0.5f, 1),
            ParamDef("m1q", "Q", 0.3f, 8f, 1f, "", 0.1f, 1),
            ParamDef("m2f", "Freq", 500f, 16000f, 3000f, "Hz", log = true),
            ParamDef("m2g", "Gain", -18f, 18f, 0f, "dB", 0.5f, 1),
            ParamDef("m2q", "Q", 0.3f, 8f, 1f, "", 0.1f, 1),
            ParamDef("hf", "Freq", 1000f, 20000f, 8000f, "Hz", log = true),
            ParamDef("hg", "Gain", -18f, 18f, 0f, "dB", 0.5f, 1),
            ParamDef("out", "Output volume", -24f, 24f, 0f, "dB", 0.5f, 1),
            ParamDef("spec", "Show the sound behind the curve", 0f, 1f, 1f, toggle = true)
        )
    }

    /** The sound going in, for the graph in the effect window. */
    val tap = SpectrumTap()

    /**
     * The combined response of the four bands and the output volume, in dB, at each of [freqs]. It works from the
     * current knob values on its own filters, so it is safe to call while the sound is playing.
     */
    fun responseCurve(freqs: DoubleArray): DoubleArray {
        val bs = Array(4) { Biquad() }
        val on = BooleanArray(4)
        val lg = get("lg")
        val m1g = get("m1g")
        val m2g = get("m2g")
        val hg = get("hg")
        on[0] = abs(lg) >= 0.05f
        on[1] = abs(m1g) >= 0.05f
        on[2] = abs(m2g) >= 0.05f
        on[3] = abs(hg) >= 0.05f
        if (on[0]) bs[0].shelf(true, get("lf").toDouble(), lg.toDouble())
        if (on[1]) bs[1].peak(get("m1f").toDouble(), m1g.toDouble(), get("m1q").toDouble())
        if (on[2]) bs[2].peak(get("m2f").toDouble(), m2g.toDouble(), get("m2q").toDouble())
        if (on[3]) bs[3].shelf(false, get("hf").toDouble(), hg.toDouble())
        val out = get("out").toDouble()
        return DoubleArray(freqs.size) { i ->
            var db = out
            for (k in 0 until 4) if (on[k]) db += bs[k].magDb(freqs[i])
            db
        }
    }

    private val bl = Array(4) { Biquad() }
    private val br = Array(4) { Biquad() }
    private val on = BooleanArray(4)
    private var ver = -1
    private var gain = 1f

    private fun band(i: Int, gainDb: Float, setup: (Biquad) -> Unit) {
        on[i] = abs(gainDb) >= 0.05f
        for (b in arrayOf(bl[i], br[i])) {
            if (on[i]) setup(b) else b.identity()
        }
    }

    private fun update() {
        val lg = get("lg")
        val m1g = get("m1g")
        val m2g = get("m2g")
        val hg = get("hg")
        band(0, lg) { it.shelf(true, get("lf").toDouble(), lg.toDouble()) }
        band(1, m1g) { it.peak(get("m1f").toDouble(), m1g.toDouble(), get("m1q").toDouble()) }
        band(2, m2g) { it.peak(get("m2f").toDouble(), m2g.toDouble(), get("m2q").toDouble()) }
        band(3, hg) { it.shelf(false, get("hf").toDouble(), hg.toDouble()) }
        gain = dbToLin(get("out"))
    }

    override fun process(buf: FloatArray, frames: Int) {
        if (ver != version) {
            update()
            ver = version
        }
        tap.push(buf, frames)
        for (i in 0 until frames) {
            var l = buf[i * 2]
            var r = buf[i * 2 + 1]
            for (k in 0 until 4) {
                if (on[k]) {
                    l = bl[k].tick(l)
                    r = br[k].tick(r)
                }
            }
            buf[i * 2] = l * gain
            buf[i * 2 + 1] = r * gain
        }
    }

    override fun reset() {
        for (b in bl) b.clear()
        for (b in br) b.clear()
    }
}

// ---- Filter ----

/** A high-pass and a low-pass in one. Each side is off while its knob sits at the far end. */
class FilterFx : RtEffect(RtFx.FILT, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("hp", "High-pass", 20f, 2000f, 20f, "Hz", log = true),
            ParamDef("lp", "Low-pass", 200f, 20000f, 20000f, "Hz", log = true),
            ParamDef("res", "Resonance", 0.5f, 4f, 0.71f, "", 0.01f, 2),
            ParamDef("steep", "Steeper slope (24 dB per octave)", 0f, 1f, 0f, toggle = true)
        )
    }

    private val hpL = Array(2) { Biquad() }
    private val hpR = Array(2) { Biquad() }
    private val lpL = Array(2) { Biquad() }
    private val lpR = Array(2) { Biquad() }
    private var ver = -1
    private var useHp = false
    private var useLp = false
    private var stages = 1

    private fun update() {
        val q = get("res").toDouble()
        useHp = get("hp") > 20.5f
        useLp = get("lp") < 19990f
        stages = if (get("steep") >= 0.5f) 2 else 1
        for (k in 0 until 2) {
            hpL[k].highPass(get("hp").toDouble(), q)
            hpR[k].highPass(get("hp").toDouble(), q)
            lpL[k].lowPass(get("lp").toDouble(), q)
            lpR[k].lowPass(get("lp").toDouble(), q)
        }
    }

    override fun process(buf: FloatArray, frames: Int) {
        if (ver != version) {
            update()
            ver = version
        }
        if (!useHp && !useLp) return
        for (i in 0 until frames) {
            var l = buf[i * 2]
            var r = buf[i * 2 + 1]
            for (k in 0 until stages) {
                if (useHp) {
                    l = hpL[k].tick(l)
                    r = hpR[k].tick(r)
                }
                if (useLp) {
                    l = lpL[k].tick(l)
                    r = lpR[k].tick(r)
                }
            }
            buf[i * 2] = l
            buf[i * 2 + 1] = r
        }
    }

    override fun reset() {
        for (b in hpL) b.clear()
        for (b in hpR) b.clear()
        for (b in lpL) b.clear()
        for (b in lpR) b.clear()
    }
}

// ---- Delay ----

/** An echo with feedback. Tone darkens each repeat, and ping-pong bounces the repeats between the sides. */
class DelayFx : RtEffect(RtFx.DELAY, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("time", "Time", 1f, 2000f, 350f, "ms"),
            ParamDef("feedback", "Feedback", 0f, 95f, 35f, "%"),
            ParamDef("tone", "Tone", 500f, 20000f, 6000f, "Hz", log = true),
            ParamDef("mix", "Mix", 0f, 100f, 30f, "%"),
            ParamDef("pingpong", "Ping-pong (bounce between left and right)", 0f, 1f, 0f, toggle = true)
        )
    }

    private val size = 2 * SR + 4
    private val bufL = FloatArray(size)
    private val bufR = FloatArray(size)
    private var wi = 0
    private var cur = -1f
    private var lpL = 0f
    private var lpR = 0f

    override fun reset() {
        java.util.Arrays.fill(bufL, 0f)
        java.util.Arrays.fill(bufR, 0f)
        wi = 0
        cur = -1f
        lpL = 0f
        lpR = 0f
    }

    override fun process(buf: FloatArray, frames: Int) {
        val target = (get("time") * 0.001f * SR).coerceIn(1f, (size - 3).toFloat())
        if (cur < 0f) cur = target
        val fb = get("feedback") / 100f
        val mix = get("mix") / 100f
        val ping = get("pingpong") >= 0.5f
        val a = 1f - exp(-2.0 * PI * get("tone") / SR).toFloat()
        for (i in 0 until frames) {
            // The time glides to its new value, so turning the knob does not click.
            cur += (target - cur) * 0.0015f
            var rp = wi - cur.toDouble()
            if (rp < 0.0) rp += size
            val i0 = rp.toInt()
            val fr = (rp - i0).toFloat()
            val i1 = if (i0 + 1 >= size) 0 else i0 + 1
            val dl = bufL[i0] + (bufL[i1] - bufL[i0]) * fr
            val dr = bufR[i0] + (bufR[i1] - bufR[i0]) * fr
            lpL += a * (dl - lpL)
            lpR += a * (dr - lpR)
            if (lpL > -1e-18f && lpL < 1e-18f) lpL = 0f
            if (lpR > -1e-18f && lpR < 1e-18f) lpR = 0f
            val inL = buf[i * 2]
            val inR = buf[i * 2 + 1]
            if (ping) {
                bufL[wi] = (inL + inR) * 0.5f + lpR * fb
                bufR[wi] = lpL * fb
            } else {
                bufL[wi] = inL + lpL * fb
                bufR[wi] = inR + lpR * fb
            }
            wi++
            if (wi >= size) wi = 0
            buf[i * 2] = inL * (1f - mix) + dl * mix
            buf[i * 2 + 1] = inR * (1f - mix) + dr * mix
        }
    }
}

// ---- Noise Gate ----

/** Turns the sound down when it falls under the threshold. A short lookahead lets the gate open before a hit. */
class GateFx : DynEffect(RtFx.GATE, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("threshold", "Threshold", -80f, 0f, -45f, "dB"),
            ParamDef("floor", "Floor", -80f, 0f, -60f, "dB"),
            ParamDef("attack", "Attack", 0.1f, 100f, 2f, "ms", 0.1f, 1),
            ParamDef("hold", "Hold", 0f, 500f, 50f, "ms", 5f),
            ParamDef("release", "Release", 5f, 2000f, 150f, "ms", 5f)
        )
        private const val LOOK_MS = 2f
        /** The gate closes this many dB under the threshold, so a level hovering at the threshold does not chatter. */
        private const val HYST_DB = 4f
    }

    private val delay = LookDelay(SR / 100 + 2)
    private var isOpen = false
    private var holdLeft = 0
    private var gain = 1f
    private var primed = false

    override fun reset() {
        delay.clear()
        isOpen = false
        holdLeft = 0
        primed = false
    }

    override fun process(buf: FloatArray, frames: Int) {
        val thr = get("threshold")
        val closeThr = thr - HYST_DB
        val floorG = dbToLin(get("floor"))
        val atk = exp(-1.0 / (max(0.01f, get("attack")) * 0.001 * SR)).toFloat()
        val rel = exp(-1.0 / (max(0.01f, get("release")) * 0.001 * SR)).toFloat()
        val holdN = (get("hold") * 0.001f * SR).toInt()
        val n = (LOOK_MS * 0.001f * SR).toInt()
        if (!primed) {
            gain = floorG
            primed = true
        }
        for (i in 0 until frames) {
            val l = buf[i * 2]
            val r = buf[i * 2 + 1]
            val lvl = linToDb(max(abs(l), abs(r)))
            if (isOpen) {
                if (lvl < closeThr) {
                    if (holdLeft > 0) holdLeft-- else isOpen = false
                } else {
                    holdLeft = holdN
                }
            } else if (lvl > thr) {
                isOpen = true
                holdLeft = holdN
            }
            val target = if (isOpen) 1f else floorG
            val coef = if (target > gain) atk else rel
            gain = coef * gain + (1f - coef) * target
            delay.push(l, r, n)
            val ol = delay.l * gain
            val orr = delay.r * gain
            buf[i * 2] = ol
            buf[i * 2 + 1] = orr
            track(l, r, ol, orr, linToDb(gain))
        }
        flushHist()
    }
}

// ---- Analyzer ----

/** Passes the sound through untouched and lets its window show the spectrum and the waveform. */
class AnalyzerFx : RtEffect(RtFx.ANALYZER, DEFS) {
    companion object {
        val DEFS = listOf(
            ParamDef("smooth", "Smoothing", 0f, 95f, 60f, "%"),
            ParamDef("tilt", "Tilt", 0f, 6f, 3f, "dB/oct", 0.5f, 1),
            ParamDef("peak", "Peak hold line", 0f, 1f, 1f, toggle = true),
            ParamDef("log", "Log frequency scale", 0f, 1f, 1f, toggle = true)
        )
    }

    val tap = SpectrumTap()

    override fun process(buf: FloatArray, frames: Int) {
        tap.push(buf, frames)
    }

    override fun reset() {}
}

object RtFx {
    const val BASS = "bass_treble"
    const val COMP = "compressor"
    const val LIM = "limiter"
    const val REV = "reverb"
    const val EQ = "equalizer"
    const val FILT = "filter"
    const val GATE = "noise_gate"
    const val DELAY = "delay"
    const val ANALYZER = "analyzer"

    /** The standard group in the Add effect menu, in menu order. */
    val STANDARD = listOf(BASS to "Bass and Treble", COMP to "Compressor", LIM to "Limiter", REV to "Reverb",
        EQ to "Equalizer", FILT to "Filter", GATE to "Noise Gate", DELAY to "Delay",
        ANALYZER to "Analyzer"
    )

    fun create(type: String): RtEffect? = when (type) {
        BASS -> BassTrebleFx()
        COMP -> CompressorFx()
        LIM -> LimiterFx()
        REV -> ReverbFx()
        EQ -> EqFx()
        FILT -> FilterFx()
        GATE -> GateFx()
        DELAY -> DelayFx()
        ANALYZER -> AnalyzerFx()
        else -> null
    }

    fun name(type: String): String = STANDARD.firstOrNull { it.first == type }?.second ?: type

    fun toJson(list: List<RtEffect>): JSONArray {
        val a = JSONArray()
        for (e in list) {
            val v = JSONObject()
            for (i in e.defs.indices) v.put(e.defs[i].key, e.values[i].toDouble())
            a.put(JSONObject().put("type", e.type).put("on", e.enabled).put("values", v))
        }
        return a
    }

    fun fromJson(a: JSONArray?): List<RtEffect> {
        val out = ArrayList<RtEffect>()
        if (a == null) return out
        for (i in 0 until a.length()) {
            val j = a.optJSONObject(i) ?: continue
            val e = create(j.optString("type")) ?: continue
            e.enabled = j.optBoolean("on", true)
            val v = j.optJSONObject("values")
            if (v != null) for (k in e.defs.indices) {
                val key = e.defs[k].key
                if (v.has(key)) e.values[k] = v.optDouble(key, e.defs[k].def.toDouble()).toFloat().coerceIn(e.defs[k].min, e.defs[k].max)
            }
            e.version++
            out.add(e)
        }
        return out
    }

    /** Runs a chain in order. Effects that are switched off are skipped. */
    fun run(list: List<RtEffect>, buf: FloatArray, frames: Int, pos: Long) {
        for (e in list) if (e.enabled) e.run(buf, frames, pos)
    }
}
