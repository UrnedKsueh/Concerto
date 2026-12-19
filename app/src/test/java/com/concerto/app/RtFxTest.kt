package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class RtFxTest {

    private fun tone(freq: Double, frames: Int): FloatArray {
        val b = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val v = (0.5 * sin(2 * PI * freq * i / SR)).toFloat()
            b[i * 2] = v
            b[i * 2 + 1] = v
        }
        return b
    }

    private fun rms(b: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += b[i * 2].toDouble() * b[i * 2]
        return sqrt(s / (to - from))
    }

    /** Runs the effect in blocks like the audio engine does. */
    private fun runBlocks(e: RtEffect, b: FloatArray) {
        val frames = b.size / 2
        var pos = 0
        while (pos < frames) {
            val m = min(1024, frames - pos)
            val blk = b.copyOfRange(pos * 2, (pos + m) * 2)
            e.run(blk, m, pos.toLong())
            System.arraycopy(blk, 0, b, pos * 2, m * 2)
            pos += m
        }
    }

    /** Level change in dB of a steady tone, measured on the second half so the start-up settles. */
    private fun gainDb(e: RtEffect, freq: Double): Double {
        val n = SR
        val b = tone(freq, n)
        val ref = rms(b, n / 2, n)
        e.reset()
        runBlocks(e, b)
        return 20 * log10(rms(b, n / 2, n) / ref)
    }

    @Test
    fun equalizerLowShelfBoostsBassOnly() {
        val e = RtFx.create(RtFx.EQ)!!
        e.set("lf", 100f)
        e.set("lg", 12f)
        assertEquals(12.0, gainDb(e, 30.0), 0.5)
        assertEquals(0.0, gainDb(e, 1000.0), 0.3)
    }

    @Test
    fun equalizerBellCutsAroundItsFrequency() {
        val e = RtFx.create(RtFx.EQ)!!
        e.set("m1f", 1000f)
        e.set("m1g", -9f)
        e.set("m1q", 2f)
        assertEquals(-9.0, gainDb(e, 1000.0), 0.3)
        assertEquals(0.0, gainDb(e, 100.0), 0.3)
    }

    @Test
    fun equalizerDefaultsPassSoundThrough() {
        assertEquals(0.0, gainDb(RtFx.create(RtFx.EQ)!!, 1234.0), 0.01)
    }

    @Test
    fun filterHighPassCutsBassAndKeepsTreble() {
        val e = RtFx.create(RtFx.FILT)!!
        e.set("hp", 1000f)
        assertTrue(gainDb(e, 100.0) < -30.0)
        assertEquals(-3.0, gainDb(e, 1000.0), 0.5)
        assertEquals(0.0, gainDb(e, 8000.0), 0.3)
    }

    @Test
    fun filterDefaultsAreOff() {
        assertEquals(0.0, gainDb(RtFx.create(RtFx.FILT)!!, 3000.0), 0.01)
    }

    @Test
    fun delayEchoArrivesAtTheSetTime() {
        val e = RtFx.create(RtFx.DELAY)!!
        e.set("time", 100f)
        e.set("mix", 100f)
        e.set("feedback", 50f)
        e.set("tone", 20000f)
        val n = SR
        val b = FloatArray(n * 2)
        b[0] = 1f
        b[1] = 1f
        e.reset()
        runBlocks(e, b)
        val t = (0.1 * SR).toInt()
        fun peak(centre: Int): Float {
            var best = 0f
            for (i in centre - 20..centre + 20) if (abs(b[i * 2]) > best) best = abs(b[i * 2])
            return best
        }
        assertTrue(peak(t) > 0.9f)
        assertEquals(0.5, peak(2 * t).toDouble(), 0.1)
        assertTrue(peak(3 * t) < peak(2 * t))
    }

    @Test
    fun gateQuietsLowLevelSoundAndPassesLoudSound() {
        val e = RtFx.create(RtFx.GATE)!!
        e.set("threshold", -30f)
        e.set("floor", -60f)
        e.set("hold", 20f)
        e.set("release", 50f)
        val len = SR * 2
        val b = FloatArray(len * 2)
        for (i in 0 until len) {
            val loud = i in SR / 2 until SR
            val v = ((if (loud) 0.3 else 0.004) * sin(2 * PI * 220 * i / SR)).toFloat()
            b[i * 2] = v
            b[i * 2 + 1] = v
        }
        val quietIn = rms(b, SR / 10, SR / 4)
        val loudIn = rms(b, SR * 6 / 10, SR * 9 / 10)
        e.reset()
        runBlocks(e, b)
        assertTrue(20 * log10(rms(b, SR / 10, SR / 4) / quietIn) < -50.0)
        assertEquals(0.0, 20 * log10(rms(b, SR * 6 / 10, SR * 9 / 10) / loudIn), 0.5)
    }

    @Test
    fun newEffectsKeepTheirValuesWhenSavedAndLoaded() {
        val list = ArrayList<RtEffect>()
        for (type in listOf(RtFx.EQ, RtFx.FILT, RtFx.GATE, RtFx.DELAY, RtFx.ANALYZER)) list.add(RtFx.create(type)!!)
        list[0].set("lg", 6f)
        list[1].set("hp", 300f)
        list[2].set("threshold", -20f)
        list[3].set("time", 500f)
        list[3].enabled = false
        list[4].set("smooth", 30f)
        list[0].set("spec", 0f)
        val back = RtFx.fromJson(RtFx.toJson(list))
        assertEquals(5, back.size)
        assertEquals(6f, back[0].get("lg"), 0.001f)
        assertEquals(300f, back[1].get("hp"), 0.001f)
        assertEquals(-20f, back[2].get("threshold"), 0.001f)
        assertEquals(500f, back[3].get("time"), 0.001f)
        assertEquals(false, back[3].enabled)
        assertEquals(30f, back[4].get("smooth"), 0.001f)
        assertEquals(0f, back[0].get("spec"), 0.001f)
        assertNotNull(back[2].copy())
    }
}
