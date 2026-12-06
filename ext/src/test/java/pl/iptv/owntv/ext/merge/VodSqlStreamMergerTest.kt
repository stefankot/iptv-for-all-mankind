package pl.iptv.owntv.ext.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VodSqlStreamMergerTest {
    @Test
    fun mergesMatchingTitleAndYearAcrossProviders() {
        val sigA = VodSqlStreamMerger.normalizeVodSignature("PL - Diuna: Czesc Druga (2024) 4K")
        val sigB = VodSqlStreamMerger.normalizeVodSignature("EN: Diuna Czesc Druga 2024 FHD MULTI")
        assertEquals(sigA, sigB)
        assertTrue(VodSqlStreamMerger.canMergeVod(sigA, 2024, sigB, 2024))
    }

    @Test
    fun rejectsDifferentYears() {
        val sig = VodSqlStreamMerger.normalizeVodSignature("Batman")
        assertFalse(VodSqlStreamMerger.canMergeVod(sig, 1989, sig, 2022))
    }

    @Test
    fun preventsShortFalseMergeLikeSeCase() {
        val sig = VodSqlStreamMerger.normalizeVodSignature("SE - Se")
        assertEquals("se", sig)
        assertFalse(VodSqlStreamMerger.canMergeVod(sig, 2020, sig, 2020))
        assertFalse(VodSqlStreamMerger.canMergeVod("alien", null, "alien", null))
        assertTrue(VodSqlStreamMerger.canMergeVod("interstellar", null, "interstellar", null))
    }
}
