package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingTest {

    /** A recording of the clicks heard [delayMs] late, at level [amp], with a little steady noise on top. */
    private fun heard(delayMs: Double, amp: Float, noise: Float, seed: Long = 7): FloatArray {
        val rate = SR
        val b = LatencyTest.burst(rate)
        val rec = FloatArray(((LatencyTest.TIMES.last() + LatencyTest.SEARCH + 0.4) * rate).toInt())
        val rnd = java.util.Random(seed)
        for (i in rec.indices) rec[i] = (rnd.nextGaussian() * noise).toFloat()
        for (t in LatencyTest.TIMES) {
            val at = ((t + delayMs / 1000.0) * rate).toInt()
            for (i in b.indices) rec[at + i] += b[i] * amp
        }
        return rec
    }

    @Test
    fun testFindsTheDelay() {
        val r = LatencyTest.analyse(heard(37.5, 0.3f, 0.01f), SR, LatencyTest.TIMES, LatencyTest.burst())
        assertNotNull(r)
        assertEquals(37.5, r!!.ms, 0.2)
        assertEquals(5, r.used)
    }

    @Test
    fun testFindsAShortDelayAndALongOne() {
        val a = LatencyTest.analyse(heard(9.0, 0.3f, 0.01f), SR, LatencyTest.TIMES, LatencyTest.burst())
        val b = LatencyTest.analyse(heard(210.0, 0.3f, 0.01f), SR, LatencyTest.TIMES, LatencyTest.burst())
        assertEquals(9.0, a!!.ms, 0.2)
        assertEquals(210.0, b!!.ms, 0.2)
    }

    @Test
    fun testFindsQuietClicksInNoise() {
        val r = LatencyTest.analyse(heard(60.0, 0.05f, 0.015f), SR, LatencyTest.TIMES, LatencyTest.burst())
        assertNotNull(r)
        assertEquals(60.0, r!!.ms, 0.3)
    }

    @Test
    fun testGivesUpWhenThereAreNoClicks() {
        val r = LatencyTest.analyse(heard(40.0, 0f, 0.02f), SR, LatencyTest.TIMES, LatencyTest.burst())
        assertNull(r)
    }

    @Test
    fun testChunksKeepEverythingInOrder() {
        val c = FloatChunks(8)
        var next = 0f
        for (block in intArrayOf(3, 5, 7, 1, 20, 2)) {
            val src = FloatArray(block) { next++ }
            c.add(src, 0, block)
        }
        val out = c.toArray()
        assertEquals(38, out.size)
        assertTrue(out.indices.all { out[it] == it.toFloat() })
        c.clear()
        assertEquals(0, c.toArray().size)
    }

    @Test
    fun testChunksCanTakeAPartOfAnArray() {
        val c = FloatChunks(4)
        c.add(floatArrayOf(9f, 1f, 2f, 3f, 9f), 1, 3)
        assertEquals(listOf(1f, 2f, 3f), c.toArray().toList())
    }
}
