package io.github.mateof.couto.monitor

import io.github.mateof.couto.data.TestStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashGuardTest {
    private val test = TestStorage()
    private val events = mutableListOf<String>()
    private var now = 1_000_000L

    private var version = 1

    private fun guard() = CrashGuard(test.open(), version, { now }, { events += "released" }, { events += "reported" })

    @Test
    fun `the third failure releases the lock and the next process remembers it`() {
        repeat(2) { guard().record() }
        assertEquals(emptyList<String>(), events)

        guard().record()

        assertEquals(listOf("released", "reported"), events)
        assertTrue(guard().isLockReleased())
    }

    @Test
    fun `with a full disk failures cannot be counted so the first one releases the lock`() {
        test.disk.isFull = true

        guard().record()

        assertEquals(listOf("released", "reported"), events)
    }

    @Test
    fun `a damaged count does not stop the guard from working`() {
        test.damage("crashes.json", test.main)

        assertFalse(guard().isLockReleased())
        repeat(3) { guard().record() }
        assertEquals(listOf("released", "reported"), events)
    }

    @Test
    fun `the next process knows that the previous ones failed`() {
        guard().record()
        assertFalse(guard().isFailing())

        guard().record()

        assertTrue(guard().isFailing())
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `a new version protects from its first start and has its own count of failures`() {
        repeat(3) { guard().record() }
        assertTrue(guard().isLockReleased())

        version = 2

        assertFalse(guard().isLockReleased())
        assertFalse(guard().isFailing())
        repeat(2) { guard().record() }
        assertFalse(guard().isLockReleased())
        assertTrue(guard().isFailing())
        guard().record()
        assertTrue(guard().isLockReleased())
    }

    @Test
    fun `the failures saved by a previous version are still counted`() {
        test.install("52bf361", "crashes.json")

        assertFalse(guard().isFailing())
        repeat(3) { guard().record() }

        assertEquals(listOf("released", "reported"), events)
    }
}
