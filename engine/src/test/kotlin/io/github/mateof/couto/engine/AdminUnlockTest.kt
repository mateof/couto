package io.github.mateof.couto.engine

import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminUnlockTest {
    private val apps = setOf("video", "game")
    private val pending = LockOrder("one")
    private val school = night().copy(
        id = "school",
        kind = ScheduleKind.SCHOOL,
        start = LocalTime.of(9, 0),
        end = LocalTime.of(14, 0),
    )
    private val nightTime = at("2026-03-10T23:00")

    private fun decision(
        now: ZonedDateTime = tuesday,
        lock: LockOrder? = null,
        unlock: AdminUnlock = AdminUnlock(),
        rules: RuleSet = RuleSet(),
        usage: DailyUsage = DailyUsage(now.toLocalDate()),
        unreviewed: Set<String> = emptySet(),
        hasUsageAccess: Boolean = true,
    ) = decide(
        Situation(
            now, rules, usage, extra = null, lock, unlock, apps,
            essential = emptySet(), unreviewed = unreviewed, visible = emptySet(),
            hasUsageAccess = hasUsageAccess,
        ),
    )

    private fun unlock(choice: UnlockChoice, seen: Decision, now: ZonedDateTime = tuesday, rules: RuleSet = RuleSet()) =
        AdminUnlock().open(choice, seen.inForce, rules.schedules, now)

    @Test
    fun `receiving the same lock again after opening it does not lock and a new one does`() {
        listOf(UnlockChoice.UntilLockedAgain, UnlockChoice.UntilNextSchedule, UnlockChoice.PauseRules).forEach { choice ->
            val unlock = unlock(choice, decision(lock = pending))
            val reconnected = tuesday.plusDays(2)

            assertNull("$choice", decision(reconnected, LockOrder("one"), unlock).screenLock)
            assertNull("$choice", decision(reconnected, LockOrder("one", reconnected.plusHours(1).toInstant()), unlock).screenLock)
            assertEquals(
                "$choice",
                ScreenLockReason.ByOrder(LockOrder("two")),
                decision(reconnected, LockOrder("two"), unlock).screenLock,
            )
        }
    }

    @Test
    fun `opening for a while ignores the same lock during that time and a new one applies at once`() {
        val unlock = unlock(UnlockChoice.For(minutes(15)), decision(lock = pending))

        assertNull(decision(tuesday.plusMinutes(14), LockOrder("one"), unlock).screenLock)
        assertNotNull(decision(tuesday.plusMinutes(1), LockOrder("two"), unlock).screenLock)
        assertEquals(ScreenLockReason.ByOrder(pending), decision(tuesday.plusMinutes(15), pending, unlock).screenLock)
    }

    @Test
    fun `a lock opened earlier stays open after opening another one and after locking again`() {
        val first = unlock(UnlockChoice.UntilLockedAgain, decision(lock = pending))
        val second = first.open(
            UnlockChoice.UntilLockedAgain,
            decision(lock = LockOrder("two"), unlock = first).inForce,
            emptyList(),
            tuesday,
        )

        assertNull(decision(lock = pending, unlock = second).screenLock)
        assertNull(decision(lock = pending, unlock = second.endedByAdmin()).screenLock)
    }

    @Test
    fun `opening until locked again lifts the current schedule but not the next one`() {
        val rules = RuleSet(schedules = listOf(night(), school))
        val unlock = unlock(UnlockChoice.UntilLockedAgain, decision(nightTime, rules = rules), nightTime, rules)

        assertNull(decision(at("2026-03-11T06:59"), unlock = unlock, rules = rules).screenLock)
        assertNotNull(decision(at("2026-03-11T09:00"), unlock = unlock, rules = rules).screenLock)
        assertNotNull(decision(at("2026-03-11T22:00"), unlock = unlock, rules = rules).screenLock)
    }

    @Test
    fun `opening until locked again lifts the limits already spent and not the ones reached later`() {
        val rules = RuleSet(totalLimit = everyDay(60), appLimits = mapOf("video" to everyDay(10), "game" to everyDay(30)))
        val spent = DailyUsage(tuesday.toLocalDate(), minutes(60), mapOf("video" to minutes(10)))
        val unlock = unlock(UnlockChoice.UntilLockedAgain, decision(rules = rules, usage = spent))
        val later = spent.copy(total = minutes(90), apps = mapOf("video" to minutes(20), "game" to minutes(30)))
        val tomorrow = tuesday.plusDays(1)

        assertTrue(decision(unlock = unlock, rules = rules, usage = spent).blockedApps.isEmpty())
        assertEquals(mapOf("game" to BlockReason.APP_LIMIT), decision(unlock = unlock, rules = rules, usage = later).blockedApps)
        assertEquals(
            mapOf("video" to BlockReason.APP_LIMIT),
            decision(
                tomorrow,
                unlock = unlock,
                rules = rules,
                usage = DailyUsage(tomorrow.toLocalDate(), minutes(10), mapOf("video" to minutes(10))),
            ).blockedApps,
        )
    }

    @Test
    fun `a limit changed after being lifted applies`() {
        val spent = DailyUsage(tuesday.toLocalDate(), minutes(60))
        val before = RuleSet(totalLimit = everyDay(60))
        val unlock = unlock(UnlockChoice.UntilLockedAgain, decision(rules = before, usage = spent))

        val after = decision(unlock = unlock, rules = RuleSet(totalLimit = everyDay(45)), usage = spent)

        assertEquals(setOf(BlockReason.TOTAL_LIMIT), after.blockedApps.values.toSet())
    }

    @Test
    fun `pausing every rule does not expire and opens blocked apps until the admin ends it`() {
        val rules = RuleSet(
            apps = mapOf("game" to AppAccess.BLOCKED),
            totalLimit = everyDay(0),
            schedules = listOf(night(), school),
        )
        val paused = unlock(UnlockChoice.PauseRules, decision(nightTime, rules = rules), nightTime, rules)
        val nextNight = nightTime.plusDays(30)

        val open = decision(nextNight, unlock = paused, rules = rules, unreviewed = setOf("video"))
        val resumed = decision(nextNight, unlock = paused.endedByAdmin(), rules = rules)

        assertNull(open.screenLock)
        assertTrue(open.blockedApps.isEmpty())
        assertNotNull(resumed.screenLock)
        assertEquals(BlockReason.BLOCKED, resumed.blockedApps["game"])
    }

    @Test
    fun `the main reason is the one the locked phone shows`() {
        val rules = RuleSet(totalLimit = everyDay(0), schedules = listOf(night()))

        assertEquals(LiftedReason.ORDER, decision(nightTime, pending, rules = rules).inForce.mainReason)
        assertEquals(LiftedReason.DOWNTIME, decision(nightTime, rules = rules).inForce.mainReason)
        assertEquals(
            LiftedReason.SCHOOL,
            decision(at("2026-03-10T10:00"), rules = RuleSet(schedules = listOf(school))).inForce.mainReason,
        )
        assertEquals(LiftedReason.TOTAL_LIMIT, decision(rules = rules).inForce.mainReason)
        assertEquals(
            LiftedReason.APP_LIMIT,
            decision(rules = RuleSet(appLimits = mapOf("game" to everyDay(0)))).inForce.mainReason,
        )
        assertNull(decision().inForce.mainReason)
    }

    @Test
    fun `without usage access the admin can open the limits of today and tomorrow they block again`() {
        val rules = RuleSet(totalLimit = everyDay(60), appLimits = mapOf("video" to everyDay(10)))
        val closed = decision(rules = rules, hasUsageAccess = false)
        val unlock = unlock(UnlockChoice.UntilLockedAgain, closed)

        assertEquals(LiftedReason.USAGE_ACCESS, closed.inForce.mainReason)
        assertTrue(decision(unlock = unlock, rules = rules, hasUsageAccess = false).blockedApps.isEmpty())
        assertEquals(
            apps,
            decision(tuesday.plusDays(1), unlock = unlock, rules = rules, hasUsageAccess = false).blockedApps.keys,
        )
    }

    @Test
    fun `an opening is in effect only while it opens something`() {
        val lock = LockOrder("one")
        val moment = tuesday.toInstant()

        assertFalse(AdminUnlock().isInEffect(lock, tuesday))
        assertTrue(AdminUnlock(areRulesPaused = true).isInEffect(null, tuesday))
        assertTrue(AdminUnlock(liftedLocks = setOf("one")).isInEffect(lock, tuesday))
        assertFalse(AdminUnlock(liftedLocks = setOf("one")).isInEffect(null, tuesday))
        assertFalse(AdminUnlock(liftedLocks = setOf("one")).isInEffect(lock.copy(until = moment), tuesday))
        assertTrue(AdminUnlock(pausedUntil = moment.plusSeconds(1)).isInEffect(null, tuesday))
        assertFalse(AdminUnlock(pausedUntil = moment).isInEffect(null, tuesday))
        assertTrue(AdminUnlock(liftedWindows = setOf(LiftedWindow("night", moment.plusSeconds(1)))).isInEffect(null, tuesday))
        assertFalse(AdminUnlock(liftedWindows = setOf(LiftedWindow("night", moment))).isInEffect(null, tuesday))
        val lifted = LiftedLimits(tuesday.toLocalDate(), total = minutes(60))
        assertTrue(AdminUnlock(liftedLimits = lifted).isInEffect(null, tuesday))
        assertFalse(AdminUnlock(liftedLimits = lifted).isInEffect(null, tuesday.plusDays(1)))
        assertFalse(AdminUnlock(liftedLimits = LiftedLimits(tuesday.toLocalDate())).isInEffect(null, tuesday))
    }
}
