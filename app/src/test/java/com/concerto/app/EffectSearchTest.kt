package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Test

class EffectSearchTest {

    private fun entries(vararg names: String) = names.map { EffectEntry(it) { } }

    @Test
    fun testNamesThatStartWithTheTextComeFirst() {
        val all = entries("Bass and Treble", "Echo", "Reverb", "Delay and Reverb", "Reverse")
        assertEquals(listOf("Reverb", "Reverse", "Delay and Reverb"), filterEffects(all, "rev").map { it.name })
    }

    @Test
    fun testSearchIgnoresCaseAndSpaces() {
        val all = entries("Noise Gate", "Normalize")
        assertEquals(listOf("Noise Gate"), filterEffects(all, "  NOISE ").map { it.name })
    }

    @Test
    fun testEmptySearchKeepsEverything() {
        val all = entries("A", "B", "C")
        assertEquals(3, filterEffects(all, "").size)
    }

    @Test
    fun testNoMatchGivesNothing() {
        assertEquals(0, filterEffects(entries("Echo"), "zzz").size)
    }

    @Test
    fun testRecentListPutsTheNewestFirstWithoutRepeats() {
        var r = ""
        r = pushRecent(r, "Echo")
        r = pushRecent(r, "Reverb")
        r = pushRecent(r, "Echo")
        assertEquals("Echo|Reverb", r)
    }

    @Test
    fun testRecentListKeepsOnlySix() {
        var r = ""
        for (n in listOf("a", "b", "c", "d", "e", "f", "g", "h")) r = pushRecent(r, n)
        assertEquals("h|g|f|e|d|c", r)
    }
}
