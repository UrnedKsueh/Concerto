package com.concerto.app.pianoroll

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

// Modulation destinations (the order of Patch.DST).
private const val D_APOS = 1
private const val D_BPOS = 2
private const val D_AWARP = 3
private const val D_BWARP = 4
private const val D_CUT = 5
private const val D_RES = 6
private const val D_PITCH = 7
private const val D_VOL = 8
private const val D_DET = 9
private const val D_DRIVE = 10

/** Filter settings shared by the left and right filter. */
private class Coef {
    var a1 = 0.0
    var a2 = 0.0
    var a3 = 0.0
    var k = 1.0
    var type = 0
}

/** Zero delay feedback state variable filter. */
private class Svf {
    var ic1 = 0.0
    var ic2 = 0.0
    fun run(x: Double, c: Coef): Double {
        val v3 = x - ic2
        val v1 = c.a1 * ic1 + c.a2 * v3
        val v2 = ic2 + c.a2 * ic1 + c.a3 * v3
        ic1 = 2.0 * v1 - ic1
        ic2 = 2.0 * v2 - ic2
        return when (c.type) {
            2 -> x - c.k * v1 - v2     // high pass
            3 -> c.k * v1              // band pass
            4 -> x - c.k * v1          // notch
            else -> v2                 // low pass
        }
    }
}

/** One channel of the filter. The 24 dB type runs two stages. */
private class FiltCh {
    val s1 = Svf()
    val s2 = Svf()
    fun run(x: Double, c: Coef): Double {
        val y = s1.run(x, c)
        return if (c.type == 1) s2.run(y, c) else y
    }
}

/**
 * An envelope that can be asked for its level at any sample. gateSamples is how long the key is held. A negative
 * value means the key is held until release() is called, which is how a note you play live works.
 */
private class EnvEval(e: Env, gateSamples: Int) {
    private val aS = max(1.0, e.a.toDouble() * SR)
    private val dS = max(1.0, e.d.toDouble() * SR)
    private val sus = e.s.toDouble().coerceIn(0.0, 1.0)
    private val relS = max(1.0, e.r.toDouble() * SR)
    private var gateS = if (gateSamples < 0) Int.MAX_VALUE else gateSamples
    private var atGate = if (gateSamples < 0) 0.0 else hold(max(0, gateSamples - 1))

    private fun hold(i: Int): Double = when {
        i < aS -> i / aS
        i < aS + dS -> 1.0 - (1.0 - sus) * ((i - aS) / dS)
        else -> sus
    }

    /** The key is let go at sample i. */
    fun release(i: Int) {
        gateS = max(1, i)
        atGate = hold(max(0, gateS - 1))
    }

    fun at(i: Int): Double {
        if (i < gateS) return hold(i)
        val x = max(0.0, 1.0 - (i - gateS) / relS)
        return atGate * x * x
    }
}

/** The unison voices of one oscillator for one note. */
private class OscRt(val cfg: Osc, seed: Double) {
    val nv = cfg.voices.coerceIn(1, 7)
    private val offs = DoubleArray(nv) { if (nv == 1) 0.0 else ((it / (nv - 1.0)) - 0.5) * 2.0 }
    private val dts = DoubleArray(nv)
    private val ph = DoubleArray(nv) { ((it * 0.381966) + seed) % 1.0 }
    private val pl = DoubleArray(nv)
    private val pr = DoubleArray(nv)
    private val base = 2.0.pow((cfg.oct * 12 + cfg.semi + cfg.fine / 100.0) / 12.0)
    private val vg = 1.0 / sqrt(nv.toDouble())
    private val table = Wavetables.get(if (cfg.on) cfg.table else 0)
    private var mip = 0
    private var pos = 0.0
    private var wamt = 0.0
    var outL = 0.0
    var outR = 0.0
    /** Left and right added, before the level. This is what Osc B reads for FM, AM and RM. */
    var mono = 0.0

    init {
        for (v in 0 until nv) {
            val pan = (offs[v] * cfg.width + cfg.pan).coerceIn(-1.0, 1.0)
            pl[v] = cos((pan + 1.0) * PI / 4.0)
            pr[v] = sin((pan + 1.0) * PI / 4.0)
        }
    }

    fun update(freq: Double, detuneCents: Double, p: Double, w: Double) {
        pos = p.coerceIn(0.0, 1.0)
        wamt = w.coerceIn(0.0, 1.0)
        val fb = freq * base
        val det = max(0.0, detuneCents)
        var maxF = 0.0
        for (v in 0 until nv) {
            val f = fb * 2.0.pow(offs[v] * det / 1200.0)
            dts[v] = f / SR
            if (f > maxF) maxF = f
        }
        var m = Wavetables.mipFor(maxF)
        // Warps add harmonics, so use a copy with fewer of them.
        if (cfg.warp in 1..5 && wamt > 0.02) m = min(Wavetables.MIPS - 1, m + 1)
        mip = m
    }

    fun tick(a: Double) {
        var sl = 0.0
        var sr = 0.0
        val mode = cfg.warp
        for (v in 0 until nv) {
            var p = ph[v] + dts[v]
            if (p >= 1.0) p -= 1.0
            ph[v] = p
            val pp = if (mode == 0) p else Warp.phase(mode, wamt, p, a)
            var y = Wavetables.sample(table, mip, pos, pp)
            if (mode >= 6) y = Warp.post(mode, wamt, y, a)
            val s = y * vg
            sl += s * pl[v]
            sr += s * pr[v]
        }
        mono = (sl + sr) * 0.5
        outL = sl * cfg.level
        outR = sr * cfg.level
    }
}

// ---- effects ----

private class Comb(size: Int) {
    val buf = FloatArray(size)
    var idx = 0
    var store = 0f
    fun process(x: Float, fb: Float, damp: Float): Float {
        val out = buf[idx]
        store = out * (1f - damp) + store * damp
        buf[idx] = x + store * fb
        idx++
        if (idx >= buf.size) idx = 0
        return out
    }
}

private class Allpass(size: Int) {
    val buf = FloatArray(size)
    var idx = 0
    fun process(x: Float): Float {
        val b = buf[idx]
        val out = b - x
        buf[idx] = x + b * 0.5f
        idx++
        if (idx >= buf.size) idx = 0
        return out
    }
}

private val COMB_T = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
private val ALL_T = intArrayOf(556, 441, 341, 225)

/** Each effect keeps its own state, so it can run over a whole render or over one small block after another. */
private class ReverbFx(mix: Double, size: Double) {
    private val fb = (0.7 + 0.28 * size).toFloat()
    private val damp = 0.25f
    private val cl = Array(COMB_T.size) { Comb(COMB_T[it]) }
    private val cr = Array(COMB_T.size) { Comb(COMB_T[it] + 23) }
    private val al = Array(ALL_T.size) { Allpass(ALL_T[it]) }
    private val ar = Array(ALL_T.size) { Allpass(ALL_T[it] + 23) }
    private val wet = (mix * 2.0).toFloat()
    private val dry = (1.0 - mix * 0.4).toFloat()

    fun process(l: FloatArray, r: FloatArray, off: Int, count: Int) {
        for (i in off until off + count) {
            val inp = (l[i] + r[i]) * 0.015f
            var wetL = 0f
            var wetR = 0f
            for (c in cl) wetL += c.process(inp, fb, damp)
            for (c in cr) wetR += c.process(inp, fb, damp)
            for (a in al) wetL = a.process(wetL)
            for (a in ar) wetR = a.process(wetR)
            l[i] = l[i] * dry + wetL * wet
            r[i] = r[i] * dry + wetR * wet
        }
    }
}

private class DelayFx(mix: Double, fb: Double, timeSec: Double) {
    private val len = max(1, (timeSec * SR).toInt())
    private val bl = FloatArray(len)
    private val br = FloatArray(len)
    private val fbf = fb.toFloat()
    private val mf = mix.toFloat()
    private var w = 0

    fun process(l: FloatArray, r: FloatArray, off: Int, count: Int) {
        for (i in off until off + count) {
            val dl = bl[w]
            val dr = br[w]
            val xl = l[i]
            val xr = r[i]
            // Ping pong: each side feeds the other one.
            bl[w] = xl + dr * fbf
            br[w] = xr + dl * fbf
            l[i] = xl + dl * mf
            r[i] = xr + dr * mf
            w++
            if (w >= len) w = 0
        }
    }
}

private class ChorusFx(mix: Double) {
    private val len = 4096
    private val bl = FloatArray(len)
    private val br = FloatArray(len)
    private val base = 0.012 * SR
    private val depth = 0.004 * SR
    private val inc = 2.0 * PI * 0.35 / SR
    private val dry = (1.0 - mix * 0.5).toFloat()
    private val wet = (mix * 0.7).toFloat()
    private var w = 0
    private var n = 0L

    private fun readFrac(buf: FloatArray, d: Double): Float {
        val rp = w - d
        val fl = floor(rp)
        val fr = (rp - fl).toFloat()
        val mask = buf.size - 1
        val i0 = fl.toInt() and mask
        val i1 = (i0 + 1) and mask
        return buf[i0] * (1f - fr) + buf[i1] * fr
    }

    fun process(l: FloatArray, r: FloatArray, off: Int, count: Int) {
        for (i in off until off + count) {
            bl[w] = l[i]
            br[w] = r[i]
            val ph = inc * n
            val wl = readFrac(bl, base + depth * sin(ph))
            val wr = readFrac(br, base + depth * sin(ph + 1.9))
            l[i] = l[i] * dry + wl * wet
            r[i] = r[i] * dry + wr * wet
            w = (w + 1) and (len - 1)
            n++
        }
    }
}

/** A cheap repeatable "random" number from -1 to 1, for the displays (the real voice uses java.util.Random). */
private fun hashRand(a: Int, b: Long, c: Int): Double {
    var h = (a * 73856093L) xor (b * 19349663L) xor (c * 83492791L)
    h = (h xor (h ushr 13)) * 0x5bd1e995L
    h = h xor (h ushr 15)
    return ((h and 0xFFFFL).toDouble() / 65535.0) * 2.0 - 1.0
}

/** Turns a pattern into audio. Every note is rendered by the wavetable synth, then the effects run over the mix. */
object Synth {
    class Rendered(val l: FloatArray, val r: FloatArray) {
        fun interleaved(): FloatArray {
            val o = FloatArray(l.size * 2)
            for (i in l.indices) { o[i * 2] = l[i]; o[i * 2 + 1] = r[i] }
            return o
        }
    }

    /** The effects chain, chorus then delay then reverb. process can be called again and again with the next block of audio. */
    class Master(pt: Patch, spb: Double) {
        private val chorus: ChorusFx? = if (pt.chorus > 0.01f) ChorusFx(pt.chorus.toDouble()) else null
        private val delay: DelayFx? = if (pt.delayMix > 0.01f) {
            val div = Patch.DELAY_DIVS[pt.delayDiv.coerceIn(0, Patch.DELAY_DIVS.size - 1)].second
            DelayFx(pt.delayMix.toDouble(), pt.delayFb.toDouble().coerceIn(0.0, 0.92), div * spb)
        } else null
        private val reverb: ReverbFx? = if (pt.reverbMix > 0.01f) ReverbFx(pt.reverbMix.toDouble(), pt.reverbSize.toDouble()) else null

        fun process(l: FloatArray, r: FloatArray, off: Int, count: Int) {
            chorus?.process(l, r, off, count)
            delay?.process(l, r, off, count)
            reverb?.process(l, r, off, count)
        }
    }

    /** Seconds of echo and reverb that ring on after the last note. */
    fun fxTail(pt: Patch, spb: Double): Double {
        var t = 0.0
        if (pt.delayMix > 0.01f) {
            val div = Patch.DELAY_DIVS[pt.delayDiv.coerceIn(0, Patch.DELAY_DIVS.size - 1)].second
            val fb = pt.delayFb.toDouble().coerceIn(0.0, 0.92)
            val reps = if (fb < 0.05) 1.0 else min(12.0, ln(0.001) / ln(fb))
            t = max(t, min(6.0, div * spb * (reps + 1.0)))
        }
        if (pt.reverbMix > 0.01f) t = max(t, 1.0 + 3.5 * pt.reverbSize)
        return t
    }

    // ---- rendering ----

    /**
     * withTail leaves room after the last bar for the release of the final notes and the effects.
     * foldTail is for looping: that tail is mixed back onto the start so the loop is seamless.
     */
    fun render(p: Pattern, withTail: Boolean, foldTail: Boolean = false): Rendered {
        val spb = 60.0 / p.bpm
        val main = (p.totalBeats() * spb * SR).toInt()
        val tailSec = if (withTail || foldTail) p.patch.amp.r + 0.05 + fxTail(p.patch, spb) else 0.0
        val n = main + (tailSec * SR).toInt()
        val l = FloatArray(n)
        val r = FloatArray(n)
        for (note in p.notes) voice(p.patch, note, spb, l, r)
        Master(p.patch, spb).process(l, r, 0, n)
        var outL = l
        var outR = r
        if (foldTail && n > main && main > 0) {
            val fl = FloatArray(main)
            val fr = FloatArray(main)
            for (i in 0 until n) { fl[i % main] += l[i]; fr[i % main] += r[i] }
            outL = fl
            outR = fr
        } else if (withTail && n > main) {
            val fade = min(1500, n)
            for (i in 0 until fade) {
                val g = 1f - i.toFloat() / fade
                outL[n - fade + i] *= g
                outR[n - fade + i] *= g
            }
        }
        var peak = 0f
        for (i in outL.indices) peak = max(peak, max(abs(outL[i]), abs(outR[i])))
        if (peak > 0.97f) {
            val g = 0.97f / peak
            for (i in outL.indices) { outL[i] *= g; outR[i] *= g }
        }
        return Rendered(outL, outR)
    }

    fun previewNote(patch: Patch, pitch: Int, vel: Int = 100): Rendered {
        val p = Pattern(120, 1, ArrayList(), patch.copy())
        p.notes.add(Note(pitch, 0.0, 1.0, vel))
        return render(p, true)
    }

    private fun voice(pt: Patch, note: Note, spb: Double, outL: FloatArray, outR: FloatArray) {
        val startS = (note.start * spb * SR).toInt()
        val gateS = max(1, (note.len * spb * SR).toInt())
        val relS = max(1, (pt.amp.r * SR).toInt())
        val seed = (note.pitch * 7919L) + (note.start * 1000).toLong()
        Voice(pt, note.pitch, note.vel, seed, gateS).render(outL, outR, startS, gateS + relS)
    }

    /**
     * One note of the synth. With gateSamples of 1 or more the key is let go after that many samples, which is how a
     * pattern is rendered. With gateSamples at -1 the note keeps sounding until release() is called, which is how a
     * key you hold on the screen works. render adds the next count samples into outL and outR starting at off.
     */
    class Voice(private val pt: Patch, private val pitch: Int, vel: Int, seed: Long, gateSamples: Int) {
        private val relS = max(1, (pt.amp.r * SR).toInt())
        private val ampEnv = EnvEval(pt.amp, if (gateSamples < 0) -1 else max(1, gateSamples))
        private val env2 = EnvEval(pt.env2, if (gateSamples < 0) -1 else max(1, gateSamples))
        private val freq = 440.0 * 2.0.pow((pitch - 69) / 12.0)
        private val velG = (vel / 127.0).coerceIn(0.0, 1.0)
        private val rnd = java.util.Random(seed)
        private val noteRand = rnd.nextDouble() * 2.0 - 1.0
        private val oa = pt.oscA
        private val ob = pt.oscB
        private val rtA = OscRt(oa, 0.0)
        private val rtB = OscRt(ob, 0.25)
        private var subPh = 0.0
        private val keyVal = ((pitch - 60) / 36.0).coerceIn(-1.0, 1.0)

        private var l1 = 0.0
        private var l2 = 0.0
        private var sh1 = rnd.nextDouble() * 2.0 - 1.0
        private var sh2 = rnd.nextDouble() * 2.0 - 1.0
        private val dl1 = pt.lfo1.rate.toDouble() * 8.0 / SR
        private val dl2 = pt.lfo2.rate.toDouble() * 8.0 / SR

        private val coef = Coef()
        private val fL = FiltCh()
        private val fR = FiltCh()
        private val src = DoubleArray(8)
        private val acc = DoubleArray(11)
        private var lvlMod = 1.0
        private var driveG = 1.0
        private var driveN = 1.0

        /** Samples rendered so far. */
        private var n = 0
        /** The sample the key was let go at, or -1 while it is still held. */
        private var relAt = if (gateSamples < 0) -1 else max(1, gateSamples)

        init {
            coef.type = pt.fType
        }

        /** True once the release has died away and the voice makes no more sound. */
        val finished: Boolean get() = relAt >= 0 && n >= relAt + relS

        /** Lets go of the key. A very short tap is held for 20 ms first so it still makes a sound. */
        fun release() {
            if (relAt >= 0) return
            relAt = max(n, 882)
            ampEnv.release(relAt)
            env2.release(relAt)
        }

        /** Returns false when the voice is finished. */
        fun render(outL: FloatArray, outR: FloatArray, off: Int, count: Int): Boolean {
            var i = n
            var k = 0
            while (k < count) {
                val idx = off + k
                if (idx >= outL.size) break
                val lvl = ampEnv.at(i)

                if ((i and 7) == 0) {
                    val e2 = env2.at(i)
                    src[1] = e2
                    src[2] = LfoMath.value(pt.lfo1.shape, l1, sh1)
                    src[3] = LfoMath.value(pt.lfo2.shape, l2, sh2)
                    src[4] = velG
                    src[5] = keyVal
                    src[6] = lvl
                    src[7] = noteRand
                    l1 += dl1
                    if (l1 >= 1.0) { l1 -= 1.0; sh1 = rnd.nextDouble() * 2.0 - 1.0 }
                    l2 += dl2
                    if (l2 >= 1.0) { l2 -= 1.0; sh2 = rnd.nextDouble() * 2.0 - 1.0 }

                    java.util.Arrays.fill(acc, 0.0)
                    for (m in pt.mods) {
                        if (m.src == 0 || m.dst == 0 || m.amt == 0f) continue
                        acc[m.dst] += src[m.src.coerceIn(0, 7)] * m.amt
                    }

                    val pm = 2.0.pow(acc[D_PITCH] * 2.0)
                    if (oa.on) rtA.update(freq * pm, oa.detune + acc[D_DET] * 50.0, oa.pos + acc[D_APOS], oa.warpAmt + acc[D_AWARP])
                    if (ob.on) rtB.update(freq * pm, ob.detune + acc[D_DET] * 50.0, ob.pos + acc[D_BPOS], ob.warpAmt + acc[D_BWARP])
                    lvlMod = max(0.0, 1.0 + acc[D_VOL])

                    val oct = pt.envAmt * e2 + pt.keytrack * (pitch - 60) / 12.0 + acc[D_CUT] * 5.0
                    val fc = (pt.cutoff * 2.0.pow(oct)).coerceIn(20.0, min(18000.0, SR * 0.45))
                    val g = tan(PI * fc / SR)
                    val res = (pt.res + acc[D_RES] * 0.5).coerceIn(0.0, 1.0)
                    val kk = 2.0 - 1.9 * res
                    coef.k = kk
                    coef.a1 = 1.0 / (1.0 + g * (g + kk))
                    coef.a2 = g * coef.a1
                    coef.a3 = g * coef.a2
                    driveG = 1.0 + (pt.drive + acc[D_DRIVE] * 0.5).coerceIn(0.0, 1.0) * 6.0
                    driveN = 1.0 / sqrt(driveG)
                }

                var sl = 0.0
                var sr = 0.0
                if (oa.on) {
                    rtA.tick(0.0)
                    sl += rtA.outL
                    sr += rtA.outR
                } else rtA.mono = 0.0
                if (ob.on) {
                    rtB.tick(rtA.mono.coerceIn(-1.5, 1.5))
                    sl += rtB.outL
                    sr += rtB.outR
                }
                if (pt.sub > 0f) {
                    subPh += freq * 0.5 / SR
                    if (subPh >= 1.0) subPh -= 1.0
                    val s = sin(2.0 * PI * subPh) * pt.sub
                    sl += s
                    sr += s
                }
                if (pt.noise > 0f) {
                    val s = (rnd.nextDouble() * 2.0 - 1.0) * pt.noise * 0.5
                    sl += s
                    sr += s
                }
                if (driveG > 1.001) {
                    sl = tanh(sl * driveG) * driveN
                    sr = tanh(sr * driveG) * driveN
                }
                val amp = lvl * lvlMod * pt.volume * velG * 0.5
                outL[idx] += (fL.run(sl, coef) * amp).toFloat()
                outR[idx] += (fR.run(sr, coef) * amp).toFloat()
                i++
                k++
            }
            n = i
            return !finished
        }
    }

    // ---- what the displays show ----

    /** What the synth is doing at one moment of a note. The sound editor draws its moving dots and curves from this. */
    class Vis {
        var on = false
        /** Seconds since the key went down, and seconds from key down to key up (-1 while the key is held). */
        var t = 0.0
        var gateT = -1.0
        var level = 0.0
        var env2 = 0.0
        var lfo1 = 0.0
        var lfo2 = 0.0
        /** How many cycles each LFO has run, so a dot can sweep along its shape. */
        var lfo1Cyc = 0.0
        var lfo2Cyc = 0.0
        /** The values after the modulation matrix: wavetable positions, warps, cutoff in Hz, resonance and drive. */
        var aPos = 0.0
        var bPos = 0.0
        var aWarp = 0.0
        var bWarp = 0.0
        var cutoff = 0.0
        var res = 0.0
        var drive = 0.0
        /** The value of every modulation source, in the order of Patch.SRC. */
        val src = DoubleArray(8)
        val acc = DoubleArray(11)
    }

    private fun envHold(a: Double, d: Double, s: Double, x: Double): Double = when {
        x < a -> x / a
        x < a + d -> 1.0 - (1.0 - s) * ((x - a) / d)
        else -> s
    }

    /** The level of an ADSR (times in seconds) t seconds after key down, with the key let go at gateT. */
    fun envShape(a: Double, d: Double, s: Double, r: Double, t: Double, gateT: Double): Double {
        if (t < gateT) return envHold(a, d, s, t)
        val x = max(0.0, 1.0 - (t - gateT) / r)
        return envHold(a, d, s, max(0.0, gateT - 1.0 / SR)) * x * x
    }

    fun envLevel(e: Env, t: Double, gateT: Double): Double = envShape(
        max(1.0 / SR, e.a.toDouble()), max(1.0 / SR, e.d.toDouble()), e.s.toDouble().coerceIn(0.0, 1.0),
        max(1.0 / SR, e.r.toDouble()), t, gateT
    )

    /**
     * Fills o with the state of a note t seconds after key down. gateT is when the key goes up, or -1 while it is held.
     * This follows the same math as Voice, so the displays move with what you hear.
     */
    fun visual(pt: Patch, pitch: Int, vel: Int, t: Double, gateT: Double, o: Vis) {
        val g = if (gateT < 0.0) Double.MAX_VALUE else gateT
        val lvl = envLevel(pt.amp, t, g)
        val e2 = envLevel(pt.env2, t, g)
        val c1 = pt.lfo1.rate.toDouble() * t
        val c2 = pt.lfo2.rate.toDouble() * t
        val f1 = floor(c1)
        val f2 = floor(c2)
        val v1 = LfoMath.value(pt.lfo1.shape, c1 - f1, hashRand(pitch, f1.toLong(), 1))
        val v2 = LfoMath.value(pt.lfo2.shape, c2 - f2, hashRand(pitch, f2.toLong(), 2))
        val s = o.src
        s[0] = 0.0
        s[1] = e2
        s[2] = v1
        s[3] = v2
        s[4] = (vel / 127.0).coerceIn(0.0, 1.0)
        s[5] = ((pitch - 60) / 36.0).coerceIn(-1.0, 1.0)
        s[6] = lvl
        s[7] = hashRand(pitch, 0L, 3)
        val acc = o.acc
        java.util.Arrays.fill(acc, 0.0)
        for (m in pt.mods) {
            if (m.src == 0 || m.dst == 0 || m.amt == 0f) continue
            acc[m.dst] += s[m.src.coerceIn(0, 7)] * m.amt
        }
        o.on = true
        o.t = t
        o.gateT = gateT
        o.level = lvl
        o.env2 = e2
        o.lfo1 = v1
        o.lfo2 = v2
        o.lfo1Cyc = c1
        o.lfo2Cyc = c2
        o.aPos = (pt.oscA.pos + acc[D_APOS]).coerceIn(0.0, 1.0)
        o.bPos = (pt.oscB.pos + acc[D_BPOS]).coerceIn(0.0, 1.0)
        o.aWarp = (pt.oscA.warpAmt + acc[D_AWARP]).coerceIn(0.0, 1.0)
        o.bWarp = (pt.oscB.warpAmt + acc[D_BWARP]).coerceIn(0.0, 1.0)
        val oct = pt.envAmt * e2 + pt.keytrack * (pitch - 60) / 12.0 + acc[D_CUT] * 5.0
        o.cutoff = (pt.cutoff * 2.0.pow(oct)).coerceIn(20.0, min(18000.0, SR * 0.45))
        o.res = (pt.res + acc[D_RES] * 0.5).coerceIn(0.0, 1.0)
        o.drive = (pt.drive + acc[D_DRIVE] * 0.5).coerceIn(0.0, 1.0)
    }
}
