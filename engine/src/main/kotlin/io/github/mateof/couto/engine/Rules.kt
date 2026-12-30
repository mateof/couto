package io.github.mateof.couto.engine

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

enum class AppAccess { ALWAYS, ALLOWED, BLOCKED }

enum class NewApps { BLOCK, ALLOW }

enum class ScheduleKind { DOWNTIME, SCHOOL }

data class DailyLimit(val weekdayMinutes: Int?, val weekendMinutes: Int?) {
    fun on(day: LocalDate): Duration? {
        val isWeekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
        return (if (isWeekend) weekendMinutes else weekdayMinutes)?.let { Duration.ofMinutes(it.toLong()) }
    }
}

data class Schedule(
    val id: String,
    val name: String,
    val kind: ScheduleKind,
    val days: Set<DayOfWeek>,
    val start: LocalTime,
    val end: LocalTime,
    val allowedApps: Set<String> = emptySet(),
)

data class RuleSet(
    val apps: Map<String, AppAccess> = emptyMap(),
    val appLimits: Map<String, DailyLimit> = emptyMap(),
    val totalLimit: DailyLimit? = null,
    val schedules: List<Schedule> = emptyList(),
    val newApps: NewApps? = null,
) {
    val newAppsOrDefault: NewApps
        get() = newApps ?: NewApps.BLOCK

    fun isAlwaysAllowed(app: String): Boolean = apps[app] == AppAccess.ALWAYS
}
