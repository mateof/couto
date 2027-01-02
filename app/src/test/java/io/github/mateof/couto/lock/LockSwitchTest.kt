package io.github.mateof.couto.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LockSwitchTest {
    private val pieces = TestPieces()
    private val switch = LockSwitch(pieces)
    private val apps = setOf("couto", "dialer")
    private val combinations = listOf(emptySet<String>() to false, emptySet<String>() to true, apps to false, apps to true)

    @Test
    fun `whatever a restart left saved the service start never opens a screen that cannot open`() {
        combinations.forEach { (allowed, isScreenEnabled) ->
            pieces.restartWith(allowed, isScreenEnabled)

            switch.openIfComplete()

            assertEquals(allowed.isNotEmpty() && isScreenEnabled, pieces.isOpen)
        }
    }

    @Test
    fun `whatever a restart left saved locking ends with everything in place and the screen open`() {
        combinations.dropLast(1).forEach { (allowed, isScreenEnabled) ->
            pieces.restartWith(allowed, isScreenEnabled)
            assertFalse(switch.isOnWith(apps))

            switch.turnOn(apps)

            assertTrue(switch.isOnWith(apps) && pieces.isHomePinned && pieces.isOpen)
        }
    }

    @Test
    fun `a change of allowed apps does not open the screen again over the app in use`() {
        switch.turnOn(apps)
        pieces.isOpen = false

        switch.turnOn(apps + "music")

        assertTrue(switch.isOnWith(apps + "music"))
        assertFalse(pieces.isOpen)
    }

    @Test
    fun `whatever a restart left saved unlocking removes it all`() {
        combinations.forEach { (allowed, isScreenEnabled) ->
            pieces.restartWith(allowed, isScreenEnabled)

            switch.turnOff()

            assertFalse(switch.hasRemains || pieces.isHomePinned)
        }
    }

    @Test
    fun `unlocking leaves the lock before undoing it and closes its screen last`() {
        switch.turnOn(apps)
        pieces.steps.clear()

        switch.turnOff()

        assertEquals(listOf("leave", "unpin", "allow 0", "screen false"), pieces.steps)
    }

    @Test
    fun `an unlock that fails at any step still shows remains and the next one finishes it`() {
        listOf("unpin", "allow 0", "screen false").forEach { step ->
            pieces.restartWith(apps, true)
            pieces.failingStep = step
            assertThrows(IllegalStateException::class.java) { switch.turnOff() }
            assertTrue(step, switch.hasRemains)

            pieces.failingStep = null
            switch.turnOff()

            assertFalse(step, switch.hasRemains || pieces.isHomePinned)
        }
    }

    @Test
    fun `a lock that fails before its screen is ready does not count as locked and is tried again`() {
        listOf("features", "pin", "screen true").forEach { step ->
            pieces.restartWith(emptySet(), false)
            pieces.failingStep = step
            assertThrows(IllegalStateException::class.java) { switch.turnOn(apps) }
            assertFalse(step, switch.isOnWith(apps))

            pieces.failingStep = null
            switch.turnOn(apps)

            assertTrue(step, switch.isOnWith(apps) && pieces.isHomePinned && pieces.isOpen)
        }
    }

    @Test
    fun `clearing the remains never undoes a lock in force`() {
        switch.turnOn(apps)

        switch.clearRemains()

        assertTrue(switch.isOnWith(apps) && pieces.isHomePinned)
    }

    @Test
    fun `clearing the remains removes a screen without a lock`() {
        pieces.restartWith(emptySet(), true)

        switch.clearRemains()

        assertFalse(switch.hasRemains || pieces.isHomePinned)
    }

    @Test
    fun `without being the administrator only its own screen is disabled`() {
        pieces.restartWith(emptySet(), true)
        pieces.isOwner = false

        switch.clearRemains()

        assertEquals(listOf("screen false"), pieces.steps)
    }
}

private class TestPieces : LockPieces {
    val steps = mutableListOf<String>()
    var failingStep: String? = null
    var isHomePinned = false
    var isOpen = false
    private var packages = emptySet<String>()

    override var isScreenEnabled = false
    override var isOwner = true
    override val isPermitted: Boolean
        get() = packages.isNotEmpty()

    fun restartWith(allowed: Set<String>, isScreenEnabled: Boolean) {
        packages = allowed
        this.isScreenEnabled = isScreenEnabled
        isHomePinned = isScreenEnabled
        isOpen = false
        steps.clear()
    }

    private fun step(name: String) {
        check(name != failingStep) { "Android rejected $name" }
        steps += name
    }

    override fun allowed() = packages

    override fun allow(packages: Set<String>) {
        step("allow ${packages.size}")
        this.packages = packages
    }

    override fun setFeatures() = step("features")

    override fun pinHome() {
        step("pin")
        isHomePinned = true
    }

    override fun unpinHome() {
        step("unpin")
        isHomePinned = false
    }

    override fun enableScreen(isEnabled: Boolean) {
        step("screen $isEnabled")
        isScreenEnabled = isEnabled
    }

    override fun leaving(change: () -> Unit) {
        step("leave")
        change()
    }

    override fun open() {
        check(isPermitted && isScreenEnabled) { "The lock screen is disabled" }
        isOpen = true
    }
}
