package pl.iptv.owntv.uinuvio.adskip

import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import kotlin.math.min

data class PesPacket(
    val ptsUs: Long,
    val data: ByteArray,
    val isKey: Boolean,
    val hasSps: Boolean,
)

data class AudioConfig(
    val mime: String,
    val sampleRate: Int,
    val channelCount: Int,
    val isAdts: Boolean,
    val csd0: ByteArray?,
)

data class DemuxedTs(
    val videoMime: String?,
    val videoPid: Int,
    val csd0: ByteArray?,
    val csd1: ByteArray?,
    val videoPackets: List<PesPacket>,
    val audioPid: Int,
    val audioConfig: AudioConfig?,
    val audioPackets: List<PesPacket>,
)

/**
 * Czysto-kotlinowy demuxer MPEG-TS (188 B) zastępujący [android.media.MediaExtractor],
 * który w Androidzie 11 zwraca `video/x-unknown` na krótko przyciętych buforach TS (`nPes = 2`).
 * Domyka otwarte bufory PES na EOF, parsuje PAT/PMT (z fallbackiem po `stream_id`),
 * wyciąga SPS/PPS/VPS oraz konfigurację audio (MP2/MP3, ADTS AAC, AC-3, E-AC-3).
 */
object TsDemuxer {
    private const val TS_PACKET_SIZE = 188
    private const val TS_SYNC_BYTE = 0x47
    private const val PTS_MODULO = 1L shl 33
    private const val PTS_HALF = 1L shl 32
    internal const val MIME_AUDIO_MPEG_L2 = "audio/mpeg-L2"

    private const val STREAM_TYPE_MPEG1_VIDEO = 0x01
    private const val STREAM_TYPE_MPEG2_VIDEO = 0x02
    private const val STREAM_TYPE_MPEG1_AUDIO = 0x03
    private const val STREAM_TYPE_MPEG2_AUDIO = 0x04
    private const val STREAM_TYPE_PRIVATE_DATA = 0x06
    private const val STREAM_TYPE_AAC_ADTS = 0x0F
    private const val STREAM_TYPE_H264 = 0x1B
    private const val STREAM_TYPE_HEVC = 0x24
    private const val STREAM_TYPE_AC3 = 0x81
    private const val STREAM_TYPE_EAC3 = 0x87

    private val ADTS_SAMPLE_RATES = intArrayOf(
        96_000, 88_200, 64_000, 48_000, 44_100, 32_000,
        24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350,
    )

    private val MPEG1_BITRATES_L2 = intArrayOf(
        0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384, 0,
    )
    private val MPEG1_BITRATES_L3 = intArrayOf(
        0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0,
    )
    private val MPEG2_BITRATES_L2_L3 = intArrayOf(
        0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0,
    )
    private val MPEG1_SAMPLE_RATES = intArrayOf(44_100, 48_000, 32_000, 0)
    private val MPEG2_SAMPLE_RATES = intArrayOf(22_050, 24_000, 16_000, 0)
    private val MPEG25_SAMPLE_RATES = intArrayOf(11_025, 12_000, 8_000, 0)

    private class PesAccumulator {
        val out = ByteArrayOutputStream(8192)
        var active = false
        var ptsUs = 0L
        var expectedEsLen = -1
    }

    private class PtsTracker {
        var initialized = false
        var lastRaw90k = 0L
        var lastUnwrapped90k = 0L

        fun toUs(pts90k: Long): Long {
            if (!initialized) {
                initialized = true
                lastRaw90k = pts90k
                lastUnwrapped90k = pts90k
            } else {
                var delta = pts90k - lastRaw90k
                if (delta < -PTS_HALF) delta += PTS_MODULO
                else if (delta > PTS_HALF) delta -= PTS_MODULO
                lastUnwrapped90k += delta
                lastRaw90k = pts90k
            }
            return lastUnwrapped90k * 1000L / 90L
        }
    }

    fun demux(data: ByteArray, includeAudio: Boolean = true): DemuxedTs {
        val startOffset = findSyncOffset(data)
        if (startOffset < 0) {
            return DemuxedTs(null, -1, null, null, emptyList(), -1, null, emptyList())
        }

        var pmtPid = -1
        val pmtBuf = ByteArrayOutputStream(512)
        var pmtExpectedLen = -1
        var pmtCollecting = false
        var pmtParsed = false

        var videoPid = -1
        var videoMime: String? = null
        var audioPid = -1
        var audioMime: String? = null

        var csd0: ByteArray? = null
        var csd1: ByteArray? = null
        var hevcVps: ByteArray? = null
        var hevcSps: ByteArray? = null
        var hevcPps: ByteArray? = null

        val videoPackets = ArrayList<PesPacket>(64)
        val audioPackets = ArrayList<PesPacket>(128)
        val videoAcc = PesAccumulator()
        val audioAcc = PesAccumulator()
        val ptsTracker = PtsTracker()
        var lastVideoPtsUs = 0L
        var lastAudioPtsUs = 0L

        fun flushVideo() {
            if (!videoAcc.active) return
            val raw = videoAcc.out.toByteArray()
            videoAcc.out.reset()
            videoAcc.active = false
            if (raw.isEmpty()) return

            val mime = videoMime ?: MediaFormat.MIMETYPE_VIDEO_AVC
            var isKey = false
            var hasSps = false
            if (mime == MediaFormat.MIMETYPE_VIDEO_HEVC) {
                val info = scanHevcNals(raw)
                isKey = info.isKey
                hasSps = info.sps != null
                if (hevcVps == null && info.vps != null) hevcVps = info.vps
                if (hevcSps == null && info.sps != null) hevcSps = info.sps
                if (hevcPps == null && info.pps != null) hevcPps = info.pps
                if (csd0 == null && hevcVps != null && hevcSps != null && hevcPps != null) {
                    csd0 = concatArrays(hevcVps!!, hevcSps!!, hevcPps!!)
                } else if (csd0 == null && hevcSps != null && hevcPps != null) {
                    csd0 = concatArrays(hevcSps!!, hevcPps!!)
                }
            } else {
                val info = scanH264Nals(raw)
                isKey = info.isKey
                hasSps = info.sps != null
                if (csd0 == null && info.sps != null) csd0 = info.sps
                if (csd1 == null && info.pps != null) csd1 = info.pps
            }
            videoPackets.add(PesPacket(ptsUs = videoAcc.ptsUs, data = raw, isKey = isKey, hasSps = hasSps))
        }

        fun flushAudio() {
            if (!audioAcc.active) return
            var raw = audioAcc.out.toByteArray()
            audioAcc.out.reset()
            audioAcc.active = false
            if (raw.isEmpty()) return
            val exp = audioAcc.expectedEsLen
            if (exp in 1 until raw.size) {
                raw = raw.copyOf(exp)
            }
            audioPackets.add(PesPacket(ptsUs = audioAcc.ptsUs, data = raw, isKey = false, hasSps = false))
        }

        var pos = startOffset
        while (pos + TS_PACKET_SIZE <= data.size) {
            if ((data[pos].toInt() and 0xFF) != TS_SYNC_BYTE) {
                val nextSync = findSyncOffset(data, pos + 1)
                if (nextSync < 0) break
                pos = nextSync
                continue
            }

            val b1 = data[pos + 1].toInt() and 0xFF
            val b2 = data[pos + 2].toInt() and 0xFF
            val tei = (b1 and 0x80) != 0
            val pusi = (b1 and 0x40) != 0
            val pid = ((b1 and 0x1F) shl 8) or b2
            val afc = (data[pos + 3].toInt() ushr 4) and 0x03

            if (!tei && (afc and 1) != 0) {
                val payloadOff = payloadStartOffset(data, pos, afc)
                if (payloadOff >= 0) {
                    val payloadLen = pos + TS_PACKET_SIZE - payloadOff

                    if (pid == 0x0000 && pusi) {
                        val parsedPmtPid = parsePat(data, payloadOff, payloadLen)
                        if (parsedPmtPid > 0 && pmtPid != parsedPmtPid) {
                            pmtPid = parsedPmtPid
                        }
                    } else if (pmtPid > 0 && pid == pmtPid && !pmtParsed) {
                        if (pusi && payloadLen >= 1) {
                            val pointer = data[payloadOff].toInt() and 0xFF
                            val secStart = payloadOff + 1 + pointer
                            if (secStart + 3 <= pos + TS_PACKET_SIZE) {
                                val secLen = ((data[secStart + 1].toInt() and 0x0F) shl 8) or
                                    (data[secStart + 2].toInt() and 0xFF)
                                pmtBuf.reset()
                                val avail = pos + TS_PACKET_SIZE - secStart
                                pmtBuf.write(data, secStart, avail)
                                pmtExpectedLen = 3 + secLen
                                pmtCollecting = true
                            }
                        } else if (pmtCollecting) {
                            pmtBuf.write(data, payloadOff, payloadLen)
                        }
                        if (pmtCollecting && pmtExpectedLen > 0 && pmtBuf.size() >= pmtExpectedLen) {
                            val sec = pmtBuf.toByteArray()
                            val pmt = parsePmt(sec, min(sec.size, pmtExpectedLen))
                            if (pmt != null) {
                                if (pmt.videoPid > 0) {
                                    videoPid = pmt.videoPid
                                    videoMime = pmt.videoMime
                                }
                                if (includeAudio && pmt.audioPid > 0) {
                                    audioPid = pmt.audioPid
                                    audioMime = pmt.audioMime
                                }
                                pmtParsed = true
                            }
                            pmtCollecting = false
                        }
                    } else if (pid != 0x1FFF && pid != 0x0000 && pid != pmtPid) {
                        // Fallback wykrywania PID po nagłówku PES gdy brak PAT/PMT
                        if (pusi && hasPesStartCode(data, payloadOff, payloadLen)) {
                            val streamId = data[payloadOff + 3].toInt() and 0xFF
                            if (videoPid == -1 && streamId in 0xE0..0xEF) {
                                videoPid = pid
                                if (videoMime == null) videoMime = MediaFormat.MIMETYPE_VIDEO_AVC
                            } else if (includeAudio && audioPid == -1) {
                                if (streamId in 0xC0..0xDF) {
                                    audioPid = pid
                                    if (audioMime == null) audioMime = MIME_AUDIO_MPEG_L2
                                } else if (streamId == 0xBD && containsAc3Sync(data, payloadOff, payloadLen)) {
                                    audioPid = pid
                                    if (audioMime == null) audioMime = MediaFormat.MIMETYPE_AUDIO_AC3
                                }
                            }
                        }

                        if (pid == videoPid) {
                            feedPesPacket(
                                acc = videoAcc,
                                data = data,
                                payloadOff = payloadOff,
                                payloadLen = payloadLen,
                                pusi = pusi,
                                fallbackPtsUs = lastVideoPtsUs,
                                ptsTracker = ptsTracker,
                                onFlush = ::flushVideo,
                                onPtsUpdated = { lastVideoPtsUs = it },
                            )
                        } else if (includeAudio && pid == audioPid) {
                            feedPesPacket(
                                acc = audioAcc,
                                data = data,
                                payloadOff = payloadOff,
                                payloadLen = payloadLen,
                                pusi = pusi,
                                fallbackPtsUs = lastAudioPtsUs,
                                ptsTracker = ptsTracker,
                                onFlush = ::flushAudio,
                                onPtsUpdated = { lastAudioPtsUs = it },
                            )
                        }
                    }
                }
            }

            pos += TS_PACKET_SIZE
        }

        // Bezwarunkowe domknięcie otwartych PES na EOF
        flushVideo()
        if (includeAudio) {
            flushAudio()
        }

        val audioConfig = if (includeAudio && audioPackets.isNotEmpty()) {
            detectAudioConfig(audioMime, audioPackets)
        } else {
            null
        }

        return DemuxedTs(
            videoMime = videoMime,
            videoPid = videoPid,
            csd0 = csd0,
            csd1 = csd1,
            videoPackets = videoPackets,
            audioPid = audioPid,
            audioConfig = audioConfig,
            audioPackets = audioPackets,
        )
    }

    /**
     * Dzieli sklejone ramki audio wewnątrz pojedynczego pakietu PES (ADTS AAC lub MPEG Layer II/III),
     * podnosząc PTS proporcjonalnie do czasu trwania ramki. W przypadku rozbieżności zwraca surowy PES.
     */
    fun splitAudioFrames(pkt: PesPacket, cfg: AudioConfig): List<Pair<Long, ByteArray>> {
        val buf = pkt.data
        if (buf.isEmpty()) return emptyList()

        if (cfg.isAdts) {
            val frames = ArrayList<Pair<Long, ByteArray>>(4)
            var off = 0
            var pts = pkt.ptsUs
            val frameUs = 1024L * 1_000_000L / cfg.sampleRate.coerceAtLeast(8_000)
            while (off + 7 <= buf.size) {
                val b0 = buf[off].toInt() and 0xFF
                val b1 = buf[off + 1].toInt() and 0xFF
                if (b0 != 0xFF || (b1 and 0xF6) != 0xF0) break
                val b3 = buf[off + 3].toInt() and 0xFF
                val b4 = buf[off + 4].toInt() and 0xFF
                val b5 = buf[off + 5].toInt() and 0xFF
                val frameLen = ((b3 and 0x03) shl 11) or (b4 shl 3) or ((b5 ushr 5) and 0x07)
                if (frameLen < 7 || off + frameLen > buf.size) break
                frames.add(pts to buf.copyOfRange(off, off + frameLen))
                off += frameLen
                pts += frameUs
            }
            if (off == buf.size && frames.isNotEmpty()) return frames
            return listOf(pkt.ptsUs to buf)
        }

        if (cfg.mime == MIME_AUDIO_MPEG_L2 || cfg.mime == MediaFormat.MIMETYPE_AUDIO_MPEG) {
            val frames = ArrayList<Pair<Long, ByteArray>>(8)
            var off = 0
            var pts = pkt.ptsUs
            while (off + 4 <= buf.size) {
                val hdr = parseMpegAudioHeader(buf, off) ?: break
                val frameLen = hdr.frameBytes
                if (frameLen <= 0 || off + frameLen > buf.size) break
                frames.add(pts to buf.copyOfRange(off, off + frameLen))
                off += frameLen
                pts += hdr.samplesPerFrame.toLong() * 1_000_000L / hdr.sampleRate
            }
            if (off == buf.size && frames.isNotEmpty()) return frames
            return listOf(pkt.ptsUs to buf)
        }

        return listOf(pkt.ptsUs to buf)
    }

    private inline fun feedPesPacket(
        acc: PesAccumulator,
        data: ByteArray,
        payloadOff: Int,
        payloadLen: Int,
        pusi: Boolean,
        fallbackPtsUs: Long,
        ptsTracker: PtsTracker,
        onFlush: () -> Unit,
        onPtsUpdated: (Long) -> Unit,
    ) {
        if (pusi) {
            onFlush()
            if (!hasPesStartCode(data, payloadOff, payloadLen) || payloadLen < 9) {
                acc.active = false
                return
            }
            val pesPacketLen = ((data[payloadOff + 4].toInt() and 0xFF) shl 8) or
                (data[payloadOff + 5].toInt() and 0xFF)
            val ptsDtsFlags = (data[payloadOff + 7].toInt() ushr 6) and 0x03
            val headerDataLen = data[payloadOff + 8].toInt() and 0xFF
            val esRel = 9 + headerDataLen
            if (esRel > payloadLen) {
                acc.active = false
                return
            }
            val ptsUs = if ((ptsDtsFlags and 0x02) != 0 && payloadLen >= 14 && headerDataLen >= 5) {
                val rawPts = parsePts33(data, payloadOff + 9)
                if (rawPts >= 0L) ptsTracker.toUs(rawPts) else fallbackPtsUs
            } else {
                fallbackPtsUs
            }
            onPtsUpdated(ptsUs)
            acc.active = true
            acc.ptsUs = ptsUs
            acc.expectedEsLen = if (pesPacketLen > 0) (pesPacketLen - 3 - headerDataLen).coerceAtLeast(-1) else -1
            acc.out.reset()
            val esStart = payloadOff + esRel
            val esLen = payloadLen - esRel
            if (esLen > 0) acc.out.write(data, esStart, esLen)
        } else if (acc.active && payloadLen > 0) {
            acc.out.write(data, payloadOff, payloadLen)
        }
    }

    private fun findSyncOffset(data: ByteArray, from: Int = 0): Int {
        var i = from.coerceAtLeast(0)
        while (i < data.size) {
            if ((data[i].toInt() and 0xFF) == TS_SYNC_BYTE) {
                if (i + TS_PACKET_SIZE >= data.size || (data[i + TS_PACKET_SIZE].toInt() and 0xFF) == TS_SYNC_BYTE) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun payloadStartOffset(data: ByteArray, pktPos: Int, afc: Int): Int {
        if ((afc and 1) == 0) return -1
        val off = if ((afc and 2) != 0) {
            val afLen = data[pktPos + 4].toInt() and 0xFF
            5 + afLen
        } else {
            4
        }
        return if (off < TS_PACKET_SIZE) pktPos + off else -1
    }

    private fun hasPesStartCode(data: ByteArray, off: Int, len: Int): Boolean =
        len >= 4 &&
            data[off] == 0.toByte() &&
            data[off + 1] == 0.toByte() &&
            data[off + 2] == 1.toByte()

    private fun containsAc3Sync(data: ByteArray, off: Int, len: Int): Boolean {
        val end = off + len - 1
        var i = off
        while (i < end) {
            if ((data[i].toInt() and 0xFF) == 0x0B && (data[i + 1].toInt() and 0xFF) == 0x77) {
                return true
            }
            i++
        }
        return false
    }

    private fun parsePts33(data: ByteArray, off: Int): Long {
        val b0 = data[off].toInt() and 0xFF
        val b1 = data[off + 1].toInt() and 0xFF
        val b2 = data[off + 2].toInt() and 0xFF
        val b3 = data[off + 3].toInt() and 0xFF
        val b4 = data[off + 4].toInt() and 0xFF
        if ((b0 and 0x01) == 0 || (b2 and 0x01) == 0 || (b4 and 0x01) == 0) return -1L
        return (((b0.toLong() ushr 1) and 0x07L) shl 30) or
            (b1.toLong() shl 22) or
            (((b2.toLong() ushr 1) and 0x7FL) shl 15) or
            (b3.toLong() shl 7) or
            ((b4.toLong() ushr 1) and 0x7FL)
    }

    private fun parsePat(data: ByteArray, payloadOff: Int, payloadLen: Int): Int {
        if (payloadLen < 1) return -1
        val pointer = data[payloadOff].toInt() and 0xFF
        val sec = payloadOff + 1 + pointer
        val pktEnd = payloadOff + payloadLen
        if (sec + 8 > pktEnd) return -1
        if ((data[sec].toInt() and 0xFF) != 0x00) return -1
        val secLen = ((data[sec + 1].toInt() and 0x0F) shl 8) or (data[sec + 2].toInt() and 0xFF)
        val entriesEnd = min(pktEnd, sec + 3 + secLen - 4)
        var p = sec + 8
        while (p + 4 <= entriesEnd) {
            val progNum = ((data[p].toInt() and 0xFF) shl 8) or (data[p + 1].toInt() and 0xFF)
            val pid = ((data[p + 2].toInt() and 0x1F) shl 8) or (data[p + 3].toInt() and 0xFF)
            if (progNum != 0) return pid
            p += 4
        }
        return -1
    }

    private data class PmtInfo(
        val videoPid: Int,
        val videoMime: String?,
        val audioPid: Int,
        val audioMime: String?,
    )

    private fun parsePmt(sec: ByteArray, totalLen: Int): PmtInfo? {
        if (totalLen < 12) return null
        if ((sec[0].toInt() and 0xFF) != 0x02) return null
        val programInfoLen = ((sec[10].toInt() and 0x0F) shl 8) or (sec[11].toInt() and 0xFF)
        val end = min(totalLen - 4, sec.size)
        var pos = 12 + programInfoLen
        if (pos > end) return null

        var videoPid = -1
        var videoMime: String? = null
        var audioPid = -1
        var audioMime: String? = null

        while (pos + 5 <= end) {
            val streamType = sec[pos].toInt() and 0xFF
            val elemPid = ((sec[pos + 1].toInt() and 0x1F) shl 8) or (sec[pos + 2].toInt() and 0xFF)
            val esInfoLen = ((sec[pos + 3].toInt() and 0x0F) shl 8) or (sec[pos + 4].toInt() and 0xFF)
            val descStart = pos + 5
            val nextPos = min(end, descStart + esInfoLen)

            when (streamType) {
                STREAM_TYPE_H264 -> if (videoPid == -1) {
                    videoPid = elemPid
                    videoMime = MediaFormat.MIMETYPE_VIDEO_AVC
                }
                STREAM_TYPE_HEVC -> if (videoPid == -1) {
                    videoPid = elemPid
                    videoMime = MediaFormat.MIMETYPE_VIDEO_HEVC
                }
                STREAM_TYPE_MPEG1_VIDEO, STREAM_TYPE_MPEG2_VIDEO -> if (videoPid == -1) {
                    videoPid = elemPid
                    videoMime = MediaFormat.MIMETYPE_VIDEO_MPEG2
                }
                STREAM_TYPE_MPEG1_AUDIO, STREAM_TYPE_MPEG2_AUDIO -> if (audioPid == -1) {
                    audioPid = elemPid
                    audioMime = MIME_AUDIO_MPEG_L2
                }
                STREAM_TYPE_AAC_ADTS -> if (audioPid == -1) {
                    audioPid = elemPid
                    audioMime = MediaFormat.MIMETYPE_AUDIO_AAC
                }
                STREAM_TYPE_AC3 -> if (audioPid == -1) {
                    audioPid = elemPid
                    audioMime = MediaFormat.MIMETYPE_AUDIO_AC3
                }
                STREAM_TYPE_EAC3 -> if (audioPid == -1) {
                    audioPid = elemPid
                    audioMime = MediaFormat.MIMETYPE_AUDIO_EAC3
                }
                STREAM_TYPE_PRIVATE_DATA -> if (audioPid == -1) {
                    val privMime = detectDvbPrivateAudioMime(sec, descStart, nextPos)
                    if (privMime != null) {
                        audioPid = elemPid
                        audioMime = privMime
                    }
                }
            }
            pos = nextPos
        }

        return if (videoPid != -1 || audioPid != -1) {
            PmtInfo(videoPid, videoMime, audioPid, audioMime)
        } else {
            null
        }
    }

    private fun detectDvbPrivateAudioMime(sec: ByteArray, start: Int, end: Int): String? {
        var d = start
        while (d + 2 <= end) {
            val tag = sec[d].toInt() and 0xFF
            val len = sec[d + 1].toInt() and 0xFF
            val bodyStart = d + 2
            val bodyEnd = min(end, bodyStart + len)
            if (tag == 0x6A) return MediaFormat.MIMETYPE_AUDIO_AC3
            if (tag == 0x7A) return MediaFormat.MIMETYPE_AUDIO_EAC3
            if (tag == 0x05 && bodyEnd - bodyStart >= 4) {
                val id = String(sec, bodyStart, 4, Charsets.US_ASCII)
                if (id == "AC-3") return MediaFormat.MIMETYPE_AUDIO_AC3
                if (id == "EAC3") return MediaFormat.MIMETYPE_AUDIO_EAC3
            }
            d = bodyEnd
        }
        return null
    }

    private data class H264NalInfo(
        val isKey: Boolean,
        val sps: ByteArray?,
        val pps: ByteArray?,
    )

    private fun scanH264Nals(data: ByteArray): H264NalInfo {
        var isKey = false
        var sps: ByteArray? = null
        var pps: ByteArray? = null

        val nals = findAnnexBNals(data)
        for (nal in nals) {
            val nalType = data[nal.nalStart].toInt() and 0x1F
            when (nalType) {
                7 -> if (sps == null) sps = toFourByteAnnexB(data, nal.nalStart, nal.nalEnd)
                8 -> if (pps == null) pps = toFourByteAnnexB(data, nal.nalStart, nal.nalEnd)
                5 -> isKey = true
                1 -> if (!isKey) {
                    val sliceType = parseH264SliceType(data, nal.nalStart + 1, nal.nalEnd)
                    if (sliceType == 2 || sliceType == 7) isKey = true
                }
            }
        }
        return H264NalInfo(isKey = isKey, sps = sps, pps = pps)
    }

    private data class HevcNalInfo(
        val isKey: Boolean,
        val vps: ByteArray?,
        val sps: ByteArray?,
        val pps: ByteArray?,
    )

    private fun scanHevcNals(data: ByteArray): HevcNalInfo {
        var isKey = false
        var vps: ByteArray? = null
        var sps: ByteArray? = null
        var pps: ByteArray? = null

        val nals = findAnnexBNals(data)
        for (nal in nals) {
            val nalType = (data[nal.nalStart].toInt() ushr 1) and 0x3F
            when (nalType) {
                32 -> if (vps == null) vps = toFourByteAnnexB(data, nal.nalStart, nal.nalEnd)
                33 -> if (sps == null) sps = toFourByteAnnexB(data, nal.nalStart, nal.nalEnd)
                34 -> if (pps == null) pps = toFourByteAnnexB(data, nal.nalStart, nal.nalEnd)
                in 16..21 -> isKey = true
            }
        }
        return HevcNalInfo(isKey = isKey, vps = vps, sps = sps, pps = pps)
    }

    private data class NalSlice(val nalStart: Int, val nalEnd: Int)

    private fun findAnnexBNals(data: ByteArray): List<NalSlice> {
        val starts = ArrayList<Pair<Int, Int>>(8) // (scStart, nalStart)
        var i = 0
        val limit = data.size - 3
        while (i <= limit) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                if (data[i + 2] == 1.toByte()) {
                    if (i + 3 < data.size) {
                        val scStart = if (i > 0 && data[i - 1] == 0.toByte()) i - 1 else i
                        if (starts.isEmpty() || starts.last().second != i + 3) {
                            starts.add(scStart to i + 3)
                        }
                    }
                    i += 3
                    continue
                } else if (i + 4 < data.size && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                    starts.add(i to i + 4)
                    i += 4
                    continue
                }
            }
            i++
        }
        if (starts.isEmpty()) return emptyList()
        val res = ArrayList<NalSlice>(starts.size)
        for (idx in starts.indices) {
            val nalStart = starts[idx].second
            val nalEnd = if (idx + 1 < starts.size) starts[idx + 1].first else data.size
            if (nalStart < nalEnd) res.add(NalSlice(nalStart, nalEnd))
        }
        return res
    }

    private fun toFourByteAnnexB(data: ByteArray, nalStart: Int, nalEnd: Int): ByteArray {
        val len = nalEnd - nalStart
        val out = ByteArray(4 + len)
        out[2] = 0
        out[3] = 1
        out[0] = 0
        out[1] = 0
        System.arraycopy(data, nalStart, out, 4, len)
        return out
    }

    private fun concatArrays(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, pos, p.size)
            pos += p.size
        }
        return out
    }

    /** Usuwa bajty zapobiegania emulacji `00 00 03` i odczytuje `slice_type` (drugie `ue(v)`). */
    private fun parseH264SliceType(data: ByteArray, start: Int, end: Int): Int? {
        val rbsp = ByteArray(min(16, end - start))
        var rLen = 0
        var zeros = 0
        var i = start
        while (i < end && rLen < rbsp.size) {
            val b = data[i].toInt() and 0xFF
            if (zeros == 2 && b == 0x03) {
                zeros = 0
                i++
                continue
            }
            rbsp[rLen++] = b.toByte()
            zeros = if (b == 0) zeros + 1 else 0
            i++
        }
        if (rLen == 0) return null

        var bitPos = 0
        val maxBit = rLen * 8
        fun readBit(): Int? {
            if (bitPos >= maxBit) return null
            val v = (rbsp[bitPos ushr 3].toInt() ushr (7 - (bitPos and 7))) and 1
            bitPos++
            return v
        }
        fun readUe(): Int? {
            var lz = 0
            while (true) {
                val bit = readBit() ?: return null
                if (bit == 1) break
                lz++
                if (lz > 16) return null
            }
            var acc = (1 shl lz) - 1
            var rem = 0
            for (k in 0 until lz) {
                val bit = readBit() ?: return null
                rem = (rem shl 1) or bit
            }
            return acc + rem
        }
        readUe() ?: return null // first_mb_in_slice
        return readUe()         // slice_type
    }

    private fun detectAudioConfig(pmtMime: String?, audioPackets: List<PesPacket>): AudioConfig {
        val first = audioPackets.firstOrNull { it.data.isNotEmpty() }?.data ?: ByteArray(0)
        val mime = pmtMime ?: MIME_AUDIO_MPEG_L2

        if (mime == MediaFormat.MIMETYPE_AUDIO_AAC || hasAdtsHeader(first)) {
            val adts = parseAdtsHeader(first)
            if (adts != null) return adts
            return AudioConfig(
                mime = MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate = 48_000,
                channelCount = 2,
                isAdts = true,
                csd0 = buildAacCsd0(2, 3, 2),
            )
        }

        if (mime == MIME_AUDIO_MPEG_L2 || mime == MediaFormat.MIMETYPE_AUDIO_MPEG) {
            val hdr = findMpegAudioHeader(first)
            if (hdr != null) {
                return AudioConfig(
                    mime = hdr.mime,
                    sampleRate = hdr.sampleRate,
                    channelCount = hdr.channelCount,
                    isAdts = false,
                    csd0 = null,
                )
            }
            return AudioConfig(mime = mime, sampleRate = 48_000, channelCount = 2, isAdts = false, csd0 = null)
        }

        if (mime == MediaFormat.MIMETYPE_AUDIO_AC3 || mime == MediaFormat.MIMETYPE_AUDIO_EAC3) {
            return AudioConfig(mime = mime, sampleRate = 48_000, channelCount = 2, isAdts = false, csd0 = null)
        }

        return AudioConfig(mime = mime, sampleRate = 48_000, channelCount = 2, isAdts = false, csd0 = null)
    }

    private fun hasAdtsHeader(data: ByteArray): Boolean =
        data.size >= 7 && (data[0].toInt() and 0xFF) == 0xFF && (data[1].toInt() and 0xF6) == 0xF0

    private fun parseAdtsHeader(data: ByteArray): AudioConfig? {
        for (i in 0..data.size - 7) {
            if ((data[i].toInt() and 0xFF) == 0xFF && (data[i + 1].toInt() and 0xF6) == 0xF0) {
                val b2 = data[i + 2].toInt() and 0xFF
                val b3 = data[i + 3].toInt() and 0xFF
                val profileMinus1 = (b2 ushr 6) and 0x03
                val freqIdx = (b2 ushr 2) and 0x0F
                val chanCfg = ((b2 and 0x01) shl 2) or ((b3 ushr 6) and 0x03)
                val sr = ADTS_SAMPLE_RATES.getOrNull(freqIdx) ?: 48_000
                val channels = if (chanCfg in 1..7) chanCfg else 2
                val audioObjType = profileMinus1 + 1
                val csd0 = buildAacCsd0(audioObjType, freqIdx, chanCfg)
                return AudioConfig(
                    mime = MediaFormat.MIMETYPE_AUDIO_AAC,
                    sampleRate = sr,
                    channelCount = channels,
                    isAdts = true,
                    csd0 = csd0,
                )
            }
        }
        return null
    }

    private fun buildAacCsd0(audioObjectType: Int, freqIdx: Int, chanCfg: Int): ByteArray {
        val aot = audioObjectType.coerceIn(1, 31)
        val fi = freqIdx.coerceIn(0, 12)
        val ch = chanCfg.coerceIn(1, 7)
        val b0 = ((aot shl 3) or (fi ushr 1)) and 0xFF
        val b1 = (((fi and 0x01) shl 7) or (ch shl 3)) and 0xFF
        return byteArrayOf(b0.toByte(), b1.toByte())
    }

    private data class MpegAudioHeader(
        val mime: String,
        val sampleRate: Int,
        val channelCount: Int,
        val frameBytes: Int,
        val samplesPerFrame: Int,
    )

    private fun findMpegAudioHeader(data: ByteArray): MpegAudioHeader? {
        for (i in 0..data.size - 4) {
            val h = parseMpegAudioHeader(data, i)
            if (h != null) return h
        }
        return null
    }

    private fun parseMpegAudioHeader(data: ByteArray, off: Int): MpegAudioHeader? {
        if (off + 4 > data.size) return null
        val b0 = data[off].toInt() and 0xFF
        val b1 = data[off + 1].toInt() and 0xFF
        val b2 = data[off + 2].toInt() and 0xFF
        val b3 = data[off + 3].toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return null

        val versionBits = (b1 ushr 3) and 0x03 // 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5
        val layerBits = (b1 ushr 1) and 0x03   // 2 = Layer II, 1 = Layer III
        val bitrateIdx = (b2 ushr 4) and 0x0F
        val srIdx = (b2 ushr 2) and 0x03
        val padding = (b2 ushr 1) and 0x01
        val mode = (b3 ushr 6) and 0x03

        if (versionBits == 1 || (layerBits != 1 && layerBits != 2) || bitrateIdx == 0 || bitrateIdx == 15 || srIdx == 3) {
            return null
        }

        val sr = when (versionBits) {
            3 -> MPEG1_SAMPLE_RATES[srIdx]
            2 -> MPEG2_SAMPLE_RATES[srIdx]
            else -> MPEG25_SAMPLE_RATES[srIdx]
        }
        if (sr <= 0) return null

        val bitrateKbps = when {
            versionBits == 3 && layerBits == 2 -> MPEG1_BITRATES_L2[bitrateIdx]
            versionBits == 3 && layerBits == 1 -> MPEG1_BITRATES_L3[bitrateIdx]
            else -> MPEG2_BITRATES_L2_L3[bitrateIdx]
        }
        if (bitrateKbps <= 0) return null

        val mime = if (layerBits == 2) MIME_AUDIO_MPEG_L2 else MediaFormat.MIMETYPE_AUDIO_MPEG
        val channels = if (mode == 3) 1 else 2
        val samplesPerFrame = if (layerBits == 1 && versionBits != 3) 576 else 1152
        val coeff = if (layerBits == 1 && versionBits != 3) 72 else 144
        val frameBytes = coeff * bitrateKbps * 1000 / sr + padding

        return MpegAudioHeader(
            mime = mime,
            sampleRate = sr,
            channelCount = channels,
            frameBytes = frameBytes,
            samplesPerFrame = samplesPerFrame,
        )
    }
}
