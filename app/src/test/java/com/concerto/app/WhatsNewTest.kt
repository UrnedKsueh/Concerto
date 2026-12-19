package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {

    @Test
    fun testReleasesAreNewestFirstWithUniqueCodes() {
        val codes = WhatsNew.RELEASES.map { it.code }
        assertEquals(codes.sortedDescending(), codes)
        assertEquals(codes.size, codes.toSet().size)
        assertTrue(WhatsNew.RELEASES.all { it.items.isNotEmpty() })
    }

    @Test
    fun testSomeoneUpdatingSeesOnlyWhatIsNew() {
        val newest = WhatsNew.RELEASES.first()
        val older = WhatsNew.RELEASES[1]
        assertEquals(listOf(newest.name), WhatsNew.since(older.code).map { it.name })
    }

    @Test
    fun testUnknownVersionGetsTheNewestReleaseOnly() {
        assertEquals(1, WhatsNew.since(0).size)
        assertEquals(WhatsNew.RELEASES.first().name, WhatsNew.since(0)[0].name)
        // Already up to date, for example when opened again, still shows the newest.
        assertEquals(WhatsNew.RELEASES.first().name, WhatsNew.since(WhatsNew.RELEASES.first().code)[0].name)
    }

    @Test
    fun testAtMostThreeReleasesAtOnce() {
        assertTrue(WhatsNew.since(1).size <= 3)
    }
}
