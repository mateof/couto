package io.github.mateof.couto.security

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinAttemptsTest {
    private val start = BootTime(bootCount = 7, elapsed = Duration.ofHours(3), clock = Instant.parse("2026-03-10T17:00:00Z"))

    private fun failures(count: Int) = (1..count).fold(PinAttempts()) { attempts, _ -> attempts.afterFailure(start) }

    private fun later(seconds: Long) = start.copy(elapsed = start.elapsed.plusSeconds(seconds))

    @Test
    fun `four failures do not lock and the fifth locks for 30 seconds`() {
        assertEquals(Duration.ZERO, failures(4).lockRemaining(start))
        assertEquals(1, failures(4).attemptsLeft)
        assertFalse(failures(4).isLockout)
        assertTrue(failures(5).isLockout)
        assertEquals(Duration.ofSeconds(30), failures(5).lockRemaining(start))
        assertEquals(Duration.ofSeconds(1), failures(5).lockRemaining(later(29)))
        assertEquals(Duration.ZERO, failures(5).lockRemaining(later(30)))
    }

    @Test
    fun `each failure after that doubles the wait up to one hour`() {
        val waits = (5..14).map { failures(it).lockRemaining(start).seconds }

        assertEquals(listOf<Long>(30, 60, 120, 240, 480, 960, 1920, 3600, 3600, 3600), waits)
    }

    private fun restarted(clockSeconds: Long, bootSeconds: Long) =
        BootTime(bootCount = 8, elapsed = Duration.ofSeconds(bootSeconds), clock = start.clock.plusSeconds(clockSeconds))

    @Test
    fun `restarting the phone neither shortens nor restarts the wait`() {
        assertEquals(Duration.ofSeconds(10), failures(5).lockRemaining(restarted(clockSeconds = 20, bootSeconds = 5)))
        assertEquals(Duration.ofMinutes(1), failures(20).lockRemaining(restarted(clockSeconds = 59 * 60, bootSeconds = 5)))
    }

    @Test
    fun `with a clock that went back after a restart the time since the start counts`() {
        assertEquals(Duration.ofSeconds(10), failures(5).lockRemaining(restarted(clockSeconds = -86_400, bootSeconds = 20)))
    }

    @Test
    fun `the wait is never longer than one hour`() {
        assertEquals(Duration.ofHours(1), failures(500).lockRemaining(start))
    }
}
