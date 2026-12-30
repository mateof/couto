package io.github.mateof.couto.engine

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

private const val DAYS_UNTIL_SAME_WEEKDAY = 7L

data class ScheduleWindow(
    val schedule: Schedule,
    val start: ZonedDateTime,
    val end: ZonedDateTime,
) {
    fun contains(moment: ZonedDateTime): Boolean = !moment.isBefore(start) && moment.isBefore(end)
}

fun activeWindows(schedules: List<Schedule>, now: ZonedDateTime): List<ScheduleWindow> {
    val today = now.toLocalDate()
    return schedules
        .flatMap { schedule -> listOfNotNull(schedule.windowOn(today.minusDays(1), now.zone), schedule.windowOn(today, now.zone)) }
        .filter { it.contains(now) }
}

fun nextWindow(schedules: List<Schedule>, now: ZonedDateTime): ScheduleWindow? {
    val today = now.toLocalDate()
    return schedules
        .flatMap { schedule ->
            (0..DAYS_UNTIL_SAME_WEEKDAY).mapNotNull { schedule.windowOn(today.plusDays(it), now.zone) }
        }
        .filter { it.start.isAfter(now) }
        .minByOrNull { it.start }
}

fun nextMidnight(now: ZonedDateTime): ZonedDateTime = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)

fun endOfFreeTime(schedules: List<Schedule>, now: ZonedDateTime): ZonedDateTime {
    val covered = activeWindows(schedules, now).map { it.end } + nextMidnight(now)
    val next = nextWindow(schedules, now)?.start
    return listOfNotNull(covered.max(), next).min()
}

private fun Schedule.windowOn(day: LocalDate, zone: ZoneId): ScheduleWindow? {
    if (day.dayOfWeek !in days) return null
    val lastDay = if (end > start) day else day.plusDays(1)
    return ScheduleWindow(
        schedule = this,
        start = day.atTime(start).atZone(zone),
        end = lastDay.atTime(end).atZone(zone).withLaterOffsetAtOverlap(),
    )
}
