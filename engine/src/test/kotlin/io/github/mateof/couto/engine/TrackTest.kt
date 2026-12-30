package io.github.mateof.couto.engine

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTest {
    private val start = Instant.parse("2026-03-10T17:00:00Z")
    private val minute = Duration.ofMinutes(1)
    private val sampler = TrackSampler(minute)

    private fun at(seconds: Long, metersNorth: Double = 0.0, accuracy: Int = 10) =
        Position(start.plusSeconds(seconds), 42.0 + metersNorth / 111_195, -8.0, accuracy)

    @Test
    fun `the distance is the one on the ground`() {
        assertEquals(100.0, at(0).metersTo(at(0, 100.0)), 0.1)
        assertEquals(82.6, Position(start, 42.0, -8.0, 1).metersTo(Position(start, 42.0, -8.001, 1)), 0.2)
        assertEquals(0.0, at(0).metersTo(at(9)), 0.0)
    }

    @Test
    fun `the first position is kept and later ones only after moving more than 25 meters`() {
        assertTrue(sampler.keep(at(0)))
        assertFalse(sampler.keep(at(60, 24.0)))
        assertTrue(sampler.keep(at(120, 26.0)))
        assertFalse(sampler.keep(at(180, 40.0)))
        assertTrue(sampler.keep(at(240, 52.0)))
    }

    @Test
    fun `moving less than what the position can be wrong is not moving`() {
        sampler.keep(at(0))

        assertFalse(sampler.keep(at(60, 80.0, accuracy = 100)))
        assertTrue(sampler.keep(at(120, 120.0, accuracy = 100)))
    }

    @Test
    fun `positions that arrive before their time are not kept however far they are`() {
        sampler.keep(at(0))

        assertFalse(sampler.keep(at(47, 500.0)))
        assertTrue(sampler.keep(at(48, 500.0)))
    }

    @Test
    fun `a much more exact position is kept without moving`() {
        sampler.keep(at(0, accuracy = 800))

        assertFalse(sampler.keep(at(60, accuracy = 500)))
        assertTrue(sampler.keep(at(120, accuracy = 12)))
        assertFalse(sampler.keep(at(180, accuracy = 6)))
    }

    @Test
    fun `a still phone keeps one position every quarter of an hour`() {
        val kept = (0L..120L).count { sampler.keep(at(it * 60)) }

        assertEquals(9, kept)
    }

    @Test
    fun `a clock that goes back does not stop the route`() {
        sampler.keep(at(3_600))

        assertTrue(sampler.keep(at(0)))
    }

    @Test
    fun `it asks as often as wanted with the screen on or moving and every five minutes at rest`() {
        sampler.keep(at(0))
        assertEquals(minute, sampler.interval(isInteractive = true, now = start))
        assertEquals(Duration.ofMinutes(5), sampler.interval(isInteractive = false, now = start))

        sampler.keep(at(60, 100.0))

        assertEquals(minute, sampler.interval(isInteractive = false, now = start.plusSeconds(359)))
        assertEquals(Duration.ofMinutes(5), sampler.interval(isInteractive = false, now = start.plusSeconds(360)))
        assertEquals(Duration.ofHours(1), TrackSampler(Duration.ofHours(1)).interval(isInteractive = false, now = start))
    }
}
