package io.github.mateof.couto.engine

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionTest {
    private val apps = setOf("video", "game", "chat")
    private val today = tuesday.toLocalDate()

    private fun situation(
        now: ZonedDateTime = tuesday,
        rules: RuleSet = RuleSet(),
        usage: DailyUsage = DailyUsage(now.toLocalDate()),
        extra: ExtraTime? = null,
        lock: LockOrder? = null,
        unlock: AdminUnlock = AdminUnlock(),
        unreviewed: Set<String> = emptySet(),
        visible: Set<String> = emptySet(),
        hasUsageAccess: Boolean = true,
        lostMode: LostMode? = null,
    ) = Situation(
        now, rules, usage, extra, lock, unlock,
        apps = apps + "dialer", essential = setOf("dialer", "settings"), unreviewed = unreviewed, visible = visible,
        hasUsageAccess = hasUsageAccess, lostMode = lostMode,
    )

    @Test
    fun `a lost phone is locked above everything and what was underneath is still there when it ends`() {
        val lost = LostMode("lost")
        val rules = RuleSet(
            apps = mapOf("chat" to AppAccess.ALWAYS),
            totalLimit = everyDay(1),
            schedules = listOf(night(allowedApps = setOf("chat"))),
        )
        val midnight = at("2026-03-10T23:00")
        val underneath = listOf(
            situation(),
            situation(rules = rules, usage = DailyUsage(today, total = minutes(1))),
            situation(rules = RuleSet(totalLimit = everyDay(1)), visible = setOf("game")),
            situation(now = at("2026-03-10T21:58"), rules = rules),
            situation(now = midnight, rules = rules),
            situation(now = midnight, rules = rules, lock = LockOrder("order", midnight.toInstant().plusSeconds(600))),
            situation(lock = LockOrder("order"), unlock = AdminUnlock(liftedLocks = setOf("order"))),
            situation(rules = rules, unlock = AdminUnlock(areRulesPaused = true)),
            situation(rules = rules, unlock = AdminUnlock(pausedUntil = tuesday.toInstant().plusSeconds(900))),
        )

        underneath.forEach { before ->
            val expected = decide(before)
            val decision = decide(before.copy(lostMode = lost))

            assertEquals(ScreenLockReason.ByLostMode(lost), decision.screenLock)
            assertEquals(emptySet<String>(), decision.lockAllowedApps)
            assertEquals(apps.associateWith { BlockReason.SCREEN_LOCKED }, decision.blockedApps)
            assertEquals(emptyMap<WarningSubject, java.time.Duration>(), decision.countdowns)
            assertEquals(expected.inForce, decision.inForce)
        }
    }

    @Test
    fun `an app that is not allowed keeps its own reason while the phone is lost`() {
        val decision = decide(situation(rules = RuleSet(apps = mapOf("game" to AppAccess.BLOCKED)), lostMode = LostMode("lost")))

        assertEquals(BlockReason.BLOCKED, decision.blockedApps["game"])
    }

    @Test
    fun `the message and the phone of a lost phone are not in what is written to the log`() {
        val decision = decide(situation(lostMode = LostMode("lost", "Call us", "600 000 000")))

        assertTrue("lost" in decision.toString())
        assertTrue("Call us" !in decision.toString() && "600" !in decision.toString())
    }

    @Test
    fun `without rules nothing is blocked`() {
        val decision = decide(situation())

        assertNull(decision.screenLock)
        assertEquals(emptyMap<String, BlockReason>(), decision.blockedApps)
    }

    @Test
    fun `with the total spent by two apps both are blocked and the dialer is not`() {
        val rules = RuleSet(totalLimit = everyDay(2))
        val afterVideo = accountUsage(DailyUsage(today), tuesday, tuesday + minutes(1), setOf("video"), rules, null, emptySet())
        val afterGame = accountUsage(afterVideo, tuesday + minutes(1), tuesday + minutes(2), setOf("game"), rules, null, emptySet())

        val decision = decide(situation(rules = rules, usage = afterGame))

        assertEquals(apps.associateWith { BlockReason.TOTAL_LIMIT }, decision.blockedApps)
        assertNull(decision.screenLock)
    }

    @Test
    fun `extra time for one app with the total spent opens only that app`() {
        val decision = decide(
            situation(
                rules = RuleSet(totalLimit = everyDay(60)),
                usage = DailyUsage(today, total = minutes(60)),
                extra = ExtraTime(today, apps = mapOf("video" to minutes(15))),
            ),
        )

        assertEquals(setOf("game", "chat"), decision.blockedApps.keys)
        assertEquals(minutes(15), decision.remainingByApp["video"])
    }

    @Test
    fun `extra time of the total opens every app again`() {
        val decision = decide(
            situation(
                rules = RuleSet(totalLimit = everyDay(60)),
                usage = DailyUsage(today, total = minutes(60)),
                extra = ExtraTime(today, total = minutes(15)),
            ),
        )

        assertEquals(emptyMap<String, BlockReason>(), decision.blockedApps)
        assertEquals(minutes(15), decision.totalRemaining)
    }

    @Test
    fun `at midnight the usage and the extra time are over`() {
        val rules = RuleSet(totalLimit = everyDay(60))
        val midnight = at("2026-03-11T00:00")
        val spent = DailyUsage(today, total = minutes(60))
        val usage = accountUsage(spent, midnight, midnight, emptySet(), rules, null, emptySet())

        val decision = decide(
            situation(now = midnight, rules = rules, usage = usage, extra = ExtraTime(today, total = minutes(30))),
        )

        assertEquals(minutes(60), decision.totalRemaining)
    }

    @Test
    fun `the limit that ends first wins`() {
        val decision = decide(
            situation(
                rules = RuleSet(totalLimit = everyDay(60), appLimits = mapOf("video" to everyDay(30))),
                usage = DailyUsage(today, total = minutes(30), apps = mapOf("video" to minutes(30))),
            ),
        )

        assertEquals(mapOf("video" to BlockReason.APP_LIMIT), decision.blockedApps)
    }

    @Test
    fun `a rule against an essential app is ignored and reported`() {
        val decision = decide(
            situation(
                rules = RuleSet(apps = mapOf("dialer" to AppAccess.BLOCKED, "game" to AppAccess.BLOCKED)),
                unreviewed = setOf("dialer"),
            ),
        )

        assertEquals(mapOf("game" to BlockReason.BLOCKED), decision.blockedApps)
        assertEquals(setOf("dialer"), decision.ignoredRules)
    }

    @Test
    fun `an app nobody has reviewed is blocked until a rule or the policy allows it`() {
        assertEquals(
            mapOf("game" to BlockReason.NOT_REVIEWED),
            decide(situation(unreviewed = setOf("game"))).blockedApps,
        )
        assertTrue(
            decide(situation(rules = RuleSet(apps = mapOf("game" to AppAccess.ALLOWED)), unreviewed = setOf("game")))
                .blockedApps.isEmpty(),
        )
        assertTrue(
            decide(situation(rules = RuleSet(newApps = NewApps.ALLOW), unreviewed = setOf("game"))).blockedApps.isEmpty(),
        )
    }

    @Test
    fun `during a schedule the screen is locked and only the chosen and always allowed apps open`() {
        val rules = RuleSet(
            apps = mapOf("chat" to AppAccess.ALWAYS),
            schedules = listOf(night(allowedApps = setOf("video"))),
        )

        val decision = decide(situation(now = at("2026-03-10T23:00"), rules = rules))

        assertEquals("night", (decision.screenLock as ScreenLockReason.BySchedule).window.schedule.id)
        assertEquals(setOf("video", "chat"), decision.lockAllowedApps)
        assertEquals(mapOf("game" to BlockReason.SCREEN_LOCKED), decision.blockedApps)
    }

    @Test
    fun `an app allowed in a schedule still respects its own limit`() {
        val rules = RuleSet(
            appLimits = mapOf("video" to everyDay(10)),
            schedules = listOf(night(allowedApps = setOf("video"))),
        )

        val decision = decide(
            situation(
                now = at("2026-03-10T23:00"),
                rules = rules,
                usage = DailyUsage(today, minutes(10), mapOf("video" to minutes(10))),
            ),
        )

        assertEquals(BlockReason.APP_LIMIT, decision.blockedApps["video"])
        assertEquals(emptySet<String>(), decision.lockAllowedApps)
    }

    @Test
    fun `with two schedules at once only apps allowed by both open and the later end is shown`() {
        val school = night(allowedApps = setOf("chat")).copy(id = "school", start = LocalTime.of(20, 0), end = LocalTime.of(23, 30))
        val rules = RuleSet(schedules = listOf(night(allowedApps = setOf("chat", "video")), school))

        val decision = decide(situation(now = at("2026-03-10T23:00"), rules = rules))

        assertEquals(setOf("chat"), decision.lockAllowedApps)
        assertEquals(at("2026-03-11T07:00"), (decision.screenLock as ScreenLockReason.BySchedule).window.end)
    }

    @Test
    fun `a manual lock without time lasts until it is removed and allows no apps`() {
        val lock = LockOrder("one")
        val rules = RuleSet(apps = mapOf("chat" to AppAccess.ALWAYS))

        val decision = decide(situation(now = tuesday.plusYears(1), rules = rules, lock = lock))

        assertEquals(ScreenLockReason.ByOrder(lock), decision.screenLock)
        assertEquals(emptySet<String>(), decision.lockAllowedApps)
        assertEquals(apps, decision.blockedApps.keys)
    }

    @Test
    fun `a manual lock with a time ends at that time`() {
        val lock = LockOrder("one", until = tuesday.plusHours(1).toInstant())

        assertEquals(lock.until, decide(situation(lock = lock)).nextChange)
        assertNull(decide(situation(now = tuesday.plusHours(1), lock = lock)).screenLock)
    }

    @Test
    fun `opening with the PIN for a while pauses lock schedules and limits and then they come back`() {
        val lock = LockOrder("one")
        val rules = RuleSet(totalLimit = everyDay(1), schedules = listOf(night()))
        val night = at("2026-03-10T23:00")
        val unlock = AdminUnlock(pausedUntil = night.plusMinutes(15).toInstant(), pausedLockId = "one")
        val spent = DailyUsage(today, total = minutes(5))

        val open = decide(situation(night, rules, spent, lock = lock, unlock = unlock))
        val later = decide(situation(night.plusMinutes(15), rules, spent, lock = lock, unlock = unlock))

        assertNull(open.screenLock)
        assertTrue(open.blockedApps.isEmpty())
        assertEquals(unlock.pausedUntil, open.nextChange)
        assertEquals(ScreenLockReason.ByOrder(lock), later.screenLock)
    }

    @Test
    fun `opening with the PIN does not open blocked or unreviewed apps`() {
        val decision = decide(
            situation(
                rules = RuleSet(apps = mapOf("game" to AppAccess.BLOCKED)),
                unreviewed = setOf("chat"),
                unlock = AdminUnlock(pausedUntil = tuesday.plusHours(1).toInstant()),
            ),
        )

        assertEquals(setOf("game", "chat"), decision.blockedApps.keys)
    }

    @Test
    fun `opening until the next schedule covers the current one and stops at the following one`() {
        val school = night().copy(id = "school", start = LocalTime.of(9, 0), end = LocalTime.of(14, 0))

        assertEquals(at("2026-03-11T07:00"), endOfFreeTime(listOf(night(), school), at("2026-03-10T23:00")))
        assertEquals(at("2026-03-10T22:00"), endOfFreeTime(listOf(night(), school), at("2026-03-10T15:00")))
        assertEquals(at("2026-03-11T00:00"), endOfFreeTime(emptyList(), at("2026-03-10T15:00")))
    }

    @Test
    fun `the next change is the moment when the visible app runs out of time`() {
        val decision = decide(
            situation(
                rules = RuleSet(appLimits = mapOf("video" to everyDay(1))),
                usage = DailyUsage(today, seconds(40), mapOf("video" to seconds(40))),
                visible = setOf("video"),
            ),
        )

        assertEquals(tuesday.plusSeconds(20).toInstant(), decision.nextChange)
    }

    @Test
    fun `without anything pending the next change is midnight`() {
        assertEquals(at("2026-03-11T00:00").toInstant(), decide(situation()).nextChange)
    }

    @Test
    fun `a day with a clock change still ends at midnight`() {
        val decision = decide(situation(now = at("2026-03-29T01:00"), usage = DailyUsage(LocalDate.of(2026, 3, 29))))

        assertEquals(at("2026-03-30T00:00").toInstant(), decision.nextChange)
    }

    @Test
    fun `countdowns say which limit is about to end`() {
        val decision = decide(
            situation(
                now = at("2026-03-10T21:56"),
                rules = RuleSet(
                    totalLimit = everyDay(60),
                    appLimits = mapOf("video" to everyDay(60)),
                    schedules = listOf(night()),
                ),
                usage = DailyUsage(today, minutes(58), mapOf("video" to minutes(10))),
                visible = setOf("video"),
            ),
        )

        assertEquals(
            mapOf<WarningSubject, Duration>(
                WarningSubject.Total to minutes(2),
                WarningSubject.Upcoming("night", "Dormir") to minutes(4),
            ),
            decision.countdowns,
        )
    }

    @Test
    fun `without usage access every app of a total limit is blocked except the always allowed and essential ones`() {
        val rules = RuleSet(apps = mapOf("chat" to AppAccess.ALWAYS), totalLimit = everyDay(60))

        val decision = decide(situation(rules = rules, hasUsageAccess = false))

        assertEquals(setOf("video", "game").associateWith { BlockReason.NO_USAGE_ACCESS }, decision.blockedApps)
        assertNull(decision.screenLock)
    }

    @Test
    fun `without usage access and without a total only apps with their own limit are blocked`() {
        val rules = RuleSet(appLimits = mapOf("video" to everyDay(60)))

        assertEquals(
            mapOf("video" to BlockReason.NO_USAGE_ACCESS),
            decide(situation(rules = rules, hasUsageAccess = false)).blockedApps,
        )
        assertTrue(decide(situation(hasUsageAccess = false)).blockedApps.isEmpty())
    }

    @Test
    fun `without usage access extra time does not open what cannot be measured`() {
        val decision = decide(
            situation(
                rules = RuleSet(totalLimit = everyDay(60)),
                extra = ExtraTime(today, total = minutes(30), apps = mapOf("video" to minutes(30))),
                hasUsageAccess = false,
            ),
        )

        assertEquals(BlockReason.NO_USAGE_ACCESS, decision.blockedApps["video"])
    }
}
