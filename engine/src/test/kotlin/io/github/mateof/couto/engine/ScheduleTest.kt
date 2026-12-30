package io.github.mateof.couto.engine

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTest {
    private fun isActive(schedule: Schedule, moment: String) =
        activeWindows(listOf(schedule), at(moment)).isNotEmpty()

    @Test
    fun `a schedule from 22 to 7 covers 23 and 6h59 but not 7`() {
        assertTrue(isActive(night(), "2026-03-10T22:00"))
        assertTrue(isActive(night(), "2026-03-10T23:00"))
        assertTrue(isActive(night(), "2026-03-11T06:59"))
        assertTrue(!isActive(night(), "2026-03-11T07:00"))
        assertTrue(!isActive(night(), "2026-03-10T21:59"))
    }

    @Test
    fun `the chosen day is the one when the schedule starts`() {
        val fridayNight = night(days = setOf(DayOfWeek.FRIDAY))

        assertTrue(isActive(fridayNight, "2026-03-14T06:00"))
        assertTrue(!isActive(fridayNight, "2026-03-13T06:00"))
        assertTrue(!isActive(fridayNight, "2026-03-14T23:00"))
    }

    @Test
    fun `equal start and end cover the whole day`() {
        val allDay = night(days = setOf(DayOfWeek.TUESDAY)).copy(start = LocalTime.of(8, 0), end = LocalTime.of(8, 0))

        assertTrue(isActive(allDay, "2026-03-10T08:00"))
        assertTrue(isActive(allDay, "2026-03-11T07:59"))
        assertTrue(!isActive(allDay, "2026-03-11T08:00"))
    }

    @Test
    fun `the night when clocks go forward still ends at 7 and lasts one hour less`() {
        val window = activeWindows(listOf(night()), at("2026-03-29T01:30")).single()

        assertEquals(at("2026-03-29T07:00"), window.end)
        assertEquals(Duration.ofHours(8), Duration.between(window.start, window.end))
    }

    @Test
    fun `the night when clocks go back still ends at 7 and lasts one hour more`() {
        val window = activeWindows(listOf(night()), at("2026-10-25T01:30")).single()

        assertEquals(at("2026-10-25T07:00"), window.end)
        assertEquals(Duration.ofHours(10), Duration.between(window.start, window.end))
    }

    @Test
    fun `an end inside the repeated hour waits for the second time it happens`() {
        val schedule = night().copy(end = LocalTime.of(2, 30))
        val firstPass = at("2026-10-25T02:40").withEarlierOffsetAtOverlap()

        assertTrue(activeWindows(listOf(schedule), firstPass).isNotEmpty())
        assertTrue(activeWindows(listOf(schedule), at("2026-10-25T02:30").withLaterOffsetAtOverlap()).isEmpty())
    }

    @Test
    fun `the next window is the first one that has not started`() {
        assertEquals(at("2026-03-10T22:00"), nextWindow(listOf(night()), at("2026-03-10T17:00"))?.start)
        assertEquals(at("2026-03-11T22:00"), nextWindow(listOf(night()), at("2026-03-10T23:00"))?.start)
        assertNull(nextWindow(emptyList(), at("2026-03-10T17:00")))
    }

    @Test
    fun `a weekly schedule finds its next window on the same weekday`() {
        val weekly = night(days = setOf(DayOfWeek.TUESDAY))

        assertEquals(at("2026-03-17T22:00"), nextWindow(listOf(weekly), at("2026-03-10T22:00"))?.start)
    }
}
