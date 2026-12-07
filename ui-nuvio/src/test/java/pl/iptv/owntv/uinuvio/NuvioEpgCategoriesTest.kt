package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategories
import pl.iptv.owntv.uinuvio.engine.NuvioEpgCategory

class NuvioEpgCategoriesTest {
    @Test
    fun mapsPolishAndEnglishEpgCategories() {
        assertEquals(NuvioEpgCategory.INFORMACJE, NuvioEpgCategories.classifyProgrammeCategory("Program informacyjny", "Fakty"))
        assertEquals(NuvioEpgCategory.FILMY, NuvioEpgCategories.classifyProgrammeCategory("Film fabularny · Thriller"))
        assertEquals(NuvioEpgCategory.SERIALE, NuvioEpgCategories.classifyProgrammeCategory("Serial obyczajowy"))
        assertEquals(NuvioEpgCategory.SPORT, NuvioEpgCategories.classifyProgrammeCategory("Piłka nożna · Liga Mistrzów"))
        assertEquals(NuvioEpgCategory.DOKUMENT, NuvioEpgCategories.classifyProgrammeCategory("Film dokumentalny / Przyroda"))
        assertEquals(NuvioEpgCategory.DZIECI, NuvioEpgCategories.classifyProgrammeCategory("Bajki dla dzieci"))
    }

    @Test
    fun moviesNeverReceiveSeriesStatusOrEpisodeTagging() {
        assertTrue(NuvioEpgCategories.isMovie("Incepcja (2010)", "Film fabularny / Sci-Fi"))
        assertFalse(NuvioEpgCategories.isSeries("Incepcja (2010)", "Film fabularny / Sci-Fi", "O2"))
        assertFalse(NuvioEpgCategories.isMovie("Zielona planeta", "Serial dokumentalny", null))
        assertTrue(NuvioEpgCategories.isSeries("Zielona planeta", "Serial dokumentalny", "O1"))
    }

    @Test
    fun detectsCyclicNewsBroadcasts() {
        assertTrue(NuvioEpgCategories.isCyclicNews("Fakty", "Informacje"))
        assertTrue(NuvioEpgCategories.isCyclicNews("Wydarzenia 18:50", null))
        assertTrue(NuvioEpgCategories.isCyclicNews("Teleexpress", null))
        assertFalse(NuvioEpgCategories.isCyclicNews("Kiler", "Film komediowy"))
    }
}
