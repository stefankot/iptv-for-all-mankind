package pl.iptv.owntv.uinuvio

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.iptv.owntv.uinuvio.engine.NuvioScrubSteps

class NuvioScrubStepsTest {
    @Test
    fun acceleratesStepsWithConsecutivePressesAndClampsBounds() {
        assertEquals(10_000L, NuvioScrubSteps.stepMs(1))
        assertEquals(10_000L, NuvioScrubSteps.stepMs(2))
        assertEquals(30_000L, NuvioScrubSteps.stepMs(3))
        assertEquals(30_000L, NuvioScrubSteps.stepMs(5))
        assertEquals(60_000L, NuvioScrubSteps.stepMs(6))
        assertEquals(60_000L, NuvioScrubSteps.stepMs(9))
        assertEquals(120_000L, NuvioScrubSteps.stepMs(10))

        assertEquals(0L, NuvioScrubSteps.heldBackTo(-5_000L, 0L, 120_000L))
        assertEquals(120_000L, NuvioScrubSteps.heldBackTo(200_000L, 0L, 120_000L))
        assertEquals(45_000L, NuvioScrubSteps.heldBackTo(45_000L, 0L, 120_000L))
    }
}
