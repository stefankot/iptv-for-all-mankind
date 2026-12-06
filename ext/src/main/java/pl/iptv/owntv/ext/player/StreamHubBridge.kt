package pl.iptv.owntv.ext.player

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Shared 8 MiB lock-guarded ring buffer (plasma GPL-3.0-or-later pattern, P8) allowing concurrent
 * live playback + timeshift/recording with zero per-packet heap allocations, plus an EOF-tolerant
 * growing `.ts` reader (opentv GPL-3.0-or-later pattern).
 */
class StreamHubBridge(
    val capacityBytes: Int = DEFAULT_RING_BYTES,
) {
    private val buffer = ByteArray(capacityBytes)
    private val lock = ReentrantLock()
    private var writePos = 0L
    private var readPos = 0L

    fun write(src: ByteArray, offset: Int = 0, length: Int = src.size): Int {
        if (length <= 0) return 0
        lock.withLock {
            var remaining = length
            var srcOff = offset
            if (remaining > capacityBytes) {
                val skip = remaining - capacityBytes
                srcOff += skip
                remaining = capacityBytes
                writePos += skip
            }
            val startIdx = (writePos % capacityBytes).toInt()
            val firstPart = minOf(remaining, capacityBytes - startIdx)
            System.arraycopy(src, srcOff, buffer, startIdx, firstPart)
            val secondPart = remaining - firstPart
            if (secondPart > 0) {
                System.arraycopy(src, srcOff + firstPart, buffer, 0, secondPart)
            }
            writePos += remaining
            if (writePos - readPos > capacityBytes) {
                readPos = writePos - capacityBytes
            }
            return length
        }
    }

    fun availableBytes(): Int = lock.withLock {
        (writePos - readPos).toInt().coerceAtLeast(0)
    }

    fun read(dst: ByteArray, offset: Int = 0, maxLength: Int = dst.size): Int {
        if (maxLength <= 0) return 0
        lock.withLock {
            val avail = (writePos - readPos).toInt()
            if (avail <= 0) return 0
            val count = minOf(avail, maxLength)
            val startIdx = (readPos % capacityBytes).toInt()
            val firstPart = minOf(count, capacityBytes - startIdx)
            System.arraycopy(buffer, startIdx, dst, offset, firstPart)
            val secondPart = count - firstPart
            if (secondPart > 0) {
                System.arraycopy(buffer, 0, dst, offset + firstPart, secondPart)
            }
            readPos += count
            return count
        }
    }

    fun totalWrittenBytes(): Long = lock.withLock { writePos }

    fun reset() {
        lock.withLock {
            writePos = 0L
            readPos = 0L
        }
    }

    /** Reads a growing recording `.ts` file, waiting for appended bytes while [isRecordingActive] holds. */
    class GrowingRecordingReader(
        private val file: File,
        private val isRecordingActive: () -> Boolean,
        private val pollSleepMs: Long = 50L,
        private val maxIdlePolls: Int = 40,
    ) : AutoCloseable {
        private var raf: RandomAccessFile? = null
        private var cursor = 0L

        fun readNext(out: ByteArray, offset: Int = 0, length: Int = out.size): Int {
            val handle = raf ?: RandomAccessFile(file, "r").also { raf = it }
            var idle = 0
            while (true) {
                val fileLen = file.length()
                if (cursor < fileLen) {
                    handle.seek(cursor)
                    val n = handle.read(out, offset, minOf(length.toLong(), fileLen - cursor).toInt())
                    if (n > 0) {
                        cursor += n
                        return n
                    }
                }
                if (!isRecordingActive() || idle >= maxIdlePolls) {
                    return -1
                }
                idle++
                Thread.sleep(pollSleepMs)
            }
        }

        override fun close() {
            runCatching { raf?.close() }
            raf = null
        }
    }

    companion object {
        const val DEFAULT_RING_BYTES = 8 * 1024 * 1024 // 8 MiB
    }
}
