package pl.iptv.owntv.ext.memory

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tv.own.owntv.core.ext.ExtHooks
import tv.own.owntv.core.player.PlayerBudget
import java.io.File

/**
 * Physical-RAM memory regulator (ignoring `largeHeap`, NuvioTV-Lite pattern) + `/proc/pressure/memory`
 * PSI monitor with MemoryInfo fallback (Reshaped pattern). Keeps 2-4 GB Android TV boxes under
 * LMK thresholds (~310 MB PSS / <=134 MB Dalvik on 2 GB RAM, ~<=300 MB on JMGO 3.69 GB).
 */
class PhysicalMemoryRegulator(
    private val context: Context? = null,
) : ExtHooks.MemoryRegulatorHook {

    enum class RamTier {
        LOW_RAM,
        MID_RAM,
        HIGH_RAM,
    }

    data class PsiReading(
        val someAvg10: Double?,
        val fullAvg10: Double?,
        val fromProcPsi: Boolean,
    )

    data class MemorySnapshot(
        val totalBytes: Long,
        val availableBytes: Long,
        val tier: RamTier,
        val psi: PsiReading,
        val sqliteCacheKb: Int,
        val coilCacheBytes: Long,
        val guideCacheBytes: Long,
        val allowThumbnails: Boolean,
        val playbackActive: Boolean,
    )

    private val _playbackActive = MutableStateFlow(false)
    val playbackActive: StateFlow<Boolean> = _playbackActive.asStateFlow()
    @Volatile var onClearImageCache: (() -> Unit)? = null
    internal var tierOverrideForTest: RamTier? = null

    override fun isPlaybackActive(): Boolean = _playbackActive.value

    override fun setPlaybackActive(active: Boolean) {
        _playbackActive.value = active
    }

    override fun onBeforePlaybackStart() {
        val tier = tierOverrideForTest ?: snapshot().tier
        if (tier != RamTier.HIGH_RAM) {
            onClearImageCache?.invoke()
        }
    }

    fun snapshot(ctx: Context? = context): MemorySnapshot {
        val (totalBytes, availBytes) = readDeviceMemory(ctx)
        val psi = readPsiMemory()
        val tier = classify(totalBytes, availBytes, psi.someAvg10, psi.fullAvg10)
        val totalGb = totalBytes / GIB_BYTES
        return MemorySnapshot(
            totalBytes = totalBytes,
            availableBytes = availBytes,
            tier = tier,
            psi = psi,
            sqliteCacheKb = when (tier) {
                RamTier.LOW_RAM, RamTier.MID_RAM -> 8_000
                RamTier.HIGH_RAM -> 16_000
            },
            coilCacheBytes = when (tier) {
                RamTier.LOW_RAM -> 28L * MIB
                RamTier.MID_RAM -> 32L * MIB
                RamTier.HIGH_RAM -> 48L * MIB
            },
            guideCacheBytes = when (tier) {
                RamTier.LOW_RAM, RamTier.MID_RAM -> 8L * MIB
                RamTier.HIGH_RAM -> 16L * MIB
            },
            allowThumbnails = totalGb >= 3.0 && tier != RamTier.LOW_RAM,
            playbackActive = _playbackActive.value,
        )
    }

    fun sqliteCacheKb(): Int = snapshot().sqliteCacheKb

    override fun sqliteCacheKb(context: Context): Int = snapshot(context).sqliteCacheKb

    override fun allowThumbnails(context: Context): Boolean = snapshot(context).allowThumbnails

    override fun imageCacheBytes(context: Context, heapBytes: Long, lowRam: Boolean): Long {
        val snap = snapshot(context)
        val tenth = (heapBytes * 0.12).toLong().coerceAtLeast(16L * MIB)
        return minOf(snap.coilCacheBytes, tenth)
    }

    override fun computePlayerBudget(context: Context): PlayerBudget {
        val snap = snapshot(context)
        return when (snap.tier) {
            RamTier.LOW_RAM -> PlayerBudget(
                demuxerMaxBytes = "48MiB",
                demuxerBackBytes = "16MiB",
                readaheadSecs = "10",
                cacheSecs = "25",
                lowSpec = true,
                filmCeilingBytes = PlayerBudget.LOW_FILM_CEILING_BYTES,
            )
            RamTier.MID_RAM -> PlayerBudget(
                demuxerMaxBytes = "64MiB",
                demuxerBackBytes = "16MiB",
                readaheadSecs = "15",
                cacheSecs = "30",
                lowSpec = true,
                filmCeilingBytes = 128L * MIB,
            )
            RamTier.HIGH_RAM -> PlayerBudget(
                demuxerMaxBytes = "160MiB",
                demuxerBackBytes = "32MiB",
                readaheadSecs = "40",
                cacheSecs = "90",
                lowSpec = false,
                filmCeilingBytes = PlayerBudget.MID_FILM_CEILING_BYTES,
            )
        }
    }

    private fun readDeviceMemory(ctx: Context?): Pair<Long, Long> {
        if (ctx != null) {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                if (info.totalMem > 0L) return info.totalMem to info.availMem
            }
        }
        return parseProcMemInfo()
    }

    companion object {
        private const val MIB = 1024L * 1024L
        private const val GIB_BYTES = 1024.0 * 1024.0 * 1024.0
        private const val LOW_RAM_THRESHOLD_BYTES = 2_650_000_000L // ~2.47 GiB (covers 2 GB Android TV boxes)
        private const val MID_RAM_THRESHOLD_BYTES = 4_300_000_000L // ~4.00 GiB (covers 3.69 GiB JMGO)

        fun classify(
            totalRamBytes: Long,
            availableBytes: Long,
            psiSomeAvg10: Double? = null,
            psiFullAvg10: Double? = null,
        ): RamTier {
            val pressureCritical = (psiFullAvg10 != null && psiFullAvg10 >= 15.0) ||
                (totalRamBytes > 0L && availableBytes > 0L && (availableBytes.toDouble() / totalRamBytes.toDouble()) < 0.12)
            if (totalRamBytes in 1L..LOW_RAM_THRESHOLD_BYTES || pressureCritical) {
                return RamTier.LOW_RAM
            }
            val pressureModerate = (psiSomeAvg10 != null && psiSomeAvg10 >= 30.0) ||
                (totalRamBytes > 0L && availableBytes > 0L && (availableBytes.toDouble() / totalRamBytes.toDouble()) < 0.20)
            if (totalRamBytes in 1L..MID_RAM_THRESHOLD_BYTES || pressureModerate) {
                return RamTier.MID_RAM
            }
            return RamTier.HIGH_RAM
        }

        fun readPsiMemory(): PsiReading {
            val psiFile = File("/proc/pressure/memory")
            if (!psiFile.exists() || !psiFile.canRead()) {
                return PsiReading(null, null, fromProcPsi = false)
            }
            return runCatching {
                val text = psiFile.readText()
                var someAvg10: Double? = null
                var fullAvg10: Double? = null
                text.lineSequence().forEach { line ->
                    val avg10 = Regex("""avg10=([0-9.]+)""").find(line)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    if (line.startsWith("some")) someAvg10 = avg10
                    else if (line.startsWith("full")) fullAvg10 = avg10
                }
                PsiReading(someAvg10, fullAvg10, fromProcPsi = true)
            }.getOrDefault(PsiReading(null, null, fromProcPsi = false))
        }

        private fun parseProcMemInfo(): Pair<Long, Long> {
            val memInfo = File("/proc/meminfo")
            if (!memInfo.exists() || !memInfo.canRead()) return (2L * 1024L * MIB) to (512L * MIB)
            var totalKb = 0L
            var availKb = 0L
            runCatching {
                memInfo.forEachLine { line ->
                    when {
                        line.startsWith("MemTotal:") -> totalKb = extractKb(line)
                        line.startsWith("MemAvailable:") -> availKb = extractKb(line)
                    }
                }
            }
            val total = if (totalKb > 0L) totalKb * 1024L else 2L * 1024L * MIB
            val avail = if (availKb > 0L) availKb * 1024L else total / 4L
            return total to avail
        }

        private fun extractKb(line: String): Long =
            Regex("""(\d+)""").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
    }
}
