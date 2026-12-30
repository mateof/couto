package io.github.mateof.couto.policy

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoleKeeperTest {
    private val keyboard = TestRole("keyboard")
    private val dialer = TestRole("dialer")
    private val launcher = TestLauncher()
    private val waiting = mutableListOf<Runnable>()
    private val failures = mutableListOf<Throwable>()
    private var changes = 0
    private var elapsed = 0L
    private val all = setOf("other keyboard", "other dialer", "other launcher")
    private val keeper = RoleKeeper(
        keyboard, dialer, launcher,
        background = Executor(waiting::add),
        elapsedMillis = { elapsed },
        onChanged = { changes++ },
        onFailure = failures::add,
    )

    private fun runWaiting() = waiting.toList().also { waiting.clear() }.forEach(Runnable::run)

    @Test
    fun `a keyboard that cannot be changed does not stop the dialer nor the launcher`() {
        keyboard.failure = IllegalStateException("rejected")

        keeper.moveAwayFrom(all, isScreenLocked = false)
        runWaiting()

        assertEquals("system dialer", dialer.active)
        assertEquals(all, launcher.avoided)
        assertEquals(setOf("other keyboard"), keeper.moveAwayFrom(all, isScreenLocked = false))
        assertEquals(1, failures.size)
    }

    @Test
    fun `a launcher that cannot be changed is reported`() {
        launcher.failure = SecurityException("rejected")

        assertEquals(setOf("other launcher"), keeper.moveAwayFrom(all, isScreenLocked = false))
        assertEquals("system keyboard", keyboard.active)
    }

    @Test
    fun `the dialer changes in the background because Android can take twenty seconds`() {
        assertEquals(emptySet<String>(), keeper.moveAwayFrom(all, isScreenLocked = false))
        keeper.moveAwayFrom(all, isScreenLocked = false)

        assertEquals("other dialer", dialer.active)
        assertEquals(1, waiting.size)
        assertTrue("other dialer" in keeper.neededApps())

        changes = 0
        runWaiting()

        assertEquals(1, changes)
        assertTrue("other dialer" !in keeper.neededApps())
    }

    @Test
    fun `a dialer that Android rejects is reported kept usable and tried again later`() {
        dialer.failure = IllegalArgumentException("Failed to set the default dialer")
        keeper.moveAwayFrom(all, isScreenLocked = false)
        runWaiting()

        assertEquals(setOf("other dialer"), keeper.moveAwayFrom(all, isScreenLocked = false))
        assertEquals(0, waiting.size)
        assertTrue("other dialer" in keeper.neededApps())

        elapsed += 10 * 60 * 1000
        keeper.moveAwayFrom(all, isScreenLocked = false)
        assertEquals(1, waiting.size)
    }

    @Test
    fun `a change that Android accepts and does not apply is reported and tried again after the same wait`() {
        keyboard.isIgnored = true
        assertEquals(emptySet<String>(), keeper.moveAwayFrom(all, isScreenLocked = false))

        elapsed += 5_000
        repeat(3) { assertEquals(setOf("other keyboard"), keeper.moveAwayFrom(all, isScreenLocked = false)) }
        assertEquals(1, keyboard.requests)
        assertEquals(1, failures.size)

        elapsed += 10 * 60 * 1000
        keeper.moveAwayFrom(all, isScreenLocked = false)
        assertEquals(2, keyboard.requests)
    }

    @Test
    fun `a change that Android applies a moment later is not a failure nor asked twice`() {
        keyboard.isIgnored = true
        keeper.moveAwayFrom(all, isScreenLocked = false)
        elapsed += 1_000
        assertEquals(emptySet<String>(), keeper.moveAwayFrom(all, isScreenLocked = false))

        keyboard.active = "system keyboard"
        elapsed += 60_000

        assertEquals(emptySet<String>(), keeper.moveAwayFrom(all, isScreenLocked = false))
        assertEquals(1, keyboard.requests)
        assertEquals(emptyList<Throwable>(), failures)
    }

    @Test
    fun `a blocked keyboard chosen again before the next check is changed again`() {
        keeper.moveAwayFrom(all, isScreenLocked = false)
        assertEquals("system keyboard", keyboard.active)

        keyboard.active = "other keyboard"
        elapsed += 5_000

        assertEquals(emptySet<String>(), keeper.moveAwayFrom(all, isScreenLocked = false))
        assertEquals("system keyboard", keyboard.active)
        assertEquals(2, keyboard.requests)
        assertEquals(emptyList<Throwable>(), failures)
    }

    @Test
    fun `with the screen locked the launcher is not forced`() {
        keeper.moveAwayFrom(all, isScreenLocked = true)

        assertEquals(null, launcher.avoided)
    }

    @Test
    fun `when Android does not answer the last known apps stay needed`() {
        keeper.neededApps()
        dialer.isUnreadable = true

        assertTrue("other dialer" in keeper.neededApps())
        assertEquals(1, failures.size)
    }
}

private class TestRole(private val name: String) : SystemRole {
    var active = "other $name"
    var failure: RuntimeException? = null
    var isUnreadable = false
    var isIgnored = false
    var requests = 0

    override fun holders(): RoleHolders {
        check(!isUnreadable)
        return RoleHolders(active, setOf("system $name"), setOf("other $name"))
    }

    override fun giveTo(app: String) {
        requests++
        failure?.let { throw it }
        if (!isIgnored) active = app
    }
}

private class TestLauncher : LauncherRole {
    var avoided: Set<String>? = null
    var failure: RuntimeException? = null

    override fun holders() = RoleHolders("other launcher", setOf("system launcher"), setOf("other launcher"))

    override fun avoid(blocked: Set<String>) {
        failure?.let { throw it }
        avoided = blocked
    }

    override fun release() = Unit
}
