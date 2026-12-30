package com.system.dashboard
import org.junit.Assert.assertEquals
import org.junit.Test
class NetworkTestMath {
    @Test fun units() {
        assertEquals(80.0, mbps(10_000_000, 1_000_000_000), 0.00001)
        assertEquals(10.0, mbps(10_000_000, 1_000_000_000) / 8, 0.00001)
    }
    @Test fun latencyVariation() {
        assertEquals(3.0, jitter(listOf(10.0, 12.0, 16.0)), 0.00001)
        assertEquals(0.0, jitter(emptyList()), 0.00001)
    }
}
