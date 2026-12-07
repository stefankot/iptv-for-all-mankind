package pl.iptv.owntv.uinuvio.adskip

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dekoder pierwszej klatki kluczowej fragmentu TS do lumy 384×216 (pełny zakres 0..255).
 * Korzysta z czysto-kotlinowego [TsDemuxer] oraz wyłącznie dekodera programowego
 * (`c2.android.avc.decoder` / `OMX.google.h264.decoder`), aby nie konkurować ze sprzętowymi
 * instancjami SoC używanymi przez ExoPlayera.
 */
object KeyframeDecoder {
    private const val TAG = "ForkAdSkip"
    private const val TIMEOUT_US = 10_000L

    fun findSoftwareAvcDecoderName(mime: String = MediaFormat.MIMETYPE_VIDEO_AVC): String? {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        for (info in codecs) {
            if (info.isEncoder) continue
            if (mime !in info.supportedTypes) continue
            if (isSoftwareCodec(info)) return info.name
        }
        return null
    }

    private fun isSoftwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (info.isSoftwareOnly) return true
        }
        val name = info.name.lowercase()
        return name.startsWith("c2.android.") || name.startsWith("omx.google.")
    }

    internal fun createSoftwareDecoder(format: MediaFormat): MediaCodec {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: MediaFormat.MIMETYPE_VIDEO_AVC
        val swName = findSoftwareAvcDecoderName(mime)
        return if (swName != null) {
            MediaCodec.createByCodecName(swName)
        } else {
            MediaCodec.createDecoderByType(mime)
        }
    }

    internal fun buildVideoFormat(demuxed: DemuxedTs): MediaFormat? {
        val mime = demuxed.videoMime ?: return null
        val maxPkt = demuxed.videoPackets.maxOfOrNull { it.data.size } ?: 0
        val extra = (demuxed.csd0?.size ?: 0) + (demuxed.csd1?.size ?: 0)
        val format = MediaFormat.createVideoFormat(mime, 1920, 1080)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(1024 * 1024, maxPkt + extra + 4096))
        format.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
        )
        demuxed.csd0?.let { format.setByteBuffer("csd-0", ByteBuffer.wrap(it)) }
        demuxed.csd1?.let { format.setByteBuffer("csd-1", ByteBuffer.wrap(it)) }
        return format
    }

    internal fun withInlineCsdIfNeeded(pkt: PesPacket, demuxed: DemuxedTs): ByteArray {
        if (demuxed.videoMime == MediaFormat.MIMETYPE_VIDEO_AVC &&
            !pkt.hasSps &&
            demuxed.csd0 != null &&
            demuxed.csd1 != null
        ) {
            val out = ByteArray(demuxed.csd0.size + demuxed.csd1.size + pkt.data.size)
            System.arraycopy(demuxed.csd0, 0, out, 0, demuxed.csd0.size)
            System.arraycopy(demuxed.csd1, 0, out, demuxed.csd0.size, demuxed.csd1.size)
            System.arraycopy(pkt.data, 0, out, demuxed.csd0.size + demuxed.csd1.size, pkt.data.size)
            return out
        }
        return pkt.data
    }

    fun decodeFirstKeyframeLuma(tsBytes: ByteArray): FloatArray? {
        if (tsBytes.isEmpty()) return null
        val demuxed = TsDemuxer.demux(tsBytes, includeAudio = false)
        val format = buildVideoFormat(demuxed)
        if (demuxed.videoPackets.isEmpty() || format == null) {
            Log.w(
                TAG,
                "decodeFirstKeyframeLuma: empty demux bytes=${tsBytes.size} mime=${demuxed.videoMime} pid=${demuxed.videoPid}",
            )
            return null
        }

        var codec: MediaCodec? = null
        try {
            codec = createSoftwareDecoder(format)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var pktIdx = 0
            var inputDone = false
            var outputDone = false
            var eosWait = 0
            var resultLuma: FloatArray? = null

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        if (pktIdx >= demuxed.videoPackets.size) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pkt = demuxed.videoPackets[pktIdx]
                            val payload = if (pktIdx == 0) withInlineCsdIfNeeded(pkt, demuxed) else pkt.data
                            pktIdx++
                            if (payload.size > buf.capacity()) {
                                Log.w(
                                    TAG,
                                    "decodeFirstKeyframeLuma: packet ${payload.size} > cap ${buf.capacity()}",
                                )
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                buf.clear()
                                buf.put(payload)
                                val flags = if (pkt.isKey) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                                codec.queueInputBuffer(inIdx, 0, payload.size, pkt.ptsUs, flags)
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIdx >= 0 -> {
                        eosWait = 0
                        val isEnd = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (info.size > 0 && resultLuma == null) {
                            val img = codec.getOutputImage(outIdx)
                            if (img != null) {
                                try {
                                    val outFmt = codec.outputFormat
                                    val isFullRange = isFullColorRange(outFmt, format)
                                    resultLuma = imageToLuma(img, AdSkipMath.W, AdSkipMath.H, expandTvRange = !isFullRange)
                                } finally {
                                    img.close()
                                }
                            }
                            outputDone = true
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (isEnd) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        if (++eosWait > 200) outputDone = true
                    }
                }
            }
            return resultLuma
        } catch (t: Throwable) {
            Log.w(
                TAG,
                "decodeFirstKeyframeLuma failed (bytes=${tsBytes.size} mime=${demuxed.videoMime} " +
                    "pkts=${demuxed.videoPackets.size} sps=${demuxed.csd0 != null} pps=${demuxed.csd1 != null}): " +
                    "${t.javaClass.simpleName}: ${t.message}",
            )
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
    }

    internal fun isFullColorRange(outputFormat: MediaFormat?, inputFormat: MediaFormat?): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val outRange = outputFormat?.takeIf { it.containsKey(MediaFormat.KEY_COLOR_RANGE) }
                ?.getInteger(MediaFormat.KEY_COLOR_RANGE)
            if (outRange != null) return outRange == MediaFormat.COLOR_RANGE_FULL
            val inRange = inputFormat?.takeIf { it.containsKey(MediaFormat.KEY_COLOR_RANGE) }
                ?.getInteger(MediaFormat.KEY_COLOR_RANGE)
            if (inRange != null) return inRange == MediaFormat.COLOR_RANGE_FULL
        }
        return false
    }

    /**
     * Skalowanie powierzchniowe („area”) płaszczyzny Y z [Image] do [dstW]×[dstH].
     * Dla [expandTvRange] = true przelicza zakres TV (16..235) → pełny (0..255) jak `ffmpeg format=gray`.
     */
    internal fun imageToLuma(
        image: Image,
        dstW: Int,
        dstH: Int,
        expandTvRange: Boolean,
    ): FloatArray {
        val plane = image.planes[0]
        val buf: ByteBuffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val crop = image.cropRect
        val left = crop.left.coerceAtLeast(0)
        val top = crop.top.coerceAtLeast(0)
        val srcW = crop.width().coerceAtLeast(1)
        val srcH = crop.height().coerceAtLeast(1)

        val out = FloatArray(dstW * dstH)

        // Szybka ścieżka 1920×1080 -> 384×216 (dokładny blok 5×5)
        if (dstW == 384 && dstH == 216 && srcW == 1920 && srcH == 1080 && pixelStride == 1) {
            for (oy in 0 until 216) {
                val sy0 = top + oy * 5
                val outRow = oy * 384
                for (ox in 0 until 384) {
                    val sx0 = left + ox * 5
                    var sum = 0
                    for (dy in 0 until 5) {
                        val rowBase = (sy0 + dy) * rowStride + sx0
                        sum += (buf.get(rowBase).toInt() and 0xFF) +
                            (buf.get(rowBase + 1).toInt() and 0xFF) +
                            (buf.get(rowBase + 2).toInt() and 0xFF) +
                            (buf.get(rowBase + 3).toInt() and 0xFF) +
                            (buf.get(rowBase + 4).toInt() and 0xFF)
                    }
                    val yVal = sum / 25.0f
                    out[outRow + ox] = if (expandTvRange) {
                        ((yVal - 16.0f) * 255.0f / 219.0f).roundToInt().coerceIn(0, 255).toFloat()
                    } else {
                        yVal
                    }
                }
            }
            return out
        }

        // Ogólne skalowanie powierzchniowe z ułamkowymi wagami (np. 720×576 SD lub 192×108 dla czerni)
        val xScale = srcW.toDouble() / dstW
        val yScale = srcH.toDouble() / dstH
        val boxArea = xScale * yScale

        val sx0Arr = DoubleArray(dstW) { ox -> ox * xScale }
        val sx1Arr = DoubleArray(dstW) { ox -> (ox + 1) * xScale }
        val ix0Arr = IntArray(dstW) { ox -> kotlin.math.floor(sx0Arr[ox]).toInt().coerceIn(0, srcW - 1) }
        val ix1Arr = IntArray(dstW) { ox -> kotlin.math.ceil(sx1Arr[ox]).toInt().coerceIn(1, srcW) }

        for (oy in 0 until dstH) {
            val sy0 = oy * yScale
            val sy1 = (oy + 1) * yScale
            val iy0 = kotlin.math.floor(sy0).toInt().coerceIn(0, srcH - 1)
            val iy1 = kotlin.math.ceil(sy1).toInt().coerceIn(1, srcH)
            val outRow = oy * dstW
            for (ox in 0 until dstW) {
                val sx0 = sx0Arr[ox]
                val sx1 = sx1Arr[ox]
                val ix0 = ix0Arr[ox]
                val ix1 = ix1Arr[ox]
                var acc = 0.0
                for (iy in iy0 until iy1) {
                    val wy = min(iy + 1.0, sy1) - max(iy.toDouble(), sy0)
                    val rowBase = (top + iy) * rowStride
                    for (ix in ix0 until ix1) {
                        val wx = min(ix + 1.0, sx1) - max(ix.toDouble(), sx0)
                        val yByte = buf.get(rowBase + (left + ix) * pixelStride).toInt() and 0xFF
                        acc += yByte * wx * wy
                    }
                }
                val yVal = (acc / boxArea).toFloat()
                out[outRow + ox] = if (expandTvRange) {
                    ((yVal - 16.0f) * 255.0f / 219.0f).roundToInt().coerceIn(0, 255).toFloat()
                } else {
                    yVal
                }
            }
        }
        return out
    }
}
