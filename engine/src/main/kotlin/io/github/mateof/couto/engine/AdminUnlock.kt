package io.github.mateof.couto.engine

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

enum class LiftedReason { ORDER, DOWNTIME, SCHOOL, USAGE_ACCESS, TOTAL_LIMIT, APP_LIMIT, LOST_MODE }

sealed interface UnlockChoice {
    data class For(val duration: Duration) : UnlockChoice
    data object UntilNextSchedule : UnlockChoice
    data object UntilLockedAgain : UnlockChoice
    data object PauseRules : UnlockChoice
}

data class LiftedWindow(val scheduleId: String, val end: Instant)

data class LiftedLimits(
    val day: LocalDate,
    val total: Duration? = null,
    val apps: Map<String, Duration> = emptyMap(),
) {
    val isNotEmpty: Boolean
        get() = total != null || apps.isNotEmpty()
}

data class InForce(
    val lock: LockOrder? = null,
    val windows: List<ScheduleWindow> = emptyList(),
    val limits: LiftedLimits,
    val isUsageUnknown: Boolean = false,
) {
    val mainReason: LiftedReason?
        get() = when {
            lock != null -> LiftedReason.ORDER
            windows.isNotEmpty() -> windows.maxBy { it.end }.schedule.kind.toLiftedReason()
            limits.total == null && limits.apps.isEmpty() -> null
            isUsageUnknown -> LiftedReason.USAGE_ACCESS
            limits.total != null -> LiftedReason.TOTAL_LIMIT
            else -> LiftedReason.APP_LIMIT
        }

    private fun ScheduleKind.toLiftedReason() = when (this) {
        ScheduleKind.DOWNTIME -> LiftedReason.DOWNTIME
        ScheduleKind.SCHOOL -> LiftedReason.SCHOOL
    }
}

data class AdminUnlock(
    val pausedUntil: Instant? = null,
    val pausedLockId: String? = null,
    val areRulesPaused: Boolean = false,
    val liftedLocks: Set<String> = emptySet(),
    val liftedWindows: Set<LiftedWindow> = emptySet(),
    val liftedLimits: LiftedLimits? = null,
) {
    fun isPaused(now: Instant): Boolean = areRulesPaused || pausedUntil?.isAfter(now) == true

    fun opens(lock: LockOrder, now: Instant): Boolean =
        lock.id in liftedLocks || (lock.id == pausedLockId && pausedUntil?.isAfter(now) == true)

    fun isInEffect(lock: LockOrder?, now: ZonedDateTime): Boolean {
        val moment = now.toInstant()
        val isLockOpen = lock != null && lock.until?.isAfter(moment) != false && opens(lock, moment)
        val areLimitsLifted = liftedLimits?.day == now.toLocalDate() && liftedLimits.isNotEmpty
        return isPaused(moment) || isLockOpen || areLimitsLifted || liftedWindows.any { it.end.isAfter(moment) }
    }

    fun lifts(window: ScheduleWindow): Boolean = window.toLifted() in liftedWindows

    fun open(choice: UnlockChoice, inForce: InForce, schedules: List<Schedule>, now: ZonedDateTime): AdminUnlock =
        when (choice) {
            is UnlockChoice.For ->
                copy(pausedUntil = now.toInstant() + choice.duration, pausedLockId = inForce.lock?.id, areRulesPaused = false)
            UnlockChoice.UntilNextSchedule ->
                lifting(inForce.lock).copy(pausedUntil = endOfFreeTime(schedules, now).toInstant(), areRulesPaused = false)
            UnlockChoice.UntilLockedAgain -> lifting(inForce.lock).copy(
                liftedWindows = liftedWindows.filter { it.end.isAfter(now.toInstant()) }.toSet() +
                    inForce.windows.map { it.toLifted() },
                liftedLimits = inForce.limits + liftedLimits,
            )
            UnlockChoice.PauseRules -> lifting(inForce.lock).copy(pausedUntil = null, areRulesPaused = true)
        }

    fun endedByAdmin() = AdminUnlock(liftedLocks = liftedLocks)

    private fun lifting(lock: LockOrder?) =
        copy(pausedLockId = null, liftedLocks = liftedLocks + listOfNotNull(lock?.id))

    private fun ScheduleWindow.toLifted() = LiftedWindow(schedule.id, end.toInstant())

    private operator fun LiftedLimits.plus(earlier: LiftedLimits?): LiftedLimits =
        if (earlier?.day != day) this else copy(total = total ?: earlier.total, apps = earlier.apps + apps)
}
