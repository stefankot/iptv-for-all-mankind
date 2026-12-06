package pl.iptv.owntv.ext.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUnionFindMergerTest {
    @Test
    fun normalizesCountryAndQualityTagsAndAliases() {
        val aliases = mapOf("tvp1" to "tvp1", "tvp 1" to "tvp1")
        val a = LiveUnionFindMerger.normalizeLiveKey("PL: TVP 1 FHD HEVC", aliases)
        val b = LiveUnionFindMerger.normalizeLiveKey("[PL] | TVP1 4K 50FPS", aliases)
        val c = LiveUnionFindMerger.normalizeLiveKey("TVP 1 HD (BACKUP)", aliases)
        assertEquals("tvp1", a)
        assertEquals(a, b)
        assertEquals(a, c)
    }

    @Test
    fun keepsPlusOneSeparateFromBaseChannel() {
        val base = LiveUnionFindMerger.normalizeLiveKey("PL: TVN HD")
        val plus1 = LiveUnionFindMerger.normalizeLiveKey("PL: TVN +1 HD")
        assertNotEquals(base, plus1)
    }

    @Test
    fun unionFindMergesEquivalenceClasses() {
        val uf = LiveUnionFindMerger.PrimitiveUnionFind(5)
        uf.union(0, 2)
        uf.union(2, 4)
        assertEquals(uf.find(0), uf.find(4))
        assertNotEquals(uf.find(0), uf.find(1))
        assertTrue(
            LiveUnionFindMerger.computeQualityScore("TVN 4K", "https://hls.gd/x", true, 7) >
                LiveUnionFindMerger.computeQualityScore("TVN SD BACKUP", "http://x/1.ts", false, 0),
        )
        assertEquals(
            LiveUnionFindMerger.normalizeLiveKey("DINO IPTV: |PL| TVN HD"),
            LiveUnionFindMerger.normalizeLiveKey("Dream 4K · |PL| TVN 4K"),
        )
        assertTrue(
            LiveUnionFindMerger.computeQualityScore("Dream 4K · |PL| TVN 4K", "http://a", false, 0) >
                LiveUnionFindMerger.computeQualityScore("DINO IPTV: |PL| TVN HD", "http://b", false, 0),
        )
        assertTrue(
            LiveUnionFindMerger.computeQualityScore("DINO IPTV: |PL| TVN HD", "http://b", false, 0) >
                LiveUnionFindMerger.computeQualityScore("Dream 4K · |PL| TVN SD", "http://c", true, 7),
        )
    }
}
