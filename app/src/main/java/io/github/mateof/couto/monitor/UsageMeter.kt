package io.github.mateof.couto.monitor

import io.github.mateof.couto.data.StoredFile
import io.github.mateof.couto.data.UsageRecord
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.VisibleActivity
import io.github.mateof.couto.engine.VisibleApps
import io.github.mateof.couto.engine.accountUsage
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

private const val SAVE_EVERY_MILLIS = 30_000L

data class Measurement(val usage: DailyUsage, val visible: Set<String>, val hasAccess: Boolean)

class UsageMeter(
    private val file: StoredFile<UsageRecord>,
    private val log: UsageLog,
    private val clock: DeviceClock,
    private val onDayEnded: (DailyUsage) -> Unit = {},
) {
    private var record: UsageRecord? = null
    private var savedAtMillis: Long? = null

    val hasAccess: Boolean
        get() = log.hasAccess

    fun measure(rules: RuleSet, extra: ExtraTime?, essential: Set<String>, homes: Set<VisibleActivity>): Measurement {
        val wallNow = clock.wallMillis
        val previous = (record ?: load(wallNow)).notAfter(wallNow)
        record = previous
        if (!log.hasAccess) return previous.unmeasured(wallNow)
        val measuring = Measuring(previous, rules, extra, essential, homes, clock.offsetMillis, onDayEnded)
        val events = log.between(previous.lastEventMillis + 1, wallNow)
        val bootedAt = if (previous.bootCount == clock.bootCount) previous.lastEventMillis else wallNow - clock.elapsedMillis
        events.filter { it.wallMillis < bootedAt }.forEach(measuring::register)
        if (previous.bootCount != clock.bootCount) measuring.restart(bootedAt, clock.bootCount)
        events.filter { it.wallMillis >= bootedAt }.forEach(measuring::register)
        measuring.advance(wallNow)
        record = measuring.record
        return Measurement(measuring.record.usage, measuring.record.visible.packages, hasAccess = true)
    }

    fun withoutLog(): Measurement = clock.wallMillis.let { (record ?: load(it)).unmeasured(it) }

    fun saveIfDue() {
        val savedAt = savedAtMillis
        if (savedAt == null || clock.wallMillis - savedAt !in 0 until SAVE_EVERY_MILLIS) save()
    }

    fun save() {
        record?.let(file::save)
        savedAtMillis = clock.wallMillis
    }

    fun clear() {
        record = null
        savedAtMillis = null
        file.delete()
    }

    private fun UsageRecord.unmeasured(wallNow: Long): Measurement {
        val today = moment(wallNow + clock.offsetMillis).toLocalDate()
        return Measurement(
            usage = usage.takeIf { it.day == today } ?: DailyUsage(today),
            visible = visible.packages,
            hasAccess = false,
        )
    }

    private fun UsageRecord.notAfter(wallNow: Long) = copy(
        measuredUntilMillis = measuredUntilMillis.coerceAtMost(wallNow + clock.offsetMillis),
        lastEventMillis = lastEventMillis.coerceAtMost(wallNow),
    )

    private fun load(wallNow: Long): UsageRecord {
        file.read().valueOrNull()?.let { return it }
        return UsageRecord(
            usage = DailyUsage(moment(wallNow + clock.offsetMillis).toLocalDate()),
            visible = VisibleApps(),
            isScreenOn = clock.isScreenOn,
            measuredUntilMillis = wallNow + clock.offsetMillis,
            lastEventMillis = wallNow,
            bootCount = clock.bootCount,
        )
    }
}

private class Measuring(
    var record: UsageRecord,
    private val rules: RuleSet,
    private val extra: ExtraTime?,
    private val essential: Set<String>,
    private val homes: Set<VisibleActivity>,
    private val offsetMillis: Long,
    private val onDayEnded: (DailyUsage) -> Unit,
) {
    fun register(event: UsageEvent) {
        advance(event.wallMillis)
        record = when (event) {
            is UsageEvent.Activity ->
                record.copy(visible = record.visible.after(event.app, event.name, event.change, homes))
            is UsageEvent.Screen -> record.copy(isScreenOn = event.isOn)
            is UsageEvent.Power -> record.copy(visible = VisibleApps(), isScreenOn = true)
        }.copy(lastEventMillis = event.wallMillis)
    }

    fun restart(wallMillis: Long, bootCount: Int) {
        record = record.copy(
            visible = VisibleApps(),
            isScreenOn = true,
            measuredUntilMillis = maxOf(record.measuredUntilMillis, wallMillis + offsetMillis),
            lastEventMillis = maxOf(record.lastEventMillis, wallMillis),
            bootCount = bootCount,
        )
    }

    fun advance(wallMillis: Long) {
        val until = wallMillis + offsetMillis
        if (until <= record.measuredUntilMillis) return
        val apps = if (record.isScreenOn) record.visible.packages else emptySet()
        record = record.copy(
            usage = accountUsage(
                usage = record.usage,
                from = moment(record.measuredUntilMillis),
                to = moment(until),
                visible = apps,
                rules = rules,
                extra = extra,
                essential = essential,
                onDayEnded = onDayEnded,
            ),
            measuredUntilMillis = until,
        )
    }
}

private fun moment(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
