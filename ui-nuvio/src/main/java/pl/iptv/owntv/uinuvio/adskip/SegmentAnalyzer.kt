package pl.iptv.owntv.uinuvio.adskip

import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

data class KeyframeExtractionResult(
    val firstKeyPtsUs: Long,
    val keyframes: List<Pair<Double, FloatArray>>,
    val elapsedMs: Long,
)

data class SilenceAndBlackResult(
    val silence: List<TimeRange>,
    val black: List<TimeRange>,
    val silenceMs: Long,
    val blackMs: Long,
)

/**
 * Analizator pełnego fragmentu TS dla granicy AdSkip (Etap A z `03_ANDROID_DEKODOWANIE.md`):
 * 1. [extractKeyframes] – tanie dekodowanie wszystkich klatek kluczowych do lumy 384×216 (przez [TsDemuxer]).
 * 2. [analyzeSilenceAndBlack] – cisza (-45 dB, >= 0.2 s) i czerń (192×108 TV range, >= 0.04 s)
 *    ograniczone do dokładnego okna `[windowStartSec, windowEndSec]`.
 */
object SegmentAnalyzer {
    private const val TAG = "ForkAdSkip"
    private const val TIMEOUT_US = 10_000L
    private const val SILENCE_THRESHOLD_INT16 = 184 // 10^(-45/20) * 32768 ~= 184.26
    private const val SILENCE_MIN_SEC = 0.2
    private const val BLACK_W = 192
    private const val BLACK_H = 108
    private const val BLACK_PIXEL_Y_MAX = 37.9f
    private const val BLACK_FRAME_MIN_PIXELS = (0.92 * BLACK_W * BLACK_H).toInt() // 19077
    private const val BLACK_MIN_SEC = 0.04

    fun extractKeyframes(tsBytes: ByteArray): KeyframeExtractionResult {
        val t0 = System.currentTimeMillis()
        if (tsBytes.isEmpty()) return KeyframeExtractionResult(0L, emptyList(), 0L)

        val demuxed = TsDemuxer.demux(tsBytes, includeAudio = false)
        val format = KeyframeDecoder.buildVideoFormat(demuxed)
        if (demuxed.videoPackets.isEmpty() || format == null) {
            return KeyframeExtractionResult(0L, emptyList(), System.currentTimeMillis() - t0)
        }

        val rawKeyIndices = demuxed.videoPackets.indices.filter { demuxed.videoPackets[it].isKey }
        val keyIndices = rawKeyIndices.ifEmpty { listOf(0) }
        val firstKeyPtsUs = demuxed.videoPackets[keyIndices[0]].ptsUs

        var codec: MediaCodec? = null
        try {
            codec = KeyframeDecoder.createSoftwareDecoder(format)
            codec.configure(format, null, null, 0)
            codec.start()

            val outFrames = ArrayList<Pair<Double, FloatArray>>(keyIndices.size)
            val info = MediaCodec.BufferInfo()
            val pkts = demuxed.videoPackets

            for (ki in keyIndices) {
                val pkt = pkts[ki]
                val payload = KeyframeDecoder.withInlineCsdIfNeeded(pkt, demuxed)

                if (!queueSinglePacket(codec, payload, pkt.ptsUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)) {
                    continue
                }

                // Drugie pole PAFF tuż po kluczu
                if (ki + 1 < pkts.size && !pkts[ki + 1].isKey) {
                    val paff = pkts[ki + 1]
                    val dt = paff.ptsUs - pkt.ptsUs
                    if (dt in 0L..35_000L) {
                        queueSinglePacket(codec, paff.data, paff.ptsUs, 0)
                    }
                }

                // Wymuś wyjście bieżącej klatki przez EOS
                val eosIdx = dequeueInputBlocking(codec)
                if (eosIdx >= 0) {
                    codec.queueInputBuffer(eosIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }

                var gotFrame = false
                var eosReached = false
                var spin = 0
                while (!eosReached && spin < 200) {
                    spin++
                    val outIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (outIdx >= 0) {
                        if (info.size > 0 && !gotFrame) {
                            val img = codec.getOutputImage(outIdx)
                            if (img != null) {
                                try {
                                    val isFull = KeyframeDecoder.isFullColorRange(codec.outputFormat, format)
                                    val luma = KeyframeDecoder.imageToLuma(img, AdSkipMath.W, AdSkipMath.H, expandTvRange = !isFull)
                                    val relSec = (pkt.ptsUs - firstKeyPtsUs) / 1_000_000.0
                                    outFrames.add(relSec to luma)
                                    gotFrame = true
                                } finally {
                                    img.close()
                                }
                            }
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) eosReached = true
                        codec.releaseOutputBuffer(outIdx, false)
                    }
                }

                try {
                    codec.flush()
                } catch (_: Throwable) {
                    runCatching { codec.stop() }
                    codec.configure(format, null, null, 0)
                    codec.start()
                }
            }

            // Sortowanie stabilne po czasie (zdublowane PTS zachowują kolejność dekodowania)
            val sorted = outFrames.sortedBy { it.first }
            return KeyframeExtractionResult(
                firstKeyPtsUs = firstKeyPtsUs,
                keyframes = sorted,
                elapsedMs = System.currentTimeMillis() - t0,
            )
        } catch (t: Throwable) {
            Log.w(
                TAG,
                "extractKeyframes failed (bytes=${tsBytes.size} mime=${demuxed.videoMime} " +
                    "pkts=${demuxed.videoPackets.size}): ${t.javaClass.simpleName}: ${t.message}",
            )
            return KeyframeExtractionResult(firstKeyPtsUs, emptyList(), System.currentTimeMillis() - t0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    fun analyzeSilenceAndBlack(
        tsBytes: ByteArray,
        firstKeyPtsUs: Long,
        windowStartSec: Double,
        windowEndSec: Double,
        enableBlack: Boolean,
    ): SilenceAndBlackResult {
        if (tsBytes.isEmpty()) return SilenceAndBlackResult(emptyList(), emptyList(), 0L, 0L)
        val demuxed = TsDemuxer.demux(tsBytes, includeAudio = true)
        val (silence, silenceMs) = analyzeSilence(demuxed, firstKeyPtsUs, windowStartSec, windowEndSec)
        val (black, blackMs) = if (enableBlack) {
            analyzeBlack(demuxed, firstKeyPtsUs, windowStartSec, windowEndSec)
        } else {
            emptyList<TimeRange>() to 0L
        }
        return SilenceAndBlackResult(
            silence = silence,
            black = black,
            silenceMs = silenceMs,
            blackMs = blackMs,
        )
    }

    private fun analyzeSilence(
        demuxed: DemuxedTs,
        firstKeyPtsUs: Long,
        windowStartSec: Double,
        windowEndSec: Double,
    ): Pair<List<TimeRange>, Long> {
        val t0 = System.currentTimeMillis()
        val cfg = demuxed.audioConfig
        if (cfg == null || demuxed.audioPackets.isEmpty()) {
            return emptyList<TimeRange>() to (System.currentTimeMillis() - t0)
        }

        val format = MediaFormat.createAudioFormat(cfg.mime, cfg.sampleRate, cfg.channelCount)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65_536)
        if (cfg.isAdts) {
            format.setInteger(MediaFormat.KEY_IS_ADTS, 1)
            cfg.csd0?.let { format.setByteBuffer("csd-0", ByteBuffer.wrap(it)) }
        }

        var codec: MediaCodec? = null
        try {
            codec = createAudioDecoder(cfg.mime)
            if (codec == null) {
                return emptyList<TimeRange>() to (System.currentTimeMillis() - t0)
            }
            codec.configure(format, null, null, 0)
            codec.start()

            val startInputUs = firstKeyPtsUs + ((windowStartSec - 2.0) * 1_000_000.0).toLong()
            val stopInputUs = firstKeyPtsUs + ((windowEndSec + 1.5) * 1_000_000.0).toLong()

            val pkts = demuxed.audioPackets
            var startPktIdx = 0
            for (i in pkts.indices) {
                if (pkts[i].ptsUs <= startInputUs) startPktIdx = i else break
            }

            val frames = ArrayList<Pair<Long, ByteArray>>(pkts.size * 2)
            var reachedWindowEnd = false
            for (i in startPktIdx until pkts.size) {
                val pkt = pkts[i]
                if (pkt.ptsUs > stopInputUs) {
                    reachedWindowEnd = true
                    break
                }
                for (fr in TsDemuxer.splitAudioFrames(pkt, cfg)) {
                    if (fr.first > stopInputUs) {
                        reachedWindowEnd = true
                        break
                    }
                    frames.add(fr)
                }
                if (reachedWindowEnd) break
            }

            if (frames.isEmpty()) {
                return emptyList<TimeRange>() to (System.currentTimeMillis() - t0)
            }

            val info = MediaCodec.BufferInfo()
            var frameIdx = 0
            var inputDone = false
            var outputDone = false
            var eosWait = 0
            var hitAudioEos = false
            var channels = cfg.channelCount.coerceAtLeast(1)
            var sampleRate = cfg.sampleRate.coerceAtLeast(8_000)

            val outRanges = ArrayList<TimeRange>()
            var silentStartSec: Double? = null
            var lastSampleSec = 0.0

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        if (frameIdx >= frames.size) {
                            hitAudioEos = !reachedWindowEnd
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val (ptsUs, payload) = frames[frameIdx++]
                            val buf = codec.getInputBuffer(inIdx)!!
                            if (payload.size <= buf.capacity()) {
                                buf.clear()
                                buf.put(payload)
                                codec.queueInputBuffer(inIdx, 0, payload.size, ptsUs, 0)
                            } else {
                                codec.queueInputBuffer(inIdx, 0, 0, ptsUs, 0)
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        channels = of.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels).coerceAtLeast(1)
                        sampleRate = of.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate).coerceAtLeast(8_000)
                    }
                    outIdx >= 0 -> {
                        eosWait = 0
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                val shortBuf = outBuf.asShortBuffer()
                                val totalShorts = shortBuf.remaining()
                                val frameCount = totalShorts / channels
                                val baseSec = (info.presentationTimeUs - firstKeyPtsUs) / 1_000_000.0
                                for (f in 0 until frameCount) {
                                    var allSilent = true
                                    for (ch in 0 until channels) {
                                        val s = shortBuf.get().toInt()
                                        if (abs(s) >= SILENCE_THRESHOLD_INT16) {
                                            allSilent = false
                                        }
                                    }
                                    val tSec = baseSec + f.toDouble() / sampleRate
                                    lastSampleSec = tSec
                                    if (allSilent) {
                                        if (silentStartSec == null) silentStartSec = tSec
                                    } else if (silentStartSec != null) {
                                        if (tSec - silentStartSec >= SILENCE_MIN_SEC) {
                                            outRanges.add(TimeRange(silentStartSec, tSec))
                                        }
                                        silentStartSec = null
                                    }
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        if (++eosWait > 200) outputDone = true
                    }
                }
            }
            if (silentStartSec != null) {
                if (hitAudioEos) {
                    // Ciąg do końca fragmentu (jak `_pairs` w Pythonie)
                    outRanges.add(TimeRange(silentStartSec, silentStartSec + 1.0))
                } else if (lastSampleSec - silentStartSec >= SILENCE_MIN_SEC) {
                    outRanges.add(TimeRange(silentStartSec, lastSampleSec))
                }
            }
            return outRanges to (System.currentTimeMillis() - t0)
        } catch (t: Throwable) {
            Log.w(TAG, "analyzeSilence failed (mime=${cfg.mime}): ${t.javaClass.simpleName}: ${t.message}")
            return emptyList<TimeRange>() to (System.currentTimeMillis() - t0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    private fun analyzeBlack(
        demuxed: DemuxedTs,
        firstKeyPtsUs: Long,
        windowStartSec: Double,
        windowEndSec: Double,
    ): Pair<List<TimeRange>, Long> {
        val t0 = System.currentTimeMillis()
        val format = KeyframeDecoder.buildVideoFormat(demuxed)
        val pkts = demuxed.videoPackets
        if (pkts.isEmpty() || format == null) {
            return emptyList<TimeRange>() to (System.currentTimeMillis() - t0)
        }

        val startInputUs = firstKeyPtsUs + ((windowStartSec - 1.5) * 1_000_000.0).toLong()
        val stopInputUs = firstKeyPtsUs + ((windowEndSec + 1.5) * 1_000_000.0).toLong()

        var startIdx = 0
        for (i in pkts.indices) {
            if (pkts[i].ptsUs <= startInputUs) {
                if (pkts[i].isKey) startIdx = i
            } else {
                break
            }
        }

        var codec: MediaCodec? = null
        try {
            codec = KeyframeDecoder.createSoftwareDecoder(format)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var pktIdx = startIdx
            var inputDone = false
            var outputDone = false
            var eosWait = 0
            val frameBlackFlags = ArrayList<Pair<Double, Boolean>>()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        if (pktIdx >= pkts.size || pkts[pktIdx].ptsUs > stopInputUs) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pkt = pkts[pktIdx]
                            val payload = if (pktIdx == startIdx) {
                                KeyframeDecoder.withInlineCsdIfNeeded(pkt, demuxed)
                            } else {
                                pkt.data
                            }
                            pktIdx++
                            val buf = codec.getInputBuffer(inIdx)!!
                            if (payload.size <= buf.capacity()) {
                                buf.clear()
                                buf.put(payload)
                                val flags = if (pkt.isKey) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                                codec.queueInputBuffer(inIdx, 0, payload.size, pkt.ptsUs, flags)
                            } else {
                                codec.queueInputBuffer(inIdx, 0, 0, pkt.ptsUs, 0)
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (outIdx >= 0) {
                    eosWait = 0
                    if (info.size > 0) {
                        val ptsSec = (info.presentationTimeUs - firstKeyPtsUs) / 1_000_000.0
                        if (ptsSec >= windowStartSec - 0.5 && ptsSec <= windowEndSec + 0.5) {
                            val img = codec.getOutputImage(outIdx)
                            if (img != null) {
                                try {
                                    // Czerń liczona w zakresie TV, bez przeliczenia (03 §4.3)
                                    val luma = KeyframeDecoder.imageToLuma(img, BLACK_W, BLACK_H, expandTvRange = false)
                                    var blackPx = 0
                                    for (v in luma) {
                                        if (v <= BLACK_PIXEL_Y_MAX) blackPx++
                                    }
                                    frameBlackFlags.add(ptsSec to (blackPx >= BLACK_FRAME_MIN_PIXELS))
                                } finally {
                                    img.close()
                                }
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    if (++eosWait > 200) outputDone = true
                }
            }

            frameBlackFlags.sortBy { it.first }
            val outRanges = ArrayList<TimeRange>()
            var blackStart: Double? = null
            for ((ptsSec, isBlack) in frameBlackFlags) {
                if (isBlack) {
                    if (blackStart == null) blackStart = ptsSec
                } else if (blackStart != null) {
                    if (ptsSec - blackStart >= BLACK_MIN_SEC) {
                        outRanges.add(TimeRange(blackStart, ptsSec))
                    }
                    blackStart = null
                }
            }
            if (blackStart != null && frameBlackFlags.isNotEmpty()) {
                val endSec = frameBlackFlags.last().first + 0.04
                if (endSec - blackStart >= BLACK_MIN_SEC) {
                    outRanges.add(TimeRange(blackStart, endSec))
                }
            }
            return outRanges to (System.currentTimeMillis() - t0)
        } catch (t: Throwable) {
            Log.w(TAG, "analyzeBlack failed: ${t.javaClass.simpleName}: ${t.message}")
            return emptyList<TimeRange>() to (System.currentTimeMillis() - t0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    private fun createAudioDecoder(mime: String): MediaCodec? {
        runCatching { return MediaCodec.createDecoderByType(mime) }.onFailure { err ->
            if (mime == TsDemuxer.MIME_AUDIO_MPEG_L2) {
                runCatching { return MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_MPEG) }
            }
            Log.w(TAG, "No audio decoder for $mime: ${err.message}")
        }
        return null
    }

    private fun dequeueInputBlocking(codec: MediaCodec): Int {
        for (attempt in 0 until 200) {
            val idx = codec.dequeueInputBuffer(TIMEOUT_US)
            if (idx >= 0) return idx
        }
        return -1
    }

    private fun queueSinglePacket(
        codec: MediaCodec,
        payload: ByteArray,
        ptsUs: Long,
        flags: Int,
    ): Boolean {
        val inIdx = dequeueInputBlocking(codec)
        if (inIdx < 0) return false
        val buf = codec.getInputBuffer(inIdx) ?: return false
        if (payload.size > buf.capacity()) {
            Log.w(TAG, "Video packet too large: ${payload.size} > ${buf.capacity()}")
            return false
        }
        buf.clear()
        buf.put(payload)
        codec.queueInputBuffer(inIdx, 0, payload.size, ptsUs, flags)
        return true
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default
}
