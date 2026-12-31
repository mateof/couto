package io.github.mateof.couto.lockedboot

import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.monitor.CrashGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockedBootGuardTest {
    private val normal = TestStorage()
    private val copy = TestStorage()
    private val released = mutableListOf<String>()
    private var now = 1_000_000L

    private fun normalGuard() = CrashGuard(normal.open(), 1, { now }, { released += "lock" }, {})

    private fun guard() = lockedBootGuard(copy.open(), 1) { now }

    @Test
    fun `two failures before the unlock turn the minimal mode off for 30 minutes`() {
        guard().record()
        assertFalse(guard().isLockReleased())

        guard().record()
        assertTrue(guard().isLockReleased())

        now += 30 * 60_000 - 1
        assertTrue(guard().isLockReleased())
        now += 1
        assertFalse(guard().isLockReleased())
    }

    @Test
    fun `failures before the unlock never release the real lock nor count for the usual guard`() {
        repeat(5) { guard().record() }

        assertTrue(released.isEmpty())
        assertFalse(normalGuard().isFailing())
        assertFalse(normalGuard().isLockReleased())
        repeat(2) { normalGuard().record() }
        assertTrue(released.isEmpty())
    }
}
