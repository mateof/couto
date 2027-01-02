package io.github.mateof.couto.policy

import io.github.mateof.couto.data.TestStorage
import io.github.mateof.couto.data.suspendedApps
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.engine.AppAccess
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.Decision
import io.github.mateof.couto.engine.LockOrder
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.AdminUnlock
import io.github.mateof.couto.engine.Situation
import io.github.mateof.couto.engine.decide
import io.github.mateof.couto.lock.LockScreenControl
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyApplierTest {
    private val test = TestStorage()
    private val suspender = TestSuspender()
    private val lock = TestLock()
    private val roles = TestRoles()
    private val failures = mutableListOf<Throwable>()
    private var elapsed = 0L
    private val applier = applier()

    private fun applier() = PolicyApplier(suspender, lock, roles, test.open().suspendedApps(), { elapsed }, failures::add)

    private fun blocking(vararg apps: String, essential: Set<String> = emptySet(), isLocked: Boolean = false): Decision {
        val now = ZonedDateTime.parse("2026-03-10T17:00:00+01:00[Europe/Madrid]")
        return decide(
            Situation(
                now = now,
                rules = RuleSet(apps = apps.associateWith { AppAccess.BLOCKED }),
                usage = DailyUsage(now.toLocalDate()),
                extra = null,
                lock = LockOrder("one").takeIf { isLocked },
                unlock = AdminUnlock(),
                apps = apps.toSet() + "chat",
                essential = essential,
                unreviewed = emptySet(),
                visible = emptySet(),
                hasUsageAccess = true,
            ),
        )
    }

    @Test
    fun `it pauses the blocked apps once and resumes them when they are free`() {
        assertEquals(setOf("game"), applier.apply(blocking("game"), canLockScreen = true).blocked)
        assertEquals(emptySet<String>(), applier.apply(blocking("game"), canLockScreen = true).blocked)
        applier.apply(blocking(), canLockScreen = true)

        assertEquals(listOf(setOf("game") to true, setOf("game") to false), suspender.calls)
    }

    @Test
    fun `an app paused earlier that is now essential is resumed also after a restart`() {
        applier.apply(blocking("keyboard"), canLockScreen = true)

        applier().apply(blocking("keyboard", essential = setOf("keyboard")), canLockScreen = true)

        assertEquals(emptySet<String>(), suspender.byCouto)
    }

    @Test
    fun `an app already paused by another app is paused by Couto too`() {
        suspender.byOthers += "game"

        applier.apply(blocking("game"), canLockScreen = true)

        assertEquals(setOf("game"), suspender.byCouto)
        assertEquals(setOf("game"), test.open().suspendedApps().read().valueOrNull())
    }

    @Test
    fun `a refused app is not tried in every cycle but later and after a change of apps`() {
        suspender.refused += "store"
        assertEquals(setOf("store"), applier.apply(blocking("store"), canLockScreen = true).rejected)
        repeat(20) { applier.apply(blocking("store"), canLockScreen = true) }
        assertEquals(1, suspender.calls.size)

        elapsed += 10 * 60 * 1000
        applier.apply(blocking("store"), canLockScreen = true)
        assertEquals(2, suspender.calls.size)

        applier.forgetApplied()
        applier.apply(blocking("store"), canLockScreen = true)
        assertEquals(3, suspender.calls.size)
    }

    @Test
    fun `with a full disk apps are paused and the screen locked anyway`() {
        test.disk.isFull = true

        applier.apply(blocking("game", isLocked = true), canLockScreen = true)

        assertTrue(lock.isActive)
        assertTrue("game" in suspender.byCouto)
    }

    @Test
    fun `after repeated failures the screen is released and apps stay paused`() {
        applier.apply(blocking("game", isLocked = true), canLockScreen = true)
        applier.apply(blocking("game", isLocked = true), canLockScreen = false)

        assertFalse(lock.isActive)
        assertTrue("game" in suspender.byCouto)
    }

    @Test
    fun `the screen is locked and the apps paused before changing the keyboard dialer or launcher`() {
        roles.onMove = {
            assertTrue(lock.isActive)
            assertTrue("game" in suspender.byCouto)
        }

        applier.apply(blocking("game", isLocked = true), canLockScreen = true)

        assertEquals(setOf("game"), roles.blocked)
    }

    @Test
    fun `an app in use as keyboard dialer or launcher is paused as soon as it is replaced`() {
        roles.needed = setOf("dialer")
        roles.onMove = { roles.needed = emptySet() }

        val change = applier.apply(blocking("dialer", "game"), canLockScreen = true)

        assertEquals(setOf("dialer", "game"), change.blocked)
        assertEquals(setOf("dialer", "game"), suspender.byCouto)
    }

    @Test
    fun `the only dialer is not paused although it is blocked and the rest are`() {
        roles.needed = setOf("dialer")
        roles.unchanged = setOf("dialer")

        val change = applier.apply(blocking("dialer", "game"), canLockScreen = true)

        assertEquals(setOf("game"), suspender.byCouto)
        assertEquals(setOf("dialer"), change.unchangedRoles)
    }

    @Test
    fun `apps are paused although the screen cannot be locked and the failure is reported`() {
        lock.failure = SecurityException("rejected")

        val change = applier.apply(blocking("game", isLocked = true), canLockScreen = true)

        assertTrue(change.hasFailedStep)
        assertTrue("game" in suspender.byCouto)
        assertEquals(1, failures.size)
    }

    @Test
    fun `the screen is locked although the launcher cannot be released nor the apps paused`() {
        roles.releaseFailure = SecurityException("rejected")
        suspender.failure = IllegalStateException("rejected")

        val change = applier.apply(blocking("game", isLocked = true), canLockScreen = true)

        assertTrue(change.hasFailedStep)
        assertTrue(lock.isActive)
    }

    @Test
    fun `the forced launcher is released before locking because Android opens the lock screen as home`() {
        roles.onRelease = { assertFalse(lock.isActive) }

        applier.apply(blocking("launcher", isLocked = true), canLockScreen = true)

        assertTrue(roles.isReleased)
        assertTrue(roles.isScreenLocked)
        assertTrue(lock.isActive)
    }

    @Test
    fun `the remains of a lock are removed although nothing is locked`() {
        lock.hasRemains = true

        applier.apply(blocking(isLocked = false), canLockScreen = true)

        assertFalse(lock.hasRemains)
    }
}

private class TestLock : LockScreenControl {
    private var allowed: Set<String>? = null
    var failure: RuntimeException? = null

    override val isActive: Boolean
        get() = allowed != null

    override var hasRemains = false
        get() = field || isActive

    override fun isLockedWith(allowedApps: Set<String>) = allowed == allowedApps

    override fun activate(allowedApps: Set<String>) {
        failure?.let { throw it }
        allowed = allowedApps
    }

    override fun deactivate() {
        allowed = null
        hasRemains = false
    }
}

private class TestRoles : RoleFallback {
    var blocked = emptySet<String>()
    var needed = emptySet<String>()
    var unchanged = emptySet<String>()
    var isScreenLocked = false
    var isReleased = false
    var releaseFailure: RuntimeException? = null
    var onMove = {}
    var onRelease = {}

    override fun neededApps() = needed

    override fun releaseLauncher() {
        releaseFailure?.let { throw it }
        onRelease()
        isReleased = true
    }

    override fun moveAwayFrom(blocked: Set<String>, isScreenLocked: Boolean): Set<String> {
        onMove()
        this.blocked = blocked
        this.isScreenLocked = isScreenLocked
        return unchanged
    }
}
