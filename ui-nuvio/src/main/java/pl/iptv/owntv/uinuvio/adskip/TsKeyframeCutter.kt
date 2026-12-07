package pl.iptv.owntv.uinuvio.adskip

import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.min

/**
 * Wierny port `prototype/ts_cut.py` (`KeyframeCutter`).
 * Strumieniowo tnie fragment MPEG-TS na początku PES nr `nPes` (domyślnie 2) ścieżki wideo,
 * gwarantując obecność klatki kluczowej IDR (5) lub SPS (7) w pierwszym PES.
 */
class TsKeyframeCutter(
    private val nPes: Int = 2,
    val cap: Int = DEFAULT_CAP,
) {
    private var buf = ByteArray(16 * 1024)
    private var bufLen = 0
    private var pos = 0
    private var vpid: Int? = null
    private var pes = 0
    private var keyOk: Boolean? = null
    private var length: Int? = null

    var done: Boolean = false
        private set

    fun feed(chunk: ByteArray, offset: Int = 0, len: Int = chunk.size): Boolean {
        if (done) return true
        if (len <= 0) return false
        ensureCapacity(bufLen + len)
        System.arraycopy(chunk, offset, buf, bufLen, len)
        bufLen += len

        while (pos + TS <= bufLen) {
            if ((buf[pos].toInt() and 0xFF) != 0x47) {
                done = true
                length = null
                return true
            }
            val b1 = buf[pos + 1].toInt() and 0xFF
            val b2 = buf[pos + 2].toInt() and 0xFF
            val pid = ((b1 and 0x1F) shl 8) or b2
            val pusi = (b1 and 0x40) != 0

            val payloadStart = payloadStart(buf, pos)
            if (pusi) {
                val payloadLen = if (payloadStart >= 0) pos + TS - payloadStart else 0
                if (vpid == null && payloadLen >= 4 &&
                    buf[payloadStart] == 0.toByte() &&
                    buf[payloadStart + 1] == 0.toByte() &&
                    buf[payloadStart + 2] == 1.toByte()
                ) {
                    val streamId = buf[payloadStart + 3].toInt() and 0xFF
                    if (streamId in 0xE0..0xEF) {
                        vpid = pid
                    }
                }
                if (pid == vpid) {
                    if (pes == nPes) {
                        done = true
                        length = pos
                        return true
                    }
                    pes++
                }
            }

            if (pid == vpid && pes == 1 && keyOk == null && payloadStart >= 0) {
                val end = pos + TS
                var k = payloadStart
                while (k < end - 3) {
                    if (buf[k] == 0.toByte() && buf[k + 1] == 0.toByte() && buf[k + 2] == 1.toByte()) {
                        val nalType = buf[k + 3].toInt() and 0x1F
                        if (nalType == 5 || nalType == 7) {
                            keyOk = true
                            break
                        }
                    }
                    k++
                }
            }

            pos += TS
            if (pos >= cap) {
                done = true
                length = cap
                return true
            }
        }
        return false
    }

    fun result(): Int? {
        if (keyOk != true) return null
        return length ?: bufLen
    }

    fun rawBufferCopy(): ByteArray = buf.copyOf(bufLen)

    private fun ensureCapacity(needed: Int) {
        if (needed <= buf.size) return
        var newSize = buf.size * 2
        while (newSize < needed) newSize *= 2
        buf = buf.copyOf(newSize)
    }

    private fun payloadStart(data: ByteArray, pktPos: Int): Int {
        val afc = (data[pktPos + 3].toInt() ushr 4) and 3
        if ((afc and 1) == 0) return -1
        val off = 4 + if ((afc and 2) != 0) 1 + (data[pktPos + 4].toInt() and 0xFF) else 0
        return if (off < TS) pktPos + off else -1
    }

    companion object {
        const val TS = 188
        const val DEFAULT_CAP = 700_000

        fun cutLength(data: ByteArray, nPes: Int = 2, cap: Int = DEFAULT_CAP): Int? {
            val cutter = TsKeyframeCutter(nPes = nPes, cap = cap)
            cutter.feed(data, 0, min(data.size, cap))
            return cutter.result()
        }

        fun readKeyframe(
            stream: InputStream,
            nPes: Int = 2,
            cap: Int = DEFAULT_CAP,
            chunkSize: Int = 16 * 1024,
        ): ByteArray {
            val cutter = TsKeyframeCutter(nPes = nPes, cap = cap)
            val tmp = ByteArray(chunkSize)
            val out = ByteArrayOutputStream(min(cap, 256 * 1024))
            while (!cutter.done) {
                val n = stream.read(tmp)
                if (n <= 0) break
                out.write(tmp, 0, n)
                cutter.feed(tmp, 0, n)
            }
            val cutBytes = cutter.result()
            if (cutBytes == null) {
                while (out.size() < cap) {
                    val want = min(chunkSize, cap - out.size())
                    val n = stream.read(tmp, 0, want)
                    if (n <= 0) break
                    out.write(tmp, 0, n)
                }
                val bytes = out.toByteArray()
                return if (bytes.size > cap) bytes.copyOf(cap) else bytes
            }
            val bytes = out.toByteArray()
            return if (bytes.size > cutBytes) bytes.copyOf(cutBytes) else bytes
        }
    }
}
