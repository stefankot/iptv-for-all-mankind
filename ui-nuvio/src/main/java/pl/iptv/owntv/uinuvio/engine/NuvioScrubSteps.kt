package pl.iptv.owntv.uinuvio.engine

/**
 * Przyspieszane kroki przewijania na osi czasu odtwarzacza Live/Archiwum
 * z płynną krzywą sześcienną (cubic easing: 10s -> 15s -> 30s -> 60s -> 120s -> 300s -> 600s).
 */
object NuvioScrubSteps {
    fun stepMs(consecutiveCount: Int): Long {
        val n = consecutiveCount.coerceAtLeast(1)
        val t = ((n - 1) / 13.0).coerceIn(0.0, 1.0)
        val eased = t * t * t
        val rawSec = 10.0 + (590.0 * eased)
        return when {
            n <= 1 -> 10_000L
            n <= 3 -> 15_000L
            n <= 5 -> 30_000L
            rawSec < 90.0 -> 60_000L
            rawSec < 200.0 -> 120_000L
            rawSec < 420.0 -> 300_000L
            else -> 600_000L
        }
    }

    fun heldBackTo(targetMs: Long, minMs: Long, maxMs: Long): Long {
        val hi = maxOf(minMs, maxMs)
        return targetMs.coerceIn(minMs, hi)
    }
}
