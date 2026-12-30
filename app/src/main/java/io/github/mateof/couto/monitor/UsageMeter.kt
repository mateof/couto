package io.github.mateof.couto.monitor

import io.github.mateof.couto.data.StoredFile
import io.github.mateof.couto.data.UsageRecord
import io.github.mateof.couto.data.valueOrNull
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.RuleSet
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
) {
    private var record: UsageRecord? = null
    private var savedAtMillis: Long? = null

    val hasAccess: Boolean
        get() = log.hasAccess

    fun measure(rules: RuleSet, extra: ExtraTime?, essential: Set<String>, launchers: Set<String>): Measurement {
        val wallNow = clock.wallMillis
        val previous = (record ?: load(wallNow)).notAfter(wallNow)
        record = previous
        if (!log.hasAccess) return previous.unmeasured(wallNow)
        val measuring = Measuring(previous, rules, extra, essential, launchers, clock.offsetMillis)
        log.between(previous.lastEventMillis + 1, wallNow).forEach(measuring::register)
        measuring.advance(wallNow)
        record = measuring.record
        return Measurement(measuring.record.usage, measuring.record.visible.packages, hasAccess = true)
    }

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
        val saved = file.read().valueOrNull()
        if (saved != null && saved.bootCount == clock.bootCount) return saved
        val start = if (saved == null) wallNow else wallNow - clock.elapsedMillis
        return UsageRecord(
            usage = saved?.usage ?: DailyUsage(moment(wallNow + clock.offsetMillis).toLocalDate()),
            visible = VisibleApps(),
            isScreenOn = clock.isScreenOn,
            measuredUntilMillis = start + clock.offsetMillis,
            lastEventMillis = start,
            bootCount = clock.bootCount,
        )
    }
}

private class Measuring(
    var record: UsageRecord,
    private val rules: RuleSet,
    private val extra: ExtraTime?,
    private val essential: Set<String>,
    private val launchers: Set<String>,
    private val offsetMillis: Long,
) {
    fun register(event: UsageEvent) {
        advance(event.wallMillis)
        record = when (event) {
            is UsageEvent.Activity ->
                record.copy(visible = record.visible.after(event.app, event.name, event.change, launchers))
            is UsageEvent.Screen -> record.copy(isScreenOn = event.isOn)
        }.copy(lastEventMillis = event.wallMillis)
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
            ),
            measuredUntilMillis = until,
        )
    }
}

private fun moment(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
