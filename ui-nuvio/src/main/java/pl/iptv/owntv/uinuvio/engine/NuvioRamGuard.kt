package pl.iptv.owntv.uinuvio.engine

import android.content.ComponentCallbacks2
import android.content.Context
import android.util.Log
import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.iptv.owntv.ext.memory.PhysicalMemoryRegulator

/**
 * Zarzadzanie pamiecia warstwy UI Live TV (`TvRam`):
 * - na urzadzeniach <= 2 GB RAM pilnuje limitow Coil i odblokowuje RAM przy `TRIM_MEMORY_UI_HIDDEN`,
 * - po wyjsciu z sekcji TV uruchamia 45-sekundowy timer zwalniajacy bufory RAM list i okien EPG.
 */
class NuvioRamGuard(
    private val context: Context,
    private val memoryRegulator: PhysicalMemoryRegulator,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var releaseJob: Job? = null
    @Volatile
    var onReleaseTvBuffers: (() -> Unit)? = null

    @Volatile
    var onStopPreview: (() -> Unit)? = null

    fun onActivityStopped() {
        onStopPreview?.invoke()
    }

    fun onEnterTvSection() {
        releaseJob?.cancel()
        releaseJob = null
    }

    fun onLeaveTvSection() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(TV_RAM_RELEASE_DELAY_MS)
            Log.i(TAG, "TvRam: zwalniam bufory RAM sekcji Live TV po 45 s bezczynnosci")
            onReleaseTvBuffers?.invoke()
            System.gc()
        }
    }

    fun onTrimMemory(level: Int) {
        val snap = memoryRegulator.snapshot(context)
        val isLowRam = snap.tier == PhysicalMemoryRegulator.RamTier.LOW_RAM || snap.totalBytes <= LOW_RAM_BYTES
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && isLowRam) {
            runCatching { SingletonImageLoader.get(context).memoryCache?.clear() }
            Log.i(TAG, "TvRam: wyczyszczono memoryCache Coil (TRIM_MEMORY=$level, LOW_RAM)")
        }
    }

    companion object {
        private const val TAG = "ForkNuvioRam"
        private const val TV_RAM_RELEASE_DELAY_MS = 45_000L
        private const val LOW_RAM_BYTES = 2_200L * 1024L * 1024L
    }
}
