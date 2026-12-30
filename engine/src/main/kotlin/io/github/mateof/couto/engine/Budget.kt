package io.github.mateof.couto.engine

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

data class DailyUsage(
    val day: LocalDate,
    val total: Duration = Duration.ZERO,
    val apps: Map<String, Duration> = emptyMap(),
    val totalExtra: Duration = Duration.ZERO,
    val appExtra: Map<String, Duration> = emptyMap(),
)

data class ExtraTime(
    val day: LocalDate,
    val total: Duration = Duration.ZERO,
    val apps: Map<String, Duration> = emptyMap(),
)

fun grantExtra(current: ExtraTime?, day: LocalDate, app: String?, amount: Duration): ExtraTime {
    val today = current?.takeIf { it.day == day } ?: ExtraTime(day)
    return when (app) {
        null -> today.copy(total = today.total + amount)
        else -> today.copy(apps = today.apps + (app to (today.apps[app] ?: Duration.ZERO) + amount))
    }
}

data class TimeGrant(val requestId: String, val at: Instant, val app: String?, val amount: Duration)

fun ExtraTime?.with(grants: List<TimeGrant>, now: ZonedDateTime): ExtraTime? {
    val today = now.toLocalDate()
    return grants.filter { it.at.atZone(now.zone).toLocalDate() == today }
        .fold(this) { extra, grant -> grantExtra(extra, today, grant.app, grant.amount) }
}

class Budget(
    private val rules: RuleSet,
    private val usage: DailyUsage,
    extra: ExtraTime?,
    lifted: LiftedLimits? = null,
) {
    private val liftedToday = lifted?.takeIf { it.day == usage.day }

    private val grants = extra?.takeIf { it.day == usage.day } ?: ExtraTime(usage.day)

    val totalOrdinary: Duration? =
        rules.totalLimit?.on(usage.day)?.takeIf { it != liftedToday?.total }?.let { (it - usage.total).orZeroIfNegative() }

    val totalExtra: Duration = (grants.total - usage.totalExtra).orZeroIfNegative()

    val totalRemaining: Duration? = totalOrdinary?.plus(totalExtra)

    fun ownRemaining(app: String): Duration? =
        rules.appLimits[app]?.on(usage.day)?.takeIf { it != liftedToday?.apps?.get(app) }
            ?.let { (it - (usage.apps[app] ?: Duration.ZERO)).orZeroIfNegative() }

    fun ordinary(app: String): Duration? = listOfNotNull(ownRemaining(app), totalRemaining).minOrNull()

    fun appExtra(app: String): Duration =
        ((grants.apps[app] ?: Duration.ZERO) - (usage.appExtra[app] ?: Duration.ZERO)).orZeroIfNegative()

    fun remaining(app: String): Duration? = ordinary(app)?.plus(appExtra(app))

    private fun Duration.orZeroIfNegative(): Duration = if (isNegative) Duration.ZERO else this
}
