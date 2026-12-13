package com.concerto.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Sound generators for the Generate menu. Every function returns mono samples at the engine rate. */
object Gen {
    private fun frames(seconds: Double) = max(1, (seconds * SR).toInt())

    /** A short fade at both ends so a generated clip never starts or ends with a click. */
    private fun edge(d: FloatArray, ms: Double = 3.0) {
        val n = min(d.size / 2, (ms * SR / 1000.0).toInt())
        for (i in 0 until n) {
            val g = i.toFloat() / n
            d[i] *= g
            d[d.size - 1 - i] *= g
        }
    }

    fun silence(seconds: Double): FloatArray = FloatArray(frames(seconds))

    private fun blep(t: Double, dt: Double): Double = when {
        t < dt -> { val x = t / dt; x + x - x * x - 1.0 }
        t > 1.0 - dt -> { val x = (t - 1.0) / dt; x * x + x + x + 1.0 }
        else -> 0.0
    }

    /** kind: 0 sine, 1 square, 2 sawtooth, 3 square without aliasing. t is the phase from 0 to 1 and dt the phase step. */
    private fun osc(kind: Int, t: Double, dt: Double): Double = when (kind) {
        1 -> if (t < 0.5) 1.0 else -1.0
        2 -> 2.0 * t - 1.0
        3 -> (if (t < 0.5) 1.0 else -1.0) + blep(t, dt) - blep((t + 0.5) % 1.0, dt)
        else -> sin(2 * PI * t)
    }

    /** A sweep from startHz to endHz while the level moves from startAmp to endAmp. Logarithmic sweeps need both ends above zero. */
    fun sweep(kind: Int, startHz: Double, endHz: Double, startAmp: Double, endAmp: Double, seconds: Double, log: Boolean): FloatArray {
        val n = frames(seconds)
        val d = FloatArray(n)
        val f0 = max(1.0, startHz)
        val f1 = max(1.0, endHz)
        val top = SR * 0.49
        var t = 0.0
        for (i in 0 until n) {
            val u = i.toDouble() / n
            val f = (if (log) f0 * (f1 / f0).pow(u) else f0 + (f1 - f0) * u).coerceIn(1.0, top)
            val dt = f / SR
            val a = startAmp + (endAmp - startAmp) * u
            d[i] = (osc(kind, t, dt) * a).toFloat()
            t += dt
            if (t >= 1.0) t -= 1.0
        }
        edge(d)
        return d
    }

    fun tone(kind: Int, hz: Double, amp: Double, seconds: Double): FloatArray = sweep(kind, hz, hz, amp, amp, seconds, false)

    private val KEYPAD_ROWS = doubleArrayOf(697.0, 770.0, 852.0, 941.0)
    private val KEYPAD_COLS = doubleArrayOf(1209.0, 1336.0, 1477.0, 1633.0)
    private const val KEYPAD_KEYS = "123A456B789C*0#D"
    private const val KEYPAD_LETTERS = "22233344455566677778889999"

    /** The keys a typed sequence plays. Lower case letters follow the phone keypad, A to D are the extra keys. Other characters are skipped. */
    fun keypadKeys(text: String): String {
        val sb = StringBuilder()
        for (c in text) {
            when {
                c in 'a'..'z' -> sb.append(KEYPAD_LETTERS[c - 'a'])
                c in '0'..'9' || c == '*' || c == '#' || c in 'A'..'D' -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Tone and silence length in milliseconds when [count] tones fill [seconds] with the given duty cycle (0 to 1). */
    fun keypadTimes(count: Int, seconds: Double, duty: Double): Pair<Double, Double> {
        if (count <= 0) return 0.0 to 0.0
        val du = duty.coerceIn(0.01, 0.99)
        val slot = seconds * 1000.0 / (count * du + (count - 1) * (1.0 - du))
        return slot * du to slot * (1.0 - du)
    }

    fun keypad(text: String, amp: Double, seconds: Double, duty: Double): FloatArray {
        val keys = keypadKeys(text)
        if (keys.isEmpty()) return FloatArray(0)
        val (toneMs, gapMs) = keypadTimes(keys.length, seconds, duty)
        val tone = max(2, (toneMs * SR / 1000.0).toInt())
        val total = frames(seconds)
        val out = FloatArray(total)
        for (idx in keys.indices) {
            val k = KEYPAD_KEYS.indexOf(keys[idx])
            val fr = KEYPAD_ROWS[k / 4]
            val fc = KEYPAD_COLS[k % 4]
            val seg = FloatArray(tone) { i ->
                val t = i.toDouble() / SR
                (amp * 0.5 * (sin(2 * PI * fr * t) + sin(2 * PI * fc * t))).toFloat()
            }
            edge(seg, 2.0)
            val start = (idx * (toneMs + gapMs) * SR / 1000.0).toInt()
            for (i in 0 until tone) {
                if (start + i >= total) break
                out[start + i] = seg[i]
            }
        }
        return out
    }

    /** kind: 0 white, 1 pink, 2 brownian. */
    fun noise(kind: Int, amp: Double, seconds: Double): FloatArray {
        val n = frames(seconds)
        val d = FloatArray(n)
        val rnd = java.util.Random()
        when (kind) {
            0 -> for (i in 0 until n) d[i] = ((rnd.nextDouble() * 2 - 1) * amp).toFloat()
            1 -> {
                // Paul Kellet's refined pink filter.
                var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
                for (i in 0 until n) {
                    val w = rnd.nextDouble() * 2 - 1
                    b0 = 0.99886 * b0 + w * 0.0555179
                    b1 = 0.99332 * b1 + w * 0.0750759
                    b2 = 0.96900 * b2 + w * 0.1538520
                    b3 = 0.86650 * b3 + w * 0.3104856
                    b4 = 0.55000 * b4 + w * 0.5329522
                    b5 = -0.7616 * b5 - w * 0.0168980
                    val p = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
                    b6 = w * 0.115926
                    d[i] = (p * 0.11 * amp).toFloat()
                }
            }
            else -> {
                var last = 0.0
                for (i in 0 until n) {
                    val w = rnd.nextDouble() * 2 - 1
                    last = (last + 0.02 * w) / 1.02
                    d[i] = (last * 3.5 * amp).toFloat()
                }
            }
        }
        for (i in 0 until n) d[i] = d[i].coerceIn(-1f, 1f)
        edge(d)
        return d
    }

    /** Karplus-Strong plucked string. pitch is a MIDI note number. fade 0 keeps the tail, higher values die away faster. */
    fun pluck(midi: Double, seconds: Double, fadeOut: Boolean, decay: Double): FloatArray {
        val n = frames(seconds)
        val hz = 440.0 * 2.0.pow((midi - 69.0) / 12.0)
        val len = max(2, (SR / hz - 0.5).roundToInt())
        val line = FloatArray(len)
        val rnd = java.util.Random(7)
        for (i in 0 until len) line[i] = (rnd.nextDouble() * 2 - 1).toFloat()
        val damp = (0.5 * (0.998 - 0.01 * decay.coerceIn(0.0, 1.0))).toFloat()
        val d = FloatArray(n)
        var p = 0
        for (i in 0 until n) {
            val a = line[p]
            val b = line[(p + 1) % len]
            val v = damp * (a + b)
            d[i] = a
            line[p] = v
            p = (p + 1) % len
        }
        var peak = 0f
        for (v in d) peak = max(peak, abs(v))
        if (peak > 0f) for (i in d.indices) d[i] = d[i] / peak * 0.8f
        if (fadeOut) for (i in 0 until n) d[i] *= 1f - i.toFloat() / n
        edge(d)
        return d
    }

    /** A click track. A high click on beat one of each bar and a lower one on the others. Set bars to 0 to use [seconds] instead. */
    fun rhythm(bpm: Double, beatsPerBar: Int, bars: Int, seconds: Double, swing: Double, offset: Double, amp: Double): FloatArray {
        val spb = 60.0 * SR / bpm
        val off = (offset * SR).toInt()
        val beats: Int
        val total: Int
        if (bars > 0) {
            beats = beatsPerBar * bars
            total = max(1, off + (spb * beats).toInt())
        } else {
            total = frames(seconds)
            beats = max(0, ((total - off) / spb).toInt() + 1)
        }
        val d = FloatArray(total)
        val len = (0.04 * SR).toInt()
        for (k in 0 until beats) {
            val shift = if (k % 2 == 1) swing * spb / 3.0 else 0.0
            val start = off + (k * spb + shift).toInt()
            val freq = if (k % beatsPerBar == 0) 1500.0 else 1000.0
            for (t in 0 until len) {
                val i = start + t
                if (i < 0) continue
                if (i >= d.size) break
                val env = 1.0 - t.toDouble() / len
                d[i] += (sin(2 * PI * freq * t / SR) * env * env * amp).toFloat()
            }
        }
        return d
    }

    /** A layered drum. A decaying cluster of sine partials with a quick pitch drop, mixed with a band of noise. The clip lasts as long as the decay. */
    fun layered(freq: Double, decay: Double, noiseHz: Double, noiseWidth: Double, noisePercent: Double, amp: Double): FloatArray {
        val n = frames(decay)
        val body = FloatArray(n)
        val hiss = FloatArray(n)
        val ratios = doubleArrayOf(1.0, 1.6, 2.2, 2.9)
        val gains = doubleArrayOf(1.0, 0.5, 0.35, 0.2)
        val ph = DoubleArray(ratios.size)
        val rnd = java.util.Random(3)
        val k = 6.9 / decay
        val cf = noiseHz.coerceIn(20.0, SR * 0.45)
        val bw = noiseWidth.coerceIn(1.0, SR * 0.4)
        val r = exp(-PI * bw / SR)
        val c1 = 2 * r * kotlin.math.cos(2 * PI * cf / SR)
        val c2 = -r * r
        var y1 = 0.0
        var y2 = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val env = exp(-k * t)
            val drop = 1.0 + 1.2 * exp(-t * 40.0)
            var v = 0.0
            for (j in ratios.indices) {
                ph[j] += 2 * PI * min(freq * ratios[j] * drop, SR * 0.45) / SR
                v += sin(ph[j]) * gains[j] * exp(-t * k * 0.3 * j)
            }
            body[i] = (v * env).toFloat()
            val w = rnd.nextDouble() * 2 - 1
            val y = (1 - r) * w + c1 * y1 + c2 * y2
            y2 = y1
            y1 = y
            hiss[i] = (y * env).toFloat()
        }
        fun norm(a: FloatArray) {
            var pk = 0f
            for (v in a) pk = max(pk, abs(v))
            if (pk > 0f) for (i in a.indices) a[i] /= pk
        }
        norm(body)
        norm(hiss)
        val mix = (noisePercent / 100.0).coerceIn(0.0, 1.0).toFloat()
        val d = FloatArray(n) { body[it] * (1f - mix) + hiss[it] * mix }
        norm(d)
        for (i in d.indices) d[i] *= amp.toFloat()
        edge(d, 1.0)
        return d
    }
}

/** Measurements of the mixed project, used by the Analyze menu. */
object Analyze {
    private const val BLOCK = 8192
    const val HOP = 512

    class Levels(val rmsL: Double, val rmsR: Double, val peakL: Double, val peakR: Double, val seconds: Double)

    fun db(x: Double): String = if (x <= 1e-9) "-inf dB" else String.format(java.util.Locale.US, "%.2f dB", 20 * kotlin.math.log10(x))

    /** RMS and peak per channel of the mix between two times, as playback and Export would hear it. */
    fun levels(project: Project, from: Double, to: Double): Levels {
        val a = (from * SR).toLong().coerceAtLeast(0L)
        val b = (to * SR).toLong().coerceAtLeast(a)
        var sumL = 0.0; var sumR = 0.0; var pkL = 0.0; var pkR = 0.0
        val buf = FloatArray(BLOCK * 2)
        var pos = a
        while (pos < b) {
            val n = min(BLOCK.toLong(), b - pos).toInt()
            java.util.Arrays.fill(buf, 0f)
            mixInto(project, buf, pos)
            for (i in 0 until n) {
                val l = buf[i * 2].toDouble()
                val r = buf[i * 2 + 1].toDouble()
                sumL += l * l; sumR += r * r
                pkL = max(pkL, abs(l)); pkR = max(pkR, abs(r))
            }
            pos += n
        }
        val cnt = max(1L, b - a).toDouble()
        return Levels(sqrt(sumL / cnt), sqrt(sumR / cnt), pkL, pkR, (b - a).toDouble() / SR)
    }

    /** Loudness per HOP frames of the mix, mono. */
    fun envelope(project: Project, from: Double, to: Double): FloatArray {
        val a = (from * SR).toLong().coerceAtLeast(0L)
        val b = (to * SR).toLong().coerceAtLeast(a)
        val hops = ((b - a) / HOP).toInt()
        val env = FloatArray(max(0, hops))
        val buf = FloatArray(BLOCK * 2)
        var pos = a
        var h = 0
        while (h < hops) {
            java.util.Arrays.fill(buf, 0f)
            mixInto(project, buf, pos)
            var i = 0
            while (i + HOP <= BLOCK && h < hops) {
                var s = 0.0
                for (k in 0 until HOP) {
                    val m = (buf[(i + k) * 2] + buf[(i + k) * 2 + 1]) * 0.5
                    s += m * m
                }
                env[h++] = sqrt(s / HOP).toFloat()
                i += HOP
            }
            pos += BLOCK
        }
        return env
    }

    /** Loudness per HOP samples of a single buffer. */
    fun envelopeOf(pcm: FloatArray): FloatArray {
        val hops = pcm.size / HOP
        return FloatArray(hops) { h ->
            var sum = 0.0
            for (k in 0 until HOP) { val v = pcm[h * HOP + k].toDouble(); sum += v * v }
            sqrt(sum / HOP).toFloat()
        }
    }

    class Tempo(val bpm: Double, val firstBeat: Double, val confidence: Double)

    /** Estimates the tempo from loudness jumps. Returns null when the audio is too short or too even. */
    fun tempo(env: FloatArray, from: Double): Tempo? {
        if (env.size < 200) return null
        val fps = SR.toDouble() / HOP
        val flux = FloatArray(env.size)
        for (i in 1 until env.size) flux[i] = max(0f, env[i] - env[i - 1])
        var mean = 0.0
        for (v in flux) mean += v
        mean /= flux.size
        for (i in flux.indices) flux[i] = (flux[i] - mean).toFloat()
        fun score(lag: Double): Double {
            var s = 0.0
            val l = lag.toInt()
            val fr = lag - l
            for (i in 0 until flux.size - l - 1) {
                val x = flux[i].toDouble()
                s += x * (flux[i + l] * (1 - fr) + flux[i + l + 1] * fr)
            }
            return s / (flux.size - l)
        }
        var best = 0.0
        var bestScore = -1e30
        var total = 0.0
        var count = 0
        var bpm = 60.0
        while (bpm <= 200.0) {
            val lag = 60.0 / bpm * fps
            var s = score(lag) + 0.5 * score(lag * 2) + 0.25 * score(lag * 4)
            // A tempo near 120 is the most common, so nudge close calls toward it.
            s *= 1.0 - 0.15 * abs(ln(bpm / 120.0))
            total += abs(s); count++
            if (s > bestScore) { bestScore = s; best = bpm }
            bpm += 0.5
        }
        if (bestScore <= 0.0) return null
        val lag = 60.0 / best * fps
        val period = max(1, lag.toInt())
        var bestPhase = 0
        var bestSum = -1.0
        for (ph in 0 until period) {
            var s = 0.0
            var i = ph
            while (i < flux.size) { s += max(0f, flux[i]); i += period }
            if (s > bestSum) { bestSum = s; bestPhase = ph }
        }
        val conf = bestScore / (total / max(1, count))
        return Tempo(best, from + bestPhase / fps, conf)
    }
}
