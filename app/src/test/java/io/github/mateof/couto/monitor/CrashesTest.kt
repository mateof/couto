package io.github.mateof.couto.monitor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashesTest {
    private val minute = 60_000L
    private val start = 1_000 * minute

    private fun crashesAt(vararg minutes: Long) =
        minutes.fold(Crashes()) { crashes, at -> crashes.afterCrash(start + at * minute) }

    @Test
    fun `three crashes in five minutes release the screen lock for a while`() {
        val crashes = crashesAt(0, 2, 5)

        assertTrue(crashes.isLockReleased(start + 5 * minute))
        assertTrue(crashes.isLockReleased(start + 34 * minute))
        assertFalse(crashes.isLockReleased(start + 35 * minute))
    }

    @Test
    fun `two crashes or three far apart keep the screen lock`() {
        assertFalse(crashesAt(0, 1).isLockReleased(start + minute))
        assertFalse(crashesAt(0, 3, 6).isLockReleased(start + 6 * minute))
    }

    @Test
    fun `it is failing after two crashes in less than an hour even if they are far apart`() {
        assertFalse(crashesAt(0).isFailing(start))
        assertTrue(crashesAt(0, 15).isFailing(start + 15 * minute))
        assertTrue(crashesAt(0, 15, 30, 45, 60).isFailing(start + 104 * minute))
        assertTrue(crashesAt(0, 1, 2, 17).isFailing(start + 17 * minute))
    }

    @Test
    fun `it is no longer failing an hour after the last crash but one`() {
        assertFalse(crashesAt(0, 15).isFailing(start + 60 * minute))
        assertFalse(crashesAt(0, 61).isFailing(start + 61 * minute))
        assertFalse(crashesAt(10, 11).isFailing(start))
    }
}
