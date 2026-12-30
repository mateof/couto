package io.github.mateof.couto.trebello

import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlanTest {
    private var elapsed = 1_000_000L
    private var random = 1.0
    private val plan = SyncPlan({ elapsed }, { random })

    @Test
    fun `it starts at once and then every minute or every five with the screen off`() {
        assertEquals(0, plan.waitMillis)

        plan.succeeded(isInteractive = true)
        assertEquals(60_000, plan.waitMillis)
        plan.sleep()
        assertEquals(300_000, plan.waitMillis)
        plan.succeeded(isInteractive = false)
        assertEquals(300_000, plan.waitMillis)
    }

    @Test
    fun `following the server it asks every five minutes or every fifteen with the screen off and sooner once it stops`() {
        plan.follow(true, isInteractive = true)
        plan.succeeded(isInteractive = true)
        assertEquals(300_000, plan.waitMillis)
        plan.sleep()
        assertEquals(900_000, plan.waitMillis)
        plan.succeeded(isInteractive = false)
        assertEquals(900_000, plan.waitMillis)

        plan.follow(false, isInteractive = false)
        assertEquals(300_000, plan.waitMillis)
        plan.follow(false, isInteractive = true)
        assertEquals(60_000, plan.waitMillis)
    }

    @Test
    fun `following the server it reads when asked when it failed or after a while but not only to send`() {
        plan.follow(true, isInteractive = true)
        assertTrue(plan.takeReading(isInteractive = true))

        plan.askNow(isToRead = false)
        assertFalse(plan.takeReading(isInteractive = true))
        plan.askNow()
        plan.askNow(isToRead = false)
        assertTrue(plan.takeReading(isInteractive = true))
        plan.failed(isInteractive = true, retryAfter = null)
        assertTrue(plan.takeReading(isInteractive = true))
        elapsed += 299_999
        assertFalse(plan.takeReading(isInteractive = true))
        elapsed += 1
        assertTrue(plan.takeReading(isInteractive = true))

        plan.follow(false, isInteractive = true)
        plan.askNow(isToRead = false)
        assertTrue(plan.takeReading(isInteractive = true))
    }

    @Test
    fun `with something waiting to be sent it comes back when it is allowed and never later than usual`() {
        plan.succeeded(isInteractive = false, waitingMillis = 90_000)
        assertEquals(90_000, plan.waitMillis)
        plan.succeeded(isInteractive = true, waitingMillis = 0)
        assertEquals(1_000, plan.waitMillis)
        plan.succeeded(isInteractive = true, waitingMillis = 3_600_000)
        assertEquals(60_000, plan.waitMillis)
    }

    @Test
    fun `failures wait longer each time up to a limit and never all at the same moment`() {
        val waits = List(8) {
            plan.failed(isInteractive = true, retryAfter = null)
            plan.waitMillis / 1_000
        }
        assertEquals(listOf(30L, 60, 120, 240, 480, 900, 900, 900), waits)

        random = 0.0
        plan.failed(isInteractive = true, retryAfter = null)
        assertEquals(450_000, plan.waitMillis)
    }

    @Test
    fun `a success forgets the failures`() {
        repeat(5) { plan.failed(isInteractive = true, retryAfter = null) }
        plan.succeeded(isInteractive = true)
        plan.failed(isInteractive = true, retryAfter = null)

        assertEquals(30_000, plan.waitMillis)
    }

    @Test
    fun `turning on the screen skips the own wait but not the one the server asked for`() {
        plan.failed(isInteractive = true, retryAfter = null)
        plan.askNow()
        assertEquals(0, plan.waitMillis)

        plan.failed(isInteractive = true, retryAfter = Duration.ofSeconds(90))
        plan.askNow()
        assertEquals(90_000, plan.waitMillis)
    }

    @Test
    fun `the server cannot ask for more than an hour`() {
        plan.failed(isInteractive = true, retryAfter = Duration.ofDays(365))

        assertEquals(Duration.ofHours(1).toMillis(), plan.waitMillis)
    }

    @Test
    fun `what is asked during a synchronization is not lost`() {
        plan.started()
        plan.askNow()
        plan.failed(isInteractive = true, retryAfter = null)
        assertEquals(0, plan.waitMillis)

        plan.started()
        plan.failed(isInteractive = true, retryAfter = null)
        assertTrue(plan.waitMillis > 0)
    }

    @Test
    fun `linking again does not inherit any wait`() {
        plan.failed(isInteractive = true, retryAfter = Duration.ofMinutes(30))
        plan.restart()

        assertEquals(0, plan.waitMillis)
    }
}
