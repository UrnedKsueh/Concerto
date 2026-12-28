package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FxCurvesTest {
    private val rate = 48000

    private fun at(id: String, vals: Map<String, Double>, f: Double): Double =
        FxCurves.response(id, { vals[it] ?: 0.0 }, doubleArrayOf(f), rate)!![0]

    private fun tr(id: String, vals: Map<String, Double>, x: Double): Double = FxCurves.transfer(id, { vals[it] ?: 0.0 }, x)!!

    @Test
    fun testBassBoostLiftsTheLowEndOnly() {
        val v = mapOf("bass" to 12.0, "treble" to 0.0, "vol" to 0.0)
        assertTrue(at("bass", v, 50.0) > 10.0)
        assertTrue(abs(at("bass", v, 1000.0)) < 1.5)
        assertEquals(-6.0, at("bass", mapOf("bass" to 0.0, "treble" to 0.0, "vol" to -6.0), 700.0), 0.01)
    }

    @Test
    fun testHighPassIsThreeDbDownAtItsFrequency() {
        for (r in 0..3) {
            val v = mapOf("f" to 1000.0, "r" to r.toDouble())
            assertEquals(-3.0, at("hp", v, 1000.0), 0.4)
            assertTrue(at("hp", v, 5000.0) > -1.0)
        }
        // A steeper roll-off cuts more below the frequency.
        assertTrue(at("hp", mapOf("f" to 1000.0, "r" to 3.0), 250.0) < at("hp", mapOf("f" to 1000.0, "r" to 0.0), 250.0) - 10.0)
    }

    @Test
    fun testLowPassCutsTheHighEnd() {
        val v = mapOf("f" to 2000.0, "r" to 1.0)
        assertEquals(-3.0, at("lp", v, 2000.0), 0.4)
        assertTrue(at("lp", v, 200.0) > -0.5)
        assertTrue(at("lp", v, 10000.0) < -30.0)
    }

    @Test
    fun testNotchDigsAHoleAtItsFrequency() {
        val v = mapOf("f" to 1000.0, "q" to 5.0)
        assertTrue(at("notch", v, 1000.0) < -30.0)
        assertTrue(at("notch", v, 100.0) > -0.5)
    }

    @Test
    fun testShelfGoesTheRightWay() {
        val low = mapOf("type" to 0.0, "f" to 200.0, "g" to 6.0)
        assertEquals(6.0, at("shelf", low, 30.0), 0.7)
        assertTrue(abs(at("shelf", low, 8000.0)) < 0.5)
        val high = mapOf("type" to 1.0, "f" to 4000.0, "g" to -6.0)
        assertEquals(-6.0, at("shelf", high, 18000.0), 1.0)
    }

    @Test
    fun testBandEffectsAreFlatOutsideTheBand() {
        val v = mapOf("lo" to 500.0, "hi" to 2000.0, "db" to 9.0)
        assertEquals(9.0, at("specamp", v, 1000.0), 0.01)
        assertEquals(0.0, at("specamp", v, 100.0), 0.01)
        assertEquals(0.0, at("specamp", v, 10000.0), 0.01)
        assertTrue(at("specdel", mapOf("lo" to 500.0, "hi" to 2000.0), 1000.0) < -50.0)
        // The centre form covers the same band.
        val c = mapOf("f" to 1000.0, "w" to 2.0, "db" to 9.0)
        assertEquals(9.0, at("specampc", c, 1000.0), 0.01)
    }

    @Test
    fun testToneCurveFollowsItsPoints() {
        val pts = doubleArrayOf(100.0, -6.0, 1000.0, 6.0, 10000.0, 0.0)
        assertEquals(-6.0, FxCurves.curveAt(pts, 20.0), 1e-9)
        assertEquals(6.0, FxCurves.curveAt(pts, 1000.0), 1e-9)
        assertEquals(0.0, FxCurves.curveAt(pts, 20000.0), 1e-9)
        // Halfway between 100 Hz and 1 kHz on a log scale is between the two gains.
        assertEquals(0.0, FxCurves.curveAt(pts, Math.sqrt(100.0 * 1000.0)), 1e-6)
    }

    @Test
    fun testCompressorBendsAboveItsThreshold() {
        val v = mapOf("th" to -20.0, "ratio" to 4.0, "knee" to 0.0, "mk" to 0.0)
        assertEquals(-40.0, tr("compressor", v, -40.0), 1e-9)
        assertEquals(-20.0, tr("compressor", v, -20.0), 1e-9)
        assertEquals(-15.0, tr("compressor", v, 0.0), 1e-9)
        // A soft knee eases into the bend, so it reads a little above the straight line near the threshold.
        val soft = mapOf("th" to -20.0, "ratio" to 4.0, "knee" to 10.0, "mk" to 0.0)
        assertTrue(tr("compressor", soft, -18.0) < -18.0)
        assertTrue(tr("compressor", soft, -18.0) > tr("compressor", v, -18.0) - 5.0)
    }

    @Test
    fun testLimitersNeverGoAboveTheCeiling() {
        assertEquals(-10.0, tr("limiter", mapOf("ceil" to -1.0, "mk" to 0.0), -10.0), 1e-9)
        assertEquals(-1.0, tr("limiter", mapOf("ceil" to -1.0, "mk" to 0.0), 0.0), 1e-9)
        assertEquals(-3.0, tr("hardlimit", mapOf("type" to 1.0, "ceil" to -3.0, "gain" to 6.0), -2.0), 1e-9)
        val clip = tr("hardlimit", mapOf("type" to 2.0, "ceil" to -3.0, "gain" to 0.0), 30.0)
        assertTrue(clip <= -2.99 && clip > -3.2)
    }

    @Test
    fun testGateLowersWhatIsUnderTheThreshold() {
        val v = mapOf("th" to -40.0, "red" to 30.0)
        assertEquals(-10.0, tr("gate", v, -10.0), 1e-9)
        assertEquals(-90.0, tr("gate", v, -60.0), 1e-9)
        assertEquals(-80.0, tr("gate", v, -50.0), 1e-9)
        // Right at the threshold the sound passes untouched.
        assertEquals(-40.0, tr("gate", v, -40.0), 1e-9)
    }

    @Test
    fun testFadeShapesStartAtZeroAndEndAtOne() {
        for (k in 0..3) {
            assertEquals(0.0, FxCurves.fadeShape(k, 0.0), 1e-9)
            assertEquals(1.0, FxCurves.fadeShape(k, 1.0), 1e-9)
        }
        assertTrue(FxCurves.fadeShape(1, 0.5) > 0.5)
        assertTrue(FxCurves.fadeShape(2, 0.5) < 0.5)
        assertEquals(0.5, FxCurves.fadeGain(0, 100.0, 0.0, 0.5), 1e-9)
        assertEquals(1.0, FxCurves.fadeGain(3, 100.0, 100.0, 0.3), 1e-9)
    }

    @Test
    fun testEchoesGetQuieterByTheDecay() {
        val l = FxCurves.echoLevels(50.0, 3, 0.0)
        assertEquals(listOf(1.0, 0.5, 0.25, 0.125), l.toList())
        assertEquals(0.5 * 0.5012, FxCurves.echoLevels(50.0, 1, -6.0)[1], 0.001)
    }

    @Test
    fun testTremoloWavesSwingBetweenTheirLimits() {
        assertEquals(1.0, FxCurves.tremoloGain(0, 100.0, 0.25), 1e-9)
        assertEquals(0.0, FxCurves.tremoloGain(0, 100.0, 0.75), 1e-9)
        assertEquals(1.0, FxCurves.tremoloGain(0, 0.0, 0.6), 1e-9)
        assertEquals(1.0, FxCurves.tremoloGain(1, 100.0, 0.5), 1e-9)
        assertEquals(0.0, FxCurves.tremoloGain(1, 100.0, 0.0), 1e-9)
        assertEquals(0.5, FxCurves.tremoloGain(2, 50.0, 0.75), 1e-9)
    }

    @Test
    fun testPitchAndGainRatios() {
        assertEquals(2.0, FxCurves.pitchRatio(12.0), 1e-9)
        assertEquals(0.5, FxCurves.pitchRatio(-12.0), 1e-9)
        assertEquals(2.0, FxCurves.gainRatio(6.0206), 1e-3)
    }

    @Test
    fun testEveryEffectBuildsItsWindowSettings() {
        for (def in FxDefs.ALL) {
            val fx = FormFx(def)
            assertEquals(def.name, def.params.size.toLong(), fx.defs.size.toLong())
            for (p in def.params) {
                val pd = fx.defs[fx.indexOf(p.key)]
                val ch = p.choices
                if (ch != null) assertEquals(def.name + " " + p.key, (ch.size - 1).toFloat(), pd.max, 0f)
                assertTrue(def.name + " " + p.key, pd.min <= pd.def && pd.def <= pd.max)
                // A log knob needs a start above zero.
                if (pd.log) assertTrue(pd.min > 0f)
            }
            // Reading a key that does not exist is safe.
            assertEquals(0.0, fx.v("no such key"), 0.0)
        }
    }

    @Test
    fun testPicturesAreOnlyForTheEffectsThatHaveOne() {
        assertEquals(FxCurves.FREQ, FxCurves.kindOf("bass"))
        assertEquals(FxCurves.DYN, FxCurves.kindOf("compressor"))
        assertEquals(FxCurves.NONE, FxCurves.kindOf("normalize"))
    }
}
