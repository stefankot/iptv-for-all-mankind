package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.engine.NuvioChannelNames
import pl.iptv.owntv.uinuvio.engine.NuvioCountryDetector

class NuvioChannelNamesTest {
    @Test
    fun cleansTechnicalTagsAndRespectsToggle() {
        assertEquals("TVP 1", NuvioChannelNames.shown("PL: TVP 1 FHD VIP HEVC"))
        assertEquals("Polsat Sport 1", NuvioChannelNames.shown("PL| POLSAT SPORT 1 HD RAW"))
        assertEquals("Canal+ Film", NuvioChannelNames.shown("[PL] CANAL+ FILM 4K"))
        assertEquals("PL: TVP 1 FHD", NuvioChannelNames.shown("PL: TVP 1 FHD", enabled = false))
    }

    @Test
    fun matchesSameChannelAcrossProviders() {
        assertEquals(
            NuvioChannelNames.sameChannelKey("PL: TVP 1 HD VIP"),
            NuvioChannelNames.sameChannelKey("TVP 1 FHD"),
        )
    }

    @Test
    fun detectsCountryFromPrefixAndCategory() {
        assertEquals("PL", NuvioCountryDetector.detect("PL: TVN24 HD", "Polska Ogólne"))
        assertEquals("UK", NuvioCountryDetector.detect("UK| BBC One FHD", "United Kingdom"))
        assertTrue(NuvioCountryDetector.matchesCategoryName("PL | Sport i Rozrywka", "PL"))
        assertFalse(NuvioCountryDetector.matchesCategoryName("DE | Sport", "PL"))
    }
}
