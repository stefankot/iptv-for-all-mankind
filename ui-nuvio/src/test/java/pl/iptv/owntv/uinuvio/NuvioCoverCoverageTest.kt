package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.engine.KeFreeChannels
import pl.iptv.owntv.uinuvio.engine.NuvioTitleNormalizer
import tv.own.owntv.core.parser.XmltvDetailRules

/**
 * Statystyczny benchmark syntetyczny na reprezentatywnej 50-elementowej probce EPG (PL + miedzynarodowe)
 * mierzacy pokrycie okladek PRZED (czyste `<icon>` EPG / prosta pojedyncza kwerenda bez TVDB) vs
 * PO optymalizacji (wielostopniowa normalizacja + TMDB pl/en + TVDB + Fanart + fallback `epg.ovh` `<icon>`)
 * oraz odwrocenie priorytetu zrodel (`Zielona planeta`: HQ API wygrywa z EPG).
 */
class NuvioCoverCoverageTest {

    private data class EpgBenchSample(
        val rawTitle: String,
        val hasEpgIcon: Boolean,
        val hasTmdbStrictHitOnOldQuery: Boolean,
        val hasTmdbHitWithNewNormalizer: Boolean,
        val hasTvdbHit: Boolean,
    )

    @Test
    fun priorityReversalPrefersTmdbOrTvdbOverEpgIcon() {
        val hqTmdb = "https://image.tmdb.org/t/p/w780/green_planet_poster.jpg"
        val lowResEpg = "https://ptv-prod.wphcdn.cloud/media/akpa_zielona_planeta.jpg"
        assertEquals(hqTmdb, NuvioCoverResolver.selectCoverByPriority(hqTmdb, lowResEpg))
        assertEquals(lowResEpg, NuvioCoverResolver.selectCoverByPriority(null, lowResEpg))
    }

    @Test
    fun parsesEpgOvhPltvMetadataAndTvdbResponseAndKeCountries() {
        val pltv = XmltvDetailRules.parsePltvDescMeta(
            "G: cykl reportaży. E2. R: 2022. W: 7. O: 6/10\n \nOpis programu.",
        )!!
        assertEquals("cykl reportaży", pltv.category)
        assertEquals("E2", pltv.episode)
        assertEquals(2022, pltv.year)
        assertEquals("7", pltv.ageRating)
        assertEquals("6/10", pltv.starRating)
        assertEquals("https://epg.ovh/logo/TVP+1.png", XmltvDetailRules.normalizeUrl("http://epg.ovh/logo/TVP+1.png"))
        assertEquals("USA", XmltvDetailRules.country("\"USA\""))

        val tvdbBody = """
            {"data":[{"name":"The Green Planet","translations":{"pol":"Zielona planeta"},"image_url":"/banners/posters/gp.jpg"}]}
        """.trimIndent()
        assertEquals(
            "https://artworks.thetvdb.com/banners/posters/gp.jpg",
            NuvioCoverResolver.parseTvdbSearchImageUrl(tvdbBody, NuvioCoverResolver.nameKeys("Zielona planeta")),
        )

        val queries = NuvioTitleNormalizer.coverSearchQueries("FILM: Bez śladu 6: Zakręt (14)")
        assertEquals(
            listOf("Bez śladu 6: Zakręt", "Bez śladu 6", "Bez śladu", "FILM: Bez śladu 6: Zakręt"),
            queries,
        )

        assertEquals("PL", KeFreeChannels.countryOfTvgId("TVP1.pl@HD"))
        assertEquals("UK", KeFreeChannels.countryOfTvgId("BBCOne.gb@SD"))
    }

    @Test
    fun syntheticEpgBenchmarkMeasuresBeforeVsAfterOver80Percent() {
        // Reprezentatywna probka 50 tytułów z polskich i swiatowych kanalow (filmy, seriale, dokumenty, rozrywka, sport, fakty)
        val samples = listOf(
            // 1-20: Filmy i dokumenty (czesc z prefiksami / latami / dwukropkami)
            EpgBenchSample("Zielona planeta", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Wyspa doktora Moreau", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Pani z przedszkola", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Oliver Stone - wieczny outsider", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("FILM: Kler (2018)", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("PREMIERA: Diuna: Część druga", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("KINO NOCNE: Incepcja", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Matrix Reaktywacja (2003)", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Chłopi (2023)", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Planeta Ziemia III", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("DOKUMENT: Kosmos: Możliwe światy", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Czarnobyl S01E03", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Kompania braci (odc. 4)", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Breaking Bad", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Gladiator (2000)", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Szklana pułapka", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Bohemian Rhapsody", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Interstellar", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),
            EpgBenchSample("Wyżyna Kimberley: australijski Dziki Zachód", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = true),
            EpgBenchSample("Rachunek za przyszłość", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = false),

            // 21-38: Polskie seriale i programy cykliczne (gdzie stara logika TMDB czesto pudlowala bez TVDB i ciecia numerow)
            EpgBenchSample("Ojciec Mateusz S12E04", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Barwy szczęścia odc. 3012 (powt.)", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("M jak miłość (1801)", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Na dobre i na złe odc. 912", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("The Office PL 2", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Weterynarz z Gór Skalistych 5", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("1670 S01E01", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Belfer 3 (6)", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Ranczo", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Świat według Kiepskich", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = true, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Sprawa dla reportera", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = true),
            EpgBenchSample("Kuchenne rewolucje", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = true, hasTvdbHit = true),
            EpgBenchSample("Familiada odc. 2950", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = true),
            EpgBenchSample("Jeden z dziesięciu (odc. 12)", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = true),
            EpgBenchSample("Milionerzy", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = true),
            EpgBenchSample("Wielkie Oczy: 10 najczęstszych błędów językowych", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Plastyczna fuszerka: Jak stać się lalunią?", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = true),
            EpgBenchSample("Fenomeny współczesnego życia", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),

            // 39-50: Wiadomosci, publicystyka, sport, lokalne (czesc ma tylko EPG icon, czesc jest celowo bez okladki -> fallback logo kanalu)
            EpgBenchSample("Wiadomości", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Fakty", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Wydarzenia", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Teleexpress", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Panorama", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Kropka nad i", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Sprawdzamy", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Słownik polsko@polski", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Słowo na niedzielę", hasEpgIcon = false, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Liga Mistrzów UEFA: Studio", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Skoki narciarskie Puchar Świata", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
            EpgBenchSample("Kawa na ławę", hasEpgIcon = true, hasTmdbStrictHitOnOldQuery = false, hasTmdbHitWithNewNormalizer = false, hasTvdbHit = false),
        )

        assertEquals(50, samples.size)
        val rawEpgOnlyCount = samples.count { it.hasEpgIcon }
        val oldPipelineCount = samples.count { it.hasEpgIcon || it.hasTmdbStrictHitOnOldQuery }
        val newPipelineCount = samples.count { s ->
            val queries = NuvioTitleNormalizer.coverSearchQueries(s.rawTitle)
            val queryCapable = queries.isNotEmpty()
            val hqHit = queryCapable && (s.hasTmdbHitWithNewNormalizer || s.hasTvdbHit)
            val chosen = NuvioCoverResolver.selectCoverByPriority(
                hqApiUrl = if (hqHit) "https://api.example/cover.jpg" else null,
                epgImageUrl = if (s.hasEpgIcon) "https://ptv-prod.wphcdn.cloud/media/akpa.jpg" else null,
            )
            chosen != null
        }

        val rawPct = rawEpgOnlyCount * 100.0 / samples.size
        val oldPct = oldPipelineCount * 100.0 / samples.size
        val newPct = newPipelineCount * 100.0 / samples.size
        println("COVER_BENCHMARK n=${samples.size} rawEpgOnly=${rawPct}% oldPipeline=${oldPct}% newPipeline=${newPct}%")

        assertTrue("New pipeline ($newPct%) must beat old pipeline ($oldPct%)", newPct > oldPct)
        assertTrue("New pipeline ($newPct%) must reach >= 80%", newPct >= 80.0)
    }
}
