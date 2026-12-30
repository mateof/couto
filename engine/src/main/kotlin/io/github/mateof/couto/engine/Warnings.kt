package io.github.mateof.couto.engine

import java.time.Duration

val warningMinutes = listOf(1, 5)

sealed interface WarningSubject {
    data object Total : WarningSubject
    data class App(val app: String) : WarningSubject
    data class Upcoming(val scheduleId: String, val name: String) : WarningSubject
}

data class Warning(val subject: WarningSubject, val minutes: Int)

data class WarningUpdate(val due: List<Warning>, val issued: Map<WarningSubject, Int>)

fun nextWarnings(countdowns: Map<WarningSubject, Duration>, issued: Map<WarningSubject, Int>): WarningUpdate {
    val reached = countdowns
        .filterValues { it > Duration.ZERO }
        .mapValues { (_, left) -> warningMinutes.firstOrNull { left <= Duration.ofMinutes(it.toLong()) } }
    val crossed = reached.mapNotNull { (subject, threshold) ->
        val previous = issued[subject]
        threshold?.takeIf { previous == null || it < previous }?.let { subject to it }
    }.toMap()
    val finished = reached.filterValues { it == null }.keys
    val due = crossed.keys.map { Warning(it, countdowns.getValue(it).minutesRoundedUp()) }
    return WarningUpdate(due, issued - finished + crossed)
}

private fun Duration.minutesRoundedUp(): Int = plusMinutes(1).minusNanos(1).toMinutes().toInt()
