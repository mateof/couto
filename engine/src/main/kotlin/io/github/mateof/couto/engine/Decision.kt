package io.github.mateof.couto.engine

import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

data class LockOrder(val id: String, val until: Instant? = null)

data class LostMode(val id: String, val message: String? = null, val phone: String? = null) {
    override fun toString() = "LostMode(id=$id)"
}

sealed interface ScreenLockReason {
    data class ByLostMode(val lostMode: LostMode) : ScreenLockReason
    data class ByOrder(val order: LockOrder) : ScreenLockReason
    data class BySchedule(val window: ScheduleWindow) : ScreenLockReason
}

enum class BlockReason { BLOCKED, NOT_REVIEWED, SCREEN_LOCKED, NO_USAGE_ACCESS, APP_LIMIT, TOTAL_LIMIT }

data class Situation(
    val now: ZonedDateTime,
    val rules: RuleSet,
    val usage: DailyUsage,
    val extra: ExtraTime?,
    val lock: LockOrder?,
    val unlock: AdminUnlock,
    val apps: Set<String>,
    val essential: Set<String>,
    val unreviewed: Set<String>,
    val visible: Set<String>,
    val hasUsageAccess: Boolean,
    val lostMode: LostMode? = null,
)

data class Decision(
    val screenLock: ScreenLockReason?,
    val inForce: InForce,
    val lockAllowedApps: Set<String>,
    val blockedApps: Map<String, BlockReason>,
    val totalRemaining: Duration?,
    val remainingByApp: Map<String, Duration>,
    val nextWindow: ScheduleWindow?,
    val countdowns: Map<WarningSubject, Duration>,
    val ignoredRules: Set<String>,
    val nextChange: Instant,
)

fun decide(situation: Situation): Decision = Decider(situation).decide()

private class Decider(private val situation: Situation) {
    private val now = situation.now
    private val instant = now.toInstant()
    private val rules = situation.rules
    private val budget = Budget(rules, situation.usage, situation.extra, situation.unlock.liftedLimits)
    private val apps = situation.apps - situation.essential
    private val unlock = situation.unlock
    private val isUnlocked = unlock.isPaused(instant)
    private val windows =
        if (isUnlocked) emptyList() else activeWindows(rules.schedules, now).filterNot(unlock::lifts)
    private val order = situation.lock?.takeIf(::isInForce)
    private val upcoming = nextWindow(rules.schedules, now)

    fun decide(): Decision {
        val screenLock = situation.lostMode?.let(ScreenLockReason::ByLostMode)
            ?: order?.let(ScreenLockReason::ByOrder)
            ?: windows.maxByOrNull { it.end }?.let(ScreenLockReason::BySchedule)
        val blockedApps = apps.mapNotNull { app -> blockReason(app)?.let { app to it } }.toMap()
        val countdowns = countdowns(blockedApps.keys, screenLock)
        return Decision(
            screenLock = screenLock,
            inForce = InForce(order, windows, closedLimits(), isUsageUnknown = !situation.hasUsageAccess),
            lockAllowedApps = if (screenLock == null) emptySet() else apps - blockedApps.keys,
            blockedApps = blockedApps,
            totalRemaining = budget.totalRemaining,
            remainingByApp = apps.filterNot(rules::isAlwaysAllowed)
                .mapNotNull { app -> budget.remaining(app)?.let { app to it } }.toMap(),
            nextWindow = upcoming,
            countdowns = countdowns,
            ignoredRules = ignoredRules(),
            nextChange = nextChange(countdowns.values),
        )
    }

    private fun isInForce(lock: LockOrder): Boolean =
        !unlock.opens(lock, instant) && lock.until?.isAfter(instant) != false

    private fun closedLimits(): LiftedLimits {
        val day = situation.usage.day
        if (isUnlocked) return LiftedLimits(day)
        return LiftedLimits(
            day = day,
            total = rules.totalLimit?.on(day)?.takeIf { isClosed(budget.totalRemaining) },
            apps = rules.appLimits.filterKeys { it in apps && isClosed(budget.ownRemaining(it)) }
                .mapNotNull { (app, limit) -> limit.on(day)?.let { app to it } }.toMap(),
        )
    }

    private fun isClosed(remaining: Duration?): Boolean =
        remaining == Duration.ZERO || (remaining != null && !situation.hasUsageAccess)

    private fun blockReason(app: String): BlockReason? {
        val access = rules.apps[app]
        return when {
            access == AppAccess.BLOCKED && !unlock.areRulesPaused -> BlockReason.BLOCKED
            isUnreviewed(app, access) && !unlock.areRulesPaused -> BlockReason.NOT_REVIEWED
            situation.lostMode != null || order != null -> BlockReason.SCREEN_LOCKED
            access == AppAccess.ALWAYS -> null
            windows.any { app !in it.schedule.allowedApps } -> BlockReason.SCREEN_LOCKED
            isUnlocked || !isClosed(budget.remaining(app)) -> null
            !situation.hasUsageAccess -> BlockReason.NO_USAGE_ACCESS
            budget.ownRemaining(app) == Duration.ZERO -> BlockReason.APP_LIMIT
            else -> BlockReason.TOTAL_LIMIT
        }
    }

    private fun isUnreviewed(app: String, access: AppAccess?): Boolean =
        access == null && app in situation.unreviewed && rules.newAppsOrDefault == NewApps.BLOCK

    private fun countdowns(blocked: Set<String>, screenLock: ScreenLockReason?): Map<WarningSubject, Duration> {
        if (isUnlocked || order != null) return emptyMap()
        val limits = (situation.visible intersect apps)
            .filterNot { rules.isAlwaysAllowed(it) || it in blocked }
            .mapNotNull { app -> budget.remaining(app)?.let { warningSubject(app) to it } }
        val schedule = upcoming.takeIf { screenLock == null }?.let {
            WarningSubject.Upcoming(it.schedule.id, it.schedule.name) to Duration.between(now, it.start)
        }
        return (limits + listOfNotNull(schedule)).toMap()
    }

    private fun warningSubject(app: String): WarningSubject {
        val own = budget.ownRemaining(app)
        val total = budget.totalRemaining
        val dependsOnTotal = budget.appExtra(app) == Duration.ZERO && total != null && (own == null || total <= own)
        return if (dependsOnTotal) WarningSubject.Total else WarningSubject.App(app)
    }

    private fun ignoredRules(): Set<String> {
        val blocked = rules.apps.filterValues { it == AppAccess.BLOCKED }.keys
        return (blocked + rules.appLimits.keys) intersect situation.essential
    }

    private fun nextChange(remaining: Collection<Duration>): Instant {
        val warnings = remaining.flatMap { left -> warningMinutes.map { left - Duration.ofMinutes(it.toLong()) } }
        val moments = listOfNotNull(
            nextMidnight(now).toInstant(),
            upcoming?.start?.toInstant(),
            order?.until,
            unlock.pausedUntil,
        ) + windows.map { it.end.toInstant() } + (remaining + warnings).map { instant + it }
        return moments.filter { it.isAfter(instant) }.min()
    }
}
