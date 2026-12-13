package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeFmtTest {

    @Test
    fun testFormatSeconds() {
        val result = TimeFmt.format(0, 125.0, 120.0)
        assertEquals("000125 s", result)
    }

    @Test
    fun testFormatHms() {
        val result = TimeFmt.format(2, 3665.0, 120.0)
        assertEquals("01h01m05s", result)
    }

    @Test
    fun testFormatBarsAndBeats() {
        val result = TimeFmt.format(17, 0.0, 120.0, 4)
        assertEquals("001 bar 01 beat", result)
    }

    @Test
    fun testFormatSamples() {
        val result = TimeFmt.format(7, 1.0, 120.0)
        assertEquals("00044100 samples", result)
    }

    @Test
    fun testNamesNotEmpty() {
        assertTrue(TimeFmt.NAMES.isNotEmpty())
        assertEquals(19, TimeFmt.NAMES.size)
    }
}
