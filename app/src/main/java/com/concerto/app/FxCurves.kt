package com.concerto.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * The pictures shown in the effect windows are worked out here, away from the screen so they can be tested.
 * They show what an effect will do to the sound with the settings as they are, and they move as a knob moves.
 */
object FxCurves {
    // What kind of picture an effect gets.
    const val NONE = 0
    /** Level against frequency, for EQ and filters. */
    const val FREQ = 1
    /** Output level against input level, for compressors, limiters and gates. */
    const val DYN = 2
    /** Gain over the length of a fade. */
    const val FADE = 3
    /** A row of echoes getting quieter. */
    const val ECHO = 4
    /** The fade-away of a reverb. */
    const val DECAY = 5
    /** The wave of a tremolo. */
    const val LFO = 6
    /** A big number, for effects that change one thing by an amount. */
    const val READOUT = 7

    const val PARAM = 8

    fun kindOf(id: String): Int = when (id) {
        "bandeq", "glide", "pop", "nr", "peakrebuild", "vocoder", "shorten" -> PARAM
        "bass", "specamp", "specampc", "specdel", "specdelc", "hp", "lp", "notch", "shelf", "tonecurve" -> FREQ
        "compressor", "limiter", "hardlimit", "gate" -> DYN
        "shapedfade" -> FADE
        "delay" -> ECHO
        "reverb" -> DECAY
        "tremolo" -> LFO
        "amplify", "matchloudness", "pitch", "deepstretch" -> READOUT
        else -> NONE
    }

    // ---------- filters ----------

    /** One filter section, built from the textbook (RBJ audio cookbook) formulas. */
    class Bq(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        private val nb0 = b0 / a0
        private val nb1 = b1 / a0
        private val nb2 = b2 / a0
        private val na1 = a1 / a0
        private val na2 = a2 / a0

        /** The size of the response at [f] Hz, in dB. */
        fun db(f: Double, rate: Int): Double {
            val w = 2.0 * PI * f / rate
            val c1 = cos(w)
            val s1 = sin(w)
            val c2 = cos(2 * w)
            val s2 = sin(2 * w)
            val nr = nb0 + nb1 * c1 + nb2 * c2
            val ni = -(nb1 * s1 + nb2 * s2)
            val dr = 1 + na1 * c1 + na2 * c2
            val di = -(na1 * s1 + na2 * s2)
            return 10.0 * log10((nr * nr + ni * ni) / (dr * dr + di * di) + 1e-30)
        }
    }

    private fun w0(rate: Int, f0: Double) = 2.0 * PI * min(max(f0, 1.0), rate * 0.45) / rate

    fun peak(rate: Int, f0: Double, gainDb: Double, q: Double): Bq {
        val a = 10.0.pow(gainDb / 40.0)
        val w = w0(rate, f0)
        val alpha = sin(w) / (2.0 * q)
        val cw = cos(w)
        return Bq(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
    }

    fun shelf(rate: Int, low: Boolean, f0: Double, gainDb: Double): Bq {
        val a = 10.0.pow(gainDb / 40.0)
        val w = w0(rate, f0)
        val cw = cos(w)
        val alpha = sin(w) / 2.0 * sqrt(2.0)
        val beta = 2.0 * sqrt(a) * alpha
        return if (low) {
            Bq(
                a * ((a + 1) - (a - 1) * cw + beta), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - beta),
                (a + 1) + (a - 1) * cw + beta, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - beta
            )
        } else {
            Bq(
                a * ((a + 1) + (a - 1) * cw + beta), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - beta),
                (a + 1) - (a - 1) * cw + beta, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - beta
            )
        }
    }

    fun lowPass(rate: Int, f0: Double, q: Double): Bq {
        val w = w0(rate, f0)
        val cw = cos(w)
        val alpha = sin(w) / (2.0 * q)
        return Bq((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
    }

    fun highPass(rate: Int, f0: Double, q: Double): Bq {
        val w = w0(rate, f0)
        val cw = cos(w)
        val alpha = sin(w) / (2.0 * q)
        return Bq((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
    }

    fun notch(rate: Int, f0: Double, q: Double): Bq {
        val w = w0(rate, f0)
        val cw = cos(w)
        val alpha = sin(w) / (2.0 * q)
        return Bq(1.0, -2 * cw, 1.0, 1 + alpha, -2 * cw, 1 - alpha)
    }

    /** A Butterworth filter of order 2 * (rolloff + 1), as a chain of sections. A rolloff of 0 is 12 dB per octave, 1 is 24, and so on. */
    fun butter(rate: Int, low: Boolean, f0: Double, rolloff: Int): List<Bq> {
        val order = 2 * (rolloff.coerceIn(0, 3) + 1)
        return (1..order / 2).map { k ->
            val q = 1.0 / (2.0 * cos(PI * (2 * k - 1) / (2.0 * order)))
            if (low) lowPass(rate, f0, q) else highPass(rate, f0, q)
        }
    }

    /** A smooth step from 0 to 1 around [edge] Hz, about [octaves] wide. Used to draw band edges. */
    private fun edge(f: Double, edge: Double, octaves: Double = 0.12): Double {
        val x = (ln(max(f, 1.0) / edge) / ln(2.0) / octaves).coerceIn(-1.0, 1.0)
        val t = (x + 1.0) / 2.0
        return t * t * (3.0 - 2.0 * t)
    }

    /** Level in dB at [f] of a tone curve given as pairs of frequency and gain. It holds the end values flat outside the points. */
    fun curveAt(points: DoubleArray, f: Double): Double {
        val n = points.size / 2
        if (n == 0) return 0.0
        if (f <= points[0]) return points[1]
        if (f >= points[(n - 1) * 2]) return points[(n - 1) * 2 + 1]
        for (i in 0 until n - 1) {
            val f0 = points[i * 2]
            val f1 = points[(i + 1) * 2]
            if (f in f0..f1) {
                val t = ln(f / f0) / ln(f1 / f0)
                return points[i * 2 + 1] + (points[(i + 1) * 2 + 1] - points[i * 2 + 1]) * t
            }
        }
        return 0.0
    }

    /**
     * The level in dB at each of [freqs] for the frequency effect [id], or null when the effect has no frequency picture.
     * [p] reads a setting by its key.
     */
    fun response(id: String, p: (String) -> Double, freqs: DoubleArray, rate: Int): DoubleArray? {
        fun sum(parts: List<Bq>, f: Double) = parts.sumOf { it.db(f, rate) }
        return when (id) {
            "bass" -> {
                val lo = shelf(rate, true, 250.0, p("bass"))
                val hi = shelf(rate, false, 4000.0, p("treble"))
                DoubleArray(freqs.size) { lo.db(freqs[it], rate) + hi.db(freqs[it], rate) + p("vol") }
            }
            "specamp", "specdel", "specampc", "specdelc" -> {
                val centre = id.endsWith("c")
                val lo = if (centre) p("f") / 2.0.pow(p("w") / 2.0) else p("lo")
                val hi = if (centre) p("f") * 2.0.pow(p("w") / 2.0) else p("hi")
                val gain = if (id.startsWith("specdel")) -60.0 else p("db")
                DoubleArray(freqs.size) { gain * (edge(freqs[it], min(lo, hi)) - edge(freqs[it], max(lo, hi))) }
            }
            "hp", "lp" -> {
                val parts = butter(rate, id == "lp", p("f"), p("r").toInt())
                DoubleArray(freqs.size) { sum(parts, freqs[it]) }
            }
            "notch" -> {
                val n = notch(rate, p("f"), p("q"))
                DoubleArray(freqs.size) { n.db(freqs[it], rate) }
            }
            "shelf" -> {
                val s = shelf(rate, p("type").toInt() == 0, p("f"), p("g"))
                DoubleArray(freqs.size) { s.db(freqs[it], rate) }
            }
            "tonecurve" -> {
                val pts = Dsp.CURVES.getOrNull(p("preset").toInt())?.second ?: DoubleArray(0)
                DoubleArray(freqs.size) { curveAt(pts, freqs[it]) }
            }
            else -> null
        }
    }

    // ---------- dynamics ----------

    private fun lin(db: Double) = 10.0.pow(db / 20.0)
    private fun toDb(x: Double) = 20.0 * log10(max(x, 1e-9))

    /** The output level in dB for an input level of [x] dB, for the dynamics effect [id], or null for other effects. */
    fun transfer(id: String, p: (String) -> Double, x: Double): Double? = when (id) {
        "compressor" -> {
            val th = p("th")
            val ratio = p("ratio")
            val knee = p("knee")
            val over = x - th
            val y = when {
                2 * over < -knee -> x
                knee > 0.0 && 2 * abs(over) <= knee -> x + (1.0 / ratio - 1.0) * (over + knee / 2.0).pow(2) / (2.0 * knee)
                else -> th + over / ratio
            }
            y + p("mk")
        }
        "limiter" -> min(x + p("mk"), p("ceil"))
        "hardlimit" -> {
            val c = p("ceil")
            val g = x + p("gain")
            when (p("type").toInt()) {
                2 -> toDb(lin(c) * tanh(lin(g) / lin(c)))
                else -> min(g, c)
            }
        }
        "gate" -> if (x >= p("th")) x else x - p("red")
        else -> null
    }

    // ---------- time shapes ----------

    /** The shape of a fade, from 0 to 1, for position [t] from 0 to 1. The kinds are linear, logarithmic, exponential and S-curve. */
    fun fadeShape(kind: Int, t: Double): Double = when (kind) {
        1 -> ln(1.0 + 9.0 * t) / ln(10.0)
        2 -> (10.0.pow(t) - 1.0) / 9.0
        3 -> t * t * (3.0 - 2.0 * t)
        else -> t
    }

    /** The gain at position [t] of a shaped fade that goes from [aPct] to [bPct] percent. */
    fun fadeGain(kind: Int, aPct: Double, bPct: Double, t: Double): Double {
        val a = aPct / 100.0
        val b = bPct / 100.0
        return a + (b - a) * fadeShape(kind, t)
    }

    /** The loudness of each echo as a plain number, with the original at index 0. Echo k is the decay to the power k, times the echo level. */
    fun echoLevels(decayPct: Double, echoes: Int, wetDb: Double): DoubleArray {
        val wet = lin(wetDb)
        return DoubleArray(echoes + 1) { k -> if (k == 0) 1.0 else (decayPct / 100.0).pow(k.toDouble()) * wet }
    }

    /** The tremolo gain, from 0 to 1, at [phase] cycles. [wave] is 0 sine, 1 triangle, 2 square. */
    fun tremoloGain(wave: Int, depthPct: Double, phase: Double): Double {
        val depth = (depthPct / 100.0).coerceIn(0.0, 1.0)
        val ph = ((phase % 1.0) + 1.0) % 1.0
        val lfo = when (wave) {
            1 -> 1.0 - 4.0 * abs(ph - 0.5)
            2 -> if (ph < 0.5) 1.0 else -1.0
            else -> sin(2.0 * PI * ph)
        }
        return 1.0 - depth / 2.0 + depth / 2.0 * lfo
    }

    /** The pitch change as a speed ratio. Plus 12 semitones is twice as fast. */
    fun pitchRatio(semitones: Double): Double = 2.0.pow(semitones / 12.0)

    /** How much louder a gain of [db] is, as a plain multiplier. */
    fun gainRatio(db: Double): Double = lin(db)

}
