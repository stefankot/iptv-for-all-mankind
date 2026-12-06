package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupUrls
import java.time.ZoneOffset

class NuvioCatchupUrlsTest {

    @Test
    fun xtreamBuildsHlsAndTsArchiveUrls() {
        val startMs = 1_700_000_000_000L // 2023-11-14T22:13:20Z
        val stopMs = startMs + 55 * 60_000L
        val live = "http://cdn.example.net/live/alice/secret123/4201.ts"

        val hlsUrl = NuvioCatchupUrls.buildLocalUrl(
            liveUrl = live,
            catchupType = "xtream",
            catchupSource = null,
            startMs = startMs,
            stopMs = stopMs,
            panelZone = ZoneOffset.UTC,
            hls = true,
        )
        assertEquals("http://cdn.example.net/timeshift/alice/secret123/55/2023-11-14:22-13/4201.m3u8", hlsUrl)

        val tsUrl = NuvioCatchupUrls.buildLocalUrl(
            liveUrl = live,
            catchupType = "xc",
            catchupSource = null,
            startMs = startMs,
            stopMs = stopMs,
            panelZone = ZoneOffset.UTC,
            hls = false,
        )
        assertEquals("http://cdn.example.net/timeshift/alice/secret123/55/2023-11-14:22-13/4201.ts", tsUrl)
    }

    @Test
    fun flussonicAndShiftAndAppendTemplatesWork() {
        val start = 1_700_000_000L
        val end = start + 1800L
        val now = end + 600L

        val flussonicHls = NuvioCatchupUrls.buildLocalUrl(
            liveUrl = "https://tv.example.org/chan1/index.m3u8?token=tok",
            catchupType = "flussonic",
            catchupSource = null,
            startMs = start * 1000L,
            stopMs = end * 1000L,
            nowMs = now * 1000L,
        )
        assertEquals("https://tv.example.org/chan1/index-$start-1800.m3u8?token=tok", flussonicHls)

        val shift = NuvioCatchupUrls.buildLocalUrl(
            liveUrl = "https://edge.example.org/live/tvp1.m3u8",
            catchupType = "shift",
            catchupSource = null,
            startMs = start * 1000L,
            stopMs = end * 1000L,
            nowMs = now * 1000L,
        )
        assertEquals("https://edge.example.org/live/tvp1.m3u8?utc=$start&lutc=$now", shift)

        val append = NuvioCatchupUrls.buildLocalUrl(
            liveUrl = "https://hls.gd/ch/99.m3u8",
            catchupType = "append",
            catchupSource = "?utc={utc}&dur={duration:60}",
            startMs = start * 1000L,
            stopMs = end * 1000L,
            nowMs = now * 1000L,
        )
        assertEquals("https://hls.gd/ch/99.m3u8?utc=$start&dur=30", append)
    }

    @Test
    fun playableAndRedactionRespectDaysAndSecrets() {
        val now = 1_700_000_000_000L
        assertTrue(NuvioCatchupUrls.isPlayableFrom(true, 7, now - 3 * 86_400_000L, now))
        assertFalse(NuvioCatchupUrls.isPlayableFrom(true, 7, now - 10 * 86_400_000L, now))
        assertTrue(NuvioCatchupUrls.isPlayableFrom(true, 7, now - 10 * 86_400_000L, now, realDaysOverride = 14))

        val redacted = NuvioCatchupUrls.redact("http://cdn.example.net/timeshift/alice/secretPass99/55/2023-11-14:22-13/4201.m3u8")
        assertNotNull(redacted)
        assertFalse(redacted.contains("secretPass99"))
    }
}
