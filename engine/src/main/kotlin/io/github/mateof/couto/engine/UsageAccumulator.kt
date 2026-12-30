package io.github.mateof.couto.engine

import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

fun accountUsage(
    usage: DailyUsage,
    from: ZonedDateTime,
    to: ZonedDateTime,
    visible: Set<String>,
    rules: RuleSet,
    extra: ExtraTime?,
    essential: Set<String>,
    onDayEnded: (DailyUsage) -> Unit = {},
): DailyUsage {
    val measured = visible - essential
    val counted = measured.filterNot(rules::isAlwaysAllowed).toSet()
    var current = usage.on(from.toLocalDate(), onDayEnded)
    var moment = from
    while (moment.isBefore(to)) {
        val budget = Budget(rules, current, extra)
        val step = stepUntilNextChange(budget, counted, moment, to)
        current = current.spend(step, measured, counted, budget)
        moment += step
        current = current.on(moment.toLocalDate(), onDayEnded)
    }
    return current
}

private fun DailyUsage.on(date: LocalDate, onDayEnded: (DailyUsage) -> Unit): DailyUsage =
    if (day == date) this else DailyUsage(date).also { onDayEnded(this) }

private fun stepUntilNextChange(
    budget: Budget,
    counted: Set<String>,
    moment: ZonedDateTime,
    to: ZonedDateTime,
): Duration {
    val boundaries = counted.flatMap { listOfNotNull(budget.ordinary(it), budget.appExtra(it)) } +
        listOfNotNull(budget.totalOrdinary, budget.totalExtra)
    val interval = minOf(Duration.between(moment, to), Duration.between(moment, nextMidnight(moment)))
    return boundaries.filter { it > Duration.ZERO }.fold(interval, ::minOf)
}

private fun DailyUsage.spend(
    step: Duration,
    measured: Set<String>,
    counted: Set<String>,
    budget: Budget,
): DailyUsage {
    val onOwnExtra = counted.filter { budget.ordinary(it) == Duration.ZERO }.toSet()
    val spendsTotalExtra = budget.totalOrdinary == Duration.ZERO && (counted - onOwnExtra).isNotEmpty()
    return copy(
        total = if (counted.isEmpty()) total else total + step,
        apps = apps.adding(step, measured),
        totalExtra = if (spendsTotalExtra) totalExtra + step else totalExtra,
        appExtra = appExtra.adding(step, onOwnExtra.filter { budget.appExtra(it) > Duration.ZERO }.toSet()),
    )
}

private fun Map<String, Duration>.adding(step: Duration, keys: Set<String>): Map<String, Duration> =
    this + keys.associateWith { (this[it] ?: Duration.ZERO) + step }
