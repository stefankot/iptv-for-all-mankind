package pl.iptv.owntv.ext.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncrementalEpgFtsTest {
    @Test
    fun filtersPlaceholderProgrammeTitles() {
        assertFalse(IncrementalEpgFtsIndexer.isAcceptableTitle("No Program Guide Available"))
        assertFalse(IncrementalEpgFtsIndexer.isAcceptableTitle("  Brak danych "))
        assertFalse(IncrementalEpgFtsIndexer.isAcceptableTitle("TBA"))
        assertFalse(IncrementalEpgFtsIndexer.isAcceptableTitle("-"))
        assertTrue(IncrementalEpgFtsIndexer.isAcceptableTitle("Liga Mistrzow: Real - Bayern"))
    }

    @Test
    fun buildsSafeFts4PrefixMatchQuery() {
        assertEquals("Fakty* o* 1900*", IncrementalEpgFtsIndexer.toFtsMatchQuery("Fakty o 19:00!"))
        assertNull(IncrementalEpgFtsIndexer.toFtsMatchQuery("   ---   "))
    }

    @Test
    fun extractsPlusShiftHoursForBorrowing() {
        assertEquals(1, BoundedGuideCache.extractPlusShiftHours("TVN +1 HD"))
        assertEquals(2, BoundedGuideCache.extractPlusShiftHours("Canal+ Sport +2"))
        assertNull(BoundedGuideCache.extractPlusShiftHours("Canal+ Sport"))
    }

    @Test
    fun retainsDescriptionsAcrossAllSourcesAndCapsLength() {
        val mem = pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator(null)
        val indexer = IncrementalEpgFtsIndexer { null }
        val cache = BoundedGuideCache(mem, { null }, indexer)
        assertEquals("Opis główny", cache.filterDescription(-1L, "Opis główny"))
        assertEquals("Opis zapasowy", cache.filterDescription(3L, "Opis zapasowy"))
        assertNull(cache.filterDescription(3L, "   "))
        assertEquals(2_000, cache.filterDescription(2L, "x".repeat(2_500))?.length)
        assertFalse(cache.acceptProgrammeTitle("Brak danych"))
        assertTrue(cache.acceptProgrammeTitle("Wiadomości"))
    }
}
