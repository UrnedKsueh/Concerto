package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SpectrumTest {

    private fun sine(bin: Int, amp: Float, n: Int = 8192) = FloatArray(n) { (amp * sin(2.0 * PI * bin * it / n)).toFloat() }

    @Test
    fun testFullScaleSineReadsZeroDb() {
        val m = SpectrumMath(8192)
        val out = FloatArray(m.bins)
        m.db(sine(186, 1f), out)
        assertEquals(0.0, out[186].toDouble(), 0.1)
        assertTrue(out[400] < -80f)
    }

    @Test
    fun testHalfScaleIsSixDbDown() {
        val m = SpectrumMath(8192)
        val out = FloatArray(m.bins)
        m.db(sine(500, 0.5f), out)
        assertEquals(-6.02, out[500].toDouble(), 0.1)
    }

    @Test
    fun testSilenceIsFarBelowTheFloor() {
        val m = SpectrumMath(8192)
        val out = FloatArray(m.bins)
        m.db(FloatArray(8192), out)
        assertTrue(out.all { it < -100f })
    }

    @Test
    fun testTapKeepsTheNewestSamplesInOrder() {
        val tap = SpectrumTap()
        tap.on = true
        for (block in 0 until 3) {
            val buf = FloatArray(200) { (block * 100 + it / 2).toFloat() }
            tap.push(buf, 100)
        }
        val out = FloatArray(5)
        tap.latest(out)
        assertEquals(listOf(295f, 296f, 297f, 298f, 299f), out.toList())
        assertEquals(300L, tap.written)
    }

    @Test
    fun testTapDoesNothingWhileOff() {
        val tap = SpectrumTap()
        tap.push(FloatArray(200) { 1f }, 100)
        assertEquals(0L, tap.written)
    }

    @Test
    fun testAnalyzerLeavesTheSoundAlone() {
        val e = RtFx.create(RtFx.ANALYZER)!!
        val b = FloatArray(400) { (it % 7) / 10f }
        val copy = b.copyOf()
        e.run(b, 200, 0L)
        assertTrue(b.contentEquals(copy))
    }

    @Test
    fun testTraceFindsTheToneAndSinksWhenSoundStops() {
        val e = RtFx.create(RtFx.ANALYZER) as AnalyzerFx
        e.tap.on = true
        val trace = SpectrumTrace(e.tap)
        trace.update(0f, false)
        val n = 12000
        val b = FloatArray(n * 2)
        for (i in 0 until n) {
            val v = (0.5 * sin(2.0 * PI * 1000.0 * i / SR)).toFloat()
            b[i * 2] = v
            b[i * 2 + 1] = v
        }
        e.run(b, n, 0L)
        trace.update(0f, false)
        // Half scale is -6 dB. A tone between two bins can read up to 1.5 dB lower.
        assertEquals(-6.0, trace.column(trace.avg, 990.0, 1010.0, 0f).toDouble(), 1.6)
        assertTrue(trace.column(trace.avg, 5000.0, 5200.0, 0f) < -70f)
        val before = trace.column(trace.avg, 990.0, 1010.0, 0f)
        trace.update(0f, false)
        assertTrue(trace.column(trace.avg, 990.0, 1010.0, 0f) < before)
    }

    @Test
    fun testEqualizerCurveMatchesTheFilters() {
        val e = RtFx.create(RtFx.EQ) as EqFx
        e.set("lf", 100f)
        e.set("lg", 12f)
        val c = e.responseCurve(doubleArrayOf(30.0, 1000.0))
        assertEquals(12.0, c[0], 0.5)
        assertEquals(0.0, c[1], 0.3)
        val e2 = RtFx.create(RtFx.EQ) as EqFx
        e2.set("m1f", 1000f)
        e2.set("m1g", -9f)
        e2.set("m1q", 2f)
        e2.set("out", -3f)
        val c2 = e2.responseCurve(doubleArrayOf(1000.0, 100.0))
        assertEquals(-12.0, c2[0], 0.3)
        assertEquals(-3.0, c2[1], 0.3)
    }

    @Test
    fun testFlatEqualizerCurveIsFlat() {
        val e = RtFx.create(RtFx.EQ) as EqFx
        val c = e.responseCurve(doubleArrayOf(20.0, 440.0, 20000.0))
        assertTrue(c.all { Math.abs(it) < 0.001 })
    }
}
