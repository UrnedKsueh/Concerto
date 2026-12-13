package com.concerto.app.stepseq

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

object Synth {
    class Rendered(val l: FloatArray, val r: FloatArray) {
        fun interleaved(): FloatArray {
            val o = FloatArray(l.size * 2)
            for (i in l.indices) { o[i * 2] = l[i]; o[i * 2 + 1] = r[i] }
            return o
        }
    }

    private class Svf {
        var low = 0.0
        var band = 0.0
        var high = 0.0
        fun run(x: Double, fc: Double, q: Double) {
            val f = 2.0 * sin(PI * fc / SR)
            low += f * band
            high = x - low - q * band
            band += f * high
        }
    }

    private fun fade(i: Int, n: Int): Double {
        val k = 400
        return if (i > n - k) (n - i).toDouble() / k else 1.0
    }

    private fun kick(r: Double): FloatArray {
        val n = (0.8 * SR).toInt()
        val o = FloatArray(n)
        var ph = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val f = (46.0 + 120.0 * exp(-t * 30.0)) * r
            ph += f / SR
            val env = exp(-t * 4.5)
            val click = if (t < 0.003) (1.0 - t / 0.003) * 0.35 else 0.0
            o[i] = (tanh(sin(2.0 * PI * ph) * 1.8 * env) * 0.9 * fade(i, n) + click).toFloat()
        }
        return o
    }

    private fun clap(r: Double): FloatArray {
        val n = (0.4 * SR).toInt()
        val o = FloatArray(n)
        val rnd = java.util.Random(7)
        val f = Svf()
        val fc = (1250.0 * r).coerceIn(200.0, 7000.0)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            f.run(rnd.nextDouble() * 2.0 - 1.0, fc, 0.9)
            var env = 0.0
            for (k in 0..2) if (t >= k * 0.011 && t < (k + 1) * 0.011) env = exp(-(t - k * 0.011) * 140.0)
            if (t >= 0.033) env = exp(-(t - 0.033) * 18.0)
            o[i] = (f.band * 1.6 * env * fade(i, n)).toFloat()
        }
        return o
    }

    private fun hat(r: Double): FloatArray {
        val n = (0.25 * SR).toInt()
        val o = FloatArray(n)
        val rnd = java.util.Random(11)
        val f = Svf()
        val fc = (7000.0 * r).coerceIn(1500.0, 7000.0)
        val fr = doubleArrayOf(205.3, 304.4, 369.6, 522.7, 540.0, 800.0)
        val ph = DoubleArray(6)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            var m = 0.0
            for (k in 0 until 6) {
                ph[k] = (ph[k] + fr[k] * 7.0 * r / SR) % 1.0
                m += if (ph[k] < 0.5) 1.0 else -1.0
            }
            f.run(rnd.nextDouble() * 2.0 - 1.0 + m * 0.15, fc, 1.2)
            o[i] = (f.high * 0.8 * exp(-t * 38.0) * fade(i, n)).toFloat()
        }
        return o
    }

    private fun snare(r: Double): FloatArray {
        val n = (0.4 * SR).toInt()
        val o = FloatArray(n)
        val rnd = java.util.Random(13)
        val f = Svf()
        val fc = (2200.0 * r).coerceIn(800.0, 7000.0)
        var ph = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            ph += (185.0 + 90.0 * exp(-t * 50.0)) * r / SR
            val tone = sin(2.0 * PI * ph) * exp(-t * 20.0) * 0.7
            f.run(rnd.nextDouble() * 2.0 - 1.0, fc, 0.8)
            val nz = f.high * exp(-t * 16.0) * 0.8
            o[i] = ((tone + nz) * fade(i, n)).toFloat()
        }
        return o
    }

    private fun drum(kind: Int, r: Double): FloatArray = when (kind) {
        KICK -> kick(r)
        CLAP -> clap(r)
        HAT -> hat(r)
        else -> snare(r)
    }

    fun render(p: Pattern, withTail: Boolean): Rendered {
        val stepSec = 60.0 / p.bpm / 4.0
        val main = (p.totalSteps() * stepSec * SR).toInt()
        val tail = if (withTail) SR else 0
        val n = main + tail
        val l = FloatArray(n)
        val r = FloatArray(n)
        val cache = HashMap<Int, FloatArray>()
        for (ch in p.channels) {
            if (ch.mute) continue
            val ang = (ch.pan.coerceIn(-1f, 1f) + 1.0) * PI / 4.0
            val gl = cos(ang) * 1.4142 * ch.vol
            val gr = sin(ang) * 1.4142 * ch.vol
            val smp = if (ch.kind == SAMPLE) (ch.uri?.let { SampleLib.get(it) } ?: continue) else null
            for (note in ch.notes) {
                val start = (note.step * stepSec * SR).toInt()
                val g = note.vel / 127.0
                if (smp != null) {
                    val m = min(smp.l.size, n - start)
                    for (i in 0 until m) {
                        l[start + i] += (smp.l[i] * g * gl).toFloat()
                        r[start + i] += (smp.r[i] * g * gr).toFloat()
                    }
                    continue
                }
                val buf = cache.getOrPut(ch.kind * 1000 + note.pitch) { drum(ch.kind, 2.0.pow((note.pitch - ROOT) / 12.0)) }
                val m = min(buf.size, n - start)
                for (i in 0 until m) {
                    l[start + i] += (buf[i] * g * gl).toFloat()
                    r[start + i] += (buf[i] * g * gr).toFloat()
                }
            }
        }
        var peak = 0f
        for (i in 0 until n) peak = max(peak, max(abs(l[i]), abs(r[i])))
        if (peak > 0.97f) {
            val g = 0.97f / peak
            for (i in 0 until n) { l[i] *= g; r[i] *= g }
        }
        return Rendered(l, r)
    }

    fun preview(ch: Channel, pitch: Int, vel: Int = 110): Rendered {
        if (ch.kind == SAMPLE) {
            val smp = ch.uri?.let { SampleLib.get(it) } ?: return Rendered(FloatArray(0), FloatArray(0))
            return clip(smp, ch.vol, ch.pan)
        }
        val c = Channel(ch.name, ch.kind, ch.vol, ch.pan, false, arrayListOf(Note(pitch, 0.0, 1.0, vel)), ch.uri)
        return render(Pattern(120, 1, arrayListOf(c)), true)
    }

    /** Short audition of a whole sample, at most 4 seconds. */
    fun clip(s: Rendered, vol: Float = 0.9f, pan: Float = 0f): Rendered {
        val n = min(s.l.size, 4 * SR)
        val ang = (pan.coerceIn(-1f, 1f) + 1.0) * PI / 4.0
        val gl = (cos(ang) * 1.4142 * vol).toFloat()
        val gr = (sin(ang) * 1.4142 * vol).toFloat()
        val l = FloatArray(n)
        val r = FloatArray(n)
        for (i in 0 until n) {
            val f = if (n < s.l.size && i > n - 800) (n - i) / 800f else 1f
            l[i] = s.l[i] * gl * f
            r[i] = s.r[i] * gr * f
        }
        return Rendered(l, r)
    }
}
