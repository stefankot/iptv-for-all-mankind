package pl.iptv.owntv.uinuvio.adskip

import android.media.MediaFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class TsKeyframeCutterAndHlsTest {

    private fun tsPacket(
        pid: Int,
        pusi: Boolean,
        payload: ByteArray,
        sync: Byte = 0x47,
    ): ByteArray {
        val pkt = ByteArray(188) { 0xFF.toByte() }
        pkt[0] = sync
        pkt[1] = (((if (pusi) 0x40 else 0x00)) or ((pid ushr 8) and 0x1F)).toByte()
        pkt[2] = (pid and 0xFF).toByte()
        pkt[3] = 0x10 // payload only
        val copyLen = minOf(payload.size, 184)
        System.arraycopy(payload, 0, pkt, 4, copyLen)
        return pkt
    }

    @Test
    fun `cuts exactly at start of second video PES when SPS or IDR present`() {
        val pat = tsPacket(pid = 0x0000, pusi = true, payload = byteArrayOf(0x00, 0x00))
        val pes0 = tsPacket(
            pid = 0x0100,
            pusi = true,
            payload = byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte(), 0x00, 0x00, 0x80.toByte(), 0x00, 0x00, 0x00, 0x00, 0x01, 0x67),
        )
        val audio = tsPacket(
            pid = 0x0101,
            pusi = true,
            payload = byteArrayOf(0x00, 0x00, 0x01, 0xC0.toByte()),
        )
        val pes1 = tsPacket(
            pid = 0x0100,
            pusi = true,
            payload = byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte()),
        )
        val pes2 = tsPacket(
            pid = 0x0100,
            pusi = true,
            payload = byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte()),
        )
        val tail = tsPacket(pid = 0x0100, pusi = false, payload = byteArrayOf(0x01, 0x02))
        val full = pat + pes0 + audio + pes1 + pes2 + tail

        assertEquals(4 * 188, TsKeyframeCutter.cutLength(full))

        val cutter = TsKeyframeCutter()
        var pos = 0
        while (pos < full.size && !cutter.done) {
            val end = minOf(full.size, pos + 13)
            cutter.feed(full.copyOfRange(pos, end))
            pos = end
        }
        assertEquals(4 * 188, cutter.result())

        val read = TsKeyframeCutter.readKeyframe(ByteArrayInputStream(full), chunkSize = 200)
        assertEquals(4 * 188, read.size)
    }

    @Test
    fun `returns null on missing IDR or lost sync`() {
        val noIdr = tsPacket(
            pid = 0x0100,
            pusi = true,
            payload = byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x01, 0x01),
        ) + tsPacket(pid = 0x0100, pusi = true, payload = byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte())) +
            tsPacket(pid = 0x0100, pusi = true, payload = byteArrayOf(0x00, 0x00, 0x01, 0xE0.toByte()))
        assertNull(TsKeyframeCutter.cutLength(noIdr))

        val badSync = tsPacket(pid = 0x0100, pusi = true, payload = byteArrayOf(0x00), sync = 0x00)
        assertNull(TsKeyframeCutter.cutLength(badSync))
    }

    @Test
    fun `parses HLS media playlist with PROGRAM-DATE-TIME and resolves relative URI`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:7
            #EXTINF:6.400,
            seg_without_pdt.ts
            #EXT-X-PROGRAM-DATE-TIME:2026-12-01T10:27:00.000Z
            #EXTINF:6.320,
            seg_1.ts?token=abc
            #EXT-X-PROGRAM-DATE-TIME:2026-12-01T10:27:06.320Z
            #EXTINF:6.400,
            seg_2.ts?token=abc
        """.trimIndent()
        val parsed = CatchupSegmentList.parseHlsMediaPlaylist("https://example.invalid/live/ch1/index.m3u8?utc=1", m3u8)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.segments.size)
        assertEquals("https://example.invalid/live/ch1/seg_1.ts?token=abc", parsed.segments[0].url)
        assertEquals(6.400, parsed.medianSegmentSec, 1e-6)
        assertTrue(parsed.segments[1].wallEpochSec > parsed.segments[0].wallEpochSec)
    }

    @Test
    fun `cached ChannelModel reproduces identical score`() {
        val frames = (0 until 12).map { fIdx ->
            FloatArray(AdSkipMath.W * AdSkipMath.H) { p ->
                val y = p / AdSkipMath.W
                val x = p % AdSkipMath.W
                if (y in 16..30 && x in 320..350) 220f else ((fIdx * 17 + x + y) % 80).toFloat()
            }
        }
        val trained = ChannelModel.train(frames)
        assertTrue(trained.active.isNotEmpty())
        val cached = ChannelModel.fromCached(
            nLearn = trained.nLearn,
            kept = trained.kept,
            comps = trained.active.map {
                ModelComponent(
                    px = it.px,
                    persist = it.persist,
                    box = it.box,
                    near = it.near.copyOf(),
                    tZm = it.tZm.copyOf(),
                    tNorm = it.tNorm,
                )
            },
            main = 0,
            stable = (1 until trained.active.size).toList(),
            maskPx = trained.maskPx,
        )
        assertEquals(trained.score(frames[0]), cached.score(frames[0]), 1e-9)
        assertEquals(trained.score(frames[5]), cached.score(frames[5]), 1e-9)
    }

    private fun pesHeaderWithPts(streamId: Int, pts90k: Long, pesPacketLen: Int = 0): ByteArray {
        val b0 = (0x21L or (((pts90k ushr 30) and 0x07L) shl 1)).toInt().toByte()
        val b1 = ((pts90k ushr 22) and 0xFFL).toInt().toByte()
        val b2 = (0x01L or (((pts90k ushr 15) and 0x7FL) shl 1)).toInt().toByte()
        val b3 = ((pts90k ushr 7) and 0xFFL).toInt().toByte()
        val b4 = (0x01L or ((pts90k and 0x7FL) shl 1)).toInt().toByte()
        return byteArrayOf(
            0x00, 0x00, 0x01, streamId.toByte(),
            ((pesPacketLen ushr 8) and 0xFF).toByte(), (pesPacketLen and 0xFF).toByte(),
            0x80.toByte(), 0x80.toByte(), 0x05,
            b0, b1, b2, b3, b4,
        )
    }

    private fun buildPatPacket(pmtPid: Int): ByteArray {
        val secLen = 5 + 4 + 4 // 13
        val payload = byteArrayOf(
            0x00, // pointer_field
            0x00, // table_id PAT
            (0xB0 or ((secLen ushr 8) and 0x0F)).toByte(), (secLen and 0xFF).toByte(),
            0x00, 0x01, 0xC1.toByte(), 0x00, 0x00,
            0x00, 0x01, // program_number = 1
            (0xE0 or ((pmtPid ushr 8) and 0x1F)).toByte(), (pmtPid and 0xFF).toByte(),
            0x00, 0x00, 0x00, 0x00, // CRC placeholder
        )
        return tsPacket(pid = 0x0000, pusi = true, payload = payload)
    }

    private fun buildPmtPacket(pmtPid: Int, entries: List<Pair<Int, Int>>): ByteArray {
        val bodyLen = 9 + entries.size * 5 + 4
        val out = ByteArray(1 + 3 + bodyLen)
        out[0] = 0x00 // pointer
        out[1] = 0x02 // table_id PMT
        out[2] = (0xB0 or ((bodyLen ushr 8) and 0x0F)).toByte()
        out[3] = (bodyLen and 0xFF).toByte()
        out[4] = 0x00
        out[5] = 0x01
        out[6] = 0xC1.toByte()
        out[10] = 0xE1.toByte()
        out[11] = 0x00
        out[12] = 0xF0.toByte()
        out[13] = 0x00
        var off = 14
        for ((stype, epid) in entries) {
            out[off] = stype.toByte()
            out[off + 1] = (0xE0 or ((epid ushr 8) and 0x1F)).toByte()
            out[off + 2] = (epid and 0xFF).toByte()
            out[off + 3] = 0xF0.toByte()
            out[off + 4] = 0x00
            off += 5
        }
        return tsPacket(pid = pmtPid, pusi = true, payload = out)
    }

    private fun buildAdtsFrame(frameLen: Int, fillByte: Byte): ByteArray {
        val out = ByteArray(frameLen) { fillByte }
        out[0] = 0xFF.toByte()
        out[1] = 0xF1.toByte() // MPEG-4 AAC, no CRC
        out[2] = 0x4C // AAC-LC (profile=1), 48kHz (idx=3), ch bit 0
        out[3] = (0x80 or ((frameLen ushr 11) and 0x03)).toByte() // chanCfg=2
        out[4] = ((frameLen ushr 3) and 0xFF).toByte()
        out[5] = (((frameLen and 0x07) shl 5) or 0x1F).toByte()
        out[6] = 0xFC.toByte()
        return out
    }

    @Test
    fun `demuxes PAT PMT AVC keyframe P-slice and flushes MP2 audio on EOF`() {
        val pat = buildPatPacket(pmtPid = 0x0100)
        val pmt = buildPmtPacket(pmtPid = 0x0100, listOf(0x1B to 0x0101, 0x04 to 0x0102))

        val sps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x28)
        val pps = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())
        val idr = byteArrayOf(0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte())
        val vPkt0 = tsPacket(
            pid = 0x0101,
            pusi = true,
            payload = pesHeaderWithPts(0xE0, 90_000L) + sps + pps + idr,
        )

        val pSlice = byteArrayOf(0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0xC0.toByte(), 0x11)
        val vPkt1 = tsPacket(
            pid = 0x0101,
            pusi = true,
            payload = pesHeaderWithPts(0xE0, 93_600L) + pSlice,
        )

        // MPEG1 Layer II, 48 kHz (idx=1), 192 kbps (idx=8 -> b2=0x84), stereo (mode=0 -> b3=0x00)
        val mp2Header = byteArrayOf(0xFF.toByte(), 0xFD.toByte(), 0x84.toByte(), 0x00) + ByteArray(20)
        val aPkt = tsPacket(
            pid = 0x0102,
            pusi = true,
            payload = pesHeaderWithPts(0xC0, 90_000L, pesPacketLen = 3 + 5 + mp2Header.size) + mp2Header,
        )

        val demuxed = TsDemuxer.demux(pat + pmt + vPkt0 + aPkt + vPkt1, includeAudio = true)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, demuxed.videoMime)
        assertNotNull(demuxed.csd0)
        assertNotNull(demuxed.csd1)
        assertEquals(0x07, demuxed.csd0!![4].toInt() and 0x1F)
        assertEquals(0x08, demuxed.csd1!![4].toInt() and 0x1F)

        assertEquals(2, demuxed.videoPackets.size)
        assertTrue(demuxed.videoPackets[0].isKey)
        assertTrue(demuxed.videoPackets[0].hasSps)
        assertEquals(1_000_000L, demuxed.videoPackets[0].ptsUs)
        assertFalse(demuxed.videoPackets[1].isKey)
        assertFalse(demuxed.videoPackets[1].hasSps)
        assertEquals(1_040_000L, demuxed.videoPackets[1].ptsUs)

        assertNotNull(demuxed.audioConfig)
        assertEquals(TsDemuxer.MIME_AUDIO_MPEG_L2, demuxed.audioConfig!!.mime)
        assertEquals(48_000, demuxed.audioConfig!!.sampleRate)
        assertEquals(2, demuxed.audioConfig!!.channelCount)
        assertEquals(1, demuxed.audioPackets.size)
        assertEquals(mp2Header.size, demuxed.audioPackets[0].data.size)
    }

    @Test
    fun `detects open-GOP I-slice and falls back when PAT PMT absent`() {
        // nalType=1 z pierwszym_mb=0 (bit 1) i slice_type=2 (ue=2 -> 011) => 1011_0000 = 0xB0
        val openGopSlice = byteArrayOf(0x00, 0x00, 0x01, 0x41, 0xB0.toByte(), 0x00)
        val vPkt = tsPacket(
            pid = 0x0200,
            pusi = true,
            payload = pesHeaderWithPts(0xE0, 180_000L) + openGopSlice,
        )
        val aPkt = tsPacket(
            pid = 0x0201,
            pusi = true,
            payload = pesHeaderWithPts(0xC0, 180_000L, pesPacketLen = 12) +
                byteArrayOf(0xFF.toByte(), 0xFD.toByte(), 0x84.toByte(), 0x00),
        )

        val demuxed = TsDemuxer.demux(vPkt + aPkt, includeAudio = true)
        assertEquals(0x0200, demuxed.videoPid)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, demuxed.videoMime)
        assertEquals(1, demuxed.videoPackets.size)
        assertTrue(demuxed.videoPackets[0].isKey)
        assertEquals(2_000_000L, demuxed.videoPackets[0].ptsUs)
        assertEquals(0x0201, demuxed.audioPid)
        assertEquals(1, demuxed.audioPackets.size)
    }

    @Test
    fun `parses ADTS AAC config and splits concatenated frames`() {
        val pat = buildPatPacket(pmtPid = 0x0100)
        val pmt = buildPmtPacket(pmtPid = 0x0100, listOf(0x1B to 0x0101, 0x0F to 0x0102))

        val adts1 = buildAdtsFrame(16, 0x11)
        val adts2 = buildAdtsFrame(20, 0x22)
        val combined = adts1 + adts2
        val aPkt = tsPacket(
            pid = 0x0102,
            pusi = true,
            payload = pesHeaderWithPts(0xC0, 90_000L, pesPacketLen = 3 + 5 + combined.size) + combined,
        )

        val demuxed = TsDemuxer.demux(pat + pmt + aPkt, includeAudio = true)
        val cfg = demuxed.audioConfig
        assertNotNull(cfg)
        assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC, cfg!!.mime)
        assertEquals(48_000, cfg.sampleRate)
        assertEquals(2, cfg.channelCount)
        assertTrue(cfg.isAdts)
        assertArrayEquals(byteArrayOf(0x11, 0x90.toByte()), cfg.csd0)

        val frames = TsDemuxer.splitAudioFrames(demuxed.audioPackets[0], cfg)
        assertEquals(2, frames.size)
        assertEquals(1_000_000L, frames[0].first)
        assertEquals(16, frames[0].second.size)
        assertEquals(1_000_000L + 1024L * 1_000_000L / 48_000L, frames[1].first)
        assertEquals(20, frames[1].second.size)
    }
}
