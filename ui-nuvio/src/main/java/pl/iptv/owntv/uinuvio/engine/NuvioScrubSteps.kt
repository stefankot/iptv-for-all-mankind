package pl.iptv.owntv.uinuvio.engine

/**
 * Przyspieszane kroki przewijania na osi czasu odtwarzacza Live/Archiwum.
 */
object NuvioScrubSteps {
    fun stepMs(consecutiveCount: Int): Long = when {
        consecutiveCount <= 2 -> 10_000L
        consecutiveCount <= 5 -> 30_000L
        consecutiveCount <= 9 -> 60_000L
        else -> 120_000L
    }

    fun heldBackTo(targetMs: Long, minMs: Long, maxMs: Long): Long {
        val hi = maxOf(minMs, maxMs)
        return targetMs.coerceIn(minMs, hi)
    }
}
