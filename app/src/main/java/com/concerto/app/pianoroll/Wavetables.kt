package com.concerto.app.pianoroll

import java.util.Arrays
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Built-in wavetables, made when first needed. Each table has FRAMES single cycle waves of N samples that
 * morph from the first to the last. They are built from harmonics, and every table also has band limited
 * copies (mips) with fewer harmonics so high notes do not alias.
 */
object Wavetables {
    const val N = 2048
    const val FRAMES = 31
    const val H = 512      // harmonics in the full copy
    const val MIPS = 9     // copy m keeps H shr m harmonics

    val NAMES = listOf(
        "Basic shapes", "Analog PWM", "Saw sweep", "Vowels", "Harmonic sweep",
        "FM sweep", "Organ", "Wavefold", "Digital chaos"
    )

    class Table(val mips: Array<FloatArray>)

    private val cache = arrayOfNulls<Table>(NAMES.size)

    @Synchronized
    fun get(idx: Int): Table {
        val i = idx.coerceIn(0, NAMES.size - 1)
        var t = cache[i]
        if (t == null) {
            t = build(i)
            cache[i] = t
        }
        return t
    }

    /** Which band limited copy is safe for a note of this frequency. */
    fun mipFor(freq: Double): Int {
        val need = 0.45 * SR / max(freq, 1.0)
        var m = 0
        while (m < MIPS - 1 && (H shr m) > need) m++
        return m
    }

    /** pos is 0 to 1 across the table, ph is the phase 0 to 1 inside one cycle. */
    fun sample(t: Table, mip: Int, pos: Double, ph: Double): Double {
        val buf = t.mips[mip]
        val fp = pos.coerceIn(0.0, 1.0) * (FRAMES - 1)
        var f0 = fp.toInt()
        if (f0 > FRAMES - 2) f0 = FRAMES - 2
        val fr = fp - f0
        val x = ph * N
        val xi = x.toInt()
        val i0 = xi and (N - 1)
        val i1 = (i0 + 1) and (N - 1)
        val fx = x - xi
        val b0 = f0 * N
        val b1 = b0 + N
        val a = buf[b0 + i0] + (buf[b0 + i1] - buf[b0 + i0]) * fx
        val b = buf[b1 + i0] + (buf[b1 + i1] - buf[b1 + i0]) * fx
        return a + (b - a) * fr
    }

    // ---- building ----

    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = 2.0 * PI / len * (if (inverse) 1.0 else -1.0)
            val wr = cos(ang)
            val wi = sin(ang)
            val half = len shr 1
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until half) {
                    val a = i + k
                    val b = a + half
                    val vr = re[b] * cr - im[b] * ci
                    val vi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - vr; im[b] = im[a] - vi
                    re[a] += vr; im[a] += vi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun taper(h: Int, maxH: Int): Double {
        val s = 0.75 * maxH
        if (h <= s) return 1.0
        val x = (h - s) / (maxH - s + 1e-9)
        return 0.5 * (1.0 + cos(PI * x.coerceIn(0.0, 1.0)))
    }

    private fun build(tbl: Int): Table {
        val mips = Array(MIPS) { FloatArray(FRAMES * N) }
        val sn = DoubleArray(H + 1)
        val cs = DoubleArray(H + 1)
        val re = DoubleArray(N)
        val im = DoubleArray(N)
        for (f in 0 until FRAMES) {
            val t = f / (FRAMES - 1.0)
            Arrays.fill(sn, 0.0)
            Arrays.fill(cs, 0.0)
            spectrum(tbl, t, sn, cs)
            var gain = 1.0
            for (m in 0 until MIPS) {
                val maxH = H shr m
                Arrays.fill(re, 0.0)
                Arrays.fill(im, 0.0)
                for (h in 1..maxH) {
                    val tp = taper(h, maxH)
                    re[h] = cs[h] * tp
                    im[h] = -sn[h] * tp
                }
                fft(re, im, true)
                if (m == 0) {
                    var pk = 1e-9
                    for (i in 0 until N) pk = max(pk, abs(re[i]))
                    gain = 0.95 / pk
                }
                val dst = mips[m]
                val base = f * N
                for (i in 0 until N) dst[base + i] = (re[i] * gain).toFloat()
            }
        }
        return Table(mips)
    }

    /** Takes one cycle in the time domain and stores its harmonics: wave = sum of sn sin(h x) + cs cos(h x). */
    private fun analyse(x: DoubleArray, sn: DoubleArray, cs: DoubleArray) {
        val re = x.copyOf()
        val im = DoubleArray(N)
        fft(re, im, false)
        for (h in 1..H) {
            cs[h] = 2.0 / N * re[h]
            sn[h] = -2.0 / N * im[h]
        }
    }

    private fun gauss(x: Double, c: Double, w: Double): Double {
        val z = (x - c) / w
        return exp(-0.5 * z * z)
    }

    private fun addShape(kind: Int, w: Double, sn: DoubleArray) {
        if (w <= 0.0) return
        for (h in 1..H) {
            val a = when (kind) {
                0 -> if (h == 1) 1.0 else 0.0
                1 -> if (h % 2 == 1) 8.0 / (PI * PI * h * h) * (if ((h / 2) % 2 == 0) 1.0 else -1.0) else 0.0
                2 -> 2.0 / (PI * h) * (if (h % 2 == 1) 1.0 else -1.0)
                else -> if (h % 2 == 1) 4.0 / (PI * h) else 0.0
            }
            sn[h] += w * a
        }
    }

    private val VOWELS = arrayOf(
        doubleArrayOf(800.0, 1150.0, 2900.0),   // a
        doubleArrayOf(400.0, 1600.0, 2700.0),   // e
        doubleArrayOf(270.0, 2300.0, 3000.0),   // i
        doubleArrayOf(450.0, 800.0, 2830.0),    // o
        doubleArrayOf(325.0, 700.0, 2530.0)     // u
    )
    private val ORGAN = intArrayOf(1, 2, 3, 4, 6, 8, 10, 12, 16)

    private fun spectrum(tbl: Int, t: Double, sn: DoubleArray, cs: DoubleArray) {
        when (tbl) {
            0 -> {
                // sine, triangle, saw and square, with the morph passing each one at a third of the table
                val s = t * 3.0
                val k = min(2, s.toInt())
                val fr = s - k
                addShape(k, 1.0 - fr, sn)
                addShape(k + 1, fr, sn)
            }
            1 -> {
                // a pulse wave whose width goes from 50% down to 5%
                val d = 0.5 - 0.45 * t
                for (h in 1..H) {
                    cs[h] = 2.0 * sin(2.0 * PI * h * d) / (PI * h)
                    sn[h] = 2.0 * (1.0 - cos(2.0 * PI * h * d)) / (PI * h)
                }
            }
            2 -> {
                // a saw that opens up like a resonant low pass sweep
                val hc = 1.5 * (400.0 / 1.5).pow(t)
                for (h in 1..H) {
                    val x = h / hc
                    val env = 1.0 / (1.0 + x * x * x * x) + 0.9 * gauss(h.toDouble(), hc, 0.3 * hc + 0.6)
                    sn[h] = (if (h % 2 == 1) 1.0 else -1.0) * 2.0 / (PI * h) * env
                }
            }
            3 -> {
                // a, e, i, o, u
                val v = t * 4.0
                val k = min(3, v.toInt())
                val fr = v - k
                val a = VOWELS[k]
                val b = VOWELS[k + 1]
                val f = DoubleArray(3) { (a[it] + (b[it] - a[it]) * fr) / 110.0 }
                for (h in 1..H) {
                    val hh = h.toDouble()
                    val body = gauss(hh, f[0], 0.14 * f[0] + 0.6) + 0.7 * gauss(hh, f[1], 0.14 * f[1] + 0.6) +
                        0.35 * gauss(hh, f[2], 0.14 * f[2] + 0.6)
                    sn[h] = body / hh.pow(0.9) + (if (h == 1) 0.4 else 0.0)
                }
            }
            4 -> {
                // one bright band of harmonics that travels up the spectrum
                val hc = 1.0 + t * 28.0
                val w = 0.5 + 0.12 * hc
                for (h in 1..H) {
                    val hh = h.toDouble()
                    sn[h] = hh.pow(-0.8) * (0.12 + 1.6 * gauss(hh, hc, w)) + (if (h == 1) 0.8 else 0.0)
                }
            }
            5 -> {
                // two operator FM, the modulation index grows along the table
                val idx = 7.0 * t
                val x = DoubleArray(N) { val th = 2.0 * PI * it / N; sin(th + idx * sin(2.0 * th)) }
                analyse(x, sn, cs)
            }
            6 -> {
                // drawbar organ that adds one more drawbar at a time
                for (k in ORGAN.indices) {
                    val w = if (k == 0) 1.0 else (t * 9.0 - k * 0.85 + 0.4).coerceIn(0.0, 1.0)
                    sn[ORGAN[k]] = w / (1.0 + 0.12 * k)
                }
            }
            7 -> {
                val g = 0.5 + 9.0 * t
                val x = DoubleArray(N) { sin(g * sin(2.0 * PI * it / N)) }
                analyse(x, sn, cs)
            }
            else -> {
                // random harmonics, eight different spectra that the table glides through
                val s = t * 7.0
                val k = min(6, s.toInt())
                val fr = s - k
                chaos(k, 1.0 - fr, sn, cs)
                chaos(k + 1, fr, sn, cs)
            }
        }
    }

    private fun chaos(k: Int, w: Double, sn: DoubleArray, cs: DoubleArray) {
        val rng = java.util.Random(777L + k * 31L)
        val roll = 1.4 - 0.1 * k
        for (h in 1..96) {
            val amp = (0.25 + rng.nextDouble()) / h.toDouble().pow(roll)
            val ph = rng.nextDouble() * 2.0 * PI
            if (w > 0.0) {
                sn[h] += w * amp * sin(ph)
                cs[h] += w * amp * cos(ph)
            }
        }
    }
}

/** Warps: they bend the phase before the table is read, or shape the sample after. a is Osc A's output for the modes that use it. */
object Warp {
    fun phase(mode: Int, amt: Double, p: Double, a: Double): Double = when (mode) {
        1 -> { val x = p * (1.0 + amt * 7.0); x - Math.floor(x) }
        2 -> p.pow(1.0 + amt * 3.0)
        3 -> 1.0 - (1.0 - p).pow(1.0 + amt * 3.0)
        4 -> { val d = 0.5 - 0.47 * amt; if (p < d) 0.5 * p / d else 0.5 + 0.5 * (p - d) / (1.0 - d) }
        5 -> { val mir = if (p < 0.5) p * 2.0 else 2.0 - p * 2.0; p + (mir - p) * amt }
        8 -> { val x = p + amt * a; x - Math.floor(x) }
        else -> p
    }

    fun post(mode: Int, amt: Double, y: Double, a: Double): Double = when (mode) {
        6 -> if (amt <= 0.0) y else sin(y * (1.0 + amt * 5.0) * PI * 0.5)
        7 -> { val st = 2.0.pow(8.0 - amt * 7.0); Math.round(y * st) / st }
        9 -> y * (1.0 - amt + amt * (a * 0.5 + 0.5))
        10 -> y * (1.0 - amt + amt * a)
        else -> y
    }
}

/** The LFO shapes, shared by the synth and the display. ph is 0 to 1, sh is the held random value. */
object LfoMath {
    fun value(shape: Int, ph: Double, sh: Double): Double = when (shape) {
        0 -> sin(2.0 * PI * ph)
        1 -> 1.0 - 4.0 * abs(ph - 0.5)
        2 -> 2.0 * ph - 1.0
        3 -> if (ph < 0.5) 1.0 else -1.0
        else -> sh
    }
}
