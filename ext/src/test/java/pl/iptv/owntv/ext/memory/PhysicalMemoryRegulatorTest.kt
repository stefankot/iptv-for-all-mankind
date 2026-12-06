package pl.iptv.owntv.ext.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class PhysicalMemoryRegulatorTest {
    @Test
    fun classifiesPhysicalRamTiersCorrectly() {
        val gib = 1024L * 1024L * 1024L
        assertEquals(
            PhysicalMemoryRegulator.RamTier.LOW_RAM,
            PhysicalMemoryRegulator.classify((2.0 * gib).toLong(), (0.8 * gib).toLong()),
        )
        assertEquals(
            PhysicalMemoryRegulator.RamTier.MID_RAM,
            PhysicalMemoryRegulator.classify((3.69 * gib).toLong(), (1.5 * gib).toLong()),
        )
        assertEquals(
            PhysicalMemoryRegulator.RamTier.HIGH_RAM,
            PhysicalMemoryRegulator.classify((6.0 * gib).toLong(), (3.0 * gib).toLong()),
        )
    }

    @Test
    fun downgradesTierOnPsiOrLowAvailPressure() {
        val gib = 1024L * 1024L * 1024L
        assertEquals(
            PhysicalMemoryRegulator.RamTier.LOW_RAM,
            PhysicalMemoryRegulator.classify((4.0 * gib).toLong(), (2.0 * gib).toLong(), psiSomeAvg10 = 5.0, psiFullAvg10 = 18.0),
        )
        assertEquals(
            PhysicalMemoryRegulator.RamTier.LOW_RAM,
            PhysicalMemoryRegulator.classify((4.0 * gib).toLong(), (0.3 * gib).toLong()),
        )
    }
}
