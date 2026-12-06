package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.engine.NuvioAiringKind
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity

class NuvioShowIdentityTest {
    @Test
    fun extractsSeasonEpisodeAndNormalizesTitle() {
        assertEquals("klan", NuvioShowIdentity.normalizeTitle("Klan (196)"))
        assertEquals("the last of us", NuvioShowIdentity.normalizeTitle("The Last of Us S02E03"))
        assertEquals("Ranczo", NuvioShowIdentity.showDisplayTitle("Ranczo (odc. 12)"))
        assertEquals(2 to 5, NuvioShowIdentity.parseSeasonEpisode("Breaking Bad S02E05"))
        assertEquals("s02e05", NuvioShowIdentity.episodeMarker("Breaking Bad S02E05", null))
        assertEquals("e196", NuvioShowIdentity.episodeMarker("Klan (196)", null))
    }

    @Test
    fun ordersLiveThenArchiveThenSoonWithoutDuplicates() {
        val now = 1_800_000_000_000L
        val ch1 = NuvioChannel(1L, 1L, null, "PL: TVP 1 HD", "TVP 1", null, "http://a", "tvp1", 1, true, 7, null, null)
        val ch1Dup = NuvioChannel(2L, 2L, null, "TVP 1 FHD", "TVP 1", null, "http://b", "tvp1", 1, true, 7, null, null)
        val live = NuvioProgramme(10L, 1L, "tvp1", now - 600_000L, now + 1_200_000L, "Serial (10)")
        val past = NuvioProgramme(11L, 1L, "tvp1", now - 7_200_000L, now - 3_600_000L, "Serial (9)")
        val future = NuvioProgramme(12L, 1L, "tvp1", now + 86_400_000L, now + 90_000_000L, "Serial (11)")

        val ordered = NuvioShowIdentity.dedupeAndOrderAirings(
            raw = listOf(ch1 to future, ch1 to past, ch1 to live, ch1Dup to live),
            nowMs = now,
            isPlayableArchive = { ch, _ -> ch.catchup },
        )
        assertEquals(3, ordered.size)
        assertEquals(NuvioAiringKind.LIVE, ordered[0].kind)
        assertEquals(NuvioAiringKind.ARCHIVE, ordered[1].kind)
        assertEquals(NuvioAiringKind.SOON, ordered[2].kind)
        assertNotNull(ordered[2].tagLabel)
        assertTrue(ordered[0].episode == 10)
    }
}
