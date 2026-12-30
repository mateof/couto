package io.github.mateof.couto.engine

import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

val madrid: ZoneId = ZoneId.of("Europe/Madrid")

fun at(text: String): ZonedDateTime = java.time.LocalDateTime.parse(text).atZone(madrid)

fun minutes(value: Long): Duration = Duration.ofMinutes(value)

fun seconds(value: Long): Duration = Duration.ofSeconds(value)

fun night(
    days: Set<java.time.DayOfWeek> = java.time.DayOfWeek.entries.toSet(),
    allowedApps: Set<String> = emptySet(),
) = Schedule(
    id = "night",
    name = "Dormir",
    kind = ScheduleKind.DOWNTIME,
    days = days,
    start = LocalTime.of(22, 0),
    end = LocalTime.of(7, 0),
    allowedApps = allowedApps,
)

fun everyDay(minutes: Int) = DailyLimit(weekdayMinutes = minutes, weekendMinutes = minutes)

val tuesday: ZonedDateTime = at("2026-03-10T17:00")
