package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.engine.NuvioProgrammeDecorators
import pl.iptv.owntv.uinuvio.engine.NuvioTitleNormalizer

class NuvioCoverNormalizationTest {

    @Test
    fun parsesTmdbResultsSkippingPersonsAndPreferringBackdrop() {
        val sampleJson = """
            {
              "results": [
                {"media_type": "person", "profile_path": "/actor.jpg"},
                {"media_type": "tv", "backdrop_path": "/tv_backdrop.jpg", "poster_path": "/tv_poster.jpg"}
              ]
            }
        """.trimIndent()
        assertEquals("https://image.tmdb.org/t/p/w780/tv_backdrop.jpg", NuvioCoverResolver.parseTmdbImageUrl(sampleJson))

        val posterFallbackJson = """
            {
              "results": [
                {"media_type": "movie", "backdrop_path": null, "poster_path": "/movie_poster.jpg"}
              ]
            }
        """.trimIndent()
        assertEquals("https://image.tmdb.org/t/p/w780/movie_poster.jpg", NuvioCoverResolver.parseTmdbImageUrl(posterFallbackJson))

        val aioJson = """
            {
              "metas": [
                {"name": "Inny Serial", "poster": "https://img.example/other.jpg"},
                {"name": "Ojciec Mateusz", "background": "https://img.example/ojciec_bg.jpg", "poster": "https://img.example/ojciec_p.jpg"}
              ]
            }
        """.trimIndent()
        assertEquals("https://img.example/ojciec_bg.jpg", NuvioCoverResolver.parseAioMetaImageUrl(aioJson, "Ojciec Mateusz"))

        val fanartJson = """
            {
              "tvthumb": [{"url": "https://assets.fanart.tv/thumb.jpg"}],
              "showbackground": [{"url": "https://assets.fanart.tv/bg.jpg"}]
            }
        """.trimIndent()
        assertEquals("https://assets.fanart.tv/bg.jpg", NuvioCoverResolver.parseFanartImageUrl(fanartJson))
    }

    @Test
    fun normalizesPolishBroadcastSuffixesAndExtractsEpisodes() {
        assertEquals("Barwy szczęścia", NuvioTitleNormalizer.baseSeriesTitle("Barwy szczęścia odc. 3012 (powt.) HD"))
        assertEquals("Ojciec Mateusz", NuvioTitleNormalizer.baseSeriesTitle("Ojciec Mateusz S12E04 (2024)"))
        assertEquals("S12 · O4", NuvioTitleNormalizer.extractEpisodeLabel("Ojciec Mateusz S12E04"))
        assertEquals("O125", NuvioTitleNormalizer.extractEpisodeLabel("Na dobre i na złe (odc. 125)"))
        assertNull(NuvioTitleNormalizer.extractEpisodeLabel("Wiadomości wieczorne"))
    }

    @Test
    fun extractsAccessibilityTagsAndCleansHtmlAndMasksSportsSpoilers() {
        val rawTitle = "Mecz Polska vs Niemcy [S] (AD) &amp; skrót"
        val rawDesc = "Skład i analiza &quot;na żywo&quot;<br/>Wynik końcowy 3:1 oraz bilans W-L: 12-4"
        assertTrue(NuvioProgrammeDecorators.hasSubtitles(rawTitle, rawDesc))
        assertTrue(NuvioProgrammeDecorators.hasAudioDescription(rawTitle, rawDesc))
        assertFalse(NuvioProgrammeDecorators.hasSignLanguage(rawTitle, rawDesc))

        val clean = NuvioProgrammeDecorators.cleanHtml(rawDesc)!!
        assertFalse(clean.contains("&quot;"))
        assertFalse(clean.contains("<br"))

        val masked = NuvioProgrammeDecorators.maskSportsText("Mecz finałowy 3:1 (12-4 W-L)", "[ukryty]")
        assertFalse(masked.contains("3:1"))
        assertFalse(masked.contains("12-4 W-L"))
    }
}
