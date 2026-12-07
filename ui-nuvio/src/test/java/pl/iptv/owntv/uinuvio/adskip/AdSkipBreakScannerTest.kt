package pl.iptv.owntv.uinuvio.adskip

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AdSkipBreakScannerTest {

    private val defaultThr = Thresholds(median = 0.72, enter = 0.45, exit = 0.30)

    @Test
    fun `scans 90min programme finds intro plus two midrolls merges bumper and drops short glitch`() = runBlocking {
        val segS = 6.0
        val durationSec = 5400.0
        val grid = (0 until 900).map { it * segS }
        val intro = AdBreakRange(startSec = 0.0, endSec = 180.0, isIntro = true)

        fun scoreAt(idx: Int): Double {
            val t = grid[idx]
            return when {
                t >= 1500.0 && t < 1860.0 -> 0.12 // Mid-roll 1
                t >= 2718.0 && t < 2736.0 -> 0.10 // Krótki 18s zanik logo (glitch < 45s)
                t >= 3600.0 && t < 3780.0 -> 0.12 // Mid-roll 2 cz.1
                t >= 3780.0 && t < 3792.0 -> 0.65 // Krótki 12s bumper w środku (< 25s -> scalony)
                t >= 3792.0 && t < 3990.0 -> 0.12 // Mid-roll 2 cz.2
                else -> 0.74
            }
        }

        val out = AdSkipBreakScanner.scanBreaks(
            grid = grid,
            segS = segS,
            durationSec = durationSec,
            introBreak = intro,
            thr = defaultThr,
            preKnown = emptyMap(),
            par = 4,
            fetchWave = { wave -> wave.map { idx -> scoreAt(idx) } },
        )

        assertTrue("Expected < 120 probes, got ${out.probes}", out.probes < 120)
        assertEquals(3, out.breaks.size)

        assertTrue(out.breaks[0].isIntro)
        assertEquals(0.0, out.breaks[0].startSec, 1e-6)
        assertEquals(180.0, out.breaks[0].endSec, 1e-6)

        assertFalse(out.breaks[1].isIntro)
        assertTrue("midroll1 start ${out.breaks[1].startSec}", abs(out.breaks[1].startSec - 1500.0) <= segS + 1e-6)
        assertTrue("midroll1 end ${out.breaks[1].endSec}", abs(out.breaks[1].endSec - 1860.0) <= segS + 1e-6)

        assertFalse(out.breaks[2].isIntro)
        assertTrue("midroll2 start ${out.breaks[2].startSec}", abs(out.breaks[2].startSec - 3600.0) <= segS + 1e-6)
        assertTrue("midroll2 end ${out.breaks[2].endSec}", abs(out.breaks[2].endSec - 3990.0) <= segS + 1e-6)
    }

    @Test
    fun `clamps trailing break at end of programme to durationSec`() = runBlocking {
        val segS = 6.0
        val durationSec = 5400.0
        val grid = (0 until 900).map { it * segS }

        val out = AdSkipBreakScanner.scanBreaks(
            grid = grid,
            segS = segS,
            durationSec = durationSec,
            introBreak = null,
            thr = defaultThr,
            preKnown = emptyMap(),
            par = 4,
            fetchWave = { wave ->
                wave.map { idx -> if (grid[idx] >= 5100.0) 0.10 else 0.75 }
            },
        )

        assertEquals(1, out.breaks.size)
        assertTrue(abs(out.breaks[0].startSec - 5100.0) <= segS + 1e-6)
        assertEquals(durationSec, out.breaks[0].endSec, 1e-6)
    }

    @Test
    fun `programme with no midroll returns only intro or empty list`() = runBlocking {
        val segS = 6.0
        val durationSec = 3600.0
        val grid = (0 until 600).map { it * segS }
        val intro = AdBreakRange(startSec = 0.0, endSec = 95.0, isIntro = true)

        val outWithIntro = AdSkipBreakScanner.scanBreaks(
            grid = grid,
            segS = segS,
            durationSec = durationSec,
            introBreak = intro,
            thr = defaultThr,
            preKnown = emptyMap(),
            par = 4,
            fetchWave = { wave -> wave.map { 0.78 } },
        )
        assertEquals(listOf(intro), outWithIntro.breaks)

        val outEmpty = AdSkipBreakScanner.scanBreaks(
            grid = grid,
            segS = segS,
            durationSec = durationSec,
            introBreak = null,
            thr = defaultThr,
            preKnown = emptyMap(),
            par = 4,
            fetchWave = { wave -> wave.map { 0.78 } },
        )
        assertTrue(outEmpty.breaks.isEmpty())
    }

    @Test
    fun `mergeAndFilterBreaks preserves short intro drops short midroll and merges overlapping`() {
        val merged = AdSkipBreakScanner.mergeAndFilterBreaks(
            rawMidroll = listOf(
                AdBreakRange(15.0, 75.0),     // Nachodzi na intro 0..20 -> scali się w intro 0..75
                AdBreakRange(600.0, 630.0),   // 30s midroll (< 45s) -> odrzucony
                AdBreakRange(1200.0, 1260.0),
                AdBreakRange(1280.0, 1340.0), // przerwa 20s (< 25s) -> scali się do 1200..1340
            ),
            introBreak = AdBreakRange(0.0, 20.0, isIntro = true),
            durationSec = 1800.0,
        )

        assertEquals(2, merged.size)
        assertTrue(merged[0].isIntro)
        assertEquals(0.0, merged[0].startSec, 1e-6)
        assertEquals(75.0, merged[0].endSec, 1e-6)

        assertFalse(merged[1].isIntro)
        assertEquals(1200.0, merged[1].startSec, 1e-6)
        assertEquals(1340.0, merged[1].endSec, 1e-6)
    }
}
