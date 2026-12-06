package pl.iptv.owntv.ext.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.ext.ExtHooks
import java.io.File

class FailoverAndStreamHubTest {
    @Test
    fun reloadsOnceOn502ThenSwitchesAndSwitchesImmediatelyOn404() {
        val router = FailoverAndArchiveRouter(dbProvider = { null })
        assertEquals(ExtHooks.FailoverAction.RELOAD_ONCE_700MS, router.onStreamError(10L, 502, 1))
        assertEquals(ExtHooks.FailoverAction.SWITCH_MEMBER, router.onStreamError(10L, 502, 2))
        assertEquals(ExtHooks.FailoverAction.SWITCH_MEMBER, router.onStreamError(20L, 404, 1))
    }

    @Test
    fun buildsHlsGdArchiveUrlWithUtcAndDuration() {
        val ch = ChannelEntity(
            id = 1L,
            sourceId = 6L,
            name = "TVN",
            streamUrl = "http://hls.gd/pl/41/tok/100.m3u8",
            catchup = true,
            catchupDays = 3,
        )
        val prog = EpgProgrammeEntity(
            id = 99L,
            sourceId = -1L,
            epgChannelId = "tvn.pl",
            startMs = 1_700_000_000_000L,
            stopMs = 1_700_003_600_000L,
            title = "Fakty",
        )
        val url = FailoverAndArchiveRouter.buildHlsGdArchiveUrl(ch, prog)
        assertNotNull(url)
        assertTrue(url!!.contains("utc=1700000000"))
        assertTrue(url.contains("duration=3600"))
    }

    @Test
    fun ringBufferWrapsAroundCleanlyAndReadsGrowingFile() {
        val ring = StreamHubBridge(capacityBytes = 16)
        ring.write("0123456789".toByteArray())
        ring.write("ABCDEFGH".toByteArray()) // total 18 > 16 -> overwrites oldest 2 bytes
        val out = ByteArray(16)
        val read = ring.read(out)
        assertEquals(16, read)
        assertEquals("23456789ABCDEFGH", String(out))

        val tmp = File.createTempFile("owntv_grow", ".ts")
        tmp.deleteOnExit()
        tmp.writeBytes("PART1".toByteArray())
        var recording = false
        StreamHubBridge.GrowingRecordingReader(tmp, isRecordingActive = { recording }).use { reader ->
            val buf = ByteArray(16)
            val n = reader.readNext(buf)
            assertEquals(5, n)
            assertEquals("PART1", String(buf, 0, n))
        }
    }
}
