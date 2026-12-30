package io.github.mateof.couto.monitor

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import io.github.mateof.couto.data.UsageRecord
import io.github.mateof.couto.data.UsageStore
import io.github.mateof.couto.engine.ActivityChange
import io.github.mateof.couto.engine.DailyUsage
import io.github.mateof.couto.engine.ExtraTime
import io.github.mateof.couto.engine.RuleSet
import io.github.mateof.couto.engine.VisibleApps
import io.github.mateof.couto.engine.accountUsage
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

private const val ACTIVITY_DESTROYED = 24
private const val SAVE_EVERY_MILLIS = 30_000L

class UsageMeter(private val context: Context, private val time: TimeSource) {
    private val store = UsageStore(context)
    private val usageStats = context.getSystemService(UsageStatsManager::class.java)
    private val appOps = context.getSystemService(AppOpsManager::class.java)
    private var record: UsageRecord? = null
    private var savedAtMillis = 0L

    val hasAccess: Boolean
        get() = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        ) == AppOpsManager.MODE_ALLOWED

    fun measure(rules: RuleSet, extra: ExtraTime?, essential: Set<String>, launchers: Set<String>): UsageRecord {
        val wallNow = System.currentTimeMillis()
        val previous = (record ?: load(wallNow)).notAfter(wallNow)
        val measuring = Measuring(previous, rules, extra, essential, launchers, time.offsetMillis)
        if (hasAccess) {
            readEvents(previous.lastEventMillis + 1, wallNow, measuring)
        } else {
            measuring.forgetVisible()
        }
        measuring.advance(wallNow)
        val measured = measuring.record
        if (record == null || wallNow - savedAtMillis !in 0 until SAVE_EVERY_MILLIS) save(measured, wallNow)
        record = measured
        return measured
    }

    fun save() {
        record?.let { save(it, System.currentTimeMillis()) }
    }

    fun clear() {
        record = null
        store.clear()
    }

    private fun UsageRecord.notAfter(wallNow: Long) = copy(
        measuredUntilMillis = measuredUntilMillis.coerceAtMost(wallNow + time.offsetMillis),
        lastEventMillis = lastEventMillis.coerceAtMost(wallNow),
    )

    private fun save(measured: UsageRecord, wallNow: Long) {
        store.write(measured)
        savedAtMillis = wallNow
    }

    private fun load(wallNow: Long): UsageRecord {
        val bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
        val saved = store.read()
        if (saved != null && saved.bootCount == bootCount) return saved
        val start = if (saved == null) wallNow else wallNow - SystemClock.elapsedRealtime()
        return UsageRecord(
            usage = saved?.usage ?: DailyUsage(time.now().toLocalDate()),
            visible = VisibleApps(),
            isScreenOn = context.getSystemService(PowerManager::class.java).isInteractive,
            measuredUntilMillis = start + time.offsetMillis,
            lastEventMillis = start,
            bootCount = bootCount,
        )
    }

    private fun readEvents(from: Long, to: Long, measuring: Measuring) {
        val events = usageStats.queryEvents(from, to)
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) measuring.register(event)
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
    fun register(event: UsageEvents.Event) {
        advance(event.timeStamp)
        val change = when (event.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> ActivityChange.RESUMED
            UsageEvents.Event.ACTIVITY_PAUSED -> ActivityChange.PAUSED
            UsageEvents.Event.ACTIVITY_STOPPED -> ActivityChange.STOPPED
            ACTIVITY_DESTROYED -> ActivityChange.DESTROYED
            else -> null
        }
        val visible = if (change == null) record.visible else {
            record.visible.after(event.packageName, event.className.orEmpty(), change, launchers)
        }
        val isScreenOn = when (event.eventType) {
            UsageEvents.Event.SCREEN_INTERACTIVE -> true
            UsageEvents.Event.SCREEN_NON_INTERACTIVE -> false
            else -> record.isScreenOn
        }
        record = record.copy(visible = visible, isScreenOn = isScreenOn, lastEventMillis = event.timeStamp)
    }

    fun forgetVisible() {
        record = record.copy(visible = VisibleApps())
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

    private fun moment(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
}
