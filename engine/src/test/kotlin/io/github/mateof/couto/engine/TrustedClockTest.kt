package io.github.mateof.couto.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustedClockTest {
    private val anchor = ClockAnchor(trustedMillis = 1_000_000, elapsedMillis = 5_000)

    @Test
    fun `time advances with the monotonic clock even if someone changes the system one`() {
        assertEquals(1_060_000, trustedMillis(anchor, wallMillis = 9_999_999_999, elapsedMillis = 65_000))
    }

    @Test
    fun `without a trusted reference the system time is used`() {
        assertEquals(42, trustedMillis(null, wallMillis = 42, elapsedMillis = 65_000))
    }

    @Test
    fun `only a difference of more than two minutes is suspicious`() {
        assertFalse(isClockSuspicious(anchor, wallMillis = 1_120_000, elapsedMillis = 5_000))
        assertTrue(isClockSuspicious(anchor, wallMillis = 1_120_001, elapsedMillis = 5_000))
        assertTrue(isClockSuspicious(anchor, wallMillis = 879_999, elapsedMillis = 5_000))
        assertFalse(isClockSuspicious(null, wallMillis = 0, elapsedMillis = 5_000))
    }
}
