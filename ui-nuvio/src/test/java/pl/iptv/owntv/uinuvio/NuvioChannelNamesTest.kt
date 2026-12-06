package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.engine.NuvioChannelNames
import pl.iptv.owntv.uinuvio.engine.NuvioCountryDetector

class NuvioChannelNamesTest {
    @Test
    fun cleansTechnicalTagsProviderPrefixesAndRespectsToggle() {
        assertEquals("TVN", NuvioChannelNames.shown("DINO IPTV: |PL| TVN HD"))
        assertEquals("Filmbox Action", NuvioChannelNames.shown("Dream 4K · |PL| FILMBOX ACTION"))
        assertEquals("Polsat Cafe", NuvioChannelNames.shown("Pl-vip| Polsat Cafe"))
        assertEquals("TVN Style", NuvioChannelNames.shown("Dino Iptv · PL - TVN Style"))
        assertEquals("Colors Cineplex", NuvioChannelNames.shown("IN: Colors Cineplex HD •"))
        assertEquals("13 Ulica", NuvioChannelNames.shown("Trex · PL| 13 ULICA FHD"))
        assertEquals("TVP 1", NuvioChannelNames.shown("PL: TVP 1 FHD VIP HEVC"))
        assertEquals("Polsat Sport 1", NuvioChannelNames.shown("PL| POLSAT SPORT 1 HD RAW"))
        assertEquals("Canal+ Film", NuvioChannelNames.shown("[PL] CANAL+ FILM 4K"))
        assertEquals("PL: TVP 1 FHD", NuvioChannelNames.shown("PL: TVP 1 FHD", enabled = false))
    }

    @Test
    fun ranksQuality4kOverFhdOverHdOverSdWithoutProviderLeak() {
        val q4k = NuvioChannelNames.qualityScore("PL: TVN 4K")
        val qFhd = NuvioChannelNames.qualityScore("PL: TVN FHD")
        val qHd = NuvioChannelNames.qualityScore("PL: TVN HD")
        val qUnmarked = NuvioChannelNames.qualityScore("PL: TVN")
        val qSd = NuvioChannelNames.qualityScore("PL: TVN SD")
        val qProvider4kChannelSd = NuvioChannelNames.qualityScore("Dream 4K · |PL| TVN SD")

        assertTrue(q4k > qFhd)
        assertTrue(qFhd > qHd)
        assertTrue(qHd > qUnmarked)
        assertTrue(qUnmarked > qSd)
        assertTrue(qHd > qProvider4kChannelSd)
    }

    @Test
    fun matchesSameChannelAcrossProviders() {
        assertEquals(
            NuvioChannelNames.sameChannelKey("DINO IPTV: |PL| TVN HD"),
            NuvioChannelNames.sameChannelKey("Dream 4K · |PL| TVN 4K"),
        )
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
