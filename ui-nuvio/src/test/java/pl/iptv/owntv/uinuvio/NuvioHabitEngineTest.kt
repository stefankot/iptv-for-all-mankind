package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioFollowedShow
import pl.iptv.owntv.uinuvio.engine.NuvioHabitEngine
import pl.iptv.owntv.uinuvio.engine.NuvioHabitEvent
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import pl.iptv.owntv.uinuvio.engine.NuvioShowIdentity
import pl.iptv.owntv.uinuvio.engine.NuvioWatchRecord
import pl.iptv.owntv.uinuvio.engine.NuvioWatchStatus
import java.util.Calendar

class NuvioHabitEngineTest {
    private fun ch(id: Long, name: String) = NuvioChannel(
        id = id,
        sourceId = 1L,
        categoryId = 1L,
        name = name,
        displayName = name,
        logoUrl = null,
        streamUrl = "http://example/$id",
        epgChannelId = name,
        number = id.toInt(),
        catchup = true,
        catchupDays = 7,
        catchupSource = null,
        catchupType = null,
    )

    private fun msAt(hour: Int, min: Int, dayOffset: Int = 0): Long =
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, min)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun promotesHabitualProgramMatchingCurrentTimeWindow() {
        val nowMs = msAt(19, 5)
        val (dow, mod) = NuvioHabitEngine.dayTimeParts(nowMs)
        val events = listOf(
            NuvioHabitEvent(NuvioShowIdentity.normalizeTitle("Fakty"), "Fakty", 10L, dow, mod - 5, nowMs - 86_400_000L),
            NuvioHabitEvent(NuvioShowIdentity.normalizeTitle("Fakty"), "Fakty", 10L, dow, mod + 3, nowMs - 2 * 86_400_000L),
            NuvioHabitEvent(NuvioShowIdentity.normalizeTitle("Poranek"), "Poranek", 20L, dow, 8 * 60, nowMs - 86_400_000L),
            NuvioHabitEvent(NuvioShowIdentity.normalizeTitle("Poranek"), "Poranek", 20L, dow, 8 * 60, nowMs - 2 * 86_400_000L),
        )

        val ranked = NuvioHabitEngine.scoreForWindow(events, nowMs)
        assertEquals(1, ranked.size)
        assertEquals("Fakty", ranked.first().title)
        assertEquals(10L, ranked.first().channelId)
    }

    @Test
    fun findsFavoritesStartingWithin15Minutes() {
        val nowMs = msAt(19, 0)
        val fav = NuvioFollowedShow(NuvioShowIdentity.normalizeTitle("Fakty"), "Fakty", nowMs - 10_000L)
        val soonPr = NuvioProgramme(1L, 1L, "tvn", nowMs + 10 * 60_000L, nowMs + 40 * 60_000L, "Fakty")
        val farPr = NuvioProgramme(2L, 1L, "tvn", nowMs + 30 * 60_000L, nowMs + 60 * 60_000L, "Fakty")

        val upcoming = NuvioHabitEngine.findUpcomingFavoritesWithin15Min(
            followedShows = listOf(fav),
            candidateAirings = listOf(ch(1L, "TVN") to soonPr, ch(2L, "TVN BIS") to farPr),
            nowMs = nowMs,
        )
        assertEquals(1, upcoming.size)
        assertEquals(10, upcoming.first().minutesUntilStart)
        assertTrue(upcoming.first().channel.id == 1L)
    }

    @Test
    fun alertsOnlyOnceOnNewlyStartedFavoriteOrHabit() {
        val nowMs = msAt(19, 3)
        val c = ch(10L, "TVN")
        val livePr = NuvioProgramme(1L, 1L, "tvn", nowMs - 3 * 60_000L, nowMs + 27 * 60_000L, "Fakty", category = "Informacje")
        val fav = NuvioFollowedShow(NuvioShowIdentity.normalizeTitle("Fakty"), "Fakty", nowMs - 100_000L)

        val alert = NuvioHabitEngine.findNewlyStartedAlert(
            followedShows = listOf(fav),
            habits = emptyList(),
            liveAirings = listOf(c to livePr),
            watchRecords = emptyList(),
            nowMs = nowMs,
            dismissedKeys = emptySet(),
        )
        assertNotNull(alert)

        val dismissed = NuvioHabitEngine.findNewlyStartedAlert(
            followedShows = listOf(fav),
            habits = emptyList(),
            liveAirings = listOf(c to livePr),
            watchRecords = emptyList(),
            nowMs = nowMs,
            dismissedKeys = setOf(alert!!.alertKey),
        )
        assertNull(dismissed)

        val watchedKey = "${NuvioShowIdentity.normalizeTitle("Fakty")}|${NuvioShowIdentity.normalizeTitle("Fakty")}_${livePr.startMs}"
        val alreadyWatched = NuvioHabitEngine.findNewlyStartedAlert(
            followedShows = listOf(fav),
            habits = emptyList(),
            liveAirings = listOf(c to livePr),
            watchRecords = listOf(
                NuvioWatchRecord(
                    key = watchedKey,
                    showKey = NuvioShowIdentity.normalizeTitle("Fakty"),
                    episodeKey = "${NuvioShowIdentity.normalizeTitle("Fakty")}_${livePr.startMs}",
                    watchedMs = 1_000L,
                    durationMs = 1_000L,
                    status = NuvioWatchStatus.WATCHED,
                    updatedAtMs = nowMs,
                ),
            ),
            nowMs = nowMs,
            dismissedKeys = emptySet(),
        )
        assertNull(alreadyWatched)
    }
}
