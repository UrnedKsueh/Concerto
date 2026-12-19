package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenTest {

    @Test
    fun testKeypadLettersFollowKeypad() {
        assertEquals("26623786", Gen.keypadKeys("concerto"))
    }

    @Test
    fun testKeypadTimesFillTheDuration() {
        val (tone, gap) = Gen.keypadTimes(8, 30.0, 0.55)
        assertEquals(2185L, Math.round(tone))
        assertEquals(1788L, Math.round(gap))
        assertEquals(30000.0, 8 * tone + 7 * gap, 1.0)
    }

    @Test
    fun testKeypadLengthMatchesDuration() {
        assertEquals(SR * 3, Gen.keypad("123", 0.8, 3.0, 0.5).size)
    }

    @Test
    fun testToneWavesStayInRange() {
        for (kind in 0..3) {
            val d = Gen.tone(kind, 440.0, 0.8, 0.5)
            assertEquals(SR / 2, d.size)
            assertTrue(d.all { Math.abs(it) <= 0.85f })
        }
    }

    @Test
    fun testSweepAmplitudeFalls() {
        val d = Gen.sweep(0, 440.0, 1320.0, 0.8, 0.1, 2.0, false)
        var early = 0f
        var late = 0f
        for (i in 1000 until 5000) early = maxOf(early, Math.abs(d[i]))
        for (i in d.size - 5000 until d.size - 1000) late = maxOf(late, Math.abs(d[i]))
        assertTrue(early > late * 3)
    }

    @Test
    fun testPluckStaysFinite() {
        for (m in listOf(0.0, 36.0, 60.0, 96.0)) {
            assertFalse(Gen.pluck(m, 1.0, false, 0.5).any { it.isNaN() || Math.abs(it) > 1f })
        }
    }

    @Test
    fun testRhythmLengthFromBars() {
        assertEquals(SR * 32, Gen.rhythm(120.0, 4, 16, 30.0, 0.0, 0.0, 0.8).size)
        assertEquals(SR * 10, Gen.rhythm(120.0, 4, 0, 10.0, 0.5, 0.0, 0.8).size)
    }

    @Test
    fun testLayeredLastsAsLongAsDecay() {
        val d = Gen.layered(100.0, 2.0, 500.0, 400.0, 25.0, 0.8)
        assertEquals(SR * 2, d.size)
        assertFalse(d.any { it.isNaN() })
    }
}
